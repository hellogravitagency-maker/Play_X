package com.playx.player.download

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.AudioEncoderSettings
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

enum class PlatformKind(val label: String) {
    INSTAGRAM("Instagram"),
    PINTEREST("Pinterest"),
    YOUTUBE("YouTube"),
    TIKTOK("TikTok"),
    X_TWITTER("X / Twitter"),
    FACEBOOK("Facebook"),
    REDDIT("Reddit"),
    VIMEO("Vimeo"),
    TWITCH("Twitch"),
    DAILYMOTION("Dailymotion"),
    SOUNDCLOUD("SoundCloud"),
    BILIBILI("Bilibili"),
    THREADS("Threads"),
    SNAPCHAT("Snapchat"),
    HLS_PLAYLIST("HLS Stream"),
    DASH_MANIFEST("DASH Stream"),
    PLAYLIST_FILE("Playlist"),
    DIRECT_VIDEO("Direct Video"),
    DIRECT_AUDIO("Direct Audio"),
    DIRECT_IMAGE("Direct Image"),
    DIRECT_FILE("Direct File"),
    WEB_PAGE("Web Link")
}

enum class MediaAssetKind(val label: String) {
    VIDEO("Video"),
    IMAGE("Image"),
    AUDIO("Audio"),
    FILE("File")
}

data class DetectedAsset(
    val id: String,
    val kind: MediaAssetKind,
    val title: String,
    val url: String,
    val ext: String,
    val mimeType: String? = null,
    val sizeBytes: Long? = null,
    val width: Int? = null,
    val height: Int? = null,
    val thumbnailUrl: String? = null,
    val source: String = "HTML",
    val httpHeaders: Map<String, String> = emptyMap(),
    val selected: Boolean = true
)

enum class DownloadMode(val label: String) {
    VIDEO("Video"),
    AUDIO_ONLY("Audio Only")
}

enum class DownloadQuality(val label: String, val maxHeight: Int?) {
    BEST("Best", null),
    P2160("4K", 2160),
    P1440("1440p", 1440),
    P1080("1080p", 1080),
    P720("720p", 720),
    P480("480p", 480),
    P360("360p", 360),
    AUDIO_ONLY("Audio", null)
}

enum class AudioQualityPreset(
    val label: String,
    val shortLabel: String,
    val bitrateKbps: Int?,
    val subtitle: String
) {
    BEST("Best Audio", "Best", null, "Original / Max"),
    K320("320 kbps · High", "320k", 320, "Studio AAC"),
    K192("192 kbps · Standard", "192k", 192, "Balanced"),
    K128("128 kbps · Compact", "128k", 128, "Light size"),
    K64("64 kbps · Voice", "64k", 64, "Podcast / Speech")
}

enum class AudioOutputFormat(
    val label: String,
    val ext: String,
    val mimeType: String
) {
    M4A("M4A (AAC)", "m4a", "audio/mp4"),
    SOURCE("Original", "m4a", "audio/mp4")
}

data class VideoQualityOption(
    val id: String,
    val label: String,
    val width: Int? = null,
    val height: Int? = null,
    val fps: Int? = null,
    val bitrateKbps: Int? = null,
    val codec: String? = null,
    val ext: String = "mp4",
    val fileSizeBytes: Long? = null,
    val streamUrl: String,
    val audioStreamUrl: String? = null,
    val requiresMuxing: Boolean = false,
    val httpHeaders: Map<String, String> = emptyMap()
) {
    val detailBadge: String
        get() = buildList {
            codec?.takeIf { it.isNotBlank() }?.let { add(it) }
            if (fps != null && fps > 30) add("${fps}fps")
            if (bitrateKbps != null && bitrateKbps > 0) add("$bitrateKbps kbps")
            fileSizeBytes?.takeIf { it > 0L }?.let { add(formatCompactBytes(it)) }
            add(ext.uppercase(Locale.US))
        }.joinToString(" · ")
}

data class AudioQualityOption(
    val id: String,
    val label: String,
    val bitrateKbps: Int? = null,
    val codec: String? = null,
    val ext: String = "m4a",
    val fileSizeBytes: Long? = null,
    val streamUrl: String? = null,
    val language: String? = null,
    val httpHeaders: Map<String, String> = emptyMap()
) {
    val detailBadge: String
        get() = buildList {
            codec?.takeIf { it.isNotBlank() }?.let { add(it) }
            bitrateKbps?.takeIf { it > 0 }?.let { add("$it kbps") }
            language?.takeIf { it.isNotBlank() }?.let { add(it.uppercase(Locale.US)) }
            fileSizeBytes?.takeIf { it > 0L }?.let { add(formatCompactBytes(it)) }
        }.joinToString(" · ")
}

data class DetectedPlaylistEntry(
    val title: String,
    val url: String,
    val durationSec: Double? = null,
    val qualityLabel: String? = null,
    val selected: Boolean = true,
    val thumbnailUrl: String? = null,
    val author: String? = null
)

data class UrlInspectionResult(
    val sourceUrl: String,
    val platform: PlatformKind,
    val title: String,
    val isPlaylist: Boolean,
    val directMediaUrl: String?,
    val entries: List<DetectedPlaylistEntry>,
    val note: String? = null,
    val author: String? = null,
    val durationSec: Double? = null,
    val thumbnailUrl: String? = null,
    val previewAudioUrl: String? = null,
    val httpHeaders: Map<String, String> = emptyMap(),
    val videoQualities: List<VideoQualityOption> = emptyList(),
    val audioQualities: List<AudioQualityOption> = emptyList(),
    val extractorBadge: String = "Universal",
    val detectedAssets: List<DetectedAsset> = emptyList()
)

data class DownloadRequestOptions(
    val url: String,
    val titleHint: String = "",
    val mode: DownloadMode = DownloadMode.VIDEO,
    val quality: DownloadQuality = DownloadQuality.BEST,
    val selectedVideoQuality: VideoQualityOption? = null,
    val audioPreset: AudioQualityPreset = AudioQualityPreset.BEST,
    val selectedAudioQuality: AudioQualityOption? = null,
    val audioFormat: AudioOutputFormat = AudioOutputFormat.M4A,
    val assetKind: MediaAssetKind? = null,
    val httpHeaders: Map<String, String> = emptyMap(),
    val thumbnailUrl: String? = null
)

enum class LinkDownloadStatus {
    QUEUED,
    RESOLVING,
    DOWNLOADING,
    PROCESSING,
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
    val errorMessage: String? = null,
    val mode: DownloadMode = DownloadMode.VIDEO,
    val qualitySummary: String = quality.label,
    val thumbnailUrl: String? = null,
    val isAudio: Boolean = false,
    val assetKind: MediaAssetKind = if (isAudio) MediaAssetKind.AUDIO else MediaAssetKind.VIDEO,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L
)

private fun formatCompactBytes(bytes: Long): String {
    if (bytes <= 0L) return ""
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.0f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
    return String.format(Locale.US, "%.2f GB", mb / 1024.0)
}

object PlaylistLinkDetector {

    private val URL_REGEX = Regex("""https?://[^\s<>"'\)\]\u200B-\u200D\uFEFF]+""", RegexOption.IGNORE_CASE)

    fun looksLikeHttpUrl(raw: String): Boolean {
        val t = raw.trim().lowercase(Locale.US)
        return t.startsWith("http://") || t.startsWith("https://")
    }

    fun extractFirstHttpUrl(text: String): String? {
        return URL_REGEX.find(text)?.value?.trimEnd('.', ',', ';', '!', '?')
    }

    fun extractAllHttpUrls(text: String): List<String> {
        return URL_REGEX.findAll(text)
            .map { it.value.trimEnd('.', ',', ';', '!', '?') }
            .distinct()
            .toList()
    }

    fun normalizeInputUrl(raw: String): String? {
        val trimmed = raw.trim()
        if (looksLikeHttpUrl(trimmed)) return trimmed
        return extractFirstHttpUrl(trimmed)
    }

    /**
     * Normalizes user-entered network stream inputs: supports HTTP(S), RTSP/RTMP/UDP/RTP,
     * shared text snippets containing an HTTP(S) URL, or bare host/IP paths without a scheme.
     */
    fun normalizeStreamUrl(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val low = trimmed.lowercase(Locale.US)
        if (low.startsWith("http://") || low.startsWith("https://") ||
            low.startsWith("rtsp://") || low.startsWith("rtmp://") ||
            low.startsWith("rtmps://") || low.startsWith("udp://") ||
            low.startsWith("rtp://") || low.startsWith("mms://")
        ) {
            return trimmed
        }
        extractFirstHttpUrl(trimmed)?.let { return it }
        if (trimmed.any { it.isWhitespace() }) return null
        val hostCandidate = trimmed.substringBefore('/').substringBefore(':')
        val looksLikeLocalHost = hostCandidate.equals("localhost", ignoreCase = true) ||
            hostCandidate.startsWith("127.") ||
            hostCandidate.startsWith("10.") ||
            hostCandidate.startsWith("192.168.") ||
            Regex("""^172\.(1[6-9]|2\d|3[0-1])\.""").containsMatchIn(hostCandidate)
        val looksLikeDomainOrIp = hostCandidate.contains('.') && !hostCandidate.startsWith(".") && !hostCandidate.endsWith(".")
        return when {
            looksLikeLocalHost -> "http://$trimmed"
            looksLikeDomainOrIp -> "https://$trimmed"
            else -> null
        }
    }

    private val IMAGE_EXTS = setOf("jpg", "jpeg", "png", "webp", "gif", "avif", "svg", "bmp", "ico", "heic", "heif", "tiff", "tif", "jfif")
    private val VIDEO_EXTS = setOf("mp4", "mkv", "webm", "mov", "ts", "m4v", "avi", "flv", "3gp", "ogv", "m3u8", "mpd")
    private val AUDIO_EXTS = setOf("mp3", "m4a", "aac", "opus", "ogg", "flac", "wav", "weba")
    private val FILE_EXTS = setOf("pdf", "zip", "rar", "7z", "tar", "gz", "bz2", "xz", "tgz", "apk", "ipa", "exe", "msi", "dmg", "deb", "rpm", "iso", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "odt", "ods", "csv", "json", "xml", "txt", "md", "epub", "mobi", "srt", "vtt", "ass", "ssa", "torrent", "wasm", "bin")

    fun urlExtLower(raw: String): String {
        val noQuery = raw.trim().substringBefore('?').substringBefore('#').lowercase(Locale.US)
        val seg = noQuery.substringAfterLast('/')
        if ('.' !in seg) return ""
        val ext = seg.substringAfterLast('.')
        return if (ext.length in 1..8 && ext.all { it.isLetterOrDigit() }) ext else ""
    }

    fun classifyAssetKind(url: String, contentType: String? = null): MediaAssetKind? {
        val ct = contentType?.lowercase(Locale.US).orEmpty()
        if (ct.startsWith("image/")) return MediaAssetKind.IMAGE
        if (ct.startsWith("video/") || "mpegurl" in ct || "dash+xml" in ct) return MediaAssetKind.VIDEO
        if (ct.startsWith("audio/")) return MediaAssetKind.AUDIO
        if (ct.startsWith("application/pdf") || "zip" in ct || "octet-stream" in ct ||
            "msword" in ct || "officedocument" in ct || "package-archive" in ct || ct.startsWith("text/csv")
        ) {
            return MediaAssetKind.FILE
        }
        val ext = urlExtLower(url)
        if (ext in VIDEO_EXTS) return MediaAssetKind.VIDEO
        if (ext in IMAGE_EXTS) return MediaAssetKind.IMAGE
        if (ext in AUDIO_EXTS) return MediaAssetKind.AUDIO
        if (ext in FILE_EXTS) return MediaAssetKind.FILE
        val low = url.lowercase(Locale.US)
        if ("format=jpg" in low || "format=jpeg" in low || "format=png" in low || "format=webp" in low || "format=gif" in low) {
            return MediaAssetKind.IMAGE
        }
        return null
    }

    fun classifyUrl(raw: String): PlatformKind {
        val low = raw.trim().lowercase(Locale.US)
        val noQuery = low.substringBefore('?').substringBefore('#')
        val ext = urlExtLower(raw)
        return when {
            noQuery.endsWith(".m3u8") -> PlatformKind.HLS_PLAYLIST
            noQuery.endsWith(".mpd") -> PlatformKind.DASH_MANIFEST
            noQuery.endsWith(".m3u") || noQuery.endsWith(".pls") || noQuery.endsWith(".xspf") -> PlatformKind.PLAYLIST_FILE
            ext in VIDEO_EXTS -> PlatformKind.DIRECT_VIDEO
            ext in AUDIO_EXTS -> PlatformKind.DIRECT_AUDIO
            ext in IMAGE_EXTS -> PlatformKind.DIRECT_IMAGE
            ext in FILE_EXTS -> PlatformKind.DIRECT_FILE
            "instagram.com" in low || "instagr.am" in low || "cdninstagram.com" in low || "ddinstagram.com" in low -> PlatformKind.INSTAGRAM
            "pinterest." in low || "pin.it" in low || "pinimg.com" in low -> PlatformKind.PINTEREST
            "youtube.com" in low || "youtu.be" in low || "youtube-nocookie.com" in low -> PlatformKind.YOUTUBE
            "tiktok.com" in low -> PlatformKind.TIKTOK
            "twitter.com" in low || "x.com" in low || "t.co/" in low || "fxtwitter.com" in low || "vxtwitter.com" in low -> PlatformKind.X_TWITTER
            "facebook.com" in low || "fb.watch" in low || "fb.com" in low -> PlatformKind.FACEBOOK
            "reddit.com" in low || "redd.it" in low || "v.redd.it" in low -> PlatformKind.REDDIT
            "vimeo.com" in low -> PlatformKind.VIMEO
            "twitch.tv" in low -> PlatformKind.TWITCH
            "dailymotion.com" in low || "dai.ly" in low -> PlatformKind.DAILYMOTION
            "soundcloud.com" in low -> PlatformKind.SOUNDCLOUD
            "bilibili.com" in low || "b23.tv" in low -> PlatformKind.BILIBILI
            "threads.net" in low || "threads.com" in low -> PlatformKind.THREADS
            "snapchat.com" in low -> PlatformKind.SNAPCHAT
            else -> PlatformKind.WEB_PAGE
        }
    }

