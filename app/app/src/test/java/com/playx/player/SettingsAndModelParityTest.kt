package com.playx.player

import com.playx.player.model.AppThemeMode
import com.playx.player.model.GestureFlags
import com.playx.player.model.LibraryCategory
import com.playx.player.model.PlayerSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsAndModelParityTest {

    @Test
    fun `default settings match cross-platform parity expectations`() {
        val s = PlayerSettings()
        assertEquals(AppThemeMode.DARK, s.themeMode)
        assertEquals("Black", AppThemeMode.DARK.label)
        assertEquals("4K / HD", LibraryCategory.UHD_HD.label)
        assertTrue(s.resumeEnabled)
        assertEquals(100, s.softwareBoostPercent)
        assertFalse(s.nightModeEnabled)
        assertEquals(0.28f, s.nightModeStrength, 1e-5f)
        assertTrue(s.subtitleStyle.fadeOut)
        assertFalse(s.subtitleStyle.backgroundEnabled)
        assertFalse(s.showRemainingTime)
        assertTrue(s.httpUserAgent.startsWith("GXPlayer/"))
        assertEquals("Android", s.jamDisplayName)
        assertFalse(s.jamDefaultHostOnly)
        assertTrue(s.jamShowReactions)
        assertTrue(s.jamShowHudChip)
    }

    @Test
    fun `gesture bitmask supports toggling zoom and pan flags cleanly`() {
        val initial = GestureFlags.DEFAULT
        assertNotEquals(0, initial and GestureFlags.ZOOM)
        val withoutZoom = initial xor GestureFlags.ZOOM
        assertEquals(0, withoutZoom and GestureFlags.ZOOM)
        val withZoomPan = withoutZoom xor GestureFlags.ZOOM_PAN
        assertNotEquals(0, withZoomPan and GestureFlags.ZOOM_PAN)
    }
}
