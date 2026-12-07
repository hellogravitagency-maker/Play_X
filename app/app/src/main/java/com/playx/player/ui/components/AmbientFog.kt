package com.playx.player.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import com.playx.player.model.AspectMode
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sin

const val AMBIENT_FOG_ZONES = 16

data class AmbientFogSample(
    val zones: FloatArray, // length = AMBIENT_FOG_ZONES * 3 (RGB 0..255)
    val core: FloatArray   // length = 3 (RGB 0..255)
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is AmbientFogSample) return false
        return zones.contentEquals(other.zones) && core.contentEquals(other.core)
    }

    override fun hashCode(): Int = 31 * zones.contentHashCode() + core.contentHashCode()
}

fun defaultAmbientFogSample(): AmbientFogSample {
    val zones = FloatArray(AMBIENT_FOG_ZONES * 3) { idx ->
        when (idx % 3) {
            2 -> 22f
            else -> 18f
        }
    }
    return AmbientFogSample(zones = zones, core = floatArrayOf(18f, 18f, 22f))
}

private fun enhanceAmbientChannel(v: Float, luma: Float): Float =
    (luma + (v - luma) * 1.38f).coerceIn(0f, 255f)

/**
 * Samples [AMBIENT_FOG_ZONES] edge-weighted perimeter color zones + global core mist color
 * from an ARGB pixel buffer, taking mirror/flip/rotation into account.
 * Returns `null` if the buffer is empty or completely transparent (uninitialized frame).
 */
fun sampleAmbientFogFromArgb(
    pixels: IntArray,
    width: Int,
    height: Int,
    mirrorHorizontal: Boolean = false,
    flipVertical: Boolean = false,
    rotationDeg: Int = 0
): AmbientFogSample? {
    if (width <= 0 || height <= 0 || pixels.size < width * height) return null

    val zoneSum = FloatArray(AMBIENT_FOG_ZONES * 3)
    val zoneWeight = FloatArray(AMBIENT_FOG_ZONES)
    var coreR = 0f
    var coreG = 0f
    var coreB = 0f
    var coreN = 0f
    var opaqueCount = 0

    val normRot = ((rotationDeg % 360) + 360) % 360
    val twoPi = (2.0 * PI).toFloat()

    for (py in 0 until height) {
        val rawV = (py + 0.5f) / height
        val fv = if (flipVertical) 1f - rawV else rawV
        for (px in 0 until width) {
            val argb = pixels[py * width + px]
            val a = (argb ushr 24) and 0xFF
            if (a == 0) continue
            opaqueCount++

            val r = ((argb ushr 16) and 0xFF).toFloat()
            val g = ((argb ushr 8) and 0xFF).toFloat()
            val b = (argb and 0xFF).toFloat()
            val maxC = max(r, max(g, b))
            val contentW = if (maxC < 14f) 0.06f else 1f

            coreR += r * contentW
            coreG += g * contentW
            coreB += b * contentW
            coreN += contentW

            val rawU = (px + 0.5f) / width
            val fu = if (mirrorHorizontal) 1f - rawU else rawU

            // Map frame coords (fu, fv) into displayed screen coords (su, sv)
            val dx0 = fu - 0.5f
            val dy0 = fv - 0.5f
            val (dx, dy) = when (normRot) {
                90 -> -dy0 to dx0
                180 -> -dx0 to -dy0
                270 -> dy0 to -dx0
                else -> dx0 to dy0
            }

            val rEdge = max(abs(dx) * 2f, abs(dy) * 2f).coerceIn(0f, 1f)
            val edgeW = (0.18f + 0.82f * rEdge * rEdge) * contentW
            var theta = atan2(dy, dx)
            if (theta < 0f) theta += twoPi
            val pos = (theta / twoPi) * AMBIENT_FOG_ZONES
            val z0 = floor(pos).toInt() % AMBIENT_FOG_ZONES
            val z1 = (z0 + 1) % AMBIENT_FOG_ZONES
            val frac = pos - floor(pos)

            val w0 = edgeW * (1f - frac)
            val w1 = edgeW * frac
            val i0 = z0 * 3
            val i1 = z1 * 3
            zoneSum[i0] += r * w0
            zoneSum[i0 + 1] += g * w0
            zoneSum[i0 + 2] += b * w0
            zoneSum[i1] += r * w1
            zoneSum[i1 + 1] += g * w1
            zoneSum[i1 + 2] += b * w1
            zoneWeight[z0] += w0
            zoneWeight[z1] += w1
        }
    }

    if (opaqueCount == 0 || coreN <= 0f) return null

    val cr = coreR / coreN
    val cg = coreG / coreN
    val cb = coreB / coreN
    val coreLuma = 0.2126f * cr + 0.7152f * cg + 0.0722f * cb
    val core = floatArrayOf(
        enhanceAmbientChannel(cr, coreLuma),
        enhanceAmbientChannel(cg, coreLuma),
        enhanceAmbientChannel(cb, coreLuma)
    )

    val zones = FloatArray(AMBIENT_FOG_ZONES * 3)
    for (z in 0 until AMBIENT_FOG_ZONES) {
        val w = zoneWeight[z]
        val zi = z * 3
        if (w > 0.001f) {
            val zr = zoneSum[zi] / w
            val zg = zoneSum[zi + 1] / w
            val zb = zoneSum[zi + 2] / w
            val luma = 0.2126f * zr + 0.7152f * zg + 0.0722f * zb
            zones[zi] = enhanceAmbientChannel(zr, luma)
            zones[zi + 1] = enhanceAmbientChannel(zg, luma)
            zones[zi + 2] = enhanceAmbientChannel(zb, luma)
        } else {
            zones[zi] = core[0]
            zones[zi + 1] = core[1]
            zones[zi + 2] = core[2]
        }
    }
    return AmbientFogSample(zones = zones, core = core)
}

