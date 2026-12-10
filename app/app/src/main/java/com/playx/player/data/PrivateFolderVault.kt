package com.playx.player.data

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.playx.player.network.NetworkCredentialStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class PrivateVaultEntry(
    val id: String,
    val title: String,
    val fileName: String,
    val sizeBytes: Long,
    val durationMs: Long,
    val addedAtMs: Long,
    val originalPath: String = ""
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("title", title)
        put("fileName", fileName)
        put("sizeBytes", sizeBytes)
        put("durationMs", durationMs)
        put("addedAtMs", addedAtMs)
        put("originalPath", originalPath)
    }

    companion object {
        fun fromJson(obj: JSONObject): PrivateVaultEntry? {
            val id = obj.optString("id").trim()
            val fileName = obj.optString("fileName").trim()
            if (id.isEmpty() || fileName.isEmpty()) return null
            return PrivateVaultEntry(
                id = id,
                title = obj.optString("title").ifBlank { fileName },
                fileName = fileName,
                sizeBytes = obj.optLong("sizeBytes", 0L).coerceAtLeast(0L),
                durationMs = obj.optLong("durationMs", 0L).coerceAtLeast(0L),
                addedAtMs = obj.optLong("addedAtMs", 0L).coerceAtLeast(0L),
                originalPath = obj.optString("originalPath", "")
            )
        }
    }
}

data class MoveToVaultResult(
    val entry: PrivateVaultEntry,
    val sourceDeletedDirectly: Boolean,
    val sourceUriString: String
)

/**
 * Private folder vault stored inside app-private files directory (`filesDir/gx_private_vault`)
 * with `.nomedia` isolation and AES-256-GCM encrypted thumbnails protected by Android Keystore.
 */
object PrivateFolderVault {
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS = "gx_private_vault_thumb_key_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128
    private const val IV_BYTES = 12
    private val THUMB_MAGIC = byteArrayOf('G'.code.toByte(), 'X'.code.toByte(), 'T'.code.toByte(), '1'.code.toByte())

    object AndroidVaultKeyProvider : NetworkCredentialStore.KeyProvider {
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

    fun vaultRoot(context: Context): File =
        ensureVaultLayout(File(context.applicationContext.filesDir, "gx_private_vault"))

    fun ensureVaultLayout(root: File): File {
        root.mkdirs()
        File(root, "media").mkdirs()
        File(root, "thumbs").mkdirs()
        val nomedia = File(root, ".nomedia")
        if (!nomedia.exists()) runCatching { nomedia.createNewFile() }
        val mediaNomedia = File(root, "media/.nomedia")
        if (!mediaNomedia.exists()) runCatching { mediaNomedia.createNewFile() }
        val thumbNomedia = File(root, "thumbs/.nomedia")
        if (!thumbNomedia.exists()) runCatching { thumbNomedia.createNewFile() }
        return root
    }

    fun mediaFileFor(root: File, entry: PrivateVaultEntry): File =
        File(File(root, "media"), "${entry.id}_${entry.fileName}")

    fun encryptedThumbFileFor(root: File, entryId: String): File =
        File(File(root, "thumbs"), "$entryId.thumb.enc")

    fun listEntries(context: Context): List<PrivateVaultEntry> =
        loadIndex(vaultRoot(context))

