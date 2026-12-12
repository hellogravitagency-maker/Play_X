package com.playx.player.download

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

enum class PlatformKind(val label: String) {
    INSTAGRAM("Instagram"),
    PINTEREST("Pinterest"),
    YOUTUBE("YouTube"),
    TIKTOK("TikTok"),
    X_TWITTER("X / Twitter"),
    FACEBOOK("Facebook"),
    REDDIT("Reddit"),
    VIMEO("Vimeo"),
    HLS_PLAYLIST("HLS Stream"),
    DASH_MANIFEST("DASH Stream"),
    PLAYLIST_FILE("Playlist"),
    DIRECT_VIDEO("Direct Video"),
    WEB_PAGE("Web Link")
}

enum class DownloadQuality(val label: String) {
    BEST("Best"),
    P1080("1080p"),
    P720("720p"),
    P480("480p"),
    AUDIO_ONLY("Audio")
}

data class DetectedPlaylistEntry(
    val title: String,
    val url: String,
    val durationSec: Double? = null,
    val qualityLabel: String? = null,
    val selected: Boolean = true
)

data class UrlInspectionResult(
    val sourceUrl: String,
    val platform: PlatformKind,
    val title: String,
    val isPlaylist: Boolean,
    val directMediaUrl: String?,
    val entries: List<DetectedPlaylistEntry>,
    val note: String? = null
)

enum class LinkDownloadStatus {
    QUEUED,
    RESOLVING,
    DOWNLOADING,
    COMPLETED,
    FAILED,
    CANCELLED
}

data class LinkDownloadJob(
    val id: String,
    val url: String,
    val title: String,
    val platform: PlatformKind,
    val quality: DownloadQuality,
    val status: LinkDownloadStatus,
    val progress: Float,
    val statusText: String,
    val savedUri: Uri? = null,
    val errorMessage: String? = null
)

object PlaylistLinkDetector {

    fun looksLikeHttpUrl(raw: String): Boolean {
        val t = raw.trim().lowercase()
        return t.startsWith("http://") || t.startsWith("https://")
    }

    fun extractFirstHttpUrl(text: String): String? {
        val regex = Regex("""https?://[^\s<>"'\)\]]+""", RegexOption.IGNORE_CASE)
        return regex.find(text)?.value?.trimEnd('.', ',', ';')
    }

    fun classifyUrl(raw: String): PlatformKind {
        val low = raw.trim().lowercase()
        val noQuery = low.substringBefore('?').substringBefore('#')
        return when {
            noQuery.endsWith(".m3u8") -> PlatformKind.HLS_PLAYLIST
            noQuery.endsWith(".mpd") -> PlatformKind.DASH_MANIFEST
            noQuery.endsWith(".m3u") || noQuery.endsWith(".pls") || noQuery.endsWith(".xspf") -> PlatformKind.PLAYLIST_FILE
            noQuery.endsWith(".mp4") || noQuery.endsWith(".mkv") || noQuery.endsWith(".webm") ||
                noQuery.endsWith(".mov") || noQuery.endsWith(".ts") || noQuery.endsWith(".m4v") -> PlatformKind.DIRECT_VIDEO
            "instagram.com" in low || "instagr.am" in low || "cdninstagram.com" in low -> PlatformKind.INSTAGRAM
            "pinterest." in low || "pin.it" in low || "pinimg.com" in low -> PlatformKind.PINTEREST
            "youtube.com" in low || "youtu.be" in low -> PlatformKind.YOUTUBE
            "tiktok.com" in low -> PlatformKind.TIKTOK
            "twitter.com" in low || "x.com" in low || "t.co/" in low -> PlatformKind.X_TWITTER
            "facebook.com" in low || "fb.watch" in low || "fb.com" in low -> PlatformKind.FACEBOOK
            "reddit.com" in low || "redd.it" in low -> PlatformKind.REDDIT
            "vimeo.com" in low -> PlatformKind.VIMEO
            else -> PlatformKind.WEB_PAGE
        }
    }

