package com.playx.player

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.playx.player.data.PrivateFolderVault
import com.playx.player.network.NetworkCredentialStore
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class PrivateFolderVaultTest {

    @Test
    fun encryptedThumbnailsHidePlaintextHeaderAndDecryptRoundtrip() {
        val keyProvider = NetworkCredentialStore.createSoftwareKeyForTest()
        val samplePng = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 1, 2, 3, 4, 5, 6, 7, 8)
        val cipher = PrivateFolderVault.encryptThumbnailBytes(samplePng, keyProvider)
        val cipherStr = cipher.decodeToString()
        assertFalse(cipherStr.contains("PNG"))

        val dec = PrivateFolderVault.decryptThumbnailBytes(cipher, keyProvider)
        assertNotNull(dec)
        assertArrayEquals(samplePng, dec)

        val tampered = cipher.copyOf()
        tampered[tampered.lastIndex] = (tampered[tampered.lastIndex].toInt() xor 0xFF).toByte()
        assertNull(PrivateFolderVault.decryptThumbnailBytes(tampered, keyProvider))
    }

    @Test
    fun moveIntoVaultIsolatesFileWritesNoMediaEncryptsThumbAndRestores() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val keyProvider = NetworkCredentialStore.createSoftwareKeyForTest()
        val tempParent = File(context.cacheDir, "pv_unit_src_${System.nanoTime()}").apply { mkdirs() }
        val vaultRoot = File(context.cacheDir, "pv_unit_root_${System.nanoTime()}").apply { mkdirs() }
        val srcFile = File(tempParent, "private_clip.mp4")
        srcFile.writeBytes("sample-private-video-payload".toByteArray())
        val pngThumb = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 9, 8, 7, 6)

        val moveRes = PrivateFolderVault.moveUriIntoVault(
            context = context,
            uri = Uri.fromFile(srcFile),
            title = "Private Clip",
            durationMs = 45_000L,
            overrideThumbBytes = pngThumb,
            keyProvider = keyProvider,
            customRoot = vaultRoot
        ).getOrThrow()

        assertTrue(moveRes.sourceDeletedDirectly)
        assertFalse(srcFile.exists())
        assertTrue(File(vaultRoot, ".nomedia").isFile)
        assertTrue(PrivateFolderVault.mediaFileFor(vaultRoot, moveRes.entry).isFile)

        val encThumbFile = PrivateFolderVault.encryptedThumbFileFor(vaultRoot, moveRes.entry.id)
        assertTrue(encThumbFile.isFile)
        val rawEnc = encThumbFile.readBytes()
        assertFalse(rawEnc.copyOfRange(0, minOf(rawEnc.size, 8)).contentEquals(pngThumb))

        val loadedThumb = PrivateFolderVault.loadDecryptedThumbnailFromRoot(vaultRoot, moveRes.entry.id, keyProvider)
        assertArrayEquals(pngThumb, loadedThumb)

        val restoredFile = PrivateFolderVault.restoreEntryToFolder(
            context = context,
            entryId = moveRes.entry.id,
            targetDir = tempParent,
            customRoot = vaultRoot
        ).getOrThrow()
        assertTrue(restoredFile.isFile)
        assertFalse(PrivateFolderVault.mediaFileFor(vaultRoot, moveRes.entry).exists())
        assertFalse(encThumbFile.exists())
        assertTrue(PrivateFolderVault.loadIndex(vaultRoot).isEmpty())

        tempParent.deleteRecursively()
        vaultRoot.deleteRecursively()
    }
}
