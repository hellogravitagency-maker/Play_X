package com.playx.player.jam.player

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.playx.player.jam.net.JamLogger
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Optional pre-session H.264 720p (~2.5 Mbps) transcoder powered by Media3 `Transformer`.
 *
 * Outputs a temporary session-scoped MP4 inside `cacheDir/jam_transcode` so hosts on slower
 * upload links can share a lighter copy without modifying the original source video.
 */
@OptIn(UnstableApi::class)
object JamTranscoder {
    const val TRANSCODE_DIR_NAME = "jam_transcode"
    const val TARGET_HEIGHT_PX = 720
    const val TARGET_VIDEO_BITRATE_BPS = 2_500_000

    fun transcodeDirectory(context: Context): File =
        File(context.applicationContext.cacheDir, TRANSCODE_DIR_NAME)

    fun cleanupStaleFiles(context: Context) {
        val dir = transcodeDirectory(context)
        if (dir.exists()) {
            runCatching { dir.deleteRecursively() }
        }
    }

    /**
     * Starts an asynchronous H.264 720p transcode on the main looper and returns a cancellation handle.
     */
    fun start720pTranscode(
        context: Context,
        sourceUri: Uri,
        onProgress: (Int) -> Unit,
        onComplete: (Result<Uri>) -> Unit
    ): () -> Unit {
        val appContext = context.applicationContext
        val mainHandler = Handler(Looper.getMainLooper())
        val outDir = transcodeDirectory(appContext).apply { mkdirs() }
        val outFile = File(outDir, "jam_720p_${System.currentTimeMillis()}.mp4")
        val cancelled = AtomicBoolean(false)
        val finished = AtomicBoolean(false)
        var activeTransformer: Transformer? = null
        var progressRunnable: Runnable? = null

        val cleanupPartial: () -> Unit = {
            if (outFile.exists()) {
                runCatching { outFile.delete() }
            }
        }

        mainHandler.post {
            if (cancelled.get()) {
                cleanupPartial()
                return@post
            }
            runCatching {
                val encoderFactory = DefaultEncoderFactory.Builder(appContext)
                    .setRequestedVideoEncoderSettings(
                        VideoEncoderSettings.Builder()
                            .setBitrate(TARGET_VIDEO_BITRATE_BPS)
                            .build()
                    )
                    .setEnableFallback(true)
                    .build()

                val transformer = Transformer.Builder(appContext)
                    .setLooper(Looper.getMainLooper())
                    .setVideoMimeType(MimeTypes.VIDEO_H264)
                    .setAudioMimeType(MimeTypes.AUDIO_AAC)
                    .setEncoderFactory(encoderFactory)
                    .build()
                activeTransformer = transformer

                val editedItem = EditedMediaItem.Builder(MediaItem.fromUri(sourceUri))
                    .setEffects(Effects(emptyList(), listOf(Presentation.createForHeight(TARGET_HEIGHT_PX))))
                    .build()

                val listener = object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        if (!finished.compareAndSet(false, true)) return
                        progressRunnable?.let { mainHandler.removeCallbacks(it) }
                        if (cancelled.get()) {
                            cleanupPartial()
                            return
                        }
                        onProgress(100)
                        onComplete(Result.success(Uri.fromFile(outFile)))
                    }

                    override fun onError(
                        composition: Composition,
                        exportResult: ExportResult,
                        exportException: ExportException
                    ) {
                        if (!finished.compareAndSet(false, true)) return
                        progressRunnable?.let { mainHandler.removeCallbacks(it) }
                        cleanupPartial()
                        if (!cancelled.get()) {
                            JamLogger.w("720p transcode failed", exportException)
                            onComplete(Result.failure(exportException))
                        }
                    }
                }
                transformer.addListener(listener)
                transformer.start(editedItem, outFile.absolutePath)

                val holder = ProgressHolder()
                val poller = object : Runnable {
                    override fun run() {
                        if (finished.get() || cancelled.get()) return
                        val state = transformer.getProgress(holder)
                        if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                            onProgress(holder.progress.coerceIn(0, 99))
                        }
                        mainHandler.postDelayed(this, 250L)
                    }
                }
                progressRunnable = poller
                mainHandler.postDelayed(poller, 250L)
            }.onFailure { err ->
                if (finished.compareAndSet(false, true)) {
                    cleanupPartial()
                    if (!cancelled.get()) {
                        onComplete(Result.failure(err))
                    }
                }
            }
        }

        return {
            cancelled.set(true)
            mainHandler.post {
                progressRunnable?.let { mainHandler.removeCallbacks(it) }
                runCatching { activeTransformer?.cancel() }
                cleanupPartial()
            }
        }
    }
}
