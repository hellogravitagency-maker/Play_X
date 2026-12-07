package com.playx.player

import androidx.compose.ui.graphics.Color
import com.playx.player.ui.screens.applyEyeComfortTint
import com.playx.player.ui.screens.eyeComfortMultiplyColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EyeComfortFilterTest {

    @Test
    fun multiplyColor_reducesBlueAndGreenChannelsWhileKeepingRedFull() {
        val warm = eyeComfortMultiplyColor(0.28f)
        assertEquals(1f, warm.red, 1e-4f)
        assertTrue(warm.green < warm.red)
        assertTrue(warm.blue < warm.green)
        assertEquals(1f, warm.alpha, 1e-4f)
    }

    @Test
    fun applyEyeComfortTint_preservesPureBlackAndDisabledColor() {
        assertEquals(Color.White, applyEyeComfortTint(Color.White, enabled = false, strength = 0.5f))
        assertEquals(Color.Black, applyEyeComfortTint(Color.Black, enabled = true, strength = 0.65f))

        val warmWhite = applyEyeComfortTint(Color.White, enabled = true, strength = 0.4f)
        assertEquals(1f, warmWhite.red, 1e-4f)
        assertTrue(warmWhite.blue < warmWhite.green)
    }
}