    fun loadIndex(root: File): List<PrivateVaultEntry> {
        val file = File(root, "index.json")
        if (!file.isFile) return emptyList()
        val arr = runCatching { JSONArray(file.readText(Charsets.UTF_8)) }.getOrNull() ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                PrivateVaultEntry.fromJson(obj)?.let { add(it) }
            }
        }
    }

    fun saveIndex(root: File, entries: List<PrivateVaultEntry>) {
        ensureVaultLayout(root)
        val arr = JSONArray()
        entries.forEach { arr.put(it.toJson()) }
        File(root, "index.json").writeText(arr.toString(), Charsets.UTF_8)
    }

    fun encryptThumbnailBytes(
        plain: ByteArray,
        keyProvider: NetworkCredentialStore.KeyProvider = AndroidVaultKeyProvider
    ): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, keyProvider.getOrCreateKey())
        val iv = cipher.iv
        val ct = cipher.doFinal(plain)
        val out = ByteArray(THUMB_MAGIC.size + 1 + iv.size + ct.size)
        System.arraycopy(THUMB_MAGIC, 0, out, 0, THUMB_MAGIC.size)
        out[THUMB_MAGIC.size] = iv.size.toByte()
        System.arraycopy(iv, 0, out, THUMB_MAGIC.size + 1, iv.size)
        System.arraycopy(ct, 0, out, THUMB_MAGIC.size + 1 + iv.size, ct.size)
        return out
    }

    fun decryptThumbnailBytes(
        cipherBytes: ByteArray,
        keyProvider: NetworkCredentialStore.KeyProvider = AndroidVaultKeyProvider
    ): ByteArray? {
        if (cipherBytes.size <= THUMB_MAGIC.size + 2) return null
        for (i in THUMB_MAGIC.indices) {
            if (cipherBytes[i] != THUMB_MAGIC[i]) return null
        }
        val ivLen = cipherBytes[THUMB_MAGIC.size].toInt() and 0xFF
        val ivStart = THUMB_MAGIC.size + 1
        if (ivLen < IV_BYTES || cipherBytes.size <= ivStart + ivLen) return null
        val iv = cipherBytes.copyOfRange(ivStart, ivStart + ivLen)
        val ct = cipherBytes.copyOfRange(ivStart + ivLen, cipherBytes.size)
        return runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, keyProvider.getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.doFinal(ct)
        }.getOrNull()
    }

    fun loadDecryptedThumbnail(
        context: Context,
        entryId: String,
        keyProvider: NetworkCredentialStore.KeyProvider = AndroidVaultKeyProvider
    ): ByteArray? = loadDecryptedThumbnailFromRoot(vaultRoot(context), entryId, keyProvider)

    fun loadDecryptedThumbnailFromRoot(
        root: File,
        entryId: String,
        keyProvider: NetworkCredentialStore.KeyProvider = AndroidVaultKeyProvider
    ): ByteArray? {
        val encFile = encryptedThumbFileFor(root, entryId)
        if (!encFile.isFile) return null
        return decryptThumbnailBytes(encFile.readBytes(), keyProvider)
    }

    fun moveUriIntoVault(
        context: Context,
        uri: Uri,
        title: String,
        durationMs: Long,
        overrideThumbBytes: ByteArray? = null,
        keyProvider: NetworkCredentialStore.KeyProvider = AndroidVaultKeyProvider,
        customRoot: File? = null
    ): Result<MoveToVaultResult> = runCatching {
        val root = ensureVaultLayout(customRoot ?: vaultRoot(context))
        val id = "pv_" + UUID.randomUUID().toString().replace("-", "").take(12)
        val safeName = sanitizeFileName(
            uri.lastPathSegment?.substringAfterLast('/') ?: "$title.mp4",
            title
        )
        val entryDir = File(root, "media").apply { mkdirs() }
        val destFile = File(entryDir, "${id}_$safeName")

        var copiedBytes = 0L
        var deletedDirectly = false
        if (uri.scheme == "file" && !uri.path.isNullOrBlank()) {
            val src = File(uri.path!!)
            require(src.isFile) { "Source video file not found." }
            src.inputStream().use { input ->
                destFile.outputStream().use { output ->
                    copiedBytes = input.copyTo(output, bufferSize = 64 * 1024)
                }
            }
            deletedDirectly = src.delete()
        } else {
            val stream = context.contentResolver.openInputStream(uri)
                ?: error("Unable to open video for moving.")
            stream.use { input ->
                destFile.outputStream().use { output ->
                    copiedBytes = input.copyTo(output, bufferSize = 64 * 1024)
                }
            }
        }

        val thumbBytes = overrideThumbBytes ?: extractVideoFramePng(context, uri)
        if (thumbBytes != null && thumbBytes.isNotEmpty()) {
            val enc = encryptThumbnailBytes(thumbBytes, keyProvider)
            encryptedThumbFileFor(root, id).writeBytes(enc)
        }

        val entry = PrivateVaultEntry(
            id = id,
            title = title.ifBlank { safeName },
            fileName = safeName,
            sizeBytes = copiedBytes,
            durationMs = durationMs.coerceAtLeast(0L),
            addedAtMs = System.currentTimeMillis(),
            originalPath = uri.toString()
        )
        val updated = listOf(entry) + loadIndex(root)
        saveIndex(root, updated)
        MoveToVaultResult(
            entry = entry,
            sourceDeletedDirectly = deletedDirectly,
            sourceUriString = uri.toString()
        )
    }

    fun restoreEntryToFolder(
        context: Context,
        entryId: String,
        targetDir: File? = null,
        customRoot: File? = null
    ): Result<File> = runCatching {
        val root = ensureVaultLayout(customRoot ?: vaultRoot(context))
        val entries = loadIndex(root).toMutableList()
        val idx = entries.indexOfFirst { it.id == entryId }
        require(idx >= 0) { "Private folder item not found." }
        val entry = entries.removeAt(idx)
        val src = mediaFileFor(root, entry)
        val outDir = targetDir ?: File(
            context.applicationContext.getExternalFilesDir(null) ?: context.applicationContext.filesDir,
            "Restored"
        )
        outDir.mkdirs()
        var dest = File(outDir, entry.fileName)
        if (dest.exists()) dest = File(outDir, "${entry.id}_${entry.fileName}")
        if (src.isFile) {
            if (!src.renameTo(dest)) {
                src.inputStream().use { inp -> dest.outputStream().use { out -> inp.copyTo(out) } }
                src.delete()
            }
        }
        encryptedThumbFileFor(root, entryId).delete()
        saveIndex(root, entries)
        dest
    }

    fun deleteEntry(context: Context, entryId: String, customRoot: File? = null) {
        val root = ensureVaultLayout(customRoot ?: vaultRoot(context))
        val entries = loadIndex(root).toMutableList()
        val idx = entries.indexOfFirst { it.id == entryId }
        if (idx >= 0) {
            val entry = entries.removeAt(idx)
            mediaFileFor(root, entry).delete()
            encryptedThumbFileFor(root, entryId).delete()
            saveIndex(root, entries)
        }
    }

    fun authenticateBiometric(
        activity: FragmentActivity,
        reason: String = "Unlock Private folder",
        onResult: (Boolean, String?) -> Unit
    ) {
        val bm = BiometricManager.from(activity)
        val authenticators = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            BiometricManager.Authenticators.BIOMETRIC_STRONG or
                BiometricManager.Authenticators.BIOMETRIC_WEAK or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL
        } else {
            @Suppress("DEPRECATION")
            BiometricManager.Authenticators.BIOMETRIC_WEAK or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL
        }
        if (bm.canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) {
            onResult(false, "Set up biometrics or a screen lock in Android Settings to unlock the Private folder.")
            return
        }
        val executor = ContextCompat.getMainExecutor(activity)
        val prompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    onResult(true, null)
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    onResult(false, errString.toString())
                }

                override fun onAuthenticationFailed() {
                    // User can retry inside system prompt
                }
            }
        )
        val infoBuilder = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Private folder")
            .setSubtitle(reason)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            infoBuilder.setAllowedAuthenticators(authenticators)
        } else {
            @Suppress("DEPRECATION")
            infoBuilder.setDeviceCredentialAllowed(true)
        }
        prompt.authenticate(infoBuilder.build())
    }

    private fun extractVideoFramePng(context: Context, uri: Uri): ByteArray? = runCatching {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            val bmp = retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.frameAtTime
                ?: return@runCatching null
            val out = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.PNG, 90, out)
            bmp.recycle()
            out.toByteArray()
        } finally {
            runCatching { retriever.release() }
        }
    }.getOrNull()

    private fun sanitizeFileName(raw: String, title: String): String {
        val cleaned = raw.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        return if (cleaned.contains('.')) cleaned else "${title.replace(Regex("[^a-zA-Z0-9._-]"), "_")}.mp4"
    }
}
