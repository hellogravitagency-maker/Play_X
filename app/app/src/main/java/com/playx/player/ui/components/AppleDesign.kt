package com.playx.player.ui.components

import android.content.Context
import android.net.Uri
import android.provider.Settings
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import com.playx.player.R
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.playx.player.ui.theme.GravitAccent
import com.playx.player.ui.theme.GravitBorder
import com.playx.player.ui.theme.GravitBorderSubtle
import com.playx.player.ui.theme.GravitElevated
import com.playx.player.ui.theme.GravitElevatedHigh
import com.playx.player.ui.theme.GravitGlass
import com.playx.player.ui.theme.GravitGlassOpaque
import com.playx.player.ui.theme.GravitIsDark
import com.playx.player.ui.theme.GravitPillFill
import com.playx.player.ui.theme.GravitPillText
import com.playx.player.ui.theme.GravitProfileColors
import com.playx.player.ui.theme.GravitRadius
import com.playx.player.ui.theme.GravitSpecularRim
import com.playx.player.ui.theme.GravitTrackNeutral
import com.playx.player.ui.theme.GravitTextMuted
import com.playx.player.ui.theme.GravitTextPrimary
import com.playx.player.ui.theme.GravitTextSecondary
import com.playx.player.ui.theme.GravitTitanium
import com.playx.player.ui.theme.GravitVoid
import com.playx.player.ui.theme.LocalGravitColors
import com.playx.player.ui.theme.LocalReduceMotionOverride
import com.playx.player.model.ProfileAvatarStyle
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * PlayX Pro — GRAVIT × Apple Motion & Material Primitives
 *
 * Motion tiers:
 * - Micro (100-160ms): snappy critically damped spring (`microSpring`)
 * - Standard (180-260ms): critically damped UI spring (`uiSpring`)
 * - Sheet (280-380ms): smooth momentum spring (`sheetSpring`)
 * - Major (300-450ms): decisive editorial reveal spring (`majorSpring`)
 */
object GravitMotion {
    val TabularStyle = TextStyle(fontFeatureSettings = "tnum")

    /** 100-160ms equivalent crisp micro spring */
    fun <T> microSpring() = spring<T>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = 780f
    )

    /** 180-260ms standard transition spring */
    fun <T> uiSpring() = spring<T>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMedium
    )

    /** 280-380ms sheet/drawer momentum spring */
    fun <T> sheetSpring() = spring<T>(
        dampingRatio = 0.88f,
        stiffness = Spring.StiffnessMediumLow
    )

    /** 300-450ms major view transition spring */
    fun <T> majorSpring() = spring<T>(
        dampingRatio = 0.92f,
        stiffness = 320f
    )

    fun <T> snappySpring() = microSpring<T>()

    fun <T> momentumSpring() = sheetSpring<T>()

    fun <T> adaptiveSpring(reduceMotion: Boolean) =
        if (reduceMotion) snap<T>() else uiSpring<T>()

    fun rubberband(overshoot: Float, dimension: Float, constant: Float = 0.55f): Float {
        if (dimension <= 1f) return 0f
        return (overshoot * dimension * constant) / (dimension + constant * abs(overshoot))
    }
}

typealias AppleMotion = GravitMotion

private object SystemReduceMotionCache {
    @Volatile
    private var cached: Boolean? = null

    fun get(context: Context): Boolean {
        cached?.let { return it }
        val value = runCatching {
            val scale = Settings.Global.getFloat(
                context.applicationContext.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            )
            scale <= 0.01f
        }.getOrDefault(false)
        cached = value
        return value
    }

    fun refresh(context: Context): Boolean {
        cached = null
        return get(context)
    }
}

@Composable
fun rememberReduceMotion(): Boolean {
    val override = LocalReduceMotionOverride.current
    if (override) return true
    val context = LocalContext.current
    return remember(context) {
        SystemReduceMotionCache.get(context)
    }
}

/**
 * Instant pointer-down tactile compression (`0.97f` default matching GRAVIT `.tap`),
 * with optional haptic feedback on commit.
 */
