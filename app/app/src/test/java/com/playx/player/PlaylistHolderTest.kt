package com.playx.player

import com.playx.player.data.PlaylistHolder
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaylistHolderTest {

    @Test
    fun `returns in-memory large playlist when intent lists are omitted`() {
        val uris = (0 until 500).map { "content://media/external/video/media/$it" }
        val titles = (0 until 500).map { "Video $it" }
        PlaylistHolder.set(uris, titles, 42)

        val payload = PlaylistHolder.getOrFallback(
            intentUris = null,
            intentTitles = null,
            fallbackUri = uris[42],
            fallbackTitle = titles[42],
            startIndex = 42
        )

        assertEquals(500, payload.uris.size)
        assertEquals(42, payload.startIndex)
        assertEquals("Video 42", payload.titles[42])
    }

    @Test
    fun `falls back to single item when holder uri does not match launched uri`() {
        PlaylistHolder.set(listOf("content://other/1"), listOf("Other"), 0)

        val payload = PlaylistHolder.getOrFallback(
            intentUris = null,
            intentTitles = null,
            fallbackUri = "https://example.com/stream.mp4",
            fallbackTitle = "Stream",
            startIndex = 0
        )

        assertEquals(listOf("https://example.com/stream.mp4"), payload.uris)
        assertEquals(listOf("Stream"), payload.titles)
        assertEquals(0, payload.startIndex)
    }
}
