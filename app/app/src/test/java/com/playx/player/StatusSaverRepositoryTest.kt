package com.playx.player

import com.playx.player.data.StatusSaverRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class StatusSaverRepositoryTest {

    @Test
    fun scansHiddenNomediaDotFoldersAndSavesStatuses(@TempDir tempDir: File) {
        val nomediaDir = File(tempDir, "SecretClips").apply { mkdirs() }
        File(nomediaDir, ".nomedia").writeText("")
        File(nomediaDir, "clip1.mp4").writeText("hidden-video")

        val dotDir = File(tempDir, ".HiddenVault").apply { mkdirs() }
        File(dotDir, "clip2.mkv").writeText("dot-video")

        val statusDir = File(tempDir, ".Statuses").apply { mkdirs() }
        val statusFile = File(statusDir, "wa_status.mp4").apply { writeText("status-bytes") }
        val savedDir = File(tempDir, "SavedStatuses")

        val hidden = StatusSaverRepository.scanHiddenVideos(tempDir, maxDepth = 4)
        assertEquals(3, hidden.size)
        assertTrue(hidden.any { it.name == "clip1" && it.reason == ".nomedia folder" })
        assertTrue(hidden.any { it.name == "clip2" && it.reason == "Dot-folder" })

        val saved = StatusSaverRepository.saveStatusToDirectory(statusFile, savedDir).getOrThrow()
        assertTrue(saved.isFile)
        assertEquals("status-bytes", saved.readText())

        assertTrue(StatusSaverRepository.unhideFolder(nomediaDir.absolutePath))
        assertFalse(File(nomediaDir, ".nomedia").exists())
    }
}
