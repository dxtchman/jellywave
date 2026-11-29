package com.andy.jellywave

import org.junit.Assert.assertEquals
import org.junit.Test

class IdMigrationTest {
    private fun song(id: String, title: String, artist: String, album: String, track: Int, ms: Long) = Track(
        key = "jf:$id", source = Source.JELLYFIN, title = title, artist = artist, album = album,
        albumKey = "jf:album:$album", albumArtist = artist, durationMs = ms, trackNo = track, discNo = 1, year = 2012,
        uri = "", art = null, notifArt = null, folder = "", path = "", gainDb = null, addedAt = 0, container = "flac", genre = "Rock",
    )

    @Test fun movedSongsFindTheirNewCopies() {
        val gone = listOf(
            song("old1", "Fuck Time", "Green Day", "¡Dos!", 2, 165_000),
            song("old2", "Intro", "Artist A", "Album 1", 1, 60_000),
            song("old3", "Intro", "Artist A", "Album 2", 1, 90_000), // same title on another album
            song("old4", "Gone For Good", "Nobody", "Nothing", 1, 200_000),
        )
        val now = listOf(
            song("new3", "Intro", "Artist A", "Album 2", 1, 90_000),
            song("new1", "Fuck Time", "Green Day", "¡Dos!", 2, 165_400),
            song("new2", "Intro", "Artist A", "Album 1", 1, 60_100),
        )
        assertEquals(mapOf("old1" to "new1", "old2" to "new2", "old3" to "new3"), IdMigration.match(gone, now))
    }

    @Test fun aDifferentLengthIsADifferentRecording() {
        val gone = listOf(song("old", "Song", "Band", "Live", 1, 300_000))
        val now = listOf(song("new", "Song", "Band", "Studio", 1, 200_000))
        assertEquals(emptyMap<String, String>(), IdMigration.match(gone, now))
    }
}
