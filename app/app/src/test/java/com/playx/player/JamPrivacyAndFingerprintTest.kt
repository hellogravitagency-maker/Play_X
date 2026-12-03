package com.playx.player

import com.playx.player.jam.domain.FileFingerprintPayload
import com.playx.player.jam.domain.JamConnectionKind
import com.playx.player.jam.domain.JamFileMatchResult
import com.playx.player.jam.net.JamLogger
import com.playx.player.jam.net.RelayFallbackTracker
import com.playx.player.jam.net.WebRtcPeerTransport
import com.playx.player.jam.player.FileFingerprintCalculator
import com.playx.player.jam.ui.extractJamCodeFromDeepLinkOrText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class JamPrivacyAndFingerprintTest {

    @Test
    fun loggerRedactsCodesSdpIceKeysAndSecrets() {
        val samples = listOf(
            "Received SDP offer v=0 o=- 123",
            "candidate:1 1 UDP 2122252543 192.168.1.5 54321 typ host",
            "a=fingerprint:sha-256 AA:BB:CC:DD",
            "a=ice-pwd:supersecreticepwd",
            "a=ice-ufrag:ufrag123",
            "k_confirm = 012345",
            "edPriv leaked",
            "xPriv leaked",
            "secret=K7P2QM9X",
            "plaintext=hello",
            "SPAKE2 outbound bytes",
            "noise_kk handshake bytes",
            "turn_credential=abc",
            "fcm_token=xyz",
            "chat_plaintext=secretmsg",
            "Bearer eyJhbGciOiJIUzI1NiJ9.payload.sig",
            "Join code 4821-K7P2-QM9X"
        )
        for (s in samples) {
            val out = JamLogger.sanitize(s)
            assertFalse("Sensitive data leaked in: $out", out.contains("K7P2"))
            assertFalse("Sensitive data leaked in: $out", out.contains("AA:BB"))
            assertFalse("Sensitive data leaked in: $out", out.contains("192.168.1.5"))
            assertFalse("Sensitive data leaked in: $out", out.contains("hello"))
            assertFalse("Sensitive data leaked in: $out", out.contains("supersecreticepwd"))
            assertFalse("Sensitive data leaked in: $out", out.contains("eyJhbGci"))
        }
    }

    @Test
    fun noDirectAndroidLogCallsExistInJamSourcesOutsideJamLogger() {
        val jamDir = listOf(
            File("src/main/java/com/playx/player/jam"),
            File("app/src/main/java/com/playx/player/jam")
        ).firstOrNull { it.exists() }
        if (jamDir != null) {
            val files = jamDir.walkTopDown().filter { it.isFile && it.extension == "kt" && it.name != "JamLogger.kt" }
            for (file in files) {
                val content = file.readText()
                assertFalse("Direct android.util.Log import forbidden in ${file.name}", content.contains("android.util.Log"))
                assertFalse("Direct Log.d/Log.w/Log.e/Log.i forbidden in ${file.name}",
                    Regex("""\bLog\.(v|d|i|w|e|wtf)\(""").containsMatchIn(content))
            }
        }
    }

    @Test
    fun relayFallbackTrackerHandlesMultiPeerIceAndRelayStates() {
        val tracker = RelayFallbackTracker()
        tracker.registerPendingPeer("p1")
        tracker.registerPendingPeer("p2")
        assertEquals(JamConnectionKind.DIRECT, tracker.overallConnectionKind(relayOnlyPref = false))
        assertEquals(JamConnectionKind.TURN, tracker.overallConnectionKind(relayOnlyPref = true))

        tracker.markTransportConnected("p1", JamConnectionKind.DIRECT)
        assertFalse(tracker.isRelayed("p1"))
        assertTrue(tracker.triggerRelayFallback("p2"))
        assertTrue(tracker.isRelayed("p2"))
        assertEquals(JamConnectionKind.RELAY, tracker.overallConnectionKind(relayOnlyPref = false))

        tracker.removePeer("p2")
        assertEquals(JamConnectionKind.DIRECT, tracker.overallConnectionKind(relayOnlyPref = false))
    }

    @Test
    fun fileFingerprintComparisonRules() {
        val host = FileFingerprintPayload(sha256Hex = "abc123", sizeBytes = 1_000_000L, durationMs = 120_000L)
        assertEquals(JamFileMatchResult.MATCH_EXACT, FileFingerprintCalculator.compare(host, host.copy()))

        val diffVersion = FileFingerprintPayload(sha256Hex = "def456", sizeBytes = 998_000L, durationMs = 121_500L)
        assertEquals(JamFileMatchResult.MISMATCH_SIMILAR_DURATION, FileFingerprintCalculator.compare(host, diffVersion))

        val wrongMovie = FileFingerprintPayload(sha256Hex = "def456", sizeBytes = 998_000L, durationMs = 180_000L)
        assertEquals(JamFileMatchResult.MISMATCH_BLOCKED, FileFingerprintCalculator.compare(host, wrongMovie))
    }

    @Test
    fun deepLinkParserExtractsFragmentCodeAndSdpFingerprintParsesCleanly() {
        assertEquals("4821K7P2QM9X", extractJamCodeFromDeepLinkOrText("gxplayer://jam#4821-K7P2-QM9X"))
        assertEquals("4821K7P2QM9X", extractJamCodeFromDeepLinkOrText(" 4821 · k7p2 · qm9x "))

        val sdp = "v=0\r\na=fingerprint:sha-256 ab:cd:ef:01:23\r\na=setup:actpass\r\n"
        assertEquals("AB:CD:EF:01:23", WebRtcPeerTransport.extractSdpSha256Fingerprint(sdp))
    }

    @Test
    fun modeBStreamPayloadsAndChunkStoreHandleOutOfOrderAndEof() {
        val meta = com.playx.player.jam.domain.StreamMetaPayload(
            streamId = "s-test-01",
            fileSizeBytes = 100L,
            chunkSizeBytes = 32,
            mimeType = "video/mp4",
            durationMs = 12_000L,
            titleHint = "Clip"
        )
        val encodedMeta = com.playx.player.jam.domain.JamCborCodec.encodePayload(meta)
        val decodedMeta = com.playx.player.jam.domain.JamCborCodec.decodePayload<com.playx.player.jam.domain.StreamMetaPayload>(encodedMeta)
        assertEquals(meta, decodedMeta)

        val store = com.playx.player.jam.player.HostStreamChunkStore("s-test-01", fileSizeBytes = 100L, chunkSizeBytes = 32)
        val source = ByteArray(100) { (it * 7 + 3).toByte() }
        val requestedOffsets = mutableListOf<Long>()

        val buf = ByteArray(100)
        // Deliver out-of-order asynchronously when requested
        val read1 = store.readAt(64L, buf, 64, 36) { off, len ->
            requestedOffsets.add(off)
            if (off == 64L) {
                store.onChunkReceived(
                    com.playx.player.jam.domain.StreamChunkDataPayload(
                        streamId = "s-test-01",
                        offsetBytes = 64L,
                        data = source.copyOfRange(64, 96),
                        eof = false
                    )
                )
            }
        }
        assertEquals(32, read1)
        assertTrue(requestedOffsets.contains(64L))

        val readTail = store.readAt(96L, buf, 96, 10) { off, _ ->
            store.onChunkReceived(
                com.playx.player.jam.domain.StreamChunkDataPayload(
                    streamId = "s-test-01",
                    offsetBytes = 96L,
                    data = source.copyOfRange(96, 100),
                    eof = true
                )
            )
        }
        assertEquals(4, readTail)
        assertEquals(-1, store.readAt(100L, buf, 0, 10) { _, _ -> })
        for (i in 64 until 100) {
            assertEquals(source[i], buf[i])
        }
        store.close()
    }
}
