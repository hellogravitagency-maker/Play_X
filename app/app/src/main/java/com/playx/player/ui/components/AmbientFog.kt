package com.playx.player.ui.components

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.ColorSpace
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.util.Half
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.playx.player.model.AspectMode
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

const val AMBIENT_FOG_ZONES = 16
const val AMBIENT_GRID_COLS = 12
const val AMBIENT_GRID_ROWS = 8
const val AMBIENT_GRID_CELLS = AMBIENT_GRID_COLS * AMBIENT_GRID_ROWS

private const val SAMPLE_W = 24
private const val SAMPLE_H = 16
private const val LIGHTMAP_MAX_SIDE = 128
private const val LIGHTMAP_MIN_SIDE = 40
private const val RIM_MARGIN_CUTOFF = 14f
private const val BLACK_BAR_PIXEL_MAX = 22f

private val SRGB_TO_LINEAR_LUT = FloatArray(256) { i ->
    val x = i / 255f
    if (x <= 0.04045f) x / 12.92f else ((x + 0.055f) / 1.055f).pow(2.4f)
}

private fun srgbU8ToLinear(v: Int): Float = SRGB_TO_LINEAR_LUT[v.coerceIn(0, 255)]

private fun linearToSrgb(c: Float): Float {
    val x = c.coerceIn(0f, 1f)
    return if (x <= 0.0031308f) x * 12.92f else 1.055f * x.pow(1f / 2.4f) - 0.055f
}

private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
    val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

private fun linearLuma(r: Float, g: Float, b: Float): Float =
    0.2126f * r + 0.7152f * g + 0.0722f * b

private fun staticDither(x: Int, y: Int): Float {
    val v = 52.9829189f * ((0.06711056f * x + 0.00583715f * y) % 1f)
    return (v - floor(v)) - 0.5f
}

@androidx.compose.runtime.Immutable
data class AmbientFogSample(
    val zones: FloatArray, // length = AMBIENT_FOG_ZONES * 3 (sRGB 0..255)
    val core: FloatArray,  // length = 3 (sRGB 0..255)
    val grid: FloatArray = FloatArray(AMBIENT_GRID_CELLS * 3), // linear RGB 0..1
    val insets: FloatArray = FloatArray(4), // [left, top, right, bottom] 0..0.4
    val validBounds: Boolean = false
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is AmbientFogSample) return false
        return zones.contentEquals(other.zones) &&
            core.contentEquals(other.core) &&
            grid.contentEquals(other.grid) &&
            insets.contentEquals(other.insets) &&
            validBounds == other.validBounds
    }

    override fun hashCode(): Int {
        var result = zones.contentHashCode()
        result = 31 * result + core.contentHashCode()
        result = 31 * result + grid.contentHashCode()
        result = 31 * result + insets.contentHashCode()
        result = 31 * result + validBounds.hashCode()
        return result
    }
}

fun defaultAmbientFogSample(): AmbientFogSample = AmbientFogSample(
    zones = FloatArray(AMBIENT_FOG_ZONES * 3),
    core = floatArrayOf(0f, 0f, 0f),
    grid = FloatArray(AMBIENT_GRID_CELLS * 3),
    insets = FloatArray(4),
    validBounds = false
)

private fun calibrateLinearRgb(r: Float, g: Float, b: Float, out: FloatArray, outIdx: Int) {
    val y = linearLuma(r, g, b)
    if (y <= 1e-6f) {
        out[outIdx] = 0f
        out[outIdx + 1] = 0f
        out[outIdx + 2] = 0f
        return
    }
    val darkGate = smoothstep(0.0012f, 0.012f, y)
    val maxC = max(r, max(g, b))
    val minC = min(r, min(g, b))
    val sat = (maxC - minC) / max(maxC, 1e-4f)
    val boost = 1f + 0.28f * smoothstep(0.03f, 0.22f, sat)

    val dr = r - y
    val dg = g - y
    val db = b - y
    var scale = boost
    val deltas = floatArrayOf(dr, dg, db)
    for (dc in deltas) {
        val cand = y + dc * scale
        if (cand < 0f && dc < -1e-6f) {
            scale = min(scale, max(0f, -y / dc))
        } else if (cand > 1f && dc > 1e-6f) {
            scale = min(scale, max(0f, (1f - y) / dc))
        }
    }
    val lumaScale = (1f / (1f + 0.26f * y)) * darkGate
    out[outIdx] = ((y + dr * scale) * lumaScale).coerceIn(0f, 1f)
    out[outIdx + 1] = ((y + dg * scale) * lumaScale).coerceIn(0f, 1f)
    out[outIdx + 2] = ((y + db * scale) * lumaScale).coerceIn(0f, 1f)
}

/**
 * Maps normalized displayed screen coords `(su, sv)` back to source pixel ARGB value,
 * honoring mirror, flip, and display rotation.
 */
private fun fetchScreenArgb(
    pixels: IntArray,
    width: Int,
    height: Int,
    su: Float,
    sv: Float,
    mirrorHorizontal: Boolean,
    flipVertical: Boolean,
    normRot: Int
): Int {
    val dx = su - 0.5f
    val dy = sv - 0.5f
    val (dx0, dy0) = when (normRot) {
        90 -> dy to -dx
        180 -> -dx to -dy
        270 -> -dy to dx
        else -> dx to dy
    }
    val fu = (dx0 + 0.5f).coerceIn(0f, 0.9999f)
    val fv = (dy0 + 0.5f).coerceIn(0f, 0.9999f)
    val rawU = if (mirrorHorizontal) 1f - fu else fu
    val rawV = if (flipVertical) 1f - fv else fv
    val px = (rawU * width).toInt().coerceIn(0, width - 1)
    val py = (rawV * height).toInt().coerceIn(0, height - 1)
    return pixels[py * width + px]
}

