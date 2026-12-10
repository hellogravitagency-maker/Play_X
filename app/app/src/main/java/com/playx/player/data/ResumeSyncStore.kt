package com.playx.player.data

import android.content.Context
import android.net.Uri
import android.util.Base64
import com.playx.player.jam.crypto.JamCrypto
import com.playx.player.jam.friends.FriendInviteValidator
import com.playx.player.jam.friends.FriendRepository
import com.playx.player.jam.net.SupabaseSignaling
import com.playx.player.jam.player.FileFingerprintCalculator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.security.SecureRandom

data class SyncedResumeEntry(
    val fingerprintHex: String,
    val fileSizeBytes: Long,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAtMs: Long
)

/**
 * E2EE cross-device resume position sync over the existing friend/device mailbox.
 * Every payload contains only the partial-file SHA-256 fingerprint, position, duration and
 * timestamp wrapped inside `sealInvite` (`open_invite`), so nothing readable ever reaches
 * the Supabase relay/database. Neither `gx_crypto` nor `gx_jam` wire protocol is altered.
 */
object ResumeSyncStore {
    const val KIND_RESUME_SYNC_V1 = "resume_sync_v1"
    private const val PREFS_NAME = "playx_synced_resume_fp"
    private const val MAX_CLOCK_SKEW_MS = 5 * 60_000L
    private const val MAX_AGE_MS = 30L * 24L * 3600_000L

    fun buildEnvelopeJson(
        fingerprintHex: String,
        fileSizeBytes: Long,
        positionMs: Long,
        durationMs: Long,
        senderEdPubHex: String,
        tsMs: Long,
        nonceHex: String
    ): ByteArray {
        val obj = JSONObject().apply {
            put("gx_kind", KIND_RESUME_SYNC_V1)
            put("fp", fingerprintHex.trim().lowercase())
            put("size", fileSizeBytes.coerceAtLeast(0L))
            put("pos_ms", positionMs.coerceAtLeast(0L))
            put("dur_ms", durationMs.coerceAtLeast(0L))
            put("ts_ms", tsMs)
            put("sender_ed", senderEdPubHex.trim().lowercase())
            put("nonce", nonceHex.trim().lowercase())
        }
        return obj.toString().encodeToByteArray()
    }

    fun tryParseAndVerifyEnvelope(
        payloadBytes: ByteArray,
        authenticatedSenderEdHex: String,
        nonceStore: FriendInviteValidator.NonceStore,
        nowMs: Long = System.currentTimeMillis()
    ): SyncedResumeEntry? {
        if (payloadBytes.isEmpty() || payloadBytes[0] != '{'.code.toByte()) return null
        val obj = runCatching { JSONObject(payloadBytes.decodeToString()) }.getOrNull() ?: return null
        if (obj.optString("gx_kind") != KIND_RESUME_SYNC_V1) return null

        val senderEd = obj.optString("sender_ed").trim().lowercase()
        val authEd = authenticatedSenderEdHex.trim().lowercase()
        if (senderEd.isBlank() || senderEd != authEd) return null

        val fp = obj.optString("fp").trim().lowercase()
        if (fp.length != 64 || !fp.all { it in '0'..'9' || it in 'a'..'f' }) return null

        val tsMs = obj.optLong("ts_ms", 0L)
        if (tsMs <= 0L || tsMs > nowMs + MAX_CLOCK_SKEW_MS || nowMs - tsMs > MAX_AGE_MS) {
            return null
        }

        val nonce = obj.optString("nonce").trim().lowercase()
        if (nonce.length < 16 || !nonceStore.recordIfUnused("rs:$senderEd:$nonce", nowMs)) {
            return null
        }

        val posMs = obj.optLong("pos_ms", 0L).coerceAtLeast(0L)
        val durMs = obj.optLong("dur_ms", 0L).coerceAtLeast(0L)
        val size = obj.optLong("size", 0L).coerceAtLeast(0L)
        return SyncedResumeEntry(
            fingerprintHex = fp,
            fileSizeBytes = size,
            positionMs = posMs,
            durationMs = durMs,
            updatedAtMs = tsMs
        )
    }

    fun tryHandleIncomingPayload(
        context: Context,
        payloadBytes: ByteArray,
        authenticatedSenderEdHex: String,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        val entry = tryParseAndVerifyEnvelope(
            payloadBytes = payloadBytes,
            authenticatedSenderEdHex = authenticatedSenderEdHex,
            nonceStore = FriendInviteValidator.PrefsNonceStore(context),
            nowMs = nowMs
        ) ?: return false
        upsertSyncedEntry(context, entry)
        return true
    }

