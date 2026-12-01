package com.andy.jellywave

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TasteTest {
    private var n = 0
    private fun song(artist: String, genres: String, album: String = "$artist album") = Track(
        key = "jf:${n++}", source = Source.JELLYFIN, title = "Song $n", artist = artist, album = album,
        albumKey = "jf:album:$album", albumArtist = artist, durationMs = 200_000, trackNo = 1, discNo = 1, year = 2020,
        uri = "", art = null, notifArt = null, folder = "", path = "", gainDb = null, addedAt = 0, container = "flac",
        genre = Taste.splitTags(genres).firstOrNull().orEmpty(), genres = genres,
    )

    @Test fun messyTagsLandInFamiliarGenres() {
        assertEquals(setOf("hiphop"), Taste.genresOfTag("West Coast Hip Hop"))
        assertEquals(setOf("hiphop"), Taste.genresOfTag("Pop Rap"))
        assertEquals(setOf("pop"), Taste.genresOfTag("Dance-Pop"))
        assertEquals(setOf("dnb"), Taste.genresOfTag("Drum & Bass"))
        assertEquals(setOf("dnb"), Taste.genresOfTag("Drum And Bass"))
        assertEquals(setOf("house"), Taste.genresOfTag("Electro House"))
        assertEquals(setOf("trance"), Taste.genresOfTag("Progressive Trance"))
        assertEquals(setOf("metal", "alternative"), Taste.genresOfTag("Nu Metal"))
        assertEquals(setOf("rnb"), Taste.genresOfTag("Alternative R&B"))
        assertEquals(setOf("bass"), Taste.genresOfTag("Melodic Dubstep"))
        assertEquals(setOf("chill"), Taste.genresOfTag("Trip Hop"))
        assertEquals(emptySet<String>(), Taste.genresOfTag("Audiobook"))
        assertEquals(setOf("bass", "electronic"), Taste.genresOf(song("X", "Dubstep;Electronic")))
        // The last words say what a tag is: blues rock is rock, rhythm and blues is R&B.
        assertEquals(setOf("rock"), Taste.genresOfTag("Blues Rock"))
        assertEquals(setOf("rnb"), Taste.genresOfTag("Rhythm and Blues"))
        assertEquals(setOf("rnb"), Taste.genresOfTag("Hip Hop Soul"))
    }

    @Test fun oneOddTagDoesNotMoveASong() {
        val songs = listOf(
            Triple("a1", "50 Cent", "Blues|East Coast Hip Hop|Gangsta Rap|Hip Hop|Hardcore Hip Hop"),
            Triple("a2", "50 Cent", "East Coast Hip Hop|Gangsta Rap|Hip Hop|Pop Rap"),
            Triple("b1", "AC/DC", "Arena Rock|Blues Rock|Hard Rock|Heavy Metal|Rock"),
            Triple("c1", "XXXTENTACION", "Indie Folk|Singer-Songwriter|Trap"),
            Triple("c2", "XXXTENTACION", "Trap|Hip Hop|Emo Rap|Trap Metal"),
            Triple("c3", "XXXTENTACION", "Hip Hop|Trap|Emo Rap|Singer-Songwriter|Cloud Rap|Alternative R&B"),
            Triple("d1", "Tiësto", "Electronic|Trance"),
            Triple("e1", "Billie Holiday", "Jazz|Blues|Vocal Jazz|Swing|Traditional Pop"),
        )
        val main = com.andy.jellywave.mix.GenreFamilies.primary(songs)
        assertEquals("hiphop", main["a1"])
        assertEquals("rock", main["b1"])
        assertEquals("hiphop", main["c1"])
        assertEquals("trance", main["d1"])
        assertEquals("jazz", main["e1"])
    }

    @Test fun namesMatchTheServersLookup() {
        assertEquals(Taste.normName("Tiësto"), Taste.normName("tiesto"))
        assertEquals("aboveandbeyond", Taste.normName("Above & Beyond"))
        assertEquals("weeknd", Taste.normName("The Weeknd"))
        assertEquals("suicideboys", Taste.normName("\$uicideboy\$"))
    }

    @Test fun onlyWellKnownArtistsAreOffered() {
        val tracks = ArrayList<Track>()
        repeat(20) { tracks += song("Big Rapper", "Hip Hop|Trap", "BR ${it % 3}") }
        repeat(12) { tracks += song("Mid Rapper", "East Coast Hip Hop") }
        repeat(30) { tracks += song("Tiny Rapper", "Hip Hop", "TR ${it % 4}") }
        repeat(14) { tracks += song("Unlisted Rapper", "Hip Hop", "UR ${it % 2}") }
        repeat(3) { tracks += song("One Album Guy", "Hip Hop") }
        repeat(10) { tracks += song("Raver", "Electronic|House", "R ${it % 2}") }
        tracks += song("Big Rapper", "House") // one remix doesn't make them a house artist
        tracks += song("Various Artists", "Hip Hop")
        val fans = mapOf("bigrapper" to 5_000_000, "midrapper" to 4_000, "tinyrapper" to 300, "raver" to 50_000)
        val artists = Taste.artists(tracks, fans)
        val byKey = artists.associateBy { it.key }

        assertFalse("compilations aren't artists", byKey.containsKey("variousartists"))
        assertTrue(byKey.getValue("bigrapper").known)
        assertTrue(byKey.getValue("midrapper").known)
        assertFalse("too few fans, however many songs", byKey.getValue("tinyrapper").known)
        assertTrue("no number, but lots of them in the library", byKey.getValue("unlistedrapper").known)
        assertFalse(byKey.getValue("onealbumguy").known)
        assertFalse(byKey.getValue("bigrapper").plays("house"))

        val hiphop = Taste.artistChoices(artists, listOf("hiphop")).map { it.name }
        assertEquals(listOf("Big Rapper", "Unlisted Rapper", "Mid Rapper"), hiphop)

        // Hip-hop has 3 well-known artists; house only has one, so it isn't offered.
        val genres = Taste.genreChoices(artists).map { it.genre.id }
        assertTrue("hiphop" in genres)
        assertFalse("house" in genres)

        // Two genres take turns, most popular first.
        val both = Taste.artistChoices(artists, listOf("hiphop", "electronic")).map { it.name }
        assertEquals(listOf("Big Rapper", "Raver", "Unlisted Rapper", "Mid Rapper"), both)

        assertEquals(listOf("Mid Rapper"), Taste.searchArtists(artists, "mid").map { it.name })
        assertEquals(emptyList<String>(), Taste.searchArtists(artists, "tiny").map { it.name })
    }
}
