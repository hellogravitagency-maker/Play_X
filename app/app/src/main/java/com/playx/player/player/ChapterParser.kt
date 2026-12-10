package com.playx.player.player

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.playx.player.model.VideoChapter
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.charset.StandardCharsets

/**
 * Lightweight zero-dependency container chapter reader for MKV/WebM (EBML Chapters)
 * and MP4/M4V (`moov/udta/chpl`), using O(1) seeks over media payloads (`mdat` / `Cluster`).
 */
object ChapterParser {
    private const val MAX_CHAPTER_BYTES = 2 * 1024 * 1024L

    interface SeekableSource : AutoCloseable {
        fun size(): Long
        fun position(): Long
        fun position(pos: Long)
        fun readBytes(dst: ByteArray, offset: Int, length: Int): Int
    }

    private class ChannelSource(
        private val channel: FileChannel,
        private val closer: AutoCloseable
    ) : SeekableSource {
        private val totalSize = runCatching { channel.size() }.getOrDefault(0L)
        override fun size(): Long = totalSize
        override fun position(): Long = channel.position()
        override fun position(pos: Long) {
            channel.position(pos.coerceIn(0L, totalSize))
        }

        override fun readBytes(dst: ByteArray, offset: Int, length: Int): Int {
            val buf = ByteBuffer.wrap(dst, offset, length)
            var readTotal = 0
            while (buf.hasRemaining()) {
                val n = channel.read(buf)
                if (n <= 0) break
                readTotal += n
            }
            return readTotal
        }

        override fun close() {
            closer.close()
        }
    }

    private class ByteArraySource(private val bytes: ByteArray) : SeekableSource {
        private var pos = 0L
        override fun size(): Long = bytes.size.toLong()
        override fun position(): Long = pos
        override fun position(pos: Long) {
            this.pos = pos.coerceIn(0L, bytes.size.toLong())
        }

        override fun readBytes(dst: ByteArray, offset: Int, length: Int): Int {
            val avail = (bytes.size.toLong() - pos).coerceAtLeast(0L).toInt()
            val n = minOf(length, avail)
            if (n <= 0) return 0
            System.arraycopy(bytes, pos.toInt(), dst, offset, n)
            pos += n
            return n
        }

        override fun close() {}
    }

    fun parseFromUri(context: Context, uri: Uri, durationMs: Long = 0L): List<VideoChapter> {
        val scheme = uri.scheme?.lowercase() ?: ""
        if (scheme == "http" || scheme == "https" || scheme == "gxstream") {
            return emptyList()
        }
        return runCatching {
            if (scheme == "file" || scheme.isEmpty()) {
                val path = uri.path ?: return@runCatching emptyList()
                val fis = FileInputStream(File(path))
                ChannelSource(fis.channel, fis).use { src -> parseSource(src, durationMs) }
            } else {
                val pfd: ParcelFileDescriptor =
                    context.contentResolver.openFileDescriptor(uri, "r") ?: return@runCatching emptyList()
                val fis = FileInputStream(pfd.fileDescriptor)
                ChannelSource(
                    fis.channel,
                    AutoCloseable {
                        runCatching { fis.close() }
                        runCatching { pfd.close() }
                    }
                ).use { src -> parseSource(src, durationMs) }
            }
        }.getOrDefault(emptyList())
    }

    fun parseBytes(bytes: ByteArray, durationMs: Long = 0L): List<VideoChapter> =
        ByteArraySource(bytes).use { parseSource(it, durationMs) }

    internal fun parseSource(src: SeekableSource, durationMs: Long = 0L): List<VideoChapter> {
        if (src.size() < 8L) return emptyList()
        val probe = ByteArray(12)
        src.position(0L)
        val n = src.readBytes(probe, 0, probe.size)
        if (n < 8) return emptyList()

        // EBML / Matroska / WebM header: 1A 45 DF A3
        if (probe[0] == 0x1A.toByte() &&
            probe[1] == 0x45.toByte() &&
            probe[2] == 0xDF.toByte() &&
            probe[3] == 0xA3.toByte()
        ) {
            src.position(0L)
            return normalizeChapterEnds(parseMatroskaChapters(src), durationMs)
        }

        // ISO BMFF / MP4: ftyp or top-level box header
        val fourCc = String(probe, 4, 4, StandardCharsets.US_ASCII)
        if (fourCc == "ftyp" || fourCc == "moov" || fourCc == "free" || fourCc == "wide" || fourCc == "mdat") {
            src.position(0L)
            return normalizeChapterEnds(parseMp4Chapters(src), durationMs)
        }
        return emptyList()
    }