/**
 * Samples a [AMBIENT_GRID_COLS] x [AMBIENT_GRID_ROWS] calibrated linear-light field from an
 * ARGB pixel buffer, taking mirror/flip/rotation and symmetric baked-in black bars into account.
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
    val normRot = ((rotationDeg % 360) + 360) % 360

    val rowBright = IntArray(SAMPLE_H)
    val rowEdgeMax = FloatArray(SAMPLE_H)
    val colBright = IntArray(SAMPLE_W)
    val colEdgeMax = FloatArray(SAMPLE_W)
    var opaqueCount = 0
    var totalPeak = 0f

    for (iy in 0 until SAMPLE_H) {
        val sv = (iy + 0.5f) / SAMPLE_H
        for (ix in 0 until SAMPLE_W) {
            val su = (ix + 0.5f) / SAMPLE_W
            val argb = fetchScreenArgb(pixels, width, height, su, sv, mirrorHorizontal, flipVertical, normRot)
            val a = (argb ushr 24) and 0xFF
            if (a == 0) continue
            opaqueCount++
            val r = (argb ushr 16) and 0xFF
            val g = (argb ushr 8) and 0xFF
            val b = argb and 0xFF
            val mc = max(r, max(g, b)).toFloat()
            totalPeak = max(totalPeak, mc)
            if (mc > BLACK_BAR_PIXEL_MAX) {
                rowBright[iy]++
                colBright[ix]++
            }
            if (ix < SAMPLE_W / 4 || ix >= (3 * SAMPLE_W) / 4) {
                rowEdgeMax[iy] = max(rowEdgeMax[iy], mc)
            }
            if (iy < SAMPLE_H / 4 || iy >= (3 * SAMPLE_H) / 4) {
                colEdgeMax[ix] = max(colEdgeMax[ix], mc)
            }
        }
    }

    if (opaqueCount == 0) return null

    val insets = FloatArray(4)
    val validBounds = totalPeak > 28f
    if (validBounds) {
        fun isBlackRow(iy: Int): Boolean =
            rowBright[iy].toFloat() / SAMPLE_W <= 0.09f && rowEdgeMax[iy] <= 24f

        fun isBlackCol(ix: Int): Boolean =
            colBright[ix].toFloat() / SAMPLE_H <= 0.09f && colEdgeMax[ix] <= 24f

        val maxBarRows = SAMPLE_H / 3
        var top = 0
        while (top < maxBarRows && isBlackRow(top)) top++
        var bot = 0
        while (bot < maxBarRows && isBlackRow(SAMPLE_H - 1 - bot)) bot++
        if (top >= 1 && bot >= 1 && abs(top - bot) <= 2) {
            insets[1] = top.toFloat() / SAMPLE_H
            insets[3] = bot.toFloat() / SAMPLE_H
        }

        val maxBarCols = SAMPLE_W / 3
        var left = 0
        while (left < maxBarCols && isBlackCol(left)) left++
        var right = 0
        while (right < maxBarCols && isBlackCol(SAMPLE_W - 1 - right)) right++
        if (left >= 1 && right >= 1 && abs(left - right) <= 2) {
            insets[0] = left.toFloat() / SAMPLE_W
            insets[2] = right.toFloat() / SAMPLE_W
        }
    }

    val u0 = insets[0]
    val v0 = insets[1]
    val uw = max(0.25f, 1f - insets[0] - insets[2])
    val vh = max(0.25f, 1f - insets[1] - insets[3])

    val sum = FloatArray(AMBIENT_GRID_CELLS * 3)
    val weight = FloatArray(AMBIENT_GRID_CELLS)

    for (iy in 0 until SAMPLE_H) {
        val ty = (iy + 0.5f) / SAMPLE_H
        val sv = v0 + ty * vh
        val gy = ty * (AMBIENT_GRID_ROWS - 1)
        val y0 = floor(gy).toInt().coerceIn(0, AMBIENT_GRID_ROWS - 1)
        val y1 = min(y0 + 1, AMBIENT_GRID_ROWS - 1)
        val fy = gy - floor(gy)

        for (ix in 0 until SAMPLE_W) {
            val tx = (ix + 0.5f) / SAMPLE_W
            val su = u0 + tx * uw
            val argb = fetchScreenArgb(pixels, width, height, su, sv, mirrorHorizontal, flipVertical, normRot)
            val a = (argb ushr 24) and 0xFF
            if (a == 0) continue

            val r = srgbU8ToLinear((argb ushr 16) and 0xFF)
            val g = srgbU8ToLinear((argb ushr 8) and 0xFF)
            val b = srgbU8ToLinear(argb and 0xFF)

            val gx = tx * (AMBIENT_GRID_COLS - 1)
            val x0 = floor(gx).toInt().coerceIn(0, AMBIENT_GRID_COLS - 1)
            val x1 = min(x0 + 1, AMBIENT_GRID_COLS - 1)
            val fx = gx - floor(gx)

            val c00 = (y0 * AMBIENT_GRID_COLS + x0)
            val c10 = (y0 * AMBIENT_GRID_COLS + x1)
            val c01 = (y1 * AMBIENT_GRID_COLS + x0)
            val c11 = (y1 * AMBIENT_GRID_COLS + x1)
            val w00 = (1f - fx) * (1f - fy)
            val w10 = fx * (1f - fy)
            val w01 = (1f - fx) * fy
            val w11 = fx * fy

            fun accum(cell: Int, cw: Float) {
                val bi = cell * 3
                sum[bi] += r * cw
                sum[bi + 1] += g * cw
                sum[bi + 2] += b * cw
                weight[cell] += cw
            }
            accum(c00, w00)
            accum(c10, w10)
            accum(c01, w01)
            accum(c11, w11)
        }
    }

    val rawGrid = FloatArray(AMBIENT_GRID_CELLS * 3)
    for (i in 0 until AMBIENT_GRID_CELLS) {
        val w = weight[i]
        if (w > 1e-4f) {
            val bi = i * 3
            calibrateLinearRgb(sum[bi] / w, sum[bi + 1] / w, sum[bi + 2] / w, rawGrid, bi)
        }
    }

    // Light 3x3 separable smooth pass
    val tmp = FloatArray(AMBIENT_GRID_CELLS * 3)
    for (y in 0 until AMBIENT_GRID_ROWS) {
        for (x in 0 until AMBIENT_GRID_COLS) {
            val xl = max(0, x - 1)
            val xr = min(AMBIENT_GRID_COLS - 1, x + 1)
            val dst = (y * AMBIENT_GRID_COLS + x) * 3
            val iL = (y * AMBIENT_GRID_COLS + xl) * 3
            val iR = (y * AMBIENT_GRID_COLS + xr) * 3
            for (c in 0 until 3) {
                tmp[dst + c] = 0.18f * rawGrid[iL + c] + 0.64f * rawGrid[dst + c] + 0.18f * rawGrid[iR + c]
            }
        }
    }
    val grid = FloatArray(AMBIENT_GRID_CELLS * 3)
    for (y in 0 until AMBIENT_GRID_ROWS) {
        val yt = max(0, y - 1)
        val yb = min(AMBIENT_GRID_ROWS - 1, y + 1)
        for (x in 0 until AMBIENT_GRID_COLS) {
            val dst = (y * AMBIENT_GRID_COLS + x) * 3
            val iT = (yt * AMBIENT_GRID_COLS + x) * 3
            val iB = (yb * AMBIENT_GRID_COLS + x) * 3
            for (c in 0 until 3) {
                grid[dst + c] = 0.18f * tmp[iT + c] + 0.64f * tmp[dst + c] + 0.18f * tmp[iB + c]
            }
        }
    }

    // Derive legacy sRGB perimeter zones and core summary cleanly from calibrated linear grid.
    val zones = FloatArray(AMBIENT_FOG_ZONES * 3)
    val twoPi = (2.0 * PI).toFloat()
    val tmpRgb = FloatArray(3)
    for (z in 0 until AMBIENT_FOG_ZONES) {
        val theta = (z.toFloat() / AMBIENT_FOG_ZONES) * twoPi
        val ux = cos(theta)
        val uy = sin(theta)
        val maxA = max(abs(ux), abs(uy)).coerceAtLeast(1e-4f)
        val u = (0.5f + 0.5f * (ux / maxA)).coerceIn(0f, 1f)
        val v = (0.5f + 0.5f * (uy / maxA)).coerceIn(0f, 1f)
        sampleGridBilinear(grid, u, v, tmpRgb)
        val zi = z * 3
        zones[zi] = linearToSrgb(tmpRgb[0]) * 255f
        zones[zi + 1] = linearToSrgb(tmpRgb[1]) * 255f
        zones[zi + 2] = linearToSrgb(tmpRgb[2]) * 255f
    }

    var cr = 0f
    var cg = 0f
    var cb = 0f
    for (i in 0 until AMBIENT_GRID_CELLS) {
        val bi = i * 3
        cr += grid[bi]
        cg += grid[bi + 1]
        cb += grid[bi + 2]
    }
    val inv = 1f / AMBIENT_GRID_CELLS
    val core = floatArrayOf(
        linearToSrgb(cr * inv) * 255f,
        linearToSrgb(cg * inv) * 255f,
        linearToSrgb(cb * inv) * 255f
    )

    return AmbientFogSample(zones = zones, core = core, grid = grid, insets = insets, validBounds = validBounds)
}

/**
 * Critically damped spring step (`damping_ratio = 1.0`, zero overshoot, continuous velocity).
 */
