package com.playx.player.jam.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import com.playx.player.jam.domain.StreamChunkDataPayload
import com.playx.player.jam.domain.StreamChunkReqPayload
import java.io.FileInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.math.min

/**
 * Mode B (Host-Stream) chunk buffer and Media3 DataSource.
 * Stores AEAD-decrypted chunks received over WebRTC/Relay DataChannels and serves random-access reads.
 */
class HostStreamChunkStore(
    val streamId: String,
    val fileSizeBytes: Long,
    val chunkSizeBytes: Int = DEFAULT_CHUNK_BYTES
) {
    companion object {
        const val DEFAULT_CHUNK_BYTES: Int = 65_536
        const val CHUNK_WAIT_TIMEOUT_MS: Long = 12_000L
    }

    private val lock = ReentrantLock()
    private val dataArrived = lock.newCondition()
    private val chunks = HashMap<Long, ByteArray>()
    private val inFlightOffsets = HashMap<Long, Long>()
    private var totalBufferedBytes: Long = 0L
    private var eofEndOffset: Long = if (fileSizeBytes > 0L) fileSizeBytes else Long.MAX_VALUE
    private var eofSeen: Boolean = false
    private var closed: Boolean = false

    fun bufferedByteCount(): Long = lock.withLock { totalBufferedBytes }

    fun chunkCount(): Int = lock.withLock { chunks.size }

    fun onChunkReceived(chunk: StreamChunkDataPayload) {
        if (chunk.streamId != streamId) return
        val safeChunkSize = chunkSizeBytes.coerceAtLeast(1).toLong()
        val chunkIdx = chunk.offsetBytes / safeChunkSize
        lock.withLock {
            if (closed) return
            if (!chunks.containsKey(chunkIdx)) {
                chunks[chunkIdx] = chunk.data
                totalBufferedBytes += chunk.data.size.toLong()
            }
            inFlightOffsets.remove(chunk.offsetBytes)
            val chunkEnd = chunk.offsetBytes + chunk.data.size.toLong()
            if (chunk.eof) {
                eofSeen = true
                eofEndOffset = min(eofEndOffset, chunkEnd)
            }
            dataArrived.signalAll()
        }
    }

    fun close() {
        lock.withLock {
            closed = true
            dataArrived.signalAll()
        }
    }

    /**
     * Reads up to [length] bytes at [offset] into [target] starting at [dstOffset].
     * Requests missing chunks on demand (with 1-chunk read-ahead) and blocks until available or EOF/timeout.
     * Returns -1 on EOF or close.
     */
    fun readAt(
        offset: Long,
        target: ByteArray,
        dstOffset: Int,
        length: Int,
        requestChunk: (Long, Int) -> Unit
    ): Int {
        if (length <= 0) return 0
        if (offset < 0L) return -1

        val safeChunkSize = chunkSizeBytes.coerceAtLeast(1)
        val chunkIdx = offset / safeChunkSize.toLong()
        val chunkStart = chunkIdx * safeChunkSize.toLong()
        val inChunkOffset = (offset - chunkStart).toInt()
        val deadlineNs = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(CHUNK_WAIT_TIMEOUT_MS)

        var pendingRequests: List<Long>
        var chunkBytes: ByteArray? = null

        lock.withLock {
            while (true) {
                if (closed) return -1
                val limit = if (fileSizeBytes > 0L) min(fileSizeBytes, eofEndOffset) else eofEndOffset
                if (offset >= limit) return -1
                if (eofSeen && offset >= eofEndOffset) return -1

                val existing = chunks[chunkIdx]
                if (existing != null) {
                    chunkBytes = existing
                    break
                }

                val nowMs = System.currentTimeMillis()
                val reqs = ArrayList<Long>(2)
                val lastReq = inFlightOffsets[chunkStart]
                if (lastReq == null || nowMs - lastReq > 2_000L) {
                    inFlightOffsets[chunkStart] = nowMs
                    reqs.add(chunkStart)
                }
                val nextStart = chunkStart + safeChunkSize.toLong()
                val nextIdx = chunkIdx + 1L
                val totalKnown = if (fileSizeBytes > 0L) fileSizeBytes else eofEndOffset
                if (nextStart < totalKnown && !chunks.containsKey(nextIdx)) {
                    val lastNext = inFlightOffsets[nextStart]
                    if (lastNext == null || nowMs - lastNext > 2_000L) {
                        inFlightOffsets[nextStart] = nowMs
                        reqs.add(nextStart)
                    }
                }
                pendingRequests = reqs

                // Release lock while emitting network requests, then wait cleanly.
                if (pendingRequests.isNotEmpty()) {
                    lock.unlock()
                    try {
                        for (reqOffset in pendingRequests) {
                            requestChunk(reqOffset, safeChunkSize)
                        }
                    } finally {
                        lock.lock()
                    }
                    // Re-check immediately in case synchronous callback delivered chunk.
                    val afterReq = chunks[chunkIdx]
                    if (afterReq != null) {
                        chunkBytes = afterReq
                        break
                    }
                }

                val remainingNs = deadlineNs - System.nanoTime()
                if (remainingNs <= 0L) {
                    return -1
                }
                val waitNs = min(remainingNs, TimeUnit.MILLISECONDS.toNanos(250L))
                dataArrived.awaitNanos(waitNs)
            }
        }

        val data = chunkBytes ?: return -1
        if (inChunkOffset >= data.size) {
            return -1
        }
        val toCopy = min(length, data.size - inChunkOffset)
        System.arraycopy(data, inChunkOffset, target, dstOffset, toCopy)
        return toCopy
    }
}

