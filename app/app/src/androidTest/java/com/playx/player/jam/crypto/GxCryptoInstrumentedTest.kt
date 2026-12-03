package com.playx.player.jam.crypto

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GxCryptoInstrumentedTest {

    @Test
    fun nativeLibraryLoadsAndGeneratesCrockfordCode() {
        assertTrue("libgx_crypto.so should load via UniFFI/JNA", JamCrypto.isAvailable)

        val secret = JamCrypto.newCodeSecret()
        assertEquals(8, secret.length)

        val parsed = JamCrypto.parseCode(" 4821 · oil2 - k7p2 ")
        assertEquals("4821", parsed.nameplate)
        assertEquals("0112K7P2", parsed.secret)
        assertEquals("4821-0112-K7P2", parsed.canonical)
    }

    @Test
    fun spake2AndXChaCha20Poly1305RoundTripOnAndroid() {
        val secret = JamCrypto.newCodeSecret()
        val host = JamCrypto.startSpake2("4821", secret, JamRole.HOST)
        val guest = JamCrypto.startSpake2("4821", secret, JamRole.GUEST)

        val hostMsg = host.outboundMessage()
        val guestMsg = guest.outboundMessage()

        val hostMac = host.processPeerMessage(guestMsg)
        val guestMac = guest.processPeerMessage(hostMsg)

        val hostCrypto = host.verifyPeerConfirmation(guestMac)
        val guestCrypto = guest.verifyPeerConfirmation(hostMac)

        assertEquals(3, hostCrypto.safetyWords().size)
        assertEquals(hostCrypto.safetyWords(), guestCrypto.safetyWords())

        val payload = "GX_JAM_PLAY_1234".encodeToByteArray()
        val frame = hostCrypto.encryptFrame(payload)
        val decrypted = guestCrypto.decryptFrame(frame)
        assertEquals(1UL, decrypted.seq)
        assertArrayEquals(payload, decrypted.plaintext)

        try {
            guestCrypto.decryptFrame(frame)
            fail("Expected ReplayRejected on duplicate frame")
        } catch (_: CryptoException.ReplayRejected) {
            // expected
        }
    }

    @Test
    fun noiseKkAndSealedInviteRoundTripOnAndroid() {
        val alice = JamCrypto.createIdentity()
        val bob = JamCrypto.createIdentity()

        val sn1 = JamCrypto.safetyNumber(alice.edPub, bob.edPub)
        val sn2 = JamCrypto.safetyNumber(bob.edPub, alice.edPub)
        assertEquals(30, sn1.length)
        assertEquals(sn1, sn2)
        assertEquals(16, JamCrypto.friendId(alice.edPub).length)
        assertEquals(64, JamCrypto.mailboxId(bob.edPub).length)

        val sig = JamCrypto.sign(alice.edPriv, "challenge".encodeToByteArray())
        assertTrue(JamCrypto.verify(alice.edPub, "challenge".encodeToByteArray(), sig))
        assertFalse(JamCrypto.verify(bob.edPub, "challenge".encodeToByteArray(), sig))

        val invitePayload = """{"nameplate":"9102"}""".encodeToByteArray()
        val sealed = JamCrypto.sealFriendInvite(alice.edPriv, bob.xPub, invitePayload)
        val opened = JamCrypto.openFriendInvite(bob.xPriv, sealed)
        assertArrayEquals(alice.edPub, opened.inviterEdPub)
        assertArrayEquals(invitePayload, opened.payload)

        val init = JamCrypto.startNoiseKkInitiator(alice.xPriv, bob.xPub, "9102", JamRole.HOST)
        val resp = JamCrypto.startNoiseKkResponder(bob.xPriv, alice.xPub, "9102", JamRole.GUEST)
        resp.readHandshakeMessage(init.writeHandshakeMessage())
        init.readHandshakeMessage(resp.writeHandshakeMessage())
        val hCrypto = init.finish()
        val gCrypto = resp.finish()

        val ct = hCrypto.encryptFrame("noise-ok".encodeToByteArray())
        assertEquals("noise-ok", gCrypto.decryptFrame(ct).plaintext.decodeToString())
    }
}
