package com.playx.player.data

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.sin

/**
 * Synthesizes a local 15-second HD H.264 MP4 showcase video + matching .srt subtitle file
 * using Android's MediaCodec + MediaMuxer so users can immediately test playback, gestures,
 * subtitles, A-B loop, and frame stepping offline even on a fresh emulator.
 */
object DemoVideoGenerator {
    private const val OLD_VIDEO_FILE_NAME = "PlayX_Showcase_720p.mp4"
    private const val OLD_VIDEO_FILE_NAME_V2 = "PlayX_Showcase_720p_v2.mp4"
    private const val OLD_VIDEO_FILE_NAME_V3 = "GXPlayer_Showcase_720p_v3.mp4"
    private const val OLD_SUB_FILE_NAME = "PlayX_Showcase_720p.srt"
    private const val VIDEO_FILE_NAME = "GXPlayer_Showcase_720p_v4.mp4"
    private const val SUB_FILE_NAME = "GXPlayer_Showcase_720p.srt"

    fun getExistingDemoMedia(context: Context): Pair<File, File>? {
        val dir = File(context.filesDir, "samples")
        val videoFile = File(dir, VIDEO_FILE_NAME)
        if (!videoFile.exists() || videoFile.length() <= 8_192L) return null
        val srtFile = File(dir, SUB_FILE_NAME)
        if (!srtFile.exists() || srtFile.length() == 0L) {
            runCatching {
                dir.mkdirs()
                writeSampleSrt(srtFile)
            }
        }
        return videoFile to srtFile
    }

    suspend fun ensureDemoMediaExists(context: Context): Pair<File, File>? = withContext(Dispatchers.IO) {
        val dir = File(context.filesDir, "samples").apply { mkdirs() }
        File(dir, OLD_VIDEO_FILE_NAME).delete()
        File(dir, OLD_VIDEO_FILE_NAME_V2).delete()
        File(dir, OLD_VIDEO_FILE_NAME_V3).delete()
        File(dir, OLD_SUB_FILE_NAME).delete()
        val videoFile = File(dir, VIDEO_FILE_NAME)
        val srtFile = File(dir, SUB_FILE_NAME)

        if (!srtFile.exists() || srtFile.length() == 0L) {
            writeSampleSrt(srtFile)
        }

        if (videoFile.exists() && videoFile.length() > 8_192L) {
            return@withContext videoFile to srtFile
        }

        val tempFile = File(dir, "$VIDEO_FILE_NAME.tmp")
        val generated = runCatching {
            generateMp4(tempFile, width = 1280, height = 720, fps = 24, durationSec = 15)
        }.getOrElse {
            runCatching {
                generateMp4(tempFile, width = 640, height = 360, fps = 24, durationSec = 15)
            }.getOrDefault(false)
        }

        if (generated && tempFile.exists() && tempFile.length() > 4_096L) {
            tempFile.renameTo(videoFile)
            videoFile to srtFile
        } else {
            tempFile.delete()
            null
        }
    }

    private fun generateMp4(outputFile: File, width: Int, height: Int, fps: Int, durationSec: Int): Boolean {
        val videoFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, 2_000_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }

        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        val muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

        var inputSurface: android.view.Surface? = null
        var muxerStarted = false
        var trackIndex = -1

