package com.playx.player

import android.graphics.Bitmap
import android.graphics.HardwareRenderer
import android.graphics.PixelFormat
import android.graphics.RenderNode
import android.media.ImageReader
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas as ComposeCanvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.playx.player.ui.components.AMBIENT_GRID_CELLS
import com.playx.player.ui.components.AMBIENT_GRID_COLS
import com.playx.player.ui.components.AMBIENT_GRID_ROWS
import com.playx.player.ui.components.AmbientLightmapRenderer
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
class AmbientFogParityTest {

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.TIRAMISU)
    fun agslGlowMatchesCpuWithinTolerance() {
        val width = 720
        val height = 400
        val grid = buildTestGrid()
        val insets = floatArrayOf(0f, 0f, 0f, 0f)
        val videoRect = Rect(120f, 40f, 600f, 360f)

        val cpuRenderer = AmbientLightmapRenderer(forceCpu = true)
        val gpuRenderer = AmbientLightmapRenderer(forceCpu = false)
        assertTrue("Expected AGSL pipeline on API 33+", gpuRenderer.isUsingGpuShader)

        try {
            val cpuBmp = renderWithHardwareRenderer(width, height) {
                drawRect(Color.Black)
                cpuRenderer.drawGlow(this, videoRect, grid, insets, vis = 1.0f, tick = 1)
            }
            val gpuBmp = renderWithHardwareRenderer(width, height) {
                drawRect(Color.Black)
                gpuRenderer.drawGlow(this, videoRect, grid, insets, vis = 1.0f, tick = 1)
            }
            saveComparisonPngs("glow", cpuBmp, gpuBmp)
            assertBitmapParity("Glow CPU vs AGSL", cpuBmp, gpuBmp, maxMeanDiff = 1.5, maxPeakDiff = 8)
        } finally {
            cpuRenderer.release()
            gpuRenderer.release()
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.TIRAMISU)
    fun agslRimMatchesCpuWithinTolerance() {
        val width = 720
        val height = 400
        val grid = buildTestGrid()
        val insets = floatArrayOf(0f, 0.14f, 0f, 0.14f)
        val videoRect = Rect(0f, 0f, width.toFloat(), height.toFloat())

        val cpuRenderer = AmbientLightmapRenderer(forceCpu = true)
        val gpuRenderer = AmbientLightmapRenderer(forceCpu = false)
        assertTrue("Expected AGSL pipeline on API 33+", gpuRenderer.isUsingGpuShader)

        try {
            val cpuBmp = renderWithHardwareRenderer(width, height) {
                drawRect(Color.Black)
                cpuRenderer.drawRim(this, videoRect, grid, insets, vis = 1.0f, tick = 1)
            }
            val gpuBmp = renderWithHardwareRenderer(width, height) {
                drawRect(Color.Black)
                gpuRenderer.drawRim(this, videoRect, grid, insets, vis = 1.0f, tick = 1)
            }
            saveComparisonPngs("rim", cpuBmp, gpuBmp)
            assertBitmapParity("Rim CPU vs AGSL", cpuBmp, gpuBmp, maxMeanDiff = 1.5, maxPeakDiff = 22)
        } finally {
            cpuRenderer.release()
            gpuRenderer.release()
        }
    }

    private fun buildTestGrid(): FloatArray {
        val grid = FloatArray(AMBIENT_GRID_CELLS * 3)
        for (y in 0 until AMBIENT_GRID_ROWS) {
            val v = y.toFloat() / (AMBIENT_GRID_ROWS - 1).coerceAtLeast(1)
            for (x in 0 until AMBIENT_GRID_COLS) {
                val u = x.toFloat() / (AMBIENT_GRID_COLS - 1).coerceAtLeast(1)
                val idx = (y * AMBIENT_GRID_COLS + x) * 3
                grid[idx] = (0.10f + 0.75f * u).coerceIn(0f, 1f)
                grid[idx + 1] = (0.20f + 0.60f * (1f - v)).coerceIn(0f, 1f)
                grid[idx + 2] = (0.15f + 0.70f * (1f - u) * v).coerceIn(0f, 1f)
            }
        }
        return grid
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun renderWithHardwareRenderer(
        width: Int,
        height: Int,
        block: DrawScope.() -> Unit
    ): Bitmap {
        val imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        val renderer = HardwareRenderer()
        val node = RenderNode("AmbientParityNode").apply {
            setPosition(0, 0, width, height)
        }
        try {
            renderer.setSurface(imageReader.surface)
            renderer.setOpaque(true)
            renderer.setContentRoot(node)
            renderer.start()

            val recording = node.beginRecording(width, height)
            try {
                CanvasDrawScope().draw(
                    density = Density(1f),
                    layoutDirection = LayoutDirection.Ltr,
                    canvas = ComposeCanvas(recording),
                    size = Size(width.toFloat(), height.toFloat()),
                    block = block
                )
            } finally {
                node.endRecording()
            }

            val result = renderer.createRenderRequest()
                .setWaitForPresent(true)
                .syncAndDraw()
            check(result == HardwareRenderer.SYNC_OK || result == HardwareRenderer.SYNC_LOST_SURFACE_REWARD_IF_FOUND) {
                "HardwareRenderer syncAndDraw failed: $result"
            }

            var image = imageReader.acquireLatestImage()
            var spins = 0
            while (image == null && spins < 40) {
                Thread.sleep(20L)
                image = imageReader.acquireLatestImage()
                spins++
            }
            checkNotNull(image) { "ImageReader did not produce an image" }
            return image.use { img ->
                val plane = img.planes[0]
                val rowStride = plane.rowStride
                val pixelStride = plane.pixelStride
                val buffer = plane.buffer
                val pixels = IntArray(width * height)
                val rowBytes = ByteArray(rowStride)
                for (y in 0 until height) {
                    buffer.position(y * rowStride)
                    buffer.get(rowBytes, 0, width * pixelStride)
                    for (x in 0 until width) {
                        val off = x * pixelStride
                        val r = rowBytes[off].toInt() and 0xFF
                        val g = rowBytes[off + 1].toInt() and 0xFF
                        val b = rowBytes[off + 2].toInt() and 0xFF
                        val a = rowBytes[off + 3].toInt() and 0xFF
                        pixels[y * width + x] = (a shl 24) or (r shl 16) or (g shl 8) or b
                    }
                }
                Bitmap.createBitmap(
                    pixels,
                    width,
                    height,
                    Bitmap.Config.ARGB_8888
                )
            }
        } finally {
            renderer.stop()
            renderer.destroy()
            imageReader.close()
        }
    }

    private fun saveComparisonPngs(tag: String, cpu: Bitmap, gpu: Bitmap) {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "ambient_parity").apply { mkdirs() }
        FileOutputStream(File(dir, "${tag}_cpu.png")).use { cpu.compress(Bitmap.CompressFormat.PNG, 100, it) }
        FileOutputStream(File(dir, "${tag}_gpu.png")).use { gpu.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun assertBitmapParity(
        label: String,
        cpu: Bitmap,
        gpu: Bitmap,
        maxMeanDiff: Double,
        maxPeakDiff: Int
    ) {
        val w = cpu.width
        val h = cpu.height
        val cpuPx = IntArray(w * h)
        val gpuPx = IntArray(w * h)
        cpu.getPixels(cpuPx, 0, w, 0, 0, w, h)
        gpu.getPixels(gpuPx, 0, w, 0, 0, w, h)

        var sumDiff = 0L
        var maxDiff = 0
        for (i in cpuPx.indices) {
            val c = cpuPx[i]
            val g = gpuPx[i]
            val dr = abs(((c ushr 16) and 0xFF) - ((g ushr 16) and 0xFF))
            val dg = abs(((c ushr 8) and 0xFF) - ((g ushr 8) and 0xFF))
            val db = abs((c and 0xFF) - (g and 0xFF))
            sumDiff += dr + dg + db
            val peak = maxOf(dr, dg, db)
            if (peak > maxDiff) maxDiff = peak
        }
        val meanDiff = sumDiff.toDouble() / (cpuPx.size * 3.0)
        Log.i("AmbientFogParity", "$label meanDiff=$meanDiff peakDiff=$maxDiff")
        assertTrue(
            "$label mean channel diff $meanDiff exceeded $maxMeanDiff (peak=$maxDiff)",
            meanDiff <= maxMeanDiff
        )
        assertTrue(
            "$label peak channel diff $maxDiff exceeded $maxPeakDiff (mean=$meanDiff)",
            maxDiff <= maxPeakDiff
        )
    }
}
