package com.playx.player

import android.graphics.Bitmap
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.playx.player.data.DemoVideoGenerator
import com.playx.player.ui.components.ThumbnailCache
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class ThumbnailCacheInstrumentedTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val thumbDir: File
        get() = File(context.cacheDir, ThumbnailCache.DISK_DIR_NAME)

    @Before
    fun setUp() {
        ThumbnailCache.clearAll(context)
    }

    @After
    fun tearDown() {
        ThumbnailCache.clearAll(context)
    }

    @Test
    fun frameExtractorProducesNonBlackScaledFrame() = runBlocking {
        val (demoVideo, _) = DemoVideoGenerator.ensureDemoMediaExists(context)
            ?: error("DemoVideoGenerator failed to produce test MP4")
        val uri = Uri.fromFile(demoVideo)

        val extracted = ThumbnailCache.extractWithFrameExtractor(context, uri, 320, 180)
        assertNotNull("Media3 FrameExtractor should extract a frame from demo MP4", extracted)
        extracted!!
        assertEquals(Bitmap.Config.ARGB_8888, extracted.config)
        assertTrue(
            "Extracted short side should be <= 180 (was ${extracted.width}x${extracted.height})",
            minOf(extracted.width, extracted.height) <= 180
        )

        var nonBlackPixels = 0
        val stepX = (extracted.width / 16).coerceAtLeast(1)
        val stepY = (extracted.height / 16).coerceAtLeast(1)
        for (y in 0 until extracted.height step stepY) {
            for (x in 0 until extracted.width step stepX) {
                val px = extracted.getPixel(x, y)
                if ((px and 0x00FFFFFF) != 0) nonBlackPixels++
            }
        }
        assertTrue("Extracted thumbnail should contain non-black video content", nonBlackPixels > 0)
    }

    @Test
    fun loadPopulatesLruMemoryAndWebpDiskCacheAndPrunesOver48Mb() = runBlocking {
        val (demoVideo, _) = DemoVideoGenerator.ensureDemoMediaExists(context)
            ?: error("DemoVideoGenerator failed to produce test MP4")
        val uri = Uri.fromFile(demoVideo)

        val firstLoad = ThumbnailCache.load(context, uri, 320, 180)
        assertNotNull("ThumbnailCache.load must decode via FrameExtractor", firstLoad)
        assertNotNull("Memory LruCache must hold loaded frame", ThumbnailCache.getMemory(uri, 320, 180))

        val diskFiles = thumbDir.listFiles().orEmpty()
        assertTrue("Disk cache should contain at least 1 WebP thumbnail", diskFiles.isNotEmpty())
        val cachedBytes = diskFiles.first().readBytes()
        assertTrue("WebP header must start with RIFF....WEBP", cachedBytes.size >= 12)
        assertEquals("RIFF", String(cachedBytes, 0, 4, Charsets.US_ASCII))
        assertEquals("WEBP", String(cachedBytes, 8, 4, Charsets.US_ASCII))

        // Delete disk file and verify LruCache serves the hit without re-extracting.
        diskFiles.forEach { it.delete() }
        val memHit = ThumbnailCache.load(context, uri, 320, 180)
        assertNotNull(memHit)
        assertTrue("Deleting disk cache must still return memory LruCache entry", thumbDir.listFiles().isNullOrEmpty())

        // Concurrent loads hit limitedParallelism(3) cleanly without crashing FrameExtractor.
        ThumbnailCache.clearAll(context)
        val concurrent = (0 until 5).map { idx ->
            async {
                ThumbnailCache.load(context, uri, 160 + idx * 16, 90 + idx * 9)
            }
        }.awaitAll()
        assertTrue("All concurrent FrameExtractor loads should succeed", concurrent.all { it != null })

        // Verify 48 MB disk cache pruning cap holds.
        thumbDir.mkdirs()
        val bigChunk = ByteArray(1024 * 1024) { 0x5A }
        val now = System.currentTimeMillis()
        for (i in 0 until 52) {
            val f = File(thumbDir, "dummy_$i.webp")
            f.writeBytes(bigChunk)
            f.setLastModified(now - (52 - i) * 1000L)
        }
        ThumbnailCache.pruneDiskCacheIfNeeded(context)
        val remainingBytes = thumbDir.listFiles().orEmpty().sumOf { it.length() }
        assertTrue(
            "Disk cache must prune back <= 48 MB (was $remainingBytes bytes)",
            remainingBytes <= 48L * 1024L * 1024L
        )
    }
}
