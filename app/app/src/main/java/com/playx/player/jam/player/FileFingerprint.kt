package com.playx.player.jam.player

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Base64
import com.playx.player.jam.domain.FileFingerprintPayload
import com.playx.player.jam.domain.JamFileMatchResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.security.MessageDigest
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Fast local video fingerprinting (Section 3 F3):
 * `SHA-256(fileSize || first 4 MiB || middle 4 MiB || last 4 MiB)` + duration in ms.
 * Uses FileChannel.position seeks via `ContentResolver.openFileDescriptor` so even a 4 GB file
 * hashes in well under 1 second. File names are never included or transmitted.
 */
object FileFingerprintCalculator {
    private const val SLICE_BYTES = 4 * 1024 * 1024L // 4 MiB
    private const val CHUNK_BUFFER = 64 * 1024 // 64 KiB
    private const val DURATION_TOLERANCE_MS = 2000L

    suspend fun compute(
        context: Context,
        uri: Uri,
        durationHintMs: Long = 0L
    ): FileFingerprintPayload = withContext(Dispatchers.IO) {
        val pfd = context.contentResolver.openFileDescriptor(uri, "r")
            ?: error("Unable to open selected video file")

        val (sizeBytes, shaHex) = pfd.use { descriptor ->
            FileInputStream(descriptor.fileDescriptor).use { fis ->
                val channel = fis.channel
                val totalSize = channel.size()
                val digest = MessageDigest.getInstance("SHA-256")

                // 8-byte big-endian fileSize prefix
                val sizeBuf = ByteBuffer.allocate(8).putLong(totalSize).array()
                digest.update(sizeBuf)

                val offsets = if (totalSize <= SLICE_BYTES * 3) {
                    listOf(0L to totalSize)
                } else {
                    val midStart = ((totalSize / 2L) - (SLICE_BYTES / 2L)).coerceAtLeast(0L)
                    val tailStart = (totalSize - SLICE_BYTES).coerceAtLeast(0L)
                    listOf(
                        0L to SLICE_BYTES,
                        midStart to SLICE_BYTES,
                        tailStart to SLICE_BYTES
                    )
                }

                val buf = ByteBuffer.allocate(CHUNK_BUFFER)
                for ((start, length) in offsets) {
                    channel.position(start)
                    var remaining = length
                    while (remaining > 0L) {
                        buf.clear()
                        if (remaining < buf.capacity()) {
                            buf.limit(remaining.toInt())
                        }
                        val read = channel.read(buf)
                        if (read <= 0) break
                        buf.flip()
                        digest.update(buf)
                        remaining -= read.toLong()
                    }
                }

                val hex = digest.digest().joinToString("") { "%02x".format(it) }
                totalSize to hex
            }
        }

        val resolvedDuration = if (durationHintMs > 0L) {
            durationHintMs
        } else {
            runCatching {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(context, uri)
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                } finally {
                    retriever.release()
                }
            }.getOrDefault(0L)
        }

