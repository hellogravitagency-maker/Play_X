package com.playx.player

import com.playx.player.subtitles.SubtitleParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class SubtitleParserTest {

    @Test
    fun `parses srt cues and resolves adjacent cue with sync offset`() {
        val srt = """
            1
            00:00:01,000 --> 00:00:03,000
            First line

            2
            00:00:05,000 --> 00:00:08,000
            Second line
        """.trimIndent()

        val cues = SubtitleParser.parseText(srt, "movie.srt")
        assertEquals(2, cues.size)

        val cue1 = SubtitleParser.findActiveCue(cues, 2000L, 0L)
        assertNotNull(cue1)
        assertEquals("First line", cue1?.text)

        val nextStart = SubtitleParser.findAdjacentCueStartMs(cues, 2000L, 500L, +1)
        assertEquals(5500L, nextStart)
    }

    @Test
    fun `parses ass dialogue lines stripping style tags`() {
        val ass = """
            [Events]
            Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
            Dialogue: 0,0:00:02.00,0:00:04.50,Default,,0,0,0,,{\i1}Hello\NWorld{\i0}
        """.trimIndent()

        val cues = SubtitleParser.parseText(ass, "anime.ass")
        assertEquals(1, cues.size)
        assertEquals("Hello\nWorld", cues[0].text)
        assertEquals(2000L, cues[0].startMs)
        assertEquals(4500L, cues[0].endMs)
    }

    @Test
    fun `parses mpl2 subviewer2 and tmplayer formats`() {
        val mpl = "[10][35]First MPL|Line\n[40][60]Second MPL"
        val mplCues = SubtitleParser.parseText(mpl, "movie.mpl")
        assertEquals(2, mplCues.size)
        assertEquals(1000L, mplCues[0].startMs)
        assertEquals(3500L, mplCues[0].endMs)
        assertEquals("First MPL\nLine", mplCues[0].text)

        val subViewer = """
            [INFORMATION]
            [TITLE]Demo

            00:00:01.00,00:00:03.50
            Hello[br]SubViewer
        """.trimIndent()
        val svCues = SubtitleParser.parseText(subViewer, "movie.sub")
        assertEquals(1, svCues.size)
        assertEquals(1000L, svCues[0].startMs)
        assertEquals(3500L, svCues[0].endMs)
        assertEquals("Hello\nSubViewer", svCues[0].text)

        val tmPlayer = "00:00:02:First TM|Cue\n00:00:06:Second TM"
        val tmCues = SubtitleParser.parseText(tmPlayer, "movie.txt")
        assertEquals(2, tmCues.size)
        assertEquals(2000L, tmCues[0].startMs)
        assertEquals(5990L, tmCues[0].endMs)
        assertEquals("First TM\nCue", tmCues[0].text)
    }

    @Test
    fun `subtitle speed multiplier scales cue lookup and jump targets`() {
        val srt = """
            1
            00:00:10,000 --> 00:00:12,000
            Scaled Cue
        """.trimIndent()
        val cues = SubtitleParser.parseText(srt, "test.srt")
        // With 1.25x subtitle speed and 0ms delay, 8500ms playback -> 10625ms cue time (active!)
        val hit = SubtitleParser.findActiveCue(cues, 8500L, 0L, subtitleSpeed = 1.25f)
        assertNotNull(hit)
        assertEquals("Scaled Cue", hit?.text)

        val next = SubtitleParser.findAdjacentCueStartMs(cues, 1000L, 0L, +1, subtitleSpeed = 1.25f)
        assertEquals(8000L, next)
    }

    @Test
    fun `binary search handles large cue lists and overlapping cues`() {
        val cues = (0 until 2500).map { i ->
            com.playx.player.model.SubtitleCue(
                index = i,
                startMs = i * 4000L + 500L,
                endMs = i * 4000L + 3000L,
                text = "Cue #$i"
            )
        }
        assertEquals(null, SubtitleParser.findActiveCue(cues, 100L, 0L))
        assertEquals(null, SubtitleParser.findActiveCue(cues, 3500L, 0L))
        assertEquals("Cue #1999", SubtitleParser.findActiveCue(cues, 1999 * 4000L + 1500L, 0L)?.text)
        assertEquals(2000 * 4000L + 500L, SubtitleParser.findAdjacentCueStartMs(cues, 1999 * 4000L + 3500L, 0L, +1))
        assertEquals(1999 * 4000L + 500L, SubtitleParser.findAdjacentCueStartMs(cues, 1999 * 4000L + 3500L, 0L, -1))
    }
}