@OptIn(UnstableApi::class)
class HostStreamDataSource(
    private val store: HostStreamChunkStore,
    private val requestChunk: (Long, Int) -> Unit
) : BaseDataSource(/* isNetwork = */ true) {

    private var uri: Uri? = null
    private var readPosition: Long = 0L
    private var bytesRemaining: Long = C.LENGTH_UNSET.toLong()
    private var opened: Boolean = false

    override fun open(dataSpec: DataSpec): Long {
        uri = dataSpec.uri
        readPosition = dataSpec.position
        transferInitializing(dataSpec)

        val totalSize = store.fileSizeBytes
        if (totalSize > 0L && dataSpec.position > totalSize) {
            throw IOException("Seek position beyond Mode B stream length")
        }

        bytesRemaining = when {
            dataSpec.length != C.LENGTH_UNSET.toLong() -> dataSpec.length
            totalSize > 0L -> (totalSize - dataSpec.position).coerceAtLeast(0L)
            else -> C.LENGTH_UNSET.toLong()
        }

        opened = true
        transferStarted(dataSpec)
        return bytesRemaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT

        val maxRead = if (bytesRemaining != C.LENGTH_UNSET.toLong()) {
            min(length.toLong(), bytesRemaining).toInt()
        } else {
            length
        }
        if (maxRead <= 0) return C.RESULT_END_OF_INPUT

        val bytesRead = store.readAt(readPosition, buffer, offset, maxRead, requestChunk)
        if (bytesRead <= 0) {
            return C.RESULT_END_OF_INPUT
        }
        readPosition += bytesRead.toLong()
        if (bytesRemaining != C.LENGTH_UNSET.toLong()) {
            bytesRemaining -= bytesRead.toLong()
        }
        bytesTransferred(bytesRead)
        return bytesRead
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        uri = null
        if (opened) {
            opened = false
            transferEnded()
        }
    }
}

@OptIn(UnstableApi::class)
class HostStreamDataSourceFactory(
    private val store: HostStreamChunkStore,
    private val requestChunk: (Long, Int) -> Unit
) : DataSource.Factory {
    override fun createDataSource(): DataSource = HostStreamDataSource(store, requestChunk)
}

/**
 * Reads a bounded slice of the host's selected local video URI for Mode B chunk serving.
 * Strictly rejects out-of-range offsets, non-positive lengths, or mismatched stream IDs.
 */
