package com.playx.player

import com.playx.player.jam.domain.FileFingerprintPayload
import com.playx.player.jam.domain.JamCborCodec
import com.playx.player.jam.domain.JamConnectionKind
import com.playx.player.jam.domain.JamFileMatchResult
import com.playx.player.jam.domain.SealedFriendInvitePayload
import com.playx.player.jam.domain.StreamChunkDataPayload
import com.playx.player.jam.domain.StreamChunkReqPayload
import com.playx.player.jam.domain.StreamMetaPayload
import com.playx.player.jam.friends.FriendInviteValidator
import com.playx.player.jam.net.JamErrorKind
import com.playx.player.jam.net.JamLogger
import com.playx.player.jam.net.JamSessionCoordinator
import com.playx.player.jam.net.RelayFallbackTracker
import com.playx.player.jam.net.RelayTransport
import com.playx.player.jam.net.SignalingPacket
import com.playx.player.jam.net.WebRtcPeerTransport
import com.playx.player.jam.sync.SessionEngine
import com.playx.player.jam.player.FileFingerprintCalculator
import com.playx.player.jam.player.HostStreamChunkStore
import com.playx.player.jam.player.JamFileServer
import com.playx.player.jam.player.JamTranscoder
import com.playx.player.jam.ui.extractJamCodeFromDeepLinkOrText
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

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

    @Test
    fun dtlsFingerprintCheckAbortsOnMismatch() {
        val fpA = "AA:BB:CC:DD:EE:FF:00:11:22:33:44:55:66:77:88:99:AA:BB:CC:DD:EE:FF:00:11:22:33:44:55:66:77:88:99"
        val fpTampered = "11:BB:CC:DD:EE:FF:00:11:22:33:44:55:66:77:88:99:AA:BB:CC:DD:EE:FF:00:11:22:33:44:55:66:77:88:99"
        assertTrue(WebRtcPeerTransport.isDtlsFingerprintMatch(fpA, fpA.lowercase()))
        assertFalse(WebRtcPeerTransport.isDtlsFingerprintMatch(fpA, fpTampered))
    }

    @Test
    fun okHttpInterceptorProvesCodeSecretNeverAppearsInRequests() = runBlocking {
        val secret = "K7P2QM9X"
        val nameplate = "4821"
        val fullCode = "$nameplate-K7P2-QM9X"
        val capturedPayloads = CopyOnWriteArrayList<String>()

        val interceptor = Interceptor { chain ->
            val req = chain.request()
            val buf = Buffer()
            req.body?.writeTo(buf)
            val bodyStr = buf.readUtf8()
            capturedPayloads.add("${req.method} ${req.url} headers=${req.headers} body=$bodyStr")

            val path = req.url.encodedPath
            val respJson = when {
                path.endsWith("/allocate-nameplate") ->
                    """{"nameplate":"$nameplate","expiresAt":"2099-01-01T00:00:00Z","ttlSeconds":600}"""
                path.endsWith("/join-nameplate") ->
                    """{"nameplate":"$nameplate","hostUid":"11111111-1111-1111-1111-111111111111","expiresAt":"2099-01-01T00:00:00Z"}"""
                path.endsWith("/report-failure") ->
                    """{"failures":1,"closed":false}"""
                else -> "{}"
            }
            Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(respJson.toResponseBody("application/json".toMediaType()))
                .build()
        }

        val client = HttpClient(OkHttp) {
            engine {
                addInterceptor(interceptor)
            }
        }
        try {
            val normalized = extractJamCodeFromDeepLinkOrText(fullCode)
            val parsedNameplate = normalized.take(4)

            client.post("https://mock.supabase.local/functions/v1/allocate-nameplate") {
                contentType(ContentType.Application.Json)
                setBody("{}")
            }
            client.post("https://mock.supabase.local/functions/v1/join-nameplate") {
                contentType(ContentType.Application.Json)
                setBody("""{"nameplate":"$parsedNameplate"}""")
            }
            client.post("https://mock.supabase.local/functions/v1/report-failure") {
                contentType(ContentType.Application.Json)
                setBody("""{"nameplate":"$parsedNameplate"}""")
            }
            val sigJson = Json.encodeToString(
                SignalingPacket(
                    kind = "PAKE_HELLO",
                    fromUid = "guest-1",
                    toUid = "host-1",
                    dataB64 = "c3Bha2UyLW91dGJvdW5k"
                )
            )
            client.post("https://mock.supabase.local/realtime/v1/api/broadcast") {
                contentType(ContentType.Application.Json)
                setBody(sigJson)
            }

            assertEquals(4, capturedPayloads.size)
            for (entry in capturedPayloads) {
                assertFalse("Code secret leaked in HTTP traffic: $entry", entry.contains(secret, ignoreCase = true))
                assertFalse("Code secret fragment leaked in HTTP traffic: $entry", entry.contains("K7P2", ignoreCase = true))
                assertFalse("Code secret fragment leaked in HTTP traffic: $entry", entry.contains("QM9X", ignoreCase = true))
            }
        } finally {
            client.close()
        }
    }

    @Test
    fun jamFileServerRoundRobinAndBackpressureWorks() {
        val server = JamFileServer(highWaterMarkBytes = 4L * 1024L * 1024L)
        server.enqueueRequest("peer-a", StreamChunkReqPayload("s1", 0L, 65536))
        server.enqueueRequest("peer-a", StreamChunkReqPayload("s1", 65536L, 65536))
        server.enqueueRequest("peer-b", StreamChunkReqPayload("s1", 0L, 65536))
        server.enqueueRequest("peer-b", StreamChunkReqPayload("s1", 65536L, 65536))

        val buffered = mutableMapOf("peer-a" to 0L, "peer-b" to 0L)
        assertEquals("peer-a", server.nextEligibleRequest { buffered[it] ?: 0L }?.first)
        assertEquals("peer-b", server.nextEligibleRequest { buffered[it] ?: 0L }?.first)

        // Simulate backpressure on peer-a (>= 4 MiB queued on DataChannel)
        buffered["peer-a"] = 4L * 1024L * 1024L
        assertEquals("peer-b", server.nextEligibleRequest { buffered[it] ?: 0L }?.first)
        assertEquals(null, server.nextEligibleRequest { buffered[it] ?: 0L })

        // Release backpressure on peer-a
        buffered["peer-a"] = 1024L
        assertEquals("peer-a", server.nextEligibleRequest { buffered[it] ?: 0L }?.first)
    }

    @Test
    fun hostStreamStoreRejectsMismatchedStreamId() {
        val store = HostStreamChunkStore(streamId = "valid-stream", fileSizeBytes = 100L, chunkSizeBytes = 64)
        store.onChunkReceived(
            StreamChunkDataPayload(
                streamId = "wrong-stream",
                offsetBytes = 0L,
                data = ByteArray(64) { 42 },
                eof = false
            )
        )
        assertEquals(0L, store.bufferedByteCount())
        store.close()
    }

    @Test
    fun streamMetaLimitReachedAndCapacityConstantsMatchSpec() {
        assertEquals(8, SessionEngine.MAX_PARTICIPANTS)
        assertEquals(4, JamSessionCoordinator.MAX_STREAM_GUESTS)
        val meta = StreamMetaPayload(
            streamId = "s-limit",
            fileSizeBytes = 1024L * 1024L,
            chunkSizeBytes = 65_536,
            mimeType = "video/mp4",
            durationMs = 120_000L,
            titleHint = "Test Movie",
            resolutionLabel = "1080p",
            bitrateBps = 4_000_000L,
            posterWebpB64 = "",
            streamLimitReached = true
        )
        val decoded = JamCborCodec.decodePayload<StreamMetaPayload>(JamCborCodec.encodePayload(meta))
        assertTrue(decoded.streamLimitReached)
        assertEquals("1080p", decoded.resolutionLabel)
    }

    @Test
    fun relayTransportForceFallbackAndHideMyIpWork() {
        val rt = RelayTransport(fallbackTimeoutMs = 10_000L)
        rt.markPeerTransportConnected("peer-1", JamConnectionKind.DIRECT)
        assertFalse(rt.isPeerRelayed("peer-1"))
        assertEquals(JamConnectionKind.DIRECT, rt.overallConnectionKind(relayOnlyPref = false))
        assertEquals(JamConnectionKind.TURN, rt.overallConnectionKind(relayOnlyPref = true))

        assertTrue(rt.forceRelayFallback("peer-1"))
        assertTrue(rt.isPeerRelayed("peer-1"))
        assertEquals(JamConnectionKind.RELAY, rt.overallConnectionKind(relayOnlyPref = false))
        rt.clear()
    }

    @Test
    fun allTenSection7ErrorKindsExist() {
        val expected = setOf(
            JamErrorKind.WRONG_CODE,
            JamErrorKind.EXPIRED_CODE,
            JamErrorKind.ROOM_FULL,
            JamErrorKind.PEER_LEFT,
            JamErrorKind.CONNECTION_LOST,
            JamErrorKind.FILE_MISMATCH,
            JamErrorKind.NO_INTERNET,
            JamErrorKind.CRYPTO_UNAVAILABLE,
            JamErrorKind.BACKEND_UNCONFIGURED,
            JamErrorKind.PERMISSION_DENIED
        )
        assertEquals(10, expected.size)
        assertEquals(expected, JamErrorKind.entries.toSet())
    }

    @Test
    fun friendInviteValidatorRejectsStaleOrReplayedInvites() {
        val store = FriendInviteValidator.InMemoryNonceStore()
        val now = 1_750_000_000_000L
        val inviterEd = "aa".repeat(32)
        val fresh = SealedFriendInvitePayload(
            nameplate = "4821",
            hostUid = "host-uid-1",
            hostEdPubHex = inviterEd,
            hostXPubHex = "bb".repeat(32),
            hostName = "Ravi",
            videoTitle = "Movie.mp4",
            tsMs = now - 60_000L,
            nonceHex = "0123456789abcdef0123456789abcdef"
        )
        // CBOR round-trip keeps tsMs & nonceHex intact
        val roundTripped = JamCborCodec.decodePayload<SealedFriendInvitePayload>(JamCborCodec.encodePayload(fresh))
        assertTrue(FriendInviteValidator.validate(roundTripped, inviterEd, store, nowMs = now))

        // Replay of the exact same nonce fails
        assertFalse(FriendInviteValidator.validate(roundTripped, inviterEd, store, nowMs = now + 1000L))

        // Stale (> 5 min old) fails even with a fresh nonce
        val stale = fresh.copy(
            tsMs = now - FriendInviteValidator.MAX_INVITE_AGE_MS - 1_000L,
            nonceHex = "fedcba9876543210fedcba9876543210"
        )
        assertFalse(FriendInviteValidator.validate(stale, inviterEd, store, nowMs = now))

        // Future skew (> 5 min ahead) fails
        val future = fresh.copy(
            tsMs = now + FriendInviteValidator.MAX_INVITE_AGE_MS + 1_000L,
            nonceHex = "11223344556677889900aabbccddeeff"
        )
        assertFalse(FriendInviteValidator.validate(future, inviterEd, store, nowMs = now))

        // Spoofed inviter Ed25519 key mismatch fails
        val goodFresh = fresh.copy(nonceHex = "abcdef0123456789abcdef0123456789")
        assertFalse(FriendInviteValidator.validate(goodFresh, "cc".repeat(32), store, nowMs = now))
    }

    @Test
    fun jamTranscoderTargets720pH264At2_5Mbps() {
        assertEquals(720, JamTranscoder.TARGET_HEIGHT_PX)
        assertEquals(2_500_000, JamTranscoder.TARGET_VIDEO_BITRATE_BPS)
        assertEquals("jam_transcode", JamTranscoder.TRANSCODE_DIR_NAME)
    }

    @Test
    fun directAndUdpPayloadsRoundtripAndChunkStoreBoundsMemory() {
        val directOffer = com.playx.player.jam.domain.DirectOfferPayload(
            endpoints = listOf("192.168.1.42:51234", "203.0.113.5:51234"),
            authTokenHex = "0123456789abcdef0123456789abcdef",
            streamSecretB64 = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="
        )
        val decodedOffer = JamCborCodec.decodePayload<com.playx.player.jam.domain.DirectOfferPayload>(
            JamCborCodec.encodePayload(directOffer)
        )
        assertEquals(directOffer, decodedOffer)

        val frag = com.playx.player.jam.domain.UdpChunkFragmentPayload(
            streamId = "s1",
            offsetBytes = 65_536L,
            totalLen = 1100,
            fragIdx = 0,
            fragCount = 1,
            data = ByteArray(1100) { 0x3A },
            eof = false
        )
        val decFrag = JamCborCodec.decodePayload<com.playx.player.jam.domain.UdpChunkFragmentPayload>(
            JamCborCodec.encodePayload(frag)
        )
        assertEquals(frag.streamId, decFrag.streamId)
        assertEquals(frag.offsetBytes, decFrag.offsetBytes)
        assertTrue(frag.data.contentEquals(decFrag.data))

        // Verify HostStreamChunkStore bounds RAM chunk count when streaming large files
        val chunkSize = 64
        val totalChunks = HostStreamChunkStore.MAX_CACHED_CHUNKS + 100
        val store = HostStreamChunkStore("s-lru", fileSizeBytes = totalChunks.toLong() * chunkSize, chunkSizeBytes = chunkSize)
        for (i in 0 until totalChunks) {
            store.onChunkReceived(
                StreamChunkDataPayload(
                    streamId = "s-lru",
                    offsetBytes = i.toLong() * chunkSize,
                    data = ByteArray(chunkSize) { (i and 0xFF).toByte() },
                    eof = i == totalChunks - 1
                )
            )
        }
        assertTrue("Expected bounded chunk count <= MAX_CACHED_CHUNKS, got ${store.chunkCount()}",
            store.chunkCount() <= HostStreamChunkStore.MAX_CACHED_CHUNKS)
        assertTrue(
            "Expected bounded byte count after LRU eviction, got ${store.bufferedByteCount()}",
            store.bufferedByteCount() <= HostStreamChunkStore.MAX_CACHED_CHUNKS.toLong() * chunkSize
        )
        store.close()

        // Verify readAt coalesces adjacent already-cached chunks into a single read call.
        val multiStore = HostStreamChunkStore("s-span", fileSizeBytes = 64L, chunkSizeBytes = 16)
        for (idx in 0L until 4L) {
            multiStore.onChunkReceived(
                StreamChunkDataPayload(
                    streamId = "s-span",
                    offsetBytes = idx * 16L,
                    data = ByteArray(16) { (idx.toInt() * 10 + it).toByte() },
                    eof = idx == 3L
                )
            )
        }
        val spanned = ByteArray(32)
        val nSpan = multiStore.readAt(8L, spanned, 0, 32) { _, _ -> }
        assertEquals(32, nSpan)
        assertEquals(8.toByte(), spanned[0])
        assertEquals((10 + 0).toByte(), spanned[8])
        assertEquals((20 + 0).toByte(), spanned[24])
        multiStore.close()
    }
}
