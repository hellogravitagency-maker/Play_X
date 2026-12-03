package com.playx.player.jam

import android.net.Uri
import androidx.media3.common.PlaybackParameters
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.playx.player.audio.AudioDspController
import com.playx.player.jam.crypto.JamCrypto
import com.playx.player.jam.crypto.JamRole
import com.playx.player.jam.crypto.toHexString
import com.playx.player.jam.domain.JamFileMatchResult
import com.playx.player.jam.friends.FriendRepository
import com.playx.player.jam.player.FileFingerprintCalculator
import com.playx.player.jam.player.JamForwardingPlayer
import com.playx.player.jam.player.Media3JamPlaybackPort
import com.playx.player.jam.ui.generateQrBitmap
import kotlinx.coroutines.runBlocking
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
}
