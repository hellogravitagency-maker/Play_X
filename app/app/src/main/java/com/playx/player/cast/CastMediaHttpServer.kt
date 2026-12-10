package com.playx.player.cast

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.playx.player.jam.player.HostStreamChunkStore
import com.playx.player.jam.player.readHostVideoChunk
import com.playx.player.model.SubtitleCue
import com.playx.player.subtitles.WhisperSubtitleGenerator
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.min

data class HttpByteRange(val startInclusive: Long, val endInclusive: Long)

interface CastMediaSource {
    val fileSizeBytes: Long
    val mimeType: String
    val displayFilename: String
    fun readRange(offsetBytes: Long, lengthBytes: Int): ByteArray?
}

/**
 * Local HTTP/1.1 byte-range server for Chromecast playback, reusing
 * [readHostVideoChunk] from [com.playx.player.jam.player.HostStreamTransport].
 */
class CastMediaHttpServer {
    private var serverSocket: ServerSocket? = null
    private var executor: ExecutorService? = null

    @Volatile
    private var running = false

    @Volatile
    private var activeToken: String = ""

    @Volatile
    private var activeSource: CastMediaSource? = null

    @Volatile
    private var activeVttBytes: ByteArray? = null

    val port: Int
        get() = serverSocket?.localPort ?: -1

    fun start(
        source: CastMediaSource,
        subtitleCues: List<SubtitleCue> = emptyList(),
        advertisedHost: String = resolveLocalLanIpv4Address(),
        bindPort: Int = 0
    ): Pair<String, String?> {
        stop()
        val token = generateRandomToken()
        activeToken = token
        activeSource = source
        activeVttBytes = if (subtitleCues.isNotEmpty()) {
            formatCuesAsWebVtt(subtitleCues).toByteArray(Charsets.UTF_8)
        } else {
            null
        }

        val ss = ServerSocket(bindPort, 16, InetAddress.getByName("0.0.0.0"))
        serverSocket = ss
        running = true
        val pool = Executors.newCachedThreadPool { r ->
            Thread(r, "GxCastHttpServer").apply { isDaemon = true }
        }
        executor = pool
        pool.execute {
            while (running && !ss.isClosed) {
                val client = runCatching { ss.accept() }.getOrNull() ?: break
                pool.execute { handleClient(client) }
            }
        }

        val safeName = Uri.encode(source.displayFilename.ifBlank { "video.mp4" })
        val mediaUrl = "http://$advertisedHost:${ss.localPort}/cast/$token/$safeName"
        val subUrl = if (activeVttBytes != null) {
            "http://$advertisedHost:${ss.localPort}/cast/$token/subtitles.vtt"
        } else {
            null
        }
        return mediaUrl to subUrl
    }

    fun stop() {
        running = false
        activeToken = ""
        activeSource = null
        activeVttBytes = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        executor?.shutdownNow()
        executor = null
    }

    private fun handleClient(socket: Socket) {
        socket.use { sock ->
            sock.soTimeout = 15_000
            val input = BufferedInputStream(sock.getInputStream())
            val out = sock.getOutputStream()
            val req = readHttpRequestHeaders(input) ?: return
            val parts = req.requestLine.split(' ')
            if (parts.size < 2) {
                writeSimpleResponse(out, 400, "Bad Request")
                return
            }
            val method = parts[0].uppercase(Locale.US)
            if (method != "GET" && method != "HEAD" && method != "OPTIONS") {
                writeSimpleResponse(out, 405, "Method Not Allowed")
                return
            }
            if (method == "OPTIONS") {
                out.write(
                    (
                        "HTTP/1.1 204 No Content\r\n" +
                            "Access-Control-Allow-Origin: *\r\n" +
                            "Access-Control-Allow-Methods: GET, HEAD, OPTIONS\r\n" +
                            "Access-Control-Allow-Headers: Range\r\n" +
                            "Connection: close\r\n\r\n"
                        ).toByteArray(Charsets.US_ASCII)
                )
                out.flush()
                return
            }

            val rawPath = parts[1].substringBefore('?')
            val expectedPrefix = "/cast/$activeToken/"
            if (activeToken.isBlank() || !rawPath.startsWith(expectedPrefix)) {
                writeSimpleResponse(out, 404, "Not Found")
                return
            }

            if (rawPath.endsWith("/subtitles.vtt")) {
                val vtt = activeVttBytes
                if (vtt == null) {
                    writeSimpleResponse(out, 404, "Not Found")
                } else {
                    val hdr = "HTTP/1.1 200 OK\r\n" +
                        "Content-Type: text/vtt; charset=utf-8\r\n" +
                        "Content-Length: ${vtt.size}\r\n" +
                        "Access-Control-Allow-Origin: *\r\n" +
                        "Connection: close\r\n\r\n"
                    out.write(hdr.toByteArray(Charsets.US_ASCII))
                    if (method != "HEAD") {
                        out.write(vtt)
                    }
                    out.flush()
                }
                return
            }

            val src = activeSource ?: run {
                writeSimpleResponse(out, 404, "Not Found")
                return
            }
            val total = src.fileSizeBytes
            if (total <= 0L) {
                writeSimpleResponse(out, 500, "Unknown stream size")
                return
            }

            val rangeHeader = req.headers["range"]
            if (rangeHeader != null) {
                val range = parseHttpRangeHeader(rangeHeader, total)
                if (range == null) {
                    out.write(
                        (
                            "HTTP/1.1 416 Range Not Satisfiable\r\n" +
                                "Content-Range: bytes */$total\r\n" +
                                "Access-Control-Allow-Origin: *\r\n" +
                                "Connection: close\r\n\r\n"
                            ).toByteArray(Charsets.US_ASCII)
                    )
                    out.flush()
                    return
                }
                val contentLength = (range.endInclusive - range.startInclusive) + 1L
                val hdr = "HTTP/1.1 206 Partial Content\r\n" +
                    "Content-Type: ${src.mimeType}\r\n" +
                    "Accept-Ranges: bytes\r\n" +
                    "Content-Range: bytes ${range.startInclusive}-${range.endInclusive}/$total\r\n" +
                    "Content-Length: $contentLength\r\n" +
                    "Access-Control-Allow-Origin: *\r\n" +
                    "Connection: close\r\n\r\n"
                out.write(hdr.toByteArray(Charsets.US_ASCII))
                if (method != "HEAD") {
                    streamRange(out, src, range.startInclusive, contentLength)
                }
                out.flush()
            } else {
                val hdr = "HTTP/1.1 200 OK\r\n" +
                    "Content-Type: ${src.mimeType}\r\n" +
                    "Accept-Ranges: bytes\r\n" +
                    "Content-Length: $total\r\n" +
                    "Access-Control-Allow-Origin: *\r\n" +
                    "Connection: close\r\n\r\n"
                out.write(hdr.toByteArray(Charsets.US_ASCII))
                if (method != "HEAD") {
                    streamRange(out, src, 0L, total)
                }
                out.flush()
            }
        }
    }