fun Modifier.gravitPressScale(
    pressedScale: Float = 0.97f,
    enableHaptic: Boolean = false,
    onClick: () -> Unit
): Modifier = composed {
    val reduceMotion = rememberReduceMotion()
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val latestOnClick by rememberUpdatedState(onClick)
    val latestHaptic by rememberUpdatedState(enableHaptic)
    val latestReduceMotion by rememberUpdatedState(reduceMotion)
    val pressProgress = remember { Animatable(0f) }

    this
        .graphicsLayer {
            val p = pressProgress.value
            if (p > 0.001f) {
                val s = 1f - (1f - pressedScale) * p
                scaleX = s
                scaleY = s
                alpha = 1f - 0.12f * p
            }
        }
        .pointerInput(pressedScale) {
            detectTapGestures(
                onPress = {
                    if (latestReduceMotion) {
                        pressProgress.snapTo(1f)
                    } else {
                        scope.launch { pressProgress.animateTo(1f, GravitMotion.microSpring()) }
                    }
                    val released = tryAwaitRelease()
                    if (latestReduceMotion) {
                        pressProgress.snapTo(0f)
                    } else {
                        scope.launch { pressProgress.animateTo(0f, GravitMotion.microSpring()) }
                    }
                    if (released) {
                        if (latestHaptic) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        latestOnClick()
                    }
                }
            )
        }
}

fun Modifier.applePressScale(
    pressedScale: Float = 0.96f,
    enableHaptic: Boolean = false,
    onClick: () -> Unit
): Modifier = gravitPressScale(pressedScale, enableHaptic, onClick)

/**
 * Clean monochrome container matching Windows `ui_kit.rs` surface/glass frames.
 */
@Composable
fun GravitGlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(GravitRadius.lg),
    fillColor: Color = GravitGlass,
    borderColor: Color = GravitBorder,
    opaqueFallback: Boolean = false,
    content: @Composable BoxScope.() -> Unit
) {
    val effectiveFill = if (opaqueFallback) GravitGlassOpaque else fillColor
    Box(
        modifier = modifier
            .clip(shape)
            .background(effectiveFill)
            .then(
                if (borderColor.alpha > 0.005f) {
                    Modifier.border(width = 0.85.dp, color = borderColor, shape = shape)
                } else {
                    Modifier
                }
            ),
        content = content
    )
}

@Composable
fun AppleGlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(22.dp),
    fillColor: Color = GravitGlass,
    content: @Composable BoxScope.() -> Unit
) = GravitGlassSurface(modifier = modifier, shape = shape, fillColor = fillColor, content = content)

/**
 * Flat Apple White & Black monochrome backdrop with zero gradients (matches Windows `paint_backdrop`).
 */
@Composable
fun GravitMeshBackground(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(GravitVoid)
    )
}

@Composable
fun gravitSheetCardFill(): Color = if (GravitIsDark) Color(0xFF161619) else GravitVoid

/**
 * Clean flat tonal surface matching Apple / minimal mobile UI restraint.
 */
@Composable
fun GravitBentoCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 18.dp,
    fillColor: Color = GravitTitanium,
    borderColor: Color = Color.Transparent,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(cornerRadius)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(fillColor)
            .then(
                if (borderColor.alpha > 0.005f) {
                    Modifier.border(0.75.dp, borderColor, shape)
                } else {
                    Modifier
                }
            ),
        content = content
    )
}

@Composable
fun AppleGroupedCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 18.dp,
    content: @Composable ColumnScope.() -> Unit
) = GravitBentoCard(modifier = modifier, cornerRadius = cornerRadius, content = content)

/**
 * Signature GRAVIT Two-Tone Editorial Heading (line 1 primary, line 2 secondary slate).
 */
@Composable
fun GravitTwoToneTitle(
    primary: String,
    secondary: String,
    fontSize: TextUnit = 30.sp,
    lineHeight: TextUnit = 34.sp,
    modifier: Modifier = Modifier
) {
    Text(
        text = buildAnnotatedString {
            withStyle(SpanStyle(color = GravitTextPrimary, fontWeight = FontWeight.SemiBold)) {
                append(primary)
            }
            if (secondary.isNotBlank()) {
                append("\n")
                withStyle(SpanStyle(color = GravitTextSecondary, fontWeight = FontWeight.SemiBold)) {
                    append(secondary)
                }
            }
        },
        fontSize = fontSize,
        lineHeight = lineHeight,
        letterSpacing = (-0.75).sp,
        modifier = modifier
    )
}

/**
 * Monochrome Apple Pill Button (Primary solid contrast ink / Secondary frosted glass).
 */