    private fun normalizeChapterEnds(raw: List<VideoChapter>, durationMs: Long): List<VideoChapter> {
        if (raw.isEmpty()) return emptyList()
        val sorted = raw.sortedBy { it.startMs }
        return sorted.mapIndexed { idx, ch ->
            val nextStart = sorted.getOrNull(idx + 1)?.startMs
            val resolvedEnd = when {
                ch.endMs > ch.startMs -> ch.endMs
                nextStart != null && nextStart > ch.startMs -> nextStart
                durationMs > ch.startMs -> durationMs
                else -> ch.startMs
            }
            ch.copy(
                startMs = ch.startMs.coerceAtLeast(0L),
                endMs = resolvedEnd.coerceAtLeast(ch.startMs),
                title = ch.title.ifBlank { "Chapter ${idx + 1}" }
            )
        }
    }

    // ---- ISO BMFF / MP4 (`moov/udta/chpl`) ----

    private fun parseMp4Chapters(src: SeekableSource): List<VideoChapter> {
        return walkMp4Boxes(src, 0L, src.size())
    }

    private fun walkMp4Boxes(src: SeekableSource, start: Long, end: Long): List<VideoChapter> {
        var pos = start
        val hdr = ByteArray(16)
        while (pos + 8L <= end) {
            src.position(pos)
            if (src.readBytes(hdr, 0, 8) < 8) break
            val size32 = readU32(hdr, 0)
            val type = String(hdr, 4, 4, StandardCharsets.US_ASCII)
            var hdrLen = 8L
            val boxSize = when (size32) {
                0L -> end - pos
                1L -> {
                    if (pos + 16L > end || src.readBytes(hdr, 8, 8) < 8) break
                    hdrLen = 16L
                    readS64(hdr, 8)
                }
                else -> size32
            }
            if (boxSize < hdrLen || pos + boxSize > end) break
            val payloadStart = pos + hdrLen
            val payloadEnd = pos + boxSize
            when (type) {
                "moov", "udta" -> {
                    val found = walkMp4Boxes(src, payloadStart, payloadEnd)
                    if (found.isNotEmpty()) return found
                }
                "chpl" -> {
                    val len = (payloadEnd - payloadStart).coerceAtMost(MAX_CHAPTER_BYTES).toInt()
                    if (len > 5) {
                        val data = ByteArray(len)
                        src.position(payloadStart)
                        if (src.readBytes(data, 0, len) == len) {
                            val parsed = parseChplPayload(data)
                            if (parsed.isNotEmpty()) return parsed
                        }
                    }
                }
            }
            pos = payloadEnd
        }
        return emptyList()
    }

    private fun parseChplPayload(data: ByteArray): List<VideoChapter> {
        if (data.size < 6) return emptyList()
        val version = data[0].toInt() and 0xFF
        var off = if (version == 1) 8 else 4
        if (off >= data.size) return emptyList()
        val count = data[off].toInt() and 0xFF
        off += 1
        val out = ArrayList<VideoChapter>(count)
        for (i in 0 until count) {
            if (off + 9 > data.size) break
            val ts100Ns = readS64(data, off)
            off += 8
            val titleLen = data[off].toInt() and 0xFF
            off += 1
            if (off + titleLen > data.size) break
            val title = String(data, off, titleLen, StandardCharsets.UTF_8)
                .trim()
                .ifBlank { "Chapter ${i + 1}" }
            off += titleLen
            val startMs = (ts100Ns / 10_000L).coerceAtLeast(0L)
            out.add(VideoChapter(startMs = startMs, endMs = startMs, title = title))
        }
        return out
    }

    // ---- Matroska / WebM EBML Chapters ----

    private const val ID_SEGMENT = 0x18538067
    private const val ID_SEEK_HEAD = 0x114D9B74
    private const val ID_SEEK = 0x4DBB
    private const val ID_SEEK_ID = 0x53AB
    private const val ID_SEEK_POSITION = 0x53AC
    private const val ID_CLUSTER = 0x1F43B675
    private const val ID_CHAPTERS = 0x1043A770
    private const val ID_EDITION_ENTRY = 0x45B9
    private const val ID_CHAPTER_ATOM = 0xB6
    private const val ID_CHAPTER_DISPLAY = 0x80
    private const val ID_CHAP_STRING = 0x85
    private const val ID_CHAPTER_TIME_START = 0x91
    private const val ID_CHAPTER_TIME_END = 0x92

    private fun parseMatroskaChapters(src: SeekableSource): List<VideoChapter> {
        var pos = 0L
        val limit = src.size()
        while (pos < limit) {
            src.position(pos)
            val id = readEbmlId(src) ?: break
            val sizeRes = readEbmlSize(src) ?: break
            val payloadStart = src.position()
            val elemEnd = if (sizeRes < 0L) limit else (payloadStart + sizeRes).coerceAtMost(limit)
            if (id == ID_SEGMENT) {
                return scanMatroskaSegment(src, payloadStart, elemEnd)
            }
            if (elemEnd <= payloadStart && sizeRes < 0L) break
            pos = elemEnd
        }
        return emptyList()
    }

