package com.playx.player.ui.components

import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.rounded.Close
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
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
import com.playx.player.R
import com.playx.player.model.ProfileAvatarStyle
import com.playx.player.ui.theme.Echo
import com.playx.player.ui.theme.EchoShapes
import com.playx.player.ui.theme.SquircleShape
import com.playx.player.ui.theme.GravitAccent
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
import com.playx.player.ui.theme.GravitTextMuted
import com.playx.player.ui.theme.GravitTextPrimary
import com.playx.player.ui.theme.GravitTextSecondary
import com.playx.player.ui.theme.GravitTextSecondaryAccessible
import com.playx.player.ui.theme.GravitTitanium
import com.playx.player.ui.theme.GravitTrackNeutral
import com.playx.player.ui.theme.GravitVoid
import com.playx.player.ui.theme.GxTokens
import com.playx.player.ui.theme.GxType
import com.playx.player.ui.theme.LocalGravitColors
import com.playx.player.ui.theme.LocalIsTvMode
import com.playx.player.ui.theme.LocalReduceMotionOverride
import com.playx.player.ui.theme.LocalReduceTransparencyOverride
import com.playx.player.ui.theme.LocalTvTypeScale
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * GX Player motion curves backed by [GxTokens.Motion].
 */
object GravitMotion {
    val TabularStyle = TextStyle(fontFeatureSettings = "tnum")

    /** Crisp micro spring matching Phase 0 tokens */
    fun <T> microSpring() = spring<T>(
        dampingRatio = GxTokens.Motion.microSpringDampingRatio,
        stiffness = GxTokens.Motion.microSpringStiffness
    )

    /** Standard transition spring matching Phase 0 tokens */
    fun <T> uiSpring() = spring<T>(
        dampingRatio = GxTokens.Motion.uiSpringDampingRatio,
        stiffness = GxTokens.Motion.uiSpringStiffness
    )

    /** Sheet/drawer momentum spring matching Phase 0 tokens */
    fun <T> sheetSpring() = spring<T>(
        dampingRatio = GxTokens.Motion.sheetSpringDampingRatio,
        stiffness = GxTokens.Motion.sheetSpringStiffness
    )

    /** Major view transition spring matching Phase 0 tokens */
    fun <T> majorSpring() = spring<T>(
        dampingRatio = GxTokens.Motion.majorSpringDampingRatio,
        stiffness = GxTokens.Motion.majorSpringStiffness
    )

    fun <T> fadeSpec() = tween<T>(durationMillis = GxTokens.Motion.fadeDurationMs)

    fun <T> snappySpring() = microSpring<T>()

    fun <T> momentumSpring() = sheetSpring<T>()

    fun <T> adaptiveSpring(reduceMotion: Boolean) =
        if (reduceMotion) snap<T>() else uiSpring<T>()

    fun <T> adaptiveFade(reduceMotion: Boolean) =
        if (reduceMotion) snap<T>() else fadeSpec<T>()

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

@Composable
fun rememberReduceTransparency(): Boolean = LocalReduceTransparencyOverride.current

/**
 * Adds a 2 dp high-contrast focus ring when focused via D-pad or keyboard navigation.
 */
fun Modifier.gxDpadFocusable(
    shape: Shape = RoundedCornerShape(GxTokens.Radius.card)
): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    val focusColor = if (GravitIsDark) GxTokens.Colors.Dark.blue else GxTokens.Colors.Light.blue
    this
        .onFocusChanged { focused = it.isFocused }
        .then(
            if (focused) {
                Modifier.border(GxTokens.Spacing.s2, focusColor, shape)
            } else {
                Modifier
            }
        )
}

/**
 * Combines D-pad focusability, visible 2 dp focus ring, and Enter / D-pad center activation.
 */
fun Modifier.gxDpadClickableFocus(
    shape: Shape = RoundedCornerShape(GxTokens.Radius.card),
    onActivate: () -> Unit
): Modifier = composed {
    val latestActivate by rememberUpdatedState(onActivate)
    this
        .gxDpadFocusable(shape = shape)
        .onPreviewKeyEvent { ev ->
            if (ev.type == KeyEventType.KeyUp &&
                (ev.key == Key.DirectionCenter || ev.key == Key.Enter || ev.key == Key.NumPadEnter)
            ) {
                latestActivate()
                true
            } else {
                false
            }
        }
        .focusable()
}

