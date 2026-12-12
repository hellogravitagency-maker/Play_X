package com.playx.player.player

import com.playx.player.model.GestureFlags
import com.playx.player.model.ScreenOrientationMode
import kotlin.math.atan2
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class SwipeDirection {
    NONE, UP, DOWN, LEFT, RIGHT
}

enum class TapZone {
    NONE,
    REWIND,
    FAST_FORWARD,
    PLAY_PAUSE
}

enum class VerticalTarget {
    BRIGHTNESS,
    VOLUME
}

enum class VideoOrientation {
    LANDSCAPE,
    PORTRAIT,
    SQUARE
}

data class ZoomPanState(
    val zoom: Float,
    val panX: Float,
    val panY: Float
)

/**
 * Pure gesture math matching MX Player's reverse-engineered constants (`ActivityScreen.P5/r5`,
 * `BrightnessBar.i`, `hd6.a`, `yhi.b`, `l3f`, `lhh.a`, `SubView.<clinit>`).
 */
object GestureEngine {
    const val MIN_SPEED = 0.25f
    const val MAX_SPEED = 4.0f
    const val SPEED_STEP = 0.05f
    const val BRIGHTNESS_GAMMA = 1.8
    const val VERTICAL_RANGE_DP = 360.0f
    const val VERTICAL_MIN_RANGE_DP = 280.0f
    const val VERTICAL_MAX_RANGE_DP = 460.0f
    const val DOUBLE_TAP_WINDOW_MS = 300L
    const val DOUBLE_TAP_WAIT_BITS = 0x1440 // 64 | 1024 | 4096 (ActivityScreen.P5 +0x0902)
    const val LONG_PRESS_HOLD_DELAY_MS = 350L
    const val TAP_SEEK_RESET_MS = 1000L
    const val ZOOM_MIN = 0.5f
    const val ZOOM_MAX = 4.0f
    const val DOUBLE_TAP_ZOOM_FACTOR = 2.0f
    const val SUBTITLE_SCROLL_INCHES = 0.23622f // 0.6 cm (SubView.<clinit>)
    const val SUBTITLE_MIN_SP = 16f
    const val SUBTITLE_MAX_SP = 60f
    const val SUBTITLE_SCALE_MIN = 0.5f
    const val SUBTITLE_SCALE_MAX = 5.5f

    /** Speed presets stepped during horizontal drag while long-pressing (`l3f.<init>`). */
    val LONG_PRESS_SPEED_STEPS = floatArrayOf(0.25f, 0.5f, 1.0f, 1.5f, 2.0f, 2.5f, 3.0f, 4.0f)

    /**
     * Exact sector-gated direction classifier from `ActivityScreen.r5`:
     * Ignores diagonal drags (`30°..60°` and `120°..150°`) to avoid accidental mode switches.
     */
    fun classifyDirection(dx: Float, dy: Float, touchSlopPx: Float): SwipeDirection {
        if (dx == 0f && dy == 0f) return SwipeDirection.NONE
        val dist = sqrt((dx * dx + dy * dy).toDouble())
        if (dist < touchSlopPx) return SwipeDirection.NONE

        val angle = atan2(dy.toDouble(), dx.toDouble())
        return when {
            angle > 2.6179938779914944 || angle < -2.6179938779914944 -> SwipeDirection.LEFT
            angle > -0.5235987755982988 && angle < 0.5235987755982988 -> SwipeDirection.RIGHT
            angle > 1.0471975511965976 && angle < 2.0943951023931953 -> SwipeDirection.DOWN
            angle > -2.0943951023931953 && angle < -1.0471975511965976 -> SwipeDirection.UP
            else -> SwipeDirection.NONE
        }
    }

    /**
     * Horizontal scrub seek delta (`ActivityScreen.P5`, `b3 == 1`):
     * Default `dragSeekSpeedSecPerCm = 10.0f` yields 10 seconds per cm of finger travel.
     */
    fun computeHorizontalSeekDeltaMs(
        dxPx: Float,
        xdpi: Float,
        dragSeekSpeedSecPerCm: Float
    ): Long {
        val safeXdpi = if (xdpi > 10f) xdpi else 400f
        val meters = dxPx / (safeXdpi * 39.3701)
        val msPerMeter = dragSeekSpeedSecPerCm * 100_000.0
        return (meters * msPerMeter).toLong()
    }

