package com.andy.jellywave

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Parses answers recorded from real Jellyfin 12.4, Emby 4.10 and Plex 1.43 servers (three test songs, one with an .lrc file). */
class RealServerJsonTest {
    private fun res(name: String) = JSONObject(javaClass.getResource("/servers/$name")!!.readText())

    @Test fun jellyfinLibrary() {
        val items = res("jellyfin_tracks.json").getJSONArray("Items")
        val tracks = (0 until items.length()).map { JellyfinApi.parseTrack(items.getJSONObject(it)) }
        assertEquals(listOf("Song 1", "Song 2", "Song 3"), tracks.map { it.title })
        val t = tracks[0]
        assertEquals("jf:75aa1ae4dcf0d677fd5d92479e3af2b6", t.key)
        assertEquals("jf:album:e2871a0c53bc17c0a609497a73e22c3d", t.albumKey)
        assertEquals("flac", t.container)
        assertEquals(2001, t.year)
        assertEquals("Rock", t.genre)
    }

    @Test fun embyLibrary() {
        val items = res("emby_tracks.json").getJSONArray("Items")
        val tracks = (0 until items.length()).map { JellyfinApi.parseTrack(items.getJSONObject(it), ServerKind.EMBY, "ed4d5fef7") }
        assertEquals(listOf("Song 1", "Song 2", "Song 3"), tracks.map { it.title })
        val t = tracks[0]
        assertEquals("emby:ed4d5fef7~9", t.key)
        assertEquals("emby:album:ed4d5fef7~11", t.albumKey)
        assertEquals("Test Band", t.artist)
        assertEquals("First Record", t.album)
        assertEquals(20_000L, t.durationMs)
        assertEquals(2001, t.year)
        assertEquals("Rock", t.genre)
        assertEquals("flac", t.container)
        assertTrue(t.addedAt > 1_700_000_000L)
        assertEquals(1, tracks.map { it.albumKey }.distinct().size)
    }

    @Test fun plexLibrary() {
        val albums = res("plex_albums.json").getJSONObject("MediaContainer").getJSONArray("Metadata")
        val genres = (0 until albums.length()).map { albums.getJSONObject(it) }.associate { a ->
            val g = a.optJSONArray("Genre")
            a.getString("ratingKey") to (0 until (g?.length() ?: 0)).map { g!!.getJSONObject(it).getString("tag") }
        }
        val items = res("plex_tracks.json").getJSONObject("MediaContainer").getJSONArray("Metadata")
        val tracks = (0 until items.length()).map { items.getJSONObject(it) }.map { PlexApi.parseTrack(it, "pea4a8bbe", genres[it.getString("parentRatingKey")].orEmpty()) }
        assertEquals(listOf("Song 1", "Song 2", "Song 3"), tracks.map { it.title })
        val t = tracks[0]
        assertEquals("plex:pea4a8bbe~3", t.key)
        assertEquals("plex:album:pea4a8bbe~2", t.albumKey)
        assertEquals("Test Band", t.artist)
        assertEquals("First Record", t.album)
        assertEquals(1, t.trackNo)
        assertEquals(20_000L, t.durationMs)
        assertEquals(2001, t.year)
        assertEquals("flac", t.container)
        assertEquals("Rock", t.genre)
        assertTrue(t.uri.startsWith("/library/parts/"))
        assertTrue(t.art!!.startsWith("plximg:/library/metadata/2/thumb/"))
    }
}
