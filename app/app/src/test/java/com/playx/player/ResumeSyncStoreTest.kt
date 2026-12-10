package com.playx.player

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.playx.player.data.ResumeSyncStore
import com.playx.player.data.SettingsRepository
import com.playx.player.data.SyncedResumeEntry
import com.playx.player.jam.crypto.JamCrypto
import com.playx.player.jam.friends.FriendInviteValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ResumeSyncStoreTest {

    @Test
    fun continueOnAnotherDeviceDefaultsOffAndPersistsToggle() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = SettingsRepository(context)
        assertFalse(repo.settings.value.continueOnOtherDeviceEnabled)
        repo.updateSettings { it.copy(continueOnOtherDeviceEnabled = true) }
        assertTrue(SettingsRepository(context).settings.value.continueOnOtherDeviceEnabled)
    }

    @Test
    fun crossDeviceResumeEnvelopeIsE2eeOpaqueKeyedByFingerprintAndReplayProtected() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sender = JamCrypto.createIdentity()
        val receiver = JamCrypto.createIdentity()
        val fp = "a".repeat(64)
        val nowMs = 1_760_000_000_000L
        val env = ResumeSyncStore.buildEnvelopeJson(
            fingerprintHex = fp,
            fileSizeBytes = 12_345_678L,
            positionMs = 94_200L,
            durationMs = 1_800_000L,
            senderEdPubHex = sender.edPub.joinToString("") { "%02x".format(it) },
            tsMs = nowMs,
            nonceHex = "0123456789abcdef0123456789abcdef"
        )
        val sealed = JamCrypto.sealFriendInvite(sender.edPriv, receiver.xPub, env)
        val sealedText = String(sealed, Charsets.ISO_8859_1)
        // Server must see zero plaintext: no fingerprint, no position, no kind string
        assertFalse(sealedText.contains(fp))
        assertFalse(sealedText.contains("94200"))
        assertFalse(sealedText.contains(ResumeSyncStore.KIND_RESUME_SYNC_V1))

        val opened = JamCrypto.openFriendInvite(receiver.xPriv, sealed)
        val senderEdHex = opened.inviterEdPub.joinToString("") { "%02x".format(it) }
        val nonces = FriendInviteValidator.InMemoryNonceStore()
        val parsed = ResumeSyncStore.tryParseAndVerifyEnvelope(opened.payload, senderEdHex, nonces, nowMs + 100L)
        assertNotNull(parsed)
        assertEquals(fp, parsed!!.fingerprintHex)
        assertEquals(94_200L, parsed.positionMs)

        // Replay with same nonce is rejected
        assertNull(ResumeSyncStore.tryParseAndVerifyEnvelope(opened.payload, senderEdHex, nonces, nowMs + 200L))

        // Timestamp-ordered persistence keyed by fingerprint
        ResumeSyncStore.upsertSyncedEntry(context, parsed)
        assertEquals(94_200L, ResumeSyncStore.getByFingerprint(context, fp)?.positionMs)
        // Older update ignored
        ResumeSyncStore.upsertSyncedEntry(context, SyncedResumeEntry(fp, 12_345_678L, 10_000L, 1_800_000L, nowMs - 5_000L))
        assertEquals(94_200L, ResumeSyncStore.getByFingerprint(context, fp)?.positionMs)
        // Newer update wins
        ResumeSyncStore.upsertSyncedEntry(context, SyncedResumeEntry(fp, 12_345_678L, 150_000L, 1_800_000L, nowMs + 5_000L))
        assertEquals(150_000L, ResumeSyncStore.getByFingerprint(context, fp)?.positionMs)
    }
}
