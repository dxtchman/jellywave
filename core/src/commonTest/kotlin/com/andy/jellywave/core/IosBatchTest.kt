package com.andy.jellywave.core

import com.andy.jellywave.SongGradient
import com.andy.jellywave.core.ui.ForYouMixes
import com.andy.jellywave.mix.MixPlay
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The iPhone app's format tag, For You page and song colors. */
class IosBatchTest {
    @Test fun formatTag() {
        assertEquals("FLAC • 1,008 kbps", qualityLabel("flac", 1008))
        assertEquals("MP3 • 320 kbps", qualityLabel("mp3", 320))
        assertEquals("AAC", qualityLabel("m4a", 0))
        assertEquals("Opus • 12,345 kbps", qualityLabel("opus", 12345))
    }

    private fun song(i: Int, genre: String, year: Int = 2015) =
        Track(key = "jf:$i", title = "Song $i", artist = "Artist ${i % 9}", album = "Album ${i / 10}", albumKey = "jf:al${i / 10}", genre = genre, year = year, addedAt = i.toLong())

    @Test fun forYouPage() {
        val tracks = (0 until 40).map { song(it, "Dubstep") } + (40 until 80).map { song(it, "House", 2003) } + (80 until 120).map { song(it, "Rock", 1994) }
        val favs = tracks.take(12).map { it.id }.toSet()
        val history = (0 until 30).map { MixPlay("jf:${it % 10}", 1_000L + it) }
        val f = ForYouMixes.generate(tracks, favs, history, slot = 7)
        val ids = f.made.map { it.id }
        assertTrue("daily0" in ids && "onrepeat" in ids && "favorites" in ids, ids.toString())
        // The genre played most comes first.
        assertTrue(f.made.first().tracks.all { it.genre == "Dubstep" })
        assertTrue(f.moods.any { it.id == "mood_hype" } && f.moods.any { it.id == "mood_party" } && f.moods.any { it.id == "mood_rock" })
        assertEquals(listOf("decade_2010", "decade_2000", "decade_1990"), f.decades.map { it.id })
        assertTrue(f.recentAlbums.isNotEmpty() && f.topArtists.isNotEmpty())
        // No one artist takes over a mix, and the same block of the day makes the same mixes.
        for (m in f.all) assertTrue(m.tracks.groupBy { it.artistOrAlbumArtist }.values.all { it.size <= 3 }, m.id)
        assertEquals(f.made.map { it.tracks.map { t -> t.key } }, ForYouMixes.generate(tracks, favs, history, slot = 7).made.map { it.tracks.map { t -> t.key } })
    }

    @Test fun songColorsAreThreeAndBright() {
        val pixels = IntArray(48 * 48) { if (it % 3 == 0) 0xFFE07020.toInt() else 0xFF101010.toInt() }
        val c = SongGradient.of(pixels)
        assertEquals(3, c.size)
        assertTrue(c.all { SongGradient.luminance(it) >= 0.2 })
    }
}