/**
 * Instant pointer-down tactile compression (`0.97f` default),
 * with optional haptic feedback on commit plus full D-pad focus/Enter support.
 */
fun Modifier.gravitPressScale(
    pressedScale: Float = 0.97f,
    enableHaptic: Boolean = false,
    onLongPress: (() -> Unit)? = null,
    onClick: () -> Unit
): Modifier = composed {
    val reduceMotion = rememberReduceMotion()
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val latestOnClick by rememberUpdatedState(onClick)
    val latestOnLongPress by rememberUpdatedState(onLongPress)
    val latestHaptic by rememberUpdatedState(enableHaptic)
    val latestReduceMotion by rememberUpdatedState(reduceMotion)
    val pressProgress = remember { Animatable(0f) }

    this
        .gxDpadClickableFocus(onActivate = { latestOnClick() })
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
            var longPressed = false
            detectTapGestures(
                onLongPress = if (latestOnLongPress != null) {
                    {
                        longPressed = true
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        latestOnLongPress?.invoke()
                    }
                } else null,
                onPress = {
                    longPressed = false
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
                    if (released && !longPressed) {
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
    onLongPress: (() -> Unit)? = null,
    onClick: () -> Unit
): Modifier = gravitPressScale(pressedScale, enableHaptic, onLongPress, onClick)

/**
 * Floating-only shadow helper matching Phase 0 elevation (y 8, blur 24, black 18%).
 */
fun Modifier.gxFloatingElevation(shape: Shape): Modifier = shadow(
    elevation = GxTokens.Elevation.floatingOffsetY,
    shape = shape,
    ambientColor = GxTokens.Colors.Dark.background.copy(alpha = GxTokens.Elevation.floatingShadowAlpha),
    spotColor = GxTokens.Colors.Dark.background.copy(alpha = GxTokens.Elevation.floatingShadowAlpha)
)

/**
 * Clean surface/glass container honoring Reduce Transparency (solid `#1C1C1E` for dark/HUD, solid surface for light).
 */
@Composable
fun GravitGlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = EchoShapes.dialog,
    fillColor: Color = GravitGlass,
    borderColor: Color = Color.Transparent,
    opaqueFallback: Boolean = false,
    shadowElevation: Dp = GxTokens.Spacing.none,
    solidFallbackColor: Color = Echo.colors.surfaceRaised,
    content: @Composable BoxScope.() -> Unit
) {
    val reduceTransparency = rememberReduceTransparency()
    val effectiveFill = if (opaqueFallback || reduceTransparency) solidFallbackColor else fillColor
    val effectiveBorder = if (borderColor != Color.Transparent) borderColor else Echo.colors.separator.copy(alpha = 0.45f)
    Box(
        modifier = modifier
            .then(
                if (shadowElevation > GxTokens.Spacing.none) {
                    Modifier.gxFloatingElevation(shape)
                } else {
                    Modifier
                }
            )
            .clip(shape)
            .background(effectiveFill)
            .border(Echo.spacing.hairline, effectiveBorder, shape),
        content = content
    )
}

@Composable
fun AppleGlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = EchoShapes.dialog,
    fillColor: Color = GravitGlass,
    content: @Composable BoxScope.() -> Unit
) = GravitGlassSurface(modifier = modifier, shape = shape, fillColor = fillColor, solidFallbackColor = Echo.colors.surfaceRaised, content = content)

/**
 * Echo Calm backdrop (`#FFFFFF` light / `#000000` dark).
 */
@Composable
fun GravitMeshBackground(
    modifier: Modifier = Modifier,
    color: Color = Echo.colors.bg
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(color)
    )
}

@Composable
fun gravitSheetCardFill(): Color = Echo.colors.surface

/**
 * Echo squircle grouped container (`surface`, continuous-curvature G2 corners).
 */
