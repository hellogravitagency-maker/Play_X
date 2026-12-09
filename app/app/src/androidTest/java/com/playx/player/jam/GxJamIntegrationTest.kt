package com.playx.player.jam

import android.net.Uri
import androidx.media3.common.PlaybackParameters
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.playx.player.audio.AudioDspController
import com.playx.player.jam.domain.JamClock
import com.playx.player.jam.domain.JamPlaybackPort
import com.playx.player.jam.net.JamSessionCoordinator
import com.playx.player.jam.net.JamUiPhase
import kotlinx.coroutines.delay
import org.junit.Assume
import kotlin.math.abs
import com.playx.player.jam.crypto.JamCrypto
import com.playx.player.jam.crypto.JamRole
import com.playx.player.jam.crypto.toHexString
import com.playx.player.jam.domain.JamCborCodec
import com.playx.player.jam.domain.JamFileMatchResult
import com.playx.player.jam.domain.SealedFriendInvitePayload
import com.playx.player.jam.friends.FriendInviteValidator
import com.playx.player.jam.friends.FriendRepository
import androidx.media3.common.C
import androidx.media3.datasource.DataSpec
import com.playx.player.jam.player.FileFingerprintCalculator
import com.playx.player.jam.player.HostStreamChunkStore
import com.playx.player.jam.player.HostStreamDataSource
import com.playx.player.jam.player.HostStreamDataSourceFactory
import com.playx.player.jam.player.JamEncryptedCacheManager
import com.playx.player.jam.player.JamForwardingPlayer
import com.playx.player.jam.player.JamTranscoder
import com.playx.player.jam.player.Media3JamPlaybackPort
import com.playx.player.jam.player.readHostVideoChunk
import com.playx.player.jam.ui.generateQrBitmap
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.RandomAccessFile

@RunWith(AndroidJUnit4::class)
class GxJamIntegrationTest {

