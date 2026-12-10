package com.playx.player.network

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Stores network share passwords encrypted at rest under Android Keystore (AES-256-GCM).
 * Plaintext passwords never appear in [NetworkServerRepository] JSON or logs.
 */
object NetworkCredentialStore {
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS = "gx_network_share_key_v1"
    private const val PREFS = "gx_network_share_creds_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128
    private const val IV_BYTES = 12

    fun interface KeyProvider {
        fun getOrCreateKey(): SecretKey
    }

    object AndroidKeyStoreProvider : KeyProvider {
        override fun getOrCreateKey(): SecretKey {
            val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
            val existing = (ks.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey
            if (existing != null) return existing

            val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
            val spec = KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
            gen.init(spec)
            return gen.generateKey()
        }
    }

    /** Software AES-256 fallback key for Robolectric tests without AndroidKeyStore HAL. */
    fun createSoftwareKeyForTest(rawKey32: ByteArray = ByteArray(32).also { SecureRandom().nextBytes(it) }): KeyProvider =
        KeyProvider { SecretKeySpec(rawKey32.copyOf(32), "AES") }

    @Synchronized
    fun storeCredential(
        context: Context,
        serverId: String,
        username: String,
        password: String,
        keyProvider: KeyProvider = AndroidKeyStoreProvider
    ) {
        val cleanId = serverId.trim()
        require(cleanId.isNotEmpty()) { "serverId cannot be blank" }
        val payload = "${username.trim()}\u0000$password".toByteArray(Charsets.UTF_8)
        val key = keyProvider.getOrCreateKey()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val ct = cipher.doFinal(payload)
        val blob = ByteArray(1 + iv.size + ct.size)
        blob[0] = iv.size.toByte()
        System.arraycopy(iv, 0, blob, 1, iv.size)
        System.arraycopy(ct, 0, blob, 1 + iv.size, ct.size)

        val encoded = Base64.encodeToString(blob, Base64.NO_WRAP)
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(cleanId, encoded)
            .apply()
    }

    @Synchronized
    fun loadCredential(
        context: Context,
        serverId: String,
        keyProvider: KeyProvider = AndroidKeyStoreProvider
    ): Pair<String, String>? {
        val cleanId = serverId.trim()
        if (cleanId.isEmpty()) return null
        val encoded = context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(cleanId, null) ?: return null
        return runCatching {
            val blob = Base64.decode(encoded, Base64.NO_WRAP)
            if (blob.size < 2) return null
            val ivLen = blob[0].toInt() and 0xFF
            if (ivLen < IV_BYTES || blob.size <= 1 + ivLen) return null
            val iv = blob.copyOfRange(1, 1 + ivLen)
            val ct = blob.copyOfRange(1 + ivLen, blob.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, keyProvider.getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            val plain = cipher.doFinal(ct).toString(Charsets.UTF_8)
            val sep = plain.indexOf('\u0000')
            if (sep < 0) "" to plain else plain.substring(0, sep) to plain.substring(sep + 1)
        }.getOrNull()
    }

    fun deleteCredential(context: Context, serverId: String) {
        val cleanId = serverId.trim()
        if (cleanId.isEmpty()) return
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .remove(cleanId)
            .apply()
    }
}