@Composable
fun GravitBentoCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = Echo.radius.r16,
    fillColor: Color = Echo.colors.surface,
    borderColor: Color = Echo.colors.separator.copy(alpha = 0.45f),
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = SquircleShape(cornerRadius)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(fillColor)
            .then(
                if (borderColor != Color.Transparent) {
                    Modifier.border(Echo.spacing.hairline, borderColor, shape)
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
    cornerRadius: Dp = GxTokens.Radius.card,
    content: @Composable ColumnScope.() -> Unit
) = GravitBentoCard(modifier = modifier, cornerRadius = cornerRadius, content = content)

/**
 * Two-tone editorial heading matching the Phase 0 type scale.
 */
@Composable
fun GravitTwoToneTitle(
    primary: String,
    secondary: String,
    fontSize: TextUnit = GxTokens.Type.largeTitleSize,
    lineHeight: TextUnit = GxTokens.Type.largeTitleLineHeight,
    modifier: Modifier = Modifier
) {
    val tvScale = LocalTvTypeScale.current
    Text(
        text = buildAnnotatedString {
            withStyle(SpanStyle(color = GravitTextPrimary, fontWeight = FontWeight.Bold)) {
                append(primary)
            }
            if (secondary.isNotBlank()) {
                append("\n")
                withStyle(SpanStyle(color = GravitTextSecondaryAccessible, fontWeight = FontWeight.SemiBold)) {
                    append(secondary)
                }
            }
        },
        fontSize = fontSize * tvScale,
        lineHeight = lineHeight * tvScale,
        letterSpacing = GxTokens.Type.largeTitleLetterSpacing,
        modifier = modifier
    )
}

/**
 * Monochrome Apple Pill Button with minimum 48 dp touch target.
 */
@Composable
fun GravitPillButton(
    text: String,
    icon: ImageVector? = null,
    primary: Boolean = true,
    accentDot: Boolean = false,
    accentColor: Color = Echo.colors.accent,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val echo = Echo.colors
    val effectiveAccent = if (accentColor == Color.Unspecified) echo.accent else accentColor
    val bg = when {
        primary -> effectiveAccent
        echo.isDark -> echo.surfaceRaised
        else -> echo.fill
    }
    val fg = if (primary) {
        com.playx.player.ui.theme.echoContrastOn(effectiveAccent)
    } else {
        echo.textPrimary
    }
    val stroke = if (!primary) echo.separator.copy(alpha = 0.25f) else Color.Transparent

    Box(
        modifier = modifier
            .defaultMinSize(minWidth = Echo.spacing.minHitArea, minHeight = Echo.spacing.minHitArea)
            .gravitPressScale(pressedScale = 0.97f, enableHaptic = true, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier
                .defaultMinSize(minHeight = 40.dp)
                .clip(EchoShapes.pill)
                .background(bg)
                .then(
                    if (stroke != Color.Transparent) {
                        Modifier.border(Echo.spacing.hairline, stroke, EchoShapes.pill)
                    } else Modifier
                )
                .padding(horizontal = Echo.spacing.s4, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (accentDot) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(fg.copy(alpha = 0.85f))
                )
                Spacer(Modifier.width(Echo.spacing.s2))
            }
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = fg,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(Echo.spacing.s2))
            }
            Text(
                text = text,
                style = Echo.type.subhead.copy(fontWeight = FontWeight.SemiBold, color = fg),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Echo Segmented Switcher with spring-gliding thumb and minimum 48 dp hit height.
 */
@Composable
fun GravitSegmentedPill(
    tabs: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    icons: List<ImageVector>? = null,
    iconsOnly: Boolean = false
) {
    val echo = Echo.colors
    val reduceMotion = rememberReduceMotion()
    Box(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = Echo.spacing.minHitArea),
        contentAlignment = Alignment.Center
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(Echo.spacing.minHitArea)
                .clip(EchoShapes.pill)
                .background(echo.fill)
                .padding(4.dp)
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
                    .clip(EchoShapes.pill)
                    .background(echo.surfaceRaised)
                    .border(Echo.spacing.hairline, echo.separator.copy(alpha = 0.35f), EchoShapes.pill)
            )
            Row(modifier = Modifier.fillMaxSize()) {
                tabs.forEachIndexed { idx, label ->
                    val selected = idx == selectedIndex
                    val tabIcon = icons?.getOrNull(idx)
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(EchoShapes.pill)
                            .semantics {
                                this.selected = selected
                                role = Role.Button
                                contentDescription = label
                            }
                            .clickable { onSelect(idx) },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        if (tabIcon != null) {
                            Icon(
                                imageVector = tabIcon,
                                contentDescription = null,
                                tint = if (selected) echo.textPrimary else echo.textSecondary,
                                modifier = Modifier.size(if (iconsOnly) 20.dp else 16.dp)
                            )
                            if (!iconsOnly) {
                                Spacer(Modifier.width(4.dp))
                            }
                        }
                        if (!iconsOnly || tabIcon == null) {
                            Text(
                                text = label,
                                style = Echo.type.footnote.copy(
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (selected) echo.textPrimary else echo.textSecondary
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun GravitSkeletonRow(modifier: Modifier = Modifier) {
    val cardBg = if (GravitIsDark) Color.Black else Echo.colors.bgGrouped
    val wellBg = if (GravitIsDark) Color(0xFF141418) else Echo.colors.fill
    GravitBentoCard(
        modifier = modifier,
        cornerRadius = Echo.radius.r16,
        fillColor = cardBg,
        borderColor = Color.Transparent
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = GxTokens.Spacing.s16, vertical = GxTokens.Spacing.s12),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(GxTokens.Size.thumbListWidth)
                    .height(GxTokens.Size.thumbListHeight)
                    .clip(RoundedCornerShape(GxTokens.Radius.thumbnail))
                    .background(wellBg)
            )
            Spacer(Modifier.width(GxTokens.Spacing.s12))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.7f)
                        .height(GxTokens.Spacing.s16)
                        .clip(CircleShape)
                        .background(wellBg)
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.45f)
                        .height(GxTokens.Spacing.s12)
                        .clip(CircleShape)
                        .background(wellBg.copy(alpha = 0.65f))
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
            .padding(top = GxTokens.Spacing.s12, bottom = GxTokens.Spacing.s8),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .width(GxTokens.Size.sheetHandleWidth)
                .height(GxTokens.Size.sheetHandleHeight)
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
    accentColor: Color = Echo.colors.accent
) {
    val echo = Echo.colors
    val reduceMotion = rememberReduceMotion()
    val knobTravel = GxTokens.Size.switchTrackWidth - GxTokens.Size.switchThumbSize - GxTokens.Spacing.s4
    val knobOffset by animateDpAsState(
        targetValue = if (checked) knobTravel else GxTokens.Spacing.none,
        animationSpec = GravitMotion.adaptiveSpring(reduceMotion),
        label = "monoSwitch"
    )
    val track = if (checked) accentColor else echo.fill
    val knob = if (checked) echo.onAccent else Color.White
    Box(
        modifier = modifier
            .defaultMinSize(minWidth = GxTokens.Size.touchTargetAndroid, minHeight = GxTokens.Size.touchTargetAndroid)
            .clickable { onCheckedChange(!checked) }
            .semantics(mergeDescendants = true) {},
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .width(GxTokens.Size.switchTrackWidth)
                .height(GxTokens.Size.switchTrackHeight)
                .clip(CircleShape)
                .background(track)
                .padding(GxTokens.Spacing.s2),
            contentAlignment = Alignment.CenterStart
        ) {
            Box(
                modifier = Modifier
                    .offset { IntOffset(knobOffset.roundToPx(), 0) }
                    .size(GxTokens.Size.switchThumbSize)
                    .clip(CircleShape)
                    .background(knob)
            )
        }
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
 * Displays a cached real video thumbnail with smooth fade-in or a clean placeholder.
 */
@Composable
fun AppleVideoThumbnail(
    uri: Uri,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(GxTokens.Radius.thumbnail),
    showPlayIconOnEmpty: Boolean = true,
    showBorder: Boolean = false,
    placeholderColor: Color = if (GravitIsDark) Color(0xFF121216) else GravitElevated,
    iconSize: Dp = GxTokens.Size.iconMedium,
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
                    fadeAnim.animateTo(1f, GravitMotion.fadeSpec())
                }
            }
        }
    }

    Box(
        modifier = modifier
            .clip(shape)
            .background(placeholderColor)
            .then(
                if (showBorder) {
                    Modifier.border(
                        GxTokens.Spacing.hairline,
                        GravitBorderSubtle.copy(alpha = if (GravitIsDark) 0.22f else 0.26f),
                        shape
                    )
                } else {
                    Modifier
                }
            ),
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
                tint = GravitTextSecondaryAccessible,
                modifier = Modifier.size(iconSize)
            )
        }
    }
}

