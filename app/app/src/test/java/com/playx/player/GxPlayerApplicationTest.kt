package com.playx.player

import androidx.metrics.performance.FrameData
import androidx.metrics.performance.StateInfo
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class GxPlayerApplicationTest {

    @Test
    fun `debug monitors enable only in debug builds`() {
        assertTrue(GxPlayerApplication.shouldEnableDebugMonitors(isDebugBuild = true))
        assertFalse(GxPlayerApplication.shouldEnableDebugMonitors(isDebugBuild = false))
    }

    @Test
    fun `jank log formats frame duration and state context`() {
        val frameData = FrameData(
            frameStartNanos = 1_000_000_000L,
            frameDurationUiNanos = 24_500_000L,
            isJank = true,
            states = listOf(StateInfo("screen", "Library"), StateInfo("scroll", "dragging"))
        )
        val formatted = GxPlayerApplication.formatJankLog("MainActivity", frameData)
        assertEquals("Jank in MainActivity ui=24.50ms states=[screen=Library,scroll=dragging]", formatted)
    }
}
