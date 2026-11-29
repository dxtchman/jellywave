package com.andy.jellywave

import com.andy.jellywave.mix.Dates
import com.andy.jellywave.mix.ImportMatcher
import com.andy.jellywave.mix.Importers
import com.andy.jellywave.mix.Listen
import com.andy.jellywave.mix.ListenFile
import com.andy.jellywave.mix.ListenStats
import com.andy.jellywave.mix.MixSong
import com.andy.jellywave.mix.Xlsx
import com.andy.jellywave.mix.mergeListens
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImportTest {
    private val lib = listOf(
        MixSong("jf:1", "One More Time", "Daft Punk", "Daft Punk", "Discovery", listOf("House"), 2001, 320_000),
        MixSong("jf:2", "Digital Love", "Daft Punk", "Daft Punk", "Discovery", listOf("House"), 2001, 300_000),
        MixSong("jf:3", "Halo", "Beyoncé", "Beyoncé", "I Am... Sasha Fierce", listOf("R&B"), 2008, 260_000),
    )

    @Test fun spotifyExtendedHistory() {
        val b = Importers.read("Streaming_History_Audio_2023.json", """[
            {"ts":"2023-03-01T08:15:00Z","ms_played":200000,"master_metadata_track_name":"One More Time","master_metadata_album_artist_name":"Daft Punk","master_metadata_album_album_name":"Discovery"},
            {"ts":"2023-03-01T09:00:00Z","ms_played":900000,"master_metadata_track_name":null,"episode_name":"A podcast"},
            {"ts":"2023-03-01T09:30:00Z","ms_played":10000,"master_metadata_track_name":"Digital Love","master_metadata_album_artist_name":"Daft Punk"}
        ]""")
        assertEquals(1, b.listens.size)
        val l = b.listens[0]
        assertEquals(Dates.days(2023, 3, 1) * 86400 + 8 * 3600 + 15 * 60, l.at)
        assertEquals("spotify", l.source)
        assertTrue(b.notes.single().contains("1 podcast"))
    }

    @Test fun spotifyAccountDataLibraryAndPlaylists() {
        val h = Importers.read("StreamingHistory_music_0.json", """[{"endTime":"2023-03-01 08:18","artistName":"Daft Punk","trackName":"One More Time","msPlayed":240000}]""")
        assertEquals(Dates.days(2023, 3, 1) * 86400 + 8 * 3600 + 18 * 60 - 240, h.listens.single().at)
        val lib = Importers.read("YourLibrary.json", """{"tracks":[{"artist":"Daft Punk","album":"Discovery","track":"One More Time","uri":"spotify:track:x"}],"albums":[]}""")
        assertEquals("One More Time", lib.liked.single().title)
        val pl = Importers.read("Playlist1.json", """{"playlists":[{"name":"Road trip","items":[{"track":{"trackName":"Digital Love","artistName":"Daft Punk","albumName":"Discovery"},"episode":null},{"track":null,"episode":{"episodeName":"x"}}]}]}""")
        assertEquals("Road trip", pl.playlists.single().name)
        assertEquals(1, pl.playlists.single().songs.size)
    }

    @Test fun youtubeMusicTakeout() {
        val b = Importers.read("watch-history.json", """[
            {"header":"YouTube Music","title":"Watched One More Time","titleUrl":"https://music.youtube.com/watch?v=x","subtitles":[{"name":"Daft Punk - Topic","url":"x"}],"time":"2023-03-02T10:00:00.123Z","products":["YouTube"]},
            {"header":"YouTube","title":"Watched a cat video","titleUrl":"https://www.youtube.com/watch?v=y","time":"2023-03-02T11:00:00Z"}
        ]""")
        val l = b.listens.single()
        assertEquals("Daft Punk", l.artist)
        assertEquals("One More Time", l.title)
        assertEquals("youtube", l.source)
    }

    @Test fun appleMusicDailyTracks() {
        val csv = "Country,Track Identifier,Media type,Date Played,Hours,Play Duration Milliseconds,Source Type,Play Count,Skip Count,Ignore For Recommendations,Track Reference,Track Description\n" +
            "US,123,AUDIO,20230305,\"13, 14\",480000,ORIGINATING_DEVICE,2,0,,456,Daft Punk - One More Time\n"
        val b = Importers.read("Apple Music - Play History Daily Tracks.csv", csv)
        assertEquals(2, b.listens.size)
        assertEquals(240_000L, b.listens[0].ms)
        assertEquals(Dates.days(2023, 3, 5) * 86400 + 13 * 3600, b.listens[0].at)
        assertEquals("apple", b.listens[0].source)
    }

    @Test fun playlistCsvAndLikedCsv() {
        val pl = Importers.read("Gym hits.csv", "Track URI,Track Name,Artist Name(s),Album Name\nspotify:track:1,Halo,Beyoncé,I Am... Sasha Fierce\n")
        assertEquals("Gym hits", pl.playlists.single().name)
        val liked = Importers.read("music library songs.csv", "Song Title,Album Title,Artist Name 1\nDigital Love,Discovery,Daft Punk\n")
        assertEquals("Digital Love", liked.liked.single().title)
    }

    @Test fun deezerSpreadsheet() {
        val strings = Xlsx.sharedStrings("<sst><si><t>Song Title</t></si><si><t>Artist</t></si><si><t>Listening Time</t></si><si><t>Date</t></si><si><t>Halo</t></si><si><t>Beyoncé</t></si><si><t>2023-04-01 21:10:00</t></si></sst>")
        val sheet = "<sheetData><row r=\"1\"><c r=\"A1\" t=\"s\"><v>0</v></c><c r=\"B1\" t=\"s\"><v>1</v></c><c r=\"C1\" t=\"s\"><v>2</v></c><c r=\"D1\" t=\"s\"><v>3</v></c></row>" +
            "<row r=\"2\"><c r=\"A2\" t=\"s\"><v>4</v></c><c r=\"B2\" t=\"s\"><v>5</v></c><c r=\"C2\"><v>187</v></c><c r=\"D2\" t=\"s\"><v>6</v></c></row></sheetData>"
        val b = Importers.readTable("deezer-data_123.xlsx", Xlsx.rows(sheet, strings))
        val l = b.listens.single()
        assertEquals("Halo", l.title)
        assertEquals(187_000L, l.ms)
        assertEquals("deezer", l.source)
    }

    @Test fun lastFmAndListenBrainzAndPlex() {
        val (ls, pages) = Importers.lastFmPage("""{"recenttracks":{"track":[
            {"artist":{"#text":"Daft Punk"},"name":"One More Time","album":{"#text":"Discovery"},"@attr":{"nowplaying":"true"}},
            {"artist":{"#text":"Daft Punk"},"name":"Digital Love","album":{"#text":"Discovery"},"date":{"uts":"1680000000","#text":"x"}}
        ],"@attr":{"page":"1","totalPages":"12"}}}""")
        assertEquals(12, pages)
        assertEquals(1, ls.size)
        assertEquals(1_680_000_000L, ls[0].at)
        val lb = Importers.read("listens.json", """{"payload":{"listens":[{"listened_at":1680000100,"track_metadata":{"artist_name":"Beyoncé","track_name":"Halo","release_name":"I Am... Sasha Fierce"}}]}}""")
        assertEquals("listenbrainz", lb.listens.single().source)
        val plex = Importers.plexHistory("""{"MediaContainer":{"Metadata":[{"type":"track","title":"Halo","grandparentTitle":"Beyoncé","parentTitle":"I Am... Sasha Fierce","viewedAt":1680000200},{"type":"movie","title":"x","viewedAt":1}]}}""")
        assertEquals(1, plex.size)
    }

    @Test fun matchingAcrossSpellings() {
        val b = Importers.read("Streaming_History_Audio_2023.json", """[
            {"ts":"2023-03-01T08:15:00Z","ms_played":200000,"master_metadata_track_name":"One More Time - Radio Edit","master_metadata_album_artist_name":"Daft Punk","master_metadata_album_album_name":"x"},
            {"ts":"2023-03-01T08:20:00Z","ms_played":200000,"master_metadata_track_name":"Halo (feat. Nobody)","master_metadata_album_artist_name":"Beyoncé","master_metadata_album_album_name":"x"},
            {"ts":"2023-03-01T08:25:00Z","ms_played":200000,"master_metadata_track_name":"Unknown Song","master_metadata_album_artist_name":"Someone","master_metadata_album_album_name":"x"},
            {"ts":"2023-03-01T08:29:00Z","ms_played":200000,"master_metadata_track_name":"Unknown Song","master_metadata_album_artist_name":"Someone","master_metadata_album_album_name":"x"}
        ]""")
        val r = ImportMatcher(lib).match(b)
        assertEquals(2, r.matchedListens)
        assertEquals(listOf("jf:1", "jf:3"), r.listens.mapNotNull { it.key })
        assertEquals("House", r.listens[0].genre)
        assertEquals(Triple("Someone", "Unknown Song", 2), r.missing.single())
    }

    @Test fun datesAndSaving() {
        assertEquals(0L, Dates.parse("1970-01-01T00:00:00Z"))
        assertEquals(3600L, Dates.parse("1970-01-01T02:00:00+01:00"))
        assertEquals(1_680_000_000L, Dates.parse("1680000000000"))
        assertEquals(Dates.days(2023, 3, 5) * 86400 + 21 * 3600 + 10 * 60, Dates.parse("5 Mar 2023, 21:10"))
        assertNull(Dates.parse("not a date"))
        val a = listOf(Listen(1, 200_000, "A\tB", "T", key = "jf:1", source = "spotify"))
        val back = ListenFile.read(ListenFile.write(a))
        assertEquals("A B", back.single().artist)
        assertEquals("jf:1", back.single().key)
        assertEquals(1, mergeListens(back, a.map { it.copy(artist = "A B") }).size)
    }

    @Test fun statsAndWrapped() {
        // Every evening at 23:00 UTC for 10 days in a row, mostly one song.
        val base = Dates.days(2023, 6, 1) * 86400
        val listens = (0 until 10).flatMap { d ->
            List(4) { i -> Listen(base + d * 86400 + 23 * 3600 + i * 300, 240_000, "Daft Punk", if (i == 0) "Digital Love" else "One More Time", "Discovery", "House", if (i == 0) "jf:2" else "jf:1", "spotify") }
        } + Listen(base - 86400 * 400, 240_000, "Old Artist", "Old Song")
        val s = ListenStats.compute(listens, base, base + 30 * 86400, 0)
        assertEquals(40, s.plays)
        assertEquals(160L, s.minutes)
        assertEquals("One More Time", s.topSongs.first().name)
        assertEquals(30, s.topSongs.first().plays)
        assertEquals("Daft Punk", s.topArtists.first().name)
        assertEquals(23, s.peakHour)
        assertEquals(10, s.longestStreak)
        assertEquals(1, s.newArtists)
        assertEquals(mapOf("spotify" to 40), s.sources)
        assertEquals("The Repeater", s.personality.name)
        // The same plays seen from UTC+2 happen at 1 am.
        assertEquals(1, ListenStats.compute(listens, base, base + 30 * 86400, 7200).peakHour)
    }
}