    private fun scanMatroskaSegment(src: SeekableSource, segStart: Long, segEnd: Long): List<VideoChapter> {
        var pos = segStart
        var steps = 0
        while (pos < segEnd && steps < 96) {
            steps += 1
            src.position(pos)
            val id = readEbmlId(src) ?: break
            val size = readEbmlSize(src) ?: break
            val dataStart = src.position()
            val elemEnd = if (size < 0L) segEnd else (dataStart + size).coerceAtMost(segEnd)
            when (id) {
                ID_CHAPTERS -> {
                    val len = (elemEnd - dataStart).coerceAtMost(MAX_CHAPTER_BYTES).toInt()
                    if (len > 0) {
                        val buf = ByteArray(len)
                        src.position(dataStart)
                        if (src.readBytes(buf, 0, len) == len) {
                            return parseChaptersElement(buf)
                        }
                    }
                    return emptyList()
                }
                ID_SEEK_HEAD -> {
                    val len = (elemEnd - dataStart).coerceAtMost(256 * 1024L).toInt()
                    if (len > 0) {
                        val buf = ByteArray(len)
                        src.position(dataStart)
                        if (src.readBytes(buf, 0, len) == len) {
                            val chapRel = findChaptersSeekOffset(buf)
                            if (chapRel != null && chapRel >= 0L) {
                                val target = segStart + chapRel
                                if (target in segStart until segEnd) {
                                    src.position(target)
                                    val cid = readEbmlId(src)
                                    val csize = readEbmlSize(src)
                                    if (cid == ID_CHAPTERS && csize != null && csize > 0L && csize <= MAX_CHAPTER_BYTES) {
                                        val cbuf = ByteArray(csize.toInt())
                                        if (src.readBytes(cbuf, 0, cbuf.size) == cbuf.size) {
                                            return parseChaptersElement(cbuf)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                ID_CLUSTER -> {
                    // Clusters contain media frames; only chapters listed in SeekHead remain reachable quickly.
                    break
                }
            }
            if (size < 0L || elemEnd <= pos) break
            pos = elemEnd
        }
        return emptyList()
    }

    private fun findChaptersSeekOffset(seekHeadPayload: ByteArray): Long? {
        val stream = ByteArrayInputStream(seekHeadPayload)
        while (stream.available() > 0) {
            val id = readEbmlIdStream(stream) ?: break
            val sz = readEbmlSizeStream(stream) ?: break
            if (sz < 0L || sz > stream.available()) break
            val child = ByteArray(sz.toInt())
            stream.read(child)
            if (id == ID_SEEK) {
                var seekIdVal: Int? = null
                var seekPosVal: Long? = null
                val s = ByteArrayInputStream(child)
                while (s.available() > 0) {
                    val cid = readEbmlIdStream(s) ?: break
                    val csz = readEbmlSizeStream(s) ?: break
                    if (csz < 0L || csz > s.available()) break
                    val valBytes = ByteArray(csz.toInt())
                    s.read(valBytes)
                    when (cid) {
                        ID_SEEK_ID -> seekIdVal = readBigEndianUint(valBytes).toInt()
                        ID_SEEK_POSITION -> seekPosVal = readBigEndianUint(valBytes)
                    }
                }
                if (seekIdVal == ID_CHAPTERS && seekPosVal != null) {
                    return seekPosVal
                }
            }
        }
        return null
    }

    private fun parseChaptersElement(bytes: ByteArray): List<VideoChapter> {
        val out = mutableListOf<VideoChapter>()
        val s = ByteArrayInputStream(bytes)
        while (s.available() > 0) {
            val id = readEbmlIdStream(s) ?: break
            val sz = readEbmlSizeStream(s) ?: break
            if (sz < 0L || sz > s.available()) break
            val child = ByteArray(sz.toInt())
            s.read(child)
            if (id == ID_EDITION_ENTRY) {
                parseEditionEntry(child, out)
                if (out.isNotEmpty()) break
            }
        }
        return out
    }

    private fun parseEditionEntry(bytes: ByteArray, out: MutableList<VideoChapter>) {
        val s = ByteArrayInputStream(bytes)
        while (s.available() > 0) {
            val id = readEbmlIdStream(s) ?: break
            val sz = readEbmlSizeStream(s) ?: break
            if (sz < 0L || sz > s.available()) break
            val child = ByteArray(sz.toInt())
            s.read(child)
            if (id == ID_CHAPTER_ATOM) {
                parseChapterAtom(child, out.size + 1)?.let { out.add(it) }
            }
        }
    }

    private fun parseChapterAtom(bytes: ByteArray, fallbackIndex: Int): VideoChapter? {
        var startMs: Long? = null
        var endMs: Long? = null
        var title: String? = null
        val s = ByteArrayInputStream(bytes)
        while (s.available() > 0) {
            val id = readEbmlIdStream(s) ?: break
            val sz = readEbmlSizeStream(s) ?: break
            if (sz < 0L || sz > s.available()) break
            val child = ByteArray(sz.toInt())
            s.read(child)
            when (id) {
                ID_CHAPTER_TIME_START -> startMs = readBigEndianUint(child) / 1_000_000L
                ID_CHAPTER_TIME_END -> endMs = readBigEndianUint(child) / 1_000_000L
                ID_CHAPTER_DISPLAY -> {
                    val disp = parseChapterDisplay(child)
                    if (title.isNullOrBlank() && !disp.isNullOrBlank()) {
                        title = disp
                    }
                }
            }
        }
        val st = startMs ?: return null
        return VideoChapter(
            startMs = st.coerceAtLeast(0L),
            endMs = (endMs ?: st).coerceAtLeast(st),
            title = title?.trim()?.ifBlank { "Chapter $fallbackIndex" } ?: "Chapter $fallbackIndex"
        )
    }

    private fun parseChapterDisplay(bytes: ByteArray): String? {
        val s = ByteArrayInputStream(bytes)
        while (s.available() > 0) {
            val id = readEbmlIdStream(s) ?: break
            val sz = readEbmlSizeStream(s) ?: break
            if (sz < 0L || sz > s.available()) break
            val child = ByteArray(sz.toInt())
            s.read(child)
            if (id == ID_CHAP_STRING) {
                return String(child, StandardCharsets.UTF_8).trim()
            }
        }
        return null
    }

    private fun readEbmlId(src: SeekableSource): Int? {
        val b = ByteArray(4)
        if (src.readBytes(b, 0, 1) < 1) return null
        val first = b[0].toInt() and 0xFF
        val len = Integer.numberOfLeadingZeros(first) - 24 + 1
        if (len !in 1..4) return null
        if (len > 1 && src.readBytes(b, 1, len - 1) < len - 1) return null
        var v = 0
        for (i in 0 until len) {
            v = (v shl 8) or (b[i].toInt() and 0xFF)
        }
        return v
    }

    private fun readEbmlSize(src: SeekableSource): Long? {
        val b = ByteArray(8)
        if (src.readBytes(b, 0, 1) < 1) return null
        val first = b[0].toInt() and 0xFF
        val len = Integer.numberOfLeadingZeros(first) - 24 + 1
        if (len !in 1..8) return null
        if (len > 1 && src.readBytes(b, 1, len - 1) < len - 1) return null
        val mask = 1 shl (8 - len)
        var v = (first and (mask - 1)).toLong()
        var allOnes = (first and (mask - 1)) == (mask - 1)
        for (i in 1 until len) {
            val byteVal = b[i].toInt() and 0xFF
            if (byteVal != 0xFF) allOnes = false
            v = (v shl 8) or byteVal.toLong()
        }
        return if (allOnes) -1L else v
    }

    private fun readEbmlIdStream(s: ByteArrayInputStream): Int? {
        val first = s.read()
        if (first < 0) return null
        val len = Integer.numberOfLeadingZeros(first) - 24 + 1
        if (len !in 1..4) return null
        var v = first
        for (i in 1 until len) {
            val nx = s.read()
            if (nx < 0) return null
            v = (v shl 8) or nx
        }
        return v
    }

    private fun readEbmlSizeStream(s: ByteArrayInputStream): Long? {
        val first = s.read()
        if (first < 0) return null
        val len = Integer.numberOfLeadingZeros(first) - 24 + 1
        if (len !in 1..8) return null
        val mask = 1 shl (8 - len)
        var v = (first and (mask - 1)).toLong()
        var allOnes = (first and (mask - 1)) == (mask - 1)
        for (i in 1 until len) {
            val nx = s.read()
            if (nx < 0) return null
            if (nx != 0xFF) allOnes = false
            v = (v shl 8) or nx.toLong()
        }
        return if (allOnes) -1L else v
    }

    private fun readBigEndianUint(bytes: ByteArray): Long {
        var v = 0L
        for (b in bytes) {
            v = (v shl 8) or (b.toInt() and 0xFF).toLong()
        }
        return v
    }

    private fun readU32(bytes: ByteArray, offset: Int): Long {
        return ((bytes[offset].toLong() and 0xFF) shl 24) or
            ((bytes[offset + 1].toLong() and 0xFF) shl 16) or
            ((bytes[offset + 2].toLong() and 0xFF) shl 8) or
            (bytes[offset + 3].toLong() and 0xFF)
    }

    private fun readS64(bytes: ByteArray, offset: Int): Long {
        var v = 0L
        for (i in 0 until 8) {
            v = (v shl 8) or (bytes[offset + i].toLong() and 0xFF)
        }
        return v
    }
}
