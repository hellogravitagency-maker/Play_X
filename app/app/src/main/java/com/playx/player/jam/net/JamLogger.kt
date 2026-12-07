package com.playx.player.jam.net

import android.util.Log

/**
 * Privacy-enforcing logger for GX Jam.
 *
 * Strictly forbids logging secrets, codes, keys, SDP, ICE candidates, or plaintext frames.
 */
object JamLogger {
    private const val TAG = "GXJam"

    private val forbiddenTokens = listOf(
        "sdp", "candidate", "a=fingerprint", "a=ice-pwd", "a=ice-ufrag",
        "k_confirm", "k_host", "k_guest", "k_sas", "edpriv", "xpriv",
        "secret", "passphrase", "plaintext", "spake2", "noise_kk",
        "turn_credential", "fcm_token", "chat_plaintext", "bearer ", "eyjhbgci"
    )

    fun sanitize(message: String): String {
        val lower = message.lowercase()
        for (token in forbiddenTokens) {
            if (token in lower) {
                return "[REDACTED: sensitive jam content]"
            }
        }
        // Redact any 4-4-4 jam code pattern (e.g., 4821-K7P2-QM9X, 4821·K7P2·QM9X, or 4821 K7P2 QM9X)
        return message.replace(
            Regex("""\b(?:[0-9A-Za-z]{4}[\-·.][0-9A-Za-z]{4}[\-·.][0-9A-Za-z]{4}|\d{4}\s+[0-9A-Za-z]{4}\s+[0-9A-Za-z]{4})\b"""),
            "[REDACTED-CODE]",
        )
    }

    fun d(message: String) {
        val safeMsg = sanitize(message)
        runCatching { Log.d(TAG, safeMsg) }
    }

    fun w(message: String, error: Throwable? = null) {
        val safeMsg = sanitize(message)
        runCatching {
            if (error != null) {
                Log.w(TAG, "$safeMsg (${error::class.java.simpleName})")
            } else {
                Log.w(TAG, safeMsg)
            }
        }
    }
}
