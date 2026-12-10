package com.playx.player.network

import android.content.Context
import android.net.Uri
import android.util.Base64
import com.hierynomus.msfscc.fileinformation.FileIdBothDirectoryInformation
import com.hierynomus.mssmb2.SMB2Dialect
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.share.DiskShare
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLDecoder
import java.util.concurrent.TimeUnit

private val VIDEO_EXTS = setOf(
    "mp4", "mkv", "webm", "mov", "avi", "m4v", "ts", "m2ts", "flv", "wmv", "3gp", "mpg", "mpeg"
)

internal fun isVideoFileName(name: String): Boolean {
    val ext = name.substringAfterLast('.', "").lowercase()
    return ext in VIDEO_EXTS
}

fun buildSmbStreamUri(serverId: String, share: String, relPath: String): String {
    val cleanShare = Uri.encode(share.trim().trim('\\', '/'))
    val encodedPath = relPath.trim().trim('/', '\\')
        .split('/', '\\')
        .filter { it.isNotEmpty() }
        .joinToString("/") { Uri.encode(it) }
    return if (encodedPath.isEmpty()) {
        "gxsmb://$serverId/$cleanShare"
    } else {
        "gxsmb://$serverId/$cleanShare/$encodedPath"
    }
}

fun parseSmbStreamUri(uri: Uri): Triple<String, String, String>? {
    if (uri.scheme != "gxsmb") return null
    val serverId = uri.host?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val segs = uri.pathSegments
    if (segs.isEmpty()) return null
    val share = segs.first()
    val relPath = segs.drop(1).joinToString("\\")
    return Triple(serverId, share, relPath)
}

fun buildWebDavUrl(server: NetworkServerConfig, relPath: String): String {
    val rawHost = server.host.trim()
    val share = server.share.trim().trim('/')
    val rel = relPath.trim().trim('/')
    if (rawHost.startsWith("http://") || rawHost.startsWith("https://")) {
        val base = rawHost.trimEnd('/')
        val sb = StringBuilder(base)
        if (share.isNotEmpty() && !base.endsWith("/$share")) sb.append('/').append(share)
        if (rel.isNotEmpty()) sb.append('/').append(rel)
        return sb.toString()
    }
    val scheme = if (server.useTls) "https" else "http"
    val defPort = server.protocol.resolvedDefaultPort(server.useTls)
    val hostPort = if (server.port <= 0 || server.port == defPort) rawHost else "$rawHost:${server.port}"
    val sb = StringBuilder("$scheme://$hostPort")
    if (share.isNotEmpty()) sb.append('/').append(share)
    if (rel.isNotEmpty()) sb.append('/').append(rel)
    if (share.isEmpty() && rel.isEmpty()) sb.append('/')
    return sb.toString()
}