fun readHostVideoChunk(
    context: Context,
    uri: Uri,
    streamId: String,
    offsetBytes: Long,
    lengthBytes: Int = HostStreamChunkStore.DEFAULT_CHUNK_BYTES,
    expectedStreamId: String? = null
): StreamChunkDataPayload? {
    if (expectedStreamId != null && streamId != expectedStreamId) return null
    if (offsetBytes < 0L || lengthBytes <= 0) return null
    val safeLen = lengthBytes.coerceIn(1, HostStreamChunkStore.DEFAULT_CHUNK_BYTES)
    return runCatching {
        context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
            FileInputStream(pfd.fileDescriptor).channel.use { channel ->
                val totalSize = channel.size()
                if (offsetBytes >= totalSize) {
                    return@use null
                }
                channel.position(offsetBytes)
                val expected = min(safeLen.toLong(), totalSize - offsetBytes).toInt()
                val buf = ByteBuffer.allocate(expected)
                while (buf.hasRemaining()) {
                    val n = channel.read(buf)
                    if (n < 0) break
                }
                val out = if (buf.position() == expected) buf.array() else buf.array().copyOf(buf.position())
                val eof = (offsetBytes + out.size.toLong()) >= totalSize
                StreamChunkDataPayload(
                    streamId = streamId,
                    offsetBytes = offsetBytes,
                    data = out,
                    eof = eof
                )
            }
        }
    }.getOrNull()
}

/**
 * Host-side round-robin chunk server for Mode B host-stream with 4 MiB DataChannel backpressure
 * and initial 4 MiB upload throughput probing.
 */
class JamFileServer(
    private val highWaterMarkBytes: Long = HIGH_WATER_MARK_BYTES
) {
    companion object {
        const val HIGH_WATER_MARK_BYTES: Long = 4L * 1024L * 1024L // 4 MiB
        const val PROBE_TARGET_BYTES: Long = 4L * 1024L * 1024L // 4 MiB
    }

    private val queueLock = ReentrantLock()
    private val peerQueues = LinkedHashMap<String, ArrayDeque<StreamChunkReqPayload>>()
    private val peerOrder = ArrayList<String>()
    private var rrCursor = 0

    @Volatile
    private var probeStartedAtMs: Long = 0L

    @Volatile
    private var probeBytesSent: Long = 0L

    @Volatile
    var measuredUploadBps: Long = 0L
        private set

    fun enqueueRequest(peerId: String, req: StreamChunkReqPayload) {
        queueLock.withLock {
            val q = peerQueues.getOrPut(peerId) {
                peerOrder.add(peerId)
                ArrayDeque()
            }
            // Deduplicate identical pending requests
            if (q.none { it.offsetBytes == req.offsetBytes && it.streamId == req.streamId }) {
                q.addLast(req)
            }
        }
    }

    fun removePeer(peerId: String) {
        queueLock.withLock {
            peerQueues.remove(peerId)
            peerOrder.remove(peerId)
            if (rrCursor >= peerOrder.size) rrCursor = 0
        }
    }

    fun clear() {
        queueLock.withLock {
            peerQueues.clear()
            peerOrder.clear()
            rrCursor = 0
            probeStartedAtMs = 0L
            probeBytesSent = 0L
            measuredUploadBps = 0L
        }
    }

    fun hasPendingRequests(): Boolean = queueLock.withLock {
        peerQueues.values.any { it.isNotEmpty() }
    }

    /**
     * Pops one request in fair round-robin order for a peer whose `mediaBufferedAmount` is below
     * the 4 MiB high-water mark.
     */
    fun nextEligibleRequest(bufferedAmountProvider: (String) -> Long): Pair<String, StreamChunkReqPayload>? {
        queueLock.withLock {
            if (peerOrder.isEmpty()) return null
            val count = peerOrder.size
            for (step in 0 until count) {
                val idx = (rrCursor + step) % count
                val peerId = peerOrder[idx]
                val q = peerQueues[peerId] ?: continue
                if (q.isEmpty()) continue
                if (bufferedAmountProvider(peerId) >= highWaterMarkBytes) continue
                val req = q.removeFirst()
                rrCursor = (idx + 1) % count
                return peerId to req
            }
            return null
        }
    }

    fun recordBytesSent(bytes: Int, nowMs: Long) {
        if (bytes <= 0) return
        if (probeStartedAtMs == 0L) {
            probeStartedAtMs = nowMs
        }
        probeBytesSent += bytes.toLong()
        val elapsedMs = (nowMs - probeStartedAtMs).coerceAtLeast(1L)
        if (probeBytesSent >= PROBE_TARGET_BYTES || elapsedMs >= 1500L) {
            measuredUploadBps = (probeBytesSent * 8L * 1000L) / elapsedMs
        }
    }
}
