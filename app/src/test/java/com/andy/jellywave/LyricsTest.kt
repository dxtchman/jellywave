package com.andy.jellywave

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsTest {
    @Test fun wordTimingsAreReadAndRemovedFromTheText() {
        val l = Lyrics.parse("[00:12.00]<00:12.00>Hello <00:12.50>big <00:13.25>world\n[00:15.00]Next")
        assertEquals("Hello big world", l[0].text)
        assertEquals(listOf(LyricCue(0, 12_000), LyricCue(6, 12_500), LyricCue(10, 13_250)), l[0].cues)
        assertEquals(emptyList<LyricCue>(), l[1].cues)
    }

    @Test fun offsetTagMovesEverythingSooner() {
        val l = Lyrics.parse("[offset:+500]\n[00:10.00]One\n[00:20.00]Two")
        assertEquals(listOf(9_500L, 19_500L), l.map { it.timeMs })
        assertEquals("[offset:...] isn't a lyric line", 2, l.size)
    }

    @Test fun estimatedWordTimingFitsInsideTheLine() {
        val line = LyricLine(10_000, "Screaming fuck the world like Tupac")
        val (cues, end) = Lyrics.timing(line, 12_500)
        assertEquals(6, cues.size)
        assertEquals(10_000L, cues.first().timeMs)
        assertTrue("finishes before the next line", end < 12_500)
        assertTrue("words in order", cues.zipWithNext().all { (a, b) -> a.timeMs < b.timeMs && a.pos < b.pos })
        // Before an instrumental break, the line doesn't stretch over the whole gap.
        val (_, longEnd) = Lyrics.timing(line, 40_000)
        assertTrue(longEnd < 15_000)
    }

    @Test fun singingProgressFillsLetterByLetter() {
        val line = Lyrics.parse("[00:01.00]<00:01.00>ab <00:02.00>cd")[0]
        val (cues, end) = Lyrics.timing(line, 10_000)
        assertEquals(0f, Lyrics.sungChars(line.text, cues, end, 500), 0.01f)
        assertEquals(1.5f, Lyrics.sungChars(line.text, cues, end, 1_500), 0.01f)
        assertEquals(3f, Lyrics.sungChars(line.text, cues, end, 2_000), 0.01f)
        assertEquals(5f, Lyrics.sungChars(line.text, cues, end, 9_000), 0.01f)
    }

    @Test fun plainLyricFilesAreRecognizedAndCleanedUp() {
        val plain = "Huh, okay\nShe said I be yummy, I said, &quot;Girl, you funny&quot;"
        assertTrue(!Lyrics.isTimed(plain))
        assertTrue(Lyrics.isTimed("[ar:Someone]\n[00:01.00]Hi"))
        assertEquals("She said I be yummy, I said, \"Girl, you funny\"", Lyrics.parse(plain)[1].text)
        assertEquals("Rock & roll it's", Lyrics.parse("[00:01.00]Rock &amp; roll it&#39;s")[0].text)
    }

    @Test fun artistBiosArePlainText() {
        assertEquals("Line one\nLine two & more", ArtistInfo.clean("<p>Line one<br/>Line two &amp; more</p>"))
        assertEquals("19.2M fans", ArtistInfo.fansText(19_203_251))
        assertEquals("10K fans", ArtistInfo.fansText(9_684))
    }
}