fun stepCriticallyDamped(
    pos: FloatArray,
    vel: FloatArray,
    target: FloatArray,
    count: Int,
    dt: Float,
    responseSecs: Float
): Boolean {
    val omega = (2.0 * PI).toFloat() / max(responseSecs, 0.08f)
    val k = omega * omega
    val c = 2f * omega
    val h = dt * 0.5f
    var moving = false
    for (i in 0 until count) {
        var p = pos[i]
        var v = vel[i]
        val t = target[i]
        for (step in 0 until 2) {
            val acc = (t - p) * k - v * c
            v += acc * h
            p += v * h
        }
        if (abs(t - p) < 0.0005f && abs(v) < 0.003f) {
            pos[i] = t
            vel[i] = 0f
        } else {
            pos[i] = p
            vel[i] = v
            moving = true
        }
    }
    return moving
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

private fun sampleGridBilinear(grid: FloatArray, u: Float, v: Float, out: FloatArray) {
    val gx = u.coerceIn(0f, 1f) * (AMBIENT_GRID_COLS - 1)
    val gy = v.coerceIn(0f, 1f) * (AMBIENT_GRID_ROWS - 1)
    val x0 = floor(gx).toInt().coerceIn(0, AMBIENT_GRID_COLS - 1)
    val x1 = min(x0 + 1, AMBIENT_GRID_COLS - 1)
    val y0 = floor(gy).toInt().coerceIn(0, AMBIENT_GRID_ROWS - 1)
    val y1 = min(y0 + 1, AMBIENT_GRID_ROWS - 1)
    val fx = gx - floor(gx)
    val fy = gy - floor(gy)

    val i00 = (y0 * AMBIENT_GRID_COLS + x0) * 3
    val i10 = (y0 * AMBIENT_GRID_COLS + x1) * 3
    val i01 = (y1 * AMBIENT_GRID_COLS + x0) * 3
    val i11 = (y1 * AMBIENT_GRID_COLS + x1) * 3
    val w00 = (1f - fx) * (1f - fy)
    val w10 = fx * (1f - fy)
    val w01 = (1f - fx) * fy
    val w11 = fx * fy
    for (c in 0 until 3) {
        out[c] = grid[i00 + c] * w00 + grid[i10 + c] * w10 + grid[i01 + c] * w01 + grid[i11 + c] * w11
    }
}

private fun insetRect(r: Rect, insets: FloatArray): Rect {
    val w = r.width
    val h = r.height
    val cx = r.center.x
    val cy = r.center.y
    val left = min(r.left + w * insets[0], cx - 2f)
    val right = max(r.right - w * insets[2], cx + 2f)
    val top = min(r.top + h * insets[1], cy - 2f)
    val bottom = max(r.bottom - h * insets[3], cy + 2f)
    return Rect(left, top, right, bottom)
}

internal fun lightmapDims(w: Float, h: Float): Pair<Int, Int> {
    val sw = max(w, 1f)
    val sh = max(h, 1f)
    return if (sw >= sh) {
        val gh = (LIGHTMAP_MAX_SIDE * (sh / sw)).roundToInt().coerceIn(LIGHTMAP_MIN_SIDE, LIGHTMAP_MAX_SIDE)
        LIGHTMAP_MAX_SIDE to gh
    } else {
        val gw = (LIGHTMAP_MAX_SIDE * (sw / sh)).roundToInt().coerceIn(LIGHTMAP_MIN_SIDE, LIGHTMAP_MAX_SIDE)
        gw to LIGHTMAP_MAX_SIDE
    }
}

private val GAUSS_K = floatArrayOf(0.12f, 0.22f, 0.32f, 0.22f, 0.12f)

private fun blurChannels(buf: FloatArray, tmp: FloatArray, w: Int, h: Int, channels: Int, passes: Int) {
    for (pass in 0 until passes) {
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                val dst = (row + x) * channels
                for (c in 0 until channels) tmp[dst + c] = 0f
                for (ki in 0 until 5) {
                    val sx = (x + ki - 2).coerceIn(0, w - 1)
                    val src = (row + sx) * channels
                    val kw = GAUSS_K[ki]
                    for (c in 0 until channels) {
                        tmp[dst + c] += buf[src + c] * kw
                    }
                }
            }
        }
        for (y in 0 until h) {
            for (x in 0 until w) {
                val dst = (y * w + x) * channels
                for (c in 0 until channels) buf[dst + c] = 0f
                for (ki in 0 until 5) {
                    val sy = (y + ki - 2).coerceIn(0, h - 1)
                    val src = (sy * w + x) * channels
                    val kw = GAUSS_K[ki]
                    for (c in 0 until channels) {
                        buf[dst + c] += tmp[src + c] * kw
                    }
                }
            }
        }
    }
}

