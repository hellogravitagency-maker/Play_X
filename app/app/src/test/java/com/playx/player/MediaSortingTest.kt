package com.playx.player

import com.playx.player.data.MediaRepository
import org.junit.Assert.assertEquals
import org.junit.Test

class MediaSortingTest {

    @Test
    fun `naturalCompare orders numeric segments naturally like MX Player`() {
        val raw = listOf("ep10.mp4", "ep2.mp4", "Ep1.mp4", "ep20.mp4", "ep03.mp4")
        val sorted = raw.sortedWith { a, b -> MediaRepository.naturalCompare(a, b) }
        assertEquals(listOf("Ep1.mp4", "ep2.mp4", "ep03.mp4", "ep10.mp4", "ep20.mp4"), sorted)
    }

    @Test
    fun `naturalCompare handles equal stems and mixed prefixes`() {
        val raw = listOf("Clip 12B", "Clip 2A", "Clip 2B", "Clip 100")
        val sorted = raw.sortedWith { a, b -> MediaRepository.naturalCompare(a, b) }
        assertEquals(listOf("Clip 2A", "Clip 2B", "Clip 12B", "Clip 100"), sorted)
    }
}