fun buildBasicAuthHeader(username: String, password: String): String? {
    if (username.isEmpty() && password.isEmpty()) return null
    val token = Base64.encodeToString("$username:$password".toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
    return "Basic $token"
}

object NetworkShareClients {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()

    fun createSmbClient(): SMBClient {
        val cfg = SmbConfig.builder()
            .withDialects(
                SMB2Dialect.SMB_3_1_1,
                SMB2Dialect.SMB_3_0_2,
                SMB2Dialect.SMB_3_0,
                SMB2Dialect.SMB_2_1,
                SMB2Dialect.SMB_2_0_2
            )
            .withTimeout(8_000L, TimeUnit.MILLISECONDS)
            .withSoTimeout(10_000L, TimeUnit.MILLISECONDS)
            .build()
        return SMBClient(cfg)
    }

    fun authContextFor(
        context: Context,
        server: NetworkServerConfig
    ): AuthenticationContext {
        val cred = NetworkCredentialStore.loadCredential(context, server.id)
        val user = cred?.first?.ifBlank { server.username } ?: server.username
        val pass = cred?.second ?: ""
        return if (user.isBlank() && pass.isEmpty()) {
            AuthenticationContext.anonymous()
        } else {
            AuthenticationContext(user.trim(), pass.toCharArray(), null)
        }
    }

    suspend fun browseServer(
        context: Context,
        server: NetworkServerConfig,
        pathOrId: String
    ): Result<List<NetworkEntry>> = withContext(Dispatchers.IO) {
        runCatching {
            when (server.protocol) {
                NetworkProtocol.SMB -> browseSmb(context, server, pathOrId)
                NetworkProtocol.WEBDAV -> browseWebDav(context, server, pathOrId)
                NetworkProtocol.DLNA -> browseDlna(server, pathOrId)
            }
        }
    }

    private fun browseSmb(
        context: Context,
        server: NetworkServerConfig,
        relPath: String
    ): List<NetworkEntry> {
        val share = server.share.trim().trim('\\', '/')
        require(share.isNotEmpty()) { "Enter the SMB share name in server settings (e.g. Media)." }
        val auth = authContextFor(context, server)
        val client = createSmbClient()
        client.use { c ->
            val port = if (server.port > 0) server.port else 445
            val conn = c.connect(server.host.trim(), port)
            conn.use { connection ->
                val session = connection.authenticate(auth)
                session.use { s ->
                    val disk = s.connectShare(share) as? DiskShare
                        ?: error("Connected share '$share' is not a file share.")
                    val cleanRel = relPath.trim().trim('/', '\\').replace('/', '\\')
                    val list: List<FileIdBothDirectoryInformation> = disk.list(cleanRel)
                    val entries = mutableListOf<NetworkEntry>()
                    for (info in list) {
                        val name = info.fileName ?: continue
                        if (name == "." || name == ".." || name.startsWith(".")) continue
                        val isDir = (info.fileAttributes and 0x10L) != 0L
                        if (!isDir && !isVideoFileName(name)) continue
                        val childRel = if (cleanRel.isEmpty()) name else "$cleanRel/$name"
                        entries.add(
                            NetworkEntry(
                                name = name,
                                pathOrId = childRel,
                                isDir = isDir,
                                sizeBytes = if (isDir) 0L else info.endOfFile.coerceAtLeast(0L),
                                streamUrl = if (isDir) "" else buildSmbStreamUri(server.id, share, childRel)
                            )
                        )
                    }
                    return entries.sortedWith(compareByDescending<NetworkEntry> { it.isDir }.thenBy { it.name.lowercase() })
                }
            }
        }
    }

    private fun browseWebDav(
        context: Context,
        server: NetworkServerConfig,
        relPath: String
    ): List<NetworkEntry> {
        val url = buildWebDavUrl(server, relPath)
        val rootUrl = buildWebDavUrl(server, "")
        val propfindXml = """<?xml version="1.0" encoding="utf-8" ?>
<D:propfind xmlns:D="DAV:">
  <D:prop>
    <D:displayname/>
    <D:resourcetype/>
    <D:getcontentlength/>
  </D:prop>
</D:propfind>"""
        val reqBuilder = Request.Builder()
            .url(url)
            .method("PROPFIND", propfindXml.toRequestBody("application/xml; charset=utf-8".toMediaType()))
            .header("Depth", "1")
        val cred = NetworkCredentialStore.loadCredential(context, server.id)
        val user = cred?.first?.ifBlank { server.username } ?: server.username
        val pass = cred?.second ?: ""
        buildBasicAuthHeader(user, pass)?.let { reqBuilder.header("Authorization", it) }

        val xml = httpClient.newCall(reqBuilder.build()).execute().use { resp ->
            if (!resp.isSuccessful) error("WebDAV returned HTTP ${resp.code}")
            resp.body?.string().orEmpty()
        }
        return parseWebDavPropfindXml(xml, url, rootUrl)
    }

    private fun browseDlna(server: NetworkServerConfig, objectId: String): List<NetworkEntry> {
        val controlUrl = if (server.share.isNotBlank()) {
            server.share.trim()
        } else {
            "http://${server.host.trim()}:${server.port}/ctl/ContentDir"
        }
        val cleanObj = objectId.ifBlank { "0" }
        val soap = """<?xml version="1.0" encoding="utf-8"?>
<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
  <s:Body>
    <u:Browse xmlns:u="urn:schemas-upnp-org:service:ContentDirectory:1">
      <ObjectID>$cleanObj</ObjectID>
      <BrowseFlag>BrowseDirectChildren</BrowseFlag>
      <Filter>*</Filter>
      <StartingIndex>0</StartingIndex>
      <RequestedCount>500</RequestedCount>
      <SortCriteria></SortCriteria>
    </u:Browse>
  </s:Body>
</s:Envelope>"""
        val req = Request.Builder()
            .url(controlUrl)
            .post(soap.toRequestBody("text/xml; charset=\"utf-8\"".toMediaType()))
            .header("SOAPAction", "\"urn:schemas-upnp-org:service:ContentDirectory:1#Browse\"")
            .build()
        val body = httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("DLNA Browse returned HTTP ${resp.code}")
            resp.body?.string().orEmpty()
        }
        val resultRaw = extractXmlBlocks(body, "Result").firstOrNull() ?: body
        return parseDidlLiteXml(xmlUnescape(resultRaw))
    }

    fun parseWebDavPropfindXml(xml: String, requestUrl: String, rootUrl: String): List<NetworkEntry> {
        val origin = originOfUrl(requestUrl)
        val reqPathNorm = pathOfUrl(requestUrl).trimEnd('/')
        val rootPathNorm = pathOfUrl(rootUrl).trimEnd('/')
        val out = mutableListOf<NetworkEntry>()

        for (block in extractXmlBlocks(xml, "response")) {
            val rawHref = extractXmlBlocks(block, "href").firstOrNull()?.let(::xmlUnescape)?.trim() ?: continue
            val resolved = when {
                rawHref.startsWith("http://") || rawHref.startsWith("https://") -> rawHref
                rawHref.startsWith("/") -> "$origin$rawHref"
                else -> "${requestUrl.trimEnd('/')}/$rawHref"
            }
            val itemPathNorm = pathOfUrl(resolved).trimEnd('/')
            if (itemPathNorm == reqPathNorm) continue
            val isDir = extractXmlBlocks(block, "collection").isNotEmpty()
            val display = extractXmlBlocks(block, "displayname").firstOrNull()
                ?.let(::xmlUnescape)?.trim()?.takeIf { it.isNotEmpty() }
                ?: runCatching {
                    URLDecoder.decode(itemPathNorm.substringAfterLast('/'), "UTF-8")
                }.getOrDefault(itemPathNorm.substringAfterLast('/'))
            if (display.startsWith(".")) continue
            if (!isDir && !isVideoFileName(display) && !isVideoFileName(itemPathNorm)) continue
            val sizeBytes = extractXmlBlocks(block, "getcontentlength").firstOrNull()
                ?.trim()?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
            val relPath = itemPathNorm.removePrefix(rootPathNorm).trimStart('/')
            val relDecoded = runCatching { URLDecoder.decode(relPath, "UTF-8") }.getOrDefault(relPath)
            out.add(
                NetworkEntry(
                    name = display,
                    pathOrId = relDecoded,
                    isDir = isDir,
                    sizeBytes = if (isDir) 0L else sizeBytes,
                    streamUrl = if (isDir) "" else resolved
                )
            )
        }
        return out.sortedWith(compareByDescending<NetworkEntry> { it.isDir }.thenBy { it.name.lowercase() })
    }

    fun parseDidlLiteXml(didlXml: String): List<NetworkEntry> {
        val out = mutableListOf<NetworkEntry>()
        for ((openTag, inner) in extractOpenTagsAndBodies(didlXml, "container")) {
            val id = extractAttr(openTag, "id") ?: continue
            if (id.isEmpty()) continue
            val title = extractXmlBlocks(inner, "title").firstOrNull()
                ?.let(::xmlUnescape)?.trim()?.takeIf { it.isNotEmpty() } ?: "Folder $id"
            out.add(NetworkEntry(name = title, pathOrId = id, isDir = true, sizeBytes = 0L, streamUrl = ""))
        }
        for ((_, inner) in extractOpenTagsAndBodies(didlXml, "item")) {
            val title = extractXmlBlocks(inner, "title").firstOrNull()
                ?.let(::xmlUnescape)?.trim()?.takeIf { it.isNotEmpty() } ?: "Video"
            val itemClass = extractXmlBlocks(inner, "class").firstOrNull().orEmpty()
            var streamUrl = ""
            var sizeBytes = 0L
            for ((resOpen, resBody) in extractOpenTagsAndBodies(inner, "res")) {
                val protoInfo = extractAttr(resOpen, "protocolInfo").orEmpty()
                val candidate = xmlUnescape(resBody.trim())
                if (candidate.startsWith("http://") || candidate.startsWith("https://")) {
                    val isVideoProto = protoInfo.contains("video/") || itemClass.contains("videoItem") ||
                        isVideoFileName(title) || isVideoFileName(candidate)
                    if (streamUrl.isEmpty() || isVideoProto) {
                        streamUrl = candidate
                        sizeBytes = extractAttr(resOpen, "size")?.toLongOrNull() ?: 0L
                        if (isVideoProto) break
                    }
                }
            }
            if (streamUrl.isEmpty()) continue
            if (itemClass.isNotEmpty() && !itemClass.contains("video") && !isVideoFileName(streamUrl)) continue
            out.add(NetworkEntry(name = title, pathOrId = streamUrl, isDir = false, sizeBytes = sizeBytes, streamUrl = streamUrl))
        }
        return out.sortedWith(compareByDescending<NetworkEntry> { it.isDir }.thenBy { it.name.lowercase() })
    }
}

