package com.playx.player.ui.theme

import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.FrameMetrics
import android.view.Window
import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

/**
 * ECHO materials: translucent chrome ONLY ships with a real backdrop blur (API 31+,
 * non-low-RAM, !reduceTransparency, !Robolectric). Everything else uses a clean opaque fallback.
 */
enum class EchoMaterialKind(
    val blur: Dp,
    val lightTint: Color,
    val darkTint: Color
) {
    Chrome(28.dp, Color(0xBDFFFFFF), Color(0xD9121216)),
    Bar(20.dp, Color(0xCCFFFFFF), Color(0xC8000000)),
    Thick(40.dp, Color(0xE6FFFFFF), Color(0xEB111114)),
    OnArt(16.dp, Color(0x38FFFFFF), Color(0x2EFFFFFF))
}

enum class EchoMaterialEdge { None, Full, Top, Bottom }

val LocalEchoReduceTransparency = compositionLocalOf { false }
val LocalEchoBackdrop = staticCompositionLocalOf<EchoBackdropState?> { null }

@Stable
class EchoBackdropState internal constructor(internal val layer: GraphicsLayer) {
    internal var hostOrigin by mutableStateOf(Offset.Zero)
    internal var consumers by mutableIntStateOf(0)
    internal var hasSource by mutableStateOf(false)
    var blurAllowed by mutableStateOf(true)
        internal set
}

@Composable
fun rememberEchoBackdrop(): EchoBackdropState {
    val layer = rememberGraphicsLayer()
    val state = remember(layer) { EchoBackdropState(layer) }
    EchoBlurGovernor(state)
    return state
}

fun Modifier.echoBackdropSource(state: EchoBackdropState?): Modifier {
    if (state == null) return this
    return this
        .onGloballyPositioned { state.hostOrigin = it.positionInWindow() }
        .drawWithContent {
            if (!state.hasSource) state.hasSource = true
            if (state.consumers > 0 && state.blurAllowed && size.width >= 1f && size.height >= 1f) {
                val scope = this
                state.layer.record(this, layoutDirection, IntSize(size.width.toInt(), size.height.toInt())) {
                    scope.drawContent()
                }
                drawLayer(state.layer)
            } else {
                drawContent()
            }
        }
}

@Composable
fun rememberEchoBlurCapable(): Boolean {
    val view = LocalView.current
    val context = LocalContext.current
    return remember(view, context) {
        !view.isInEditMode &&
            !Build.FINGERPRINT.equals("robolectric", ignoreCase = true) &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            view.isHardwareAccelerated &&
            runCatching {
                (context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)?.isLowRamDevice != true
            }.getOrDefault(true)
    }
}

