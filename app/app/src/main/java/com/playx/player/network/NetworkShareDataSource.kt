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
    private var currentUri: Uri? = null
    private var client: SMBClient? = null
    private var connection: Connection? = null
    private var session: Session? = null
    private var share: DiskShare? = null
    private var file: File? = null
    private var position: Long = 0L
    private var bytesRemaining: Long = C.LENGTH_UNSET.toLong()
    private var opened = false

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
            val totalLen = remoteFile.fileInformation.standardInformation.endOfFile
            position = dataSpec.position
            if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
                bytesRemaining = dataSpec.length
            } else {
                bytesRemaining = (totalLen - position).coerceAtLeast(0L)
            }
            client = smbClient
            connection = conn
            session = sess
            share = disk
            file = remoteFile
            currentUri = uri
            opened = true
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

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT
        val remoteFile = file ?: return C.RESULT_END_OF_INPUT
        val toRead = if (bytesRemaining == C.LENGTH_UNSET.toLong()) {
            length
        } else {
            minOf(length.toLong(), bytesRemaining).toInt()
        }
        val readCount = remoteFile.read(buffer, position, offset, toRead)
        if (readCount <= 0) return C.RESULT_END_OF_INPUT
        position += readCount
        if (bytesRemaining != C.LENGTH_UNSET.toLong()) {
            bytesRemaining -= readCount
        }
        bytesTransferred(readCount)
        return readCount
    }

    override fun getUri(): Uri? = currentUri

    override fun close() {
        currentUri = null
        if (opened) {
            opened = false
            transferEnded()
        }
        runCatching { file?.close() }
        runCatching { share?.close() }
        runCatching { session?.close() }
        runCatching { connection?.close() }
        runCatching { client?.close() }
        file = null
        share = null
        session = null
        connection = null
        client = null
    }
}
