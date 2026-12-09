package com.playx.player.jam.friends

import android.content.Context
import android.content.SharedPreferences
import com.playx.player.jam.domain.PresenceHeartbeatPayload
import com.playx.player.jam.domain.ScheduledPartyPayload
import com.playx.player.jam.domain.SealedFriendInvitePayload
import kotlin.math.abs

/**
 * Validates decrypted sealed friend Jam invites against freshness (`<= 5 min`),
 * authenticated Ed25519 sender consistency, and nonce replay protection.
 */
object FriendInviteValidator {
    const val MAX_INVITE_AGE_MS: Long = 5L * 60L * 1000L // 5 minutes
    const val PRESENCE_HEARTBEAT_INTERVAL_MS: Long = 60_000L
    const val PRESENCE_STALE_AFTER_MS: Long = 95_000L
    private const val NONCE_RETENTION_MS: Long = 10L * 60L * 1000L
    private const val PREFS_NAME = "gx_jam_invite_nonces"

    interface NonceStore {
        fun recordIfUnused(key: String, nowMs: Long): Boolean
    }

    class InMemoryNonceStore : NonceStore {
        private val seen = LinkedHashMap<String, Long>()

        @Synchronized
        override fun recordIfUnused(key: String, nowMs: Long): Boolean {
            prune(nowMs)
            if (seen.containsKey(key)) return false
            seen[key] = nowMs
            return true
        }

        private fun prune(nowMs: Long) {
            val iter = seen.entries.iterator()
            while (iter.hasNext()) {
                val entry = iter.next()
                if (nowMs - entry.value > NONCE_RETENTION_MS) {
                    iter.remove()
                }
            }
        }
    }

    class PrefsNonceStore(context: Context) : NonceStore {
        private val prefs: SharedPreferences =
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        @Synchronized
        override fun recordIfUnused(key: String, nowMs: Long): Boolean {
            val editor = prefs.edit()
            var changed = false
            for ((existingKey, value) in prefs.all) {
                val seenAt = (value as? Long) ?: continue
                if (nowMs - seenAt > NONCE_RETENTION_MS) {
                    editor.remove(existingKey)
                    changed = true
                }
            }
            if (prefs.contains(key)) {
                if (changed) editor.apply()
                return false
            }
            editor.putLong(key, nowMs)
            editor.apply()
            return true
        }
    }

    fun validate(
        payload: SealedFriendInvitePayload,
        authenticatedInviterEdHex: String,
        nonceStore: NonceStore,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (payload.nameplate.isBlank() || payload.hostUid.isBlank()) return false
        val cleanAuthEd = authenticatedInviterEdHex.trim().lowercase()
        val cleanPayloadEd = payload.hostEdPubHex.trim().lowercase()
        if (cleanAuthEd.isBlank() || cleanAuthEd != cleanPayloadEd) return false

        if (payload.tsMs <= 0L) return false
        if (abs(nowMs - payload.tsMs) > MAX_INVITE_AGE_MS) return false

        val cleanNonce = payload.nonceHex.trim().lowercase()
        if (cleanNonce.length < 16) return false

        val scopedKey = "$cleanAuthEd|$cleanNonce"
        return nonceStore.recordIfUnused(scopedKey, nowMs)
    }

    fun validateScheduled(
        payload: ScheduledPartyPayload,
        authenticatedInviterEdHex: String,
        nonceStore: NonceStore,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (payload.partyId.isBlank() || payload.hostUid.isBlank()) return false
        if (payload.scheduledStartEpochMs <= nowMs) return false
        val cleanAuthEd = authenticatedInviterEdHex.trim().lowercase()
        val cleanPayloadEd = payload.hostEdPubHex.trim().lowercase()
        if (cleanAuthEd.isBlank() || cleanAuthEd != cleanPayloadEd) return false
        if (payload.tsMs <= 0L || abs(nowMs - payload.tsMs) > MAX_INVITE_AGE_MS) return false
        val cleanNonce = payload.nonceHex.trim().lowercase()
        if (cleanNonce.length < 16) return false
        return nonceStore.recordIfUnused("$cleanAuthEd|sched|$cleanNonce", nowMs)
    }

    fun validatePresence(
        payload: PresenceHeartbeatPayload,
        authenticatedInviterEdHex: String,
        nonceStore: NonceStore,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        val cleanAuthEd = authenticatedInviterEdHex.trim().lowercase()
        val cleanSenderEd = payload.senderEdPubHex.trim().lowercase()
        if (cleanAuthEd.isBlank() || cleanAuthEd != cleanSenderEd) return false
        if (payload.tsMs <= 0L || abs(nowMs - payload.tsMs) > PRESENCE_STALE_AFTER_MS) return false
        val cleanNonce = payload.nonceHex.trim().lowercase()
        if (cleanNonce.length < 16) return false
        return nonceStore.recordIfUnused("$cleanAuthEd|pres|$cleanNonce", nowMs)
    }

    fun isPresenceOnline(lastSeenMs: Long, nowMs: Long = System.currentTimeMillis()): Boolean =
        lastSeenMs > 0L && nowMs >= lastSeenMs && (nowMs - lastSeenMs) <= PRESENCE_STALE_AFTER_MS

    /**
     * Full validation seam including cryptographic Ed25519 signature verification
     * prior to checking sender identity, freshness, and nonce uniqueness.
     */
    fun validateSigned(
        payload: SealedFriendInvitePayload,
        authenticatedInviterEdHex: String,
        nonceStore: NonceStore,
        rawSignedBytes: ByteArray,
        signatureBytes: ByteArray,
        verifySignature: (edPubHex: String, message: ByteArray, signature: ByteArray) -> Boolean,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        val cleanAuthEd = authenticatedInviterEdHex.trim().lowercase()
        if (cleanAuthEd.isBlank()) return false
        val sigOk = runCatching {
            verifySignature(cleanAuthEd, rawSignedBytes, signatureBytes)
        }.getOrDefault(false)
        if (!sigOk) return false
        return validate(payload, cleanAuthEd, nonceStore, nowMs)
    }
}
