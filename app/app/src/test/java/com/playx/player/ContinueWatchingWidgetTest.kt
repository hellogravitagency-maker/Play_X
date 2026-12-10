package com.playx.player

import android.content.Context
import android.content.Intent
import androidx.glance.appwidget.testing.unit.runGlanceAppWidgetUnitTest
import androidx.glance.testing.unit.hasText
import androidx.test.core.app.ApplicationProvider
import com.playx.player.widget.ContinueWatchingGlanceContent
import com.playx.player.widget.ContinueWatchingWidgetStore
import com.playx.player.widget.ContinueWidgetItem
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ContinueWatchingWidgetTest {

    @Test
    fun widgetStoreLimitsTo3MostRecentAndClearsCompleted() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = ContinueWatchingWidgetStore
        store.recordPlaybackProgress(context, "file:///1.mp4", "First", 20_000L, 100_000L, nowMs = 1_000L)
        store.recordPlaybackProgress(context, "file:///2.mp4", "Second", 30_000L, 100_000L, nowMs = 2_000L)
        store.recordPlaybackProgress(context, "file:///3.mp4", "Third", 40_000L, 100_000L, nowMs = 3_000L)
        store.recordPlaybackProgress(context, "file:///4.mp4", "Fourth", 50_000L, 100_000L, nowMs = 4_000L)

        // Top 3 newest items retained
        val top3 = store.getTopItems(context, limit = 3)
        assertEquals(listOf("Fourth", "Third", "Second"), top3.map { it.title })
        assertEquals(50, top3[0].progressPercent)

        // Marking "Third" finished removes it so "First" surfaces? Wait: store keeps max 3 persisted, so removing leaves Fourth & Second
        store.recordPlaybackProgress(context, "file:///3.mp4", "Third", 99_000L, 100_000L, nowMs = 5_000L)
        val afterComplete = store.getTopItems(context, limit = 3)
        assertEquals(listOf("Fourth", "Second"), afterComplete.map { it.title })

        val intent = store.buildResumeIntent(context, afterComplete[0])
        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals("file:///4.mp4", intent.getStringExtra(PlayerActivity.EXTRA_URI))
        assertEquals("Fourth", intent.getStringExtra(PlayerActivity.EXTRA_TITLE))
    }

    @Test
    fun glanceWidgetRenders3ItemsWithProgress() = runGlanceAppWidgetUnitTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val items = listOf(
            ContinueWidgetItem("file:///a.mkv", "Alpha", 30_000L, 120_000L, 3L),
            ContinueWidgetItem("file:///b.mkv", "Beta", 60_000L, 120_000L, 2L),
            ContinueWidgetItem("file:///c.mkv", "Gamma", 90_000L, 120_000L, 1L)
        )
        provideComposable {
            ContinueWatchingGlanceContent(context = context, items = items)
        }
        onNode(hasText("Continue watching")).assertExists()
        onNode(hasText("Alpha")).assertExists()
        onNode(hasText("Beta")).assertExists()
        onNode(hasText("Gamma")).assertExists()
        onNode(hasText("0:30 · 25%")).assertExists()
    }

    @Test
    fun glanceWidgetRendersEmptyState() = runGlanceAppWidgetUnitTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        provideComposable {
            ContinueWatchingGlanceContent(context = context, items = emptyList())
        }
        onNode(hasText("No videos in progress. Open library")).assertExists()
    }
}
