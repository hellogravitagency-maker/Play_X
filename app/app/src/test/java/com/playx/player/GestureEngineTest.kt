package com.playx.player

import com.playx.player.model.GestureFlags
import com.playx.player.model.ScreenOrientationMode
import com.playx.player.player.GestureEngine
import com.playx.player.player.SwipeDirection
import com.playx.player.player.TapZone
import com.playx.player.player.VerticalTarget
import com.playx.player.player.VideoOrientation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GestureEngineTest {

    @Test
    fun `direction gating ignores diagonal drags and classifies cardinal sectors`() {
        assertEquals(SwipeDirection.NONE, GestureEngine.classifyDirection(5f, 5f, 20f))
        assertEquals(SwipeDirection.NONE, GestureEngine.classifyDirection(40f, 40f, 20f)) // 45 deg diagonal
        assertEquals(SwipeDirection.RIGHT, GestureEngine.classifyDirection(60f, 5f, 20f))
        assertEquals(SwipeDirection.LEFT, GestureEngine.classifyDirection(-60f, -4f, 20f))
        assertEquals(SwipeDirection.DOWN, GestureEngine.classifyDirection(2f, 60f, 20f))
        assertEquals(SwipeDirection.UP, GestureEngine.classifyDirection(-3f, -60f, 20f))
    }

    @Test
    fun `brightness curve uses gamma 1_8 monotonically`() {
        val low = GestureEngine.brightnessFromNormalized(0.25f)
        val mid = GestureEngine.brightnessFromNormalized(0.50f)
        val high = GestureEngine.brightnessFromNormalized(1.0f)
        assertTrue(low < mid && mid < high)
        assertEquals(1.0f, high, 0.001f)
        // With gamma 1.8, 0.5^1.8 is ~0.287 (darker than linear 0.5)
        assertTrue(mid < 0.35f)
    }

    @Test
    fun `two finger speed clamps to 0_25x to 4_0x`() {
        assertEquals(0.25f, GestureEngine.computeTwoFingerSpeed(1.0f, -5000f, 2.5f), 0.001f)
        assertEquals(4.0f, GestureEngine.computeTwoFingerSpeed(1.0f, 5000f, 2.5f), 0.001f)
    }

    @Test
    fun `double tap zone splits thirds when both play-pause and seek are enabled`() {
        val both = GestureFlags.DOUBLE_TAP_PLAY_PAUSE or GestureFlags.DOUBLE_TAP_FF_RW
        assertEquals(TapZone.REWIND, GestureEngine.classifyDoubleTapZone(both, 900f, 100f))
        assertEquals(TapZone.PLAY_PAUSE, GestureEngine.classifyDoubleTapZone(both, 900f, 450f))
        assertEquals(TapZone.FAST_FORWARD, GestureEngine.classifyDoubleTapZone(both, 900f, 800f))
    }

    @Test
    fun `vertical drag target assigns single active control across whole screen`() {
        assertEquals(
            VerticalTarget.VOLUME,
            GestureEngine.classifyVerticalTarget(100f, 1000f, GestureFlags.VOLUME)
        )
        assertEquals(
            VerticalTarget.BRIGHTNESS,
            GestureEngine.classifyVerticalTarget(900f, 1000f, GestureFlags.BRIGHTNESS)
        )
        val both = GestureFlags.BRIGHTNESS or GestureFlags.VOLUME
        assertEquals(VerticalTarget.BRIGHTNESS, GestureEngine.classifyVerticalTarget(200f, 1000f, both))
        assertEquals(VerticalTarget.VOLUME, GestureEngine.classifyVerticalTarget(800f, 1000f, both))
        assertNull(GestureEngine.classifyVerticalTarget(500f, 1000f, 0))
    }

    @Test
    fun `single tap only waits for double tap window when 0x1440 bits are set`() {
        assertFalse(GestureEngine.shouldWaitForDoubleTap(GestureFlags.SEEK or GestureFlags.VOLUME))
        assertTrue(GestureEngine.shouldWaitForDoubleTap(GestureFlags.DOUBLE_TAP_PLAY_PAUSE))
        assertTrue(GestureEngine.shouldWaitForDoubleTap(GestureFlags.DOUBLE_TAP_FF_RW))
        assertTrue(GestureEngine.shouldWaitForDoubleTap(GestureFlags.DOUBLE_TAP_ZOOM))
    }

    @Test
    fun `double tap zoom toggles between 1x and clamped 2x centered on tap`() {
        val zoomed = GestureEngine.computeDoubleTapZoomPan(
            tapX = 200f,
            tapY = 100f,
            widthPx = 1000f,
            heightPx = 500f,
            currentZoom = 1.0f,
            currentPanX = 0f,
            currentPanY = 0f
        )
        assertEquals(2.0f, zoomed.zoom, 0.001f)
        assertEquals(500f, zoomed.panX, 0.001f)
        assertEquals(250f, zoomed.panY, 0.001f)

        val reset = GestureEngine.computeDoubleTapZoomPan(
            tapX = 500f,
            tapY = 250f,
            widthPx = 1000f,
            heightPx = 500f,
            currentZoom = zoomed.zoom,
            currentPanX = zoomed.panX,
            currentPanY = zoomed.panY
        )
        assertEquals(1.0f, reset.zoom, 0.001f)
        assertEquals(0f, reset.panX, 0.001f)
        assertEquals(0f, reset.panY, 0.001f)
    }

    @Test
    fun `long press speed steps through l3f preset array and clamps at ends`() {
        assertEquals(2.5f, GestureEngine.stepLongPressSpeed(2.0f, +1), 0.001f)
        assertEquals(1.5f, GestureEngine.stepLongPressSpeed(2.0f, -1), 0.001f)
        assertEquals(0.25f, GestureEngine.stepLongPressSpeed(0.25f, -1), 0.001f)
        assertEquals(4.0f, GestureEngine.stepLongPressSpeed(4.0f, +1), 0.001f)
        assertEquals(2.0f, GestureEngine.longPressTargetSpeed(1.0f, 2.0f), 0.001f)
        assertEquals(2.5f, GestureEngine.longPressTargetSpeed(2.0f, 2.0f), 0.001f)
    }

    @Test
    fun `subtitle scroll threshold requires 0_6 cm horizontal drag and snaps zoom`() {
        val xdpi = 400f
        val threshold = xdpi * GestureEngine.SUBTITLE_SCROLL_INCHES
        assertEquals(0, GestureEngine.subtitleScrollStep(threshold * 0.5f, xdpi))
        assertEquals(-1, GestureEngine.subtitleScrollStep(threshold + 2f, xdpi))
        assertEquals(+1, GestureEngine.subtitleScrollStep(-(threshold + 2f), xdpi))
        assertEquals(1.0f, GestureEngine.clampZoom(1.002f), 0.0001f)
        assertEquals(16f, GestureEngine.clampSubtitleTextSizeSp(10f), 0.001f)
        assertEquals(60f, GestureEngine.clampSubtitleTextSizeSp(80f), 0.001f)
    }

    @Test
    fun `vertical drag delta scales calmly across portrait and landscape heights`() {
        val density = 3.0f
        // Portrait height (2400px = 800dp) -> 0.65 * 800dp = 520dp -> clamped to max 460dp
        val portraitDelta = GestureEngine.computeVerticalFloatDelta(230f * density, density, 2400f)
        assertEquals(0.5f, portraitDelta, 0.01f)

        // Landscape height (1080px = 360dp) -> 0.65 * 360dp = 234dp -> clamped to min 280dp
        val landscapeDelta = GestureEngine.computeVerticalFloatDelta(140f * density, density, 1080f)
        assertEquals(0.5f, landscapeDelta, 0.01f)
    }

    @Test
    fun `video orientation classification accounts for intrinsic and manual rotation`() {
        assertEquals(VideoOrientation.LANDSCAPE, GestureEngine.classifyVideoOrientation(1920, 1080))
        assertEquals(VideoOrientation.PORTRAIT, GestureEngine.classifyVideoOrientation(1080, 1920))
        assertEquals(VideoOrientation.SQUARE, GestureEngine.classifyVideoOrientation(1080, 1080))
        // 1920x1080 with 90 deg unapplied rotation displays as portrait
        assertEquals(
            VideoOrientation.PORTRAIT,
            GestureEngine.classifyVideoOrientation(1920, 1080, unappliedRotationDeg = 90)
        )
        // 1080x1920 rotated 90 deg manually becomes landscape
        assertEquals(
            VideoOrientation.LANDSCAPE,
            GestureEngine.classifyVideoOrientation(1080, 1920, manualRotationDeg = 90)
        )
    }

    @Test
    fun `smart screen orientation resolves to match video when auto mode is enabled`() {
        assertEquals(
            ScreenOrientationMode.LANDSCAPE,
            GestureEngine.resolveScreenOrientation(ScreenOrientationMode.AUTO, true, 1920, 1080)
        )
        assertEquals(
            ScreenOrientationMode.PORTRAIT,
            GestureEngine.resolveScreenOrientation(ScreenOrientationMode.AUTO, true, 1080, 1920)
        )
        assertEquals(
            ScreenOrientationMode.AUTO,
            GestureEngine.resolveScreenOrientation(ScreenOrientationMode.AUTO, false, 1920, 1080)
        )
        assertEquals(
            ScreenOrientationMode.PORTRAIT,
            GestureEngine.resolveScreenOrientation(ScreenOrientationMode.PORTRAIT, true, 1920, 1080)
        )
        // Manual 90 deg video rotation on a landscape video flips resolved screen orientation to portrait
        assertEquals(
            ScreenOrientationMode.PORTRAIT,
            GestureEngine.resolveScreenOrientation(ScreenOrientationMode.AUTO, true, 1920, 1080, manualRotationDeg = 90)
        )
    }

    @Test
    fun `rotated video bounds swap dimensions cleanly on quarter turns`() {
        val (w0, h0) = GestureEngine.computeRotatedVideoBounds(400f, 800f, 0, null)
        assertEquals(400f, w0, 0.01f)
        assertEquals(800f, h0, 0.01f)

        val (w90, h90) = GestureEngine.computeRotatedVideoBounds(400f, 800f, 90, null)
        assertEquals(800f, w90, 0.01f)
        assertEquals(400f, h90, 0.01f)

        // 16:9 inside rotated 800x400 available space -> fits 711.11 x 400
        val (w169, h169) = GestureEngine.computeRotatedVideoBounds(400f, 800f, 270, 16f / 9f)
        assertEquals(400f * (16f / 9f), w169, 0.1f)
        assertEquals(400f, h169, 0.01f)
    }
}
