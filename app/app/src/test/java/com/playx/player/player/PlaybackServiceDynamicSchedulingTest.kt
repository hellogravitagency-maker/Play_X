package com.playx.player.player

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PlaybackServiceDynamicSchedulingTest {

    @AfterEach
    fun tearDown() {
        PlaybackService.dynamicSchedulingDebugOverride = null
    }

    @Test
    fun `dynamic scheduling defaults enabled and respects debug override`() {
        PlaybackService.dynamicSchedulingDebugOverride = null
        assertTrue(PlaybackService.isDynamicSchedulingEnabled())

        PlaybackService.dynamicSchedulingDebugOverride = false
        assertFalse(PlaybackService.isDynamicSchedulingEnabled())

        PlaybackService.dynamicSchedulingDebugOverride = true
        assertTrue(PlaybackService.isDynamicSchedulingEnabled())
    }
}
