package com.playx.player.subtitles

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import com.playx.player.model.SubtitleCue
import com.playx.player.model.WhisperModelOption
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale

enum class AiSubtitleStage {
    IDLE,
    DOWNLOADING_MODEL,
    EXTRACTING_AUDIO,
    TRANSCRIBING,
    COMPLETED,
    CANCELLED,
    FAILED
}

data class AiSubtitleState(
    val stage: AiSubtitleStage = AiSubtitleStage.IDLE,
    val model: WhisperModelOption = WhisperModelOption.TINY,
    val translateToEnglish: Boolean = false,
    val progress: Float = 0f,
    val statusText: String = "",
    val outputSrtPath: String? = null,
    val errorMessage: String? = null
) {
    val isRunning: Boolean
        get() = stage == AiSubtitleStage.DOWNLOADING_MODEL ||
            stage == AiSubtitleStage.EXTRACTING_AUDIO ||
            stage == AiSubtitleStage.TRANSCRIBING
}

interface WhisperRunner {
    fun transcribe(
        modelFile: File,
        wavFile: File,
        outPrefix: File,
        translateToEnglish: Boolean,
        onProgress: (Float) -> Unit,
        isCancelled: () -> Boolean
    ): File
}

object WhisperSubtitleGenerator {
    private const val SAMPLE_RATE = 16_000
    private const val MODEL_BASE_URL = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/"

    fun modelsDir(context: Context): File =
        File(context.applicationContext.filesDir, "whisper_models").apply { mkdirs() }

    fun runtimeDir(context: Context): File =
        File(context.applicationContext.filesDir, "whisper_runtime").apply { mkdirs() }

    fun modelFile(context: Context, model: WhisperModelOption): File =
        File(modelsDir(context), model.filename)

    fun modelDownloadUrl(model: WhisperModelOption): String =
        "$MODEL_BASE_URL${model.filename}"

    fun isModelDownloaded(context: Context, model: WhisperModelOption): Boolean {
        val f = modelFile(context, model)
        return f.isFile && f.length() >= 1_000_000L
    }