    @Test
    fun fileFingerprintHashesFastWithSeeks() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val tmp = File(context.cacheDir, "jam_fp_test.bin")
        try {
            // Create a 16 MiB sparse-filled test file so header/middle/tail slices are distinct
            RandomAccessFile(tmp, "rw").use { raf ->
                raf.setLength(16L * 1024L * 1024L)
                raf.seek(0)
                raf.write(byteArrayOf(1, 2, 3, 4))
                raf.seek(8L * 1024L * 1024L)
                raf.write(byteArrayOf(5, 6, 7, 8))
                raf.seek(16L * 1024L * 1024L - 4)
                raf.write(byteArrayOf(9, 10, 11, 12))
            }
            val t0 = System.currentTimeMillis()
            val fp1 = FileFingerprintCalculator.compute(context, Uri.fromFile(tmp), durationHintMs = 60_000L)
            val elapsed = System.currentTimeMillis() - t0
            assertTrue("Fingerprint took ${elapsed}ms (expected < 1000ms)", elapsed < 1000L)
            assertEquals(16L * 1024L * 1024L, fp1.sizeBytes)
            assertEquals(64, fp1.sha256Hex.length)

            val fp2 = FileFingerprintCalculator.compute(context, Uri.fromFile(tmp), durationHintMs = 60_000L)
            assertEquals(JamFileMatchResult.MATCH_EXACT, FileFingerprintCalculator.compare(fp1, fp2))
        } finally {
            tmp.delete()
        }
    }

    @Test
    fun forwardingPlayerInterceptsCommandsWithoutDisturbingAudioSession() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext

        var playCalls = 0
        var pauseCalls = 0
        var lastSeek = -1L
        var lastRate = 0f

        instrumentation.runOnMainSync {
            val exo = ExoPlayer.Builder(context).build()
            val dsp = AudioDspController()
            val initialSessionId = exo.audioSessionId
            if (initialSessionId > 0) {
                dsp.attachToSession(initialSessionId)
            }

            val forwarding = JamForwardingPlayer(
                wrappedPlayer = exo,
                onPlayRequested = { playCalls++ },
                onPauseRequested = { pauseCalls++ },
                onSeekRequested = { lastSeek = it },
                onRateRequested = { lastRate = it }
            )
            val port = Media3JamPlaybackPort { exo }

            // UI/Gesture calls hit JamForwardingPlayer -> routed to REQ_*
            forwarding.play()
            forwarding.pause()
            forwarding.seekTo(12_345L)
            forwarding.setPlaybackSpeed(1.5f)

            assertEquals(1, playCalls)
            assertEquals(1, pauseCalls)
            assertEquals(12_345L, lastSeek)
            assertEquals(1.5f, lastRate, 0.001f)

            // Sync engine rate nudge applies directly on ExoPlayer without altering audioSessionId
            port.applyPlaybackSpeed(1.03f)
            assertEquals(1.03f, exo.playbackParameters.speed, 0.001f)
            assertEquals(initialSessionId, exo.audioSessionId)

            dsp.release()
            exo.release()
        }
    }

    @Test
    fun qrGeneratorProducesBitmapForDeepLink() {
        val bmp = generateQrBitmap("gxplayer://jam#4821-K7P2-QM9X", 320)
        assertNotNull(bmp)
        assertEquals(320, bmp!!.width)
        assertEquals(320, bmp.height)
    }

    @Test
    fun keystoreIdentitySqlCipherFriendsAndNoiseKkRoundTrip() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val repo = FriendRepository(context)
        val myId = repo.identityStore.getOrCreateIdentity()
        val myPub = repo.getPublicIdentity()
        assertEquals(32, myId.edPub.size)
        assertEquals(32, myId.xPub.size)
        // Reloading returns identical unwrapped identity
        val reloaded = repo.identityStore.getOrCreateIdentity()
        assertEquals(myId.edPub.toHexString(), reloaded.edPub.toHexString())

        // Save a simulated peer friend in SQLCipher Room DB, verify safety number & QR, rename, block, remove
        val peer = JamCrypto.createIdentity()
        val peerEdHex = peer.edPub.toHexString()
        val peerXHex = peer.xPub.toHexString()
        val saved = repo.saveMutualFriend("Ravi", peerEdHex, peerXHex)
        assertEquals(JamCrypto.friendId(peer.edPub), saved.friendId)

        val safety = repo.computeFormattedSafetyNumber(peerEdHex)
        assertEquals(35, safety.length) // 30 digits + 5 spaces

        val qrVerified = repo.verifyByQrPayload(saved.friendId, "gxplayer://verify#$peerEdHex:$peerXHex")
        assertTrue(qrVerified)
        assertTrue(repo.getFriendById(saved.friendId)!!.verified)

        repo.renameFriend(saved.friendId, "Ravi K")
        assertEquals("Ravi K", repo.getFriendById(saved.friendId)!!.displayName)

        // Noise KK handshake between myId and peer
        val init = JamCrypto.startNoiseKkInitiator(peer.xPriv, myPub.xPub, "9102", JamRole.GUEST)
        val resp = JamCrypto.startNoiseKkResponder(myId.xPriv, peer.xPub, "9102", JamRole.HOST)
        resp.readHandshakeMessage(init.writeHandshakeMessage())
        init.readHandshakeMessage(resp.writeHandshakeMessage())
        val guestCrypto = init.finish()
        val hostCrypto = resp.finish()
        assertEquals(hostCrypto.safetyWords(), guestCrypto.safetyWords())

        val sealed = hostCrypto.encryptFrame("hello-friend".encodeToByteArray())
        val dec = guestCrypto.decryptFrame(sealed)
        assertEquals("hello-friend", dec.plaintext.decodeToString())

        repo.removeFriend(saved.friendId)
        assertEquals(null, repo.getFriendById(saved.friendId))
    }

    @Test
    fun modeBHostStreamChunkServingAndDataSourceRoundTrip() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val tmpFile = java.io.File(ctx.cacheDir, "mode_b_test_media.bin")
        val payload = ByteArray(150_000) { ((it * 13) and 0xFF).toByte() }
        tmpFile.writeBytes(payload)

        try {
            val hostRoleSecret = JamCrypto.newCodeSecret()
            val p1 = JamCrypto.startSpake2("7742", hostRoleSecret, JamRole.HOST)
            val p2 = JamCrypto.startSpake2("7742", hostRoleSecret, JamRole.GUEST)
            val p1Msg = p1.outboundMessage()
            val p2Msg = p2.outboundMessage()
            val m1 = p1.processPeerMessage(p2Msg)
            val m2 = p2.processPeerMessage(p1Msg)
            val hostCrypto = p1.verifyPeerConfirmation(m2)
            val guestCrypto = p2.verifyPeerConfirmation(m1)

            val streamId = "modeb-integ-1"
            val store = com.playx.player.jam.player.HostStreamChunkStore(
                streamId = streamId,
                fileSizeBytes = payload.size.toLong(),
                chunkSizeBytes = 65_536
            )
            val ds = com.playx.player.jam.player.HostStreamDataSource(store) { off, len ->
                val chunk = com.playx.player.jam.player.readHostVideoChunk(
                    ctx,
                    android.net.Uri.fromFile(tmpFile),
                    streamId,
                    off,
                    len
                )!!
                val frame = com.playx.player.jam.domain.JamCborCodec.encodeFrame(
                    com.playx.player.jam.domain.JamFrame(
                        seq = off,
                        type = com.playx.player.jam.domain.JamFrameType.STREAM_DATA,
                        sentAt = 1L,
                        payload = com.playx.player.jam.domain.JamCborCodec.encodePayload(chunk)
                    )
                )
                val encrypted = hostCrypto.encryptFrame(frame)
                val dec = guestCrypto.decryptFrame(encrypted)
                val decFrame = com.playx.player.jam.domain.JamCborCodec.decodeFrame(dec.plaintext)
                val decChunk = com.playx.player.jam.domain.JamCborCodec.decodePayload<com.playx.player.jam.domain.StreamChunkDataPayload>(decFrame.payload)
                store.onChunkReceived(decChunk)
            }

            val spec = androidx.media3.datasource.DataSpec.Builder()
                .setUri(android.net.Uri.parse("gxstream://$streamId"))
                .setPosition(0L)
                .build()
            val openedLen = ds.open(spec)
            assertEquals(payload.size.toLong(), openedLen)

            val received = java.io.ByteArrayOutputStream()
            val buf = ByteArray(16_384)
            while (true) {
                val n = ds.read(buf, 0, buf.size)
                if (n < 0) break
                received.write(buf, 0, n)
            }
            ds.close()
            store.close()
            assertArrayEquals(payload, received.toByteArray())
        } finally {
            tmpFile.delete()
        }
    }

    @Test
    fun modifiedEncryptedSdpFrameFailsDecryptionAndAborts() {
        val secret = JamCrypto.newCodeSecret()
        val host = JamCrypto.startSpake2("5150", secret, JamRole.HOST)
        val guest = JamCrypto.startSpake2("5150", secret, JamRole.GUEST)
        val hOut = host.outboundMessage()
        val gOut = guest.outboundMessage()
        val hMac = host.processPeerMessage(gOut)
        val gMac = guest.processPeerMessage(hOut)
        val hostCrypto = host.verifyPeerConfirmation(gMac)
        val guestCrypto = guest.verifyPeerConfirmation(hMac)

        val offerSdp = "v=0\r\na=fingerprint:sha-256 AA:BB:CC:DD:EE:FF\r\n"
        val validSignal = hostCrypto.encryptFrame("""{"type":"OFFER","sdp":"$offerSdp"}""".encodeToByteArray())
        val tampered = validSignal.clone()
        tampered[tampered.lastIndex] = (tampered[tampered.lastIndex].toInt() xor 0xFF).toByte()

        var rejected = false
        try {
            guestCrypto.decryptFrame(tampered)
        } catch (_: com.playx.player.jam.crypto.CryptoException.DecryptionFailed) {
            rejected = true
        }
        assertTrue("Tampered AEAD SDP frame must be rejected", rejected)

        // Also verify DTLS fingerprint mismatch check aborts when SDP fingerprint differs from cert stats
        val extracted = com.playx.player.jam.net.WebRtcPeerTransport.extractSdpSha256Fingerprint(offerSdp)
        assertEquals("AA:BB:CC:DD:EE:FF", extracted)
        assertEquals(
            false,
            com.playx.player.jam.net.WebRtcPeerTransport.isDtlsFingerprintMatch(extracted, "11:22:33:44:55:66")
        )
    }

    @Test
    fun supabaseSignalingOkHttpInterceptorNeverSeesCodeSecret() = runBlocking {
        val secret = "K7P2QM9X"
        val parsed = JamCrypto.parseCode("4821-K7P2-QM9X")
        val captured = java.util.concurrent.CopyOnWriteArrayList<String>()
        val fakeJwt = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJzdWIiOiIxMTExMTExMS0xMTExLTExMTEtMTExMS0xMTExMTExMTExMTEiLCJleHAiOjk5OTk5OTk5OTl9.sig"

        val engine = io.ktor.client.engine.okhttp.OkHttp.create {
            addInterceptor { chain ->
                val req = chain.request()
                val buf = okio.Buffer()
                req.body?.writeTo(buf)
                captured.add("${req.method} ${req.url} ${req.headers} ${buf.readUtf8()}")
                val path = req.url.encodedPath
                val bodyJson = when {
                    path.endsWith("/signup") || path.endsWith("/token") ->
                        """{"access_token":"$fakeJwt","token_type":"bearer","expires_in":3600,"refresh_token":"rt","user":{"id":"11111111-1111-1111-1111-111111111111","aud":"authenticated","role":"authenticated"}}"""
                    path.endsWith("/allocate-nameplate") ->
                        """{"nameplate":"${parsed.nameplate}","expiresAt":"2099-01-01T00:00:00Z","ttlSeconds":600}"""
                    path.endsWith("/join-nameplate") ->
                        """{"nameplate":"${parsed.nameplate}","hostUid":"11111111-1111-1111-1111-111111111111","expiresAt":"2099-01-01T00:00:00Z"}"""
                    path.endsWith("/turn-credentials") ->
                        """{"iceServers":[{"urls":["stun:stun.l.google.com:19302"]}],"turnConfigured":false}"""
                    else -> """{"failures":1,"closed":false}"""
                }
                okhttp3.Response.Builder()
                    .request(req)
                    .protocol(okhttp3.Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(bodyJson.toResponseBody("application/json".toMediaType()))
                    .build()
            }
        }
        val signaling = com.playx.player.jam.net.SupabaseSignaling(
            supabaseUrl = "https://mock.supabase.local",
            supabaseKey = "anon-key",
            customHttpEngine = engine,
            useInMemorySession = true
        )
        signaling.ensureSignedIn()
        assertEquals(parsed.nameplate, signaling.allocateNameplate().nameplate)
        assertEquals(parsed.nameplate, signaling.joinNameplate(parsed.nameplate).nameplate)
        signaling.fetchTurnCredentials()
        signaling.reportFailure(parsed.nameplate)

        assertTrue("Expected >= 5 Supabase HTTP requests", captured.size >= 5)
        for (entry in captured) {
            org.junit.Assert.assertFalse("Secret leaked in HTTP: $entry", entry.contains(secret, ignoreCase = true))
            org.junit.Assert.assertFalse("Secret half leaked in HTTP: $entry", entry.contains("K7P2", ignoreCase = true))
            org.junit.Assert.assertFalse("Secret half leaked in HTTP: $entry", entry.contains("QM9X", ignoreCase = true))
        }
    }

    @Test
    fun fakeHostStreamDataSourceServesRangesSeeksAndRejectsInvalidRequests() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val tmp = File(context.cacheDir, "jam_stream_range_test.bin")
        val totalLen = 200_000
        val sourceBytes = ByteArray(totalLen) { idx -> ((idx * 31 + 7) and 0xFF).toByte() }
        tmp.writeBytes(sourceBytes)

        try {
            val uri = Uri.fromFile(tmp)
            val streamId = "stream-range-test"
            val store = HostStreamChunkStore(streamId = streamId, fileSizeBytes = totalLen.toLong(), chunkSizeBytes = 32_768)
            val dataSource = HostStreamDataSource(store) { offset, len ->
                val chunk = readHostVideoChunk(context, uri, streamId, offset, len, expectedStreamId = streamId)
                if (chunk != null) {
                    store.onChunkReceived(chunk)
                }
            }

            // Read start (0..1024)
            dataSource.open(DataSpec.Builder().setUri("gxstream://$streamId").setPosition(0L).setLength(1024L).build())
            val headBuf = ByteArray(1024)
            var got = 0
            while (got < headBuf.size) {
                val r = dataSource.read(headBuf, got, headBuf.size - got)
                if (r == C.RESULT_END_OF_INPUT) break
                got += r
            }
            dataSource.close()
            assertEquals(1024, got)
            assertArrayEquals(sourceBytes.copyOfRange(0, 1024), headBuf)

            // Random seek mid-file (95000..105000)
            dataSource.open(DataSpec.Builder().setUri("gxstream://$streamId").setPosition(95_000L).setLength(10_000L).build())
            val midBuf = ByteArray(10_000)
            var midGot = 0
            while (midGot < midBuf.size) {
                val r = dataSource.read(midBuf, midGot, midBuf.size - midGot)
                if (r == C.RESULT_END_OF_INPUT) break
                midGot += r
            }
            dataSource.close()
            assertEquals(10_000, midGot)
            assertArrayEquals(sourceBytes.copyOfRange(95_000, 105_000), midBuf)

            // Tail / EOF read (totalLen - 500 .. totalLen + 500)
            dataSource.open(DataSpec.Builder().setUri("gxstream://$streamId").setPosition((totalLen - 500).toLong()).build())
            val tailBuf = ByteArray(1000)
            var tailGot = 0
            while (true) {
                val r = dataSource.read(tailBuf, tailGot, tailBuf.size - tailGot)
                if (r == C.RESULT_END_OF_INPUT) break
                tailGot += r
            }
            dataSource.close()
            assertEquals(500, tailGot)
            assertArrayEquals(sourceBytes.copyOfRange(totalLen - 500, totalLen), tailBuf.copyOfRange(0, 500))

            // Bounds and streamId safety checks
            org.junit.Assert.assertNull(readHostVideoChunk(context, uri, "wrong-id", 0L, 1024, expectedStreamId = streamId))
            org.junit.Assert.assertNull(readHostVideoChunk(context, uri, streamId, -1L, 1024, expectedStreamId = streamId))
            org.junit.Assert.assertNull(readHostVideoChunk(context, uri, streamId, totalLen.toLong(), 1024, expectedStreamId = streamId))
            org.junit.Assert.assertNull(readHostVideoChunk(context, uri, streamId, 0L, 0, expectedStreamId = streamId))

            store.close()
        } finally {
            tmp.delete()
        }
    }

    @Test
    fun encryptedCacheWipesOnEndAndStartupCleanup() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val markerText = "GX_PLAIN_VIDEO_MARKER_DO_NOT_LEAK_ON_DISK"
        val raw = (markerText + "0".repeat(4096)).toByteArray(Charsets.UTF_8)
        val tmp = File(context.cacheDir, "jam_cache_source.bin")
        tmp.writeBytes(raw)
        val manager = JamEncryptedCacheManager(context)
        try {
            val uri = Uri.fromFile(tmp)
            val streamId = "cache-test"
            val store = HostStreamChunkStore(streamId = streamId, fileSizeBytes = raw.size.toLong(), chunkSizeBytes = 1024)
            val upstream = HostStreamDataSourceFactory(store) { offset, len ->
                readHostVideoChunk(context, uri, streamId, offset, len, expectedStreamId = streamId)?.let { store.onChunkReceived(it) }
            }
            val cachedFactory = manager.wrapWithEncryptedCache(upstream)
            val ds = cachedFactory.createDataSource()
            ds.open(DataSpec.Builder().setUri("gxstream://$streamId").build())
            val out = ByteArray(raw.size)
            var total = 0
            while (total < raw.size) {
                val r = ds.read(out, total, raw.size - total)
                if (r == C.RESULT_END_OF_INPUT) break
                total += r
            }
            ds.close()
            assertEquals(raw.size, total)
            assertArrayEquals(raw, out)

            // Read back through encrypted cache (cache hit) and verify plaintext decrypts cleanly
            val dsHit = cachedFactory.createDataSource()
            dsHit.open(DataSpec.Builder().setUri("gxstream://$streamId").build())
            val outHit = ByteArray(raw.size)
            var hitTotal = 0
            while (hitTotal < raw.size) {
                val r = dsHit.read(outHit, hitTotal, raw.size - hitTotal)
                if (r == C.RESULT_END_OF_INPUT) break
                hitTotal += r
            }
            dsHit.close()
            assertEquals(raw.size, hitTotal)
            assertArrayEquals(raw, outHit)

            val cacheDir = JamEncryptedCacheManager.cacheDirectory(context)
            assertTrue("Cache dir should exist while session is active", cacheDir.exists())
            val cachedFiles = cacheDir.walkTopDown().filter { it.isFile }.toList()
            assertTrue("Encrypted cache should contain files while active", cachedFiles.isNotEmpty())
            val anyPlaintextLeak = cachedFiles.any { f ->
                runCatching { f.readBytes().toString(Charsets.UTF_8).contains(markerText) }.getOrDefault(false)
            }
            org.junit.Assert.assertFalse("Encrypted disk cache must never store plaintext marker", anyPlaintextLeak)

            manager.releaseAndWipe()
            org.junit.Assert.assertFalse("Cache dir must be wiped when session ends", cacheDir.exists())

            // Simulate crash leftover and verify startup cleanup
            cacheDir.mkdirs()
            File(cacheDir, "stale.exo").writeText("leftover")
            assertTrue(cacheDir.exists())
            JamEncryptedCacheManager.cleanupStaleCache(context)
            org.junit.Assert.assertFalse("Startup cleanup must delete stale cache", cacheDir.exists())
            store.close()
        } finally {
            manager.releaseAndWipe()
            tmp.delete()
        }
    }

    @Test
    fun sparseFourGbFingerprintCompletesUnderOneSecond() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val tmp = File(context.cacheDir, "jam_4gb_sparse_test.bin")
        val fourGb = 4L * 1024L * 1024L * 1024L
        try {
            RandomAccessFile(tmp, "rw").use { raf ->
                raf.setLength(fourGb)
                raf.seek(0L)
                raf.write(byteArrayOf(11, 22, 33, 44))
                raf.seek(fourGb / 2L)
                raf.write(byteArrayOf(55, 66, 77, 88))
                raf.seek(fourGb - 4L)
                raf.write(byteArrayOf(9, 8, 7, 6))
            }
            val startNs = System.nanoTime()
            val fp = FileFingerprintCalculator.compute(context, Uri.fromFile(tmp), durationHintMs = 7_200_000L)
            val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
            assertEquals(fourGb, fp.sizeBytes)
            assertEquals(64, fp.sha256Hex.length)
            assertTrue("4 GB fingerprint took ${elapsedMs}ms (expected < 1000ms)", elapsedMs < 1000L)
        } finally {
            tmp.delete()
        }
    }

    @Test
    fun sealedInviteReplayProtectionAndSafetyNumberWorkOnAndroid() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val repo = FriendRepository(context)
        val senderId = JamCrypto.createIdentity()
        val receiverKeys = repo.identityStore.getOrCreateIdentity()
        val receiverPub = repo.getPublicIdentity()

        val now = System.currentTimeMillis()
        val nonce = java.security.SecureRandom().let { r ->
            ByteArray(16).also { r.nextBytes(it) }.toHexString()
        }
        val payloadBytes = JamCborCodec.encodePayload(
            SealedFriendInvitePayload(
                nameplate = "7731",
                hostUid = "sender-uid",
                hostEdPubHex = senderId.edPub.toHexString(),
                hostXPubHex = senderId.xPub.toHexString(),
                hostName = "Ravi",
                videoTitle = "Cinema.mp4",
                tsMs = now,
                nonceHex = nonce
            )
        )
        val sealed = JamCrypto.sealFriendInvite(
            inviterEdPriv = senderId.edPriv,
            receiverXPub = receiverPub.xPub,
            payload = payloadBytes
        )
        val opened = JamCrypto.openFriendInvite(receiverKeys.xPriv, sealed)
        val decoded = JamCborCodec.decodePayload<SealedFriendInvitePayload>(opened.payload)
        val prefsStore = FriendInviteValidator.PrefsNonceStore(context)
        val senderEdHex = opened.inviterEdPub.toHexString()

        assertTrue(FriendInviteValidator.validate(decoded, senderEdHex, prefsStore, nowMs = now))
        org.junit.Assert.assertFalse(
            "Replayed sealed invite with same nonce must be rejected on Android",
            FriendInviteValidator.validate(decoded, senderEdHex, prefsStore, nowMs = now + 500L)
        )

        // Verify 30-digit formatted safety number & QR verification behavior cleanly
        val safetyNum = repo.computeFormattedSafetyNumber(senderId.edPub.toHexString())
        assertEquals(35, safetyNum.length) // 6 groups of 5 digits + 5 spaces
    }

    @Test
    fun transcoderCleanupDeletesTempDirectoryAndCancelCleansUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = JamTranscoder.transcodeDirectory(context)
        dir.mkdirs()
        val stale = File(dir, "stale_720p.mp4").apply { writeText("stale") }
        assertTrue(stale.exists())
        JamTranscoder.cleanupStaleFiles(context)
        org.junit.Assert.assertFalse("Stale transcoded files must be deleted", dir.exists())

        val cancel = JamTranscoder.start720pTranscode(
            context = context,
            sourceUri = Uri.fromFile(File(context.cacheDir, "nonexistent.mp4")),
            onProgress = {},
            onComplete = {}
        )
        cancel()
        Thread.sleep(150L)
        JamTranscoder.cleanupStaleFiles(context)
        org.junit.Assert.assertFalse(dir.exists())
    }

    @Test
    fun nightlyJoinRoomByCodeAndAssertDriftWithin90ms() = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        val roomCode = args.getString("jam_room_code")?.trim().orEmpty()
        Assume.assumeTrue("Nightly room code instrumentation arg not supplied", roomCode.isNotEmpty())
        val durationSec = args.getString("nightly_duration_sec")?.toLongOrNull() ?: 60L
        val displayName = args.getString("jam_display_name")?.ifBlank { "AndroidNightlyGuest" }
            ?: "AndroidNightlyGuest"

        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val modeAFile = File(context.cacheDir, "jam_nightly_mode_a.bin")
        RandomAccessFile(modeAFile, "rw").use { raf ->
            raf.setLength(16L * 1024L * 1024L)
            raf.seek(0)
            raf.write(byteArrayOf(1, 2, 3, 4))
            raf.seek(8L * 1024L * 1024L)
            raf.write(byteArrayOf(5, 6, 7, 8))
            raf.seek(16L * 1024L * 1024L - 4)
            raf.write(byteArrayOf(9, 10, 11, 12))
        }

        val clock = object : JamClock {
            override fun elapsedRealtimeMs(): Long = System.currentTimeMillis()
        }
        var simPlaying = false
        var simPosMs = 0L
        var simRate = 1.0f
        var lastAdvanceMs = clock.elapsedRealtimeMs()
        val port = object : JamPlaybackPort {
            override val isPlaying: Boolean
                get() {
                    advance()
                    return simPlaying
                }
            override val currentPositionMs: Long
                get() {
                    advance()
                    return simPosMs
                }
            override val durationMs: Long = 120_000L
            override val playbackSpeed: Float get() = simRate

            private fun advance() {
                val now = clock.elapsedRealtimeMs()
                val dt = (now - lastAdvanceMs).coerceAtLeast(0L)
                if (simPlaying) {
                    simPosMs += (dt * simRate).toLong()
                }
                lastAdvanceMs = now
            }

            override fun applyPlay() {
                advance()
                simPlaying = true
            }

            override fun applyPause() {
                advance()
                simPlaying = false
            }

            override fun applySeek(positionMs: Long) {
                advance()
                simPosMs = positionMs.coerceAtLeast(0L)
            }

            override fun applyPlaybackSpeed(speed: Float) {
                advance()
                simRate = speed.coerceIn(0.25f, 4.0f)
            }
        }

        val coordinator = JamSessionCoordinator(context)
        coordinator.attachPlaybackHooks(
            port = port,
            onNotificationCountChanged = {},
            onSessionEnded = {}
        )
        try {
            coordinator.joinByCode(roomCode, displayName, relayOnly = false)
            var matchedSelected = false
            val joinDeadline = System.currentTimeMillis() + 60_000L
            while (System.currentTimeMillis() < joinDeadline) {
                when (val phase = coordinator.phase.value) {
                    is JamUiPhase.JoiningPreview, is JamUiPhase.NeedsVideoSelection -> {
                        if (!matchedSelected) {
                            matchedSelected = true
                            coordinator.selectGuestVideoAndVerify(Uri.fromFile(modeAFile), "ModeA", 120_000L)
                        }
                    }
                    is JamUiPhase.FileCheckReady -> {
                        coordinator.enterPlayerInSession()
                    }
                    is JamUiPhase.InSession -> break
                    is JamUiPhase.Error -> throw AssertionError("Nightly join failed: ${phase.message}")
                    else -> {}
                }
                delay(200L)
            }
            assertEquals(JamUiPhase.InSession, coordinator.phase.value)

            val runStart = System.currentTimeMillis()
            var maxSteadyDriftMs = 0L
            var readyResponded = false
            var sawQueueItem = false
            var guestReactionSent = false
            var sawReaction = false
            while (System.currentTimeMillis() - runStart < durationSec * 1000L) {
                val elapsed = System.currentTimeMillis() - runStart
                val state = coordinator.sessionState.value
                val rc = state.readyCheck
                if (rc != null && !rc.localReady) {
                    coordinator.respondReadyCheck(true)
                    readyResponded = true
                }
                if (!sawQueueItem && state.queue.any { it.itemId == "nightly-q1" }) {
                    sawQueueItem = true
                    coordinator.upvoteQueueItem("nightly-q1")
                }
                if (!guestReactionSent && state.roomPlaying && elapsed >= 6_000L) {
                    guestReactionSent = true
                    coordinator.sendReaction("❤️")
                }
                if (state.pinnedReactions.isNotEmpty()) {
                    sawReaction = true
                }
                if (elapsed >= 20_000L && state.clockSynced && state.roomPlaying) {
                    maxSteadyDriftMs = maxOf(maxSteadyDriftMs, abs(state.driftMs))
                }
                delay(250L)
            }
            assertTrue("Expected ready check response during nightly run", readyResponded)
            assertTrue("Expected shared queue item during nightly run", sawQueueItem)
            assertTrue("Expected pinned reaction during nightly run", sawReaction)
            assertTrue(
                "Expected steady-state drift < 90 ms over ${durationSec}s Mode A playback, got ${maxSteadyDriftMs}ms",
                maxSteadyDriftMs < 90L
            )
        } finally {
            coordinator.leaveOrEndSession()
            modeAFile.delete()
        }
    }
}
