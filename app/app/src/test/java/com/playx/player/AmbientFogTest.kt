package com.playx.player

import androidx.compose.ui.geometry.Offset
import com.playx.player.model.AspectMode
import com.playx.player.ui.components.AMBIENT_FOG_ZONES
import com.playx.player.ui.components.computeVisualVideoRect
import com.playx.player.ui.components.sampleAmbientFogFromArgb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AmbientFogTest {

    @Test
    fun sampleAmbientFog_returnsNullOnTransparentFrame() {
        val pixels = IntArray(8 * 6) { 0x00000000 }
        assertNull(sampleAmbientFogFromArgb(pixels, 8, 6))
    }

    @Test
    fun sampleAmbientFog_tracksLeftAndRightEdgeColors() {
        val w = 16
        val h = 12
        val pixels = IntArray(w * h) { idx ->
            val x = idx % w
            if (x < w / 2) 0xFFDC6E28.toInt() else 0xFF28B4E6.toInt()
        }
        val sample = sampleAmbientFogFromArgb(pixels, w, h)
        assertNotNull(sample)
        sample!!
        assertEquals(AMBIENT_FOG_ZONES * 3, sample.zones.size)
        // Zone 0 is right (+x, theta=0) -> cool cyan (B > R); Zone 8 is left (-x, theta=pi) -> warm amber (R > B)
        assertTrue(sample.zones[2] > sample.zones[0])
        assertTrue(sample.zones[8 * 3] > sample.zones[8 * 3 + 2])
    }

    @Test
    fun sampleAmbientFog_respectsMirrorHorizontal() {
        val w = 16
        val h = 12
        val pixels = IntArray(w * h) { idx ->
            val x = idx % w
            if (x < w / 2) 0xFFE63232.toInt() else 0xFF3250E6.toInt()
        }
        val mirrored = sampleAmbientFogFromArgb(pixels, w, h, mirrorHorizontal = true)!!
        // Left-red mirrored becomes right-red (Zone 0 has R > B)
        assertTrue(mirrored.zones[0] > mirrored.zones[2])
    }

    @Test
    fun computeVisualVideoRect_fitsAspectInsideContainer() {
        val rect = computeVisualVideoRect(
            containerW = 1080f,
            containerH = 2400f,
            boxW = 1080f,
            boxH = 2400f,
            videoWidth = 1920,
            videoHeight = 1080,
            unappliedRotationDeg = 0,
            manualRotationDeg = 0,
            aspectMode = AspectMode.FIT,
            zoomScale = 1f,
            panOffset = Offset.Zero
        )
        assertEquals(1080f, rect.width, 0.5f)
        assertEquals(607.5f, rect.height, 0.5f)
    }

    @Test
    fun sampleAmbientFog_ignoresBakedInBlackBarsForMovieContent() {
        val w = 16
        val h = 12
        val pixels = IntArray(w * h) { idx ->
            val y = idx / w
            if (y < 2 || y >= h - 2) 0xFF000000.toInt() else 0xFF2896F0.toInt()
        }
        val sample = sampleAmbientFogFromArgb(pixels, w, h)
        assertNotNull(sample)
        sample!!
        assertTrue(sample.core[2] > 180f)
        assertTrue(sample.zones[4 * 3 + 2] > 150f)
    }
}