    /**
     * Vertical drag delta (`0..1` per full range):
     * Scales across ~65% of the player height (clamped to `[280dp, 460dp]`) so both
     * portrait and landscape vertical drags feel calm, linear, and precise.
     */
    fun computeVerticalFloatDelta(
        dyUpPx: Float,
        density: Float,
        containerHeightPx: Float = 0f
    ): Float {
        val safeDensity = if (density > 0.1f) density else 2.75f
        val rangePx = if (containerHeightPx > 1f) {
            (containerHeightPx * 0.65f).coerceIn(
                VERTICAL_MIN_RANGE_DP * safeDensity,
                VERTICAL_MAX_RANGE_DP * safeDensity
            )
        } else {
            VERTICAL_RANGE_DP * safeDensity
        }
        return dyUpPx / rangePx
    }

    /**
     * Power-law brightness curve from `BrightnessBar.i`:
     * Maps linear normalized slider `0..1` to perceptual screen brightness with exponent `1.8`
     * and `Apps.f()` fallback floor `0.05`.
     */
    fun brightnessFromNormalized(normalized: Float, minBrightness: Float = 0.05f): Float {
        val n = normalized.coerceIn(0f, 1f).toDouble()
        val minB = minBrightness.coerceIn(0.01f, 0.2f).toDouble()
        return (minB + (1.0 - minB) * n.pow(BRIGHTNESS_GAMMA)).toFloat().coerceIn(minB.toFloat(), 1.0f)
    }

    fun normalizedFromBrightness(brightness: Float, minBrightness: Float = 0.05f): Float {
        val minB = minBrightness.coerceIn(0.01f, 0.2f).toDouble()
        val b = brightness.toDouble().coerceIn(minB, 1.0)
        val ratio = ((b - minB) / (1.0 - minB)).coerceIn(0.0, 1.0)
        return ratio.pow(1.0 / BRIGHTNESS_GAMMA).toFloat()
    }

    /**
     * Two-finger vertical drag speed formula (`ActivityScreen.P5` `b3 == 3` & `yhi.b`):
     * Changes speed in `0.05x` steps clamped to `[0.25x, 4.0x]`.
     */
    fun computeTwoFingerSpeed(startSpeed: Float, dyUpPx: Float, density: Float): Float {
        val safeDensity = if (density > 0.1f) density else 2.75f
        val steps = ((dyUpPx / safeDensity) * 0.004f * 30.0f).toInt()
        val raw = startSpeed + steps * SPEED_STEP
        val quantized = (raw / SPEED_STEP).roundToInt() * SPEED_STEP
        return quantized.coerceIn(MIN_SPEED, MAX_SPEED)
    }

    /**
     * Zone-aware double-tap classifier matching `hd6.a(gestureFlags, width, x)`.
     */
    fun classifyDoubleTapZone(gestureFlags: Int, widthPx: Float, xPx: Float): TapZone {
        val playPauseEnabled = (gestureFlags and GestureFlags.DOUBLE_TAP_PLAY_PAUSE) != 0
        val ffRwEnabled = (gestureFlags and GestureFlags.DOUBLE_TAP_FF_RW) != 0
        return when {
            playPauseEnabled && !ffRwEnabled -> TapZone.PLAY_PAUSE
            !playPauseEnabled && ffRwEnabled -> if (xPx < widthPx / 2f) TapZone.REWIND else TapZone.FAST_FORWARD
            playPauseEnabled && ffRwEnabled -> {
                val third = widthPx / 3f
                when {
                    xPx < third -> TapZone.REWIND
                    xPx > third * 2f -> TapZone.FAST_FORWARD
                    else -> TapZone.PLAY_PAUSE
                }
            }
            else -> TapZone.NONE
        }
    }

