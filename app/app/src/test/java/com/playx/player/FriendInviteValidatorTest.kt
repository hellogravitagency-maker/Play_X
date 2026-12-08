package com.playx.player

import com.playx.player.jam.domain.SealedFriendInvitePayload
import com.playx.player.jam.friends.FriendInviteValidator
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.Signature

class FriendInviteValidatorTest {

    private val baseNow = 1_750_000_000_000L
    private val validEdHex = "aa".repeat(32)
    private val validXHex = "bb".repeat(32)

    private fun samplePayload(
        tsMs: Long = baseNow - 30_000L,
        nonceHex: String = "0123456789abcdef0123456789abcdef",
        hostEdPubHex: String = validEdHex
    ) = SealedFriendInvitePayload(
        nameplate = "4821",
        hostUid = "host-uid-1",
        hostEdPubHex = hostEdPubHex,
        hostXPubHex = validXHex,
        hostName = "Host",
        videoTitle = "Film.mkv",
        tsMs = tsMs,
        nonceHex = nonceHex
    )

    @Test
    fun acceptsValidFreshSignedInviteOnce() {
        val store = FriendInviteValidator.InMemoryNonceStore()
        val kp = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        val raw = "4821|host-uid-1|nonce1".toByteArray()
        val sig = Signature.getInstance("Ed25519").run {
            initSign(kp.private)
            update(raw)
            sign()
        }
        val verifier = { _: String, msg: ByteArray, signature: ByteArray ->
            Signature.getInstance("Ed25519").run {
                initVerify(kp.public)
                update(msg)
                verify(signature)
            }
        }

        assertTrue(
            FriendInviteValidator.validateSigned(
                payload = samplePayload(),
                authenticatedInviterEdHex = validEdHex,
                nonceStore = store,
                rawSignedBytes = raw,
                signatureBytes = sig,
                verifySignature = verifier,
                nowMs = baseNow
            )
        )
    }

    @Test
    fun rejectsExpiredInviteOverFiveMinutesOldOrAhead() {
        val store = FriendInviteValidator.InMemoryNonceStore()
        val tooOld = samplePayload(
            tsMs = baseNow - FriendInviteValidator.MAX_INVITE_AGE_MS - 1L,
            nonceHex = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        )
        assertFalse(FriendInviteValidator.validate(tooOld, validEdHex, store, nowMs = baseNow))

        val tooFarFuture = samplePayload(
            tsMs = baseNow + FriendInviteValidator.MAX_INVITE_AGE_MS + 1L,
            nonceHex = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"
        )
        assertFalse(FriendInviteValidator.validate(tooFarFuture, validEdHex, store, nowMs = baseNow))
    }

    @Test
    fun rejectsReusedNonceFromSameSender() {
        val store = FriendInviteValidator.InMemoryNonceStore()
        val payload = samplePayload(nonceHex = "11112222333344445555666677778888")
        assertTrue(FriendInviteValidator.validate(payload, validEdHex, store, nowMs = baseNow))
        assertFalse(FriendInviteValidator.validate(payload, validEdHex, store, nowMs = baseNow + 1_000L))
    }

    @Test
    fun rejectsSenderMismatch() {
        val store = FriendInviteValidator.InMemoryNonceStore()
        val payload = samplePayload(
            hostEdPubHex = validEdHex,
            nonceHex = "99990000aaaabbbbccccddddeeeeffff"
        )
        val otherAuthenticatedSender = "cc".repeat(32)
        assertFalse(FriendInviteValidator.validate(payload, otherAuthenticatedSender, store, nowMs = baseNow))
    }

    @Test
    fun rejectsBadSignatureWithoutConsumingNonce() {
        val store = FriendInviteValidator.InMemoryNonceStore()
        val kp = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        val otherKp = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        val raw = "4821|host-uid-1|nonce-sig".toByteArray()
        val badSig = Signature.getInstance("Ed25519").run {
            initSign(otherKp.private)
            update(raw)
            sign()
        }
        val goodSig = Signature.getInstance("Ed25519").run {
            initSign(kp.private)
            update(raw)
            sign()
        }
        val verifier = { _: String, msg: ByteArray, signature: ByteArray ->
            Signature.getInstance("Ed25519").run {
                initVerify(kp.public)
                update(msg)
                verify(signature)
            }
        }
        val payload = samplePayload(nonceHex = "abcdef0123456789abcdef0123456789")

        assertFalse(
            FriendInviteValidator.validateSigned(
                payload = payload,
                authenticatedInviterEdHex = validEdHex,
                nonceStore = store,
                rawSignedBytes = raw,
                signatureBytes = badSig,
                verifySignature = verifier,
                nowMs = baseNow
            )
        )

        // Rejected signature must not burn the nonce for a legitimate copy
        assertTrue(
            FriendInviteValidator.validateSigned(
                payload = payload,
                authenticatedInviterEdHex = validEdHex,
                nonceStore = store,
                rawSignedBytes = raw,
                signatureBytes = goodSig,
                verifySignature = verifier,
                nowMs = baseNow
            )
        )
    }
}