@Composable
fun GravitPillButton(
    text: String,
    icon: ImageVector? = null,
    primary: Boolean = true,
    accentDot: Boolean = false,
    accentColor: Color = GravitPillFill,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val bg = if (primary) GravitPillFill else GravitElevated
    val fg = if (primary) GravitPillText else GravitTextPrimary
    val _unusedAccent = accentColor

    Row(
        modifier = modifier
            .height(42.dp)
            .clip(CircleShape)
            .background(bg)
            .gravitPressScale(pressedScale = 0.97f, enableHaptic = true, onClick = onClick)
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        if (accentDot) {
            Box(
                modifier = Modifier
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(fg.copy(alpha = 0.78f))
            )
            Spacer(Modifier.width(8.dp))
        }
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(17.dp)
            )
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text = text,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.2).sp,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Floating Segmented Switcher with spring-gliding frosted glass thumb and optional icons.
 */
@Composable
fun GravitSegmentedPill(
    tabs: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    icons: List<ImageVector>? = null
) {
    val reduceMotion = rememberReduceMotion()
    val trackBg = if (GravitIsDark) GravitTitanium else GravitElevated
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(38.dp)
            .clip(CircleShape)
            .background(trackBg)
            .padding(3.dp)
    ) {
        val tabWidth = maxWidth / tabs.size.coerceAtLeast(1)
        val indicatorOffset by animateDpAsState(
            targetValue = tabWidth * selectedIndex,
            animationSpec = GravitMotion.adaptiveSpring(reduceMotion),
            label = "gravitSegmentIndicator"
        )
        Box(
            modifier = Modifier
                .offset { IntOffset(indicatorOffset.roundToPx(), 0) }
                .width(tabWidth)
                .fillMaxHeight()
                .then(
                    if (!GravitIsDark) Modifier.shadow(1.5.dp, CircleShape, ambientColor = Color(0x12000000), spotColor = Color(0x16000000)) else Modifier
                )
                .clip(CircleShape)
                .background(GravitElevatedHigh)
        )
        Row(modifier = Modifier.fillMaxSize()) {
            tabs.forEachIndexed { idx, label ->
                val selected = idx == selectedIndex
                val tabIcon = icons?.getOrNull(idx)
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .clickable { onSelect(idx) },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    if (tabIcon != null) {
                        Icon(
                            imageVector = tabIcon,
                            contentDescription = null,
                            tint = if (selected) GravitTextPrimary else GravitTextSecondary,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(5.dp))
                    }
                    Text(
                        text = label,
                        fontSize = 13.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        letterSpacing = (-0.15).sp,
                        color = if (selected) GravitTextPrimary else GravitTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
fun GravitSkeletonRow(modifier: Modifier = Modifier) {
    GravitBentoCard(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(92.dp)
                    .height(54.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(GravitElevated)
            )
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.7f)
                        .height(14.dp)
                        .clip(CircleShape)
                        .background(GravitElevated)
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.45f)
                        .height(10.dp)
                        .clip(CircleShape)
                        .background(GravitElevated.copy(alpha = 0.65f))
                )
            }
        }
    }
}

@Composable
fun AppleSheetDragHandle(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 12.dp, bottom = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .width(40.dp)
                .height(4.dp)
                .clip(CircleShape)
                .background(GravitTextMuted.copy(alpha = 0.42f))
        )
    }
}

@Composable
fun GravitMonochromeSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    accentColor: Color = GravitPillFill
) {
    val palette = LocalGravitColors.current
    val reduceMotion = rememberReduceMotion()
    val knobOffset by animateDpAsState(
        targetValue = if (checked) 20.dp else 0.dp,
        animationSpec = GravitMotion.adaptiveSpring(reduceMotion),
        label = "monoSwitch"
    )
    val track = if (checked) palette.pillFill else palette.switchOffTrack
    val knob = if (checked) palette.switchKnobOn else palette.switchKnobOff
    val _unusedAccent = accentColor
    Box(
        modifier = modifier
            .width(46.dp)
            .height(26.dp)
            .clip(CircleShape)
            .background(track)
            .clickable { onCheckedChange(!checked) }
            .padding(3.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .offset { IntOffset(knobOffset.roundToPx(), 0) }
                .size(20.dp)
                .shadow(1.5.dp, CircleShape)
                .clip(CircleShape)
                .background(knob)
        )
    }
}

/**
 * Smooth Play/Pause icon transition with subtle scale spring.
 */
