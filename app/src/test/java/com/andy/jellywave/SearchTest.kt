package com.andy.jellywave

import com.andy.jellywave.ui.SearchIndex
import com.andy.jellywave.ui.searchNorm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Search: every word anywhere in title, artist and album, ignoring case, accents and punctuation; title matches first. */
class SearchTest {
    private fun t(id: Int, title: String, artist: String, album: String) = Track(
        "local:$id", Source.LOCAL, title, artist, album, album.lowercase(), "", 180_000, id, 1, 2024, "", null, null, "", "", null, 0, "flac", "rock",
    )

    private val songs = listOf(
        t(1, "In the End", "Linkin Park", "Hybrid Theory"),
        t(2, "Numb / Encore", "Jay-Z & Linkin Park", "Collision Course"),
        t(3, "Numbers", "Someone", "Counting"),
        t(4, "Numb", "Linkin Park", "Meteora"),
        t(5, "Déjà Vu", "Beyoncé", "B'Day"),
    )

    @Test fun textIsSimplified() {
        assertEquals("beyonce", searchNorm("Beyoncé!"))
        assertEquals("rock and roll", searchNorm("Rock & Roll"))
        assertEquals("b day", searchNorm("B'Day"))
    }

    @Test fun exactTitleFirstThenTitlesStartingWithIt() {
        val r = SearchIndex.of(songs).find("numb")
        assertEquals(listOf("Numb", "Numb / Encore", "Numbers"), r.songs.map { it.title })
    }

    @Test fun everyWordCanBeAnywhere() {
        val r = SearchIndex.of(songs).find("numb linkin park")
        assertEquals(setOf("Numb", "Numb / Encore"), r.songs.map { it.title }.toSet())
        val lp = SearchIndex.of(songs).find("Linkin Park")
        assertTrue(lp.artists.any { it.name == "Linkin Park" })
        assertEquals(3, lp.songs.size)
        assertEquals(setOf("Hybrid Theory", "Meteora", "Collision Course"), lp.albums.map { it.title }.toSet())
    }

    @Test fun accentsAndShortSearches() {
        assertEquals(listOf("Déjà Vu"), SearchIndex.of(songs).find("deja vu").songs.map { it.title })
        assertTrue(SearchIndex.of(songs).find("n").isEmpty)
    }
}
