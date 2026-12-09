package com.playx.player

import android.content.Context
import com.playx.player.data.SettingsRepository
import com.playx.player.model.GestureFlags
import com.playx.player.model.LibraryViewMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SettingsMigrationTest {

    private lateinit var context: Context

    @Before
    fun setup() {
        context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("playx_preferences", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    @Test
    fun migratesLegacyDetailsAndFlexLayoutModesAndPhase3Defaults() {
        val prefs = context.getSharedPreferences("playx_preferences", Context.MODE_PRIVATE)
        prefs.edit()
            .putString("library_view_mode", "DETAILS")
            .putInt("gestures", 13305)
            .putInt("interface_auto_hide_delay", 2000)
            .putBoolean("reduce_transparency", true)
            .putBoolean("first_play_guide_seen", true)
            .commit()

        val detailsRepo = SettingsRepository(context)
        val detailsSettings = detailsRepo.settings.value
        assertEquals(LibraryViewMode.LIST, detailsSettings.libraryViewMode)
        assertEquals(3000, detailsSettings.autoHideDelayMs)
        assertTrue(detailsSettings.reduceTransparency)
        assertTrue(detailsSettings.firstPlayGuideSeen)
        assertEquals(0, detailsSettings.gestureFlags and GestureFlags.SUBTITLE_ZOOM)
        assertEquals(0, detailsSettings.gestureFlags and GestureFlags.PLAYBACK_SPEED)

        prefs.edit().putString("library_view_mode", "FLEX").commit()
        val flexRepo = SettingsRepository(context)
        assertEquals(LibraryViewMode.GRID, flexRepo.settings.value.libraryViewMode)

        flexRepo.updateSettings {
            it.copy(
                autoHideDelayMs = 2000,
                gestureFlags = it.gestureFlags or GestureFlags.SUBTITLE_ZOOM or GestureFlags.PLAYBACK_SPEED,
                reduceTransparency = false
            )
        }
        val reloaded = SettingsRepository(context).settings.value
        assertEquals(2000, reloaded.autoHideDelayMs)
        assertNotEquals(0, reloaded.gestureFlags and GestureFlags.SUBTITLE_ZOOM)
        assertNotEquals(0, reloaded.gestureFlags and GestureFlags.PLAYBACK_SPEED)
        assertFalse(reloaded.reduceTransparency)
    }
}
