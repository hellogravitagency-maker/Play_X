package com.playx.player

import androidx.compose.ui.graphics.Color
import com.playx.player.model.AppThemeMode
import com.playx.player.model.GestureFlags
import com.playx.player.model.LibraryCategory
import com.playx.player.model.PlayerSettings
import com.playx.player.model.ProfileAvatarStyle
import com.playx.player.model.SortOrder
import com.playx.player.ui.theme.GravitProfileColors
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
        assertEquals(
            listOf(LibraryCategory.ALL, LibraryCategory.WATCHING, LibraryCategory.FAVORITES),
            LibraryCategory.entries
        )
        assertEquals(
            listOf(SortOrder.TITLE, SortOrder.DATE, SortOrder.SIZE, SortOrder.DURATION),
            SortOrder.entries
        )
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
        assertTrue(s.jamPauseOnBuffer)
        assertFalse(s.jamTightSync)
        assertTrue(s.jamShowReactions)
        assertTrue(s.jamShowHudChip)
        assertEquals("", s.profileBio)
        assertEquals(ProfileAvatarStyle.INITIALS, s.profileAvatarStyle)
        assertEquals(0L, s.profileColorArgb)
        assertEquals(0L, s.accentColorArgb)
    }

    @Test
    fun `profile color helpers compute initials, contrast ink, and labels`() {
        assertEquals("G", GravitProfileColors.initialsFor("   "))
        assertEquals("AN", GravitProfileColors.initialsFor("Android"))
        assertEquals("AM", GravitProfileColors.initialsFor("Alex Mercer"))
        assertEquals(Color(0xFF000000), GravitProfileColors.contrastInk(Color(0xFFFFFFFF)))
        assertEquals(Color(0xFFFFFFFF), GravitProfileColors.contrastInk(Color(0xFF000000)))
        assertEquals("Monochrome", GravitProfileColors.swatchLabel(0L))
        assertEquals("Blue", GravitProfileColors.swatchLabel(0xFF0A84FFL))
        assertTrue(GravitProfileColors.swatches.isNotEmpty())
    }

    @Test
    fun `gesture bitmask supports toggling zoom and pan flags cleanly`() {
        val initial = GestureFlags.DEFAULT
        assertNotEquals(0, initial and GestureFlags.ZOOM)
        val withoutZoom = initial xor GestureFlags.ZOOM
        assertEquals(0, withoutZoom and GestureFlags.ZOOM)
        val withZoomPan = withoutZoom xor GestureFlags.ZOOM_PAN
        assertNotEquals(0, withZoomPan and GestureFlags.ZOOM_PAN)
        org.junit.Assert.assertEquals(0, initial and GestureFlags.PLAYBACK_SPEED)
        org.junit.Assert.assertEquals(0, initial and GestureFlags.SUBTITLE_ZOOM)
    }

    @org.junit.Test
    fun phase3SettingsModelDefaults() {
        val defaults = PlayerSettings()
        org.junit.Assert.assertEquals(3000, defaults.autoHideDelayMs)
        org.junit.Assert.assertFalse(defaults.reduceTransparency)
        org.junit.Assert.assertFalse(defaults.firstPlayGuideSeen)
        org.junit.Assert.assertEquals(
            listOf(
                com.playx.player.model.LibraryViewMode.LIST,
                com.playx.player.model.LibraryViewMode.GRID
            ),
            com.playx.player.model.LibraryViewMode.entries
        )
    }
}
