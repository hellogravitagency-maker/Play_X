package com.playx.player.jam.crypto

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.nio.ByteBuffer
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class JamPublicIdentity(
    val friendId: String,
    val mailboxId: String,
    val edPub: ByteArray,
    val xPub: ByteArray
) {
    val edPubHex: String get() = edPub.toHexString()
    val xPubHex: String get() = xPub.toHexString()
}

/**
 * Manages the device's persistent Ed25519 + X25519 identity and the SQLCipher database passphrase.
 *
 * Private key material is generated inside Rust (`gx_crypto`) and encrypted at rest using
 * non-exportable Android Keystore `AES/GCM/NoPadding` 256-bit keys.
 */
class JamIdentityStore(context: Context) {
    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val IDENTITY_KEY_ALIAS = "gx_jam_identity_wrap_v1"
        private const val DB_KEY_ALIAS = "gx_jam_friends_db_wrap_v1"
        private const val IDENTITY_FILE = "jam_identity.bin"
        private const val DB_KEY_FILE = "jam_friends_key.bin"
        private const val GCM_IV_LEN = 12
        private const val GCM_TAG_BITS = 128
    }

    private val appContext = context.applicationContext

    @Synchronized
    fun getOrCreateIdentity(): IdentityKeypair {
        val file = File(appContext.filesDir, IDENTITY_FILE)
        if (file.exists()) {
            runCatching {
                val raw = file.readBytes()
                return unwrapIdentity(raw)
            }
        }
        val created = JamCrypto.createIdentity()
        file.writeBytes(wrapIdentity(created))
        return created
    }

    fun getPublicIdentity(): JamPublicIdentity {
        val id = getOrCreateIdentity()
        return JamPublicIdentity(
            friendId = JamCrypto.friendId(id.edPub),
            mailboxId = JamCrypto.mailboxId(id.edPub),
            edPub = id.edPub,
            xPub = id.xPub
        )
    }

    @Synchronized
    fun getOrCreateDatabasePassphrase(): ByteArray {
        val file = File(appContext.filesDir, DB_KEY_FILE)
        if (file.exists()) {
            runCatching {
                return unwrapBytes(DB_KEY_ALIAS, file.readBytes())
            }
        }
        val secret = ByteArray(32)
        SecureRandom().nextBytes(secret)
        file.writeBytes(wrapBytes(DB_KEY_ALIAS, secret))
        return secret
    }

    private fun wrapIdentity(id: IdentityKeypair): ByteArray {
        val privConcat = ByteArray(64)
        System.arraycopy(id.edPriv, 0, privConcat, 0, 32)
        System.arraycopy(id.xPriv, 0, privConcat, 32, 32)
        val wrappedPriv = wrapBytes(IDENTITY_KEY_ALIAS, privConcat)
        privConcat.fill(0)

        val buf = ByteBuffer.allocate(4 + wrappedPriv.size + 32 + 32)
        buf.putInt(wrappedPriv.size)
        buf.put(wrappedPriv)
        buf.put(id.edPub)
        buf.put(id.xPub)
        return buf.array()
    }

    private fun unwrapIdentity(raw: ByteArray): IdentityKeypair {
        val buf = ByteBuffer.wrap(raw)
        val wrappedLen = buf.int
        require(wrappedLen in 32..256 && buf.remaining() >= wrappedLen + 64) { "Corrupted identity file" }
        val wrappedPriv = ByteArray(wrappedLen)
        buf.get(wrappedPriv)
        val edPub = ByteArray(32)
        buf.get(edPub)
        val xPub = ByteArray(32)
        buf.get(xPub)

        val privConcat = unwrapBytes(IDENTITY_KEY_ALIAS, wrappedPriv)
        require(privConcat.size == 64) { "Invalid unwrapped identity length" }
        val edPriv = privConcat.copyOfRange(0, 32)
        val xPriv = privConcat.copyOfRange(32, 64)
        privConcat.fill(0)

        return IdentityKeypair(
            edPub = edPub,
            edPriv = edPriv,
            xPub = xPub,
            xPriv = xPriv
        )
    }

    private fun wrapBytes(alias: String, plaintext: ByteArray): ByteArray {
        val key = getOrCreateKeystoreAesKey(alias)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext)
        return ByteArray(iv.size + ciphertext.size).apply {
            System.arraycopy(iv, 0, this, 0, iv.size)
            System.arraycopy(ciphertext, 0, this, iv.size, ciphertext.size)
        }
    }

    private fun unwrapBytes(alias: String, blob: ByteArray): ByteArray {
        require(blob.size > GCM_IV_LEN + 16) { "Invalid wrapped blob" }
        val iv = blob.copyOfRange(0, GCM_IV_LEN)
        val ciphertext = blob.copyOfRange(GCM_IV_LEN, blob.size)
        val key = getOrCreateKeystoreAesKey(alias)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        return cipher.doFinal(ciphertext)
    }

    private fun getOrCreateKeystoreAesKey(alias: String): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = (ks.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.secretKey
        if (existing != null) return existing

        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            alias,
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

fun ByteArray.toHexString(): String = joinToString("") { "%02x".format(it) }

fun String.hexToByteArray(): ByteArray {
    val clean = trim()
    require(clean.length % 2 == 0) { "Odd hex length" }
    return ByteArray(clean.length / 2) { i ->
        clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
    }
}
