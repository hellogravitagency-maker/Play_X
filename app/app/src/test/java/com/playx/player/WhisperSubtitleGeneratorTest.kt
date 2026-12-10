package com.playx.player

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.playx.player.data.SettingsRepository
import com.playx.player.model.SubtitleCue
import com.playx.player.model.WhisperModelOption
import com.playx.player.subtitles.AiSubtitleStage
import com.playx.player.subtitles.AiSubtitleState
import com.playx.player.subtitles.TranscriptSearchIndex
import com.playx.player.subtitles.WhisperRunner
import com.playx.player.subtitles.WhisperSubtitleGenerator
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(RobolectricTestRunner::class)
class WhisperSubtitleGeneratorTest {

    @Test
    fun androidModelsExposeTinyAndBaseWithHumanSizesShown() {
        assertEquals(listOf(WhisperModelOption.TINY, WhisperModelOption.BASE), WhisperModelOption.entries)
        assertEquals("Tiny (75 MB)", WhisperModelOption.TINY.pickerLabel)
        assertEquals("Base (142 MB)", WhisperModelOption.BASE.pickerLabel)
        assertTrue(WhisperSubtitleGenerator.modelDownloadUrl(WhisperModelOption.TINY).endsWith("ggml-tiny.bin"))
        assertTrue(WhisperSubtitleGenerator.modelDownloadUrl(WhisperModelOption.BASE).endsWith("ggml-base.bin"))
    }