    private fun streamRange(
        out: OutputStream,
        source: CastMediaSource,
        startOffset: Long,
        length: Long
    ) {
        var remaining = length
        var offset = startOffset
        val chunkSize = HostStreamChunkStore.DEFAULT_CHUNK_BYTES
        while (remaining > 0L && running) {
            val reqLen = min(chunkSize.toLong(), remaining).toInt()
            val bytes = source.readRange(offset, reqLen) ?: break
            if (bytes.isEmpty()) break
            out.write(bytes)
            offset += bytes.size.toLong()
            remaining -= bytes.size.toLong()
        }
    }

    private data class ParsedHttpRequest(val requestLine: String, val headers: Map<String, String>)

    private fun readHttpRequestHeaders(input: BufferedInputStream): ParsedHttpRequest? {
        val buf = ByteArrayOutputStream()
        var prev = -1
        while (buf.size() < 16 * 1024) {
            val b = input.read()
            if (b == -1) break
            buf.write(b)
            if (buf.size() >= 4) {
                val arr = buf.toByteArray()
                val n = arr.size
                if (arr[n - 4] == '\r'.code.toByte() &&
                    arr[n - 3] == '\n'.code.toByte() &&
                    arr[n - 2] == '\r'.code.toByte() &&
                    arr[n - 1] == '\n'.code.toByte()
                ) {
                    break
                }
            }
            if (prev == '\n'.code && b == '\n'.code) break
            prev = b
        }
        val text = buf.toString(Charsets.US_ASCII.name())
        val lines = text.split("\r\n", "\n").filter { it.isNotEmpty() }
        if (lines.isEmpty()) return null
        val hdrs = LinkedHashMap<String, String>()
        for (i in 1 until lines.size) {
            val idx = lines[i].indexOf(':')
            if (idx > 0) {
                val k = lines[i].substring(0, idx).trim().lowercase(Locale.US)
                val v = lines[i].substring(idx + 1).trim()
                hdrs[k] = v
            }
        }
        return ParsedHttpRequest(lines[0], hdrs)
    }

    private fun writeSimpleResponse(out: OutputStream, code: Int, reason: String) {
        val body = reason.toByteArray(Charsets.US_ASCII)
        val hdr = "HTTP/1.1 $code $reason\r\n" +
            "Content-Type: text/plain\r\n" +
            "Content-Length: ${body.size}\r\n" +
            "Connection: close\r\n\r\n"
        out.write(hdr.toByteArray(Charsets.US_ASCII))
        out.write(body)
        out.flush()
    }