internal fun xmlUnescape(s: String): String = s
    .replace("&amp;", "&")
    .replace("&lt;", "<")
    .replace("&gt;", ">")
    .replace("&quot;", "\"")
    .replace("&apos;", "'")

internal fun originOfUrl(url: String): String {
    val schemeEnd = url.indexOf("://")
    if (schemeEnd < 0) return ""
    val slash = url.indexOf('/', schemeEnd + 3)
    return if (slash < 0) url else url.substring(0, slash)
}

internal fun pathOfUrl(url: String): String {
    val schemeEnd = url.indexOf("://")
    if (schemeEnd < 0) return if (url.startsWith('/')) url else "/$url"
    val slash = url.indexOf('/', schemeEnd + 3)
    return if (slash < 0) "/" else url.substring(slash)
}

internal fun parseHostAndPort(url: String, fallbackPort: Int): Pair<String, Int> {
    val authority = url.substringAfter("://", url).substringBefore('/')
    val colon = authority.lastIndexOf(':')
    if (colon > 0) {
        val port = authority.substring(colon + 1).toIntOrNull()
        if (port != null) return authority.substring(0, colon) to port
    }
    return authority to fallbackPort
}

internal fun extractXmlBlocks(xml: String, localTag: String): List<String> {
    val out = mutableListOf<String>()
    val lower = xml.lowercase()
    val target = localTag.lowercase()
    var cursor = 0
    while (cursor < lower.length) {
        val lt = lower.indexOf('<', cursor)
        if (lt < 0) break
        val nextCh = lower.getOrNull(lt + 1)
        if (nextCh == null || nextCh == '/' || nextCh == '?' || nextCh == '!') {
            cursor = lt + 1
            continue
        }
        var nameEnd = lt + 1
        while (nameEnd < lower.length && !lower[nameEnd].isWhitespace() && lower[nameEnd] != '>' && lower[nameEnd] != '/') {
            nameEnd++
        }
        val local = lower.substring(lt + 1, nameEnd).substringAfterLast(':')
        if (local != target) {
            cursor = lt + 1
            continue
        }
        val gt = lower.indexOf('>', lt)
        if (gt < 0) break
        if (lower.substring(lt, gt).trimEnd().endsWith('/')) {
            out.add("")
            cursor = gt + 1
            continue
        }
        val contentStart = gt + 1
        var searchFrom = contentStart
        var foundEnd: Pair<Int, Int>? = null
        while (true) {
            val cPos = lower.indexOf("</", searchFrom)
            if (cPos < 0) break
            val closeGt = lower.indexOf('>', cPos + 2)
            if (closeGt < 0) break
            val closeLocal = lower.substring(cPos + 2, closeGt).trim().substringAfterLast(':')
            if (closeLocal == target) {
                foundEnd = cPos to (closeGt + 1)
                break
            }
            searchFrom = closeGt + 1
        }
        if (foundEnd != null) {
            out.add(xml.substring(contentStart, foundEnd.first))
            cursor = foundEnd.second
        } else {
            cursor = gt + 1
        }
    }
    return out
}

