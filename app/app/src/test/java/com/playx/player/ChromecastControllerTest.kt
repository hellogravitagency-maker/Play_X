package com.playx.player

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.playx.player.cast.CastMediaHttpServer
import com.playx.player.cast.CastMediaSource
import com.playx.player.cast.ChromecastController
import com.playx.player.cast.GxCastOptionsProvider
import com.playx.player.cast.HttpByteRange
import com.playx.player.model.SubtitleCue
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.min

@RunWith(RobolectricTestRunner::class)
class ChromecastControllerTest {

    @Test
    fun parseHttpRangeHeaderHandlesBoundedOpenSuffixAndInvalidRanges() {
        assertEquals(HttpByteRange(10L, 49L), CastMediaHttpServer.parseHttpRangeHeader("bytes=10-49", 1000L))
        assertEquals(HttpByteRange(900L, 999L), CastMediaHttpServer.parseHttpRangeHeader("bytes=900-", 1000L))
        assertEquals(HttpByteRange(950L, 999L), CastMediaHttpServer.parseHttpRangeHeader("bytes=-50", 1000L))
        assertEquals(HttpByteRange(0L, 999L), CastMediaHttpServer.parseHttpRangeHeader("bytes=0-5000", 1000L))
        assertNull(CastMediaHttpServer.parseHttpRangeHeader("bytes=1200-1300", 1000L))
        assertNull(CastMediaHttpServer.parseHttpRangeHeader("bytes=50-10", 1000L))
    }

    @Test
    fun httpRangeServerServes206PartialContentHead416404AndSubtitles() {
        val payload = ByteArray(1024) { idx -> (idx % 251).toByte() }
        val source = object : CastMediaSource {
            override val fileSizeBytes: Long = payload.size.toLong()
            override val mimeType: String = "video/mp4"
            override val displayFilename: String = "sample.mp4"
            override fun readRange(offsetBytes: Long, lengthBytes: Int): ByteArray? {
                if (offsetBytes < 0L || offsetBytes >= payload.size) return null
                val start = offsetBytes.toInt()
                val count = min(lengthBytes, payload.size - start)
                return payload.copyOfRange(start, start + count)
            }
        }
        val cues = listOf(SubtitleCue(index = 0, startMs = 1_500L, endMs = 3_200L, text = "Hello TV"))
        val server = CastMediaHttpServer()
        try {
            val (mediaUrl, subUrl) = server.start(
                source = source,
                subtitleCues = cues,
                advertisedHost = "127.0.0.1"
            )
            assertNotNull(subUrl)

            val headConn = (URL(mediaUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "HEAD"
            }
            assertEquals(200, headConn.responseCode)
            assertEquals("bytes", headConn.getHeaderField("Accept-Ranges"))
            assertEquals("1024", headConn.getHeaderField("Content-Length"))
            headConn.disconnect()

            val rangeConn = (URL(mediaUrl).openConnection() as HttpURLConnection).apply {
                setRequestProperty("Range", "bytes=100-249")
            }
            assertEquals(206, rangeConn.responseCode)
            assertEquals("bytes 100-249/1024", rangeConn.getHeaderField("Content-Range"))
            val slice = rangeConn.inputStream.use { it.readBytes() }
            assertArrayEquals(payload.copyOfRange(100, 250), slice)
            rangeConn.disconnect()

            val badRangeConn = (URL(mediaUrl).openConnection() as HttpURLConnection).apply {
                setRequestProperty("Range", "bytes=5000-6000")
            }
            assertEquals(416, badRangeConn.responseCode)
            badRangeConn.disconnect()

            val badTokenUrl = mediaUrl.replaceAfter("/cast/", "deadbeef/sample.mp4")
            val badTokenConn = (URL(badTokenUrl).openConnection() as HttpURLConnection)
            assertEquals(404, badTokenConn.responseCode)
            badTokenConn.disconnect()

            val subConn = (URL(subUrl!!).openConnection() as HttpURLConnection)
            assertEquals(200, subConn.responseCode)
            val vtt = subConn.inputStream.bufferedReader().readText()
            assertTrue(vtt.startsWith("WEBVTT"))
            assertTrue(vtt.contains("Hello TV"))
            subConn.disconnect()
        } finally {
            server.stop()
        }
    }

    @Test
    fun chromecastControllerStartsAndStopsRangeServerOnLocalFileAndProvidesCastOptions() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val opts = GxCastOptionsProvider().getCastOptions(context)
        assertTrue(opts.receiverApplicationId.isNotBlank())

        val tmpFile = File.createTempFile("gx_cast_test", ".mp4", context.cacheDir).apply {
            writeBytes(ByteArray(512) { 42 })
        }
        val httpServer = CastMediaHttpServer()
        val controller = ChromecastController(context, httpServer)
        try {
            val started = controller.castMediaToRoute(
                routeId = "route-living-room",
                videoUri = Uri.fromFile(tmpFile),
                title = "Cast TestClip",
                positionMs = 15_000L
            )
            assertTrue(started)
            assertTrue(controller.state.value.isCasting)
            assertNotNull(controller.state.value.castingUrl)
            assertTrue(httpServer.port > 0)

            controller.stopCasting()
            assertFalse(controller.state.value.isCasting)
            assertNull(controller.state.value.castingUrl)
        } finally {
            controller.close()
            tmpFile.delete()
        }
    }
}