    companion object {
        private val rng = SecureRandom()

        fun generateRandomToken(): String {
            val b = ByteArray(16)
            rng.nextBytes(b)
            return b.joinToString("") { "%02x".format(it) }
        }

        fun parseHttpRangeHeader(header: String, totalSize: Long): HttpByteRange? {
            if (totalSize <= 0L) return null
            val trimmed = header.trim()
            if (!trimmed.startsWith("bytes=", ignoreCase = true)) return null
            val spec = trimmed.substringAfter('=').substringBefore(',').trim()
            val dash = spec.indexOf('-')
            if (dash < 0) return null
            val startStr = spec.substring(0, dash).trim()
            val endStr = spec.substring(dash + 1).trim()

            return if (startStr.isEmpty()) {
                val suffix = endStr.toLongOrNull() ?: return null
                if (suffix <= 0L) return null
                val start = (totalSize - suffix).coerceAtLeast(0L)
                HttpByteRange(start, totalSize - 1L)
            } else {
                val start = startStr.toLongOrNull() ?: return null
                if (start < 0L || start >= totalSize) return null
                val end = if (endStr.isEmpty()) {
                    totalSize - 1L
                } else {
                    val parsedEnd = endStr.toLongOrNull() ?: return null
                    if (parsedEnd < start) return null
                    min(parsedEnd, totalSize - 1L)
                }
                HttpByteRange(start, end)
            }
        }

        fun formatCuesAsWebVtt(cues: List<SubtitleCue>): String = buildString {
            append("WEBVTT\n\n")
            cues.forEach { cue ->
                append(WhisperSubtitleGenerator.formatSrtTimestamp(cue.startMs).replace(',', '.'))
                append(" --> ")
                append(WhisperSubtitleGenerator.formatSrtTimestamp(cue.endMs.coerceAtLeast(cue.startMs + 200L)).replace(',', '.'))
                append('\n')
                append(cue.text.trim()).append("\n\n")
            }
        }

        fun resolveLocalLanIpv4Address(): String {
            runCatching {
                val interfaces = NetworkInterface.getNetworkInterfaces()
                while (interfaces != null && interfaces.hasMoreElements()) {
                    val nif = interfaces.nextElement()
                    if (!nif.isUp || nif.isLoopback) continue
                    val addrs = nif.inetAddresses
                    while (addrs.hasMoreElements()) {
                        val addr = addrs.nextElement()
                        if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                            return addr.hostAddress ?: continue
                        }
                    }
                }
            }
            return "127.0.0.1"
        }

        /** Builds a [CastMediaSource] backed directly by `HostStreamTransport.readHostVideoChunk`. */
        fun fromContentUri(context: Context, uri: Uri, title: String): CastMediaSource? {
            val streamId = "cast_${System.nanoTime()}"
            val mime = resolveMimeType(context, uri)
            val fileSize = resolveSizeBytes(context, uri)
            if (fileSize <= 0L) return null
            val filename = resolveFilename(context, uri, title, mime)
            return object : CastMediaSource {
                override val fileSizeBytes: Long = fileSize
                override val mimeType: String = mime
                override val displayFilename: String = filename

                override fun readRange(offsetBytes: Long, lengthBytes: Int): ByteArray? {
                    if (uri.scheme == "file" && !uri.path.isNullOrBlank()) {
                        val f = File(uri.path!!)
                        if (f.isFile) {
                            FileInputStream(f).channel.use { ch ->
                                val size = ch.size()
                                if (offsetBytes >= size) return null
                                ch.position(offsetBytes)
                                val count = min(lengthBytes.toLong(), size - offsetBytes).toInt()
                                val buf = java.nio.ByteBuffer.allocate(count)
                                while (buf.hasRemaining()) {
                                    if (ch.read(buf) < 0) break
                                }
                                return buf.array().copyOf(buf.position())
                            }
                        }
                    }
                    return readHostVideoChunk(
                        context = context,
                        uri = uri,
                        streamId = streamId,
                        offsetBytes = offsetBytes,
                        lengthBytes = lengthBytes.coerceIn(1, HostStreamChunkStore.MAX_CHUNK_BYTES),
                        expectedStreamId = streamId
                    )?.data
                }
            }
        }

        private fun resolveMimeType(context: Context, uri: Uri): String {
            val resolved = runCatching { context.contentResolver.getType(uri) }.getOrNull()
            if (!resolved.isNullOrBlank() && resolved.startsWith("video/")) return resolved
            val path = uri.toString().lowercase(Locale.US)
            return when {
                path.endsWith(".mkv") -> "video/x-matroska"
                path.endsWith(".webm") -> "video/webm"
                path.endsWith(".mov") -> "video/quicktime"
                else -> "video/mp4"
            }
        }

        private fun resolveSizeBytes(context: Context, uri: Uri): Long {
            if (uri.scheme == "file" && !uri.path.isNullOrBlank()) {
                val f = File(uri.path!!)
                if (f.isFile) return f.length()
            }
            return runCatching {
                context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                    pfd.statSize.takeIf { it > 0L } ?: FileInputStream(pfd.fileDescriptor).channel.size()
                } ?: -1L
            }.getOrDefault(-1L)
        }

        private fun resolveFilename(context: Context, uri: Uri, title: String, mime: String): String {
            runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val name = c.getString(0)
                        if (!name.isNullOrBlank()) return name
                    }
                }
            }
            val ext = when {
                mime.contains("matroska") -> "mkv"
                mime.contains("webm") -> "webm"
                else -> "mp4"
            }
            val cleanTitle = title.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "gx_video" }
            return if (cleanTitle.contains('.')) cleanTitle else "$cleanTitle.$ext"
        }
    }
}
