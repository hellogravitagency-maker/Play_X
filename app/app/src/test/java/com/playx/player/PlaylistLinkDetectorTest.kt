package com.playx.player

import com.playx.player.download.MediaAssetKind
import com.playx.player.download.PlatformKind
import com.playx.player.download.PlaylistLinkDetector
import com.playx.player.ui.components.normalizeBrowserInput
import com.playx.player.ui.components.parseBrowserAssetsJson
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

    @Test
    fun extractsAndNormalizesUniversalShareUrls() {
        val shareText = "Watch this reel now! https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=5s #music"
        val normalized = PlaylistLinkDetector.normalizeInputUrl(shareText)
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=5s", normalized)

        assertEquals(PlatformKind.YOUTUBE, PlaylistLinkDetector.classifyUrl("https://youtu.be/dQw4w9WgXcQ"))
        assertEquals(PlatformKind.VIMEO, PlaylistLinkDetector.classifyUrl("https://vimeo.com/123456789"))
        assertEquals(PlatformKind.DAILYMOTION, PlaylistLinkDetector.classifyUrl("https://dai.ly/x8abcde"))
        assertEquals(PlatformKind.X_TWITTER, PlaylistLinkDetector.classifyUrl("https://x.com/user/status/12345"))
        assertEquals(PlatformKind.REDDIT, PlaylistLinkDetector.classifyUrl("https://v.redd.it/abcdef"))
        assertEquals(PlatformKind.TWITCH, PlaylistLinkDetector.classifyUrl("https://clips.twitch.tv/FunClip"))
        assertEquals(PlatformKind.SOUNDCLOUD, PlaylistLinkDetector.classifyUrl("https://soundcloud.com/artist/track"))
    }

    @Test
    fun parsesHlsMasterDetailedWithAudioAndVideoQualities() {
        val hls = """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aac",NAME="English Stereo",LANGUAGE="en",URI="audio_en.m3u8"
            #EXT-X-STREAM-INF:BANDWIDTH=4500000,RESOLUTION=1920x1080,FRAME-RATE=60,CODECS="avc1.640028,mp4a.40.2",AUDIO="aac"
            video_1080.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=1800000,RESOLUTION=1280x720,CODECS="avc1.4d401f,mp4a.40.2",AUDIO="aac"
            video_720.m3u8
        """.trimIndent()
        val (videos, audios) = PlaylistLinkDetector.parseHlsMasterDetailed("https://cdn.example.com/live/master.m3u8", hls)
        assertEquals(2, videos.size)
        assertEquals("1080p", videos[0].label)
        assertEquals(60, videos[0].fps)
        assertEquals(1920, videos[0].width)
        assertEquals(1080, videos[0].height)
        assertEquals("https://cdn.example.com/live/audio_en.m3u8", videos[0].audioStreamUrl)
        assertEquals("720p", videos[1].label)
        assertEquals(1, audios.size)
        assertEquals("https://cdn.example.com/live/audio_en.m3u8", audios[0].streamUrl)
    }

    @Test
    fun parsesMpdDetailedVideoAndAudioAdaptations() {
        val mpd = """
            <MPD>
              <Period>
                <AdaptationSet mimeType="video/mp4" contentType="video">
                  <Representation id="v1080" width="1920" height="1080" bandwidth="5000000" codecs="avc1.640028" frameRate="30">
                    <BaseURL>https://v.example.com/v1080.mp4</BaseURL>
                  </Representation>
                  <Representation id="v720" width="1280" height="720" bandwidth="2500000" codecs="vp9">
                    <BaseURL>https://v.example.com/v720.webm</BaseURL>
                  </Representation>
                </AdaptationSet>
                <AdaptationSet mimeType="audio/mp4" contentType="audio" lang="en">
                  <Representation id="a192" bandwidth="192000" codecs="mp4a.40.2">
                    <BaseURL>https://v.example.com/a192.m4a</BaseURL>
                  </Representation>
                  <Representation id="a128" bandwidth="128000" codecs="mp4a.40.2">
                    <BaseURL>https://v.example.com/a128.m4a</BaseURL>
                  </Representation>
                </AdaptationSet>
              </Period>
            </MPD>
        """.trimIndent()
        val (videos, audios) = PlaylistLinkDetector.parseMpdDetailed("https://v.example.com/manifest.mpd", mpd)
        assertEquals(2, videos.size)
        assertEquals("1080p", videos[0].label)
        assertEquals("https://v.example.com/a192.m4a", videos[0].audioStreamUrl)
        assertTrue(videos[0].requiresMuxing)
        assertEquals(2, audios.size)
        assertEquals(192, audios[0].bitrateKbps)
        assertEquals(128, audios[1].bitrateKbps)
    }

    @Test
    fun extractsHtmlThumbnailAuthorAndAudioQualityPresets() {
        val html = """
            <html><head>
            <meta property="og:image" content="https://img.example.com/thumb.jpg" />
            <meta name="author" content="  Creator Name  " />
            </head></html>
        """.trimIndent()
        val (thumb, author) = PlaylistLinkDetector.extractHtmlThumbnailAndAuthor("https://example.com/v", html)
        assertEquals("https://img.example.com/thumb.jpg", thumb)
        assertEquals("Creator Name", author)
        assertEquals(320, com.playx.player.download.AudioQualityPreset.K320.bitrateKbps)
        assertEquals(64, com.playx.player.download.AudioQualityPreset.K64.bitrateKbps)
        assertTrue(com.playx.player.download.DownloadQuality.P2160.maxHeight == 2160)
    }

    @Test
    fun classifiesTargetYouTubeShortLink() {
        val url = "https://youtu.be/ls-YUEMzOV8"
        assertEquals(PlatformKind.YOUTUBE, PlaylistLinkDetector.classifyUrl(url))
        assertEquals(url, PlaylistLinkDetector.normalizeInputUrl("Check out $url"))
        assertFalse(PlaylistLinkDetector.isProbablePlaylistUrl(url))
    }

    @Test
    fun normalizeStreamUrlSupportsSchemesBareDomainsAndLanIps() {
        assertEquals(
            "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/BigBuckBunny.mp4",
            PlaylistLinkDetector.normalizeStreamUrl("commondatastorage.googleapis.com/gtv-videos-bucket/sample/BigBuckBunny.mp4")
        )
        assertEquals(
            "http://192.168.1.50:8080/live.m3u8",
            PlaylistLinkDetector.normalizeStreamUrl("192.168.1.50:8080/live.m3u8")
        )
        assertEquals(
            "rtsp://cam.local:554/stream1",
            PlaylistLinkDetector.normalizeStreamUrl("rtsp://cam.local:554/stream1")
        )
        assertEquals(
            "https://example.com/movie.m3u8",
            PlaylistLinkDetector.normalizeStreamUrl("Watch: https://example.com/movie.m3u8")
        )
        assertEquals(null, PlaylistLinkDetector.normalizeStreamUrl("not a url"))
    }

    @Test
    fun classifiesImagesAndFilesAndExtractsAllHtmlAssets() {
        assertEquals(PlatformKind.DIRECT_IMAGE, PlaylistLinkDetector.classifyUrl("https://cdn.example.com/photo.jpg?w=1200"))
        assertEquals(PlatformKind.DIRECT_FILE, PlaylistLinkDetector.classifyUrl("https://docs.example.com/manual.pdf"))
        assertEquals(MediaAssetKind.IMAGE, PlaylistLinkDetector.classifyAssetKind("https://pbs.twimg.com/media/abc?format=png&name=orig"))

        val html = """
            <html><head>
              <title>Gallery &amp; Resources</title>
              <meta property="og:image" content="https://cdn.example.com/hero.jpg"/>
            </head><body>
              <img src="/thumb.png" srcset="/img-400.webp 400w, https://cdn.example.com/img-1600.webp 1600w" alt="Main Photo"/>
              <img src="data:image/gif;base64,R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAIBRAA7" width="1" height="1"/>
              <video poster="/poster.jpg" src="https://cdn.example.com/clip.mp4"></video>
              <audio src="https://cdn.example.com/theme.mp3"></audio>
              <a href="/files/brochure.pdf">Download Brochure</a>
              <a href="/bundles/assets.zip" download>Pack</a>
            </body></html>
        """.trimIndent()
        val extracted = PlaylistLinkDetector.extractHtmlAllAssets("https://site.example.com/gallery/post", html)
        assertEquals("Gallery & Resources", extracted.title)
        assertTrue(extracted.assets.any { it.kind == MediaAssetKind.VIDEO && it.url == "https://cdn.example.com/clip.mp4" })
        assertTrue(extracted.assets.any { it.kind == MediaAssetKind.IMAGE && it.url == "https://cdn.example.com/img-1600.webp" })
        assertTrue(extracted.assets.any { it.kind == MediaAssetKind.IMAGE && it.url == "https://site.example.com/poster.jpg" })
        assertFalse(extracted.assets.any { it.url.startsWith("data:") })
        assertTrue(extracted.assets.any { it.kind == MediaAssetKind.AUDIO && it.url == "https://cdn.example.com/theme.mp3" })
        assertTrue(extracted.assets.any { it.kind == MediaAssetKind.FILE && it.url == "https://site.example.com/files/brochure.pdf" })
        assertTrue(extracted.assets.any { it.kind == MediaAssetKind.FILE && it.url == "https://site.example.com/bundles/assets.zip" })
    }

    @Test
    fun normalizesBrowserInputAndParsesSnifferJson() {
        assertEquals("https://pinterest.com/ideas", normalizeBrowserInput("pinterest.com/ideas"))
        assertEquals("https://duckduckgo.com/?q=4k+nature", normalizeBrowserInput("4k nature"))

        val json = """
            {"items":[
              {"kind":"video","url":"https://cdn.example.com/v.mp4","title":"Clip","width":1920,"height":1080,"source":"DOM <video>"},
              {"kind":"image","url":"https://cdn.example.com/wall.webp","title":"Wallpaper","width":3840,"height":2160,"source":"DOM <img>"},
              {"kind":"file","url":"https://cdn.example.com/guide.pdf","title":"Guide","source":"DOM Link"}
            ]}
        """.trimIndent()
        val parsed = parseBrowserAssetsJson(json, "https://example.com/page", "sid=123", "GXPlayer")
        assertEquals(3, parsed.size)
        assertEquals(MediaAssetKind.VIDEO, parsed[0].kind)
        assertEquals(MediaAssetKind.IMAGE, parsed[1].kind)
        assertEquals(MediaAssetKind.FILE, parsed[2].kind)
        assertEquals("pdf", parsed[2].ext)
        assertEquals("sid=123", parsed[0].httpHeaders["Cookie"])
        assertEquals("https://example.com/page", parsed[0].httpHeaders["Referer"])
    }
}
