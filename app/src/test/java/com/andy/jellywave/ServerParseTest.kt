package com.andy.jellywave

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerParseTest {
    private val jfSong = JSONObject(
        """{"Id":"0123456789abcdef0123456789abcdef","Name":"Song","Artists":["A","B"],"AlbumArtist":"A","Album":"Al",
           "AlbumId":"aa11","AlbumPrimaryImageTag":"tag1","RunTimeTicks":2150000000,"IndexNumber":3,"ParentIndexNumber":2,
           "ProductionYear":2001,"NormalizationGain":-6.5,"DateCreated":"2024-01-02T03:04:05.0000000Z","Container":"flac",
           "Genres":["Rock","Pop"]}"""
    )

    @Test fun jellyfinSongsKeepTheirOldKeys() {
        val t = JellyfinApi.parseTrack(jfSong)
        assertEquals("jf:0123456789abcdef0123456789abcdef", t.key)
        assertEquals("0123456789abcdef0123456789abcdef", t.id)
        assertEquals("jf:album:aa11", t.albumKey)
        assertEquals("jfimg:aa11:tag1", t.art)
        assertEquals("A, B", t.artist)
        assertEquals(215_000L, t.durationMs)
        assertEquals(3, t.trackNo)
        assertEquals(2, t.discNo)
        assertEquals(-6.5f, t.gainDb!!, 0.001f)
        assertEquals("flac", t.container)
        assertEquals("Rock", t.genre)
        assertEquals("Rock|Pop", t.genres)
        assertEquals(1704164645L, t.addedAt)
    }

    @Test fun embySongsAreKeptApartFromOtherServers() {
        val o = JSONObject("""{"Id":"5521","Name":"S","AlbumArtist":"X","Album":"Y","AlbumId":"77","DateCreated":"2024-01-02T03:04:05.0000000"}""")
        val t = JellyfinApi.parseTrack(o, ServerKind.EMBY, "eabc")
        assertEquals("emby:eabc~5521", t.key)
        assertEquals("eabc~5521", t.id)
        assertEquals("emby:album:eabc~77", t.albumKey)
        assertEquals("5521", t.uri)
        // Images use the server's own id.
        assertEquals("jfimg:77:", t.art)
        assertEquals(1704164645L, t.addedAt)
    }

    @Test fun embyLivesUnderSlashEmby() {
        assertEquals("https://e.example/emby", JellyfinApi.apiBase(ServerKind.EMBY, "https://e.example/"))
        assertEquals("https://e.example/emby", JellyfinApi.apiBase(ServerKind.EMBY, "https://e.example/emby"))
        assertEquals("https://j.example", JellyfinApi.apiBase(ServerKind.JELLYFIN, "https://j.example/"))
        assertEquals("api_key", JellyfinApi.keyParam(ServerKind.EMBY))
        assertEquals("ApiKey", JellyfinApi.keyParam(ServerKind.JELLYFIN))
    }

    @Test fun lyricsBecomeLrcWithWordTimes() {
        val o = JSONObject("""{"Lyrics":[{"Start":12340000,"Text":"hello world","Cues":[{"Position":0,"Start":12340000},{"Position":6,"Start":15000000}]},{"Text":"plain"}]}""")
        assertEquals("[00:01.23]<00:01.23>hello <00:01.50>world\nplain\n", JellyfinApi.lyricsToLrc(o))
        assertNull(JellyfinApi.lyricsToLrc(JSONObject("{}")))
    }

    @Test fun embyLyricsBecomeLrc() {
        // As Emby's subtitle stream sends it (Stream.js).
        val o = JSONObject("""{"TrackEvents":[{"Text":"First line","StartPositionTicks":10000000,"EndPositionTicks":50000000},{"Text":"Second line","StartPositionTicks":50000000}]}""")
        assertEquals("[00:01.00]First line\n[00:05.00]Second line\n", JellyfinApi.embyEventsToLrc(o))
    }

    private val plexTrack = JSONObject(
        """{"ratingKey":"123","key":"/library/metadata/123","parentRatingKey":"122","grandparentRatingKey":"121","type":"track",
           "title":"Song","grandparentTitle":"Band","parentTitle":"Record","originalTitle":"Band feat. Guest","index":4,"parentIndex":1,
           "parentYear":1999,"parentThumb":"/library/metadata/122/thumb/1600000000","duration":201000,"addedAt":1600000000,"userRating":10,
           "Media":[{"duration":201000,"container":"flac","Part":[{"key":"/library/parts/456/1600000000/file.flac","container":"flac"}]}]}"""
    )

    @Test fun plexTracks() {
        val t = PlexApi.parseTrack(plexTrack, "p1a2b3c4d", listOf("Jazz", "Soul"))
        assertEquals("plex:p1a2b3c4d~123", t.key)
        assertEquals("p1a2b3c4d~123", t.id)
        assertEquals("plex:album:p1a2b3c4d~122", t.albumKey)
        assertEquals("Band feat. Guest", t.artist)
        assertEquals("Band", t.albumArtist)
        assertEquals("Record", t.album)
        assertEquals(201_000L, t.durationMs)
        assertEquals(4, t.trackNo)
        assertEquals(1999, t.year)
        assertEquals("/library/parts/456/1600000000/file.flac", t.uri)
        assertEquals("plximg:/library/metadata/122/thumb/1600000000", t.art)
        assertEquals("flac", t.container)
        assertEquals("Jazz", t.genre)
        assertEquals("Jazz|Soul", t.genres)
        assertEquals(Source.JELLYFIN, t.source)
    }

    @Test fun plexTrackWithoutExtras() {
        val t = PlexApi.parseTrack(JSONObject("""{"ratingKey":"9","title":"T","grandparentTitle":"G","parentTitle":"","index":1}"""))
        assertEquals("plex:9", t.key)
        assertEquals("G", t.artist)
        assertEquals("Unknown album", t.album)
        assertEquals("", t.uri)
        assertNull(t.art)
    }

    @Test fun plexServersPreferDirectRemoteThenHomeThenRelay() {
        val arr = JSONArray(
            """[{"name":"Home","provides":"server","clientIdentifier":"m1","accessToken":"tok","owned":true,"connections":[
                 {"uri":"https://1-2-3-4.abc.plex.direct:32400","local":false,"relay":true},
                 {"uri":"http://192.168.1.5:32400","local":true,"relay":false},
                 {"uri":"https://5-6-7-8.abc.plex.direct:32400","local":false,"relay":false}]},
               {"name":"Phone","provides":"client,player","clientIdentifier":"m2"}]"""
        )
        val list = PlexApi.parseResources(arr)
        assertEquals(1, list.size)
        val c = list[0]
        assertEquals("Home", c.name)
        assertEquals("tok", c.token)
        assertTrue(c.owned)
        assertEquals(
            listOf("https://5-6-7-8.abc.plex.direct:32400", "http://192.168.1.5:32400", "https://1-2-3-4.abc.plex.direct:32400"),
            c.connections.map { it.uri },
        )
    }

    @Test fun accountsSurviveSaving() {
        val a = ServerAccount("s1", ServerKind.PLEX, "https://x", "u", "Andy", "t", "Home", "pab", "mid", "https://x\nhttp://y")
        assertEquals(a, ServerAccount.fromJson(JSONObject(a.toJson().toString())))
        // Accounts saved without newer fields still load.
        val old = ServerAccount.fromJson(JSONObject("""{"id":"jf0","kind":"JELLYFIN","url":"https://j","uid":"u","user":"A","token":"t","name":"N"}"""))
        assertEquals(ServerKind.JELLYFIN, old.kind)
        assertEquals("", old.ns)
    }

    @Test fun encodesForPathsAndQueries() {
        assertEquals("AC%2FDC%20%26%20Friends", urlEnc("AC/DC & Friends"))
    }

    @Test fun plexStreamsAreKeyedWithoutTheToken() {
        val a = "https://p.example/library/parts/1/2/file.flac?X-Plex-Token=aaa"
        val b = "https://p.example/library/parts/1/2/file.flac?X-Plex-Token=bbb"
        assertEquals(StreamKey.of(a), StreamKey.of(b))
        assertFalse(StreamKey.isConverted(a))
        assertTrue(StreamKey.isConverted("https://p.example/music/:/transcode/universal/start.mp3?path=x"))
    }
}