@Composable
fun AppleAnimatedPlayPauseIcon(
    isPlaying: Boolean,
    tint: Color,
    modifier: Modifier = Modifier
) {
    val reduceMotion = rememberReduceMotion()
    AnimatedContent(
        targetState = isPlaying,
        transitionSpec = {
            if (reduceMotion) {
                fadeIn(snap()) togetherWith fadeOut(snap())
            } else {
                (scaleIn(initialScale = 0.78f, animationSpec = GravitMotion.microSpring()) + fadeIn(GravitMotion.microSpring())) togetherWith
                    (scaleOut(targetScale = 0.78f, animationSpec = GravitMotion.microSpring()) + fadeOut(GravitMotion.microSpring()))
            }
        },
        label = "playPauseMorph"
    ) { playing ->
        Icon(
            imageVector = if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
            contentDescription = if (playing) "Pause" else "Play",
            tint = tint,
            modifier = modifier
        )
    }
}

/**
 * Displays a cached real video thumbnail with smooth fade-in, or a refined titanium placeholder.
 */
@Composable
fun AppleVideoThumbnail(
    uri: Uri,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(10.dp),
    showPlayIconOnEmpty: Boolean = true,
    showBorder: Boolean = true,
    iconSize: Dp = 20.dp,
    targetWidth: Int = 320,
    targetHeight: Int = 180
) {
    val context = LocalContext.current
    val initial = remember(uri, targetWidth, targetHeight) {
        ThumbnailCache.getMemory(uri, targetWidth, targetHeight)
    }
    var image by remember(uri, targetWidth, targetHeight) { mutableStateOf(initial) }
    val reduceMotion = rememberReduceMotion()
    val fadeAnim = remember(uri, targetWidth, targetHeight) {
        Animatable(if (initial != null || reduceMotion) 1f else 0f)
    }

    LaunchedEffect(uri, targetWidth, targetHeight) {
        if (image == null) {
            val loaded = ThumbnailCache.load(context, uri, targetWidth, targetHeight)
            if (loaded != null) {
                image = loaded
                if (reduceMotion) {
                    fadeAnim.snapTo(1f)
                } else {
                    fadeAnim.animateTo(1f, GravitMotion.uiSpring())
                }
            }
        }
    }

    Box(
        modifier = modifier
            .clip(shape)
            .background(GravitElevated)
            .then(if (showBorder) Modifier.border(0.6.dp, GravitBorderSubtle, shape) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        val bmp = image
        if (bmp != null) {
            Image(
                bitmap = bmp,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val a = fadeAnim.value
                        if (a < 0.999f) alpha = a
                    }
            )
        } else if (showPlayIconOnEmpty) {
            Icon(
                imageVector = Icons.Default.PlayArrow,
                contentDescription = null,
                tint = GravitTextMuted,
                modifier = Modifier.size(iconSize)
            )
        }
    }
}

/**
 * Monochrome Apple Continuous Capsule Slider.
 */
@Composable
fun GravitSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    modifier: Modifier = Modifier,
    activeStart: Color = GravitPillFill,
    activeEnd: Color = GravitPillFill
) {
    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(1e-5f)
    val clamped = value.coerceIn(valueRange.start, valueRange.endInclusive)
    val rawFraction = ((clamped - valueRange.start) / span).coerceIn(0f, 1f)
    val latestOnChange by rememberUpdatedState(onValueChange)
    val _unusedStart = activeStart
    val _unusedEnd = activeEnd

    fun mapX(xPx: Float, widthPx: Float): Float {
        val raw = ((xPx / widthPx.coerceAtLeast(1f)).coerceIn(0f, 1f) * span) + valueRange.start
        return if (steps > 0) {
            val totalSteps = (steps + 1).toFloat()
            val snappedFraction = (kotlin.math.round(((raw - valueRange.start) / span) * totalSteps) / totalSteps).coerceIn(0f, 1f)
            valueRange.start + snappedFraction * span
        } else {
            raw
        }
    }

    val isDark = GravitIsDark
    val activeColor = GravitAccent
    val inactiveColor = GravitTrackNeutral
    val thumbFill = Color.White
    val thumbStroke = if (isDark) Color(0x33FFFFFF) else Color(0x28000000)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(30.dp)
            .pointerInput(valueRange, steps) {
                detectTapGestures { offset ->
                    latestOnChange(mapX(offset.x, size.width.toFloat()))
                }
            }
            .pointerInput(valueRange, steps) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    latestOnChange(mapX(change.position.x, size.width.toFloat()))
                }
            },
        contentAlignment = Alignment.CenterStart
    ) {
        val thumbSize = 16.dp
        val travelWidth = (maxWidth - thumbSize).coerceAtLeast(1.dp)

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(CircleShape)
                .background(inactiveColor)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(rawFraction.coerceAtLeast(0.001f))
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(activeColor)
            )
        }

        Box(
            modifier = Modifier
                .offset(x = travelWidth * rawFraction)
                .size(thumbSize)
                .shadow(2.5.dp, CircleShape)
                .clip(CircleShape)
                .background(thumbFill)
                .border(0.75.dp, thumbStroke, CircleShape)
        )
    }
}