@Composable
fun Modifier.echoMaterial(
    kind: EchoMaterialKind,
    shape: Shape,
    backdrop: EchoBackdropState? = LocalEchoBackdrop.current,
    edge: EchoMaterialEdge = if (kind == EchoMaterialKind.Bar) EchoMaterialEdge.Bottom else EchoMaterialEdge.Full
): Modifier {
    val colors = Echo.colors
    val reduce = LocalEchoReduceTransparency.current
    val capable = rememberEchoBlurCapable()
    val blurOk = capable && !reduce && backdrop != null && backdrop.hasSource && backdrop.blurAllowed

    val density = LocalDensity.current
    val radiusPx = with(density) { kind.blur.toPx() }
    val blurLayer = rememberGraphicsLayer()
    val origin = remember { OffsetHolder() }

    DisposableEffect(blurOk, backdrop) {
        val b = backdrop
        if (blurOk && b != null) b.consumers++
        onDispose { if (blurOk && b != null) b.consumers-- }
    }
    SideEffect {
        if (blurOk) blurLayer.renderEffect = BlurEffect(radiusPx, radiusPx, TileMode.Clamp)
    }

    val tint = if (colors.isDark) kind.darkTint else kind.lightTint
    val fallback = when (kind) {
        EchoMaterialKind.Chrome -> if (colors.isDark) Color(0xFF141418) else colors.surfaceRaised
        EchoMaterialKind.Bar -> colors.bg
        EchoMaterialKind.Thick -> colors.surface
        EchoMaterialKind.OnArt -> Color.Black.copy(alpha = 0.44f)
    }
    val edgeColor = if (colors.isDark) Color.White.copy(alpha = 0.12f) else colors.separator
    val hairlinePx = with(density) { 0.5.dp.toPx() }

    return this
        .clip(shape)
        .then(if (edge == EchoMaterialEdge.Full) Modifier.border(0.5.dp, edgeColor, shape) else Modifier)
        .onGloballyPositioned { origin.value = it.positionInWindow() }
        .drawBehind {
            if (blurOk && backdrop != null && size.width >= 1f && size.height >= 1f) {
                val margin = (radiusPx * 2f).toInt()
                val rel = origin.value - backdrop.hostOrigin
                blurLayer.topLeft = IntOffset(-margin, -margin)
                blurLayer.record(
                    this,
                    layoutDirection,
                    IntSize(size.width.toInt() + margin * 2, size.height.toInt() + margin * 2)
                ) {
                    translate(left = margin - rel.x, top = margin - rel.y) { drawLayer(backdrop.layer) }
                }
                drawLayer(blurLayer)
                drawRect(tint)
            } else {
                drawRect(fallback)
            }
            when (edge) {
                EchoMaterialEdge.Top ->
                    drawRect(edgeColor, topLeft = Offset.Zero, size = Size(size.width, hairlinePx))
                EchoMaterialEdge.Bottom ->
                    drawRect(edgeColor, topLeft = Offset(0f, size.height - hairlinePx), size = Size(size.width, hairlinePx))
                else -> Unit
            }
        }
}

@Composable
fun Modifier.echoChromeShadow(shape: Shape, elevation: Dp = 14.dp): Modifier {
    val colors = Echo.colors
    if (colors.isDark) return this
    return this.shadow(
        elevation = elevation,
        shape = shape,
        ambientColor = Color(0x10000000),
        spotColor = Color(0x1E000000)
    )
}

private const val GOVERNOR_WINDOW = 90
private const val GOVERNOR_P95_LIMIT_NS = 12_000_000L

@Composable
private fun EchoBlurGovernor(state: EchoBackdropState) {
    val view = LocalView.current
    DisposableEffect(view, state) {
        val window: Window? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            !view.isInEditMode &&
            !Build.FINGERPRINT.equals("robolectric", ignoreCase = true)
        ) {
            view.context.findWindow()
        } else {
            null
        }
        if (window == null) return@DisposableEffect onDispose { }

        val samples = LongArray(GOVERNOR_WINDOW)
        var count = 0
        var badWindows = 0
        var warm = false
        val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
            if (!state.blurAllowed) return@OnFrameMetricsAvailableListener
            if (state.consumers <= 0) {
                count = 0; badWindows = 0; warm = false
                return@OnFrameMetricsAvailableListener
            }
            samples[count++] = metrics.getMetric(FrameMetrics.TOTAL_DURATION)
            if (count < GOVERNOR_WINDOW) return@OnFrameMetricsAvailableListener
            count = 0
            if (!warm) { warm = true; return@OnFrameMetricsAvailableListener }
            val sorted = samples.copyOf().also { it.sort() }
            val p95 = sorted[(GOVERNOR_WINDOW * 0.95f).toInt() - 1]
            badWindows = if (p95 > GOVERNOR_P95_LIMIT_NS) badWindows + 1 else 0
            if (badWindows >= 2) {
                Handler(Looper.getMainLooper()).post { state.blurAllowed = false }
            }
        }
        val handler = Handler(Looper.getMainLooper())
        window.addOnFrameMetricsAvailableListener(listener, handler)
        onDispose { runCatching { window.removeOnFrameMetricsAvailableListener(listener) } }
    }
}

private class OffsetHolder(var value: Offset = Offset.Zero)

private tailrec fun Context.findWindow(): Window? = when (this) {
    is Activity -> window
    is ContextWrapper -> baseContext.findWindow()
    else -> null
}