/**
 * Computes the screen-space visual rectangle of the video frame inside the player container.
 */
fun computeVisualVideoRect(
    containerW: Float,
    containerH: Float,
    boxW: Float,
    boxH: Float,
    videoWidth: Int,
    videoHeight: Int,
    unappliedRotationDeg: Int,
    manualRotationDeg: Int,
    aspectMode: AspectMode,
    zoomScale: Float,
    panOffset: Offset
): Rect {
    val unappliedQuarter = ((((unappliedRotationDeg % 360) + 360) % 360) % 180) != 0
    val natW = (if (unappliedQuarter) videoHeight else videoWidth).toFloat()
    val natH = (if (unappliedQuarter) videoWidth else videoHeight).toFloat()

    val (innerW, innerH) = when {
        (aspectMode == AspectMode.FIT || aspectMode == AspectMode.ORIGINAL) && natW > 0f && natH > 0f && boxW > 0f && boxH > 0f -> {
            val vidRatio = natW / natH
            val boxRatio = boxW / boxH
            if (boxRatio > vidRatio) (boxH * vidRatio) to boxH else boxW to (boxW / vidRatio)
        }
        aspectMode == AspectMode.FILL && natW > 0f && natH > 0f && boxW > 0f && boxH > 0f -> {
            val vidRatio = natW / natH
            val boxRatio = boxW / boxH
            if (boxRatio > vidRatio) boxW to (boxW / vidRatio) else (boxH * vidRatio) to boxH
        }
        else -> boxW to boxH
    }

    val manualQuarter = ((((manualRotationDeg % 360) + 360) % 360) % 180) != 0
    val dispW = (if (manualQuarter) innerH else innerW) * zoomScale
    val dispH = (if (manualQuarter) innerW else innerH) * zoomScale
    val cx = containerW * 0.5f + panOffset.x
    val cy = containerH * 0.5f + panOffset.y
    return Rect(
        left = cx - dispW * 0.5f,
        top = cy - dispH * 0.5f,
        right = cx + dispW * 0.5f,
        bottom = cy + dispH * 0.5f
    )
}