    @Test
    fun outputSrtSavesNextToVideoWhenWritableAndFallsBackToAppStorageWhenReadOnly() {
        val tempRoot = File(System.getProperty("java.io.tmpdir"), "gx_whisper_ro_test_${System.nanoTime()}").apply {
            mkdirs()
        }
        try {
            val writableDir = File(tempRoot, "writable").apply { mkdirs() }
            val aiDir = File(tempRoot, "ai_subtitles")
            val writableVideo = File(writableDir, "movie.mkv")

            val sidecarOut = WhisperSubtitleGenerator.resolveOutputSrtFile(
                videoUriString = Uri.fromFile(writableVideo).toString(),
                aiDir = aiDir,
                translateToEnglish = false,
                canWriteDir = { true }
            )
            assertEquals(File(writableDir, "movie.ai.srt"), sidecarOut)

            val readOnlyOut = WhisperSubtitleGenerator.resolveOutputSrtFile(
                videoUriString = Uri.fromFile(writableVideo).toString(),
                aiDir = aiDir,
                translateToEnglish = true,
                canWriteDir = { false }
            )
            assertEquals(File(aiDir, "movie.en.ai.srt"), readOnlyOut)

            val contentUriOut = WhisperSubtitleGenerator.resolveOutputSrtFile(
                videoUriString = "content://media/external/video/media/42",
                aiDir = aiDir,
                translateToEnglish = false
            )
            assertEquals(File(aiDir, "42.ai.srt"), contentUriOut)
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun backgroundPipelineReportsProgressTranslatesWritesSrtAndIndexesTranscript() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tempRoot = File(context.cacheDir, "gx_whisper_gen_test_${System.nanoTime()}").apply { mkdirs() }
        val writableFolder = File(tempRoot, "videos").apply { mkdirs() }
        val videoFile = File(writableFolder, "demo_talk.mp4").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        WhisperSubtitleGenerator.modelFile(context, WhisperModelOption.TINY).delete()

        val observedStates = mutableListOf<AiSubtitleState>()
        val capturedArgs = mutableListOf<List<String>>()
        val sampleSrt = WhisperSubtitleGenerator.formatCuesAsSrt(
            listOf(SubtitleCue(index = 0, startMs = 12_500L, endMs = 15_000L, text = "Hello English translation"))
        )

        try {
            val result = WhisperSubtitleGenerator.generate(
                context = context,
                videoUri = Uri.fromFile(videoFile),
                videoTitle = "Demo Talk",
                model = WhisperModelOption.TINY,
                translateToEnglish = true,
                isCancelled = { false },
                onState = { observedStates.add(it) },
                downloader = { _, dest, _, onProg, _ ->
                    onProg(0.5f)
                    dest.parentFile?.mkdirs()
                    dest.writeBytes(ByteArray(1_200_000) { 7 })
                    onProg(1f)
                },
                audioExtractor = { _, _, wav, onProg, _ ->
                    onProg(0.5f)
                    val pcmOut = ByteArrayOutputStream()
                    WhisperSubtitleGenerator.writePcm16MonoWavHeader(pcmOut, 3200)
                    wav.writeBytes(pcmOut.toByteArray() + ByteArray(3200))
                    onProg(1f)
                },
                runner = object : WhisperRunner {
                    override fun transcribe(
                        modelFile: File,
                        wavFile: File,
                        outPrefix: File,
                        translateToEnglish: Boolean,
                        onProgress: (Float) -> Unit,
                        isCancelled: () -> Boolean
                    ): File {
                        capturedArgs.add(
                            WhisperSubtitleGenerator.buildWhisperCliArgs(modelFile, wavFile, outPrefix, translateToEnglish)
                        )
                        onProgress(0.4f)
                        onProgress(1f)
                        return File("${outPrefix.absolutePath}.srt").apply { writeText(sampleSrt) }
                    }
                }
            )

            assertTrue(result.isSuccess)
            val (savedSrt, cues) = result.getOrThrow()
            assertEquals(File(writableFolder, "demo_talk.en.ai.srt"), savedSrt)
            assertEquals(1, cues.size)
            assertTrue(capturedArgs.single().contains("-tr"))
            assertTrue(observedStates.any { it.stage == AiSubtitleStage.DOWNLOADING_MODEL })
            assertTrue(observedStates.any { it.stage == AiSubtitleStage.EXTRACTING_AUDIO })
            assertTrue(observedStates.any { it.stage == AiSubtitleStage.TRANSCRIBING })
            assertEquals(AiSubtitleStage.COMPLETED, observedStates.last().stage)

            val hits = TranscriptSearchIndex.searchIndex(context, "Hello English")
            assertTrue(hits.any { it.timestampMs == 12_500L })
        } finally {
            WhisperSubtitleGenerator.modelFile(context, WhisperModelOption.TINY).delete()
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun cancellingMidTranscriptionAbortsCleanlyWithoutWritingSrt() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tempRoot = File(context.cacheDir, "gx_whisper_cancel_test_${System.nanoTime()}").apply { mkdirs() }
        val videoFile = File(tempRoot, "clip.mp4").apply { writeBytes(byteArrayOf(1, 2)) }
        WhisperSubtitleGenerator.modelFile(context, WhisperModelOption.BASE).apply {
            parentFile?.mkdirs()
            writeBytes(ByteArray(1_100_000) { 1 })
        }
        val cancelFlag = AtomicBoolean(false)
        val states = mutableListOf<AiSubtitleState>()

        try {
            val res = WhisperSubtitleGenerator.generate(
                context = context,
                videoUri = Uri.fromFile(videoFile),
                videoTitle = "Clip",
                model = WhisperModelOption.BASE,
                translateToEnglish = false,
                isCancelled = { cancelFlag.get() },
                onState = { states.add(it) },
                audioExtractor = { _, _, wav, _, _ ->
                    wav.writeBytes(ByteArray(64))
                    cancelFlag.set(true)
                },
                runner = object : WhisperRunner {
                    override fun transcribe(
                        modelFile: File,
                        wavFile: File,
                        outPrefix: File,
                        translateToEnglish: Boolean,
                        onProgress: (Float) -> Unit,
                        isCancelled: () -> Boolean
                    ): File = error("Should not run after cancellation")
                }
            )
            assertTrue(res.isFailure)
            assertFalse(File(tempRoot, "clip.ai.srt").exists())
            assertEquals(AiSubtitleStage.CANCELLED, states.last().stage)
        } finally {
            WhisperSubtitleGenerator.modelFile(context, WhisperModelOption.BASE).delete()
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun settingsPersistWhisperModelAndTranslatePreference() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = SettingsRepository(context)
        repo.updateSettings {
            it.copy(whisperModel = WhisperModelOption.BASE, whisperTranslateToEnglish = true)
        }
        val reloaded = SettingsRepository(context).settings.value
        assertEquals(WhisperModelOption.BASE, reloaded.whisperModel)
        assertTrue(reloaded.whisperTranslateToEnglish)
        assertEquals(WhisperSubtitleGenerator.parseWhisperProgress("whisper_print_progress: progress = 62%"), 0.62f)
    }
}