    fun isDirActuallyWritable(dir: File): Boolean {
        if (!dir.isDirectory || !dir.canWrite()) return false
        val probe = File(dir, ".gx_write_probe_${System.nanoTime()}.tmp")
        return try {
            if (probe.createNewFile()) {
                probe.delete()
                true
            } else {
                false
            }
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Resolves output `.srt` path next to a local file video when its parent folder is writable;
     * otherwise falls back to app storage (`aiDir`, i.e. `filesDir/ai_subtitles`).
     */
    fun resolveOutputSrtFile(
        videoUriString: String,
        aiDir: File,
        translateToEnglish: Boolean,
        canWriteDir: (File) -> Boolean = ::isDirActuallyWritable
    ): File {
        val videoFile = when {
            videoUriString.startsWith("file://") -> Uri.parse(videoUriString).path?.let(::File)
            videoUriString.startsWith("/") -> File(videoUriString)
            else -> null
        }
        val rawStem = videoFile?.nameWithoutExtension
            ?: Uri.parse(videoUriString).lastPathSegment?.substringBeforeLast('.')
        val stem = rawStem
            ?.replace(Regex("[^A-Za-z0-9._-]"), "_")
            ?.takeIf { it.isNotBlank() }
            ?: "transcript"
        val extSuffix = if (translateToEnglish) ".en.ai.srt" else ".ai.srt"
        val parent = videoFile?.parentFile
        if (parent != null && canWriteDir(parent)) {
            return File(parent, "$stem$extSuffix")
        }
        aiDir.mkdirs()
        return File(aiDir, "$stem$extSuffix")
    }

    fun buildWhisperCliArgs(
        modelFile: File,
        wavFile: File,
        outPrefix: File,
        translateToEnglish: Boolean
    ): List<String> = buildList {
        add("-m")
        add(modelFile.absolutePath)
        add("-f")
        add(wavFile.absolutePath)
        add("-osrt")
        add("-of")
        add(outPrefix.absolutePath)
        add("--print-progress")
        if (translateToEnglish) {
            add("-tr")
        }
    }

    fun parseWhisperProgress(line: String): Float? {
        val pctIdx = line.indexOf('%')
        if (pctIdx <= 0) return null
        var start = pctIdx - 1
        while (start >= 0 && (line[start].isDigit() || line[start] == '.')) {
            start--
        }
        val token = line.substring(start + 1, pctIdx).toFloatOrNull() ?: return null
        return (token / 100f).coerceIn(0f, 1f)
    }

    fun writePcm16MonoWavHeader(out: OutputStream, pcmDataBytes: Int, sampleRate: Int = SAMPLE_RATE) {
        val byteRate = sampleRate * 2
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray(Charsets.US_ASCII))
        header.putInt(36 + pcmDataBytes)
        header.put("WAVE".toByteArray(Charsets.US_ASCII))
        header.put("fmt ".toByteArray(Charsets.US_ASCII))
        header.putInt(16) // PCM chunk size
        header.putShort(1) // PCM format
        header.putShort(1) // Mono
        header.putInt(sampleRate)
        header.putInt(byteRate)
        header.putShort(2) // Block align (1 ch * 16-bit)
        header.putShort(16) // Bits per sample
        header.put("data".toByteArray(Charsets.US_ASCII))
        header.putInt(pcmDataBytes)
        out.write(header.array())
    }

    fun formatSrtTimestamp(ms: Long): String {
        val clamped = ms.coerceAtLeast(0L)
        val hours = clamped / 3_600_000L
        val mins = (clamped % 3_600_000L) / 60_000L
        val secs = (clamped % 60_000L) / 1000L
        val millis = clamped % 1000L
        return String.format(Locale.US, "%02d:%02d:%02d,%03d", hours, mins, secs, millis)
    }

    fun formatCuesAsSrt(cues: List<SubtitleCue>): String = buildString {
        cues.forEachIndexed { idx, cue ->
            append(idx + 1).append('\n')
            append(formatSrtTimestamp(cue.startMs))
            append(" --> ")
            append(formatSrtTimestamp(cue.endMs.coerceAtLeast(cue.startMs + 200L)))
            append('\n')
            append(cue.text.trim()).append("\n\n")
        }
    }

    fun downloadModel(
        url: String,
        destFile: File,
        expectedBytes: Long,
        onProgress: (Float) -> Unit,
        isCancelled: () -> Boolean
    ) {
        destFile.parentFile?.mkdirs()
        val partFile = File(destFile.parentFile, "${destFile.name}.part")
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            requestMethod = "GET"
            instanceFollowRedirects = true
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("Model download HTTP $code")
            }
            val total = conn.contentLengthLong.takeIf { it > 0L } ?: expectedBytes.coerceAtLeast(1L)
            var downloaded = 0L
            conn.inputStream.use { input ->
                FileOutputStream(partFile).use { output ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        if (isCancelled()) {
                            throw CancellationException("Download cancelled")
                        }
                        val read = input.read(buf)
                        if (read <= 0) break
                        output.write(buf, 0, read)
                        downloaded += read
                        onProgress((downloaded.toFloat() / total.toFloat()).coerceIn(0f, 0.99f))
                    }
                    output.flush()
                }
            }
            if (destFile.exists()) destFile.delete()
            if (!partFile.renameTo(destFile)) {
                partFile.copyTo(destFile, overwrite = true)
                partFile.delete()
            }
            onProgress(1f)
        } catch (t: Throwable) {
            partFile.delete()
            throw t
        } finally {
            conn.disconnect()
        }
    }

    fun extractMono16kWav(
        context: Context,
        videoUri: Uri,
        destWav: File,
        onProgress: (Float) -> Unit,
        isCancelled: () -> Boolean
    ) {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, videoUri, null)
            var audioTrackIndex = -1
            var inputFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    inputFormat = fmt
                    break
                }
            }
            if (audioTrackIndex < 0 || inputFormat == null) {
                throw IllegalStateException("No audio track found in video")
            }
            extractor.selectTrack(audioTrackIndex)
            val mime = inputFormat.getString(MediaFormat.KEY_MIME)!!
            val durationUs = if (inputFormat.containsKey(MediaFormat.KEY_DURATION)) {
                inputFormat.getLong(MediaFormat.KEY_DURATION).coerceAtLeast(1L)
            } else {
                1L
            }
            var inChannels = inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
            var inSampleRate = inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8_000)

            val pcmSink = FileOutputStream(destWav)
            writePcm16MonoWavHeader(pcmSink, 0, SAMPLE_RATE)

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(inputFormat, null, null, 0)
            codec.start()

            val info = MediaCodec.BufferInfo()
            var sawInputEos = false
            var sawOutputEos = false
            var totalPcmBytes = 0

            pcmSink.use { out ->
                while (!sawOutputEos) {
                    if (isCancelled()) throw CancellationException("Audio extraction cancelled")
                    if (!sawInputEos) {
                        val inIdx = codec.dequeueInputBuffer(10_000L)
                        if (inIdx >= 0) {
                            val buf = codec.getInputBuffer(inIdx)!!
                            val sampleSize = extractor.readSampleData(buf, 0)
                            if (sampleSize < 0) {
                                codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                sawInputEos = true
                            } else {
                                val pts = extractor.sampleTime.coerceAtLeast(0L)
                                codec.queueInputBuffer(inIdx, 0, sampleSize, pts, 0)
                                onProgress((pts.toFloat() / durationUs.toFloat()).coerceIn(0f, 0.99f))
                                extractor.advance()
                            }
                        }
                    }

                    val outIdx = codec.dequeueOutputBuffer(info, 10_000L)
                    when {
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val of = codec.outputFormat
                            if (of.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                                inChannels = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                            }
                            if (of.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                                inSampleRate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8_000)
                            }
                        }
                        outIdx >= 0 -> {
                            val outBuf = codec.getOutputBuffer(outIdx)
                            if (outBuf != null && info.size > 0) {
                                outBuf.position(info.offset)
                                outBuf.limit(info.offset + info.size)
                                val resampled = downmixAndResampleTo16kPcm16(outBuf, inChannels, inSampleRate)
                                out.write(resampled)
                                totalPcmBytes += resampled.size
                            }
                            codec.releaseOutputBuffer(outIdx, false)
                            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                sawOutputEos = true
                            }
                        }
                    }
                }
            }

            RandomAccessFile(destWav, "rw").use { raf ->
                raf.seek(4L)
                raf.write(intToLe(36 + totalPcmBytes))
                raf.seek(40L)
                raf.write(intToLe(totalPcmBytes))
            }
            onProgress(1f)
        } finally {
            try { codec?.stop() } catch (_: Throwable) {}
            try { codec?.release() } catch (_: Throwable) {}
            try { extractor.release() } catch (_: Throwable) {}
        }
    }

    private fun intToLe(v: Int): ByteArray = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array()

    private fun downmixAndResampleTo16kPcm16(
        pcmBuffer: ByteBuffer,
        channels: Int,
        sampleRate: Int
    ): ByteArray {
        val shorts = pcmBuffer.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        val frames = shorts.remaining() / channels.coerceAtLeast(1)
        if (frames <= 0) return ByteArray(0)
        val mono = FloatArray(frames)
        for (i in 0 until frames) {
            var sum = 0f
            for (c in 0 until channels) {
                sum += shorts.get()
            }
            mono[i] = sum / channels.toFloat()
        }
        val outFrames = ((frames.toLong() * SAMPLE_RATE) / sampleRate.coerceAtLeast(8_000)).toInt().coerceAtLeast(1)
        val out = ByteArrayOutputStream(outFrames * 2)
        for (i in 0 until outFrames) {
            val srcPos = (i.toDouble() * sampleRate / SAMPLE_RATE).toInt().coerceIn(0, frames - 1)
            val s = mono[srcPos].toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            out.write(s and 0xFF)
            out.write((s ushr 8) and 0xFF)
        }
        return out.toByteArray()
    }

    fun defaultCliRunner(context: Context): WhisperRunner = object : WhisperRunner {
        override fun transcribe(
            modelFile: File,
            wavFile: File,
            outPrefix: File,
            translateToEnglish: Boolean,
            onProgress: (Float) -> Unit,
            isCancelled: () -> Boolean
        ): File {
            val appCtx = context.applicationContext
            val abi = Build.SUPPORTED_ABIS.firstOrNull().orEmpty()
            val nativeCli = File(appCtx.applicationInfo.nativeLibraryDir, "libwhisper_cli.so")
            val runtimeCli = File(runtimeDir(appCtx), "whisper-cli")
            val cliFile = when {
                nativeCli.isFile && nativeCli.canExecute() -> nativeCli
                runtimeCli.isFile && runtimeCli.canExecute() -> runtimeCli
                else -> throw IllegalStateException(
                    "whisper.cpp native runner not present for $abi; place whisper-cli in ${runtimeCli.parentFile?.name}"
                )
            }

            val cmd = listOf(cliFile.absolutePath) + buildWhisperCliArgs(modelFile, wavFile, outPrefix, translateToEnglish)
            val proc = ProcessBuilder(cmd)
                .redirectErrorStream(true)
                .start()
            try {
                proc.inputStream.bufferedReader().use { reader ->
                    while (true) {
                        if (isCancelled()) {
                            proc.destroyForcibly()
                            throw CancellationException("whisper.cpp cancelled")
                        }
                        val line = reader.readLine() ?: break
                        parseWhisperProgress(line)?.let(onProgress)
                    }
                }
                val code = proc.waitFor()
                if (isCancelled()) throw CancellationException("whisper.cpp cancelled")
                if (code != 0) throw IllegalStateException("whisper.cpp failed (exit $code)")
                val produced = File("${outPrefix.absolutePath}.srt")
                if (!produced.isFile) {
                    throw IllegalStateException("whisper.cpp did not produce .srt output")
                }
                return produced
            } finally {
                if (proc.isAlive) proc.destroyForcibly()
            }
        }
    }

    /**
     * Full background AI subtitle workflow:
     * 1) downloads model on first use with progress + cancel,
     * 2) extracts 16 kHz mono WAV audio,
     * 3) invokes `whisper.cpp` (with optional `-tr` translation to English),
     * 4) saves `.srt` next to the video or in `ai_subtitles` if read-only,
     * 5) updates [TranscriptSearchIndex].
     */
    suspend fun generate(
        context: Context,
        videoUri: Uri,
        videoTitle: String,
        model: WhisperModelOption,
        translateToEnglish: Boolean,
        isCancelled: () -> Boolean,
        onState: (AiSubtitleState) -> Unit,
        downloader: (String, File, Long, (Float) -> Unit, () -> Boolean) -> Unit = ::downloadModel,
        audioExtractor: (Context, Uri, File, (Float) -> Unit, () -> Boolean) -> Unit = ::extractMono16kWav,
        runner: WhisperRunner = defaultCliRunner(context),
        aiDirOverride: File? = null
    ): Result<Pair<File, List<SubtitleCue>>> = withContext(Dispatchers.IO) {
        val workDir = File(context.applicationContext.cacheDir, "whisper_work_${System.nanoTime()}").apply { mkdirs() }
        val wavFile = File(workDir, "audio_16k.wav")
        val outPrefix = File(workDir, "out")
        try {
            if (isCancelled()) throw CancellationException("Cancelled")
            val destModel = modelFile(context, model)
            if (!isModelDownloaded(context, model)) {
                onState(
                    AiSubtitleState(
                        stage = AiSubtitleStage.DOWNLOADING_MODEL,
                        model = model,
                        translateToEnglish = translateToEnglish,
                        progress = 0.02f,
                        statusText = "Downloading ${model.label} (${model.sizeLabel})..."
                    )
                )
                downloader(
                    modelDownloadUrl(model),
                    destModel,
                    model.sizeBytes,
                    { frac ->
                        onState(
                            AiSubtitleState(
                                stage = AiSubtitleStage.DOWNLOADING_MODEL,
                                model = model,
                                translateToEnglish = translateToEnglish,
                                progress = 0.02f + frac * 0.28f,
                                statusText = "Downloading ${model.label} (${model.sizeLabel}) · ${(frac * 100f).toInt()}%"
                            )
                        )
                    },
                    isCancelled
                )
            }

            if (isCancelled()) throw CancellationException("Cancelled")
            onState(
                AiSubtitleState(
                    stage = AiSubtitleStage.EXTRACTING_AUDIO,
                    model = model,
                    translateToEnglish = translateToEnglish,
                    progress = 0.32f,
                    statusText = "Extracting 16 kHz audio..."
                )
            )
            audioExtractor(
                context,
                videoUri,
                wavFile,
                { frac ->
                    onState(
                        AiSubtitleState(
                            stage = AiSubtitleStage.EXTRACTING_AUDIO,
                            model = model,
                            translateToEnglish = translateToEnglish,
                            progress = 0.32f + frac * 0.13f,
                            statusText = "Extracting audio · ${(frac * 100f).toInt()}%"
                        )
                    )
                },
                isCancelled
            )

            if (isCancelled()) throw CancellationException("Cancelled")
            onState(
                AiSubtitleState(
                    stage = AiSubtitleStage.TRANSCRIBING,
                    model = model,
                    translateToEnglish = translateToEnglish,
                    progress = 0.45f,
                    statusText = if (translateToEnglish) {
                        "Transcribing & translating to English..."
                    } else {
                        "Transcribing with whisper.cpp (${model.label})..."
                    }
                )
            )
            val generatedSrt = runner.transcribe(
                modelFile = destModel,
                wavFile = wavFile,
                outPrefix = outPrefix,
                translateToEnglish = translateToEnglish,
                onProgress = { frac ->
                    onState(
                        AiSubtitleState(
                            stage = AiSubtitleStage.TRANSCRIBING,
                            model = model,
                            translateToEnglish = translateToEnglish,
                            progress = 0.45f + frac * 0.50f,
                            statusText = "Transcribing (${model.label}) · ${(frac * 100f).toInt()}%"
                        )
                    )
                },
                isCancelled = isCancelled
            )

            val rawText = generatedSrt.readText()
            val cues = SubtitleParser.parseText(rawText, generatedSrt.name)
            val aiDir = aiDirOverride ?: TranscriptSearchIndex.aiSubtitlesDir(context)
            val finalSrt = resolveOutputSrtFile(videoUri.toString(), aiDir, translateToEnglish)
            finalSrt.parentFile?.mkdirs()
            finalSrt.writeText(rawText)

            TranscriptSearchIndex.upsertVideoCues(
                context = context,
                videoUri = videoUri.toString(),
                videoTitle = videoTitle,
                subtitleName = finalSrt.name,
                cues = cues
            )

            onState(
                AiSubtitleState(
                    stage = AiSubtitleStage.COMPLETED,
                    model = model,
                    translateToEnglish = translateToEnglish,
                    progress = 1f,
                    statusText = "Saved ${finalSrt.name}",
                    outputSrtPath = finalSrt.absolutePath
                )
            )
            Result.success(finalSrt to cues)
        } catch (ce: CancellationException) {
            onState(
                AiSubtitleState(
                    stage = AiSubtitleStage.CANCELLED,
                    model = model,
                    translateToEnglish = translateToEnglish,
                    progress = 0f,
                    statusText = "Cancelled"
                )
            )
            Result.failure(ce)
        } catch (t: Throwable) {
            val msg = t.message ?: "Offline AI transcription failed"
            onState(
                AiSubtitleState(
                    stage = AiSubtitleStage.FAILED,
                    model = model,
                    translateToEnglish = translateToEnglish,
                    progress = 0f,
                    statusText = msg,
                    errorMessage = msg
                )
            )
            Result.failure(t)
        } finally {
            workDir.deleteRecursively()
        }
    }
}
