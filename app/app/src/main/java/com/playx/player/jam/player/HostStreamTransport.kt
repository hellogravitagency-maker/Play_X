package com.playx.player.jam.player

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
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
import java.nio.channels.FileChannel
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
        const val FAST_STREAM_CHUNK_BYTES: Int = 262_144
        const val MAX_CHUNK_BYTES: Int = 262_144
        const val CHUNK_WAIT_TIMEOUT_MS: Long = 15_000L
        const val PREFETCH_AHEAD_CHUNKS: Int = 24
        const val MAX_CACHED_CHUNKS: Int = 1024
        const val PINNED_EDGE_CHUNKS: Long = 16L
        const val CHUNK_RETRY_MS: Long = 450L
    }

    private val lock = ReentrantLock()
    private val dataArrived = lock.newCondition()
    private val chunks = HashMap<Long, ByteArray>()
    private val lru = ArrayDeque<Long>()
    private val inFlightOffsets = HashMap<Long, Long>()
    private var totalBufferedBytes: Long = 0L
    private var eofEndOffset: Long = if (fileSizeBytes > 0L) fileSizeBytes else Long.MAX_VALUE
    private var eofSeen: Boolean = false
    private var closed: Boolean = false
    private var onCloseListener: (() -> Unit)? = null

    fun setOnCloseListener(listener: (() -> Unit)?) {
        val alreadyClosed = lock.withLock {
            onCloseListener = listener
            closed
        }
        if (alreadyClosed) {
            listener?.invoke()
        }
    }

    fun bufferedByteCount(): Long = lock.withLock { totalBufferedBytes }

    fun chunkCount(): Int = lock.withLock { chunks.size }

    fun getCachedChunk(offsetBytes: Long): ByteArray? = lock.withLock {
        val safeChunkSize = chunkSizeBytes.coerceAtLeast(1).toLong()
        chunks[offsetBytes / safeChunkSize]
    }

    private fun isPinnedChunk(chunkIdx: Long): Boolean {
        if (chunkIdx < PINNED_EDGE_CHUNKS) return true
        if (fileSizeBytes > 0L) {
            val safeSize = chunkSizeBytes.coerceAtLeast(1).toLong()
            val totalChunks = (fileSizeBytes + safeSize - 1L) / safeSize
            if (totalChunks > PINNED_EDGE_CHUNKS && chunkIdx >= totalChunks - PINNED_EDGE_CHUNKS) {
                return true
            }
        }
        return false
    }

    fun onChunkReceived(chunk: StreamChunkDataPayload) {
        if (chunk.streamId != streamId) return
        val safeChunkSize = chunkSizeBytes.coerceAtLeast(1).toLong()
        val chunkIdx = chunk.offsetBytes / safeChunkSize
        lock.withLock {
            if (closed) return
            if (!chunks.containsKey(chunkIdx)) {
                chunks[chunkIdx] = chunk.data
                totalBufferedBytes += chunk.data.size.toLong()
                if (!isPinnedChunk(chunkIdx)) {
                    lru.addLast(chunkIdx)
                }
                while (chunks.size > MAX_CACHED_CHUNKS) {
                    val evict = lru.removeFirstOrNull() ?: break
                    if (evict != chunkIdx && !isPinnedChunk(evict)) {
                        chunks.remove(evict)?.let { removed ->
                            totalBufferedBytes = (totalBufferedBytes - removed.size.toLong()).coerceAtLeast(0L)
                        }
                    }
                }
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
        val listener = lock.withLock {
            closed = true
            chunks.clear()
            lru.clear()
            dataArrived.signalAll()
            onCloseListener
        }
        listener?.invoke()
    }

    /**
     * Reads up to [length] bytes at [offset] into [target] starting at [dstOffset].
     * Requests missing chunks on demand with a pipelined sliding-window read-ahead and blocks until
     * available or EOF/timeout. Returns -1 on EOF or close.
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
        var chunkSlices: ArrayList<ByteArray>? = null

        lock.withLock {
            while (true) {
                if (closed) return -1
                val limit = if (fileSizeBytes > 0L) min(fileSizeBytes, eofEndOffset) else eofEndOffset
                if (offset >= limit) return -1
                if (eofSeen && offset >= eofEndOffset) return -1

                val existing = chunks[chunkIdx]
                val nowMs = System.currentTimeMillis()
                val reqs = ArrayList<Long>(PREFETCH_AHEAD_CHUNKS + 1)
                val startAhead = if (existing != null) 1 else 0
                for (ahead in startAhead..PREFETCH_AHEAD_CHUNKS) {
                    val idx = chunkIdx + ahead.toLong()
                    val reqOff = idx * safeChunkSize.toLong()
                    if (reqOff >= limit) break
                    if (chunks.containsKey(idx)) continue
                    val lastReq = inFlightOffsets[reqOff]
                    if (lastReq == null || nowMs - lastReq >= CHUNK_RETRY_MS) {
                        inFlightOffsets[reqOff] = nowMs
                        reqs.add(reqOff)
                    }
                }
                pendingRequests = reqs

                // Release lock while emitting network requests
                if (pendingRequests.isNotEmpty()) {
                    lock.unlock()
                    try {
                        for (reqOffset in pendingRequests) {
                            requestChunk(reqOffset, safeChunkSize)
                        }
                    } finally {
                        lock.lock()
                    }
                }

                val available = chunks[chunkIdx]
                if (available != null) {
                    val slices = ArrayList<ByteArray>(2)
                    slices.add(available)
                    var covered = (available.size - inChunkOffset).coerceAtLeast(0)
                    var nextIdx = chunkIdx + 1L
                    var canContinue = available.size == safeChunkSize
                    while (canContinue && covered < length) {
                        val adj = chunks[nextIdx] ?: break
                        slices.add(adj)
                        covered += adj.size
                        canContinue = adj.size == safeChunkSize
                        nextIdx++
                    }
                    chunkSlices = slices
                    break
                }

                val remainingNs = deadlineNs - System.nanoTime()
                if (remainingNs <= 0L) {
                    return -1
                }
                val waitNs = min(remainingNs, TimeUnit.MILLISECONDS.toNanos(250L))
                dataArrived.awaitNanos(waitNs)
            }
        }

        val slices = chunkSlices ?: return -1
        val first = slices[0]
        if (inChunkOffset >= first.size) {
            return -1
        }
        var totalCopied = min(length, first.size - inChunkOffset)
        System.arraycopy(first, inChunkOffset, target, dstOffset, totalCopied)
        for (i in 1 until slices.size) {
            if (totalCopied >= length) break
            val adj = slices[i]
            val take = min(length - totalCopied, adj.size)
            if (take <= 0) break
            System.arraycopy(adj, 0, target, dstOffset + totalCopied, take)
            totalCopied += take
        }
        return totalCopied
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

private object HostFileReadCache {
    private const val READ_AHEAD_BLOCK_BYTES: Int = 1024 * 1024 // 1 MiB sequential read-ahead block
    private val lock = Any()
    private var cachedKey: String? = null
    private var cachedPfd: ParcelFileDescriptor? = null
    private var cachedFis: FileInputStream? = null
    private var cachedChannel: FileChannel? = null
    private var cachedTotalSize: Long = -1L
    private var cachedBlockOffset: Long = -1L
    private var cachedBlockData: ByteArray? = null

    fun clear() {
        synchronized(lock) {
            closeLocked()
        }
    }

    private fun closeLocked() {
        runCatching { cachedChannel?.close() }
        runCatching { cachedFis?.close() }
        runCatching { cachedPfd?.close() }
        cachedKey = null
        cachedPfd = null
        cachedFis = null
        cachedChannel = null
        cachedTotalSize = -1L
        cachedBlockOffset = -1L
        cachedBlockData = null
    }

    private fun ensureOpenLocked(context: Context, uri: Uri, streamId: String): Pair<FileChannel, Long>? {
        val key = "$streamId|$uri"
        val existingCh = cachedChannel
        if (cachedKey == key && existingCh != null && existingCh.isOpen) {
            return existingCh to cachedTotalSize
        }
        closeLocked()
        val pfd = context.contentResolver.openFileDescriptor(uri, "r") ?: return null
        val fis = FileInputStream(pfd.fileDescriptor)
        val ch = fis.channel
        val size = ch.size()
        cachedKey = key
        cachedPfd = pfd
        cachedFis = fis
        cachedChannel = ch
        cachedTotalSize = size
        return ch to size
    }

    fun readChunk(
        context: Context,
        uri: Uri,
        streamId: String,
        offsetBytes: Long,
        safeLen: Int
    ): StreamChunkDataPayload? {
        synchronized(lock) {
            for (attempt in 0..1) {
                try {
                    val (channel, totalSize) = ensureOpenLocked(context, uri, streamId) ?: return null
                    if (offsetBytes >= totalSize) return null
                    val expected = min(safeLen.toLong(), totalSize - offsetBytes).toInt()
                    if (expected <= 0) return null

                    // Serve directly from in-memory 1 MiB read-ahead block when already fetched.
                    val blk = cachedBlockData
                    val blkOff = cachedBlockOffset
                    if (blk != null && blkOff >= 0L && offsetBytes >= blkOff &&
                        (offsetBytes + expected.toLong()) <= (blkOff + blk.size.toLong())
                    ) {
                        val rel = (offsetBytes - blkOff).toInt()
                        val out = blk.copyOfRange(rel, rel + expected)
                        val eof = (offsetBytes + out.size.toLong()) >= totalSize
                        return StreamChunkDataPayload(streamId, offsetBytes, out, eof)
                    }

                    // Otherwise read a full sequential read-ahead block starting at `offsetBytes`
                    // so the next 3-4 sequential chunk requests complete in memory with zero Binder/FD IPC.
                    val blockLen = min(
                        maxOf(expected, READ_AHEAD_BLOCK_BYTES).toLong(),
                        totalSize - offsetBytes
                    ).toInt()
                    channel.position(offsetBytes)
                    val buf = ByteBuffer.allocate(blockLen)
                    while (buf.hasRemaining()) {
                        val n = channel.read(buf)
                        if (n < 0) break
                    }
                    val actualRead = buf.position()
                    if (actualRead <= 0) return null
                    val filledBlock = if (actualRead == blockLen) buf.array() else buf.array().copyOf(actualRead)
                    cachedBlockOffset = offsetBytes
                    cachedBlockData = filledBlock

                    val sliceLen = min(expected, filledBlock.size)
                    val out = if (sliceLen == filledBlock.size) filledBlock else filledBlock.copyOfRange(0, sliceLen)
                    val eof = (offsetBytes + out.size.toLong()) >= totalSize
                    return StreamChunkDataPayload(streamId, offsetBytes, out, eof)
                } catch (_: Throwable) {
                    closeLocked()
                    if (attempt == 1) return null
                }
            }
            return null
        }
    }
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
    val safeLen = lengthBytes.coerceIn(1, HostStreamChunkStore.MAX_CHUNK_BYTES)
    return runCatching {
        HostFileReadCache.readChunk(context, uri, streamId, offsetBytes, safeLen)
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
        HostFileReadCache.clear()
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