/**
 * Returns the sculpted Rounded icon in Dark Theme (or active states), and crisp Outlined icon in White Theme.
 */
@Composable
fun gravitThemedIcon(
    filled: ImageVector,
    outlined: ImageVector,
    forceFilled: Boolean = false
): ImageVector = if (GravitIsDark || forceFilled) filled else outlined

/**
 * Theme-matched glossy orb brand logo (matches Windows `paint_brand_badge`).
 */
@Composable
fun GravitBrandBadge(
    size: Dp = 36.dp,
    modifier: Modifier = Modifier
) {
    val logoRes = if (GravitIsDark) R.drawable.playx_logo_black else R.drawable.playx_logo_white
    Image(
        painter = painterResource(id = logoRes),
        contentDescription = "GX Player",
        contentScale = ContentScale.Fit,
        modifier = modifier
            .size(size)
            .clip(CircleShape)
    )
}

/**
 * Flat minimal tonal icon container (zero borders, gradients, or shadows).
 */
@Composable
fun GravitIconTile(
    icon: ImageVector,
    tint: Color,
    modifier: Modifier = Modifier,
    tileSize: Dp = 36.dp,
    cornerRadius: Dp = 10.dp,
    iconSize: Dp = 18.dp
) {
    val _unusedTint = tint
    val shape = RoundedCornerShape(cornerRadius)
    Box(
        modifier = modifier
            .size(tileSize)
            .clip(shape)
            .background(GravitElevated),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = GravitTextPrimary,
            modifier = Modifier.size(iconSize)
        )
    }
}

/**
 * Compact tinted pill badge for metadata (NEW, 4K, CC, Live, Boost, etc.).
 */
@Composable
fun GravitBadgePill(
    text: String,
    backgroundColor: Color,
    contentColor: Color,
    borderColor: Color = Color.Transparent,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(backgroundColor)
            .then(
                if (borderColor.alpha > 0.005f) Modifier.border(0.7.dp, borderColor, CircleShape) else Modifier
            )
            .padding(horizontal = 8.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = contentColor,
            maxLines = 1
        )
    }
}

fun profileAvatarIcon(style: ProfileAvatarStyle): ImageVector? = when (style) {
    ProfileAvatarStyle.INITIALS -> null
    ProfileAvatarStyle.CINEMA -> Icons.Default.Movie
    ProfileAvatarStyle.AUDIO -> Icons.Default.Headphones
    ProfileAvatarStyle.STAR -> Icons.Default.Star
    ProfileAvatarStyle.SPARK -> Icons.Default.AutoAwesome
    ProfileAvatarStyle.BOLT -> Icons.Default.Bolt
}

/**
 * Clean circular profile avatar rendering initials or a minimal icon in the user's chosen color.
 */
@Composable
fun GravitProfileAvatar(
    displayName: String,
    avatarStyle: ProfileAvatarStyle = ProfileAvatarStyle.INITIALS,
    colorArgb: Long = 0L,
    size: Dp = 44.dp,
    ringColor: Color? = null,
    modifier: Modifier = Modifier
) {
    val bgColor = if (colorArgb == 0L) GravitPillFill else Color(colorArgb)
    val fgColor = if (colorArgb == 0L) GravitPillText else GravitProfileColors.contrastInk(bgColor)
    val icon = profileAvatarIcon(avatarStyle)
    val initials = remember(displayName) { GravitProfileColors.initialsFor(displayName) }

    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(bgColor)
            .then(
                if (ringColor != null) {
                    Modifier.border(1.5.dp, ringColor, CircleShape)
                } else if (bgColor == GravitVoid || bgColor == Color(0xFF000000)) {
                    Modifier.border(1.dp, GravitBorder, CircleShape)
                } else {
                    Modifier
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = displayName,
                tint = fgColor,
                modifier = Modifier.size(size * 0.48f)
            )
        } else {
            Text(
                text = initials,
                fontSize = (size.value * (if (initials.length > 1) 0.36f else 0.42f)).sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.3).sp,
                color = fgColor,
                maxLines = 1
            )
        }
    }
}
