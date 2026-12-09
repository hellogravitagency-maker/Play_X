package com.playx.player.ui.components

import androidx.media3.common.MediaItem
import androidx.media3.effect.Presentation
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.inspector.frame.FrameExtractor
import kotlinx.coroutines.guava.await

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.LruCache
import android.util.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * Two-tier (byte-bounded Memory LruCache + 48 MB WebP Disk Cache) video thumbnail loader
 * with in-flight request deduplication and downscaled frame decoding.
 */
object ThumbnailCache {
    const val DISK_DIR_NAME = "video_thumbs_v1"
    private const val MAX_DISK_CACHE_BYTES = 48L * 1024L * 1024L
    private const val DEFAULT_W = 320
    private const val DEFAULT_H = 180

    private val memoryCacheKb: Int =
        (Runtime.getRuntime().maxMemory() / 1024L / 10L).toInt().coerceIn(8 * 1024, 32 * 1024)

    private val memCache = object : LruCache<String, ImageBitmap>(memoryCacheKb) {
        override fun sizeOf(key: String, value: ImageBitmap): Int {
            // 4 bytes per pixel (ARGB_8888) in KB, minimum 1 KB
            return ((value.width * value.height * 4) / 1024).coerceAtLeast(1)
        }
    }

    private val scrubPreviewCache = object : LruCache<String, ImageBitmap>((memoryCacheKb / 2).coerceAtLeast(4 * 1024)) {
        override fun sizeOf(key: String, value: ImageBitmap): Int {
            return ((value.width * value.height * 4) / 1024).coerceAtLeast(1)
        }
    }

    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<ImageBitmap?>>()

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val thumbDispatcher = Dispatchers.IO.limitedParallelism(3)

    fun getMemory(uri: Uri, targetWidth: Int = DEFAULT_W, targetHeight: Int = DEFAULT_H): ImageBitmap? {
        val key = cacheKey(uri, targetWidth, targetHeight)
        return synchronized(memCache) { memCache.get(key) }
    }

    private fun putMemory(key: String, bmp: ImageBitmap) {
        synchronized(memCache) { memCache.put(key, bmp) }
    }