/**
 * Monochrome Apple Continuous Capsule Slider with 48 dp touch height.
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

    val reduceMotion = rememberReduceMotion()
    val haptic = LocalHapticFeedback.current
    var isDragging by remember { mutableStateOf(false) }
    val thumbSize by animateDpAsState(
        targetValue = if (isDragging) GxTokens.Size.sliderThumbActive else GxTokens.Size.sliderThumbRest,
        animationSpec = GravitMotion.adaptiveSpring(reduceMotion),
        label = "gravitSliderThumb"
    )
    val trackHeight by animateDpAsState(
        targetValue = if (isDragging) GxTokens.Size.sliderTrackActive else GxTokens.Size.sliderTrackRest,
        animationSpec = GravitMotion.adaptiveSpring(reduceMotion),
        label = "gravitSliderTrack"
    )
    val activeColor = GravitAccent
    val inactiveColor = GravitTrackNeutral
    val thumbFill = GxTokens.Colors.VideoHud.text

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(GxTokens.Size.sliderHitHeight)
            .pointerInput(valueRange, steps) {
                detectTapGestures { offset ->
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    latestOnChange(mapX(offset.x, size.width.toFloat()))
                }
            }
            .pointerInput(valueRange, steps) {
                detectHorizontalDragGestures(
                    onDragStart = {
                        isDragging = true
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    },
                    onDragEnd = { isDragging = false },
                    onDragCancel = { isDragging = false },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        latestOnChange(mapX(change.position.x, size.width.toFloat()))
                    }
                )
            },
        contentAlignment = Alignment.CenterStart
    ) {
        val restThumb = GxTokens.Size.sliderThumbRest
        val travelWidth = (maxWidth - restThumb).coerceAtLeast(GxTokens.Spacing.hairline)
        val extraOffset = (thumbSize - restThumb) / 2f

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(trackHeight)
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
                .offset(x = (travelWidth * rawFraction - extraOffset).coerceIn(GxTokens.Spacing.none, travelWidth))
                .size(thumbSize)
                .gxFloatingElevation(CircleShape)
                .clip(CircleShape)
                .background(thumbFill)
        )
    }
}

@Composable
fun gravitThemedIcon(
    filled: ImageVector,
    outlined: ImageVector,
    forceFilled: Boolean = false
): ImageVector = if (GravitIsDark || forceFilled) filled else outlined

@Composable
fun GravitBrandBadge(
    size: Dp = GxTokens.Size.avatarTopBar,
    modifier: Modifier = Modifier
) {
    val logoRes = if (GravitIsDark) R.drawable.playx_logo_black else R.drawable.playx_logo_white
    val rimColor = if (GravitIsDark) Color.White.copy(alpha = 0.16f) else Color.Black.copy(alpha = 0.10f)
    Image(
        painter = painterResource(id = logoRes),
        contentDescription = "GX Player",
        contentScale = ContentScale.Fit,
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .border(GxTokens.Spacing.hairline, rimColor, CircleShape)
    )
}

@Composable
fun GravitBrandLockup(
    subtitle: String? = null,
    badgeSize: Dp = GxTokens.Spacing.s32,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s10)
    ) {
        GravitBrandBadge(size = badgeSize)
        Column(verticalArrangement = Arrangement.Center) {
            Text(
                text = "GX Player",
                style = GxType.Headline.copy(fontWeight = FontWeight.Bold),
                color = GravitTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = GxType.Caption,
                    color = GravitTextSecondaryAccessible,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun GravitIconTile(
    icon: ImageVector,
    tint: Color,
    modifier: Modifier = Modifier,
    tileSize: Dp = Echo.spacing.iconWellSize,
    cornerRadius: Dp = Echo.radius.r12,
    iconSize: Dp = 20.dp
) {
    val echo = Echo.colors
    val shape = SquircleShape(cornerRadius)
    val useAccent = tint == Color.Unspecified || tint == GravitTextPrimary || tint == echo.textPrimary
    val bgColor = if (useAccent) echo.accentFill else tint.copy(alpha = 0.14f)
    val fgColor = if (useAccent) echo.accent else tint
    Box(
        modifier = modifier
            .size(tileSize)
            .clip(shape)
            .background(bgColor),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = fgColor,
            modifier = Modifier.size(iconSize)
        )
    }
}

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
            .clip(RoundedCornerShape(GxTokens.Radius.chip))
            .background(backgroundColor)
            .padding(horizontal = GxTokens.Spacing.s8, vertical = GxTokens.Spacing.s4),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = GxType.Caption.copy(color = contentColor),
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

@Composable
fun GravitProfileAvatar(
    displayName: String,
    avatarStyle: ProfileAvatarStyle = ProfileAvatarStyle.INITIALS,
    colorArgb: Long = 0L,
    size: Dp = GxTokens.Size.avatarProfile,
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
                    Modifier.border(GxTokens.Spacing.s1_5, ringColor, CircleShape)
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
                letterSpacing = GxTokens.Type.titleLetterSpacing,
                color = fgColor,
                maxLines = 1
            )
        }
    }
}

/**
 * Computes a normalized 0..1 progress value as a list scrolls under the status bar.
 */
