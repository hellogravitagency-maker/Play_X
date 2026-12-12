package com.playx.player

import com.playx.player.data.RecycleBinRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import kotlin.io.path.createTempDirectory

@RunWith(RobolectricTestRunner::class)
class RecycleBinRepositoryTest {

    @Test
    fun moveRestoreCollisionAndDeleteForever() {
        val tempDir = createTempDirectory("gx_recycle_1").toFile()
        try {
            val binRoot = File(tempDir, "bin")
            val mediaDir = File(tempDir, "Movies").apply { mkdirs() }
            val src = File(mediaDir, "demo_clip.mp4").apply { writeText("video-data") }

            val entry = RecycleBinRepository.moveFileToBin(
                root = binRoot,
                sourceFile = src,
                title = "Demo Clip",
                durationMs = 12_000L,
                nowMs = 1_000_000L
            ).getOrThrow()

            assertFalse(src.exists())
            assertTrue(RecycleBinRepository.storedMediaFile(binRoot, entry).isFile)
            assertEquals(1, RecycleBinRepository.loadEntries(binRoot).size)

            src.writeText("new-file")
            val restored = RecycleBinRepository.restoreToDirectory(binRoot, entry.id).getOrThrow()
            assertNotEquals(src.absolutePath, restored.absolutePath)
            assertEquals("video-data", restored.readText())
            assertTrue(RecycleBinRepository.loadEntries(binRoot).isEmpty())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun autoPurgeAndEmptyBin() {
        val tempDir = createTempDirectory("gx_recycle_2").toFile()
        try {
            val binRoot = File(tempDir, "bin")
            val mediaDir = File(tempDir, "Clips").apply { mkdirs() }
            val dayMs = 86_400_000L

            val oldFile = File(mediaDir, "old.mp4").apply { writeText("old") }
            val newFile = File(mediaDir, "new.mp4").apply { writeText("new") }

            val e1 = RecycleBinRepository.moveFileToBin(binRoot, oldFile, nowMs = 5 * dayMs).getOrThrow()
            val e2 = RecycleBinRepository.moveFileToBin(binRoot, newFile, nowMs = 30 * dayMs).getOrThrow()

            val purged = RecycleBinRepository.purgeExpired(binRoot, retentionDays = 30, nowMs = 40 * dayMs)
            assertEquals(1, purged)
            assertFalse(RecycleBinRepository.storedMediaFile(binRoot, e1).exists())
            assertTrue(RecycleBinRepository.storedMediaFile(binRoot, e2).exists())

            val emptied = RecycleBinRepository.emptyBin(binRoot)
            assertEquals(1, emptied)
            assertFalse(RecycleBinRepository.storedMediaFile(binRoot, e2).exists())
            assertTrue(RecycleBinRepository.loadEntries(binRoot).isEmpty())
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