/**
 * Renders a smooth, continuous multi-stop fog aura around [videoRect] using overlapping radial
 * fog plumes sampled from [zones] and diffused into [core] with zero rectangular edges or steps.
 */
fun DrawScope.drawAmbientEdgeFog(
    videoRect: Rect,
    zones: FloatArray,
    core: FloatArray
) {
    if (videoRect.width < 2f || videoRect.height < 2f) return
    if (videoRect.left <= 0f && videoRect.top <= 0f &&
        videoRect.right >= size.width && videoRect.bottom >= size.height
    ) {
        return
    }

    val hw = videoRect.width * 0.5f
    val hh = videoRect.height * 0.5f
    val cx = videoRect.center.x
    val cy = videoRect.center.y
    val spread = (max(size.width, size.height) * 0.34f).coerceIn(160f, 520f)

    // Broad diffused core fog behind the video center to bridge opposing edges smoothly
    val coreColor = Color(
        red = (core[0] / 255f).coerceIn(0f, 1f),
        green = (core[1] / 255f).coerceIn(0f, 1f),
        blue = (core[2] / 255f).coerceIn(0f, 1f)
    )
    val coreRadius = max(hw, hh) + spread * 0.85f
    drawCircle(
        brush = Brush.radialGradient(
            0.0f to coreColor.copy(alpha = 0.14f),
            0.55f to coreColor.copy(alpha = 0.08f),
            0.85f to coreColor.copy(alpha = 0.02f),
            1.0f to Color.Transparent,
            center = Offset(cx, cy),
            radius = coreRadius
        ),
        radius = coreRadius,
        center = Offset(cx, cy)
    )

    val twoPi = (2.0 * PI).toFloat()
    for (z in 0 until AMBIENT_FOG_ZONES) {
        val zi = z * 3
        val theta = (z.toFloat() / AMBIENT_FOG_ZONES) * twoPi
        val ux = cos(theta)
        val uy = sin(theta)

        // Anchor each fog plume slightly inside the video border so plumes overlap seamlessly
        val rectScale = 1f / max(abs(ux) / hw, abs(uy) / hh)
        val anchor = Offset(cx + ux * rectScale * 0.92f, cy + uy * rectScale * 0.92f)

        val r = ((zones[zi] * 0.72f + core[0] * 0.28f) / 255f).coerceIn(0f, 1f)
        val g = ((zones[zi + 1] * 0.72f + core[1] * 0.28f) / 255f).coerceIn(0f, 1f)
        val b = ((zones[zi + 2] * 0.72f + core[2] * 0.28f) / 255f).coerceIn(0f, 1f)
        val plumeColor = Color(red = r, green = g, blue = b)
        val plumeRadius = spread * 0.92f

        drawCircle(
            brush = Brush.radialGradient(
                0.0f to plumeColor.copy(alpha = 0.24f),
                0.34f to plumeColor.copy(alpha = 0.14f),
                0.68f to plumeColor.copy(alpha = 0.045f),
                1.0f to Color.Transparent,
                center = anchor,
                radius = plumeRadius
            ),
            radius = plumeRadius,
            center = anchor
        )
    }
}

private fun zoneBlendedColor(zones: FloatArray, core: FloatArray, zoneIdx: Int): Color {
    val zi = ((zoneIdx % AMBIENT_FOG_ZONES) + AMBIENT_FOG_ZONES) % AMBIENT_FOG_ZONES * 3
    val r = ((zones[zi] * 0.78f + core[0] * 0.22f) / 255f).coerceIn(0f, 1f)
    val g = ((zones[zi + 1] * 0.78f + core[1] * 0.22f) / 255f).coerceIn(0f, 1f)
    val b = ((zones[zi + 2] * 0.78f + core[2] * 0.22f) / 255f).coerceIn(0f, 1f)
    return Color(red = r, green = g, blue = b)
}