@Composable
fun rememberStatusBarScrollProgress(listState: LazyListState): Float {
    val thresholdPx = with(LocalDensity.current) { GxTokens.Spacing.s24.toPx() }
    val raw by remember(listState, thresholdPx) {
        derivedStateOf {
            if (listState.firstVisibleItemIndex > 0) 1f
            else (listState.firstVisibleItemScrollOffset / thresholdPx).coerceIn(0f, 1f)
        }
    }
    val reduceMotion = rememberReduceMotion()
    val animated by animateFloatAsState(
        targetValue = raw,
        animationSpec = if (reduceMotion) snap() else tween(durationMillis = 150),
        label = "statusBarScrollProgress"
    )
    return animated
}

/**
 * Wraps scrollable content and renders a frosted Apple-style live blur scrim under
 * the top status bar (clock, signal, battery) as the user scrolls past the header.
 */
@Composable
fun GravitStatusBarBlurContainer(
    scrollProgress: Float,
    modifier: Modifier = Modifier,
    scrimTag: String = "status_bar_blur_scrim",
    content: @Composable BoxScope.() -> Unit
) {
    val reduceTransparency = rememberReduceTransparency()
    val isDark = GravitIsDark
    val clamped = scrollProgress.coerceIn(0f, 1f)
    val useLiveBackdropBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
        !reduceTransparency &&
        !Build.FINGERPRINT.equals("robolectric", ignoreCase = true)
    val backdropLayer = rememberGraphicsLayer()
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val scrimHeight = statusBarTop + GxTokens.Spacing.s16
    val washColor = if (reduceTransparency) {
        Echo.colors.bg
    } else if (isDark) {
        Echo.colors.surface
    } else {
        Echo.colors.bg
    }

    Box(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .let { base ->
                    if (useLiveBackdropBlur && clamped > 0.01f) {
                        base.drawWithContent {
                            backdropLayer.record {
                                this@drawWithContent.drawContent()
                            }
                            drawLayer(backdropLayer)
                        }
                    } else {
                        base
                    }
                },
            content = content
        )

        if (clamped > 0.01f && scrimHeight > GxTokens.Spacing.s4) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(scrimHeight)
                    .align(Alignment.TopCenter)
                    .clipToBounds()
                    .testTag(scrimTag)
                    .graphicsLayer { alpha = clamped }
            ) {
                if (useLiveBackdropBlur) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .blur(
                                radius = GxTokens.Spacing.s20,
                                edgeTreatment = BlurredEdgeTreatment.Rectangle
                            )
                    ) {
                        drawLayer(backdropLayer)
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0.0f to washColor.copy(alpha = if (reduceTransparency) 0.96f else 0.86f),
                                0.70f to washColor.copy(alpha = if (reduceTransparency) 0.84f else 0.60f),
                                1.0f to Color.Transparent
                            )
                        )
                )
            }
        }
    }
}