    fun isProbablePlaylistUrl(raw: String): Boolean {
        val low = raw.trim().lowercase()
        val noQuery = low.substringBefore('?').substringBefore('#')
        return noQuery.endsWith(".m3u") ||
            noQuery.endsWith(".m3u8") ||
            noQuery.endsWith(".mpd") ||
            noQuery.endsWith(".pls") ||
            noQuery.endsWith(".xspf") ||
            "list=" in low ||
            "/playlist" in low ||
            "/album/" in low ||
            "/sets/" in low
    }

    fun resolveRelativeUrl(base: String, rel: String): String {
        val r = rel.trim()
        if (r.startsWith("http://") || r.startsWith("https://")) return r
        if (r.startsWith("//")) {
            val scheme = base.substringBefore("://", "https")
            return "$scheme:$r"
        }
        return runCatching { URL(URL(base), r).toString() }.getOrDefault(r)
    }

    fun parseM3uOrHls(baseUrl: String, body: String): List<DetectedPlaylistEntry> {
        val out = mutableListOf<DetectedPlaylistEntry>()
        var pendingTitle: String? = null
        var pendingDuration: Double? = null
        var pendingQuality: String? = null

        for (rawLine in body.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            if (line.startsWith("#EXTINF:")) {
                val rest = line.removePrefix("#EXTINF:")
                val durPart = rest.substringBefore(',')
                val titlePart = rest.substringAfter(',', "").trim()
                pendingDuration = durPart.trim().split(' ', '\t').firstOrNull()?.toDoubleOrNull()?.takeIf { it > 0.0 }
                if (titlePart.isNotEmpty()) pendingTitle = titlePart
                continue
            }
            if (line.startsWith("#EXT-X-STREAM-INF:")) {
                val attrs = line.removePrefix("#EXT-X-STREAM-INF:")
                var resTag: String? = null
                var bwTag: String? = null
                attrs.split(',').forEach { part ->
                    val p = part.trim()
                    if (p.startsWith("RESOLUTION=")) {
                        resTag = p.removePrefix("RESOLUTION=").trim()
                    } else if (p.startsWith("BANDWIDTH=")) {
                        p.removePrefix("BANDWIDTH=").trim().toLongOrNull()?.let { bps ->
                            bwTag = "${bps / 1000} kbps"
                        }
                    }
                }
                pendingQuality = resTag ?: bwTag
                continue
            }
            if (line.startsWith("#")) continue
            val resolved = resolveRelativeUrl(baseUrl, line)
            val fallbackTitle = pendingQuality?.let { "Stream ($it)" }
                ?: resolved.substringAfterLast('/').substringBefore('?').ifBlank { "Stream Item" }
            out += DetectedPlaylistEntry(
                title = pendingTitle ?: fallbackTitle,
                url = resolved,
                durationSec = pendingDuration,
                qualityLabel = pendingQuality,
                selected = true
            )
            pendingTitle = null
            pendingDuration = null
            pendingQuality = null
            if (out.size >= 250) break
        }
        return out
    }

    fun parsePls(baseUrl: String, body: String): List<DetectedPlaylistEntry> {
        val files = sortedMapOf<Int, String>()
        val titles = mutableMapOf<Int, String>()
        for (rawLine in body.lineSequence()) {
            val idx = rawLine.indexOf('=')
            if (idx <= 0) continue
            val key = rawLine.substring(0, idx).trim().lowercase()
            val value = rawLine.substring(idx + 1).trim()
            when {
                key.startsWith("file") -> key.removePrefix("file").toIntOrNull()?.let { files[it] = resolveRelativeUrl(baseUrl, value) }
                key.startsWith("title") -> key.removePrefix("title").toIntOrNull()?.let { titles[it] = value }
            }
        }
        return files.entries.map { (n, url) ->
            DetectedPlaylistEntry(
                title = titles[n] ?: "Track $n",
                url = url,
                selected = true
            )
        }
    }

