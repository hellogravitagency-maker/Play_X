package com.playx.player.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.LruCache
import android.util.Size
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.playx.player.ui.theme.GravitBorder
import com.playx.player.ui.theme.GravitBorderSubtle
import com.playx.player.ui.theme.GravitElevated
import com.playx.player.ui.theme.GravitElevatedHigh
import com.playx.player.ui.theme.GravitGlass
import com.playx.player.ui.theme.GravitGlassOpaque
import com.playx.player.ui.theme.GravitIsDark
import com.playx.player.ui.theme.GravitPillFill
import com.playx.player.ui.theme.GravitPillText
import com.playx.player.ui.theme.GravitRadius
import com.playx.player.ui.theme.GravitSpecularRim
import com.playx.player.ui.theme.GravitTrackNeutral
import com.playx.player.ui.theme.GravitTextMuted
import com.playx.player.ui.theme.GravitTextPrimary
import com.playx.player.ui.theme.GravitTextSecondary
import com.playx.player.ui.theme.GravitTitanium
import com.playx.player.ui.theme.LocalGravitColors
import com.playx.player.ui.theme.LocalReduceMotionOverride
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
    var isPressed by remember { mutableStateOf(false) }
    val reduceMotion = rememberReduceMotion()
    val haptic = LocalHapticFeedback.current
    val scale by animateFloatAsState(
        targetValue = if (isPressed && !reduceMotion) pressedScale else 1f,
        animationSpec = if (reduceMotion) snap() else GravitMotion.microSpring(),
        label = "gravitPressScale"
    )
    val pressAlpha by animateFloatAsState(
        targetValue = if (isPressed) 0.88f else 1f,
        animationSpec = if (reduceMotion) snap() else GravitMotion.microSpring(),
        label = "gravitPressAlpha"
    )

    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
            alpha = pressAlpha
        }
        .pointerInput(onClick, enableHaptic) {
            detectTapGestures(
                onPress = {
                    isPressed = true
                    val released = tryAwaitRelease()
                    isPressed = false
                    if (released) {
                        if (enableHaptic) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        onClick()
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
 * Machined translucent dark titanium glass container with top specular rim.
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
    val specularBrush = if (GravitIsDark) {
        Brush.verticalGradient(colors = listOf(GravitSpecularRim, borderColor, Color(0x0CFFFFFF)))
    } else {
        Brush.verticalGradient(colors = listOf(borderColor, borderColor))
    }
    Box(
        modifier = modifier
            .clip(shape)
            .background(effectiveFill)
            .border(width = 0.85.dp, brush = specularBrush, shape = shape),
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
 * GRAVIT Titanium Bento / Grouped Card (`#17171D` + subtle `9%` hairline).
 */
@Composable
fun GravitBentoCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = GravitRadius.lg,
    fillColor: Color = GravitTitanium,
    borderColor: Color = GravitBorderSubtle,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(cornerRadius)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(fillColor)
            .border(0.75.dp, borderColor, shape),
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
 * GRAVIT Monochrome Primary / Secondary Hairline Pill Button.
 */
@Composable
fun GravitPillButton(
    text: String,
    icon: ImageVector? = null,
    primary: Boolean = true,
    accentDot: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val bg = if (primary) GravitPillFill else GravitTitanium
    val fg = if (primary) GravitPillText else GravitTextPrimary
    val border = if (primary) Color.Transparent else GravitBorder

    Row(
        modifier = modifier
            .height(44.dp)
            .clip(CircleShape)
            .background(bg)
            .then(if (!primary) Modifier.border(0.85.dp, border, CircleShape) else Modifier)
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
                    .background(fg.copy(alpha = 0.8f))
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
 * Apple / GRAVIT Floating Pill Switcher with spring-gliding neutral pill thumb.
 */
@Composable
fun GravitSegmentedPill(
    tabs: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val reduceMotion = rememberReduceMotion()
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(42.dp)
            .clip(CircleShape)
            .background(GravitTitanium)
            .border(0.75.dp, GravitBorderSubtle, CircleShape)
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
                .offset(x = indicatorOffset)
                .width(tabWidth)
                .fillMaxHeight()
                .clip(CircleShape)
                .background(GravitElevatedHigh)
                .border(0.6.dp, GravitBorder, CircleShape)
        )
        Row(modifier = Modifier.fillMaxSize()) {
            tabs.forEachIndexed { idx, label ->
                val selected = idx == selectedIndex
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .clickable { onSelect(idx) },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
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
    modifier: Modifier = Modifier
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
    Box(
        modifier = modifier
            .width(48.dp)
            .height(28.dp)
            .clip(CircleShape)
            .background(track)
            .clickable { onCheckedChange(!checked) }
            .padding(3.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .offset(x = knobOffset)
                .size(22.dp)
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

private object ThumbnailMemoryCache {
    private val cache = object : LruCache<String, ImageBitmap>(64) {}
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val thumbDispatcher = Dispatchers.IO.limitedParallelism(4)

    fun get(key: String): ImageBitmap? = synchronized(cache) { cache.get(key) }
    fun put(key: String, bmp: ImageBitmap) = synchronized(cache) { cache.put(key, bmp) }

    suspend fun load(context: Context, uri: Uri): ImageBitmap? {
        val key = uri.toString()
        get(key)?.let { return it }
        return withContext(thumbDispatcher) {
            get(key)?.let { return@withContext it }
            val bitmap: Bitmap? = runCatching {
                when (uri.scheme?.lowercase()) {
                    "content" -> {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            context.contentResolver.loadThumbnail(uri, Size(480, 270), null)
                        } else {
                            extractFrame(context, uri)
                        }
                    }
                    "file", null -> extractFrame(context, uri)
                    else -> null
                }
            }.getOrNull()
            bitmap?.asImageBitmap()?.also { put(key, it) }
        }
    }

    private fun extractFrame(context: Context, uri: Uri): Bitmap? {
        val mmr = MediaMetadataRetriever()
        return try {
            if (uri.scheme == "file" && uri.path != null) {
                mmr.setDataSource(uri.path)
            } else {
                mmr.setDataSource(context, uri)
            }
            mmr.getFrameAtTime(2_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: mmr.frameAtTime
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { mmr.release() }
        }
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
    iconSize: Dp = 20.dp
) {
    val context = LocalContext.current
    var image by remember(uri) { mutableStateOf(ThumbnailMemoryCache.get(uri.toString())) }

    LaunchedEffect(uri) {
        if (image == null) {
            image = ThumbnailMemoryCache.load(context, uri)
        }
    }

    val reduceMotion = rememberReduceMotion()
    val thumbAlpha by animateFloatAsState(
        targetValue = if (image != null) 1f else 0f,
        animationSpec = GravitMotion.adaptiveSpring(reduceMotion),
        label = "thumbFade"
    )

    Box(
        modifier = modifier
            .clip(shape)
            .background(
                Brush.linearGradient(listOf(GravitTitanium, GravitElevated))
            )
            .then(if (showBorder) Modifier.border(0.6.dp, GravitBorderSubtle, shape) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        if (image != null) {
            Image(
                bitmap = image!!,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = thumbAlpha }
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
 * Apple / GRAVIT Continuous Monochrome Slider without Material3 stop-dot or detached thumb gaps.
 */
@Composable
fun GravitSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    modifier: Modifier = Modifier
) {
    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(1e-5f)
    val clamped = value.coerceIn(valueRange.start, valueRange.endInclusive)
    val rawFraction = ((clamped - valueRange.start) / span).coerceIn(0f, 1f)
    val latestOnChange by rememberUpdatedState(onValueChange)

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
    val activeColor = GravitTextPrimary
    val inactiveColor = GravitTrackNeutral
    val thumbFill = if (isDark) Color(0xFFF5F5F7) else Color(0xFFFFFFFF)
    val thumbStroke = if (isDark) Color(0x40FFFFFF) else Color(0xFF1D1D1F)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(32.dp)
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
        val thumbSize = 18.dp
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
                .shadow(2.dp, CircleShape)
                .clip(CircleShape)
                .background(thumbFill)
                .border(1.5.dp, thumbStroke, CircleShape)
        )
    }
}