    fun upsertSyncedEntry(context: Context, entry: SyncedResumeEntry) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val key = entry.fingerprintHex.trim().lowercase()
        val existing = readEntry(prefs.getString(key, null))
        if (existing != null && existing.updatedAtMs > entry.updatedAtMs) {
            return
        }
        val persistedPos = if (entry.durationMs > 0L && entry.positionMs >= entry.durationMs - 2500L) {
            0L
        } else {
            entry.positionMs
        }
        val serialized = JSONObject().apply {
            put("fp", key)
            put("size", entry.fileSizeBytes)
            put("pos_ms", persistedPos)
            put("dur_ms", entry.durationMs)
            put("ts_ms", entry.updatedAtMs)
        }.toString()
        prefs.edit().putString(key, serialized).apply()
    }

    fun getByFingerprint(context: Context, fingerprintHex: String): SyncedResumeEntry? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return readEntry(prefs.getString(fingerprintHex.trim().lowercase(), null))
    }

    suspend fun resolveMergedResumeMs(
        context: Context,
        uri: Uri,
        localPosMs: Long,
        durationHintMs: Long
    ): Long = withContext(Dispatchers.IO) {
        val fp = runCatching {
            FileFingerprintCalculator.compute(context, uri, durationHintMs)
        }.getOrNull() ?: return@withContext localPosMs
        val remote = getByFingerprint(context, fp.sha256Hex) ?: return@withContext localPosMs
        if (remote.positionMs > 1000L && localPosMs <= 1000L) {
            remote.positionMs
        } else if (remote.positionMs > 1000L && remote.updatedAtMs > 0L && localPosMs < remote.positionMs) {
            remote.positionMs
        } else {
            localPosMs
        }
    }

    suspend fun publishForUri(
        context: Context,
        uri: Uri,
        positionMs: Long,
        durationMs: Long,
        signaling: SupabaseSignaling = SupabaseSignaling()
    ): Int = withContext(Dispatchers.IO) {
        if (!JamCrypto.isAvailable || !signaling.isConfigured) return@withContext 0
        val fp = runCatching { FileFingerprintCalculator.compute(context, uri, durationMs) }.getOrNull()
            ?: return@withContext 0
        val repo = FriendRepository(context)
        val myId = repo.identityStore.getOrCreateIdentity()
        val myPub = repo.getPublicIdentity()
        val nowMs = System.currentTimeMillis()
        upsertSyncedEntry(
            context,
            SyncedResumeEntry(fp.sha256Hex, fp.sizeBytes, positionMs, fp.durationMs, nowMs)
        )
        val targets = linkedMapOf<String, String>()
        // Include paired friends/devices AND own mailbox (for multi-device installs sharing identity)
        repo.observeActiveFriends().first()
            .filter { !it.blocked }
            .forEach { targets[it.mailboxId] = it.xPubHex }
        targets[myPub.mailboxId] = myPub.xPubHex

        val rng = SecureRandom()
        var sent = 0
        for ((mailboxId, receiverXPubHex) in targets) {
            val receiverX = hexToBytes(receiverXPubHex) ?: continue
            val nonceHex = ByteArray(16).also { rng.nextBytes(it) }.joinToString("") { "%02x".format(it) }
            val envBytes = buildEnvelopeJson(
                fingerprintHex = fp.sha256Hex,
                fileSizeBytes = fp.sizeBytes,
                positionMs = positionMs,
                durationMs = fp.durationMs,
                senderEdPubHex = myPub.edPubHex,
                tsMs = nowMs,
                nonceHex = nonceHex
            )
            val sealed = runCatching {
                JamCrypto.sealFriendInvite(myId.edPriv, receiverX, envBytes)
            }.getOrNull() ?: continue
            val b64 = Base64.encodeToString(sealed, Base64.NO_WRAP)
            val ok = runCatching {
                signaling.sendInvite(mailboxId, b64)
                true
            }.getOrDefault(false)
            if (ok) sent++
        }
        sent
    }

    private fun readEntry(raw: String?): SyncedResumeEntry? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            val o = JSONObject(raw)
            SyncedResumeEntry(
                fingerprintHex = o.optString("fp"),
                fileSizeBytes = o.optLong("size", 0L),
                positionMs = o.optLong("pos_ms", 0L),
                durationMs = o.optLong("dur_ms", 0L),
                updatedAtMs = o.optLong("ts_ms", 0L)
            )
        }.getOrNull()
    }

    private fun hexToBytes(hex: String): ByteArray? {
        val clean = hex.trim()
        if (clean.length % 2 != 0 || clean.isEmpty()) return null
        return ByteArray(clean.length / 2) { i ->
            clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }
}