private fun dualGaussianFalloff(dist: Float, spread: Float): Float {
    val nd = dist / max(spread, 1f)
    if (nd > 2.8f) return 0f
    return 0.68f * exp(-3.4f * nd * nd) + 0.32f * exp(-1.15f * nd * nd)
}

/**
 * Synthesizes opaque black-backed ARGB pixels (`0xFFRRGGBB`) for the Gaussian-diffused
 * behind-video light field (zero contour banding, zero polygon seams).
 */
fun renderAmbientGlowArgb(
    canvasW: Float,
    canvasH: Float,
    videoRect: Rect,
    grid: FloatArray,
    insets: FloatArray,
    vis: Float,
    outArgb: IntArray,
    linBuf: FloatArray,
    tmpBuf: FloatArray
): Pair<Int, Int>? {
    if (canvasW < 4f || canvasH < 4f || videoRect.width < 2f || videoRect.height < 2f || vis <= 0.002f) {
        return null
    }
    if (videoRect.left <= 0f && videoRect.top <= 0f && videoRect.right >= canvasW && videoRect.bottom >= canvasH) {
        return null
    }
    val (gw, gh) = lightmapDims(canvasW, canvasH)
    if (outArgb.size < gw * gh || linBuf.size < gw * gh * 3 || tmpBuf.size < gw * gh * 3) return null

    val active = insetRect(videoRect, insets)
    val aw = max(active.width, 1f)
    val ah = max(active.height, 1f)
    val spread = (max(canvasW, canvasH) * 0.28f).coerceIn(150f, 440f)
    val gain = 0.145f * vis.coerceIn(0f, 1f)
    val rgb = FloatArray(3)

    linBuf.fill(0f, 0, gw * gh * 3)
    for (iy in 0 until gh) {
        val py = ((iy + 0.5f) / gh) * canvasH
        val dy = max(0f, max(active.top - py, py - active.bottom))
        val v = ((py - active.top) / ah).coerceIn(0f, 1f)
        for (ix in 0 until gw) {
            val px = ((ix + 0.5f) / gw) * canvasW
            val dx = max(0f, max(active.left - px, px - active.right))
            val dist = sqrt(dx * dx + dy * dy)
            val falloff = dualGaussianFalloff(dist, spread)
            if (falloff > 1e-4f) {
                val u = ((px - active.left) / aw).coerceIn(0f, 1f)
                sampleGridBilinear(grid, u, v, rgb)
                val s = falloff * gain
                val idx = (iy * gw + ix) * 3
                linBuf[idx] = rgb[0] * s
                linBuf[idx + 1] = rgb[1] * s
                linBuf[idx + 2] = rgb[2] * s
            }
        }
    }

    blurChannels(linBuf, tmpBuf, gw, gh, 3, 2)

    for (iy in 0 until gh) {
        for (ix in 0 until gw) {
            val pIdx = iy * gw + ix
            val bi = pIdx * 3
            val lr = linBuf[bi]
            val lg = linBuf[bi + 1]
            val lb = linBuf[bi + 2]
            if (lr <= 1e-5f && lg <= 1e-5f && lb <= 1e-5f) {
                outArgb[pIdx] = 0xFF000000.toInt()
            } else {
                val d = staticDither(ix, iy) * 1.15f
                val r = (linearToSrgb(lr) * 255f + d).roundToInt().coerceIn(0, 255)
                val g = (linearToSrgb(lg) * 255f + d).roundToInt().coerceIn(0, 255)
                val b = (linearToSrgb(lb) * 255f + d).roundToInt().coerceIn(0, 255)
                outArgb[pIdx] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
    }
    return gw to gh
}

/**
 * Synthesizes straight-ARGB (`0xAARRGGBB`) pixels for a slim bezel reflection only on edges
 * flush against the viewport border (`margin < 14px`) or inside detected baked-in black bars.
 * Returns `null` when margins exist and no baked bars are present (video stays 100% untouched).
 */
fun renderAmbientRimArgb(
    canvasW: Float,
    canvasH: Float,
    videoRect: Rect,
    grid: FloatArray,
    insets: FloatArray,
    vis: Float,
    outArgb: IntArray,
    premulBuf: FloatArray,
    tmpBuf: FloatArray
): Triple<Rect, Int, Int>? {
    val paintLeft = max(0f, videoRect.left)
    val paintTop = max(0f, videoRect.top)
    val paintRight = min(canvasW, videoRect.right)
    val paintBottom = min(canvasH, videoRect.bottom)
    val paintW = paintRight - paintLeft
    val paintH = paintBottom - paintTop
    if (paintW < 8f || paintH < 8f || vis <= 0.005f) return null

    val mLeft = max(0f, videoRect.left)
    val mRight = max(0f, canvasW - videoRect.right)
    val mTop = max(0f, videoRect.top)
    val mBottom = max(0f, canvasH - videoRect.bottom)

    val flushL = mLeft < RIM_MARGIN_CUTOFF && insets[0] <= 0.03f
    val flushR = mRight < RIM_MARGIN_CUTOFF && insets[2] <= 0.03f
    val flushT = mTop < RIM_MARGIN_CUTOFF && insets[1] <= 0.03f
    val flushB = mBottom < RIM_MARGIN_CUTOFF && insets[3] <= 0.03f
    val hasBars = insets[0] > 0.03f || insets[1] > 0.03f || insets[2] > 0.03f || insets[3] > 0.03f
    if (!flushL && !flushR && !flushT && !flushB && !hasBars) return null

    val (rw, rh) = lightmapDims(paintW, paintH)
    if (outArgb.size < rw * rh || premulBuf.size < rw * rh * 4 || tmpBuf.size < rw * rh * 4) return null

    val active = insetRect(videoRect, insets)
    val aw = max(active.width, 1f)
    val ah = max(active.height, 1f)
    val spread = (max(canvasW, canvasH) * 0.28f).coerceIn(150f, 440f)
    val rimDepth = (min(canvasW, canvasH) * 0.044f).coerceIn(18f, 36f)

    val sL = if (flushL) (1f - mLeft / RIM_MARGIN_CUTOFF).coerceIn(0f, 1f) else 0f
    val sR = if (flushR) (1f - mRight / RIM_MARGIN_CUTOFF).coerceIn(0f, 1f) else 0f
    val sT = if (flushT) (1f - mTop / RIM_MARGIN_CUTOFF).coerceIn(0f, 1f) else 0f
    val sB = if (flushB) (1f - mBottom / RIM_MARGIN_CUTOFF).coerceIn(0f, 1f) else 0f

    fun edgeW(dIn: Float, strength: Float): Float {
        if (strength <= 0f || dIn >= rimDepth) return 0f
        return (1f - dIn / rimDepth).pow(2.8f) * strength
    }

    premulBuf.fill(0f, 0, rw * rh * 4)
    val rgb = FloatArray(3)
    val vClamp = vis.coerceIn(0f, 1f)

    for (iy in 0 until rh) {
        val py = paintTop + ((iy + 0.5f) / rh) * paintH
        val dyBar = max(0f, max(active.top - py, py - active.bottom))
        val v = ((py - active.top) / ah).coerceIn(0f, 1f)
        for (ix in 0 until rw) {
            val px = paintLeft + ((ix + 0.5f) / rw) * paintW
            val dxBar = max(0f, max(active.left - px, px - active.right))
            val u = ((px - active.left) / aw).coerceIn(0f, 1f)

            if (dxBar > 0f || dyBar > 0f) {
                val dist = sqrt(dxBar * dxBar + dyBar * dyBar)
                val falloff = dualGaussianFalloff(dist, spread)
                if (falloff > 1e-4f) {
                    sampleGridBilinear(grid, u, v, rgb)
                    val lumGate = smoothstep(0.004f, 0.04f, linearLuma(rgb[0], rgb[1], rgb[2]))
                    val s = falloff * 0.145f * vClamp * lumGate
                    val pr = linearToSrgb((rgb[0] * s).coerceIn(0f, 1f))
                    val pg = linearToSrgb((rgb[1] * s).coerceIn(0f, 1f))
                    val pb = linearToSrgb((rgb[2] * s).coerceIn(0f, 1f))
                    val a = max(pr, max(pg, pb)).coerceIn(0f, 1f)
                    val bi = (iy * rw + ix) * 4
                    premulBuf[bi] = pr
                    premulBuf[bi + 1] = pg
                    premulBuf[bi + 2] = pb
                    premulBuf[bi + 3] = a
                }
            } else {
                val wl = edgeW(max(0f, px - paintLeft), sL)
                val wr = edgeW(max(0f, paintRight - px), sR)
                val wt = edgeW(max(0f, py - paintTop), sT)
                val wb = edgeW(max(0f, paintBottom - py), sB)
                val bezel = 1f - (1f - wl) * (1f - wr) * (1f - wt) * (1f - wb)
                if (bezel > 1e-3f) {
                    sampleGridBilinear(grid, u, v, rgb)
                    val lumGate = smoothstep(0.008f, 0.12f, linearLuma(rgb[0], rgb[1], rgb[2]))
                    val a = (0.105f * bezel * vClamp * lumGate).coerceIn(0f, 0.13f)
                    val sr = linearToSrgb(rgb[0])
                    val sg = linearToSrgb(rgb[1])
                    val sb = linearToSrgb(rgb[2])
                    val bi = (iy * rw + ix) * 4
                    premulBuf[bi] = sr * a
                    premulBuf[bi + 1] = sg * a
                    premulBuf[bi + 2] = sb * a
                    premulBuf[bi + 3] = a
                }
            }
        }
    }

    blurChannels(premulBuf, tmpBuf, rw, rh, 4, 1)

    var anyVisible = false
    for (iy in 0 until rh) {
        for (ix in 0 until rw) {
            val pIdx = iy * rw + ix
            val bi = pIdx * 4
            val pa = premulBuf[bi + 3]
            val d = staticDither(ix, iy) * 0.75f
            val a = (pa * 255f + d).roundToInt().coerceIn(0, 255)
            if (a == 0 || pa <= 1e-5f) {
                outArgb[pIdx] = 0
            } else {
                anyVisible = true
                val invA = 1f / pa
                val r = ((premulBuf[bi] * invA).coerceIn(0f, 1f) * 255f + d).roundToInt().coerceIn(0, 255)
                val g = ((premulBuf[bi + 1] * invA).coerceIn(0f, 1f) * 255f + d).roundToInt().coerceIn(0, 255)
                val b = ((premulBuf[bi + 2] * invA).coerceIn(0f, 1f) * 255f + d).roundToInt().coerceIn(0, 255)
                outArgb[pIdx] = (a shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
    }

    return if (anyVisible) Triple(Rect(paintLeft, paintTop, paintRight, paintBottom), rw, rh) else null
}

/**
 * Zero-allocation dual-buffered Android Bitmap/ImageBitmap pool for rendering smooth GPU-filtered
 * ambient lightmaps inside Jetpack Compose `Canvas`.
 */
class AmbientLightmapRenderer(
    private val forceCpu: Boolean = false
) {
    private val maxPixels = LIGHTMAP_MAX_SIDE * LIGHTMAP_MAX_SIDE
    private val argbScratch = IntArray(maxPixels)
    private val linScratch = FloatArray(maxPixels * 4)
    private val tmpScratch = FloatArray(maxPixels * 4)

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private class AgslPipeline {
        private val gridBitmap: Bitmap = Bitmap.createBitmap(
            AMBIENT_GRID_COLS,
            AMBIENT_GRID_ROWS,
            Bitmap.Config.RGBA_F16,
            true,
            ColorSpace.get(ColorSpace.Named.EXTENDED_SRGB)
        )
        private val gridBuffer: ByteBuffer = ByteBuffer
            .allocateDirect(AMBIENT_GRID_CELLS * 8)
            .order(ByteOrder.nativeOrder())
        private val gridShader = BitmapShader(
            gridBitmap,
            Shader.TileMode.CLAMP,
            Shader.TileMode.CLAMP
        )
        private val glowShader = RuntimeShader(GLOW_AGSL)
        private val rimShader = RuntimeShader(RIM_AGSL)
        private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            isDither = true
            shader = glowShader
        }
        private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            isDither = true
            shader = rimShader
        }
        private var lastGridSig = Long.MIN_VALUE

        @SuppressLint("HalfFloat")
        fun uploadGridIfNeeded(grid: FloatArray, sig: Long) {
            if (lastGridSig == sig) return
            gridBuffer.clear()
            for (i in 0 until AMBIENT_GRID_CELLS) {
                val base = i * 3
                val sr = linearToSrgb(grid[base].coerceIn(0f, 1f))
                val sg = linearToSrgb(grid[base + 1].coerceIn(0f, 1f))
                val sb = linearToSrgb(grid[base + 2].coerceIn(0f, 1f))
                gridBuffer.putShort(Half.toHalf(sr))
                gridBuffer.putShort(Half.toHalf(sg))
                gridBuffer.putShort(Half.toHalf(sb))
                gridBuffer.putShort(ONE_HALF)
            }
            gridBuffer.rewind()
            gridBitmap.copyPixelsFromBuffer(gridBuffer)
            lastGridSig = sig
        }

        fun drawGlow(
            scope: DrawScope,
            cw: Float,
            ch: Float,
            videoRect: Rect,
            grid: FloatArray,
            insets: FloatArray,
            vis: Float,
            gridSig: Long
        ) {
            if (cw < 4f || ch < 4f || videoRect.width < 2f || videoRect.height < 2f || vis <= 0.002f) {
                return
            }
            if (videoRect.left <= 0f && videoRect.top <= 0f && videoRect.right >= cw && videoRect.bottom >= ch) {
                return
            }
            val (gw, gh) = lightmapDims(cw, ch)
            val active = insetRect(videoRect, insets)
            val aw = max(active.width, 1f)
            val ah = max(active.height, 1f)
            val spread = (max(cw, ch) * 0.28f).coerceIn(150f, 440f)
            val gain = 0.145f * vis.coerceIn(0f, 1f)

            uploadGridIfNeeded(grid, gridSig)
            glowShader.setInputShader("uGrid", gridShader)
            glowShader.setFloatUniform("uCanvas", cw, ch)
            glowShader.setFloatUniform("uActive", active.left, active.top, active.right, active.bottom)
            glowShader.setFloatUniform("uActiveSize", aw, ah)
            glowShader.setFloatUniform("uStep", cw / gw.toFloat(), ch / gh.toFloat())
            glowShader.setFloatUniform("uSpread", spread)
            glowShader.setFloatUniform("uGain", gain)
            glowPaint.shader = glowShader

            scope.drawIntoCanvas { canvas ->
                canvas.nativeCanvas.drawRect(0f, 0f, cw, ch, glowPaint)
            }
        }

        fun drawRim(
            scope: DrawScope,
            cw: Float,
            ch: Float,
            videoRect: Rect,
            grid: FloatArray,
            insets: FloatArray,
            vis: Float,
            gridSig: Long
        ) {
            val paintLeft = max(0f, videoRect.left)
            val paintTop = max(0f, videoRect.top)
            val paintRight = min(cw, videoRect.right)
            val paintBottom = min(ch, videoRect.bottom)
            val paintW = paintRight - paintLeft
            val paintH = paintBottom - paintTop
            if (paintW < 8f || paintH < 8f || vis <= 0.005f) return

            val mLeft = max(0f, videoRect.left)
            val mRight = max(0f, cw - videoRect.right)
            val mTop = max(0f, videoRect.top)
            val mBottom = max(0f, ch - videoRect.bottom)

            val flushL = mLeft < RIM_MARGIN_CUTOFF && insets[0] <= 0.03f
            val flushR = mRight < RIM_MARGIN_CUTOFF && insets[2] <= 0.03f
            val flushT = mTop < RIM_MARGIN_CUTOFF && insets[1] <= 0.03f
            val flushB = mBottom < RIM_MARGIN_CUTOFF && insets[3] <= 0.03f
            val hasBars = insets[0] > 0.03f || insets[1] > 0.03f || insets[2] > 0.03f || insets[3] > 0.03f
            if (!flushL && !flushR && !flushT && !flushB && !hasBars) return

            val (rw, rh) = lightmapDims(paintW, paintH)
            val active = insetRect(videoRect, insets)
            val aw = max(active.width, 1f)
            val ah = max(active.height, 1f)
            val spread = (max(cw, ch) * 0.28f).coerceIn(150f, 440f)
            val rimDepth = (min(cw, ch) * 0.044f).coerceIn(18f, 36f)
            val sL = if (flushL) (1f - mLeft / RIM_MARGIN_CUTOFF).coerceIn(0f, 1f) else 0f
            val sR = if (flushR) (1f - mRight / RIM_MARGIN_CUTOFF).coerceIn(0f, 1f) else 0f
            val sT = if (flushT) (1f - mTop / RIM_MARGIN_CUTOFF).coerceIn(0f, 1f) else 0f
            val sB = if (flushB) (1f - mBottom / RIM_MARGIN_CUTOFF).coerceIn(0f, 1f) else 0f

            uploadGridIfNeeded(grid, gridSig)
            rimShader.setInputShader("uGrid", gridShader)
            rimShader.setFloatUniform("uPaint", paintLeft, paintTop, paintRight, paintBottom)
            rimShader.setFloatUniform("uActive", active.left, active.top, active.right, active.bottom)
            rimShader.setFloatUniform("uActiveSize", aw, ah)
            rimShader.setFloatUniform("uStrength", sL, sR, sT, sB)
            rimShader.setFloatUniform("uRimStep", paintW / rw.toFloat(), paintH / rh.toFloat())
            rimShader.setFloatUniform("uSpread", spread)
            rimShader.setFloatUniform("uRimDepth", rimDepth)
            rimShader.setFloatUniform("uVisClamp", vis.coerceIn(0f, 1f))
            rimPaint.shader = rimShader

            scope.drawIntoCanvas { canvas ->
                canvas.nativeCanvas.drawRect(paintLeft, paintTop, paintRight, paintBottom, rimPaint)
            }
        }

        fun release() {
            if (!gridBitmap.isRecycled) gridBitmap.recycle()
            lastGridSig = Long.MIN_VALUE
        }
    }

    private var agslPipeline: AgslPipeline? =
        if (!forceCpu && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) AgslPipeline() else null

    internal val isUsingGpuShader: Boolean
        get() = agslPipeline != null

    private class LayerSlot {
        var bitmaps = arrayOfNulls<Bitmap>(2)
        var images = arrayOfNulls<ImageBitmap>(2)
        var w = 0
        var h = 0
        var active = 0
        var lastSig = Long.MIN_VALUE

        fun acquire(reqW: Int, reqH: Int): Pair<Bitmap, ImageBitmap> {
            if (w != reqW || h != reqH || bitmaps[0] == null || bitmaps[0]?.isRecycled == true) {
                recycle()
                for (i in 0..1) {
                    val bmp = Bitmap.createBitmap(reqW, reqH, Bitmap.Config.ARGB_8888)
                    bitmaps[i] = bmp
                    images[i] = bmp.asImageBitmap()
                }
                w = reqW
                h = reqH
                active = 0
            }
            active = 1 - active
            return bitmaps[active]!! to images[active]!!
        }

        fun current(): ImageBitmap? = images[active]?.takeIf { bitmaps[active]?.isRecycled == false }

        fun recycle() {
            for (i in 0..1) {
                bitmaps[i]?.let { if (!it.isRecycled) it.recycle() }
                bitmaps[i] = null
                images[i] = null
            }
            w = 0
            h = 0
            lastSig = Long.MIN_VALUE
        }
    }

    private val glowLayer = LayerSlot()
    private val rimLayer = LayerSlot()
    private var lastRimRect: Rect? = null

    fun drawGlow(
        scope: DrawScope,
        videoRect: Rect,
        grid: FloatArray,
        insets: FloatArray,
        vis: Float,
        tick: Int
    ) {
        val cw = scope.size.width
        val ch = scope.size.height
        val sig = layoutSig(cw, ch, videoRect, tick)
        val gpu = agslPipeline
        if (gpu != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gpu.drawGlow(scope, cw, ch, videoRect, grid, insets, vis, sig)
            return
        }
        if (glowLayer.lastSig != sig || glowLayer.current() == null) {
            val dims = renderAmbientGlowArgb(cw, ch, videoRect, grid, insets, vis, argbScratch, linScratch, tmpScratch)
                ?: return
            val (gw, gh) = dims
            val (bmp, img) = glowLayer.acquire(gw, gh)
            bmp.setPixels(argbScratch, 0, gw, 0, 0, gw, gh)
            glowLayer.lastSig = sig
            scope.drawImage(
                image = img,
                srcOffset = IntOffset.Zero,
                srcSize = IntSize(gw, gh),
                dstOffset = IntOffset.Zero,
                dstSize = IntSize(cw.roundToInt(), ch.roundToInt()),
                filterQuality = FilterQuality.High
            )
            return
        }
        val img = glowLayer.current() ?: return
        scope.drawImage(
            image = img,
            srcOffset = IntOffset.Zero,
            srcSize = IntSize(glowLayer.w, glowLayer.h),
            dstOffset = IntOffset.Zero,
            dstSize = IntSize(cw.roundToInt(), ch.roundToInt()),
            filterQuality = FilterQuality.High
        )
    }

    fun drawRim(
        scope: DrawScope,
        videoRect: Rect,
        grid: FloatArray,
        insets: FloatArray,
        vis: Float,
        tick: Int
    ) {
        val cw = scope.size.width
        val ch = scope.size.height
        val sig = layoutSig(cw, ch, videoRect, tick)
        val gpu = agslPipeline
        if (gpu != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gpu.drawRim(scope, cw, ch, videoRect, grid, insets, vis, sig)
            return
        }
        if (rimLayer.lastSig != sig) {
            val res = renderAmbientRimArgb(cw, ch, videoRect, grid, insets, vis, argbScratch, linScratch, tmpScratch)
            rimLayer.lastSig = sig
            if (res == null) {
                lastRimRect = null
                return
            }
            val (rect, rw, rh) = res
            val (bmp, img) = rimLayer.acquire(rw, rh)
            bmp.setPixels(argbScratch, 0, rw, 0, 0, rw, rh)
            lastRimRect = rect
            scope.drawImage(
                image = img,
                srcOffset = IntOffset.Zero,
                srcSize = IntSize(rw, rh),
                dstOffset = IntOffset(rect.left.roundToInt(), rect.top.roundToInt()),
                dstSize = IntSize(rect.width.roundToInt(), rect.height.roundToInt()),
                filterQuality = FilterQuality.High
            )
            return
        }
        val rect = lastRimRect ?: return
        val img = rimLayer.current() ?: return
        scope.drawImage(
            image = img,
            srcOffset = IntOffset.Zero,
            srcSize = IntSize(rimLayer.w, rimLayer.h),
            dstOffset = IntOffset(rect.left.roundToInt(), rect.top.roundToInt()),
            dstSize = IntSize(rect.width.roundToInt(), rect.height.roundToInt()),
            filterQuality = FilterQuality.High
        )
    }

    fun release() {
        glowLayer.recycle()
        rimLayer.recycle()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            agslPipeline?.release()
        }
        agslPipeline = null
        lastRimRect = null
    }

    private fun layoutSig(cw: Float, ch: Float, v: Rect, tick: Int): Long {
        var h = tick.toLong()
        h = h * 31 + (cw * 2f).roundToInt()
        h = h * 31 + (ch * 2f).roundToInt()
        h = h * 31 + (v.left * 2f).roundToInt()
        h = h * 31 + (v.top * 2f).roundToInt()
        h = h * 31 + (v.right * 2f).roundToInt()
        h = h * 31 + (v.bottom * 2f).roundToInt()
        return h
    }

    companion object {
        private val ONE_HALF: Short = Half.toHalf(1.0f)

        private const val SHARED_AGSL_HELPERS = """
            uniform shader uGrid;

            float3 srgbToLinear3(float3 c) {
                float3 lo = c / 12.92;
                float3 hi = pow(clamp((c + 0.055) / 1.055, 0.0, 1.0), float3(2.4));
                return mix(lo, hi, step(float3(0.04045), c));
            }

            float3 linearToSrgb3(float3 c) {
                float3 x = clamp(c, 0.0, 1.0);
                float3 lo = x * 12.92;
                float3 hi = 1.055 * pow(x, float3(1.0 / 2.4)) - 0.055;
                return mix(lo, hi, step(float3(0.0031308), x));
            }

            float3 sampleGridBilinear(float u, float v) {
                float gx = clamp(u, 0.0, 1.0) * 11.0;
                float gy = clamp(v, 0.0, 1.0) * 7.0;
                float x0 = floor(gx);
                float y0 = floor(gy);
                float x1 = min(x0 + 1.0, 11.0);
                float y1 = min(y0 + 1.0, 7.0);
                float fx = gx - x0;
                float fy = gy - y0;
                float3 c00 = srgbToLinear3(clamp(uGrid.eval(float2(x0 + 0.5, y0 + 0.5)).rgb, 0.0, 1.0));
                float3 c10 = srgbToLinear3(clamp(uGrid.eval(float2(x1 + 0.5, y0 + 0.5)).rgb, 0.0, 1.0));
                float3 c01 = srgbToLinear3(clamp(uGrid.eval(float2(x0 + 0.5, y1 + 0.5)).rgb, 0.0, 1.0));
                float3 c11 = srgbToLinear3(clamp(uGrid.eval(float2(x1 + 0.5, y1 + 0.5)).rgb, 0.0, 1.0));
                return mix(mix(c00, c10, fx), mix(c01, c11, fx), fy);
            }

            float dualGaussianFalloff(float dist, float spread) {
                float nd = dist / max(spread, 1.0);
                if (nd > 2.8) return 0.0;
                return 0.68 * exp(-3.4 * nd * nd) + 0.32 * exp(-1.15 * nd * nd);
            }

            float staticDither(float2 p) {
                float v = 52.9829189 * fract(0.06711056 * p.x + 0.00583715 * p.y);
                return fract(v) - 0.5;
            }
        """

        private const val GLOW_AGSL = SHARED_AGSL_HELPERS + """
            uniform float2 uCanvas;
            uniform float4 uActive;
            uniform float2 uActiveSize;
            uniform float2 uStep;
            uniform float uSpread;
            uniform float uGain;

            float3 evalGlowLinear(float2 p) {
                float2 clampedP = clamp(p, 0.5 * uStep, max(0.5 * uStep, uCanvas - 0.5 * uStep));
                float dx = max(0.0, max(uActive.x - clampedP.x, clampedP.x - uActive.z));
                float dy = max(0.0, max(uActive.y - clampedP.y, clampedP.y - uActive.w));
                float falloff = dualGaussianFalloff(sqrt(dx * dx + dy * dy), uSpread);
                if (falloff <= 1e-4) return float3(0.0);
                float u = clamp((clampedP.x - uActive.x) / uActiveSize.x, 0.0, 1.0);
                float v = clamp((clampedP.y - uActive.y) / uActiveSize.y, 0.0, 1.0);
                return sampleGridBilinear(u, v) * (falloff * uGain);
            }

            half4 main(float2 fragCoord) {
                float3 acc = float3(0.0);
                for (int iy = -2; iy <= 2; iy++) {
                    float wy = (iy == 0) ? 0.384 : ((iy == -1 || iy == 1) ? 0.242 : 0.066);
                    float oy = float(iy) * 1.65 * uStep.y;
                    for (int ix = -2; ix <= 2; ix++) {
                        float wx = (ix == 0) ? 0.384 : ((ix == -1 || ix == 1) ? 0.242 : 0.066);
                        float ox = float(ix) * 1.65 * uStep.x;
                        acc += evalGlowLinear(fragCoord + float2(ox, oy)) * (wx * wy);
                    }
                }
                if (acc.r <= 1e-5 && acc.g <= 1e-5 && acc.b <= 1e-5) {
                    return half4(0.0, 0.0, 0.0, 1.0);
                }
                float d = staticDither(fragCoord) * (1.15 / 255.0);
                float3 srgb = clamp(linearToSrgb3(acc) + d, 0.0, 1.0);
                return half4(srgb, 1.0);
            }
        """

        private const val RIM_AGSL = SHARED_AGSL_HELPERS + """
            uniform float4 uPaint;
            uniform float4 uActive;
            uniform float2 uActiveSize;
            uniform float4 uStrength;
            uniform float2 uRimStep;
            uniform float uSpread;
            uniform float uRimDepth;
            uniform float uVisClamp;

            float edgeWeight(float dIn, float strength) {
                if (strength <= 0.0 || dIn >= uRimDepth) return 0.0;
                return pow(1.0 - dIn / max(uRimDepth, 1.0), 2.8) * strength;
            }

            float4 evalRimPremul(float2 p) {
                float2 clampedP = clamp(p, uPaint.xy + 0.5 * uRimStep, max(uPaint.xy + 0.5 * uRimStep, uPaint.zw - 0.5 * uRimStep));
                float dxSigned = max(uActive.x - clampedP.x, clampedP.x - uActive.z);
                float dySigned = max(uActive.y - clampedP.y, clampedP.y - uActive.w);
                float dxBar = max(0.0, dxSigned);
                float dyBar = max(0.0, dySigned);
                float u = clamp((clampedP.x - uActive.x) / uActiveSize.x, 0.0, 1.0);
                float v = clamp((clampedP.y - uActive.y) / uActiveSize.y, 0.0, 1.0);

                float barStep = max(max(uRimStep.x, uRimStep.y), 1.0);
                float barSigned = max(dxSigned, dySigned);
                float barMask = smoothstep(-0.75 * barStep, 0.75 * barStep, barSigned);

                float4 barCol = float4(0.0);
                if (barMask > 1e-4) {
                    float falloff = dualGaussianFalloff(sqrt(dxBar * dxBar + dyBar * dyBar), uSpread);
                    if (falloff > 1e-4) {
                        float3 lin = sampleGridBilinear(u, v);
                        float luma = 0.2126 * lin.r + 0.7152 * lin.g + 0.0722 * lin.b;
                        float lumGate = smoothstep(0.004, 0.04, luma);
                        float s = falloff * 0.145 * uVisClamp * lumGate * barMask;
                        float3 srgb = linearToSrgb3(clamp(lin * s, 0.0, 1.0));
                        float a = clamp(max(srgb.r, max(srgb.g, srgb.b)), 0.0, 1.0);
                        barCol = float4(srgb, a);
                    }
                }

                float4 bezelCol = float4(0.0);
                if (barMask < 0.999) {
                    float wl = edgeWeight(max(0.0, clampedP.x - uPaint.x), uStrength.x);
                    float wr = edgeWeight(max(0.0, uPaint.z - clampedP.x), uStrength.y);
                    float wt = edgeWeight(max(0.0, clampedP.y - uPaint.y), uStrength.z);
                    float wb = edgeWeight(max(0.0, uPaint.w - clampedP.y), uStrength.w);
                    float bezel = (1.0 - (1.0 - wl) * (1.0 - wr) * (1.0 - wt) * (1.0 - wb)) * (1.0 - barMask);
                    if (bezel > 1e-3) {
                        float3 lin = sampleGridBilinear(u, v);
                        float luma = 0.2126 * lin.r + 0.7152 * lin.g + 0.0722 * lin.b;
                        float lumGate = smoothstep(0.008, 0.12, luma);
                        float a = clamp(0.105 * bezel * uVisClamp * lumGate, 0.0, 0.13);
                        float3 srgb = linearToSrgb3(lin);
                        bezelCol = float4(srgb * a, a);
                    }
                }
                return barCol + bezelCol;
            }

            half4 main(float2 fragCoord) {
                float4 acc = float4(0.0);
                for (int iy = -2; iy <= 2; iy++) {
                    float wy = (iy == 0) ? 0.384 : ((iy == -1 || iy == 1) ? 0.242 : 0.066);
                    float oy = float(iy) * 1.15 * uRimStep.y;
                    for (int ix = -2; ix <= 2; ix++) {
                        float wx = (ix == 0) ? 0.384 : ((ix == -1 || ix == 1) ? 0.242 : 0.066);
                        float ox = float(ix) * 1.15 * uRimStep.x;
                        acc += evalRimPremul(fragCoord + float2(ox, oy)) * (wx * wy);
                    }
                }
                if (acc.a <= 1e-5) return half4(0.0);
                float d = staticDither(fragCoord) * (0.75 / 255.0) * acc.a;
                float a = clamp(acc.a + d, 0.0, 1.0);
                float3 rgb = clamp(acc.rgb + d, 0.0, a);
                return half4(rgb, a);
            }
        """
    }
}
