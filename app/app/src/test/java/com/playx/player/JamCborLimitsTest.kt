package com.playx.player

import com.playx.player.jam.domain.JamCborCodec
import com.playx.player.jam.domain.JamFrame
import com.playx.player.jam.domain.JamFrameType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class JamCborLimitsTest {

    @Test
    fun acceptsValidFrameWithinLimits() {
        val frame = JamFrame(
            v = 1,
            seq = 7L,
            type = JamFrameType.READY,
            sentAt = 1_234L,
            payload = byteArrayOf(0x01, 0x02)
        )
        val encoded = JamCborCodec.encodeFrame(frame)
        JamCborCodec.validateCborLimits(encoded)
        val decoded = JamCborCodec.decodeFrame(encoded)
        assertEquals(frame, decoded)
    }

    @Test
    fun rejectsOversizedCborAndAeadFramesBeforeDecode() {
        val oversizedCbor = ByteArray(JamCborCodec.MAX_CBOR_FRAME_BYTES + 1)
        oversizedCbor[0] = 0x40
        assertThrows(IllegalArgumentException::class.java) {
            JamCborCodec.validateCborLimits(oversizedCbor)
        }
        assertThrows(IllegalArgumentException::class.java) {
            JamCborCodec.decodeFrame(oversizedCbor)
        }

        val oversizedAead = ByteArray(JamCborCodec.MAX_AEAD_FRAME_BYTES + 1)
        assertThrows(IllegalArgumentException::class.java) {
            JamCborCodec.requireBoundedAeadFrame(oversizedAead)
        }
    }

    @Test
    fun enforcesMaxCborDepth16AcrossContainersAndTags() {
        val depth16 = ByteArray(JamCborCodec.MAX_CBOR_DEPTH + 1) { 0x81.toByte() }
        depth16[JamCborCodec.MAX_CBOR_DEPTH] = 0x01
        JamCborCodec.validateCborLimits(depth16)

        val depth17Array = ByteArray(JamCborCodec.MAX_CBOR_DEPTH + 2) { 0x81.toByte() }
        depth17Array[JamCborCodec.MAX_CBOR_DEPTH + 1] = 0x01
        assertThrows(IllegalArgumentException::class.java) {
            JamCborCodec.validateCborLimits(depth17Array)
        }

        val depth17Indef = ByteArray((JamCborCodec.MAX_CBOR_DEPTH + 1) * 2 + 1)
        for (i in 0 until JamCborCodec.MAX_CBOR_DEPTH + 1) {
            depth17Indef[i] = 0x9F.toByte()
        }
        depth17Indef[JamCborCodec.MAX_CBOR_DEPTH + 1] = 0x01
        for (i in JamCborCodec.MAX_CBOR_DEPTH + 2 until depth17Indef.size) {
            depth17Indef[i] = 0xFF.toByte()
        }
        assertThrows(IllegalArgumentException::class.java) {
            JamCborCodec.validateCborLimits(depth17Indef)
        }

        val depth17Tags = ByteArray(JamCborCodec.MAX_CBOR_DEPTH + 2) { 0xC0.toByte() }
        depth17Tags[JamCborCodec.MAX_CBOR_DEPTH + 1] = 0x01
        assertThrows(IllegalArgumentException::class.java) {
            JamCborCodec.validateCborLimits(depth17Tags)
        }
    }

    @Test
    fun rejectsForgedHugeCountsAndTrailingBytes() {
        val hugeArray = byteArrayOf(0x9A.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0x01)
        assertThrows(IllegalArgumentException::class.java) {
            JamCborCodec.validateCborLimits(hugeArray)
        }

        val hugeMap = byteArrayOf(0xBA.toByte(), 0x7F, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0x01)
        assertThrows(IllegalArgumentException::class.java) {
            JamCborCodec.validateCborLimits(hugeMap)
        }

        val trailing = byteArrayOf(0x01, 0x02)
        assertThrows(IllegalArgumentException::class.java) {
            JamCborCodec.validateCborLimits(trailing)
        }

        assertThrows(IllegalArgumentException::class.java) {
            JamCborCodec.validateCborLimits(ByteArray(0))
        }
    }
}
