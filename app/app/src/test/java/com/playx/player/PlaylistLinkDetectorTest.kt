package com.playx.player

import com.playx.player.download.PlatformKind
import com.playx.player.download.PlaylistLinkDetector
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PlaylistLinkDetectorTest {

    @Test
    fun classifiesPlatformsAndPlaylistUrls() {
        assertEquals(PlatformKind.INSTAGRAM, PlaylistLinkDetector.classifyUrl("https://www.instagram.com/reel/AbCdEf/"))
        assertEquals(PlatformKind.PINTEREST, PlaylistLinkDetector.classifyUrl("https://pin.it/123abc"))
        assertEquals(PlatformKind.PINTEREST, PlaylistLinkDetector.classifyUrl("https://www.pinterest.com/pin/987654/"))
        assertEquals(PlatformKind.YOUTUBE, PlaylistLinkDetector.classifyUrl("https://www.youtube.com/playlist?list=PLxyz"))
        assertTrue(PlaylistLinkDetector.isProbablePlaylistUrl("https://www.youtube.com/playlist?list=PLxyz"))
        assertTrue(PlaylistLinkDetector.isProbablePlaylistUrl("https://cdn.example.com/hls/master.m3u8"))
        assertFalse(PlaylistLinkDetector.isProbablePlaylistUrl("https://cdn.example.com/clip.mp4"))
        assertEquals(
            "https://www.instagram.com/reel/XYZ/",
            PlaylistLinkDetector.extractFirstHttpUrl("Check this out https://www.instagram.com/reel/XYZ/ cool!")
        )
    }

    @Test
    fun parsesM3uPlsXspfAndMpd() {
        val m3u = """
            #EXTM3U
            #EXTINF:90,Channel Alpha
            https://cdn.example.com/a.mp4
            #EXTINF:120,Channel Beta
            /live/beta.m3u8
        """.trimIndent()
        val items = PlaylistLinkDetector.parseM3uOrHls("https://iptv.example.com/list.m3u", m3u)
        assertEquals(2, items.size)
        assertEquals("Channel Alpha", items[0].title)
        assertEquals(90.0, items[0].durationSec)
        assertEquals("https://iptv.example.com/live/beta.m3u8", items[1].url)

        val master = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=3200000,RESOLUTION=1920x1080
            1080/prog.m3u8
        """.trimIndent()
        val variants = PlaylistLinkDetector.parseM3uOrHls("https://v.example.com/master.m3u8", master)
        assertEquals(1, variants.size)
        assertEquals("1920x1080", variants[0].qualityLabel)

        val pls = "[playlist]\nFile1=https://a.example/1.mp4\nTitle1=One\nFile2=2.mp4\n"
        val plsItems = PlaylistLinkDetector.parsePls("https://a.example/list.pls", pls)
        assertEquals(2, plsItems.size)
        assertEquals("https://a.example/2.mp4", plsItems[1].url)

        val xspf = "<playlist><trackList><track><title>Track X</title><location>https://x.com/v.mp4</location></track></trackList></playlist>"
        val xItems = PlaylistLinkDetector.parseXspf("https://x.com/p.xspf", xspf)
        assertEquals(1, xItems.size)
        assertEquals("Track X", xItems[0].title)

        val mpd = """<MPD><Period><AdaptationSet><Representation width="1280" height="720" mimeType="video/mp4" bandwidth="2000000"/></AdaptationSet></Period></MPD>"""
        val mItems = PlaylistLinkDetector.parseMpdVariants("https://d.example/m.mpd", mpd)
        assertEquals(1, mItems.size)
        assertEquals("1280x720", mItems[0].qualityLabel)
    }

    @Test
    fun extractsPinterestAndInstagramVideoCandidates() {
        val html = """
            <html><head>
            <meta property="og:title" content="Sample Pin &amp; Reel" />
            <meta property="og:video:width" content="1080" />
            <meta property="og:video" content="https://scontent.cdninstagram.com/v/video.mp4" />
            </head><body>
            <script>{"video_url":"https:\/\/v.pinimg.com\/videos\/mc\/720p\/12\/34.mp4"}</script>
            </body></html>
        """.trimIndent()
        val (title, cands) = PlaylistLinkDetector.extractHtmlVideoCandidates("https://pinterest.com/pin/1/", html)
        assertEquals("Sample Pin & Reel", title)
        assertTrue(cands.any { "cdninstagram.com/v/video.mp4" in it })
        assertTrue(cands.any { "v.pinimg.com/videos/mc/720p/12/34.mp4" in it })
        assertFalse(cands.any { it == "1080" })
    }
}
