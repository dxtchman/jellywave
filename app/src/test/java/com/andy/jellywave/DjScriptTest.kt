package com.andy.jellywave

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DjScriptTest {
    private val now = DjScript.Moment(hour = 20, weekday = 5, name = "Andy", year = 2026, setsSoFar = 1)

    private fun song(title: String, artist: String, plays: Int = 0, top: Int = 0, topPlays: Int = 0, year: Int = 0, last: Int = -1, bio: String = "") =
        DjScript.Song(title, artist, album = "$title album", year = year, plays = plays, topYear = top, topYearPlays = topPlays, lastPlayedDays = last, bio = bio)

    private val set = DjScript.Set(
        "rediscover", "Rediscover", "Songs you loved",
        listOf(
            song("Numb (Remastered 2023)", "Linkin Park", plays = 120, top = 2019, topPlays = 87, year = 2003, last = 400, bio = "Linkin Park is an American rock band formed in 1996."),
            song("Wastelands", "Linkin Park"),
            song("Cryo", "Liquid Stranger"),
            song("Heart So Cold", "21 Savage, Metro Boomin"),
        ),
    )

    @Test fun introsNameTheSongAndUseRealFacts() {
        repeat(30) { seed ->
            val line = DjScript(seed.toLong()).setIntro(set, now, previous = null)
            assertTrue(line, line.contains("Numb") && line.contains("Linkin Park"))
            assertFalse("titles are said without (Remastered ...): $line", line.contains("Remastered"))
            assertTrue(line, line.length in 20..450)
        }
        // Over many sessions the DJ uses the history: the year you played it most, or how often.
        val lines = (0 until 60).map { DjScript(it.toLong()).setIntro(set, now, null) }
        assertTrue(lines.any { "2019" in it })
        assertTrue(lines.any { "Coming up" in it || "Stick around" in it || "Later in this set" in it })
    }

    @Test fun factsAreNotRepeatedInOneSession() {
        val s = DjScript(1)
        val a = song("Numb", "Linkin Park", plays = 120, top = 2019, topPlays = 87)
        val b = song("Cryo", "Liquid Stranger")
        val said = (0 until 6).mapNotNull { s.between(b, a, now) }
        // Only so many true things to say about one song: each said once, then the DJ stays quiet about it.
        assertEquals(said.size, said.toSet().size)
        assertTrue(said.size <= 4)
    }

    @Test fun speakableNames() {
        assertEquals("Numb", DjScript.speakTitle("Numb (Remastered 2023)"))
        assertEquals("Heart So Cold", DjScript.speakTitle("Heart So Cold (feat. Someone)"))
        assertEquals("Song", DjScript.speakTitle("Song - 2011 Remaster"))
        assertEquals("21 Savage and Metro Boomin", DjScript.speakArtist("21 Savage, Metro Boomin, Drake"))
        assertEquals("Linkin Park is an American rock band formed in Agoura Hills, California, in 1996.",
            DjScript.bioSentence("Linkin Park (pronounced LINK-in) is an American rock band formed in Agoura Hills, California, in 1996. Its current lineup..."))
        assertEquals("", DjScript.bioSentence("Short."))
        assertEquals("A, B, and C", DjScript.listJoin(listOf("A", "B", "C")))
    }

    @Test fun requestsSayWhatWasUnderstood() {
        val line = DjScript(3).request("chill 90s rap", "chill • 1990s • rap • matched by sound", set, closest = false)
        assertTrue(line, line.contains("chill, 1990s, and rap"))
        val closest = DjScript(3).request("polka", "nothing fit exactly, so these are the closest", set, closest = true)
        assertTrue(closest, closest.contains("closest"))
    }

    @Test fun timeOfDay() {
        assertEquals("for your Friday night", DjScript.timeWord(now))
        assertEquals("for this Sunday morning", DjScript.timeWord(now.copy(hour = 9, weekday = 7)))
        assertEquals("for the late night", DjScript.timeWord(now.copy(hour = 1, weekday = 2)))
    }
}