internal fun extractOpenTagsAndBodies(xml: String, localTag: String): List<Pair<String, String>> {
    val out = mutableListOf<Pair<String, String>>()
    val lower = xml.lowercase()
    val target = localTag.lowercase()
    var cursor = 0
    while (cursor < lower.length) {
        val lt = lower.indexOf('<', cursor)
        if (lt < 0) break
        var nameEnd = lt + 1
        while (nameEnd < lower.length && !lower[nameEnd].isWhitespace() && lower[nameEnd] != '>' && lower[nameEnd] != '/') {
            nameEnd++
        }
        val local = lower.substring(lt + 1, nameEnd).substringAfterLast(':')
        if (local != target) {
            cursor = lt + 1
            continue
        }
        val gt = lower.indexOf('>', lt)
        if (gt < 0) break
        val openTag = xml.substring(lt, gt + 1)
        val closeNeedle = "</$target>"
        val closePos = lower.indexOf(closeNeedle, gt + 1)
        if (closePos >= 0) {
            out.add(openTag to xml.substring(gt + 1, closePos))
            cursor = closePos + closeNeedle.length
        } else {
            cursor = gt + 1
        }
    }
    return out
}

internal fun extractAttr(openTag: String, attrName: String): String? {
    val dq = "$attrName=\""
    val idx = openTag.indexOf(dq)
    if (idx >= 0) {
        val end = openTag.indexOf('"', idx + dq.length)
        if (end >= 0) return xmlUnescape(openTag.substring(idx + dq.length, end))
    }
    val sq = "$attrName='"
    val idx2 = openTag.indexOf(sq)
    if (idx2 >= 0) {
        val end2 = openTag.indexOf('\'', idx2 + sq.length)
        if (end2 >= 0) return xmlUnescape(openTag.substring(idx2 + sq.length, end2))
    }
    return null
}