    /**
     * Vertical drag target (`ActivityScreen.P5 +0x057e`):
     * When both Brightness and Volume are enabled, left half = Brightness, right half = Volume.
     * When only one is enabled, that control takes the whole screen.
     */
    fun classifyVerticalTarget(xPx: Float, widthPx: Float, gestureFlags: Int): VerticalTarget? {
        val bri = (gestureFlags and GestureFlags.BRIGHTNESS) != 0
        val vol = (gestureFlags and GestureFlags.VOLUME) != 0
        return when {
            bri && vol -> if (xPx < widthPx / 2f) VerticalTarget.BRIGHTNESS else VerticalTarget.VOLUME
            bri -> VerticalTarget.BRIGHTNESS
            vol -> VerticalTarget.VOLUME
            else -> null
        }
    }

    /**
     * Returns true if any double-tap gesture bit (`0x1440`) is enabled, meaning a single tap
     * waits `DOUBLE_TAP_WINDOW_MS` before toggling controls (`ActivityScreen.P5 +0x0902`).
     */
    fun shouldWaitForDoubleTap(gestureFlags: Int): Boolean =
        (gestureFlags and DOUBLE_TAP_WAIT_BITS) != 0

    /**
     * `lhh.a`: clamps zoom to `0.5..4.0` and snaps to `1.0` within `0.995..1.005`.
     */
    fun clampZoom(z: Float): Float = when {
        z < ZOOM_MIN -> ZOOM_MIN
        z > ZOOM_MAX -> ZOOM_MAX
        z in 0.995f..1.005f -> 1.0f
        else -> z
    }

    /**
     * Double-tap zoom (`ActivityScreen.P5 +0x0915..0x09b1`):
     * Resets to `1.0x` if already zoomed/panned, otherwise zooms `2.0x` centered on the tap point,
     * clamping pan offsets so edges stay within screen bounds.
     */
    fun computeDoubleTapZoomPan(
        tapX: Float,
        tapY: Float,
        widthPx: Float,
        heightPx: Float,
        currentZoom: Float,
        currentPanX: Float,
        currentPanY: Float
    ): ZoomPanState {
        if (kotlin.math.abs(currentZoom - 1.0f) > 1e-3f ||
            kotlin.math.abs(currentPanX) > 1e-2f ||
            kotlin.math.abs(currentPanY) > 1e-2f
        ) {
            return ZoomPanState(1.0f, 0f, 0f)
        }
        val z = DOUBLE_TAP_ZOOM_FACTOR
        val boundX = ((widthPx * z - widthPx) / 2f).coerceAtLeast(0f)
        val boundY = ((heightPx * z - heightPx) / 2f).coerceAtLeast(0f)
        val offX = ((widthPx / 2f) - tapX) * z
        val offY = ((heightPx / 2f) - tapY) * z
        return ZoomPanState(
            zoom = z,
            panX = offX.coerceIn(-boundX, boundX),
            panY = offY.coerceIn(-boundY, boundY)
        )
    }

    /**
     * Long-press horizontal speed step (`l3f.b` / `l3f.e`):
     * Moves one index left (`delta < 0`) or right (`delta > 0`) in `LONG_PRESS_SPEED_STEPS`.
     */
    fun stepLongPressSpeed(currentSpeed: Float, delta: Int): Float {
        if (delta == 0) return currentSpeed
        var bestIdx = 0
        var bestDist = Float.MAX_VALUE
        LONG_PRESS_SPEED_STEPS.forEachIndexed { idx, v ->
            val d = kotlin.math.abs(v - currentSpeed)
            if (d < bestDist) {
                bestDist = d
                bestIdx = idx
            }
        }
        val nextIdx = (bestIdx + delta.coerceIn(-1, 1)).coerceIn(0, LONG_PRESS_SPEED_STEPS.lastIndex)
        return LONG_PRESS_SPEED_STEPS[nextIdx]
    }

    /**
     * Target speed when MX press-and-hold activates: jumps to [configuredFast] (default 2.0x),
     * or steps up to the next higher preset if already playing at or above [configuredFast].
     */
    fun longPressTargetSpeed(currentSpeed: Float, configuredFast: Float): Float {
        val base = configuredFast.coerceIn(1.25f, MAX_SPEED)
        return if (currentSpeed < base - 0.05f) {
            base
        } else {
            stepLongPressSpeed(currentSpeed, 1)
        }
    }

