package com.playx.player

import android.net.Uri
import com.playx.player.model.SmartPlaylist
import com.playx.player.model.VideoItem
import com.playx.player.model.filterSmartPlaylist
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SmartPlaylistTest {

    @Test
    fun filtersUnfinishedAddedThisWeekShortAndLongFormCorrectly() {
        val nowSec = 1_760_000_000L
        val twoDaysAgo = nowSec - 2L * 86_400L
        val thirtyDaysAgo = nowSec - 30L * 86_400L

        fun vid(
            id: Long,
            title: String,
            durMs: Long,
            modSec: Long,
            resumeMs: Long = 0L
        ) = VideoItem(
            id = id,
            title = title,
            displayName = "$title.mp4",
            uri = Uri.parse("file:///movies/$title.mp4"),
            folderName = "Movies",
            folderPath = "/movies",
            durationMs = durMs,
            sizeBytes = 10_000L,
            width = 1920,
            height = 1080,
            dateModifiedSec = modSec,
            mimeType = "video/mp4",
            resumePositionMs = resumeMs
        )

        val shortRecent = vid(1L, "ShortClip", 300_000L, twoDaysAgo) // 5 min, this week
        val unfinished = vid(2L, "MidShow", 1_800_000L, thirtyDaysAgo, resumeMs = 600_000L) // 30 min, 33% watched
        val finished = vid(3L, "DoneMovie", 2_400_000L, thirtyDaysAgo, resumeMs = 2_350_000L) // >=95% watched
        val longFilm = vid(4L, "LongEpic", 4_500_000L, thirtyDaysAgo) // 75 min

        val all = listOf(shortRecent, unfinished, finished, longFilm)

        assertEquals(listOf("MidShow"), filterSmartPlaylist(all, SmartPlaylist.UNFINISHED, nowSec).map { it.title })
        assertEquals(listOf("ShortClip"), filterSmartPlaylist(all, SmartPlaylist.ADDED_THIS_WEEK, nowSec).map { it.title })
        assertEquals(listOf("ShortClip"), filterSmartPlaylist(all, SmartPlaylist.SHORT, nowSec).map { it.title })
        assertEquals(listOf("LongEpic"), filterSmartPlaylist(all, SmartPlaylist.LONG_FORM, nowSec).map { it.title })
    }
}