    fun isProbablePlaylistUrl(raw: String): Boolean {
        val low = raw.trim().lowercase(Locale.US)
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

    fun parseHlsMasterDetailed(
        baseUrl: String,
        body: String
    ): Pair<List<VideoQualityOption>, List<AudioQualityOption>> {
        val videoQualities = mutableListOf<VideoQualityOption>()
        val audioQualities = mutableListOf<AudioQualityOption>()
        val audioByGroup = mutableMapOf<String, String>()

        val lines = body.lines()
        var pendingRes: Pair<Int, Int>? = null
        var pendingBwKbps: Int? = null
        var pendingFps: Int? = null
        var pendingCodec: String? = null
        var pendingAudioGroup: String? = null

        for (rawLine in lines) {
            val line = rawLine.trim()
            if (line.startsWith("#EXT-X-MEDIA:")) {
                val attrs = line.removePrefix("#EXT-X-MEDIA:")
                val type = extractHlsAttr(attrs, "TYPE")
                if (type.equals("AUDIO", ignoreCase = true)) {
                    val uri = extractHlsAttr(attrs, "URI")
                    val groupId = extractHlsAttr(attrs, "GROUP-ID").orEmpty()
                    val name = extractHlsAttr(attrs, "NAME") ?: "Audio Track"
                    val lang = extractHlsAttr(attrs, "LANGUAGE")
                    if (!uri.isNullOrBlank()) {
                        val resolved = resolveRelativeUrl(baseUrl, uri)
                        if (groupId.isNotBlank() && groupId !in audioByGroup) {
                            audioByGroup[groupId] = resolved
                        }
                        audioQualities += AudioQualityOption(
                            id = "hls_audio_${audioQualities.size}",
                            label = if (lang != null && !name.contains(lang, ignoreCase = true)) "$name ($lang)" else name,
                            codec = "AAC",
                            ext = "m4a",
                            streamUrl = resolved,
                            language = lang
                        )
                    }
                }
                continue
            }
            if (line.startsWith("#EXT-X-STREAM-INF:")) {
                val attrs = line.removePrefix("#EXT-X-STREAM-INF:")
                val res = extractHlsAttr(attrs, "RESOLUTION")
                pendingRes = res?.let { r ->
                    val w = r.substringBefore('x').toIntOrNull()
                    val h = r.substringAfter('x', "").toIntOrNull()
                    if (w != null && h != null) w to h else null
                }
                pendingBwKbps = extractHlsAttr(attrs, "BANDWIDTH")?.toLongOrNull()?.let { (it / 1000L).toInt() }
                pendingFps = extractHlsAttr(attrs, "FRAME-RATE")?.toDoubleOrNull()?.toInt()
                pendingCodec = extractHlsAttr(attrs, "CODECS")?.let(::friendlyCodecLabel)
                pendingAudioGroup = extractHlsAttr(attrs, "AUDIO")
                continue
            }
            if (line.startsWith("#") || line.isEmpty()) continue
            if (pendingRes != null || pendingBwKbps != null) {
                val resolved = resolveRelativeUrl(baseUrl, line)
                val h = pendingRes?.second
                val w = pendingRes?.first
                val lbl = when {
                    h != null && h >= 2160 -> "4K (${h}p)"
                    h != null -> "${h}p"
                    pendingBwKbps != null -> "${pendingBwKbps} kbps"
                    else -> "Stream ${videoQualities.size + 1}"
                }
                val pairedAudio = pendingAudioGroup?.let { audioByGroup[it] }
                videoQualities += VideoQualityOption(
                    id = "hls_${h ?: pendingBwKbps ?: videoQualities.size}",
                    label = lbl,
                    width = w,
                    height = h,
                    fps = pendingFps,
                    bitrateKbps = pendingBwKbps,
                    codec = pendingCodec ?: "HLS",
                    ext = "mp4",
                    streamUrl = resolved,
                    audioStreamUrl = pairedAudio,
                    requiresMuxing = pairedAudio != null
                )
                pendingRes = null
                pendingBwKbps = null
                pendingFps = null
                pendingCodec = null
                pendingAudioGroup = null
            }
        }
        return videoQualities.sortedByDescending { (it.height ?: 0) * 100_000 + (it.bitrateKbps ?: 0) } to audioQualities
    }

    private fun extractHlsAttr(attrs: String, key: String): String? {
        val quoted = Regex("""\b$key="([^"]*)"""", RegexOption.IGNORE_CASE).find(attrs)?.groupValues?.getOrNull(1)
        if (quoted != null) return quoted
        return Regex("""\b$key=([^,\s]+)""", RegexOption.IGNORE_CASE).find(attrs)?.groupValues?.getOrNull(1)
    }

    fun parsePls(baseUrl: String, body: String): List<DetectedPlaylistEntry> {
        val files = sortedMapOf<Int, String>()
        val titles = mutableMapOf<Int, String>()
        for (rawLine in body.lineSequence()) {
            val idx = rawLine.indexOf('=')
            if (idx <= 0) continue
            val key = rawLine.substring(0, idx).trim().lowercase(Locale.US)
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

    fun parseMpdDetailed(
        baseUrl: String,
        body: String
    ): Pair<List<VideoQualityOption>, List<AudioQualityOption>> {
        val videoQualities = mutableListOf<VideoQualityOption>()
        val audioQualities = mutableListOf<AudioQualityOption>()
        val adaptationRegex = Regex("""<AdaptationSet\b([^>]*)>([\s\S]*?)</AdaptationSet>""", RegexOption.IGNORE_CASE)
        val repBlockRegex = Regex("""<Representation\b([^>]*)>([\s\S]*?)</Representation>|<Representation\b([^>]*)/?>""", RegexOption.IGNORE_CASE)
        val baseUrlRegex = Regex("""<BaseURL>([^<]+)</BaseURL>""", RegexOption.IGNORE_CASE)

        val sets = adaptationRegex.findAll(body).toList()
        if (sets.isEmpty()) {
            // Fallback flat representation scan
            parseMpdVariants(baseUrl, body).forEachIndexed { idx, e ->
                val h = e.qualityLabel?.substringAfter('x')?.removeSuffix("p")?.toIntOrNull()
                videoQualities += VideoQualityOption(
                    id = "dash_$idx",
                    label = e.qualityLabel ?: "DASH",
                    height = h,
                    codec = "DASH",
                    streamUrl = baseUrl
                )
            }
            return videoQualities to audioQualities
        }

        for (setMatch in sets) {
            val setAttrs = setMatch.groupValues[1]
            val setBody = setMatch.groupValues[2]
            val setMime = Regex("""mimeType="([^"]+)"""", RegexOption.IGNORE_CASE).find(setAttrs)?.groupValues?.getOrNull(1).orEmpty()
            val setLang = Regex("""lang="([^"]+)"""", RegexOption.IGNORE_CASE).find(setAttrs)?.groupValues?.getOrNull(1)
            val setContentType = Regex("""contentType="([^"]+)"""", RegexOption.IGNORE_CASE).find(setAttrs)?.groupValues?.getOrNull(1).orEmpty()

            for (rep in repBlockRegex.findAll(setBody)) {
                val attrs = rep.groupValues[1].ifBlank { rep.groupValues[3] }
                val inner = rep.groupValues[2]
                val repMime = Regex("""mimeType="([^"]+)"""", RegexOption.IGNORE_CASE).find(attrs)?.groupValues?.getOrNull(1) ?: setMime
                val codecs = Regex("""codecs="([^"]+)"""", RegexOption.IGNORE_CASE).find(attrs)?.groupValues?.getOrNull(1)
                val bwKbps = Regex("""bandwidth="(\d+)"""", RegexOption.IGNORE_CASE).find(attrs)?.groupValues?.getOrNull(1)?.toLongOrNull()?.let { (it / 1000L).toInt() }
                val w = Regex("""width="(\d+)"""", RegexOption.IGNORE_CASE).find(attrs)?.groupValues?.getOrNull(1)?.toIntOrNull()
                val h = Regex("""height="(\d+)"""", RegexOption.IGNORE_CASE).find(attrs)?.groupValues?.getOrNull(1)?.toIntOrNull()
                val repBase = baseUrlRegex.find(inner)?.groupValues?.getOrNull(1)?.let { resolveRelativeUrl(baseUrl, htmlUnescape(it)) } ?: baseUrl

                val isAudio = repMime.startsWith("audio", ignoreCase = true) || setContentType.equals("audio", ignoreCase = true)
                val isVideo = repMime.startsWith("video", ignoreCase = true) || setContentType.equals("video", ignoreCase = true) || h != null
                if (isAudio) {
                    val label = buildString {
                        append(friendlyCodecLabel(codecs ?: "Audio"))
                        if (bwKbps != null) append(" · $bwKbps kbps")
                    }
                    audioQualities += AudioQualityOption(
                        id = "dash_a_${audioQualities.size}",
                        label = label,
                        bitrateKbps = bwKbps,
                        codec = friendlyCodecLabel(codecs ?: "AAC"),
                        ext = if ("webm" in repMime) "webm" else "m4a",
                        streamUrl = repBase,
                        language = setLang
                    )
                } else if (isVideo) {
                    val label = when {
                        h != null && h >= 2160 -> "4K (${h}p)"
                        h != null -> "${h}p"
                        bwKbps != null -> "${bwKbps} kbps"
                        else -> "DASH"
                    }
                    videoQualities += VideoQualityOption(
                        id = "dash_v_${videoQualities.size}",
                        label = label,
                        width = w,
                        height = h,
                        bitrateKbps = bwKbps,
                        codec = friendlyCodecLabel(codecs ?: "DASH"),
                        ext = if ("webm" in repMime) "webm" else "mp4",
                        streamUrl = repBase
                    )
                }
            }
        }
        val bestAudio = audioQualities.maxByOrNull { it.bitrateKbps ?: 0 }?.streamUrl
        val pairedVideos = videoQualities.map { v ->
            if (bestAudio != null && v.streamUrl != baseUrl && v.streamUrl != bestAudio) {
                v.copy(audioStreamUrl = bestAudio, requiresMuxing = true)
            } else {
                v
            }
        }.sortedByDescending { (it.height ?: 0) * 100_000 + (it.bitrateKbps ?: 0) }
        return pairedVideos to audioQualities.sortedByDescending { it.bitrateKbps ?: 0 }
    }

    fun extractHtmlVideoCandidates(baseUrl: String, html: String): Pair<String?, List<String>> {
        val title = extractMetaContent(html, "og:title")
            ?: extractMetaContent(html, "twitter:title")
            ?: Regex("""<title[^>]*>(.*?)</title>""", RegexOption.IGNORE_CASE).find(html)?.groupValues?.getOrNull(1)?.let(::htmlUnescape)?.trim()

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

        // Social & player JSON keys
        Regex(""""(?:video_url|contentUrl|playbackUrl|playable_url_quality_hd|playable_url|browser_native_hd_url|browser_native_sd_url|hd_src|sd_src|src)"\s*:\s*"(https?:[^"]+)"""")
            .findAll(html)
            .forEach { m ->
                val cleaned = htmlUnescape(m.groupValues[1])
                if (looksLikeHttpUrl(cleaned) && !cleaned.endsWith(".jpg", true) && !cleaned.endsWith(".png", true)) {
                    candidates += cleaned
                }
            }

        // HTML5 <video src=...> / <source src=...>
        Regex("""<(?:video|source)\b[^>]*\bsrc=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
            .findAll(html)
            .forEach { m ->
                val resolved = resolveRelativeUrl(baseUrl, htmlUnescape(m.groupValues[1]))
                if (looksLikeHttpUrl(resolved)) candidates += resolved
            }

        // Fallback scan for direct media URLs embedded in scripts/JSON
        Regex("""https?://[^\s"'<>\\]+\.(?:mp4|m3u8|mpd|webm)(?:\?[^\s"'<>\\]*)?""", RegexOption.IGNORE_CASE)
            .findAll(html)
            .take(16)
            .forEach { m ->
                val cleaned = htmlUnescape(m.value)
                if (looksLikeHttpUrl(cleaned)) candidates += cleaned
            }

        return title to candidates.toList()
    }

    data class HtmlExtractedAssets(
        val title: String?,
        val thumbnailUrl: String?,
        val author: String?,
        val assets: List<DetectedAsset>
    )

    private fun isNoiseImageUrl(url: String): Boolean {
        val low = url.lowercase(Locale.US)
        return low.startsWith("data:") ||
            "1x1." in low ||
            "/1x1" in low ||
            "pixel." in low ||
            "spacer." in low ||
            "blank.gif" in low ||
            "doubleclick.net" in low ||
            "google-analytics.com" in low ||
            "facebook.com/tr" in low
    }

    private fun pickBestSrcsetUrl(baseUrl: String, srcset: String): String? {
        var bestScore = -1.0
        var bestUrl: String? = null
        for (part in srcset.split(',')) {
            val tokens = part.trim().split(Regex("""\s+""")).filter { it.isNotEmpty() }
            val rawUrl = tokens.firstOrNull() ?: continue
            val resolved = resolveRelativeUrl(baseUrl, htmlUnescape(rawUrl))
            if (!looksLikeHttpUrl(resolved)) continue
            val desc = tokens.getOrNull(1)?.lowercase(Locale.US)
            val score = when {
                desc == null -> 1.0
                desc.endsWith("w") -> desc.removeSuffix("w").toDoubleOrNull() ?: 1.0
                desc.endsWith("x") -> (desc.removeSuffix("x").toDoubleOrNull() ?: 1.0) * 1000.0
                else -> 1.0
            }
            if (score >= bestScore) {
                bestScore = score
                bestUrl = resolved
            }
        }
        return bestUrl
    }

    private fun extractTagAttr(attrs: String, key: String): String? {
        return Regex("""\b${Regex.escape(key)}\s*=\s*(?:"([^"]*)"|'([^']*)')""", RegexOption.IGNORE_CASE)
            .find(attrs)
            ?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } }
            ?.takeIf { it.isNotBlank() }
    }

    fun extractHtmlAllAssets(baseUrl: String, html: String): HtmlExtractedAssets {
        val (title, videoCandidates) = extractHtmlVideoCandidates(baseUrl, html)
        val (thumb, author) = extractHtmlThumbnailAndAuthor(baseUrl, html)
        val assets = mutableListOf<DetectedAsset>()
        val seenUrls = linkedSetOf<String>()

        fun pushAsset(
            kind: MediaAssetKind,
            url: String,
            assetTitle: String? = null,
            width: Int? = null,
            height: Int? = null,
            source: String = "HTML",
            cap: Int = 450
        ): Boolean {
            if (assets.size >= cap || !looksLikeHttpUrl(url)) return false
            if (kind == MediaAssetKind.IMAGE && isNoiseImageUrl(url)) return false
            if (!seenUrls.add(url)) return false
            val ext = urlExtLower(url).ifBlank {
                when (kind) {
                    MediaAssetKind.VIDEO -> "mp4"
                    MediaAssetKind.IMAGE -> "jpg"
                    MediaAssetKind.AUDIO -> "mp3"
                    MediaAssetKind.FILE -> "bin"
                }
            }
            val fallbackName = url.substringAfterLast('/').substringBefore('?').substringBefore('#')
                .ifBlank { kind.label }
            val finalTitle = assetTitle?.let(::htmlUnescape)?.trim()?.takeIf { it.isNotEmpty() } ?: fallbackName
            assets += DetectedAsset(
                id = "asset_${assets.size}",
                kind = kind,
                title = finalTitle,
                url = url,
                ext = ext,
                width = width,
                height = height,
                thumbnailUrl = if (kind == MediaAssetKind.IMAGE) url else thumb,
                source = source,
                selected = true
            )
            return true
        }

        videoCandidates.forEachIndexed { idx, v ->
            val lbl = title?.let { if (idx == 0) it else "$it (#${idx + 1})" }
            pushAsset(MediaAssetKind.VIDEO, v, lbl, source = "HTML Video")
        }

        for (metaKey in listOf("og:image:secure_url", "og:image:url", "og:image", "twitter:image:src", "twitter:image")) {
            extractMetaContent(html, metaKey)?.let { raw ->
                pushAsset(MediaAssetKind.IMAGE, resolveRelativeUrl(baseUrl, htmlUnescape(raw)), title, source = "OpenGraph")
            }
        }

        Regex("""<img\b([^>]+)>""", RegexOption.IGNORE_CASE).findAll(html).take(300).forEach { m ->
            val attrs = m.groupValues[1]
            val w = extractTagAttr(attrs, "width")?.toIntOrNull()
            val h = extractTagAttr(attrs, "height")?.toIntOrNull()
            if ((w != null && w <= 2) || (h != null && h <= 2)) return@forEach
            val alt = extractTagAttr(attrs, "alt") ?: extractTagAttr(attrs, "title")
            val srcset = extractTagAttr(attrs, "data-srcset") ?: extractTagAttr(attrs, "srcset")
            var chosen = srcset?.let { pickBestSrcsetUrl(baseUrl, it) }
            if (chosen == null) {
                for (attr in listOf("data-original", "data-src", "data-lazy-src", "data-url", "data-image", "src")) {
                    val raw = extractTagAttr(attrs, attr) ?: continue
                    val resolved = resolveRelativeUrl(baseUrl, htmlUnescape(raw))
                    if (looksLikeHttpUrl(resolved)) {
                        chosen = resolved
                        break
                    }
                }
            }
            if (chosen != null) {
                pushAsset(MediaAssetKind.IMAGE, chosen, alt, w, h, "HTML <img>")
            }
        }

        Regex("""<source\b([^>]+)>""", RegexOption.IGNORE_CASE).findAll(html).take(200).forEach { m ->
            val attrs = m.groupValues[1]
            extractTagAttr(attrs, "srcset")?.let { ss ->
                pickBestSrcsetUrl(baseUrl, ss)?.let { pushAsset(MediaAssetKind.IMAGE, it, source = "HTML <picture>") }
            }
            extractTagAttr(attrs, "src")?.let { s ->
                val resolved = resolveRelativeUrl(baseUrl, htmlUnescape(s))
                classifyAssetKind(resolved)?.let { k -> pushAsset(k, resolved, source = "HTML <source>") }
            }
        }

        Regex("""<video\b([^>]+)>""", RegexOption.IGNORE_CASE).findAll(html).forEach { m ->
            extractTagAttr(m.groupValues[1], "poster")?.let { p ->
                pushAsset(MediaAssetKind.IMAGE, resolveRelativeUrl(baseUrl, htmlUnescape(p)), "Video Poster", source = "Video Poster")
            }
        }

        Regex("""<audio\b([^>]+)>""", RegexOption.IGNORE_CASE).findAll(html).forEach { m ->
            extractTagAttr(m.groupValues[1], "src")?.let { s ->
                pushAsset(MediaAssetKind.AUDIO, resolveRelativeUrl(baseUrl, htmlUnescape(s)), source = "HTML <audio>")
            }
        }

        Regex("""<a\b([^>]+)>""", RegexOption.IGNORE_CASE).findAll(html).take(400).forEach { m ->
            val attrs = m.groupValues[1]
            val href = extractTagAttr(attrs, "href") ?: return@forEach
            val resolved = resolveRelativeUrl(baseUrl, htmlUnescape(href))
            if (!looksLikeHttpUrl(resolved)) return@forEach
            val hasDownload = Regex("""\bdownload\b""", RegexOption.IGNORE_CASE).containsMatchIn(attrs)
            val kind = classifyAssetKind(resolved) ?: if (hasDownload) MediaAssetKind.FILE else null
            if (kind != null) {
                val linkTitle = extractTagAttr(attrs, "title") ?: extractTagAttr(attrs, "download")
                pushAsset(kind, resolved, linkTitle, source = "HTML Link")
            }
        }

        Regex("""url\(\s*["']?([^"')]+)["']?\s*\)""", RegexOption.IGNORE_CASE).findAll(html).take(40).forEach { m ->
            val resolved = resolveRelativeUrl(baseUrl, htmlUnescape(m.groupValues[1].trim()))
            if (classifyAssetKind(resolved) == MediaAssetKind.IMAGE) {
                pushAsset(MediaAssetKind.IMAGE, resolved, source = "CSS")
            }
        }

        Regex(""""(?:display_url|media_url_https|image_url)"\s*:\s*"(https?:[^"]+)"""")
            .findAll(html).forEach { m ->
                val cleaned = htmlUnescape(m.groupValues[1])
                pushAsset(MediaAssetKind.IMAGE, cleaned, source = "Page JSON")
            }

        val finalThumb = thumb ?: assets.firstOrNull { it.kind == MediaAssetKind.IMAGE }?.url
        return HtmlExtractedAssets(title = title, thumbnailUrl = finalThumb, author = author, assets = assets)
    }

    fun extractHtmlThumbnailAndAuthor(baseUrl: String, html: String): Pair<String?, String?> {
        val thumb = extractMetaContent(html, "og:image:secure_url")
            ?: extractMetaContent(html, "og:image")
            ?: extractMetaContent(html, "twitter:image")
            ?: Regex("""<video\b[^>]*\bposter=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                .find(html)?.groupValues?.getOrNull(1)
        val resolvedThumb = thumb?.let { resolveRelativeUrl(baseUrl, htmlUnescape(it)) }?.takeIf(::looksLikeHttpUrl)
        val author = extractMetaContent(html, "author")
            ?: extractMetaContent(html, "og:site_name")
        return resolvedThumb to author?.trim()?.takeIf { it.isNotEmpty() }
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

    fun friendlyCodecLabel(raw: String): String {
        val low = raw.lowercase(Locale.US)
        return when {
            "av01" in low || "av1" in low -> "AV1"
            "hev1" in low || "hvc1" in low || "hevc" in low -> "HEVC"
            "avc1" in low || "h264" in low -> "H.264"
            "vp9" in low || "vp09" in low -> "VP9"
            "mp4a" in low || "aac" in low -> "AAC"
            "opus" in low -> "Opus"
            "mp3" in low -> "MP3"
            "flac" in low -> "FLAC"
            else -> raw.substringBefore('.').uppercase(Locale.US).take(10)
        }
    }

    fun htmlUnescape(raw: String): String = raw
        .replace("&amp;", "&")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&#x27;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("\\u0026", "&")
        .replace("\\u002F", "/")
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

    suspend fun loadThumbnailBitmap(url: String, headers: Map<String, String> = emptyMap()): Bitmap? =
        withContext(Dispatchers.IO) {
            runCatching {
                val conn = openConnectionFollowingRedirects(
                    startUrl = url,
                    userAgent = DEFAULT_MOBILE_UA,
                    headers = headers,
                    connectTimeoutMs = 10_000,
                    readTimeoutMs = 12_000
                )
                try {
                    conn.inputStream.use { stream ->
                        val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 }
                        BitmapFactory.decodeStream(stream, null, opts)
                    }
                } finally {
                    conn.disconnect()
                }
            }.getOrNull()
        }

    suspend fun inspectUrl(url: String, userAgent: String): Result<UrlInspectionResult> = withContext(Dispatchers.IO) {
        runCatching {
            val clean = PlaylistLinkDetector.normalizeInputUrl(url)
                ?: error("Enter a valid http:// or https:// link")
            val platform = PlaylistLinkDetector.classifyUrl(clean)

            if (platform == PlatformKind.DIRECT_VIDEO) {
                val title = clean.substringAfterLast('/').substringBefore('?').ifBlank { "Video" }
                val sizeBytes = probeContentLength(clean, userAgent)
                val q = VideoQualityOption(
                    id = "direct_best",
                    label = "Original",
                    ext = clean.substringAfterLast('.').substringBefore('?').lowercase(Locale.US).ifBlank { "mp4" },
                    fileSizeBytes = sizeBytes,
                    streamUrl = clean
                )
                return@runCatching UrlInspectionResult(
                    sourceUrl = clean,
                    platform = platform,
                    title = title,
                    isPlaylist = false,
                    directMediaUrl = clean,
                    entries = listOf(DetectedPlaylistEntry(title = title, url = clean, selected = true)),
                    videoQualities = listOf(q),
                    extractorBadge = "Direct Stream"
                )
            }

            if (platform == PlatformKind.DIRECT_AUDIO) {
                val title = clean.substringAfterLast('/').substringBefore('?').ifBlank { "Audio" }
                val ext = clean.substringAfterLast('.').substringBefore('?').lowercase(Locale.US).ifBlank { "m4a" }
                val sizeBytes = probeContentLength(clean, userAgent)
                val aq = AudioQualityOption(
                    id = "direct_audio",
                    label = "Original ${ext.uppercase(Locale.US)}",
                    codec = ext.uppercase(Locale.US),
                    ext = ext,
                    fileSizeBytes = sizeBytes,
                    streamUrl = clean
                )
                return@runCatching UrlInspectionResult(
                    sourceUrl = clean,
                    platform = platform,
                    title = title,
                    isPlaylist = false,
                    directMediaUrl = clean,
                    entries = listOf(DetectedPlaylistEntry(title = title, url = clean, selected = true)),
                    audioQualities = listOf(aq),
                    extractorBadge = "Direct Audio",
                    detectedAssets = listOf(
                        DetectedAsset(
                            id = "direct_audio_0",
                            kind = MediaAssetKind.AUDIO,
                            title = title,
                            url = clean,
                            ext = ext,
                            sizeBytes = sizeBytes,
                            source = "Direct URL"
                        )
                    )
                )
            }

            if (platform == PlatformKind.DIRECT_IMAGE || platform == PlatformKind.DIRECT_FILE) {
                val isImage = platform == PlatformKind.DIRECT_IMAGE
                val kind = if (isImage) MediaAssetKind.IMAGE else MediaAssetKind.FILE
                val title = clean.substringAfterLast('/').substringBefore('?').ifBlank { kind.label }
                val ext = PlaylistLinkDetector.urlExtLower(clean).ifBlank { if (isImage) "jpg" else "bin" }
                val sizeBytes = probeContentLength(clean, userAgent)
                return@runCatching UrlInspectionResult(
                    sourceUrl = clean,
                    platform = platform,
                    title = title,
                    isPlaylist = false,
                    directMediaUrl = clean,
                    entries = listOf(DetectedPlaylistEntry(title = title, url = clean, thumbnailUrl = if (isImage) clean else null, selected = true)),
                    thumbnailUrl = if (isImage) clean else null,
                    extractorBadge = "${platform.label} · ${ext.uppercase(Locale.US)}",
                    detectedAssets = listOf(
                        DetectedAsset(
                            id = "direct_asset_0",
                            kind = kind,
                            title = title,
                            url = clean,
                            ext = ext,
                            sizeBytes = sizeBytes,
                            thumbnailUrl = if (isImage) clean else null,
                            source = "Direct URL"
                        )
                    )
                )
            }

            // Platform-specialized native universal extractors
            when (platform) {
                PlatformKind.YOUTUBE -> {
                    extractYouTube(clean, userAgent)?.let { return@runCatching it }
                }
                PlatformKind.REDDIT -> {
                    extractReddit(clean, userAgent)?.let { return@runCatching it }
                }
                PlatformKind.X_TWITTER -> {
                    extractXTwitter(clean, userAgent)?.let { return@runCatching it }
                }
                PlatformKind.VIMEO -> {
                    extractVimeo(clean, userAgent)?.let { return@runCatching it }
                }
                PlatformKind.DAILYMOTION -> {
                    extractDailymotion(clean, userAgent)?.let { return@runCatching it }
                }
                PlatformKind.TIKTOK -> {
                    extractTikTok(clean, userAgent)?.let { return@runCatching it }
                }
                PlatformKind.PINTEREST -> {
                    extractPinterest(clean, userAgent)?.let { return@runCatching it }
                }
                PlatformKind.INSTAGRAM -> {
                    extractInstagram(clean, userAgent)?.let { return@runCatching it }
                }
                PlatformKind.FACEBOOK -> {
                    extractFacebook(clean, userAgent)?.let { return@runCatching it }
                }
                else -> {}
            }

            // Generic fetch & manifest / HTML inspection fallback
            val headConn = openConnectionFollowingRedirects(clean, userAgent)
            val preFinalUrl = headConn.url.toString()
            val preCt = (headConn.contentType ?: "").lowercase(Locale.US)
            val preDisp = headConn.getHeaderField("Content-Disposition")
            val preSize = headConn.contentLengthLong.takeIf { it > 0L }
            val preAssetKind = PlaylistLinkDetector.classifyAssetKind(preFinalUrl, preCt)
                ?: if (preDisp?.lowercase(Locale.US)?.contains("attachment") == true) MediaAssetKind.FILE else null

            if (preAssetKind != null && "text/html" !in preCt && "xhtml" !in preCt && "mpegurl" !in preCt && "dash+xml" !in preCt) {
                headConn.disconnect()
                val title = parseContentDispositionFilename(preDisp)
                    ?: preFinalUrl.substringAfterLast('/').substringBefore('?').ifBlank { preAssetKind.label }
                val ext = guessExtension(preFinalUrl, preCt)
                val isImg = preAssetKind == MediaAssetKind.IMAGE
                val isVid = preAssetKind == MediaAssetKind.VIDEO
                val isAud = preAssetKind == MediaAssetKind.AUDIO
                return@runCatching UrlInspectionResult(
                    sourceUrl = clean,
                    platform = when (preAssetKind) {
                        MediaAssetKind.IMAGE -> PlatformKind.DIRECT_IMAGE
                        MediaAssetKind.AUDIO -> PlatformKind.DIRECT_AUDIO
                        MediaAssetKind.FILE -> PlatformKind.DIRECT_FILE
                        MediaAssetKind.VIDEO -> PlatformKind.DIRECT_VIDEO
                    },
                    title = title,
                    isPlaylist = false,
                    directMediaUrl = preFinalUrl,
                    entries = listOf(DetectedPlaylistEntry(title = title, url = preFinalUrl, thumbnailUrl = if (isImg) preFinalUrl else null, selected = true)),
                    thumbnailUrl = if (isImg) preFinalUrl else null,
                    videoQualities = if (isVid) listOf(VideoQualityOption(id = "best", label = "Original", ext = ext, fileSizeBytes = preSize, streamUrl = preFinalUrl)) else emptyList(),
                    audioQualities = if (isAud) listOf(AudioQualityOption(id = "best", label = "Original Audio", ext = ext, fileSizeBytes = preSize, streamUrl = preFinalUrl)) else emptyList(),
                    extractorBadge = "Direct ${preAssetKind.label}",
                    detectedAssets = listOf(
                        DetectedAsset(
                            id = "direct_http_0",
                            kind = preAssetKind,
                            title = title,
                            url = preFinalUrl,
                            ext = ext,
                            mimeType = preCt,
                            sizeBytes = preSize,
                            thumbnailUrl = if (isImg) preFinalUrl else null,
                            source = "HTTP Response"
                        )
                    )
                )
            }
            val body = try {
                headConn.inputStream.bufferedReader().use { it.readText() }
            } finally {
                headConn.disconnect()
            }
            val finalUrl = preFinalUrl
            val contentType = preCt

            if (platform == PlatformKind.HLS_PLAYLIST || platform == PlatformKind.PLAYLIST_FILE ||
                "mpegurl" in contentType || body.trimStart().startsWith("#EXTM3U")
            ) {
                val low = finalUrl.lowercase(Locale.US)
                val entries = when {
                    low.endsWith(".pls") -> PlaylistLinkDetector.parsePls(finalUrl, body)
                    low.endsWith(".xspf") -> PlaylistLinkDetector.parseXspf(finalUrl, body)
                    else -> PlaylistLinkDetector.parseM3uOrHls(finalUrl, body)
                }
                val (vQuals, aQuals) = if ("#EXT-X-STREAM-INF" in body) {
                    PlaylistLinkDetector.parseHlsMasterDetailed(finalUrl, body)
                } else {
                    emptyList<VideoQualityOption>() to emptyList()
                }
                val isPlaylist = entries.size > 1 || (entries.size == 1 && "#EXT-X-TARGETDURATION" !in body)
                val title = finalUrl.substringAfterLast('/').substringBefore('?').ifBlank { "Playlist" }
                return@runCatching UrlInspectionResult(
                    sourceUrl = clean,
                    platform = platform,
                    title = title,
                    isPlaylist = isPlaylist,
                    directMediaUrl = finalUrl,
                    entries = entries,
                    videoQualities = vQuals,
                    audioQualities = aQuals,
                    extractorBadge = if (vQuals.isNotEmpty()) "HLS · ${vQuals.size} qualities" else "Playlist (${entries.size})"
                )
            }

            if (platform == PlatformKind.DASH_MANIFEST || "dash+xml" in contentType) {
                val entries = PlaylistLinkDetector.parseMpdVariants(finalUrl, body)
                val (vQuals, aQuals) = PlaylistLinkDetector.parseMpdDetailed(finalUrl, body)
                val title = finalUrl.substringAfterLast('/').substringBefore('?').ifBlank { "DASH Stream" }
                return@runCatching UrlInspectionResult(
                    sourceUrl = clean,
                    platform = PlatformKind.DASH_MANIFEST,
                    title = title,
                    isPlaylist = entries.size > 1,
                    directMediaUrl = finalUrl,
                    entries = entries,
                    videoQualities = vQuals,
                    audioQualities = aQuals,
                    extractorBadge = if (vQuals.isNotEmpty()) "DASH · ${vQuals.size} qualities" else "DASH Manifest"
                )
            }

            val extracted = PlaylistLinkDetector.extractHtmlAllAssets(finalUrl, body)
            val title = extracted.title?.ifBlank { null } ?: "${platform.label} Page"
            val videoAssets = extracted.assets.filter { it.kind == MediaAssetKind.VIDEO }
            val audioAssets = extracted.assets.filter { it.kind == MediaAssetKind.AUDIO }
            val imgCount = extracted.assets.count { it.kind == MediaAssetKind.IMAGE }
            val fileCount = extracted.assets.count { it.kind == MediaAssetKind.FILE }
            val entries = videoAssets.mapIndexed { idx, a ->
                DetectedPlaylistEntry(
                    title = if (videoAssets.size == 1) title else "$title (#${idx + 1})",
                    url = a.url,
                    selected = true,
                    thumbnailUrl = extracted.thumbnailUrl,
                    author = extracted.author
                )
            }
            val videoQualities = videoAssets.mapIndexed { idx, a ->
                val heightHint = Regex("""(\d{3,4})p""").find(a.url)?.groupValues?.getOrNull(1)?.toIntOrNull()
                VideoQualityOption(
                    id = "web_$idx",
                    label = heightHint?.let { "${it}p" } ?: if (videoAssets.size == 1) "Best" else "Source #${idx + 1}",
                    height = heightHint,
                    ext = if (".webm" in a.url.lowercase(Locale.US)) "webm" else "mp4",
                    streamUrl = a.url
                )
            }
            val audioQualities = audioAssets.mapIndexed { idx, a ->
                AudioQualityOption(
                    id = "web_a_$idx",
                    label = a.title,
                    codec = a.ext.uppercase(Locale.US),
                    ext = a.ext,
                    streamUrl = a.url
                )
            }
            val badge = if (extracted.assets.isEmpty()) {
                "Web Page (Use Browser tab for JS sites)"
            } else {
                "Page · ${videoAssets.size} video · $imgCount img · ${audioAssets.size} audio · $fileCount files"
            }
            UrlInspectionResult(
                sourceUrl = clean,
                platform = platform,
                title = title,
                isPlaylist = entries.size > 1,
                directMediaUrl = videoAssets.firstOrNull()?.url ?: extracted.assets.firstOrNull()?.url,
                entries = entries,
                thumbnailUrl = extracted.thumbnailUrl,
                author = extracted.author,
                videoQualities = videoQualities,
                audioQualities = audioQualities,
                extractorBadge = badge,
                detectedAssets = extracted.assets,
                note = if (extracted.assets.isEmpty()) "No static media found. Open the Browser tab to capture dynamic JS/authenticated media." else null
            )
        }
    }

    // --- Universal Native Social & Video Platform Extractors ---

    private fun extractYouTube(cleanUrl: String, userAgent: String): UrlInspectionResult? {
        val listId = Regex("""[?&]list=([A-Za-z0-9_-]+)""").find(cleanUrl)?.groupValues?.getOrNull(1)
        val videoId = extractYouTubeVideoId(cleanUrl)

        if (videoId == null && listId != null) {
            return extractYouTubePlaylistHtml(cleanUrl, listId, userAgent)
        }
        if (videoId == null) return null

        // Try IOS_PRODUCER first (unrestricted H.264/AAC MP4 + HLS without PO token), then fallback clients
        val clients = listOf(
            Triple("IOS_PRODUCER", "0.147.945", "com.google.ios.youtubeproducer/0.147.945 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)"),
            Triple("IOS", "21.26.4", "com.google.ios.youtube/21.26.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)"),
            Triple("ANDROID", "20.10.38", "com.google.android.youtube/20.10.38 (Linux; U; Android 14) gzip"),
            Triple("ANDROID_VR", "1.61.48", "com.google.android.apps.youtube.vr.oculus/1.61.48 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip")
        )

        var bestResult: UrlInspectionResult? = null
        for ((clientName, clientVersion, clientUa) in clients) {
            val isApple = clientName == "IOS_PRODUCER" || clientName == "IOS"
            val payload = JSONObject().apply {
                put("videoId", videoId)
                put("contentCheckOk", true)
                put("racyCheckOk", true)
                put(
                    "context",
                    JSONObject().put(
                        "client",
                        JSONObject().apply {
                            put("clientName", clientName)
                            put("clientVersion", clientVersion)
                            if (isApple) {
                                put("deviceMake", "Apple")
                                put("deviceModel", "iPhone16,2")
                                put("osName", "iPhone")
                                put("osVersion", "18.3.2.22D82")
                            }
                            put("hl", "en")
                            put("gl", "US")
                        }
                    )
                )
            }
            val respJson = runCatching {
                postJson(
                    url = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false",
                    jsonBody = payload.toString(),
                    userAgent = clientUa,
                    extraHeaders = mapOf(
                        "Origin" to "https://www.youtube.com",
                        "Referer" to "https://www.youtube.com/watch?v=$videoId",
                        "X-YouTube-Client-Name" to when (clientName) {
                            "IOS_PRODUCER" -> "92"
                            "IOS" -> "5"
                            "ANDROID" -> "3"
                            "ANDROID_VR" -> "28"
                            else -> "2"
                        },
                        "X-YouTube-Client-Version" to clientVersion
                    )
                )
            }.getOrNull() ?: continue

            val root = runCatching { JSONObject(respJson) }.getOrNull() ?: continue
            val streamingData = root.optJSONObject("streamingData") ?: continue
            val details = root.optJSONObject("videoDetails")
            val title = details?.optString("title")?.takeIf { it.isNotBlank() } ?: "YouTube Video"
            val author = details?.optString("author")?.takeIf { it.isNotBlank() }
            val durationSec = details?.optString("lengthSeconds")?.toDoubleOrNull()
            val thumbs = details?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
            val thumbUrl = thumbs?.let { arr ->
                if (arr.length() > 0) arr.optJSONObject(arr.length() - 1)?.optString("url") else null
            } ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"

            val hlsManifest = streamingData.optString("hlsManifestUrl").takeIf { it.startsWith("http") }

            val audioOptions = mutableListOf<AudioQualityOption>()
            val videoOnly = mutableListOf<VideoQualityOption>()
            val muxed = mutableListOf<VideoQualityOption>()

            fun parseFormats(arr: JSONArray?, isAdaptive: Boolean) {
                if (arr == null) return
                for (i in 0 until arr.length()) {
                    val f = arr.optJSONObject(i) ?: continue
                    val streamUrl = f.optString("url").takeIf { it.startsWith("http") } ?: continue
                    val mime = f.optString("mimeType")
                    val itag = f.optInt("itag", i)
                    val bitrateKbps = (f.optLong("bitrate", 0L) / 1000L).toInt().takeIf { it > 0 }
                    val sizeBytes = f.optString("contentLength").toLongOrNull()
                    val codecRaw = mime.substringAfter("codecs=\"", "").substringBefore('"')
                    val friendlyCodec = PlaylistLinkDetector.friendlyCodecLabel(codecRaw.ifBlank { mime })
                    val ext = when {
                        "webm" in mime -> "webm"
                        "mp4" in mime -> "mp4"
                        else -> "mp4"
                    }

                    if (mime.startsWith("audio/")) {
                        val abr = f.optInt("averageBitrate", 0).let { if (it > 0) it / 1000 else bitrateKbps }
                        val audioExt = if ("mp4" in mime) "m4a" else "webm"
                        audioOptions += AudioQualityOption(
                            id = "yt_a_$itag",
                            label = "${PlaylistLinkDetector.friendlyCodecLabel(codecRaw.ifBlank { audioExt })} · ${abr ?: 128} kbps",
                            bitrateKbps = abr,
                            codec = friendlyCodec,
                            ext = audioExt,
                            fileSizeBytes = sizeBytes,
                            streamUrl = streamUrl,
                            httpHeaders = mapOf("User-Agent" to clientUa)
                        )
                    } else if (mime.startsWith("video/")) {
                        val w = f.optInt("width", 0).takeIf { it > 0 }
                        val h = f.optInt("height", 0).takeIf { it > 0 }
                        val fps = f.optInt("fps", 0).takeIf { it > 0 }
                        val qLabel = f.optString("qualityLabel").takeIf { it.isNotBlank() }
                            ?: h?.let { if (it >= 2160) "4K (${it}p)" else "${it}p" }
                            ?: "Video"
                        val opt = VideoQualityOption(
                            id = "yt_v_$itag",
                            label = qLabel,
                            width = w,
                            height = h,
                            fps = fps,
                            bitrateKbps = bitrateKbps,
                            codec = friendlyCodec,
                            ext = ext,
                            fileSizeBytes = sizeBytes,
                            streamUrl = streamUrl,
                            requiresMuxing = isAdaptive,
                            httpHeaders = mapOf("User-Agent" to clientUa)
                        )
                        if (isAdaptive) videoOnly += opt else muxed += opt
                    }
                }
            }

            parseFormats(streamingData.optJSONArray("formats"), isAdaptive = false)
            parseFormats(streamingData.optJSONArray("adaptiveFormats"), isAdaptive = true)

            val bestM4aAudio = audioOptions.filter { it.ext == "m4a" }.maxByOrNull { it.bitrateKbps ?: 0 }
                ?: audioOptions.maxByOrNull { it.bitrateKbps ?: 0 }

            val pairedAdaptive = videoOnly
                .filter { it.ext == "mp4" || muxed.isEmpty() }
                .map { v ->
                    if (bestM4aAudio?.streamUrl != null) {
                        v.copy(
                            audioStreamUrl = bestM4aAudio.streamUrl,
                            requiresMuxing = true,
                            fileSizeBytes = if (v.fileSizeBytes != null && bestM4aAudio.fileSizeBytes != null) {
                                v.fileSizeBytes + bestM4aAudio.fileSizeBytes
                            } else v.fileSizeBytes
                        )
                    } else v
                }

            val combinedVideos = (pairedAdaptive + muxed)
                .sortedWith(
                    compareByDescending<VideoQualityOption> { it.height ?: 0 }
                        .thenBy { if (it.ext == "mp4") 0 else 1 }
                        .thenBy {
                            when (it.codec) {
                                "H.264" -> 0
                                "HEVC" -> 1
                                "AV1" -> 2
                                "VP9" -> 3
                                else -> 4
                            }
                        }
                        .thenByDescending { it.fps ?: 0 }
                        .thenByDescending { it.bitrateKbps ?: 0 }
                )
                .distinctBy { "${it.height}_${it.fps ?: 30}_${it.ext}" }

            val sortedAudio = audioOptions
                .sortedByDescending { it.bitrateKbps ?: 0 }
                .distinctBy { "${it.codec}_${it.bitrateKbps}" }

            val directPreview = muxed.maxByOrNull { it.height ?: 0 }?.streamUrl
                ?: combinedVideos.firstOrNull()?.streamUrl
                ?: hlsManifest

            if (combinedVideos.isNotEmpty() || sortedAudio.isNotEmpty() || hlsManifest != null) {
                val headers = mapOf("User-Agent" to clientUa)
                bestResult = UrlInspectionResult(
                    sourceUrl = cleanUrl,
                    platform = PlatformKind.YOUTUBE,
                    title = title,
                    isPlaylist = false,
                    directMediaUrl = directPreview,
                    entries = listOf(
                        DetectedPlaylistEntry(
                            title = title,
                            url = directPreview ?: cleanUrl,
                            durationSec = durationSec,
                            qualityLabel = combinedVideos.firstOrNull()?.label,
                            thumbnailUrl = thumbUrl,
                            author = author
                        )
                    ),
                    author = author,
                    durationSec = durationSec,
                    thumbnailUrl = thumbUrl,
                    previewAudioUrl = if (muxed.isEmpty()) combinedVideos.firstOrNull()?.audioStreamUrl else null,
                    httpHeaders = headers,
                    videoQualities = combinedVideos,
                    audioQualities = sortedAudio,
                    extractorBadge = "YouTube · ${combinedVideos.size} video · ${sortedAudio.size} audio"
                )
                break
            }
        }

        if (bestResult != null) return bestResult

        // oEmbed metadata fallback so title/thumbnail still display cleanly if InnerTube was blocked
        return runCatching {
            val oembed = fetchTextFollowingRedirects(
                "https://www.youtube.com/oembed?url=https://www.youtube.com/watch?v=$videoId&format=json",
                userAgent
            ).third
            val obj = JSONObject(oembed)
            UrlInspectionResult(
                sourceUrl = cleanUrl,
                platform = PlatformKind.YOUTUBE,
                title = obj.optString("title", "YouTube Video"),
                isPlaylist = false,
                directMediaUrl = null,
                entries = emptyList(),
                author = obj.optString("author_name").takeIf { it.isNotBlank() },
                thumbnailUrl = obj.optString("thumbnail_url").takeIf { it.isNotBlank() },
                extractorBadge = "YouTube Metadata",
                note = "Stream URL blocked by YouTube signature guard for this video."
            )
        }.getOrNull()
    }

    private fun extractYouTubeVideoId(url: String): String? {
        return Regex("""(?:youtu\.be/|youtube\.com/(?:watch\?.*?v=|shorts/|live/|embed/))([A-Za-z0-9_-]{11})""")
            .find(url)?.groupValues?.getOrNull(1)
    }

    private fun extractYouTubePlaylistHtml(cleanUrl: String, listId: String, userAgent: String): UrlInspectionResult? {
        val html = runCatching {
            fetchTextFollowingRedirects("https://www.youtube.com/playlist?list=$listId", DEFAULT_DESKTOP_UA).third
        }.getOrNull() ?: return null
        val jsonMatch = Regex("""var\s+ytInitialData\s*=\s*(\{[\s\S]*?\});\s*</script>""").find(html)?.groupValues?.getOrNull(1)
            ?: return null
        val title = Regex(""""playlistMetadataRenderer"\s*:\s*\{\s*"title"\s*:\s*"([^"]+)"""").find(jsonMatch)?.groupValues?.getOrNull(1)
            ?.let(PlaylistLinkDetector::htmlUnescape) ?: "YouTube Playlist"
        val entries = mutableListOf<DetectedPlaylistEntry>()
        val itemRegex = Regex(""""playlistVideoRenderer"\s*:\s*\{"videoId"\s*:\s*"([A-Za-z0-9_-]{11})"[\s\S]*?"title"\s*:\s*\{"runs"\s*:\s*\[\{"text"\s*:\s*"([^"]+)"""")
        for (m in itemRegex.findAll(jsonMatch).take(100)) {
            val vid = m.groupValues[1]
            val vTitle = PlaylistLinkDetector.htmlUnescape(m.groupValues[2])
            if (entries.none { vid in it.url }) {
                entries += DetectedPlaylistEntry(
                    title = vTitle,
                    url = "https://www.youtube.com/watch?v=$vid",
                    thumbnailUrl = "https://i.ytimg.com/vi/$vid/hqdefault.jpg",
                    selected = true
                )
            }
        }
        if (entries.isEmpty()) return null
        return UrlInspectionResult(
            sourceUrl = cleanUrl,
            platform = PlatformKind.YOUTUBE,
            title = title,
            isPlaylist = true,
            directMediaUrl = entries.firstOrNull()?.url,
            entries = entries,
            thumbnailUrl = entries.firstOrNull()?.thumbnailUrl,
            extractorBadge = "YouTube Playlist · ${entries.size}"
        )
    }

    private fun extractReddit(cleanUrl: String, userAgent: String): UrlInspectionResult? {
        val fetched = runCatching { fetchTextFollowingRedirects(cleanUrl, DEFAULT_DESKTOP_UA) }.getOrNull()
        val resolvedPostUrl = fetched?.first ?: cleanUrl
        val jsonUrl = resolvedPostUrl.substringBefore('?').trimEnd('/') + ".json?raw_json=1"
        val jsonText = runCatching { fetchTextFollowingRedirects(jsonUrl, DEFAULT_DESKTOP_UA).third }.getOrNull() ?: return null
        val listing = runCatching { JSONArray(jsonText) }.getOrNull() ?: return null
        val postData = listing.optJSONObject(0)
            ?.optJSONObject("data")
            ?.optJSONArray("children")
            ?.optJSONObject(0)
            ?.optJSONObject("data") ?: return null

        val title = postData.optString("title").ifBlank { "Reddit Video" }
        val author = postData.optString("author").takeIf { it.isNotBlank() }?.let { "u/$it" }
        val thumbUrl = postData.optJSONObject("preview")
            ?.optJSONArray("images")
            ?.optJSONObject(0)
            ?.optJSONObject("source")
            ?.optString("url")
            ?.let(PlaylistLinkDetector::htmlUnescape)
            ?.takeIf(PlaylistLinkDetector::looksLikeHttpUrl)
            ?: postData.optString("thumbnail").takeIf(PlaylistLinkDetector::looksLikeHttpUrl)

        val redditImages = mutableListOf<DetectedAsset>()
        val seenImgs = linkedSetOf<String>()
        postData.optJSONObject("media_metadata")?.let { meta ->
            val keys = meta.keys()
            var idx = 0
            while (keys.hasNext()) {
                val k = keys.next()
                val s = meta.optJSONObject(k)?.optJSONObject("s")
                val u = (s?.optString("u")?.ifBlank { s.optString("gif") })
                    ?.let(PlaylistLinkDetector::htmlUnescape)
                    ?.takeIf(PlaylistLinkDetector::looksLikeHttpUrl)
                if (u != null && seenImgs.add(u)) {
                    val ext = PlaylistLinkDetector.urlExtLower(u).ifBlank { "jpg" }
                    redditImages += DetectedAsset(
                        id = "reddit_img_$idx",
                        kind = MediaAssetKind.IMAGE,
                        title = "$title (#${idx + 1})",
                        url = u,
                        ext = ext,
                        width = s?.optInt("x", 0)?.takeIf { it > 0 },
                        height = s?.optInt("y", 0)?.takeIf { it > 0 },
                        thumbnailUrl = u,
                        source = "Reddit Gallery"
                    )
                    idx++
                }
            }
        }
        val destUrl = postData.optString("url_overridden_by_dest")
            .let(PlaylistLinkDetector::htmlUnescape)
            .takeIf(PlaylistLinkDetector::looksLikeHttpUrl)
        if (destUrl != null && PlaylistLinkDetector.classifyAssetKind(destUrl) == MediaAssetKind.IMAGE && seenImgs.add(destUrl)) {
            redditImages += DetectedAsset(
                id = "reddit_dest_img",
                kind = MediaAssetKind.IMAGE,
                title = title,
                url = destUrl,
                ext = PlaylistLinkDetector.urlExtLower(destUrl).ifBlank { "jpg" },
                thumbnailUrl = destUrl,
                source = "Reddit Image"
            )
        }

        val redditVideo = postData.optJSONObject("secure_media")?.optJSONObject("reddit_video")
            ?: postData.optJSONObject("media")?.optJSONObject("reddit_video")
            ?: postData.optJSONArray("crosspost_parent_list")?.optJSONObject(0)
                ?.optJSONObject("secure_media")?.optJSONObject("reddit_video")
        if (redditVideo == null) {
            if (redditImages.isNotEmpty()) {
                val first = redditImages.first().url
                return UrlInspectionResult(
                    sourceUrl = cleanUrl,
                    platform = PlatformKind.REDDIT,
                    title = title,
                    isPlaylist = redditImages.size > 1,
                    directMediaUrl = first,
                    entries = emptyList(),
                    author = author,
                    thumbnailUrl = thumbUrl ?: first,
                    extractorBadge = "Reddit · ${redditImages.size} images",
                    detectedAssets = redditImages
                )
            }
            return null
        }

        val fallbackUrl = redditVideo.optString("fallback_url").takeIf(PlaylistLinkDetector::looksLikeHttpUrl)
        val hlsUrl = redditVideo.optString("hls_url").takeIf(PlaylistLinkDetector::looksLikeHttpUrl)
        val dashUrl = redditVideo.optString("dash_url").takeIf(PlaylistLinkDetector::looksLikeHttpUrl)
        val duration = redditVideo.optDouble("duration", 0.0).takeIf { it > 0.0 }
        val h = redditVideo.optInt("height", 0).takeIf { it > 0 }
        val w = redditVideo.optInt("width", 0).takeIf { it > 0 }

        var audioUrl: String? = null
        val baseDir = fallbackUrl?.substringBeforeLast('/')
        if (baseDir != null) {
            for (cand in listOf("DASH_AUDIO_128.mp4", "DASH_AUDIO_64.mp4", "DASH_audio.mp4", "audio")) {
                val u = "$baseDir/$cand"
                if (probeUrlExists(u, DEFAULT_DESKTOP_UA)) {
                    audioUrl = u
                    break
                }
            }
        }

        val videoQualities = mutableListOf<VideoQualityOption>()
        val audioQualities = mutableListOf<AudioQualityOption>()
        if (hlsUrl != null) {
            runCatching {
                val (_, _, hlsBody) = fetchTextFollowingRedirects(hlsUrl, DEFAULT_DESKTOP_UA)
                val (vq, aq) = PlaylistLinkDetector.parseHlsMasterDetailed(hlsUrl, hlsBody)
                videoQualities += vq
                audioQualities += aq
            }
        }
        if (fallbackUrl != null && videoQualities.none { it.height == h }) {
            videoQualities += VideoQualityOption(
                id = "reddit_${h ?: "best"}",
                label = h?.let { "${it}p" } ?: "Best MP4",
                width = w,
                height = h,
                ext = "mp4",
                streamUrl = fallbackUrl,
                audioStreamUrl = audioUrl,
                requiresMuxing = audioUrl != null
            )
        }
        if (audioUrl != null && audioQualities.isEmpty()) {
            audioQualities += AudioQualityOption(
                id = "reddit_audio",
                label = "Reddit Audio · 128 kbps",
                bitrateKbps = 128,
                codec = "AAC",
                ext = "m4a",
                streamUrl = audioUrl
            )
        }
        val sortedV = videoQualities.sortedByDescending { it.height ?: 0 }
        val primary = fallbackUrl ?: sortedV.firstOrNull()?.streamUrl ?: hlsUrl ?: dashUrl ?: return null
        return UrlInspectionResult(
            sourceUrl = cleanUrl,
            platform = PlatformKind.REDDIT,
            title = title,
            isPlaylist = false,
            directMediaUrl = primary,
            entries = listOf(DetectedPlaylistEntry(title = title, url = primary, durationSec = duration, qualityLabel = sortedV.firstOrNull()?.label, thumbnailUrl = thumbUrl, author = author)),
            author = author,
            durationSec = duration,
            thumbnailUrl = thumbUrl,
            previewAudioUrl = if (primary == fallbackUrl) audioUrl else null,
            videoQualities = sortedV,
            audioQualities = audioQualities,
            extractorBadge = "Reddit · ${sortedV.size} qualities",
            detectedAssets = redditImages
        )
    }

    private fun extractXTwitter(cleanUrl: String, userAgent: String): UrlInspectionResult? {
        val tweetId = Regex("""/status/(\d+)""").find(cleanUrl)?.groupValues?.getOrNull(1) ?: return null
        val syndicationUrl = "https://cdn.syndication.twimg.com/tweet-result?id=$tweetId&token=x"
        val body = runCatching { fetchTextFollowingRedirects(syndicationUrl, DEFAULT_DESKTOP_UA).third }.getOrNull()
        val root = body?.let { runCatching { JSONObject(it) }.getOrNull() }
        if (root != null) {
            val text = root.optString("text").ifBlank { "X Post" }.take(100)
            val author = root.optJSONObject("user")?.optString("name")?.takeIf { it.isNotBlank() }
            val mediaDetails = root.optJSONArray("mediaDetails")
            val videoQualities = mutableListOf<VideoQualityOption>()
            val detectedPhotos = mutableListOf<DetectedAsset>()
            var thumbUrl: String? = null
            var durationSec: Double? = null
            if (mediaDetails != null) {
                for (i in 0 until mediaDetails.length()) {
                    val m = mediaDetails.optJSONObject(i) ?: continue
                    val mUrl = m.optString("media_url_https").takeIf(PlaylistLinkDetector::looksLikeHttpUrl)
                    if (thumbUrl == null) thumbUrl = mUrl
                    if (mUrl != null && m.optString("type") == "photo") {
                        val origUrl = if ('?' in mUrl) mUrl else "$mUrl?name=orig"
                        detectedPhotos += DetectedAsset(
                            id = "x_img_$i",
                            kind = MediaAssetKind.IMAGE,
                            title = if (mediaDetails.length() == 1) text else "$text (#${i + 1})",
                            url = origUrl,
                            ext = PlaylistLinkDetector.urlExtLower(mUrl).ifBlank { "jpg" },
                            thumbnailUrl = mUrl,
                            source = "X Photo"
                        )
                    }
                    val vInfo = m.optJSONObject("video_info") ?: continue
                    durationSec = vInfo.optLong("duration_millis", 0L).takeIf { it > 0L }?.div(1000.0)
                    val variants = vInfo.optJSONArray("variants") ?: continue
                    for (j in 0 until variants.length()) {
                        val v = variants.optJSONObject(j) ?: continue
                        val ctype = v.optString("content_type")
                        val vUrl = v.optString("url").takeIf(PlaylistLinkDetector::looksLikeHttpUrl) ?: continue
                        if (ctype == "video/mp4") {
                            val dims = Regex("""/(\d+)x(\d+)/""").find(vUrl)
                            val w = dims?.groupValues?.getOrNull(1)?.toIntOrNull()
                            val h = dims?.groupValues?.getOrNull(2)?.toIntOrNull()
                            val br = v.optInt("bitrate", 0).takeIf { it > 0 }?.div(1000)
                            videoQualities += VideoQualityOption(
                                id = "x_${h ?: br ?: j}",
                                label = h?.let { "${it}p" } ?: br?.let { "${it} kbps" } ?: "MP4",
                                width = w,
                                height = h,
                                bitrateKbps = br,
                                codec = "H.264",
                                ext = "mp4",
                                streamUrl = vUrl
                            )
                        }
                    }
                }
            }
            if (videoQualities.isNotEmpty()) {
                val sorted = videoQualities.sortedByDescending { (it.height ?: 0) * 100_000 + (it.bitrateKbps ?: 0) }
                return UrlInspectionResult(
                    sourceUrl = cleanUrl,
                    platform = PlatformKind.X_TWITTER,
                    title = text,
                    isPlaylist = false,
                    directMediaUrl = sorted.first().streamUrl,
                    entries = listOf(DetectedPlaylistEntry(title = text, url = sorted.first().streamUrl, durationSec = durationSec, qualityLabel = sorted.first().label, thumbnailUrl = thumbUrl, author = author)),
                    author = author,
                    durationSec = durationSec,
                    thumbnailUrl = thumbUrl,
                    videoQualities = sorted,
                    extractorBadge = "X · ${sorted.size} qualities",
                    detectedAssets = detectedPhotos
                )
            }
            if (detectedPhotos.isNotEmpty()) {
                return UrlInspectionResult(
                    sourceUrl = cleanUrl,
                    platform = PlatformKind.X_TWITTER,
                    title = text,
                    isPlaylist = detectedPhotos.size > 1,
                    directMediaUrl = detectedPhotos.first().url,
                    entries = emptyList(),
                    author = author,
                    thumbnailUrl = thumbUrl ?: detectedPhotos.first().thumbnailUrl,
                    extractorBadge = "X · ${detectedPhotos.size} images",
                    detectedAssets = detectedPhotos
                )
            }
        }
        return null
    }

    private fun extractVimeo(cleanUrl: String, userAgent: String): UrlInspectionResult? {
        val vid = Regex("""vimeo\.com/(?:video/)?(\d+)""").find(cleanUrl)?.groupValues?.getOrNull(1) ?: return null
        val cfgText = runCatching {
            fetchTextFollowingRedirects(
                "https://player.vimeo.com/video/$vid/config",
                DEFAULT_DESKTOP_UA,
                headers = mapOf("Referer" to "https://vimeo.com/")
            ).third
        }.getOrNull() ?: return null
        val root = runCatching { JSONObject(cfgText) }.getOrNull() ?: return null
        val videoObj = root.optJSONObject("video")
        val title = videoObj?.optString("title")?.takeIf { it.isNotBlank() } ?: "Vimeo Video"
        val duration = videoObj?.optDouble("duration", 0.0)?.takeIf { it > 0.0 }
        val author = videoObj?.optJSONObject("owner")?.optString("name")?.takeIf { it.isNotBlank() }
        val thumbUrl = videoObj?.optJSONObject("thumbs")?.let { t ->
            t.optString("1280").ifBlank { t.optString("640").ifBlank { t.optString("base") } }
        }?.takeIf(PlaylistLinkDetector::looksLikeHttpUrl)

        val progressive = root.optJSONObject("request")?.optJSONObject("files")?.optJSONArray("progressive")
        val qualities = mutableListOf<VideoQualityOption>()
        if (progressive != null) {
            for (i in 0 until progressive.length()) {
                val p = progressive.optJSONObject(i) ?: continue
                val u = p.optString("url").takeIf(PlaylistLinkDetector::looksLikeHttpUrl) ?: continue
                val h = p.optInt("height", 0).takeIf { it > 0 }
                val w = p.optInt("width", 0).takeIf { it > 0 }
                val fps = p.optInt("fps", 0).takeIf { it > 0 }
                qualities += VideoQualityOption(
                    id = "vimeo_${h ?: i}",
                    label = p.optString("quality").ifBlank { h?.let { "${it}p" } ?: "MP4" },
                    width = w,
                    height = h,
                    fps = fps,
                    codec = "H.264",
                    ext = "mp4",
                    streamUrl = u
                )
            }
        }
        val sorted = qualities.sortedByDescending { it.height ?: 0 }
        val primary = sorted.firstOrNull()?.streamUrl ?: return null
        return UrlInspectionResult(
            sourceUrl = cleanUrl,
            platform = PlatformKind.VIMEO,
            title = title,
            isPlaylist = false,
            directMediaUrl = primary,
            entries = listOf(DetectedPlaylistEntry(title = title, url = primary, durationSec = duration, qualityLabel = sorted.firstOrNull()?.label, thumbnailUrl = thumbUrl, author = author)),
            author = author,
            durationSec = duration,
            thumbnailUrl = thumbUrl,
            videoQualities = sorted,
            extractorBadge = "Vimeo · ${sorted.size} qualities"
        )
    }

    private fun extractDailymotion(cleanUrl: String, userAgent: String): UrlInspectionResult? {
        val vid = Regex("""(?:dailymotion\.com/video/|dai\.ly/)([A-Za-z0-9]+)""").find(cleanUrl)?.groupValues?.getOrNull(1) ?: return null
        val body = runCatching {
            fetchTextFollowingRedirects("https://www.dailymotion.com/player/metadata/video/$vid", DEFAULT_DESKTOP_UA).third
        }.getOrNull() ?: return null
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return null
        val title = root.optString("title").ifBlank { "Dailymotion Video" }
        val duration = root.optDouble("duration", 0.0).takeIf { it > 0.0 }
        val author = root.optJSONObject("owner")?.optString("screenname")?.takeIf { it.isNotBlank() }
        val thumbUrl = root.optJSONObject("posters")?.let { p ->
            p.optString("1080").ifBlank { p.optString("720").ifBlank { p.optString("480") } }
        }?.takeIf(PlaylistLinkDetector::looksLikeHttpUrl)
        val qualsObj = root.optJSONObject("qualities") ?: return null
        val qualities = mutableListOf<VideoQualityOption>()
        val keys = qualsObj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val arr = qualsObj.optJSONArray(k) ?: continue
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val u = item.optString("url").takeIf(PlaylistLinkDetector::looksLikeHttpUrl) ?: continue
                val h = k.toIntOrNull()
                if (k == "auto" && qualities.isEmpty()) {
                    runCatching {
                        val hlsBody = fetchTextFollowingRedirects(u, DEFAULT_DESKTOP_UA).third
                        qualities += PlaylistLinkDetector.parseHlsMasterDetailed(u, hlsBody).first
                    }
                } else if (h != null) {
                    qualities += VideoQualityOption(
                        id = "dm_$h",
                        label = "${h}p",
                        height = h,
                        ext = if ("mpegURL" in item.optString("type")) "mp4" else "mp4",
                        streamUrl = u
                    )
                }
            }
        }
        val sorted = qualities.sortedByDescending { it.height ?: 0 }.distinctBy { it.height ?: it.label }
        val primary = sorted.firstOrNull()?.streamUrl ?: return null
        return UrlInspectionResult(
            sourceUrl = cleanUrl,
            platform = PlatformKind.DAILYMOTION,
            title = title,
            isPlaylist = false,
            directMediaUrl = primary,
            entries = listOf(DetectedPlaylistEntry(title = title, url = primary, durationSec = duration, qualityLabel = sorted.firstOrNull()?.label, thumbnailUrl = thumbUrl, author = author)),
            author = author,
            durationSec = duration,
            thumbnailUrl = thumbUrl,
            videoQualities = sorted,
            extractorBadge = "Dailymotion · ${sorted.size} qualities"
        )
    }

    private fun extractTikTok(cleanUrl: String, userAgent: String): UrlInspectionResult? {
        val (finalUrl, _, html) = runCatching {
            fetchTextFollowingRedirects(
                cleanUrl,
                DEFAULT_DESKTOP_UA,
                headers = mapOf("Referer" to "https://www.tiktok.com/")
            )
        }.getOrNull() ?: return null

        val jsonBlock = Regex("""<script[^>]*id="__UNIVERSAL_DATA_FOR_REHYDRATION__"[^>]*>([\s\S]*?)</script>""")
            .find(html)?.groupValues?.getOrNull(1)
        if (jsonBlock != null) {
            val parsed = runCatching { JSONObject(jsonBlock) }.getOrNull()
            val itemStruct = parsed?.optJSONObject("__DEFAULT_SCOPE__")
                ?.optJSONObject("webapp.video-detail")
                ?.optJSONObject("itemInfo")
                ?.optJSONObject("itemStruct")
            if (itemStruct != null) {
                val title = itemStruct.optString("desc").ifBlank { "TikTok Video" }
                val author = itemStruct.optJSONObject("author")?.optString("nickname")?.takeIf { it.isNotBlank() }
                val videoObj = itemStruct.optJSONObject("video")
                val duration = videoObj?.optDouble("duration", 0.0)?.takeIf { it > 0.0 }
                val thumbUrl = videoObj?.optString("cover")?.takeIf(PlaylistLinkDetector::looksLikeHttpUrl)
                    ?: videoObj?.optString("originCover")?.takeIf(PlaylistLinkDetector::looksLikeHttpUrl)
                val videoQualities = mutableListOf<VideoQualityOption>()
                val bitrateInfo = videoObj?.optJSONArray("bitrateInfo")
                if (bitrateInfo != null) {
                    for (i in 0 until bitrateInfo.length()) {
                        val b = bitrateInfo.optJSONObject(i) ?: continue
                        val pa = b.optJSONObject("PlayAddr") ?: continue
                        val urlList = pa.optJSONArray("UrlList") ?: continue
                        val vUrl = (0 until urlList.length()).asSequence()
                            .mapNotNull { urlList.optString(it).takeIf(PlaylistLinkDetector::looksLikeHttpUrl) }
                            .firstOrNull() ?: continue
                        val h = pa.optInt("Height", 0).takeIf { it > 0 }
                        val w = pa.optInt("Width", 0).takeIf { it > 0 }
                        val br = b.optInt("Bitrate", 0).takeIf { it > 0 }?.div(1000)
                        val size = pa.optString("DataSize").toLongOrNull()
                        videoQualities += VideoQualityOption(
                            id = "tt_${h ?: i}",
                            label = h?.let { "${it}p" } ?: b.optString("GearName").ifBlank { "MP4" },
                            width = w,
                            height = h,
                            bitrateKbps = br,
                            codec = b.optString("CodecType").uppercase(Locale.US).ifBlank { "H.264" },
                            ext = "mp4",
                            fileSizeBytes = size,
                            streamUrl = vUrl,
                            httpHeaders = mapOf("Referer" to "https://www.tiktok.com/", "User-Agent" to DEFAULT_DESKTOP_UA)
                        )
                    }
                }
                val playAddr = videoObj?.optString("playAddr")?.takeIf(PlaylistLinkDetector::looksLikeHttpUrl)
                if (playAddr != null && videoQualities.isEmpty()) {
                    videoQualities += VideoQualityOption(
                        id = "tt_play",
                        label = "Original",
                        streamUrl = playAddr,
                        httpHeaders = mapOf("Referer" to "https://www.tiktok.com/", "User-Agent" to DEFAULT_DESKTOP_UA)
                    )
                }
                val musicUrl = itemStruct.optJSONObject("music")?.optString("playUrl")?.takeIf(PlaylistLinkDetector::looksLikeHttpUrl)
                val audioQualities = if (musicUrl != null) {
                    listOf(
                        AudioQualityOption(
                            id = "tt_music",
                            label = itemStruct.optJSONObject("music")?.optString("title")?.ifBlank { null } ?: "TikTok Audio",
                            codec = "MP3",
                            ext = "mp3",
                            streamUrl = musicUrl,
                            httpHeaders = mapOf("Referer" to "https://www.tiktok.com/", "User-Agent" to DEFAULT_DESKTOP_UA)
                        )
                    )
                } else emptyList()

                val sorted = videoQualities.sortedByDescending { (it.height ?: 0) * 100_000 + (it.bitrateKbps ?: 0) }
                if (sorted.isNotEmpty()) {
                    val headers = mapOf("Referer" to "https://www.tiktok.com/", "User-Agent" to DEFAULT_DESKTOP_UA)
                    return UrlInspectionResult(
                        sourceUrl = cleanUrl,
                        platform = PlatformKind.TIKTOK,
                        title = title,
                        isPlaylist = false,
                        directMediaUrl = sorted.first().streamUrl,
                        entries = listOf(DetectedPlaylistEntry(title = title, url = sorted.first().streamUrl, durationSec = duration, qualityLabel = sorted.first().label, thumbnailUrl = thumbUrl, author = author)),
                        author = author,
                        durationSec = duration,
                        thumbnailUrl = thumbUrl,
                        httpHeaders = headers,
                        videoQualities = sorted,
                        audioQualities = audioQualities,
                        extractorBadge = "TikTok · ${sorted.size} qualities"
                    )
                }
            }
        }

        // HTML fallback
        val (optTitle, cands) = PlaylistLinkDetector.extractHtmlVideoCandidates(finalUrl, html)
        val (thumb, author) = PlaylistLinkDetector.extractHtmlThumbnailAndAuthor(finalUrl, html)
        if (cands.isEmpty()) return null
        val title = optTitle?.ifBlank { null } ?: "TikTok Video"
        return UrlInspectionResult(
            sourceUrl = cleanUrl,
            platform = PlatformKind.TIKTOK,
            title = title,
            isPlaylist = false,
            directMediaUrl = cands.first(),
            entries = cands.map { DetectedPlaylistEntry(title = title, url = it, thumbnailUrl = thumb, author = author) },
            author = author,
            thumbnailUrl = thumb,
            videoQualities = cands.mapIndexed { idx, u -> VideoQualityOption(id = "tt_html_$idx", label = if (idx == 0) "Best" else "Mirror #${idx + 1}", streamUrl = u) },
            extractorBadge = "TikTok Extractor"
        )
    }

    private fun extractPinterest(cleanUrl: String, userAgent: String): UrlInspectionResult? {
        val (finalUrl, _, html) = runCatching {
            fetchTextFollowingRedirects(cleanUrl, DEFAULT_DESKTOP_UA)
        }.getOrNull() ?: return null

        val qualities = mutableListOf<VideoQualityOption>()
        var thumbUrl: String? = null
        var durationSec: Double? = null
        val (optTitle, htmlCands) = PlaylistLinkDetector.extractHtmlVideoCandidates(finalUrl, html)
        val (ogThumb, author) = PlaylistLinkDetector.extractHtmlThumbnailAndAuthor(finalUrl, html)
        thumbUrl = ogThumb

        // Parse Pinterest `video_list` JSON blocks (contains V_720P, V_480P, V_HLSV4, etc.)
        Regex(""""video_list"\s*:\s*(\{[\s\S]{10,4000}?\})\}""").findAll(html).take(3).forEach { m ->
            val block = runCatching { JSONObject(m.groupValues[1] + "}") }.getOrNull()
                ?: runCatching { JSONObject(m.groupValues[1]) }.getOrNull()
                ?: return@forEach
            val keys = block.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = block.optJSONObject(k) ?: continue
                val u = v.optString("url").takeIf(PlaylistLinkDetector::looksLikeHttpUrl) ?: continue
                if (".m3u8" in u && qualities.any { ".mp4" in it.streamUrl }) continue
                val h = v.optInt("height", 0).takeIf { it > 0 }
                val w = v.optInt("width", 0).takeIf { it > 0 }
                if (durationSec == null) {
                    durationSec = v.optDouble("duration", 0.0).takeIf { it > 0.0 }?.div(1000.0)
                }
                if (thumbUrl == null) {
                    thumbUrl = v.optString("thumbnail").takeIf(PlaylistLinkDetector::looksLikeHttpUrl)
                }
                qualities += VideoQualityOption(
                    id = "pin_$k",
                    label = h?.let { "${it}p" } ?: k.removePrefix("V_"),
                    width = w,
                    height = h,
                    ext = if (".m3u8" in u) "mp4" else "mp4",
                    streamUrl = u
                )
            }
        }

        htmlCands.forEachIndexed { idx, c ->
            if (qualities.none { it.streamUrl == c }) {
                val h = Regex("""/(\d{3,4})p/""").find(c)?.groupValues?.getOrNull(1)?.toIntOrNull()
                qualities += VideoQualityOption(
                    id = "pin_c_$idx",
                    label = h?.let { "${it}p" } ?: "MP4",
                    height = h,
                    streamUrl = c
                )
            }
        }

        val mp4First = qualities
            .sortedWith(compareBy<VideoQualityOption> { if (".m3u8" in it.streamUrl) 1 else 0 }.thenByDescending { it.height ?: 0 })
            .distinctBy { it.streamUrl }
        if (mp4First.isEmpty()) return null
        val title = optTitle?.ifBlank { null } ?: "Pinterest Video"
        return UrlInspectionResult(
            sourceUrl = cleanUrl,
            platform = PlatformKind.PINTEREST,
            title = title,
            isPlaylist = false,
            directMediaUrl = mp4First.first().streamUrl,
            entries = mp4First.map { DetectedPlaylistEntry(title = title, url = it.streamUrl, durationSec = durationSec, qualityLabel = it.label, thumbnailUrl = thumbUrl, author = author) },
            author = author,
            durationSec = durationSec,
            thumbnailUrl = thumbUrl,
            videoQualities = mp4First,
            extractorBadge = "Pinterest · ${mp4First.size} qualities"
        )
    }

    private fun extractInstagram(cleanUrl: String, userAgent: String): UrlInspectionResult? {
        val candidatesUrls = buildList {
            add(cleanUrl)
            val shortcode = Regex("""instagram\.com/(?:reel|reels|p|tv)/([A-Za-z0-9_-]+)""").find(cleanUrl)?.groupValues?.getOrNull(1)
            if (shortcode != null) {
                add("https://www.instagram.com/reel/$shortcode/embed/captioned/")
                add("https://www.instagram.com/p/$shortcode/embed/captioned/")
            }
        }

        val qualities = mutableListOf<VideoQualityOption>()
        var bestTitle: String? = null
        var bestThumb: String? = null
        var bestAuthor: String? = null

        for (target in candidatesUrls) {
            val (finalUrl, _, html) = runCatching {
                fetchTextFollowingRedirects(
                    target,
                    DEFAULT_DESKTOP_UA,
                    headers = mapOf("Referer" to "https://www.instagram.com/")
                )
            }.getOrNull() ?: continue

            val (t, cands) = PlaylistLinkDetector.extractHtmlVideoCandidates(finalUrl, html)
            val (th, au) = PlaylistLinkDetector.extractHtmlThumbnailAndAuthor(finalUrl, html)
            if (bestTitle.isNullOrBlank() && !t.isNullOrBlank() && !t.equals("Instagram", ignoreCase = true)) {
                bestTitle = t
            }
            if (bestThumb == null) bestThumb = th
            if (bestAuthor == null) bestAuthor = au

            // Parse "video_versions":[{"width":...,"height":...,"url":"..."}]
            Regex(""""video_versions"\s*:\s*(\[[\s\S]{10,4000}?\])""").findAll(html).forEach { m ->
                val arr = runCatching { JSONArray(m.groupValues[1]) }.getOrNull() ?: return@forEach
                for (i in 0 until arr.length()) {
                    val v = arr.optJSONObject(i) ?: continue
                    val u = PlaylistLinkDetector.htmlUnescape(v.optString("url")).takeIf(PlaylistLinkDetector::looksLikeHttpUrl) ?: continue
                    val w = v.optInt("width", 0).takeIf { it > 0 }
                    val h = v.optInt("height", 0).takeIf { it > 0 }
                    qualities += VideoQualityOption(
                        id = "ig_${h ?: i}",
                        label = h?.let { "${it}p" } ?: "MP4",
                        width = w,
                        height = h,
                        streamUrl = u
                    )
                }
            }

            cands.forEachIndexed { idx, c ->
                if (qualities.none { it.streamUrl == c }) {
                    qualities += VideoQualityOption(
                        id = "ig_c_${qualities.size}",
                        label = if (qualities.isEmpty()) "Best HD" else "Source #${idx + 1}",
                        streamUrl = c
                    )
                }
            }
            if (qualities.isNotEmpty()) break
        }

        val unique = qualities.sortedByDescending { it.height ?: 0 }.distinctBy { it.streamUrl }
        if (unique.isEmpty()) return null
        val title = bestTitle ?: "Instagram Reel"
        return UrlInspectionResult(
            sourceUrl = cleanUrl,
            platform = PlatformKind.INSTAGRAM,
            title = title,
            isPlaylist = false,
            directMediaUrl = unique.first().streamUrl,
            entries = unique.map { DetectedPlaylistEntry(title = title, url = it.streamUrl, qualityLabel = it.label, thumbnailUrl = bestThumb, author = bestAuthor) },
            author = bestAuthor,
            thumbnailUrl = bestThumb,
            videoQualities = unique,
            extractorBadge = "Instagram · ${unique.size} qualities"
        )
    }

    private fun extractFacebook(cleanUrl: String, userAgent: String): UrlInspectionResult? {
        val (finalUrl, _, html) = runCatching {
            fetchTextFollowingRedirects(cleanUrl, DEFAULT_DESKTOP_UA)
        }.getOrNull() ?: return null
        val (optTitle, _) = PlaylistLinkDetector.extractHtmlVideoCandidates(finalUrl, html)
        val (thumb, author) = PlaylistLinkDetector.extractHtmlThumbnailAndAuthor(finalUrl, html)

        val qualities = mutableListOf<VideoQualityOption>()
        fun addKeyed(pattern: String, id: String, label: String, height: Int?) {
            Regex(""""$pattern"\s*:\s*"(https?:[^"]+)"""").find(html)?.groupValues?.getOrNull(1)?.let { raw ->
                val clean = PlaylistLinkDetector.htmlUnescape(raw)
                if (PlaylistLinkDetector.looksLikeHttpUrl(clean) && qualities.none { it.streamUrl == clean }) {
                    qualities += VideoQualityOption(id = id, label = label, height = height, streamUrl = clean)
                }
            }
        }
        addKeyed("browser_native_hd_url", "fb_hd1", "HD (1080p/720p)", 720)
        addKeyed("playable_url_quality_hd", "fb_hd2", "HD", 720)
        addKeyed("hd_src", "fb_hd3", "HD", 720)
        addKeyed("browser_native_sd_url", "fb_sd1", "SD (480p)", 480)
        addKeyed("playable_url", "fb_sd2", "SD", 480)
        addKeyed("sd_src", "fb_sd3", "SD", 480)

        if (qualities.isEmpty()) return null
        val title = optTitle?.ifBlank { null } ?: "Facebook Video"
        return UrlInspectionResult(
            sourceUrl = cleanUrl,
            platform = PlatformKind.FACEBOOK,
            title = title,
            isPlaylist = false,
            directMediaUrl = qualities.first().streamUrl,
            entries = qualities.map { DetectedPlaylistEntry(title = title, url = it.streamUrl, qualityLabel = it.label, thumbnailUrl = thumb, author = author) },
            author = author,
            thumbnailUrl = thumb,
            videoQualities = qualities,
            extractorBadge = "Facebook · ${qualities.size} qualities"
        )
    }

    fun enqueueDownload(
        url: String,
        titleHint: String = "",
        quality: DownloadQuality = DownloadQuality.BEST,
        userAgent: String,
        onCompleted: () -> Unit = {}
    ): String {
        return enqueueDownload(
            options = DownloadRequestOptions(
                url = url,
                titleHint = titleHint,
                mode = if (quality == DownloadQuality.AUDIO_ONLY) DownloadMode.AUDIO_ONLY else DownloadMode.VIDEO,
                quality = quality
            ),
            userAgent = userAgent,
            onCompleted = onCompleted
        )
    }

    fun enqueueDownload(
        options: DownloadRequestOptions,
        userAgent: String,
        onCompleted: () -> Unit = {}
    ): String {
        val clean = PlaylistLinkDetector.normalizeInputUrl(options.url) ?: options.url.trim()
        val platform = PlaylistLinkDetector.classifyUrl(clean)
        val id = "dl_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}"
        val effectiveAssetKind = options.assetKind ?: when (platform) {
            PlatformKind.DIRECT_IMAGE -> MediaAssetKind.IMAGE
            PlatformKind.DIRECT_FILE -> MediaAssetKind.FILE
            PlatformKind.DIRECT_AUDIO -> MediaAssetKind.AUDIO
            else -> if (options.mode == DownloadMode.AUDIO_ONLY || options.quality == DownloadQuality.AUDIO_ONLY) {
                MediaAssetKind.AUDIO
            } else {
                MediaAssetKind.VIDEO
            }
        }
        val isDirectAsset = effectiveAssetKind == MediaAssetKind.IMAGE || effectiveAssetKind == MediaAssetKind.FILE
        val isAudioMode = !isDirectAsset && (options.mode == DownloadMode.AUDIO_ONLY || options.quality == DownloadQuality.AUDIO_ONLY)
        val qualityLabel = when {
            isDirectAsset -> effectiveAssetKind.label
            isAudioMode -> options.selectedAudioQuality?.label ?: options.audioPreset.shortLabel
            else -> options.selectedVideoQuality?.label ?: options.quality.label
        }
        val initialTitle = options.titleHint.ifBlank {
            clean.substringAfterLast('/').substringBefore('?').ifBlank { platform.label }
        }
        val cancelFlag = AtomicBoolean(false)
        cancelFlags[id] = cancelFlag

        val job = LinkDownloadJob(
            id = id,
            url = clean,
            title = initialTitle,
            platform = platform,
            quality = options.quality,
            status = LinkDownloadStatus.QUEUED,
            progress = 0f,
            statusText = "Queued",
            mode = if (isAudioMode) DownloadMode.AUDIO_ONLY else DownloadMode.VIDEO,
            qualitySummary = qualityLabel,
            thumbnailUrl = options.thumbnailUrl,
            isAudio = isAudioMode,
            assetKind = effectiveAssetKind
        )
        _jobs.value = listOf(job) + _jobs.value

        activeHandles[id] = scope.launch {
            updateJob(id) { it.copy(status = LinkDownloadStatus.RESOLVING, progress = 0.03f, statusText = "Resolving…") }
            val tempPrimary = File(context.cacheDir, "dl_${id}_primary.tmp")
            val tempAudio = File(context.cacheDir, "dl_${id}_audio.tmp")
            val tempProcessed = File(context.cacheDir, "dl_${id}_out.tmp")
            try {
                val headers = LinkedHashMap<String, String>(options.httpHeaders)
                var effectiveTitle = initialTitle
                var chosenVideo = options.selectedVideoQuality
                var chosenAudio = options.selectedAudioQuality
                var resolvedDirectUrl: String? = null
                var runtimeAssetKind = effectiveAssetKind

                if (isDirectAsset) {
                    resolvedDirectUrl = clean
                } else if (chosenVideo == null && chosenAudio == null) {
                    if (platform == PlatformKind.DIRECT_VIDEO || platform == PlatformKind.HLS_PLAYLIST || platform == PlatformKind.DIRECT_AUDIO) {
                        resolvedDirectUrl = clean
                    } else {
                        val inspected = inspectUrl(clean, userAgent).getOrThrow()
                        if (inspected.title.isNotBlank() && options.titleHint.isBlank()) {
                            effectiveTitle = inspected.title
                            updateJob(id) { it.copy(title = effectiveTitle, thumbnailUrl = it.thumbnailUrl ?: inspected.thumbnailUrl) }
                        }
                        headers.putAll(inspected.httpHeaders)
                        if (isAudioMode) {
                            chosenAudio = selectAudioOption(inspected.audioQualities, options.audioPreset)
                            resolvedDirectUrl = chosenAudio?.streamUrl
                                ?: inspected.previewAudioUrl
                                ?: inspected.videoQualities.firstOrNull()?.audioStreamUrl
                                ?: inspected.directMediaUrl
                                ?: inspected.entries.firstOrNull()?.url
                        } else {
                            chosenVideo = selectVideoOption(inspected.videoQualities, options.quality)
                            resolvedDirectUrl = chosenVideo?.streamUrl
                                ?: inspected.directMediaUrl
                                ?: inspected.entries.firstOrNull()?.url
                                ?: inspected.detectedAssets.firstOrNull()?.let { a ->
                                    runtimeAssetKind = a.kind
                                    a.url
                                }
                        }
                    }
                } else {
                    headers.putAll(chosenVideo?.httpHeaders.orEmpty())
                    headers.putAll(chosenAudio?.httpHeaders.orEmpty())
                }

                if (cancelFlag.get() || !isActive) error("Cancelled")

                val targetUrl = if (isAudioMode) {
                    chosenAudio?.streamUrl ?: resolvedDirectUrl ?: error("No downloadable audio stream found on ${platform.label}")
                } else {
                    chosenVideo?.streamUrl ?: resolvedDirectUrl ?: error("No downloadable media found on ${platform.label}")
                }

                val targetKind = PlaylistLinkDetector.classifyUrl(targetUrl)
                if (targetKind == PlatformKind.DIRECT_IMAGE) runtimeAssetKind = MediaAssetKind.IMAGE
                else if (targetKind == PlatformKind.DIRECT_FILE) runtimeAssetKind = MediaAssetKind.FILE

                var finalExt: String
                val finalTemp: File
                var detectedMime: String? = null

                if (runtimeAssetKind == MediaAssetKind.IMAGE || runtimeAssetKind == MediaAssetKind.FILE) {
                    val dlMeta = downloadDirectToFileWithMeta(
                        jobId = id,
                        url = targetUrl,
                        userAgent = userAgent,
                        headers = headers,
                        outFile = tempPrimary,
                        cancelFlag = cancelFlag
                    )
                    if (options.titleHint.isBlank() && !dlMeta.dispositionFilename.isNullOrBlank()) {
                        effectiveTitle = dlMeta.dispositionFilename.substringBeforeLast('.')
                    }
                    val dispExt = dlMeta.dispositionFilename?.let { PlaylistLinkDetector.urlExtLower(it) }?.takeIf { it.isNotBlank() }
                    finalExt = dispExt ?: dlMeta.ext
                    if (finalExt == "mp4") {
                        finalExt = if (runtimeAssetKind == MediaAssetKind.IMAGE) "jpg" else "bin"
                    }
                    detectedMime = dlMeta.contentType.takeIf { it.isNotBlank() }
                    finalTemp = tempPrimary
                } else if (isAudioMode) {
                    // Download source audio or video, then convert/extract clean M4A at target bitrate if requested
                    val dlExt = if (targetKind == PlatformKind.HLS_PLAYLIST) {
                        downloadHlsToFile(id, targetUrl, options.quality, userAgent, headers, tempPrimary, cancelFlag)
                        "mp4"
                    } else {
                        downloadDirectToFile(id, targetUrl, userAgent, headers, tempPrimary, cancelFlag)
                    }
                    val targetBitrate = options.audioPreset.bitrateKbps
                    val needsAudioTranscode = dlExt != "mp3" && dlExt != "m4a" && dlExt != "aac" && dlExt != "opus" ||
                        (targetBitrate != null) ||
                        (!targetKind.isPureAudio() && dlExt == "mp4")

                    if (needsAudioTranscode) {
                        updateJob(id) { it.copy(status = LinkDownloadStatus.PROCESSING, progress = 0.88f, statusText = "Extracting audio…") }
                        val bitrateBps = (targetBitrate ?: chosenAudio?.bitrateKbps ?: 192) * 1000
                        val exported = runCatching {
                            exportAudioWithMedia3(
                                context = context,
                                inputFile = tempPrimary,
                                outputFile = tempProcessed,
                                targetBitrateBps = bitrateBps,
                                cancelFlag = cancelFlag
                            ) { pct ->
                                updateJob(id) { it.copy(status = LinkDownloadStatus.PROCESSING, progress = (0.88f + pct * 0.11f).coerceAtMost(0.99f)) }
                            }
                        }.isSuccess
                        if (exported && tempProcessed.exists() && tempProcessed.length() > 0L) {
                            finalExt = "m4a"
                            finalTemp = tempProcessed
                        } else {
                            finalExt = if (dlExt in setOf("mp3", "m4a", "aac", "opus", "ogg", "flac", "wav")) dlExt else "m4a"
                            finalTemp = tempPrimary
                        }
                    } else {
                        finalExt = dlExt
                        finalTemp = tempPrimary
                    }
                } else {
                    // Video download path
                    val videoExt = if (targetKind == PlatformKind.HLS_PLAYLIST) {
                        downloadHlsToFile(id, targetUrl, options.quality, userAgent, headers, tempPrimary, cancelFlag)
                        "mp4"
                    } else {
                        downloadDirectToFile(
                            jobId = id,
                            url = targetUrl,
                            userAgent = userAgent,
                            headers = headers,
                            outFile = tempPrimary,
                            cancelFlag = cancelFlag,
                            progressMax = if (chosenVideo?.audioStreamUrl != null) 0.58f else 0.96f
                        )
                    }

                    val pairedAudioUrl = chosenVideo?.audioStreamUrl
                    if (!pairedAudioUrl.isNullOrBlank()) {
                        updateJob(id) { it.copy(status = LinkDownloadStatus.DOWNLOADING, progress = 0.60f, statusText = "Fetching audio track…") }
                        downloadDirectToFile(
                            jobId = id,
                            url = pairedAudioUrl,
                            userAgent = userAgent,
                            headers = headers,
                            outFile = tempAudio,
                            cancelFlag = cancelFlag,
                            progressMin = 0.60f,
                            progressMax = 0.85f
                        )
                        updateJob(id) { it.copy(status = LinkDownloadStatus.PROCESSING, progress = 0.88f, statusText = "Muxing video & audio…") }
                        val muxedOk = muxVideoAndAudioFast(tempPrimary, tempAudio, tempProcessed)
                            || runCatching {
                                exportMuxedWithMedia3(context, tempPrimary, tempAudio, tempProcessed, options.quality.maxHeight, cancelFlag) { pct ->
                                    updateJob(id) { it.copy(status = LinkDownloadStatus.PROCESSING, progress = (0.88f + pct * 0.11f).coerceAtMost(0.99f)) }
                                }
                            }.isSuccess
                        if (muxedOk && tempProcessed.exists() && tempProcessed.length() > 0L) {
                            finalExt = "mp4"
                            finalTemp = tempProcessed
                        } else {
                            finalExt = videoExt
                            finalTemp = tempPrimary
                        }
                    } else if (options.quality.maxHeight != null &&
                        chosenVideo?.height != null &&
                        chosenVideo.height > options.quality.maxHeight &&
                        videoExt == "mp4"
                    ) {
                        updateJob(id) { it.copy(status = LinkDownloadStatus.PROCESSING, progress = 0.88f, statusText = "Scaling to ${options.quality.maxHeight}p…") }
                        val scaled = runCatching {
                            exportScaledVideoWithMedia3(context, tempPrimary, tempProcessed, options.quality.maxHeight, cancelFlag) { pct ->
                                updateJob(id) { it.copy(status = LinkDownloadStatus.PROCESSING, progress = (0.88f + pct * 0.11f).coerceAtMost(0.99f)) }
                            }
                        }.isSuccess
                        if (scaled && tempProcessed.exists() && tempProcessed.length() > 0L) {
                            finalExt = "mp4"
                            finalTemp = tempProcessed
                        } else {
                            finalExt = videoExt
                            finalTemp = tempPrimary
                        }
                    } else {
                        finalExt = videoExt
                        finalTemp = tempPrimary
                    }
                }

                val safeStem = sanitizeFilename(effectiveTitle.substringBeforeLast('.').ifBlank { effectiveTitle })
                val safeName = "$safeStem.$finalExt"
                val mime = detectedMime ?: mimeForExtension(finalExt, isAudioMode)
                val savedUri = saveFileToDownloads(finalTemp, safeName, mime, runtimeAssetKind)
                updateJob(id) {
                    it.copy(
                        status = LinkDownloadStatus.COMPLETED,
                        progress = 1f,
                        statusText = "Completed",
                        savedUri = savedUri,
                        assetKind = runtimeAssetKind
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
                tempPrimary.delete()
                tempAudio.delete()
                tempProcessed.delete()
                cancelFlags.remove(id)
                activeHandles.remove(id)
            }
        }
        return id
    }

    private fun PlatformKind.isPureAudio(): Boolean = this == PlatformKind.DIRECT_AUDIO

    private fun selectVideoOption(options: List<VideoQualityOption>, target: DownloadQuality): VideoQualityOption? {
        if (options.isEmpty()) return null
        val maxH = target.maxHeight ?: return options.maxByOrNull { (it.height ?: 0) * 100_000 + (it.bitrateKbps ?: 0) }
        val withH = options.filter { it.height != null }
        if (withH.isNotEmpty()) {
            return withH.filter { (it.height ?: 0) <= maxH }.maxByOrNull { it.height ?: 0 }
                ?: withH.minByOrNull { it.height ?: Int.MAX_VALUE }
        }
        return options.firstOrNull()
    }

    private fun selectAudioOption(options: List<AudioQualityOption>, preset: AudioQualityPreset): AudioQualityOption? {
        if (options.isEmpty()) return null
        val targetKbps = preset.bitrateKbps ?: return options.maxByOrNull { it.bitrateKbps ?: 0 }
        val withBr = options.filter { it.bitrateKbps != null }
        if (withBr.isNotEmpty()) {
            return withBr.filter { (it.bitrateKbps ?: 0) <= targetKbps }.maxByOrNull { it.bitrateKbps ?: 0 }
                ?: withBr.minByOrNull { kotlin.math.abs((it.bitrateKbps ?: 0) - targetKbps) }
        }
        return options.firstOrNull()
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

    private fun probeContentLength(url: String, userAgent: String, headers: Map<String, String> = emptyMap()): Long? {
        return runCatching {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "HEAD"
                instanceFollowRedirects = true
                connectTimeout = 5_000
                readTimeout = 5_000
                setRequestProperty("User-Agent", userAgent)
                headers.forEach { (k, v) -> setRequestProperty(k, v) }
            }
            conn.connect()
            val len = conn.contentLengthLong.takeIf { it > 0L }
            conn.disconnect()
            len
        }.getOrNull()
    }

    private fun probeUrlExists(url: String, userAgent: String): Boolean {
        return runCatching {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "HEAD"
                instanceFollowRedirects = true
                connectTimeout = 4_000
                readTimeout = 4_000
                setRequestProperty("User-Agent", userAgent)
            }
            conn.connect()
            val code = conn.responseCode
            conn.disconnect()
            code in 200..299
        }.getOrDefault(false)
    }

    private fun openConnectionFollowingRedirects(
        startUrl: String,
        userAgent: String,
        headers: Map<String, String> = emptyMap(),
        connectTimeoutMs: Int = 15_000,
        readTimeoutMs: Int = 15_000
    ): HttpURLConnection {
        var currentUrl = startUrl
        repeat(8) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                setRequestProperty("User-Agent", headers["User-Agent"] ?: userAgent)
                headers.forEach { (k, v) ->
                    if (!k.equals("User-Agent", ignoreCase = true)) setRequestProperty(k, v)
                }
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

    private fun postJson(
        url: String,
        jsonBody: String,
        userAgent: String,
        extraHeaders: Map<String, String> = emptyMap()
    ): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 15_000
            readTimeout = 15_000
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("User-Agent", userAgent)
            extraHeaders.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        return try {
            conn.outputStream.use { it.write(jsonBody.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code >= 400) error("HTTP $code")
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun fetchTextFollowingRedirects(
        url: String,
        userAgent: String,
        headers: Map<String, String> = emptyMap()
    ): Triple<String, String, String> {
        val conn = openConnectionFollowingRedirects(url, userAgent, headers)
        return try {
            val finalUrl = conn.url.toString()
            val ctype = conn.contentType ?: ""
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            Triple(finalUrl, ctype, body)
        } finally {
            conn.disconnect()
        }
    }

    private fun parseContentRangeTotal(headerVal: String?): Long? {
        if (headerVal.isNullOrBlank()) return null
        val slash = headerVal.lastIndexOf('/')
        if (slash < 0) return null
        return headerVal.substring(slash + 1).trim().toLongOrNull()?.takeIf { it > 0L }
    }

    private fun parseContentDispositionFilename(headerVal: String?): String? {
        if (headerVal.isNullOrBlank()) return null
        for (part in headerVal.split(';')) {
            val trimmed = part.trim()
            val low = trimmed.lowercase(Locale.US)
            if (low.startsWith("filename*=")) {
                val raw = trimmed.substringAfter('=').trim()
                val clean = raw.removePrefix("UTF-8''").removePrefix("utf-8''").trim('"')
                if (clean.isNotBlank()) return clean
            } else if (low.startsWith("filename=")) {
                val clean = trimmed.substringAfter('=').trim().trim('"')
                if (clean.isNotBlank()) return clean
            }
        }
        return null
    }

    private fun mimeForExtension(ext: String, isAudio: Boolean): String = when (ext.lowercase(Locale.US)) {
        "jpg", "jpeg", "jfif" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "avif" -> "image/avif"
        "svg" -> "image/svg+xml"
        "bmp" -> "image/bmp"
        "ico" -> "image/x-icon"
        "pdf" -> "application/pdf"
        "zip" -> "application/zip"
        "apk" -> "application/vnd.android.package-archive"
        "json" -> "application/json"
        "csv" -> "text/csv"
        "txt", "srt", "vtt" -> "text/plain"
        "mkv" -> "video/x-matroska"
        "webm" -> if (isAudio) "audio/webm" else "video/webm"
        "mov" -> "video/quicktime"
        "mp3" -> "audio/mpeg"
        "m4a", "aac" -> "audio/mp4"
        "opus", "ogg" -> "audio/ogg"
        "flac" -> "audio/flac"
        "wav" -> "audio/wav"
        "mp4" -> "video/mp4"
        else -> "application/octet-stream"
    }

    private fun guessExtension(url: String, contentType: String): String {
        val urlExt = PlaylistLinkDetector.urlExtLower(url)
        if (urlExt.isNotBlank() && urlExt !in setOf("php", "html", "htm", "asp", "aspx")) {
            return urlExt
        }
        val qLow = url.lowercase(Locale.US)
        when {
            "format=jpg" in qLow || "format=jpeg" in qLow -> return "jpg"
            "format=png" in qLow -> return "png"
            "format=webp" in qLow -> return "webp"
            "format=gif" in qLow -> return "gif"
        }
        val ct = contentType.lowercase(Locale.US)
        return when {
            "image/jpeg" in ct || "image/jpg" in ct -> "jpg"
            "image/png" in ct -> "png"
            "image/webp" in ct -> "webp"
            "image/gif" in ct -> "gif"
            "image/avif" in ct -> "avif"
            "image/svg" in ct -> "svg"
            "image/bmp" in ct -> "bmp"
            "application/pdf" in ct -> "pdf"
            "application/zip" in ct || "x-zip-compressed" in ct -> "zip"
            "package-archive" in ct -> "apk"
            "application/json" in ct -> "json"
            "text/csv" in ct -> "csv"
            "text/plain" in ct -> "txt"
            "matroska" in ct -> "mkv"
            "webm" in ct -> "webm"
            "quicktime" in ct -> "mov"
            "audio/mpeg" in ct -> "mp3"
            "opus" in ct -> "opus"
            "flac" in ct -> "flac"
            ct.startsWith("audio/") -> "m4a"
            else -> "mp4"
        }
    }

    private data class DownloadedMeta(
        val ext: String,
        val contentType: String,
        val dispositionFilename: String?
    )

    private fun downloadDirectToFile(
        jobId: String,
        url: String,
        userAgent: String,
        headers: Map<String, String> = emptyMap(),
        outFile: File,
        cancelFlag: AtomicBoolean,
        progressMin: Float = 0.03f,
        progressMax: Float = 0.99f
    ): String = downloadDirectToFileWithMeta(
        jobId = jobId,
        url = url,
        userAgent = userAgent,
        headers = headers,
        outFile = outFile,
        cancelFlag = cancelFlag,
        progressMin = progressMin,
        progressMax = progressMax
    ).ext

    private fun downloadDirectToFileWithMeta(
        jobId: String,
        url: String,
        userAgent: String,
        headers: Map<String, String> = emptyMap(),
        outFile: File,
        cancelFlag: AtomicBoolean,
        progressMin: Float = 0.03f,
        progressMax: Float = 0.99f
    ): DownloadedMeta {
        val chunkBytes = 2L * 1024L * 1024L
        val sanitizedHeaders = headers.filterKeys { !it.equals("Range", ignoreCase = true) }
        val urlHasRange = "&range=" in url || "?range=" in url
        val firstHeaders = if (urlHasRange) {
            sanitizedHeaders
        } else {
            sanitizedHeaders + ("Range" to "bytes=0-${chunkBytes - 1}")
        }
        val firstConn = try {
            openConnectionFollowingRedirects(
                url,
                userAgent,
                firstHeaders,
                connectTimeoutMs = 20_000,
                readTimeoutMs = 30_000
            )
        } catch (err: IllegalStateException) {
            val msg = err.message.orEmpty()
            if (!urlHasRange && ("HTTP 400" in msg || "HTTP 416" in msg || "HTTP 501" in msg)) {
                openConnectionFollowingRedirects(
                    url,
                    userAgent,
                    sanitizedHeaders,
                    connectTimeoutMs = 20_000,
                    readTimeoutMs = 30_000
                )
            } else {
                throw err
            }
        }
        val firstCode = firstConn.responseCode
        val rangeTotal = if (firstCode == HttpURLConnection.HTTP_PARTIAL) {
            parseContentRangeTotal(firstConn.getHeaderField("Content-Range"))
        } else {
            null
        }
        val total = rangeTotal ?: firstConn.contentLengthLong
        val finalUrl = firstConn.url.toString()
        val respCt = firstConn.contentType ?: ""
        val respDisp = parseContentDispositionFilename(firstConn.getHeaderField("Content-Disposition"))
        val ext = guessExtension(finalUrl, respCt)
        var downloaded = 0L
        val started = System.currentTimeMillis()
        var lastEmit = started

        FileOutputStream(outFile).use { output ->
            val buf = ByteArray(64 * 1024)
            fun streamConnection(conn: HttpURLConnection): Long {
                var readInConn = 0L
                try {
                    conn.inputStream.use { input ->
                        while (true) {
                            if (cancelFlag.get()) error("Cancelled")
                            val n = input.read(buf)
                            if (n <= 0) break
                            output.write(buf, 0, n)
                            downloaded += n
                            readInConn += n
                            val now = System.currentTimeMillis()
                            if (now - lastEmit >= 180L) {
                                val elapsedSec = ((now - started).coerceAtLeast(100L)) / 1000.0
                                val mbps = (downloaded / elapsedSec) / (1024.0 * 1024.0)
                                val rawFrac = if (total > 0) (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0.5f
                                val prog = progressMin + rawFrac * (progressMax - progressMin)
                                val sizePart = if (total > 0) "${formatCompactBytes(downloaded)} / ${formatCompactBytes(total)} · " else ""
                                updateJob(jobId) {
                                    it.copy(
                                        status = LinkDownloadStatus.DOWNLOADING,
                                        progress = prog.coerceIn(progressMin, progressMax),
                                        statusText = "$sizePart%.1f MB/s".format(Locale.US, mbps),
                                        downloadedBytes = downloaded,
                                        totalBytes = total.coerceAtLeast(0L)
                                    )
                                }
                                lastEmit = now
                            }
                        }
                    }
                } finally {
                    conn.disconnect()
                }
                return readInConn
            }

            streamConnection(firstConn)
            if (rangeTotal != null) {
                while (downloaded < rangeTotal) {
                    if (cancelFlag.get()) error("Cancelled")
                    val end = (downloaded + chunkBytes - 1L).coerceAtMost(rangeTotal - 1L)
                    val chunkConn = openConnectionFollowingRedirects(
                        finalUrl,
                        userAgent,
                        sanitizedHeaders + ("Range" to "bytes=$downloaded-$end"),
                        connectTimeoutMs = 20_000,
                        readTimeoutMs = 30_000
                    )
                    val readChunk = streamConnection(chunkConn)
                    if (readChunk <= 0L) error("Unexpected EOF while downloading range chunk")
                }
            }
        }
        return DownloadedMeta(ext = ext, contentType = respCt, dispositionFilename = respDisp)
    }

    private fun selectHlsVariant(variants: List<DetectedPlaylistEntry>, quality: DownloadQuality): String? {
        if (variants.isEmpty()) return null
        val targetHeight = quality.maxHeight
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
        headers: Map<String, String> = emptyMap(),
        outFile: File,
        cancelFlag: AtomicBoolean
    ) {
        var (_, _, playlistBody) = fetchTextFollowingRedirects(m3u8Url, userAgent, headers)
        var baseUrl = m3u8Url
        if ("#EXT-X-STREAM-INF" in playlistBody) {
            val variants = PlaylistLinkDetector.parseM3uOrHls(baseUrl, playlistBody)
            val chosen = selectHlsVariant(variants, quality) ?: error("No HLS stream variant found")
            val next = fetchTextFollowingRedirects(chosen, userAgent, headers)
            baseUrl = next.first
            playlistBody = next.third
        }
        val segments = PlaylistLinkDetector.parseM3uOrHls(baseUrl, playlistBody)
        require(segments.isNotEmpty()) { "HLS playlist has no media segments" }
        FileOutputStream(outFile).use { output ->
            segments.forEachIndexed { idx, seg ->
                if (cancelFlag.get()) error("Cancelled")
                val conn = openConnectionFollowingRedirects(seg.url, userAgent, headers, connectTimeoutMs = 15_000, readTimeoutMs = 20_000)
                try {
                    conn.inputStream.use { it.copyTo(output) }
                } finally {
                    conn.disconnect()
                }
                val prog = ((idx + 1).toFloat() / segments.size.toFloat()).coerceIn(0.05f, 0.96f)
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

    private fun muxVideoAndAudioFast(videoFile: File, audioFile: File, outFile: File): Boolean {
        return runCatching {
            val vExtractor = MediaExtractor().apply { setDataSource(videoFile.absolutePath) }
            val aExtractor = MediaExtractor().apply { setDataSource(audioFile.absolutePath) }
            val muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            try {
                var vTrack = -1
                var vFormat: MediaFormat? = null
                for (i in 0 until vExtractor.trackCount) {
                    val fmt = vExtractor.getTrackFormat(i)
                    if (fmt.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true) {
                        vTrack = i
                        vFormat = fmt
                        break
                    }
                }
                var aTrack = -1
                var aFormat: MediaFormat? = null
                for (i in 0 until aExtractor.trackCount) {
                    val fmt = aExtractor.getTrackFormat(i)
                    if (fmt.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                        aTrack = i
                        aFormat = fmt
                        break
                    }
                }
                if (vTrack < 0 || aTrack < 0 || vFormat == null || aFormat == null) return@runCatching false

                vExtractor.selectTrack(vTrack)
                aExtractor.selectTrack(aTrack)
                val outVideoTrack = muxer.addTrack(vFormat)
                val outAudioTrack = muxer.addTrack(aFormat)
                muxer.start()

                val buf = ByteBuffer.allocate(1024 * 1024)
                val info = MediaCodec.BufferInfo()
                copyExtractorSamples(vExtractor, outVideoTrack, muxer, buf, info)
                copyExtractorSamples(aExtractor, outAudioTrack, muxer, buf, info)
                true
            } finally {
                runCatching { muxer.stop() }
                runCatching { muxer.release() }
                runCatching { vExtractor.release() }
                runCatching { aExtractor.release() }
            }
        }.getOrDefault(false)
    }

    private fun copyExtractorSamples(
        extractor: MediaExtractor,
        outTrack: Int,
        muxer: MediaMuxer,
        buf: ByteBuffer,
        info: MediaCodec.BufferInfo
    ) {
        while (true) {
            val sampleSize = extractor.readSampleData(buf, 0)
            if (sampleSize < 0) break
            val sampleFlags = extractor.sampleFlags
            var bufferFlags = 0
            if ((sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                bufferFlags = bufferFlags or MediaCodec.BUFFER_FLAG_KEY_FRAME
            }
            if ((sampleFlags and MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME) != 0) {
                bufferFlags = bufferFlags or MediaCodec.BUFFER_FLAG_PARTIAL_FRAME
            }
            info.offset = 0
            info.size = sampleSize
            info.presentationTimeUs = extractor.sampleTime
            info.flags = bufferFlags
            muxer.writeSampleData(outTrack, buf, info)
            extractor.advance()
        }
    }

    @OptIn(UnstableApi::class)
    private suspend fun exportAudioWithMedia3(
        context: Context,
        inputFile: File,
        outputFile: File,
        targetBitrateBps: Int,
        cancelFlag: AtomicBoolean,
        onProgress: (Float) -> Unit
    ) {
        val edited = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(inputFile)))
            .setRemoveVideo(true)
            .build()
        val encoderFactory = DefaultEncoderFactory.Builder(context.applicationContext)
            .setRequestedAudioEncoderSettings(
                AudioEncoderSettings.Builder()
                    .setBitrate(targetBitrateBps)
                    .build()
            )
            .setEnableFallback(true)
            .build()
        runMedia3Transformer(
            context = context,
            buildTransformer = { ctx ->
                Transformer.Builder(ctx)
                    .setLooper(Looper.getMainLooper())
                    .setAudioMimeType(MimeTypes.AUDIO_AAC)
                    .setEncoderFactory(encoderFactory)
                    .build()
            },
            start = { transformer -> transformer.start(edited, outputFile.absolutePath) },
            cancelFlag = cancelFlag,
            onProgress = onProgress
        )
    }

    @OptIn(UnstableApi::class)
    private suspend fun exportScaledVideoWithMedia3(
        context: Context,
        inputFile: File,
        outputFile: File,
        targetHeight: Int,
        cancelFlag: AtomicBoolean,
        onProgress: (Float) -> Unit
    ) {
        val edited = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(inputFile)))
            .setEffects(Effects(emptyList(), listOf(Presentation.createForHeight(targetHeight))))
            .build()
        val encoderFactory = DefaultEncoderFactory.Builder(context.applicationContext)
            .setRequestedVideoEncoderSettings(
                VideoEncoderSettings.Builder()
                    .setBitrate(
                        when {
                            targetHeight >= 1080 -> 4_500_000
                            targetHeight >= 720 -> 2_200_000
                            targetHeight >= 480 -> 1_100_000
                            else -> 650_000
                        }
                    )
                    .build()
            )
            .setEnableFallback(true)
            .build()
        runMedia3Transformer(
            context = context,
            buildTransformer = { ctx ->
                Transformer.Builder(ctx)
                    .setLooper(Looper.getMainLooper())
                    .setVideoMimeType(MimeTypes.VIDEO_H264)
                    .setAudioMimeType(MimeTypes.AUDIO_AAC)
                    .setEncoderFactory(encoderFactory)
                    .build()
            },
            start = { transformer -> transformer.start(edited, outputFile.absolutePath) },
            cancelFlag = cancelFlag,
            onProgress = onProgress
        )
    }

    @OptIn(UnstableApi::class)
    private suspend fun exportMuxedWithMedia3(
        context: Context,
        videoFile: File,
        audioFile: File,
        outputFile: File,
        targetHeight: Int?,
        cancelFlag: AtomicBoolean,
        onProgress: (Float) -> Unit
    ) {
        val vEffects = if (targetHeight != null) {
            Effects(emptyList(), listOf(Presentation.createForHeight(targetHeight)))
        } else Effects.EMPTY
        val vItem = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(videoFile)))
            .setRemoveAudio(true)
            .setEffects(vEffects)
            .build()
        val aItem = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(audioFile)))
            .setRemoveVideo(true)
            .build()
        val composition = Composition.Builder(
            listOf(
                androidx.media3.transformer.EditedMediaItemSequence.Builder(vItem).build(),
                androidx.media3.transformer.EditedMediaItemSequence.Builder(aItem).build()
            )
        ).build()
        runMedia3Transformer(
            context = context,
            buildTransformer = { ctx ->
                Transformer.Builder(ctx)
                    .setLooper(Looper.getMainLooper())
                    .setVideoMimeType(MimeTypes.VIDEO_H264)
                    .setAudioMimeType(MimeTypes.AUDIO_AAC)
                    .build()
            },
            start = { transformer -> transformer.start(composition, outputFile.absolutePath) },
            cancelFlag = cancelFlag,
            onProgress = onProgress
        )
    }

    @OptIn(UnstableApi::class)
    private suspend fun runMedia3Transformer(
        context: Context,
        buildTransformer: (Context) -> Transformer,
        start: (Transformer) -> Unit,
        cancelFlag: AtomicBoolean,
        onProgress: (Float) -> Unit
    ) = suspendCancellableCoroutine<Unit> { cont ->
        val mainHandler = Handler(Looper.getMainLooper())
        val finished = AtomicBoolean(false)
        var poller: Runnable? = null
        var activeTransformer: Transformer? = null

        mainHandler.post {
            if (cancelFlag.get()) {
                if (finished.compareAndSet(false, true)) cont.resumeWithException(IllegalStateException("Cancelled"))
                return@post
            }
            runCatching {
                val transformer = buildTransformer(context.applicationContext)
                activeTransformer = transformer
                transformer.addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        if (!finished.compareAndSet(false, true)) return
                        poller?.let { mainHandler.removeCallbacks(it) }
                        onProgress(1f)
                        cont.resume(Unit)
                    }

                    override fun onError(
                        composition: Composition,
                        exportResult: ExportResult,
                        exportException: ExportException
                    ) {
                        if (!finished.compareAndSet(false, true)) return
                        poller?.let { mainHandler.removeCallbacks(it) }
                        cont.resumeWithException(exportException)
                    }
                })
                start(transformer)
                val holder = ProgressHolder()
                val p = object : Runnable {
                    override fun run() {
                        if (finished.get()) return
                        if (cancelFlag.get()) {
                            runCatching { transformer.cancel() }
                            if (finished.compareAndSet(false, true)) cont.resumeWithException(IllegalStateException("Cancelled"))
                            return
                        }
                        if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                            onProgress((holder.progress / 100f).coerceIn(0f, 0.99f))
                        }
                        mainHandler.postDelayed(this, 200L)
                    }
                }
                poller = p
                mainHandler.postDelayed(p, 200L)
            }.onFailure { err ->
                if (finished.compareAndSet(false, true)) cont.resumeWithException(err)
            }
        }

        cont.invokeOnCancellation {
            mainHandler.post {
                poller?.let { mainHandler.removeCallbacks(it) }
                runCatching { activeTransformer?.cancel() }
            }
        }
    }

    private fun saveFileToDownloads(
        srcFile: File,
        displayName: String,
        mimeType: String,
        assetKind: MediaAssetKind
    ): Uri {
        val isAudio = assetKind == MediaAssetKind.AUDIO
        val isImage = assetKind == MediaAssetKind.IMAGE
        val isFile = assetKind == MediaAssetKind.FILE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val (collection, relativeRoot) = when {
                isAudio -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_MUSIC
                isImage -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_PICTURES
                isFile -> MediaStore.Downloads.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_DOWNLOADS
                else -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_MOVIES
            }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "$relativeRoot/GX-Downloads")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val inserted = resolver.insert(collection, values)
                ?: error("Could not create MediaStore output")
            resolver.openOutputStream(inserted)?.use { out ->
                srcFile.inputStream().use { it.copyTo(out) }
            }
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            resolver.update(inserted, values, null, null)
            return inserted
        }
        val basePub = Environment.getExternalStoragePublicDirectory(
            when {
                isAudio -> Environment.DIRECTORY_MUSIC
                isImage -> Environment.DIRECTORY_PICTURES
                isFile -> Environment.DIRECTORY_DOWNLOADS
                else -> Environment.DIRECTORY_MOVIES
            }
        )
        val dir = File(basePub, "GX-Downloads")
        dir.mkdirs()
        val dotIdx = displayName.lastIndexOf('.')
        val baseStem = if (dotIdx > 0) displayName.substring(0, dotIdx) else displayName
        val extSuffix = if (dotIdx > 0) displayName.substring(dotIdx) else when {
            isAudio -> ".m4a"
            isImage -> ".jpg"
            isFile -> ".bin"
            else -> ".mp4"
        }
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

    companion object {
        private const val DEFAULT_MOBILE_UA =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8 Pro) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
        private const val DEFAULT_DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
    }
}