/**
 * Apple Liquid Glass circular icon-only back button.
 */
@Composable
fun GravitNavBackButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentDescription: String = "Back"
) {
    val isDark = GravitIsDark
    val reduceTransparency = rememberReduceTransparency()
    val glassFill = if (reduceTransparency) GravitGlassOpaque else GravitGlass
    val rimColor = if (isDark) GravitSpecularRim else Color.Black.copy(alpha = 0.08f)
    val glassBrush = remember(isDark, reduceTransparency, glassFill) {
        if (reduceTransparency) {
            Brush.verticalGradient(listOf(glassFill, glassFill))
        } else if (isDark) {
            Brush.verticalGradient(
                listOf(
                    Color.White.copy(alpha = 0.14f),
                    glassFill
                )
            )
        } else {
            Brush.verticalGradient(
                listOf(
                    Color.White.copy(alpha = 0.96f),
                    glassFill
                )
            )
        }
    }

    Box(
        modifier = modifier
            .defaultMinSize(
                minWidth = GxTokens.Size.touchTargetAndroid,
                minHeight = GxTokens.Size.touchTargetAndroid
            )
            .clip(CircleShape)
            .gxDpadFocusable(CircleShape)
            .semantics {
                role = Role.Button
                this.contentDescription = contentDescription
            }
            .gravitPressScale(pressedScale = 0.91f, enableHaptic = true, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(GxTokens.Spacing.s40)
                .gxFloatingElevation(CircleShape)
                .clip(CircleShape)
                .background(glassBrush)
                .border(GxTokens.Spacing.hairline, rimColor, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                contentDescription = null,
                tint = GravitTextPrimary,
                modifier = Modifier.size(GxTokens.Size.iconStandard)
            )
        }
    }
}