    /**
     * Subtitle horizontal swipe threshold (`SubView.<clinit>`: `xdpi * 0.23622` = 0.6 cm).
     * Returns `-1` for previous cue (swipe right), `+1` for next cue (swipe left), `0` if below threshold.
     */
    fun subtitleScrollStep(dxPx: Float, xdpi: Float): Int {
        val safeXdpi = if (xdpi > 10f) xdpi else 400f
        val threshold = safeXdpi * SUBTITLE_SCROLL_INCHES
        return when {
            dxPx >= threshold -> -1
            dxPx <= -threshold -> 1
            else -> 0
        }
    }

    fun clampSubtitleTextSizeSp(sp: Float): Float = sp.coerceIn(SUBTITLE_MIN_SP, SUBTITLE_MAX_SP)

    fun clampSubtitleScale(scale: Float): Float = when {
        scale < SUBTITLE_SCALE_MIN -> SUBTITLE_SCALE_MIN
        scale > SUBTITLE_SCALE_MAX -> SUBTITLE_SCALE_MAX
        scale in 0.995f..1.005f -> 1.0f
        else -> scale
    }

    /**
     * Classifies a video's display orientation after accounting for intrinsic metadata
     * rotation and any manual user rotation.
     */
    fun classifyVideoOrientation(
        width: Int,
        height: Int,
        unappliedRotationDeg: Int = 0,
        manualRotationDeg: Int = 0
    ): VideoOrientation {
        if (width <= 0 || height <= 0) return VideoOrientation.SQUARE
        val totalDeg = ((unappliedRotationDeg + manualRotationDeg) % 360 + 360) % 360
        val (dispW, dispH) = if (totalDeg % 180 == 90) height to width else width to height
        return when {
            dispW > dispH * 1.05f -> VideoOrientation.LANDSCAPE
            dispH > dispW * 1.05f -> VideoOrientation.PORTRAIT
            else -> VideoOrientation.SQUARE
        }
    }

    /**
     * Resolves the effective screen orientation when [ScreenOrientationMode.AUTO] is active
     * and video-matched auto-rotation is enabled.
     */
    fun resolveScreenOrientation(
        mode: ScreenOrientationMode,
        autoRotateToVideo: Boolean,
        videoWidth: Int,
        videoHeight: Int,
        unappliedRotationDeg: Int = 0,
        manualRotationDeg: Int = 0
    ): ScreenOrientationMode {
        if (mode != ScreenOrientationMode.AUTO) return mode
        if (!autoRotateToVideo || videoWidth <= 0 || videoHeight <= 0) return ScreenOrientationMode.AUTO
        return when (classifyVideoOrientation(videoWidth, videoHeight, unappliedRotationDeg, manualRotationDeg)) {
            VideoOrientation.LANDSCAPE -> ScreenOrientationMode.LANDSCAPE
            VideoOrientation.PORTRAIT -> ScreenOrientationMode.PORTRAIT
            VideoOrientation.SQUARE -> ScreenOrientationMode.AUTO
        }
    }

    /**
     * Computes pre-rotation `(width, height)` for the video surface box so that a 90° or 270°
     * rotated frame fits cleanly inside `(containerW, containerH)` without clipping or overflow.
     */
    fun computeRotatedVideoBounds(
        containerW: Float,
        containerH: Float,
        rotationDeg: Int,
        targetAspectRatio: Float?
    ): Pair<Float, Float> {
        val safeW = containerW.coerceAtLeast(1f)
        val safeH = containerH.coerceAtLeast(1f)
        val normDeg = ((rotationDeg % 360) + 360) % 360
        val quarterTurn = (normDeg % 180) != 0
        val availW = if (quarterTurn) safeH else safeW
        val availH = if (quarterTurn) safeW else safeH
        if (targetAspectRatio == null || targetAspectRatio <= 0f) {
            return availW to availH
        }
        val availRatio = availW / availH
        return if (availRatio > targetAspectRatio) {
            (availH * targetAspectRatio) to availH
        } else {
            availW to (availW / targetAspectRatio)
        }
    }
}