/**
 * Draws a subtle inward perimeter ambient bloom along any viewport edge where [videoRect]
 * reaches or nearly reaches the screen border (e.g. 16:9, Fill, Stretch, or zoomed videos).
 */
fun DrawScope.drawAmbientEdgeRim(
    videoRect: Rect,
    zones: FloatArray,
    core: FloatArray
) {
    if (videoRect.width < 2f || videoRect.height < 2f || size.width < 8f || size.height < 8f) return
    val cutoff = (kotlin.math.min(size.width, size.height) * 0.08f).coerceIn(48f, 120f)
    val rimDepth = (kotlin.math.min(size.width, size.height) * 0.14f).coerceIn(56f, 140f)

    val mLeft = (videoRect.left).coerceAtLeast(0f)
    val mRight = (size.width - videoRect.right).coerceAtLeast(0f)
    val mTop = (videoRect.top).coerceAtLeast(0f)
    val mBottom = (size.height - videoRect.bottom).coerceAtLeast(0f)

    // Zone indices: 0 = right, 4 = bottom, 8 = left, 12 = top
    val rightStrength = (1f - mRight / cutoff).coerceIn(0f, 1f)
    if (rightStrength > 0.01f) {
        val c = zoneBlendedColor(zones, core, 0)
        drawRect(
            brush = Brush.horizontalGradient(
                0.0f to Color.Transparent,
                0.65f to c.copy(alpha = 0.07f * rightStrength),
                1.0f to c.copy(alpha = 0.20f * rightStrength),
                startX = (size.width - rimDepth).coerceAtLeast(0f),
                endX = size.width
            ),
            topLeft = Offset((size.width - rimDepth).coerceAtLeast(0f), 0f),
            size = androidx.compose.ui.geometry.Size(rimDepth.coerceAtMost(size.width), size.height)
        )
    }

    val leftStrength = (1f - mLeft / cutoff).coerceIn(0f, 1f)
    if (leftStrength > 0.01f) {
        val c = zoneBlendedColor(zones, core, 8)
        drawRect(
            brush = Brush.horizontalGradient(
                0.0f to c.copy(alpha = 0.20f * leftStrength),
                0.35f to c.copy(alpha = 0.07f * leftStrength),
                1.0f to Color.Transparent,
                startX = 0f,
                endX = rimDepth.coerceAtMost(size.width)
            ),
            topLeft = Offset.Zero,
            size = androidx.compose.ui.geometry.Size(rimDepth.coerceAtMost(size.width), size.height)
        )
    }

    val topStrength = (1f - mTop / cutoff).coerceIn(0f, 1f)
    if (topStrength > 0.01f) {
        val c = zoneBlendedColor(zones, core, 12)
        drawRect(
            brush = Brush.verticalGradient(
                0.0f to c.copy(alpha = 0.20f * topStrength),
                0.35f to c.copy(alpha = 0.07f * topStrength),
                1.0f to Color.Transparent,
                startY = 0f,
                endY = rimDepth.coerceAtMost(size.height)
            ),
            topLeft = Offset.Zero,
            size = androidx.compose.ui.geometry.Size(size.width, rimDepth.coerceAtMost(size.height))
        )
    }

    val bottomStrength = (1f - mBottom / cutoff).coerceIn(0f, 1f)
    if (bottomStrength > 0.01f) {
        val c = zoneBlendedColor(zones, core, 4)
        drawRect(
            brush = Brush.verticalGradient(
                0.0f to Color.Transparent,
                0.65f to c.copy(alpha = 0.07f * bottomStrength),
                1.0f to c.copy(alpha = 0.20f * bottomStrength),
                startY = (size.height - rimDepth).coerceAtLeast(0f),
                endY = size.height
            ),
            topLeft = Offset(0f, (size.height - rimDepth).coerceAtLeast(0f)),
            size = androidx.compose.ui.geometry.Size(size.width, rimDepth.coerceAtMost(size.height))
        )
    }
}
