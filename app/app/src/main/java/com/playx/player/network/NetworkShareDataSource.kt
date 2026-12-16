package com.playx.player.network

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.connection.Connection
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.DiskShare
import com.hierynomus.smbj.share.File
import java.io.IOException
import java.util.EnumSet
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Unified Media3 [DataSource.Factory] routing:
 * - `gxsmb://serverId/share/path` -> seekable [SmbMediaDataSource]
 * - `http(s)://...` matching a saved WebDAV server -> injects Basic Auth from [NetworkCredentialStore]
 * - Everything else -> [DefaultDataSource.Factory] (covers local files, content://, DLNA HTTP URLs).
 */
@OptIn(UnstableApi::class)
class NetworkShareDataSourceFactory(
    private val context: Context,
    private val baseHttpFactory: DefaultHttpDataSource.Factory
) : DataSource.Factory {
    private val defaultFactory = DefaultDataSource.Factory(context, baseHttpFactory)

    override fun createDataSource(): DataSource = RoutingDataSource(
        context = context.applicationContext,
        baseHttpFactory = baseHttpFactory,
        defaultDataSource = defaultFactory.createDataSource()
    )

    private class RoutingDataSource(
        private val context: Context,
        private val baseHttpFactory: DefaultHttpDataSource.Factory,
        private val defaultDataSource: DataSource
    ) : DataSource {
        private var active: DataSource? = null

        override fun addTransferListener(transferListener: androidx.media3.datasource.TransferListener) {
            defaultDataSource.addTransferListener(transferListener)
        }

        override fun open(dataSpec: DataSpec): Long {
            val uri = dataSpec.uri
            val chosen: DataSource = when {
                uri.scheme == "gxsmb" -> SmbMediaDataSource(context)
                else -> {
                    val webdav = NetworkServerRepository.findMatchingWebDavForUri(context, uri)
                    val authHeader = webdav?.let { srv ->
                        val cred = NetworkCredentialStore.loadCredential(context, srv.id)
                        val u = cred?.first?.ifBlank { srv.username } ?: srv.username
                        val p = cred?.second ?: ""
                        buildBasicAuthHeader(u, p)
                    }
                    if (authHeader != null) {
                        val authed = baseHttpFactory.createDataSource()
                        authed.setRequestProperty("Authorization", authHeader)
                        authed
                    } else {
                        defaultDataSource
                    }
                }
            }
            active = chosen
            return chosen.open(dataSpec)
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            return active?.read(buffer, offset, length) ?: C.RESULT_END_OF_INPUT
        }

        override fun getUri(): Uri? = active?.uri

        override fun close() {
            runCatching { active?.close() }
            active = null
        }
    }
}

@OptIn(UnstableApi::class)
private class SmbMediaDataSource(
    private val context: Context
) : BaseDataSource(/* isNetwork = */ true) {
    companion object {
        private const val BLOCK_BYTES = 512 * 1024
        private const val PREFETCH_BLOCKS = 6
        private const val MAX_CACHED_BLOCKS = 16
        private const val BLOCK_WAIT_TIMEOUT_NS = 15_000_000_000L
    }

    private var currentUri: Uri? = null
    private var client: SMBClient? = null
    private var connection: Connection? = null
    private var session: Session? = null
    private var share: DiskShare? = null
    private var file: File? = null
    private var totalLen: Long = 0L
    private var position: Long = 0L
    private var bytesRemaining: Long = C.LENGTH_UNSET.toLong()
    private var opened = false

    private val cacheLock = ReentrantLock()
    private val blockReady = cacheLock.newCondition()
    private val blocks = object : LinkedHashMap<Long, ByteArray>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, ByteArray>?): Boolean {
            return size > MAX_CACHED_BLOCKS
        }
    }
    private var desiredBlockIdx: Long = 0L
    private var readerError: IOException? = null
    @Volatile
    private var closedFlag = false
    private var readerThread: Thread? = null

    override fun open(dataSpec: DataSpec): Long {
        val uri = dataSpec.uri
        val parsed = parseSmbStreamUri(uri) ?: throw IOException("Invalid SMB URI: $uri")
        val (serverId, shareName, relPath) = parsed
        val server = NetworkServerRepository.findById(context, serverId)
            ?: throw IOException("Unknown SMB server: $serverId")

        transferInitializing(dataSpec)
        val smbClient = NetworkShareClients.createSmbClient()
        try {
            val port = if (server.port > 0) server.port else 445
            val conn = smbClient.connect(server.host.trim(), port)
            val sess = conn.authenticate(NetworkShareClients.authContextFor(context, server))
            val disk = sess.connectShare(shareName) as? DiskShare
                ?: throw IOException("SMB share $shareName is not a file share")
            val remoteFile = disk.openFile(
                relPath,
                EnumSet.of(AccessMask.GENERIC_READ),
                null,
                SMB2ShareAccess.ALL,
                SMB2CreateDisposition.FILE_OPEN,
                null
            )
            val fileEnd = remoteFile.fileInformation.standardInformation.endOfFile
            totalLen = fileEnd
            position = dataSpec.position
            bytesRemaining = if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
                dataSpec.length
            } else {
                (fileEnd - position).coerceAtLeast(0L)
            }
            client = smbClient
            connection = conn
            session = sess
            share = disk
            file = remoteFile
            currentUri = uri
            opened = true
            closedFlag = false
            cacheLock.withLock {
                blocks.clear()
                readerError = null
                desiredBlockIdx = (position / BLOCK_BYTES.toLong()).coerceAtLeast(0L)
            }
            startReaderThread(remoteFile, fileEnd)
            transferStarted(dataSpec)
            return if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
                dataSpec.length
            } else {
                bytesRemaining
            }
        } catch (e: Exception) {
            close()
            if (e is IOException) throw e
            throw IOException("SMB open failed: ${e.message}", e)
        }
    }

    private fun startReaderThread(remoteFile: File, fileEnd: Long) {
        val worker = Thread({
            val scratch = ByteArray(BLOCK_BYTES)
            while (!closedFlag) {
                val targetBlock: Long? = cacheLock.withLock {
                    while (!closedFlag) {
                        var candidate: Long? = null
                        val base = desiredBlockIdx
                        for (ahead in 0..PREFETCH_BLOCKS) {
                            val idx = base + ahead.toLong()
                            val start = idx * BLOCK_BYTES.toLong()
                            if (start >= fileEnd) break
                            if (!blocks.containsKey(idx)) {
                                candidate = idx
                                break
                            }
                        }
                        if (candidate != null) return@withLock candidate
                        blockReady.await(250L, TimeUnit.MILLISECONDS)
                    }
                    null
                }
                if (targetBlock == null || closedFlag) break

                val startOffset = targetBlock * BLOCK_BYTES.toLong()
                if (startOffset >= fileEnd) continue
                val expected = minOf(BLOCK_BYTES.toLong(), fileEnd - startOffset).toInt()
                try {
                    var filled = 0
                    while (filled < expected && !closedFlag) {
                        val n = remoteFile.read(scratch, startOffset + filled, filled, expected - filled)
                        if (n <= 0) break
                        filled += n
                    }
                    if (closedFlag) break
                    val data = scratch.copyOf(filled)
                    cacheLock.withLock {
                        blocks[targetBlock] = data
                        blockReady.signalAll()
                    }
                } catch (e: Exception) {
                    if (closedFlag) break
                    cacheLock.withLock {
                        readerError = (e as? IOException) ?: IOException("SMB read failed: ${e.message}", e)
                        blockReady.signalAll()
                    }
                    break
                }
            }
        }, "GxSmbPrefetch")
        worker.isDaemon = true
        worker.start()
        readerThread = worker
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemaining == 0L || position >= totalLen) return C.RESULT_END_OF_INPUT
        if (file == null) return C.RESULT_END_OF_INPUT

        val toRead = if (bytesRemaining == C.LENGTH_UNSET.toLong()) {
            length
        } else {
            minOf(length.toLong(), bytesRemaining).toInt()
        }
        val blockIdx = position / BLOCK_BYTES.toLong()
        val inBlockOffset = (position - blockIdx * BLOCK_BYTES.toLong()).toInt()
        val deadline = System.nanoTime() + BLOCK_WAIT_TIMEOUT_NS

        var blockData: ByteArray? = null
        cacheLock.withLock {
            if (desiredBlockIdx != blockIdx) {
                desiredBlockIdx = blockIdx
                blockReady.signalAll()
            }
            while (!closedFlag) {
                val hit = blocks[blockIdx]
                if (hit != null) {
                    blockData = hit
                    // Kick prefetcher forward whenever playback advances into a cached block.
                    blockReady.signalAll()
                    break
                }
                readerError?.let { err -> throw err }
                val remNs = deadline - System.nanoTime()
                if (remNs <= 0L) {
                    throw IOException("SMB read timed out at offset $position")
                }
                blockReady.awaitNanos(minOf(remNs, 250_000_000L))
            }
        }

        val data = blockData ?: return C.RESULT_END_OF_INPUT
        if (inBlockOffset >= data.size) return C.RESULT_END_OF_INPUT
        val copied = minOf(toRead, data.size - inBlockOffset)
        System.arraycopy(data, inBlockOffset, buffer, offset, copied)
        position += copied
        if (bytesRemaining != C.LENGTH_UNSET.toLong()) {
            bytesRemaining -= copied
        }
        bytesTransferred(copied)
        return copied
    }

    override fun getUri(): Uri? = currentUri

    override fun close() {
        currentUri = null
        closedFlag = true
        cacheLock.withLock {
            blocks.clear()
            blockReady.signalAll()
        }
        runCatching { file?.close() }
        runCatching { share?.close() }
        runCatching { session?.close() }
        runCatching { connection?.close() }
        runCatching { client?.close() }
        runCatching { readerThread?.join(300L) }
        readerThread = null
        file = null
        share = null
        session = null
        connection = null
        client = null
        if (opened) {
            opened = false
            transferEnded()
        }
    }
}