    fun trimMemory(level: Int) {
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            synchronized(memCache) { memCache.evictAll() }
            synchronized(scrubPreviewCache) { scrubPreviewCache.evictAll() }
        } else if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            synchronized(memCache) { memCache.trimToSize(memoryCacheKb / 2) }
            synchronized(scrubPreviewCache) { scrubPreviewCache.trimToSize(memoryCacheKb / 4) }
        }
    }

    fun clearAll(context: Context) {
        synchronized(memCache) { memCache.evictAll() }
        synchronized(scrubPreviewCache) { scrubPreviewCache.evictAll() }
        runCatching { File(context.applicationContext.cacheDir, DISK_DIR_NAME).deleteRecursively() }
    }

    fun pruneDiskCacheIfNeeded(context: Context) {
        runCatching {
            val dir = File(context.applicationContext.cacheDir, DISK_DIR_NAME)
            if (!dir.exists()) return
            val files = dir.listFiles() ?: return
            var total = 0L
            for (f in files) total += f.length()
            if (total <= MAX_DISK_CACHE_BYTES) return

            val target = (MAX_DISK_CACHE_BYTES * 3L) / 4L
            val sorted = files.sortedBy { it.lastModified() }
            for (f in sorted) {
                if (total <= target) break
                val len = f.length()
                if (f.delete()) {
                    total -= len
                }
            }
        }
    }

    suspend fun load(
        context: Context,
        uri: Uri,
        targetWidth: Int = DEFAULT_W,
        targetHeight: Int = DEFAULT_H
    ): ImageBitmap? {
        val key = cacheKey(uri, targetWidth, targetHeight)
        synchronized(memCache) { memCache.get(key) }?.let { return it }

        val existing = inFlight[key]
        if (existing != null) {
            return existing.await()
        }

        val deferred = CompletableDeferred<ImageBitmap?>()
        val prev = inFlight.putIfAbsent(key, deferred)
        if (prev != null) {
            return prev.await()
        }

        val appContext = context.applicationContext
        return try {
            val loaded = withContext(thumbDispatcher) {
                synchronized(memCache) { memCache.get(key) }?.let { return@withContext it }

                val diskFile = diskFileForKey(appContext, key)
                if (diskFile.exists() && diskFile.length() > 0L) {
                    val decoded = runCatching {
                        BitmapFactory.decodeFile(diskFile.absolutePath)?.asImageBitmap()
                    }.getOrNull()
                    if (decoded != null) {
                        putMemory(key, decoded)
                        if (System.currentTimeMillis() - diskFile.lastModified() > 3_600_000L) {
                            runCatching { diskFile.setLastModified(System.currentTimeMillis()) }
                        }
                        return@withContext decoded
                    } else {
                        runCatching { diskFile.delete() }
                    }
                }

                val rawBitmap: Bitmap? = extractThumbnailBitmap(
                    appContext = appContext,
                    uri = uri,
                    targetWidth = targetWidth,
                    targetHeight = targetHeight
                )

                if (rawBitmap != null) {
                    val scaled = downscaleIfLarger(rawBitmap, targetWidth, targetHeight)
                    if (scaled !== rawBitmap) {
                        rawBitmap.recycle()
                    }
                    writeDiskCache(diskFile, scaled)
                    val img = scaled.asImageBitmap()
                    putMemory(key, img)
                    img
                } else {
                    null
                }
            }
            deferred.complete(loaded)
            loaded
        } catch (t: Throwable) {
            deferred.complete(null)
            null
        } finally {
            inFlight.remove(key, deferred)
        }
    }

    private suspend fun extractThumbnailBitmap(
        appContext: Context,
        uri: Uri,
        targetWidth: Int,
        targetHeight: Int
    ): Bitmap? {
        val scheme = uri.scheme?.lowercase()
        if (scheme != "content" && scheme != "file" && scheme != null) {
            return null
        }

        // Primary path: Media3 FrameExtractor (hardware/GL downscale via Presentation).
        extractWithFrameExtractor(appContext, uri, targetWidth, targetHeight)?.let { return it }

        // Secondary fallback if ExoPlayer cannot extract from an exotic container or virtual URI.
        if (scheme == "content" && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                appContext.contentResolver.loadThumbnail(uri, Size(targetWidth, targetHeight), null)
            }.getOrNull()?.let { return it }
        }
        return runCatching { extractScaledFrame(appContext, uri, targetWidth, targetHeight) }.getOrNull()
    }

    suspend fun loadFrameAt(
        context: Context,
        uri: Uri,
        positionMs: Long,
        targetWidth: Int = DEFAULT_W,
        targetHeight: Int = DEFAULT_H
    ): ImageBitmap? {
        val bucketMs = (positionMs.coerceAtLeast(0L) / 1_000L) * 1_000L
        val memKey = "${uri}|${bucketMs}|${targetWidth}x${targetHeight}"
        synchronized(scrubPreviewCache) { scrubPreviewCache.get(memKey) }?.let { return it }

        val scheme = uri.scheme?.lowercase()
        if (scheme != "content" && scheme != "file" && scheme != null) {
            return null
        }

        val appContext = context.applicationContext
        return try {
            val loaded = withContext(thumbDispatcher) {
                synchronized(scrubPreviewCache) { scrubPreviewCache.get(memKey) }?.let { return@withContext it }
                val rawBitmap = extractWithFrameExtractor(
                    context = appContext,
                    uri = uri,
                    reqW = targetWidth,
                    reqH = targetHeight,
                    positionMs = bucketMs
                ) ?: runCatching {
                    extractScaledFrame(
                        context = appContext,
                        uri = uri,
                        reqW = targetWidth,
                        reqH = targetHeight,
                        positionUs = bucketMs * 1_000L
                    )
                }.getOrNull()

                if (rawBitmap != null) {
                    val scaled = downscaleIfLarger(rawBitmap, targetWidth, targetHeight)
                    if (scaled !== rawBitmap) rawBitmap.recycle()
                    scaled.asImageBitmap().also { img ->
                        synchronized(scrubPreviewCache) { scrubPreviewCache.put(memKey, img) }
                    }
                } else {
                    null
                }
            }
            loaded
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    internal suspend fun extractWithFrameExtractor(
        context: Context,
        uri: Uri,
        reqW: Int,
        reqH: Int,
        positionMs: Long = 2_000L
    ): Bitmap? {
        val mediaUri = if (uri.scheme == null && uri.path != null) {
            Uri.fromFile(java.io.File(uri.path!!))
        } else {
            uri
        }
        val shortSide = minOf(reqW, reqH).coerceAtLeast(1)
        val extractor = try {
            FrameExtractor.Builder(context.applicationContext, MediaItem.fromUri(mediaUri))
                .setEffects(listOf(Presentation.createForShortSide(shortSide)))
                .setSeekParameters(SeekParameters.CLOSEST_SYNC)
                .build()
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (_: Throwable) {
            return null
        }
        return try {
            val frame = try {
                extractor.getFrame(positionMs.coerceAtLeast(0L)).await()
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (_: Throwable) {
                try {
                    extractor.getThumbnail().await()
                } catch (ce: kotlinx.coroutines.CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    null
                }
            }
            frame?.bitmap
        } finally {
            runCatching { extractor.close() }
        }
    }

    private fun extractScaledFrame(
        context: Context,
        uri: Uri,
        reqW: Int,
        reqH: Int,
        positionUs: Long = 2_000_000L
    ): Bitmap? {
        val mmr = MediaMetadataRetriever()
        return try {
            if (uri.scheme == "file" && uri.path != null) {
                mmr.setDataSource(uri.path)
            } else {
                mmr.setDataSource(context, uri)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                mmr.getScaledFrameAtTime(
                    positionUs.coerceAtLeast(0L),
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    reqW,
                    reqH
                ) ?: mmr.getScaledFrameAtTime(
                    0L,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    reqW,
                    reqH
                )
            } else {
                mmr.getFrameAtTime(positionUs.coerceAtLeast(0L), MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: mmr.frameAtTime
            }
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { mmr.release() }
        }
    }

    private fun downscaleIfLarger(src: Bitmap, maxW: Int, maxH: Int): Bitmap {
        val w = src.width
        val h = src.height
        if (w <= maxW * 1.25f && h <= maxH * 1.25f) return src
        val ratio = minOf(maxW.toFloat() / w.toFloat(), maxH.toFloat() / h.toFloat())
        val dstW = (w * ratio).toInt().coerceAtLeast(1)
        val dstH = (h * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(src, dstW, dstH, true)
    }

    @Suppress("DEPRECATION")
    private fun writeDiskCache(file: File, bitmap: Bitmap) {
        runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, "${file.name}.tmp")
            FileOutputStream(tmp).use { fos ->
                val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    Bitmap.CompressFormat.WEBP_LOSSY
                } else {
                    Bitmap.CompressFormat.WEBP
                }
                bitmap.compress(format, 80, fos)
            }
            if (!tmp.renameTo(file)) {
                tmp.delete()
            }
        }
    }

    private fun diskFileForKey(context: Context, key: String): File {
        val dir = File(context.cacheDir, DISK_DIR_NAME)
        return File(dir, "$key.webp")
    }

    private fun cacheKey(uri: Uri, w: Int, h: Int): String {
        val bucketW = if (w > 400) 480 else 320
        val bucketH = if (h > 220) 270 else 180
        val raw = "${uri}|${bucketW}x${bucketH}"
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray())
        val hex = StringBuilder(32)
        for (i in 0 until 16) {
            val b = digest[i].toInt() and 0xFF
            hex.append(HEX_CHARS[b ushr 4]).append(HEX_CHARS[b and 0x0F])
        }
        return hex.toString()
    }

    private val HEX_CHARS = "0123456789abcdef".toCharArray()
}