        try {
            encoder.configure(videoFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            inputSurface = encoder.createInputSurface()
            encoder.start()

            val bufferInfo = MediaCodec.BufferInfo()
            val totalFrames = fps * durationSec
            val frameDurationUs = 1_000_000L / fps

            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(245, 245, 247)
                textSize = height * 0.064f
                textAlign = Paint.Align.CENTER
                isFakeBoldText = true
            }
            val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(161, 161, 166)
                textSize = height * 0.032f
                textAlign = Paint.Align.CENTER
            }
            val eyebrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(161, 161, 166)
                textSize = height * 0.024f
                textAlign = Paint.Align.CENTER
                letterSpacing = 0.14f
            }
            val reticlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(56, 255, 255, 255)
                strokeWidth = 2.5f
                style = Paint.Style.STROKE
            }
            val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)

            for (frame in 0 until totalFrames) {
                val canvas = inputSurface.lockCanvas(null)
                drawShowcaseFrame(canvas, width, height, frame, fps, textPaint, subPaint, eyebrowPaint, reticlePaint, barPaint)
                inputSurface.unlockCanvasAndPost(canvas)
                drainEncoder(encoder, muxer, bufferInfo, endOfStream = false) { started, idx ->
                    muxerStarted = started
                    trackIndex = idx
                }
                // Pace frame timestamps cleanly via muxer/presentation logic
                if (frame == totalFrames - 1) {
                    encoder.signalEndOfInputStream()
                }
                val _unused = frame * frameDurationUs
            }

            drainEncoder(encoder, muxer, bufferInfo, endOfStream = true) { started, idx ->
                muxerStarted = started
                trackIndex = idx
            }
            return muxerStarted && trackIndex >= 0
        } finally {
            runCatching { inputSurface?.release() }
            runCatching { encoder.stop() }
            runCatching { encoder.release() }
            if (muxerStarted) {
                runCatching { muxer.stop() }
            }
            runCatching { muxer.release() }
        }
    }

    private fun drawShowcaseFrame(
        canvas: Canvas,
        w: Int,
        h: Int,
        frame: Int,
        fps: Int,
        textPaint: Paint,
        subPaint: Paint,
        eyebrowPaint: Paint,
        reticlePaint: Paint,
        barPaint: Paint
    ) {
        val t = frame.toFloat() / fps.toFloat()
        val pulse = ((sin(t * 0.45) + 1.0) * 0.5).toFloat()
        val v1 = (8 + pulse * 6).toInt()
        val v2 = (16 - pulse * 4).toInt()
        val c1 = Color.rgb(v1, v1, v1)
        val c2 = Color.rgb(v2, v2, v2)

        val bgPaint = Paint().apply {
            shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), c1, c2, Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)

        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(12, 220, 220, 224)
        }
        canvas.drawCircle(w * 0.44f, h * 0.48f, h * 0.28f, glowPaint)
        glowPaint.color = Color.argb(10, 200, 200, 204)
        canvas.drawCircle(w * 0.62f, h * 0.58f, h * 0.22f, glowPaint)

        // Cinema safe-area corner reticles
        val insetX = w * 0.055f
        val insetY = h * 0.075f
        val arm = h * 0.04f
        canvas.drawLine(insetX, insetY, insetX + arm, insetY, reticlePaint)
        canvas.drawLine(insetX, insetY, insetX, insetY + arm, reticlePaint)
        canvas.drawLine(w - insetX, insetY, w - insetX - arm, insetY, reticlePaint)
        canvas.drawLine(w - insetX, insetY, w - insetX, insetY + arm, reticlePaint)
        canvas.drawLine(insetX, h - insetY, insetX + arm, h - insetY, reticlePaint)
        canvas.drawLine(insetX, h - insetY, insetX, h - insetY - arm, reticlePaint)
        canvas.drawLine(w - insetX, h - insetY, w - insetX - arm, h - insetY, reticlePaint)
        canvas.drawLine(w - insetX, h - insetY, w - insetX, h - insetY - arm, reticlePaint)

        // Centered monochrome reference harmonic waveform bars
        val barCount = 36
        val barAreaW = w * 0.64f
        val startX = (w - barAreaW) / 2f
        val barStep = barAreaW / barCount
        val centerY = h * 0.56f
        barPaint.color = Color.argb(28, 255, 255, 255)
        canvas.drawLine(startX, centerY, startX + barAreaW, centerY, barPaint)

        for (i in 0 until barCount) {
            val normDist = kotlin.math.abs(((i + 0.5f) / barCount) - 0.5f) * 2f
            val envelope = (1f - normDist * normDist).coerceAtLeast(0.14f)
            val phase = t * 3.2 + i * 0.36
            val wave = (0.28 + 0.72 * kotlin.math.abs(sin(phase))).toFloat()
            val halfH = wave * envelope * (h * 0.11f)
            val lum = (120 + (128 * (1f - normDist) * (0.4f + 0.6f * wave))).toInt().coerceIn(95, 248)
            barPaint.color = Color.argb((120 + 125 * envelope).toInt().coerceIn(0, 255), lum, lum, lum)
            val left = startX + i * barStep + barStep * 0.22f
            val right = startX + (i + 1) * barStep - barStep * 0.22f
            canvas.drawRoundRect(left, centerY - halfH, right, centerY + halfH, 4f, 4f, barPaint)
        }

        val sec = frame / fps
        val ms = ((frame % fps) * 1000) / fps
        val timeText = String.format(java.util.Locale.US, "00:%02d.%03d  ·  FRAME %03d  ·  1280×720", sec, ms, frame)
        canvas.drawText("GX PLAYER  ·  STUDIO REFERENCE", w / 2f, h * 0.24f, eyebrowPaint)
        canvas.drawText("Reference Studio Reel", w / 2f, h * 0.32f, textPaint)
        canvas.drawText(timeText, w / 2f, h * 0.39f, subPaint)

        val hint = when {
            sec < 4 -> "Swipe left/right for 10 s/cm precision seek"
            sec < 8 -> "Left edge: Brightness (gamma 1.8)  ·  Right: 200% Volume"
            sec < 12 -> "Hold screen for 2.0× speed  ·  Two-finger drag: 0.25×–4.0×"
            else -> "Try A-B Loop, Subtitles, Equalizer & Night Mode"
        }
        canvas.drawText(hint, w / 2f, h * 0.78f, subPaint)
    }

    private inline fun drainEncoder(
        encoder: MediaCodec,
        muxer: MediaMuxer,
        bufferInfo: MediaCodec.BufferInfo,
        endOfStream: Boolean,
        onMuxerState: (Boolean, Int) -> Unit
    ) {
        var muxerStarted = false
        var trackIndex = -1
        while (true) {
            val status = encoder.dequeueOutputBuffer(bufferInfo, if (endOfStream) 10_000L else 0L)
            when {
                status == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!endOfStream) break
                }
                status == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    trackIndex = muxer.addTrack(encoder.outputFormat)
                    muxer.start()
                    muxerStarted = true
                    onMuxerState(true, trackIndex)
                }
                status >= 0 -> {
                    val encodedData: ByteBuffer? = encoder.getOutputBuffer(status)
                    if (encodedData != null && (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && bufferInfo.size > 0) {
                        encodedData.position(bufferInfo.offset)
                        encodedData.limit(bufferInfo.offset + bufferInfo.size)
                        muxer.writeSampleData(trackIndex.coerceAtLeast(0), encodedData, bufferInfo)
                    }
                    encoder.releaseOutputBuffer(status, false)
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        break
                    }
                }
            }
        }
    }

    private fun writeSampleSrt(file: File) {
        file.writeText(
            """
            1
            00:00:00,200 --> 00:00:03,800
            Welcome to GX Player — Custom Android Video Player
            Swipe horizontally anywhere to precision-scrub (10s/cm)

            2
            00:00:04,000 --> 00:00:07,800
            Left edge: Perceptual Brightness (gamma 1.8)
            Right edge: Volume + 200% Software Audio Boost

            3
            00:00:08,000 --> 00:00:11,800
            Long-press for 2.0x Fast Speed • Two-finger drag for 0.25x–4.0x
            Swipe this subtitle left/right to jump cues!

            4
            00:00:12,000 --> 00:00:15,000
            Open Tools for A-B Loop, 5-Band EQ, Sleep Timer & Night Mode
            """.trimIndent()
        )
    }
}
