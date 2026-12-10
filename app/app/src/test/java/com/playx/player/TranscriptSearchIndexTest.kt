package com.playx.player

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.playx.player.model.VideoItem
import com.playx.player.subtitles.TranscriptSearchIndex
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class TranscriptSearchIndexTest {

    @Test
    fun indexesSidecarAndAiSubtitlesAndFindsExactTimestampHits() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val root = File(context.cacheDir, "tx_test_${System.nanoTime()}").apply { mkdirs() }
        val vidDir = File(root, "Movies").apply { mkdirs() }
        val aiDir = File(root, "AiSubtitles").apply { mkdirs() }

        val vidA = File(vidDir, "arrival.mkv").apply { writeText("v") }
        val vidB = File(vidDir, "blade.mp4").apply { writeText("v") }

        File(vidDir, "arrival.srt").writeText(
            "1\n00:01:23,500 --> 00:01:26,000\nQuantum mechanics changed everything.\n\n"
        )
        File(aiDir, "blade_ai.srt").writeText(
            "1\n00:02:10,000 --> 00:02:13,000\nReplicants are like any other machine.\n\n"
        )

        val items = listOf(
            VideoItem(
                id = 1L,
                title = "Arrival",
                displayName = "arrival.mkv",
                uri = Uri.fromFile(vidA),
                folderName = "Movies",
                folderPath = vidDir.absolutePath,
                durationMs = 180_000L,
                sizeBytes = 1000L,
                width = 1920,
                height = 1080,
                dateModifiedSec = 1000L,
                mimeType = "video/x-matroska"
            ),
            VideoItem(
                id = 2L,
                title = "Blade",
                displayName = "blade.mp4",
                uri = Uri.fromFile(vidB),
                folderName = "Movies",
                folderPath = vidDir.absolutePath,
                durationMs = 180_000L,
                sizeBytes = 1000L,
                width = 1920,
                height = 1080,
                dateModifiedSec = 1000L,
                mimeType = "video/mp4"
            )
        )
        TranscriptSearchIndex.rebuildForVideos(context, items, aiDir)

        val h1 = TranscriptSearchIndex.searchIndex(context, "quantum")
        assertEquals(1, h1.size)
        assertEquals("Arrival", h1[0].videoTitle)
        assertEquals(83_500L, h1[0].timestampMs)

        val h2 = TranscriptSearchIndex.searchIndex(context, "replicants")
        assertEquals(1, h2.size)
        assertEquals("Blade", h2[0].videoTitle)
        assertEquals(130_000L, h2[0].timestampMs)

        root.deleteRecursively()
    }
}
