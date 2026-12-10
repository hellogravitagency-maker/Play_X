package com.playx.player.subtitles

import android.content.Context
import android.net.Uri
import com.playx.player.model.SubtitleCue
import com.playx.player.model.VideoItem
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class TranscriptHit(
    val videoUri: String,
    val videoTitle: String,
    val subtitleName: String,
    val timestampMs: Long,
    val text: String
)

/**
 * Local transcript index over sidecar subtitles (`.srt`, `.vtt`, `.ass`, etc.) and
 * offline AI-generated `.srt` files (`filesDir/ai_subtitles`), enabling exact-timestamp jumps.
 */
object TranscriptSearchIndex {
    private const val INDEX_FILE = "gx_transcript_index_v1.json"
    private val SUB_EXTS = setOf("srt", "vtt", "ass", "ssa", "sub", "smi", "mpl", "txt")

    fun aiSubtitlesDir(context: Context): File =
        File(context.applicationContext.filesDir, "ai_subtitles").apply { mkdirs() }

    private fun indexFile(context: Context): File =
        File(context.applicationContext.filesDir, INDEX_FILE)

    fun searchCues(
        cues: List<SubtitleCue>,
        videoUri: String,
        videoTitle: String,
        subtitleName: String,
        query: String,
        maxHits: Int = 30
    ): List<TranscriptHit> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        val out = mutableListOf<TranscriptHit>()
        for (cue in cues) {
            val flat = cue.text.replace('\n', ' ').trim()
            if (flat.lowercase().contains(q)) {
                out.add(
                    TranscriptHit(
                        videoUri = videoUri,
                        videoTitle = videoTitle,
                        subtitleName = subtitleName,
                        timestampMs = cue.startMs,
                        text = flat
                    )
                )
                if (out.size >= maxHits) break
            }
        }
        return out
    }

    fun findSubtitleFilesForVideo(
        videoPathOrUri: String,
        aiDir: File,
        explicitSubtitleUri: Uri? = null
    ): List<File> {
        val out = LinkedHashSet<File>()
        if (explicitSubtitleUri?.scheme == "file" && !explicitSubtitleUri.path.isNullOrBlank()) {
            val f = File(explicitSubtitleUri.path!!)
            if (f.isFile) out.add(f)
        }
        val videoFile = when {
            videoPathOrUri.startsWith("file://") -> Uri.parse(videoPathOrUri).path?.let(::File)
            videoPathOrUri.startsWith("/") -> File(videoPathOrUri)
            else -> null
        }
        val stem = videoFile?.nameWithoutExtension?.lowercase()
            ?: Uri.parse(videoPathOrUri).lastPathSegment?.substringBeforeLast('.')?.lowercase()
        if (stem.isNullOrBlank()) return out.toList()

        fun scanDir(dir: File?) {
            if (dir == null || !dir.isDirectory) return
            dir.listFiles()?.forEach { child ->
                if (!child.isFile) return@forEach
                val ext = child.extension.lowercase()
                if (ext !in SUB_EXTS) return@forEach
                val fstem = child.nameWithoutExtension.lowercase()
                if (fstem == stem || fstem.startsWith("$stem.") || fstem.startsWith("${stem}_")) {
                    out.add(child)
                }
            }
        }

        scanDir(videoFile?.parentFile)
        scanDir(aiDir)
        return out.toList()
    }

    @Synchronized
    fun rebuildForVideos(
        context: Context,
        videos: List<VideoItem>,
        aiDir: File = aiSubtitlesDir(context)
    ) {
        val records = JSONArray()
        for (video in videos) {
            val pathOrUri = if (video.uri.scheme == "file" && !video.uri.path.isNullOrBlank()) {
                video.uri.path!!
            } else if (video.folderPath.isNotBlank() && video.displayName.isNotBlank()) {
                File(video.folderPath, video.displayName).absolutePath
            } else {
                video.uri.toString()
            }
            val subFiles = findSubtitleFilesForVideo(pathOrUri, aiDir, video.subtitleUri)
            for (sf in subFiles) {
                val raw = runCatching { sf.readText(Charsets.UTF_8) }.getOrNull() ?: continue
                val cues = SubtitleParser.parseText(raw, sf.name)
                if (cues.isEmpty()) continue
                records.put(buildRecordJson(video.uri.toString(), video.title, sf.name, cues))
            }
        }
        runCatching { indexFile(context).writeText(records.toString(), Charsets.UTF_8) }
    }

    @Synchronized
    fun upsertVideoCues(
        context: Context,
        videoUri: String,
        videoTitle: String,
        subtitleName: String,
        cues: List<SubtitleCue>
    ) {
        if (cues.isEmpty()) return
        val existing = loadRawArray(context)
        val next = JSONArray()
        for (i in 0 until existing.length()) {
            val obj = existing.optJSONObject(i) ?: continue
            if (obj.optString("uri") == videoUri && obj.optString("sub") == subtitleName) continue
            next.put(obj)
        }
        next.put(buildRecordJson(videoUri, videoTitle, subtitleName, cues))
        runCatching { indexFile(context).writeText(next.toString(), Charsets.UTF_8) }
    }

    @Synchronized
    fun searchIndex(
        context: Context,
        query: String,
        maxHits: Int = 20
    ): List<TranscriptHit> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        val arr = loadRawArray(context)
        val out = mutableListOf<TranscriptHit>()
        for (i in 0 until arr.length()) {
            val rec = arr.optJSONObject(i) ?: continue
            val uri = rec.optString("uri")
            val title = rec.optString("title")
            val sub = rec.optString("sub")
            val cues = rec.optJSONArray("cues") ?: continue
            for (j in 0 until cues.length()) {
                val c = cues.optJSONObject(j) ?: continue
                val txt = c.optString("t")
                if (txt.lowercase().contains(q)) {
                    out.add(
                        TranscriptHit(
                            videoUri = uri,
                            videoTitle = title,
                            subtitleName = sub,
                            timestampMs = c.optLong("s", 0L),
                            text = txt
                        )
                    )
                    if (out.size >= maxHits) return out
                }
            }
        }
        return out
    }

    private fun buildRecordJson(
        videoUri: String,
        videoTitle: String,
        subtitleName: String,
        cues: List<SubtitleCue>
    ): JSONObject {
        val cueArr = JSONArray()
        cues.take(4000).forEach { cue ->
            cueArr.put(
                JSONObject().apply {
                    put("s", cue.startMs)
                    put("t", cue.text.replace('\n', ' ').trim())
                }
            )
        }
        return JSONObject().apply {
            put("uri", videoUri)
            put("title", videoTitle)
            put("sub", subtitleName)
            put("cues", cueArr)
        }
    }

    private fun loadRawArray(context: Context): JSONArray {
        val f = indexFile(context)
        if (!f.isFile) return JSONArray()
        return runCatching { JSONArray(f.readText(Charsets.UTF_8)) }.getOrDefault(JSONArray())
    }
}