@Composable
fun GravitTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    leadingIcon: ImageVector? = null,
    fillColor: Color = Echo.colors.fill,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    textStyle: TextStyle = Echo.type.subhead.copy(color = Echo.colors.textPrimary),
    showClearButton: Boolean = true
) {
    var focused by remember { mutableStateOf(false) }
    val shape = SquircleShape(Echo.radius.r12)
    val echo = Echo.colors

    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = singleLine,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        cursorBrush = SolidColor(echo.accent),
        textStyle = textStyle.copy(color = echo.textPrimary),
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = Echo.spacing.minHitArea)
            .onFocusChanged { focused = it.isFocused },
        decorationBox = { inner ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(fillColor)
                    .border(
                        width = if (focused) 1.dp else 0.dp,
                        color = if (focused) echo.accent.copy(alpha = 0.55f) else Color.Transparent,
                        shape = shape
                    )
                    .padding(horizontal = Echo.spacing.s3, vertical = Echo.spacing.s3),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Echo.spacing.s2)
            ) {
                if (leadingIcon != null) {
                    Icon(
                        imageVector = leadingIcon,
                        contentDescription = null,
                        tint = if (focused) echo.accent else echo.textSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) {
                        Text(
                            text = placeholder,
                            style = textStyle.copy(color = echo.textTertiary),
                            maxLines = if (singleLine) 1 else Int.MAX_VALUE,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    inner()
                }
                if (showClearButton && value.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .defaultMinSize(
                                minWidth = GxTokens.Size.touchTargetAndroid,
                                minHeight = GxTokens.Size.touchTargetAndroid
                            )
                            .clip(CircleShape)
                            .clickable { onValueChange("") },
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(GxTokens.Spacing.s24)
                                .clip(CircleShape)
                                .background(GravitTextMuted.copy(alpha = 0.25f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Clear",
                                tint = GravitTextPrimary,
                                modifier = Modifier.size(GxTokens.Size.iconTiny)
                            )
                        }
                    }
                }
            }
        }
    )
}