    fun parseXspf(baseUrl: String, body: String): List<DetectedPlaylistEntry> {
        val trackRegex = Regex("""<track>([\s\S]*?)</track>""", RegexOption.IGNORE_CASE)
        val locRegex = Regex("""<location>(.*?)</location>""", RegexOption.IGNORE_CASE)
        val titleRegex = Regex("""<title>(.*?)</title>""", RegexOption.IGNORE_CASE)
        return trackRegex.findAll(body).mapIndexedNotNull { i, match ->
            val block = match.groupValues[1]
            val loc = locRegex.find(block)?.groupValues?.getOrNull(1)?.trim() ?: return@mapIndexedNotNull null
            val title = titleRegex.find(block)?.groupValues?.getOrNull(1)?.trim() ?: "Track ${i + 1}"
            DetectedPlaylistEntry(
                title = htmlUnescape(title),
                url = resolveRelativeUrl(baseUrl, htmlUnescape(loc)),
                selected = true
            )
        }.toList()
    }

    fun parseMpdVariants(baseUrl: String, body: String): List<DetectedPlaylistEntry> {
        val repRegex = Regex("""<Representation\b([^>]+)>""", RegexOption.IGNORE_CASE)
        val out = mutableListOf<DetectedPlaylistEntry>()
        for (m in repRegex.findAll(body)) {
            val attrs = m.groupValues[1]
            val w = Regex("""width="(\d+)"""").find(attrs)?.groupValues?.getOrNull(1)
            val h = Regex("""height="(\d+)"""").find(attrs)?.groupValues?.getOrNull(1)
            val bw = Regex("""bandwidth="(\d+)"""").find(attrs)?.groupValues?.getOrNull(1)?.toLongOrNull()?.let { "${it / 1000} kbps" }
            val mime = Regex("""mimeType="([^"]+)"""").find(attrs)?.groupValues?.getOrNull(1).orEmpty()
            if (mime.startsWith("video") || h != null) {
                val quality = when {
                    w != null && h != null -> "${w}x${h}"
                    h != null -> "${h}p"
                    else -> bw
                }
                out += DetectedPlaylistEntry(
                    title = quality?.let { "DASH Video ($it)" } ?: "DASH Stream",
                    url = baseUrl,
                    qualityLabel = quality,
                    selected = true
                )
            }
        }
        return out
    }

    fun extractHtmlVideoCandidates(baseUrl: String, html: String): Pair<String?, List<String>> {
        val title = extractMetaContent(html, "og:title")
            ?: extractMetaContent(html, "twitter:title")
            ?: Regex("""<title[^>]*>(.*?)</title>""", RegexOption.IGNORE_CASE).find(html)?.groupValues?.getOrNull(1)?.let(::htmlUnescape)

        val candidates = linkedSetOf<String>()
        for (metaProp in listOf("og:video:secure_url", "og:video:url", "og:video", "twitter:player:stream")) {
            extractMetaContent(html, metaProp)?.let { raw ->
                val resolved = resolveRelativeUrl(baseUrl, htmlUnescape(raw))
                if (looksLikeHttpUrl(resolved)) candidates += resolved
            }
        }

        // Pinterest `v.pinimg.com/videos/...mp4|.m3u8`
        Regex("""https?:\\?/\\?/v\.pinimg\.com\\?/videos\\?/[^"'\s<\\]+?\.(?:mp4|m3u8)[^"'\s<\\]*""", RegexOption.IGNORE_CASE)
            .findAll(html)
            .forEach { m ->
                val cleaned = htmlUnescape(m.value)
                if (looksLikeHttpUrl(cleaned)) candidates += cleaned
            }

        // Instagram / social JSON keys `"video_url"`, `"contentUrl"`, `"playbackUrl"`
        Regex(""""(?:video_url|contentUrl|playbackUrl)"\s*:\s*"([^"]+)"""")
            .findAll(html)
            .forEach { m ->
                val cleaned = htmlUnescape(m.groupValues[1])
                if (looksLikeHttpUrl(cleaned)) candidates += cleaned
            }

        // HTML5 <video src=...> / <source src=...>
        Regex("""<(?:video|source)\b[^>]*\bsrc=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
            .findAll(html)
            .forEach { m ->
                val resolved = resolveRelativeUrl(baseUrl, htmlUnescape(m.groupValues[1]))
                if (looksLikeHttpUrl(resolved)) candidates += resolved
            }

        return title to candidates.toList()
    }

    private fun extractMetaContent(html: String, propOrName: String): String? {
        val metaRegex = Regex("""<meta\b([^>]+)>""", RegexOption.IGNORE_CASE)
        val propRegex = Regex("""(?:property|name)\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        val contentRegex = Regex("""content\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        for (m in metaRegex.findAll(html)) {
            val attrs = m.groupValues[1]
            val propVal = propRegex.find(attrs)?.groupValues?.getOrNull(1)
            if (propVal != null && propVal.equals(propOrName, ignoreCase = true)) {
                val c = contentRegex.find(attrs)?.groupValues?.getOrNull(1)
                if (!c.isNullOrBlank()) return htmlUnescape(c)
            }
        }
        return null
    }

    fun htmlUnescape(raw: String): String = raw
        .replace("&amp;", "&")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("\\u0026", "&")
        .replace("\\/", "/")
}

class LinkDownloadManager(
    private val context: Context
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _jobs = MutableStateFlow<List<LinkDownloadJob>>(emptyList())
    val jobs: StateFlow<List<LinkDownloadJob>> = _jobs.asStateFlow()

    private val cancelFlags = mutableMapOf<String, AtomicBoolean>()
    private val activeHandles = mutableMapOf<String, Job>()

    suspend fun inspectUrl(url: String, userAgent: String): Result<UrlInspectionResult> = withContext(Dispatchers.IO) {
        runCatching {
            val clean = url.trim()
            require(PlaylistLinkDetector.looksLikeHttpUrl(clean)) { "Enter a valid http:// or https:// link" }
            val platform = PlaylistLinkDetector.classifyUrl(clean)

            if (platform == PlatformKind.DIRECT_VIDEO) {
                val title = clean.substringAfterLast('/').substringBefore('?').ifBlank { "Video" }
                return@runCatching UrlInspectionResult(
                    sourceUrl = clean,
                    platform = platform,
                    title = title,
                    isPlaylist = false,
                    directMediaUrl = clean,
                    entries = listOf(DetectedPlaylistEntry(title = title, url = clean, selected = true))
                )
            }

            val fetched = fetchTextFollowingRedirects(clean, userAgent)
            val finalUrl = fetched.first
            val contentType = fetched.second.lowercase()
            val body = fetched.third

            if (contentType.startsWith("video/")) {
                val title = finalUrl.substringAfterLast('/').substringBefore('?').ifBlank { "Video Stream" }
                return@runCatching UrlInspectionResult(
                    sourceUrl = clean,
                    platform = PlatformKind.DIRECT_VIDEO,
                    title = title,
                    isPlaylist = false,
                    directMediaUrl = finalUrl,
                    entries = listOf(DetectedPlaylistEntry(title = title, url = finalUrl, selected = true))
                )
            }

            if (platform == PlatformKind.HLS_PLAYLIST || platform == PlatformKind.PLAYLIST_FILE || "mpegurl" in contentType || body.trimStart().startsWith("#EXTM3U")) {
                val low = finalUrl.lowercase()
                val entries = when {
                    low.endsWith(".pls") -> PlaylistLinkDetector.parsePls(finalUrl, body)
                    low.endsWith(".xspf") -> PlaylistLinkDetector.parseXspf(finalUrl, body)
                    else -> PlaylistLinkDetector.parseM3uOrHls(finalUrl, body)
                }
                val isPlaylist = entries.size > 1 || (entries.size == 1 && "#EXT-X-TARGETDURATION" !in body)
                val title = finalUrl.substringAfterLast('/').substringBefore('?').ifBlank { "Playlist" }
                return@runCatching UrlInspectionResult(
                    sourceUrl = clean,
                    platform = platform,
                    title = title,
                    isPlaylist = isPlaylist,
                    directMediaUrl = finalUrl,
                    entries = entries
                )
            }

            if (platform == PlatformKind.DASH_MANIFEST || "dash+xml" in contentType) {
                val entries = PlaylistLinkDetector.parseMpdVariants(finalUrl, body)
                val title = finalUrl.substringAfterLast('/').substringBefore('?').ifBlank { "DASH Stream" }
                return@runCatching UrlInspectionResult(
                    sourceUrl = clean,
                    platform = PlatformKind.DASH_MANIFEST,
                    title = title,
                    isPlaylist = entries.size > 1,
                    directMediaUrl = finalUrl,
                    entries = entries
                )
            }

            val (optTitle, candidates) = PlaylistLinkDetector.extractHtmlVideoCandidates(finalUrl, body)
            val title = optTitle?.ifBlank { null } ?: "${platform.label} Video"
            val entries = candidates.mapIndexed { idx, c ->
                DetectedPlaylistEntry(
                    title = if (candidates.size == 1) title else "$title (#${idx + 1})",
                    url = c,
                    selected = true
                )
            }
            UrlInspectionResult(
                sourceUrl = clean,
                platform = platform,
                title = title,
                isPlaylist = entries.size > 1,
                directMediaUrl = candidates.firstOrNull(),
                entries = entries,
                note = if (entries.isEmpty()) "No direct stream found on page (auth-walled or JS-only)." else null
            )
        }
    }

    fun enqueueDownload(
        url: String,
        titleHint: String = "",
        quality: DownloadQuality = DownloadQuality.BEST,
        userAgent: String,
        onCompleted: () -> Unit = {}
    ): String {
        val clean = url.trim()
        val platform = PlaylistLinkDetector.classifyUrl(clean)
        val id = "dl_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}"
        val initialTitle = titleHint.ifBlank {
            clean.substringAfterLast('/').substringBefore('?').ifBlank { platform.label }
        }
        val cancelFlag = AtomicBoolean(false)
        cancelFlags[id] = cancelFlag

        val job = LinkDownloadJob(
            id = id,
            url = clean,
            title = initialTitle,
            platform = platform,
            quality = quality,
            status = LinkDownloadStatus.QUEUED,
            progress = 0f,
            statusText = "Queued"
        )
        _jobs.value = listOf(job) + _jobs.value

        activeHandles[id] = scope.launch {
            updateJob(id) { it.copy(status = LinkDownloadStatus.RESOLVING, progress = 0.03f, statusText = "Resolving…") }
            val tempOut = File(context.cacheDir, "dl_$id.tmp")
            try {
                val resolvedUrl = if (platform == PlatformKind.DIRECT_VIDEO || platform == PlatformKind.HLS_PLAYLIST) {
                    clean
                } else {
                    val inspected = inspectUrl(clean, userAgent).getOrThrow()
                    inspected.directMediaUrl
                        ?: inspected.entries.firstOrNull()?.url
                        ?: error("No downloadable video stream found on ${platform.label}")
                }
                if (cancelFlag.get() || !isActive) error("Cancelled")

                val resolvedKind = PlaylistLinkDetector.classifyUrl(resolvedUrl)
                val ext = if (resolvedKind == PlatformKind.HLS_PLAYLIST) {
                    downloadHlsToFile(id, resolvedUrl, quality, userAgent, tempOut, cancelFlag)
                    "mp4"
                } else {
                    downloadDirectToFile(id, resolvedUrl, userAgent, tempOut, cancelFlag)
                }

                val safeName = sanitizeFilename(initialTitle) + ".$ext"
                val mime = when (ext) {
                    "mkv" -> "video/x-matroska"
                    "webm" -> "video/webm"
                    "mov" -> "video/quicktime"
                    "m4a" -> "audio/mp4"
                    else -> "video/mp4"
                }
                val savedUri = saveFileToMoviesDownloads(tempOut, safeName, mime)
                updateJob(id) {
                    it.copy(
                        status = LinkDownloadStatus.COMPLETED,
                        progress = 1f,
                        statusText = "Completed",
                        savedUri = savedUri
                    )
                }
                withContext(Dispatchers.Main) { onCompleted() }
            } catch (err: Throwable) {
                if (cancelFlag.get() || err is kotlinx.coroutines.CancellationException) {
                    updateJob(id) { it.copy(status = LinkDownloadStatus.CANCELLED, statusText = "Cancelled") }
                } else {
                    updateJob(id) {
                        it.copy(
                            status = LinkDownloadStatus.FAILED,
                            statusText = err.localizedMessage ?: "Download failed",
                            errorMessage = err.localizedMessage
                        )
                    }
                }
            } finally {
                tempOut.delete()
                cancelFlags.remove(id)
                activeHandles.remove(id)
            }
        }
        return id
    }

    fun cancelJob(id: String) {
        cancelFlags[id]?.set(true)
        activeHandles[id]?.cancel()
        updateJob(id) { it.copy(status = LinkDownloadStatus.CANCELLED, statusText = "Cancelled") }
    }

    fun removeJob(id: String) {
        cancelFlags.remove(id)
        activeHandles.remove(id)
        _jobs.value = _jobs.value.filterNot { it.id == id }
    }

    private fun updateJob(id: String, transform: (LinkDownloadJob) -> LinkDownloadJob) {
        _jobs.value = _jobs.value.map { if (it.id == id) transform(it) else it }
    }

    private fun openConnectionFollowingRedirects(
        startUrl: String,
        userAgent: String,
        connectTimeoutMs: Int = 15_000,
        readTimeoutMs: Int = 15_000
    ): HttpURLConnection {
        var currentUrl = startUrl
        repeat(6) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                setRequestProperty("User-Agent", userAgent)
            }
            conn.connect()
            val code = conn.responseCode
            if (code in 300..399) {
                val loc = conn.getHeaderField("Location")?.trim()
                conn.disconnect()
                if (loc.isNullOrBlank()) error("Redirect without Location header ($code)")
                currentUrl = URL(URL(currentUrl), loc).toString()
            } else {
                if (code >= 400) {
                    conn.disconnect()
                    error("HTTP $code while fetching media")
                }
                return conn
            }
        }
        error("Too many redirects")
    }

    private fun fetchTextFollowingRedirects(url: String, userAgent: String): Triple<String, String, String> {
        val conn = openConnectionFollowingRedirects(url, userAgent)
        return try {
            val finalUrl = conn.url.toString()
            val ctype = conn.contentType ?: ""
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            Triple(finalUrl, ctype, body)
        } finally {
            conn.disconnect()
        }
    }

    private fun guessExtension(url: String, contentType: String): String {
        val low = url.substringBefore('?').substringBefore('#').lowercase()
        val ct = contentType.lowercase()
        return when {
            low.endsWith(".mkv") || "matroska" in ct -> "mkv"
            low.endsWith(".webm") || "webm" in ct -> "webm"
            low.endsWith(".mov") || "quicktime" in ct -> "mov"
            low.endsWith(".m4a") || ct.startsWith("audio/") -> "m4a"
            else -> "mp4"
        }
    }

    private fun downloadDirectToFile(
        jobId: String,
        url: String,
        userAgent: String,
        outFile: File,
        cancelFlag: AtomicBoolean
    ): String {
        val conn = openConnectionFollowingRedirects(url, userAgent, connectTimeoutMs = 20_000, readTimeoutMs = 30_000)
        try {
            val total = conn.contentLengthLong
            val ext = guessExtension(conn.url.toString(), conn.contentType ?: "")
            var downloaded = 0L
            val started = System.currentTimeMillis()
            var lastEmit = started
            conn.inputStream.use { input ->
                FileOutputStream(outFile).use { output ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        if (cancelFlag.get()) error("Cancelled")
                        val n = input.read(buf)
                        if (n <= 0) break
                        output.write(buf, 0, n)
                        downloaded += n
                        val now = System.currentTimeMillis()
                        if (now - lastEmit >= 200L) {
                            val elapsedSec = ((now - started).coerceAtLeast(100L)) / 1000.0
                            val mbps = (downloaded / elapsedSec) / (1024.0 * 1024.0)
                            val prog = if (total > 0) (downloaded.toFloat() / total.toFloat()).coerceIn(0.03f, 0.99f) else 0.5f
                            updateJob(jobId) {
                                it.copy(
                                    status = LinkDownloadStatus.DOWNLOADING,
                                    progress = prog,
                                    statusText = "%.1f MB/s".format(mbps)
                                )
                            }
                            lastEmit = now
                        }
                    }
                }
            }
            return ext
        } finally {
            conn.disconnect()
        }
    }

    private fun selectHlsVariant(variants: List<DetectedPlaylistEntry>, quality: DownloadQuality): String? {
        if (variants.isEmpty()) return null
        val targetHeight = when (quality) {
            DownloadQuality.P1080 -> 1080
            DownloadQuality.P720 -> 720
            DownloadQuality.P480 -> 480
            DownloadQuality.BEST, DownloadQuality.AUDIO_ONLY -> null
        }
        val withHeight = variants.mapNotNull { entry ->
            val q = entry.qualityLabel ?: return@mapNotNull null
            val h = q.substringAfter('x', q.removeSuffix("p")).toIntOrNull() ?: return@mapNotNull null
            entry to h
        }
        if (targetHeight != null && withHeight.isNotEmpty()) {
            val capped = withHeight.filter { it.second <= targetHeight }.maxByOrNull { it.second }
            if (capped != null) return capped.first.url
            return withHeight.minByOrNull { it.second }?.first?.url
        }
        return withHeight.maxByOrNull { it.second }?.first?.url ?: variants.firstOrNull()?.url
    }

    private fun downloadHlsToFile(
        jobId: String,
        m3u8Url: String,
        quality: DownloadQuality,
        userAgent: String,
        outFile: File,
        cancelFlag: AtomicBoolean
    ) {
        var (_, _, playlistBody) = fetchTextFollowingRedirects(m3u8Url, userAgent)
        var baseUrl = m3u8Url
        if ("#EXT-X-STREAM-INF" in playlistBody) {
            val variants = PlaylistLinkDetector.parseM3uOrHls(baseUrl, playlistBody)
            val chosen = selectHlsVariant(variants, quality) ?: error("No HLS stream variant found")
            val next = fetchTextFollowingRedirects(chosen, userAgent)
            baseUrl = next.first
            playlistBody = next.third
        }
        val segments = PlaylistLinkDetector.parseM3uOrHls(baseUrl, playlistBody)
        require(segments.isNotEmpty()) { "HLS playlist has no media segments" }
        FileOutputStream(outFile).use { output ->
            segments.forEachIndexed { idx, seg ->
                if (cancelFlag.get()) error("Cancelled")
                val conn = openConnectionFollowingRedirects(seg.url, userAgent, connectTimeoutMs = 15_000, readTimeoutMs = 20_000)
                try {
                    conn.inputStream.use { it.copyTo(output) }
                } finally {
                    conn.disconnect()
                }
                val prog = ((idx + 1).toFloat() / segments.size.toFloat()).coerceIn(0.05f, 0.99f)
                updateJob(jobId) {
                    it.copy(
                        status = LinkDownloadStatus.DOWNLOADING,
                        progress = prog,
                        statusText = "Segment ${idx + 1}/${segments.size}"
                    )
                }
            }
        }
    }

    private fun saveFileToMoviesDownloads(srcFile: File, displayName: String, mimeType: String): Uri {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Video.Media.MIME_TYPE, mimeType)
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/GX-Downloads")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val inserted = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("Could not create MediaStore output")
            resolver.openOutputStream(inserted)?.use { out ->
                srcFile.inputStream().use { it.copyTo(out) }
            }
            values.clear()
            values.put(MediaStore.Video.Media.IS_PENDING, 0)
            resolver.update(inserted, values, null, null)
            return inserted
        }
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "GX-Downloads")
        dir.mkdirs()
        val dotIdx = displayName.lastIndexOf('.')
        val baseStem = if (dotIdx > 0) displayName.substring(0, dotIdx) else displayName
        val extSuffix = if (dotIdx > 0) displayName.substring(dotIdx) else ".mp4"
        var target = File(dir, displayName)
        var n = 1
        while (target.exists() && n < 500) {
            target = File(dir, "$baseStem ($n)$extSuffix")
            n++
        }
        srcFile.copyTo(target, overwrite = false)
        MediaScannerConnection.scanFile(context, arrayOf(target.absolutePath), arrayOf(mimeType), null)
        return Uri.fromFile(target)
    }

    private fun sanitizeFilename(raw: String): String {
        val cleaned = raw.replace(Regex("""[<>:"/\\|?*\u0000-\u001F]"""), "_").trim('.')
        return cleaned.ifBlank { "gx_download" }.take(100)
    }
}
