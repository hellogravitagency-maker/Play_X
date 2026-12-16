@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.playx.player.ui.theme

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role

/**
 * ECHO Calm motion tokens: critically damped springs by default, velocity-aware,
 * interruptible, and honours [LocalReducedMotion].
 */
object EchoMotion {
    const val DurationPress = 90
    const val Fade = 160
    const val Crossfade = 220
    const val ReducedMotionFade = 180

    val PressEase = CubicBezierEasing(0.20f, 1.0f, 0.30f, 1.0f)

    val Snappy: SpringSpec<Float> = spring(dampingRatio = 1.0f, stiffness = 520f)
    val Smooth: SpringSpec<Float> = spring(dampingRatio = 1.0f, stiffness = 380f)
    val Gentle: SpringSpec<Float> = spring(dampingRatio = 1.0f, stiffness = 240f)
    val Momentum: SpringSpec<Float> = spring(dampingRatio = 0.80f, stiffness = 340f)
    val Sheet: SpringSpec<Float> = spring(dampingRatio = 0.84f, stiffness = 420f)
    val Pop: SpringSpec<Float> = spring(dampingRatio = 0.58f, stiffness = 520f)
    val Effects: SpringSpec<Float> = spring(dampingRatio = 1.0f, stiffness = 600f)

    fun <T> snappy(): SpringSpec<T> = spring(dampingRatio = 1.0f, stiffness = 520f)
    fun <T> smooth(): SpringSpec<T> = spring(dampingRatio = 1.0f, stiffness = 380f)
    fun <T> gentle(): SpringSpec<T> = spring(dampingRatio = 1.0f, stiffness = 240f)
    fun <T> effectsFast(): SpringSpec<T> = spring(dampingRatio = 1.0f, stiffness = 600f)
}

val LocalReducedMotion = compositionLocalOf { false }

@Composable
fun Modifier.echoPressScale(
    interactionSource: MutableInteractionSource,
    pressedScale: Float = 0.97f,
    enabled: Boolean = true
): Modifier {
    val reduced = LocalReducedMotion.current
    val isPressed by interactionSource.collectIsPressedAsState()
    val down = isPressed && enabled
    val scale by animateFloatAsState(
        targetValue = if (down && !reduced) pressedScale else 1f,
        animationSpec = if (reduced) snap() else if (down) tween(EchoMotion.DurationPress, easing = EchoMotion.PressEase) else EchoMotion.Snappy,
        label = "echo_press_scale"
    )
    val alpha by animateFloatAsState(
        targetValue = if (down && reduced) 0.72f else 1f,
        animationSpec = if (reduced) snap() else tween(if (down) EchoMotion.DurationPress else EchoMotion.Fade),
        label = "echo_press_alpha"
    )
    return this.graphicsLayer {
        scaleX = scale
        scaleY = scale
        this.alpha = alpha
    }
}

fun Modifier.echoPress(
    enabled: Boolean = true,
    pressedScale: Float = 0.97f,
    haptic: EchoHapticType? = null,
    role: Role? = Role.Button,
    onClickLabel: String? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit
): Modifier = composed {
    val haptics = rememberEchoHaptics()
    val latestOnClick by rememberUpdatedState(onClick)
    val latestOnLong by rememberUpdatedState(onLongClick)
    val interactionSource = remember { MutableInteractionSource() }
    this
        .echoPressScale(interactionSource, pressedScale, enabled)
        .combinedClickable(
            interactionSource = interactionSource,
            indication = null,
            enabled = enabled,
            role = role,
            onClickLabel = onClickLabel,
            onLongClick = if (onLongClick != null) {
                {
                    haptics.perform(EchoHapticType.Confirm)
                    latestOnLong?.invoke()
                }
            } else null,
            onClick = {
                if (haptic != null) haptics.perform(haptic)
                latestOnClick()
            }
        )
}

fun Modifier.echoRowPress(
    enabled: Boolean = true,
    haptic: EchoHapticType? = null,
    role: Role? = Role.Button,
    onClickLabel: String? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit
): Modifier = composed {
    val haptics = rememberEchoHaptics()
    val colors = Echo.colors
    val latestOnClick by rememberUpdatedState(onClick)
    val latestOnLong by rememberUpdatedState(onLongClick)
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val highlight by animateFloatAsState(
        targetValue = if (isPressed && enabled) 1f else 0f,
        animationSpec = if (isPressed) tween(60) else tween(EchoMotion.Fade),
        label = "echo_row_press"
    )
    val pressedColor = colors.fillPressed
    this
        .drawBehind { if (highlight > 0f) drawRect(pressedColor, alpha = highlight) }
        .combinedClickable(
            interactionSource = interactionSource,
            indication = null,
            enabled = enabled,
            role = role,
            onClickLabel = onClickLabel,
            onLongClick = if (onLongClick != null) {
                {
                    haptics.perform(EchoHapticType.Confirm)
                    latestOnLong?.invoke()
                }
            } else null,
            onClick = {
                if (haptic != null) haptics.perform(haptic)
                latestOnClick()
            }
        )
}

enum class EchoHapticType {
    Selection,
    Light,
    Confirm,
    Reject,
    ToggleOn,
    ToggleOff
}

val LocalEchoHapticsEnabled = compositionLocalOf { true }

object EchoHaptics {
    fun perform(view: View, type: EchoHapticType) {
        val constant = constantFor(type) ?: return
        runCatching { view.performHapticFeedback(constant) }
    }

    private fun constantFor(type: EchoHapticType): Int? {
        val sdk = Build.VERSION.SDK_INT
        return when (type) {
            EchoHapticType.Selection -> if (sdk >= 34) HapticFeedbackConstants.SEGMENT_FREQUENT_TICK else HapticFeedbackConstants.CLOCK_TICK
            EchoHapticType.Light -> HapticFeedbackConstants.VIRTUAL_KEY
            EchoHapticType.Confirm -> if (sdk >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.LONG_PRESS
            EchoHapticType.Reject -> if (sdk >= 30) HapticFeedbackConstants.REJECT else null
            EchoHapticType.ToggleOn -> if (sdk >= 34) HapticFeedbackConstants.TOGGLE_ON else HapticFeedbackConstants.CLOCK_TICK
            EchoHapticType.ToggleOff -> if (sdk >= 34) HapticFeedbackConstants.TOGGLE_OFF else HapticFeedbackConstants.CLOCK_TICK
        }
    }
}

@Stable
class EchoHapticController internal constructor(
    private val view: View,
    private val enabled: Boolean
) {
    fun perform(type: EchoHapticType) {
        if (enabled) EchoHaptics.perform(view, type)
    }
}

@Composable
fun rememberEchoHaptics(): EchoHapticController {
    val view = LocalView.current
    val enabled = LocalEchoHapticsEnabled.current
    return remember(view, enabled) { EchoHapticController(view, enabled) }
}