        FileFingerprintPayload(
            sha256Hex = shaHex,
            sizeBytes = sizeBytes,
            durationMs = resolvedDuration
        )
    }

    fun compare(
        local: FileFingerprintPayload,
        remote: FileFingerprintPayload
    ): JamFileMatchResult {
        if (local.sha256Hex == remote.sha256Hex && local.sizeBytes == remote.sizeBytes) {
            return JamFileMatchResult.MATCH_EXACT
        }
        if (local.durationMs > 0L && remote.durationMs > 0L &&
            abs(local.durationMs - remote.durationMs) <= DURATION_TOLERANCE_MS
        ) {
            return JamFileMatchResult.MISMATCH_SIMILAR_DURATION
        }
        return JamFileMatchResult.MISMATCH_BLOCKED
    }

    data class HostVisualMeta(
        val resolutionLabel: String,
        val bitrateBps: Long,
        val posterWebpB64: String
    )

    suspend fun extractHostVisualMeta(
        context: Context,
        uri: Uri,
        durationHintMs: Long,
        sizeBytes: Long
    ): HostVisualMeta = withContext(Dispatchers.IO) {
        var width = 0
        var height = 0
        var bitrateBps = 0L
        var durationMs = durationHintMs
        var posterB64 = ""

        runCatching {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                bitrateBps = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull() ?: 0L
                if (durationMs <= 0L) {
                    durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                }
                val frameAtUs = if (durationMs > 4000L) (durationMs * 100L).coerceAtMost(15_000_000L) else 1_000_000L
                val bmp = retriever.getFrameAtTime(frameAtUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                if (bmp != null) {
                    val targetW = 320.coerceAtMost(bmp.width.coerceAtLeast(1))
                    val targetH = ((bmp.height.toFloat() / bmp.width.coerceAtLeast(1)) * targetW).roundToInt().coerceAtLeast(1)
                    val scaled = if (bmp.width > 320) Bitmap.createScaledBitmap(bmp, targetW, targetH, true) else bmp
                    val baos = ByteArrayOutputStream()
                    @Suppress("DEPRECATION")
                    val fmt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        Bitmap.CompressFormat.WEBP_LOSSY
                    } else {
                        Bitmap.CompressFormat.WEBP
                    }
                    scaled.compress(fmt, 72, baos)
                    if (scaled !== bmp) scaled.recycle()
                    bmp.recycle()
                    val bytes = baos.toByteArray()
                    if (bytes.size <= 48 * 1024) {
                        posterB64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
                    }
                }
            } finally {
                retriever.release()
            }
        }

        if (bitrateBps <= 0L && sizeBytes > 0L && durationMs > 0L) {
            bitrateBps = (sizeBytes * 8L * 1000L) / durationMs
        }
        val resLabel = when {
            height >= 2160 || width >= 3840 -> "4K"
            height >= 1440 -> "1440p"
            height >= 1080 -> "1080p"
            height >= 720 -> "720p"
            height >= 480 -> "480p"
            width > 0 && height > 0 -> "${height}p"
            else -> "HD"
        }
        HostVisualMeta(resolutionLabel = resLabel, bitrateBps = bitrateBps, posterWebpB64 = posterB64)
    }

    /**
     * F3: Queries MediaStore for videos with the exact same byte size and duration within ±1 s,
     * then fingerprints only those candidates to confirm a local exact copy.
     */
    suspend fun findLocalMatchByFingerprint(
        context: Context,
        remote: FileFingerprintPayload
    ): Pair<Uri, String>? = withContext(Dispatchers.IO) {
        if (remote.sizeBytes <= 0L || remote.sha256Hex.isBlank()) return@withContext null
        val candidates = ArrayList<Triple<Uri, String, Long>>()
        runCatching {
            val projection = arrayOf(
                MediaStore.Video.Media._ID,
                MediaStore.Video.Media.TITLE,
                MediaStore.Video.Media.DISPLAY_NAME,
                MediaStore.Video.Media.DURATION
            )
            val selection = "${MediaStore.Video.Media.SIZE} = ?"
            val args = arrayOf(remote.sizeBytes.toString())
            context.contentResolver.query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                args,
                null
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.TITLE)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                val durCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                while (cursor.moveToNext()) {
                    val candDur = cursor.getLong(durCol)
                    val durMatches = remote.durationMs <= 0L || candDur <= 0L || abs(candDur - remote.durationMs) <= 1000L
                    if (!durMatches) continue
                    val id = cursor.getLong(idCol)
                    val uri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id)
                    val title = cursor.getString(titleCol)?.takeIf { it.isNotBlank() }
                        ?: cursor.getString(nameCol)?.substringBeforeLast('.')
                        ?: "Local Copy"
                    candidates.add(Triple(uri, title, candDur))
                }
            }
        }
        for ((uri, title, candDur) in candidates) {
            val localFp = runCatching { compute(context, uri, candDur) }.getOrNull() ?: continue
            if (compare(localFp, remote) == JamFileMatchResult.MATCH_EXACT) {
                return@withContext uri to title
            }
        }
        null
    }
}
