package com.playx.player

import com.playx.player.model.VideoChapter
import com.playx.player.model.activeIntroChapter
import com.playx.player.model.isIntroChapterTitle
import com.playx.player.player.ChapterParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets

class ChapterParserTest {

    @Test
    fun parsesMatroskaEbmlChaptersAndComputesEndTimes() {
        val atom1 = ebmlElem(
            0xB6,
            ebmlElem(0x91, u64Be(0L)) +
                ebmlElem(0x80, ebmlElem(0x85, "Intro".toByteArray(StandardCharsets.UTF_8)))
        )
        val atom2 = ebmlElem(
            0xB6,
            ebmlElem(0x91, u64Be(85_000L * 1_000_000L)) +
                ebmlElem(0x80, ebmlElem(0x85, "Episode Story".toByteArray(StandardCharsets.UTF_8)))
        )
        val chaptersElem = ebmlElem(0x1043A770, ebmlElem(0x45B9, atom1 + atom2))
        val segmentElem = ebmlElem(0x18538067, chaptersElem)
        val mkv = ebmlElem(0x1A45DFA3, byteArrayOf(0x42, 0x86.toByte(), 0x81.toByte(), 0x01)) + segmentElem

        val parsed = ChapterParser.parseBytes(mkv, durationMs = 1_200_000L)
        assertEquals(2, parsed.size)
        assertEquals(VideoChapter(0L, 85_000L, "Intro"), parsed[0])
        assertEquals(VideoChapter(85_000L, 1_200_000L, "Episode Story"), parsed[1])
    }

    @Test
    fun parsesMp4NeroChplChaptersInsideMoovUdta() {
        val chplPayload = ByteArrayOutputStream().apply {
            write(1) // version = 1
            write(byteArrayOf(0, 0, 0)) // flags
            write(byteArrayOf(0, 0, 0, 0)) // reserved
            write(2) // chapter count
            fun writeEntry(startMs: Long, title: String) {
                val raw = ByteBuffer.allocate(8).putLong(startMs * 10_000L).array()
                write(raw)
                val tBytes = title.toByteArray(StandardCharsets.UTF_8)
                write(tBytes.size)
                write(tBytes)
            }
            writeEntry(0L, "OP 1")
            writeEntry(90_000L, "Main")
        }.toByteArray()

        val ftyp = mp4Box("ftyp", "isom\u0000\u0000\u0002\u0000".toByteArray(StandardCharsets.US_ASCII))
        val moov = mp4Box("moov", mp4Box("udta", mp4Box("chpl", chplPayload)))
        val mp4 = ftyp + moov

        val parsed = ChapterParser.parseBytes(mp4, durationMs = 600_000L)
        assertEquals(2, parsed.size)
        assertEquals(VideoChapter(0L, 90_000L, "OP 1"), parsed[0])
        assertEquals(VideoChapter(90_000L, 600_000L, "Main"), parsed[1])
    }

    @Test
    fun introChapterMatcherHandlesIntroOpeningOpCaseInsensitively() {
        for (ok in listOf("Intro", "Cold Open (INTRO)", "Opening Theme", "OP", "OP 1", "OP2")) {
            assertTrue("Expected intro match for $ok", isIntroChapterTitle(ok))
        }
        for (bad in listOf("", "Chapter 1", "Helicopter Chase", "Top Gear", "Ending")) {
            assertFalse("Unexpected intro match for $bad", isIntroChapterTitle(bad))
        }

        val chs = listOf(
            VideoChapter(0L, 88_000L, "Opening"),
            VideoChapter(88_000L, 1_200_000L, "Act I")
        )
        val active = activeIntroChapter(chs, positionMs = 15_000L, durationMs = 1_200_000L)
        assertNotNull(active)
        assertEquals(88_000L, active?.endMs)
        assertNull(activeIntroChapter(chs, positionMs = 95_000L, durationMs = 1_200_000L))
    }

    private fun mp4Box(type: String, payload: ByteArray): ByteArray {
        val total = 8 + payload.size
        return ByteBuffer.allocate(total)
            .putInt(total)
            .put(type.toByteArray(StandardCharsets.US_ASCII), 0, 4)
            .put(payload)
            .array()
    }

    private fun ebmlElem(id: Int, payload: ByteArray): ByteArray {
        val idBytes = when {
            id <= 0xFF -> byteArrayOf(id.toByte())
            id <= 0xFFFF -> byteArrayOf((id ushr 8).toByte(), id.toByte())
            id <= 0xFFFFFF -> byteArrayOf((id ushr 16).toByte(), (id ushr 8).toByte(), id.toByte())
            else -> byteArrayOf((id ushr 24).toByte(), (id ushr 16).toByte(), (id ushr 8).toByte(), id.toByte())
        }
        val sz = payload.size
        val szBytes = if (sz < 127) {
            byteArrayOf((sz or 0x80).toByte())
        } else {
            byteArrayOf(((sz ushr 8) or 0x40).toByte(), (sz and 0xFF).toByte())
        }
        return idBytes + szBytes + payload
    }

    private fun u64Be(v: Long): ByteArray = ByteBuffer.allocate(8).putLong(v).array()
}
