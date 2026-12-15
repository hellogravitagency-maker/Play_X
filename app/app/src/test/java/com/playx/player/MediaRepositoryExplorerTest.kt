package com.playx.player

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.playx.player.data.MediaRepository
import com.playx.player.data.SettingsRepository
import com.playx.player.model.ExplorerFileKind
import com.playx.player.model.SortOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
class MediaRepositoryExplorerTest {

    @Test
    fun browseStorageDirectoryListsFoldersAndEveryFileTypeAndRespectsHiddenToggle() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = MediaRepository(context, SettingsRepository(context))
        val root = Files.createTempDirectory("gx_explorer_test").toFile()
        try {
            File(root, "Movies").mkdirs()
            File(root, ".HiddenFolder").mkdirs()
            File(root, "clip.mp4").writeText("video")
            File(root, "track.mp3").writeText("audio")
            File(root, "cover.png").writeText("image")
            File(root, "subs.srt").writeText("1\n00:00:01,000 --> 00:00:02,000\nHi")
            File(root, "readme.pdf").writeText("pdf")
            File(root, "bundle.zip").writeText("zip")
            File(root, "installer.apk").writeText("apk")
            File(root, "data.bin").writeText("bin")
            File(root, ".secret.txt").writeText("hidden")

            val visibleOnly = repo.browseStorageDirectory(
                dirPath = root.absolutePath,
                videos = emptyList(),
                showHiddenFiles = false,
                sortOrder = SortOrder.TITLE,
                sortReversed = false
            )
            assertTrue(visibleOnly.isReadable)
            assertEquals(listOf("Movies"), visibleOnly.subfolders.map { it.name })
            assertEquals(8, visibleOnly.files.size)
            assertFalse(visibleOnly.files.any { it.name == ".secret.txt" })

            val byName = visibleOnly.files.associateBy { it.name }
            assertEquals(ExplorerFileKind.VIDEO, byName["clip.mp4"]?.kind)
            assertEquals(ExplorerFileKind.AUDIO, byName["track.mp3"]?.kind)
            assertEquals(ExplorerFileKind.IMAGE, byName["cover.png"]?.kind)
            assertEquals(ExplorerFileKind.SUBTITLE, byName["subs.srt"]?.kind)
            assertEquals(ExplorerFileKind.DOCUMENT, byName["readme.pdf"]?.kind)
            assertEquals(ExplorerFileKind.ARCHIVE, byName["bundle.zip"]?.kind)
            assertEquals(ExplorerFileKind.APK, byName["installer.apk"]?.kind)
            assertEquals(ExplorerFileKind.OTHER, byName["data.bin"]?.kind)

            val withHidden = repo.browseStorageDirectory(
                dirPath = root.absolutePath,
                videos = emptyList(),
                showHiddenFiles = true,
                sortOrder = SortOrder.TITLE,
                sortReversed = false
            )
            assertTrue(withHidden.subfolders.any { it.name == ".HiddenFolder" && it.isHidden })
            assertTrue(withHidden.files.any { it.name == ".secret.txt" && it.isHidden })
        } finally {
            root.deleteRecursively()
        }
    }
}
