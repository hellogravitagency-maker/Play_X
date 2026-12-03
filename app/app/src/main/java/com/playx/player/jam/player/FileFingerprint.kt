package com.playx.player.jam.player

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.playx.player.jam.domain.FileFingerprintPayload
import com.playx.player.jam.domain.JamFileMatchResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.security.MessageDigest
import kotlin.math.abs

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
}
