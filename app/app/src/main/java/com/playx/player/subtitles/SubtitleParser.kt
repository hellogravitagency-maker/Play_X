package com.playx.player.subtitles

import android.content.Context
import android.net.Uri
import com.playx.player.model.SubtitleCue
import java.io.BufferedReader
import java.io.InputStreamReader

/**
 * Multi-format subtitle parser supporting SRT, WebVTT, ASS/SSA, MicroDVD (.sub), SubViewer 2.0 (.sub),
 * SAMI (.smi), MPL2 (.mpl), and TMPlayer (.txt), modeled after MX Player's `SubtitleFactory` registry.
 */
object SubtitleParser {

    fun parseFromUri(context: Context, uri: Uri): List<SubtitleCue> {
        val raw = context.contentResolver.openInputStream(uri)?.use { stream ->
            BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).readText()
        } ?: return emptyList()
        val path = uri.toString().lowercase()
        return parseText(raw, path)
    }

    fun parseText(rawInput: String, hintName: String = ""): List<SubtitleCue> {
        val text = rawInput.removePrefix("\uFEFF").replace("\r\n", "\n").replace("\r", "\n")
        val lower = hintName.lowercase()
        val trimmed = text.trimStart()
        return when {
            lower.endsWith(".vtt") || trimmed.startsWith("WEBVTT") -> parseVtt(text)
            lower.endsWith(".ass") || lower.endsWith(".ssa") || text.contains("[Events]") -> parseAss(text)
            lower.endsWith(".mpl") || Regex("^\\[\\d+]\\[\\d+]").containsMatchIn(trimmed) -> parseMpl2(text)
            lower.endsWith(".sub") && trimmed.startsWith("{") -> parseMicroDvd(text)
            lower.endsWith(".sub") || trimmed.startsWith("[INFORMATION]") -> parseSubViewer2(text)
            lower.endsWith(".smi") || lower.endsWith(".sami") || text.contains("<SAMI", ignoreCase = true) -> parseSami(text)
            lower.endsWith(".txt") && Regex("^\\d{1,2}:\\d{2}:\\d{2}:").containsMatchIn(trimmed) -> parseTmPlayer(text)
            else -> parseSrt(text)
        }
    }

    private fun parseSrt(text: String): List<SubtitleCue> {
        val cues = mutableListOf<SubtitleCue>()
        val blocks = text.split(Regex("\n{2,}"))
        var idx = 0
        for (block in blocks) {
            val lines = block.trim().lines()
            if (lines.isEmpty()) continue
            val timingLineIdx = lines.indexOfFirst { it.contains("-->") }
            if (timingLineIdx == -1) continue
            val times = parseArrowTiming(lines[timingLineIdx]) ?: continue
            val body = lines.drop(timingLineIdx + 1).joinToString("\n")
                .replace(Regex("<[^>]+>"), "")
                .trim()
            if (body.isNotEmpty()) {
                cues.add(SubtitleCue(idx++, times.first, times.second, body))
            }
        }
        return cues.sortedBy { it.startMs }
    }

    private fun parseVtt(text: String): List<SubtitleCue> {
        val body = text.substringAfter("WEBVTT").trim()
        return parseSrt(body)
    }

    private fun parseAss(text: String): List<SubtitleCue> {
        val cues = mutableListOf<SubtitleCue>()
        var idx = 0
        for (line in text.lines()) {
            if (!line.startsWith("Dialogue:", ignoreCase = true)) continue
            val parts = line.substringAfter(":").split(",", limit = 10)
            if (parts.size < 10) continue
            val startMs = parseAssTimestamp(parts[1].trim()) ?: continue
            val endMs = parseAssTimestamp(parts[2].trim()) ?: continue
            val dialogue = parts[9]
                .replace(Regex("\\{[^}]*\\}"), "")
                .replace("\\N", "\n")
                .replace("\\n", "\n")
                .trim()
            if (dialogue.isNotEmpty()) {
                cues.add(SubtitleCue(idx++, startMs, endMs, dialogue))
            }
        }
        return cues.sortedBy { it.startMs }
    }

    private fun parseMicroDvd(text: String, fps: Double = 23.976): List<SubtitleCue> {
        val cues = mutableListOf<SubtitleCue>()
        val regex = Regex("^\\{(\\d+)\\}\\{(\\d+)\\}(.+)$")
        var idx = 0
        for (line in text.lines()) {
            val match = regex.matchEntire(line.trim()) ?: continue
            val startFrame = match.groupValues[1].toLongOrNull() ?: continue
            val endFrame = match.groupValues[2].toLongOrNull() ?: continue
            val startMs = ((startFrame / fps) * 1000.0).toLong()
            val endMs = ((endFrame / fps) * 1000.0).toLong()
            val body = match.groupValues[3].replace("|", "\n").trim()
            if (body.isNotEmpty()) {
                cues.add(SubtitleCue(idx++, startMs, endMs, body))
            }
        }
        return cues.sortedBy { it.startMs }
    }

    private fun parseSami(text: String): List<SubtitleCue> {
        val cues = mutableListOf<SubtitleCue>()
        val syncRegex = Regex("<SYNC\\s+Start=(\\d+)>(.*?)(?=<SYNC\\s+Start=|$)", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        val matches = syncRegex.findAll(text).toList()
        var idx = 0
        for (i in matches.indices) {
            val startMs = matches[i].groupValues[1].toLongOrNull() ?: continue
            val endMs = matches.getOrNull(i + 1)?.groupValues?.get(1)?.toLongOrNull() ?: (startMs + 4000L)
            val body = matches[i].groupValues[2]
                .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
                .replace(Regex("<[^>]+>"), "")
                .replace("&nbsp;", " ")
                .trim()
            if (body.isNotEmpty()) {
                cues.add(SubtitleCue(idx++, startMs, endMs, body))
            }
        }
        return cues.sortedBy { it.startMs }
    }

    private fun parseMpl2(text: String): List<SubtitleCue> {
        val cues = mutableListOf<SubtitleCue>()
        val regex = Regex("^\\[(\\d+)]\\[(\\d+)](.+)$")
        var idx = 0
        for (line in text.lines()) {
            val match = regex.matchEntire(line.trim()) ?: continue
            val startMs = (match.groupValues[1].toLongOrNull() ?: continue) * 100L
            val endMs = (match.groupValues[2].toLongOrNull() ?: continue) * 100L
            val body = match.groupValues[3].replace("|", "\n").replace(Regex("^/"), "").trim()
            if (body.isNotEmpty() && endMs > startMs) {
                cues.add(SubtitleCue(idx++, startMs, endMs, body))
            }
        }
        return cues.sortedBy { it.startMs }
    }

    private fun parseSubViewer2(text: String): List<SubtitleCue> {
        val cues = mutableListOf<SubtitleCue>()
        val blocks = text.split(Regex("\n{2,}"))
        var idx = 0
        for (block in blocks) {
            val lines = block.trim().lines()
            if (lines.size < 2) continue
            val timingParts = lines[0].split(",")
            if (timingParts.size != 2) continue
            val startMs = parseTimestamp(timingParts[0].trim()) ?: continue
            val endMs = parseTimestamp(timingParts[1].trim()) ?: continue
            val body = lines.drop(1).joinToString("\n").replace("[br]", "\n", ignoreCase = true).trim()
            if (body.isNotEmpty() && endMs > startMs) {
                cues.add(SubtitleCue(idx++, startMs, endMs, body))
            }
        }
        return cues.sortedBy { it.startMs }
    }

    private fun parseTmPlayer(text: String): List<SubtitleCue> {
        val cues = mutableListOf<SubtitleCue>()
        val regex = Regex("^(\\d{1,2}:\\d{2}:\\d{2}):(.*)$")
        val parsed = mutableListOf<Pair<Long, String>>()
        for (line in text.lines()) {
            val match = regex.matchEntire(line.trim()) ?: continue
            val startMs = parseTimestamp(match.groupValues[1]) ?: continue
            val body = match.groupValues[2].replace("|", "\n").trim()
            if (body.isNotEmpty()) {
                parsed.add(startMs to body)
            }
        }
        for (i in parsed.indices) {
            val (startMs, body) = parsed[i]
            val nextStart = parsed.getOrNull(i + 1)?.first
            val endMs = if (nextStart != null && nextStart > startMs) {
                minOf(nextStart - 10L, startMs + 4000L)
            } else {
                startMs + 4000L
            }
            cues.add(SubtitleCue(i, startMs, endMs, body))
        }
        return cues
    }

    private fun parseArrowTiming(line: String): Pair<Long, Long>? {
        val parts = line.split("-->")
        if (parts.size != 2) return null
        val start = parseTimestamp(parts[0].trim().substringBefore(" ")) ?: return null
        val end = parseTimestamp(parts[1].trim().substringBefore(" ")) ?: return null
        return start to end
    }

    private fun parseTimestamp(raw: String): Long? {
        val normalized = raw.replace(',', '.').trim()
        val pieces = normalized.split(":")
        return when (pieces.size) {
            3 -> {
                val h = pieces[0].toLongOrNull() ?: return null
                val m = pieces[1].toLongOrNull() ?: return null
                val sMs = (pieces[2].toDoubleOrNull() ?: return null) * 1000.0
                (h * 3600_000L) + (m * 60_000L) + sMs.toLong()
            }
            2 -> {
                val m = pieces[0].toLongOrNull() ?: return null
                val sMs = (pieces[1].toDoubleOrNull() ?: return null) * 1000.0
                (m * 60_000L) + sMs.toLong()
            }
            else -> null
        }
    }

    private fun parseAssTimestamp(raw: String): Long? {
        val pieces = raw.split(":")
        if (pieces.size != 3) return null
        val h = pieces[0].toLongOrNull() ?: return null
        val m = pieces[1].toLongOrNull() ?: return null
        val sMs = (pieces[2].toDoubleOrNull() ?: return null) * 1000.0
        return (h * 3600_000L) + (m * 60_000L) + sMs.toLong()
    }

    fun findActiveCue(
        cues: List<SubtitleCue>,
        positionMs: Long,
        syncOffsetMs: Long,
        subtitleSpeed: Float = 1.0f
    ): SubtitleCue? {
        if (cues.isEmpty()) return null
        val effectivePos = (positionMs * subtitleSpeed.coerceIn(0.5f, 2.0f)).toLong() - syncOffsetMs
        val upper = upperBoundStart(cues, effectivePos)
        var best: SubtitleCue? = null
        var i = upper - 1
        while (i >= 0 && (effectivePos - cues[i].startMs) <= 120_000L) {
            val cue = cues[i]
            if (effectivePos <= cue.endMs) {
                best = cue
            }
            i--
        }
        return best
    }

    fun findAdjacentCueStartMs(
        cues: List<SubtitleCue>,
        positionMs: Long,
        syncOffsetMs: Long,
        deltaIndex: Int,
        subtitleSpeed: Float = 1.0f
    ): Long? {
        if (cues.isEmpty()) return null
        val speed = subtitleSpeed.coerceIn(0.5f, 2.0f)
        val effectivePos = (positionMs * speed).toLong() - syncOffsetMs
        val upper = upperBoundStart(cues, effectivePos)
        var currentIdx = -1
        var i = upper - 1
        while (i >= 0 && (effectivePos - cues[i].startMs) <= 120_000L) {
            if (effectivePos <= cues[i].endMs) {
                currentIdx = i
            }
            i--
        }
        val targetIdx = if (currentIdx >= 0) {
            (currentIdx + deltaIndex).coerceIn(0, cues.lastIndex)
        } else if (deltaIndex > 0) {
            if (upper in cues.indices) upper else cues.lastIndex
        } else {
            (upper - 1).coerceAtLeast(0)
        }
        return ((cues[targetIdx].startMs + syncOffsetMs) / speed).toLong().coerceAtLeast(0L)
    }

    private fun upperBoundStart(cues: List<SubtitleCue>, targetMs: Long): Int {
        var lo = 0
        var hi = cues.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (cues[mid].startMs <= targetMs) {
                lo = mid + 1
            } else {
                hi = mid
            }
        }
        return lo
    }
}
