package com.andy.jellywave

import com.andy.jellywave.mix.Daylist
import com.andy.jellywave.mix.MixPlay
import com.andy.jellywave.mix.MixSong
import com.andy.jellywave.mix.PromptMix
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartMixTest {
    /** A small library: 4 artists x 10 songs across genres, decades and energies. */
    private val lib: List<MixSong> = buildList {
        fun add(artist: String, genre: String, year: Int, energy: Float, bpm: Int, n: Int = 10) = repeat(n) { i ->
            add(MixSong("$artist:$i", "$artist song $i", artist, artist, "$artist album", listOf(genre), year + i % 3, 210_000, 1_700_000_000L + i, bpm, energy))
        }
        add("Nujabes", "Hip-Hop", 1995, 0.3f, 90)
        add("Daft Punk", "House", 2001, 0.7f, 123)
        add("Slayer", "Metal", 1986, 0.95f, 180)
        add("Bon Iver", "Indie Folk", 2008, 0.2f, 80)
        add("Justice", "Electronic", 2007, 0.75f, 120)
    }
    private val genres = lib.flatMap { it.genres }.toSet()
    private val artists = lib.map { it.artist }.toSet()

    private fun parse(s: String) = PromptMix.parse(s, genres, artists)
    private fun make(s: String) = PromptMix.build(parse(s), lib, 1_800_000_000L, 7).map { it.substringBefore(':') }

    @Test fun readsMoodsGenresAndDecades() {
        val q = parse("chill 90s hip hop for studying")
        assertEquals(setOf("chill", "focus"), q.moods.toSet())
        assertEquals(listOf("hip hop"), q.genres)
        assertEquals(1990..1999, q.years)
        assertEquals(setOf("Nujabes"), make("chill 90s hip hop for studying").toSet())
    }

    @Test fun lengthAndExclusions() {
        val q = parse("an hour of upbeat songs, no metal")
        assertEquals(60, q.minutes)
        assertEquals(listOf("metal"), q.exclude)
        val out = make("an hour of upbeat songs, no metal")
        assertFalse("Slayer" in out)
        assertTrue(out.size in 15..20) // 3.5-minute songs: about an hour
    }

    @Test fun artistsLikeAndOnly() {
        val like = parse("songs like Daft Punk")
        assertEquals(listOf("Daft Punk"), like.likeArtists)
        val out = make("songs like Daft Punk")
        assertTrue("Daft Punk" in out)
        assertTrue("Justice" in out) // similar energy and tempo
        assertFalse("Bon Iver" in out)
        assertEquals(setOf("Slayer"), make("only Slayer").toSet())
        assertEquals(listOf("Slayer"), parse("by slayer").onlyArtists)
    }

    @Test fun yearsTempoAndCounts() {
        assertEquals(2000..2009, parse("2000s bangers").years)
        assertEquals(2005..2010, parse("songs from 2005 to 2010").years)
        assertEquals(1980..1989, parse("eighties").years)
        assertEquals(134..146, parse("workout 140 bpm").bpm)
        assertEquals(20, parse("20 songs for the gym").songs)
        assertEquals(setOf("Slayer"), make("fast workout songs 180 bpm").toSet())
    }

    @Test fun historyWords() {
        assertTrue(parse("my favorites").favorites)
        assertTrue(parse("stuff I haven't heard in a while").forgotten)
        assertTrue(parse("songs I've never played").unplayed)
        assertTrue(parse("recently added").recentlyAdded)
        assertTrue(parse("my most played").mostPlayed)
    }

    @Test fun closestSongsWhenNothingFits() {
        val r = PromptMix.make(parse("polka"), lib, 0, 1)
        assertFalse(r.exact)
        assertTrue(r.keys.isNotEmpty())
        assertTrue(PromptMix.make(parse("90s hip hop"), lib, 0, 1).exact)
    }

    @Test fun unknownWordsAreSearched() {
        val q = parse("album songs")
        assertTrue("album" in q.keywords)
        assertEquals("Chill 90s hip hop for studying", PromptMix.title("chill 90s hip hop for studying."))
        assertTrue(parse("chill 90s hip hop").summary.contains("1990s"))
    }

    @Test fun daylistFollowsTheDay() {
        val morning = Daylist.build(lib, emptyList(), dayOfWeek = 2, hour = 7, utcOffsetSec = 0, daySeed = 1)
        assertNotNull(morning)
        assertEquals(Daylist.Part.EARLY_MORNING, morning!!.part)
        assertTrue(morning.title.endsWith("tuesday early morning"))
        assertTrue(morning.subtitle.contains("08:00"))
        // Early mornings are gentle: no thrash metal at the top.
        assertFalse(morning.keys.take(10).any { it.startsWith("Slayer") })
        val party = Daylist.build(lib, emptyList(), dayOfWeek = 6, hour = 22, utcOffsetSec = 0, daySeed = 1)!!
        assertEquals(Daylist.Part.NIGHT, party.part)
        assertTrue(party.title.contains("saturday night"))
        assertTrue(party.subtitle.contains("00:00"))
    }

    @Test fun daylistLearnsWhatYouPlayAtThatHour() {
        // You always play Slayer at 3 pm (UTC), so the afternoon daylist leans on it.
        val plays = (0 until 30).map { MixPlay("Slayer:${it % 10}", 1_700_000_000L - 1_700_000_000L % 86400 + 15 * 3600 - it * 86400L) }
        val r = Daylist.build(lib, plays, dayOfWeek = 3, hour = 15, utcOffsetSec = 0, daySeed = 2)!!
        assertTrue(r.keys.count { it.startsWith("Slayer") } >= 3)
        assertTrue(r.title.contains("metal"))
        assertNull(Daylist.build(lib.take(2), emptyList(), 1, 9, 0, 1))
    }
}
