package com.andy.jellywave.core

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CoreTest {
    @Test fun jellyfinSongs() {
        val tracks = parseObj(Fixtures.jellyfinTracks).arr("Items").objs().map { JellyfinClient.parseTrack(it) }
        assertEquals(listOf("Song 1", "Song 2", "Song 3"), tracks.map { it.title })
        val t = tracks[0]
        assertEquals("jf:75aa1ae4dcf0d677fd5d92479e3af2b6", t.key)
        assertEquals("jf:album:e2871a0c53bc17c0a609497a73e22c3d", t.albumKey)
        assertEquals("flac", t.container)
        assertEquals(2001, t.year)
        assertEquals(20_000L, t.durationMs)
        assertEquals("Rock", t.genre)
        assertTrue(t.addedAt > 1_700_000_000L)
    }

    @Test fun embySongs() {
        val tracks = parseObj(Fixtures.embyTracks).arr("Items").objs().map { JellyfinClient.parseTrack(it, ServerKind.EMBY, "ed4d5fef7") }
        val t = tracks[0]
        assertEquals("emby:ed4d5fef7~9", t.key)
        assertEquals("ed4d5fef7~9", t.id)
        assertEquals("emby:album:ed4d5fef7~11", t.albumKey)
        assertEquals("9", t.uri)
        assertEquals(2001, t.year)
        assertEquals("flac", t.container)
    }

    @Test fun plexSongs() {
        val albums = parseObj(Fixtures.plexAlbums).obj("MediaContainer")!!.arr("Metadata").objs()
        val genres = albums.associate { a -> a.str("ratingKey") to a.arr("Genre").objs().map { it.str("tag") } }
        val tracks = parseObj(Fixtures.plexTracks).obj("MediaContainer")!!.arr("Metadata").objs()
            .map { PlexClient.parseTrack(it, "pea4a8bbe", genres[it.str("parentRatingKey")].orEmpty()) }
        val t = tracks[0]
        assertEquals("plex:pea4a8bbe~3", t.key)
        assertEquals("plex:album:pea4a8bbe~2", t.albumKey)
        assertEquals("Rock", t.genre)
        assertEquals(1, t.trackNo)
        assertTrue(t.uri.startsWith("/library/parts/"))
        assertTrue(t.art!!.startsWith("plximg:/library/metadata/2/thumb/"))
    }

    @Test fun plexServerAddressesInOrder() {
        val list = PlexClient.parseResources(
            """[{"name":"Home","provides":"server","clientIdentifier":"m1","accessToken":"tok","owned":true,"connections":[
                 {"uri":"https://1-2-3-4.abc.plex.direct:32400","local":false,"relay":true},
                 {"uri":"http://192.168.1.5:32400","local":true,"relay":false},
                 {"uri":"https://5-6-7-8.abc.plex.direct:32400","local":false,"relay":false}]},
               {"name":"Phone","provides":"client,player","clientIdentifier":"m2"}]""",
        )
        assertEquals(1, list.size)
        assertEquals(listOf("https://5-6-7-8.abc.plex.direct:32400", "http://192.168.1.5:32400", "https://1-2-3-4.abc.plex.direct:32400"), list[0].connections.map { it.uri })
    }

    @Test fun lyricsFromServers() {
        val jf = parseObj("""{"Lyrics":[{"Start":12340000,"Text":"hello world","Cues":[{"Position":0,"Start":12340000},{"Position":6,"Start":15000000}]},{"Text":"plain"}]}""")
        assertEquals("[00:01.23]<00:01.23>hello <00:01.50>world\nplain\n", JellyfinClient.lyricsToLrc(jf))
        val emby = parseObj("""{"TrackEvents":[{"Text":"First line","StartPositionTicks":10000000},{"Text":"Second line","StartPositionTicks":50000000}]}""")
        assertEquals("[00:01.00]First line\n[00:05.00]Second line\n", JellyfinClient.embyEventsToLrc(emby))
        assertNull(JellyfinClient.lyricsToLrc(parseObj("{}")))
    }

    @Test fun lrcParsing() {
        val lines = Lyrics.parse("[ar:Someone]\n[offset:+500]\n[00:01.00]One &amp; two\n[00:05.50][00:09.00]Again <00:05.80>and\n")
        assertEquals(listOf(500L, 5000L, 8500L), lines.map { it.timeMs })
        assertEquals("One & two", lines[0].text)
        assertEquals("Again and", lines[1].text)
        assertEquals(-1, Lyrics.current(lines, 100))
        assertEquals(0, Lyrics.current(lines, 450))
        assertEquals(1, Lyrics.current(lines, 6000))
        assertEquals(listOf("words only", "second"), Lyrics.parse("\nwords only\nsecond\n\n").map { it.text })
    }

    @Test fun flatEqLeavesSoundAlone() {
        val dsp = EqDsp(2, 48000)
        dsp.configure(EqSettings(enabled = true), 0f, 1f)
        val buf = FloatArray(200) { ((it % 20) - 10) / 20f }
        val copy = buf.copyOf()
        dsp.process(buf, buf.size)
        assertTrue(buf.indices.all { abs(buf[it] - copy[it]) < 1e-6 })
    }

    @Test fun eqBoostChangesSound() {
        val dsp = EqDsp(1, 48000)
        dsp.configure(EqSettings(enabled = true, bands = listOf(12f) + List(9) { 0f }), 0f, 1f)
        // A 31 Hz tone gets louder (but never past full scale, thanks to the limiter).
        val buf = FloatArray(48000) { (0.3 * kotlin.math.sin(2 * kotlin.math.PI * 31 * it / 48000.0)).toFloat() }
        dsp.process(buf, buf.size)
        val peak = buf.drop(24000).maxOf { abs(it) }
        assertTrue(peak > 0.5f && peak <= 1f, "peak $peak")
    }

    @Test fun smallThings() {
        assertEquals("AC%2FDC%20%26%20Friends", urlEnc("AC/DC & Friends"))
        assertEquals("3:05", formatTime(185_000))
        assertEquals("1:01:01", formatTime(3_661_000))
        assertEquals("https://music.example.com", ServerAddress.normalize("music.example.com/"))
        assertEquals("http://192.168.1.20:8096", ServerAddress.normalize("192.168.1.20:8096"))
        assertEquals("https://e.example/emby", JellyfinClient.apiBase(ServerKind.EMBY, "https://e.example/"))
    }

    @Test fun streamAddresses() {
        val c = Client("dev1", "Test", "Linux")
        val jf = JellyfinClient(ServerAccount("a", ServerKind.JELLYFIN, "http://j:8096", "u1", "A", "tok", "J"), c)
        val t = Track("jf:abc", "S", "A", "Al", "jf:album:x", container = "flac", uri = "abc")
        assertEquals("http://j:8096/Audio/abc/stream?static=true&UserId=u1&DeviceId=dev1&ApiKey=tok", jf.streamUrl(t, 0, StreamProfile(null, true)))
        assertTrue(jf.streamUrl(t, 128, StreamProfile(null, true)).contains("TranscodingContainer=opus"))
        // An iPhone can't play Ogg, so a FLAC it can play goes direct, anything else becomes MP3.
        val ios = StreamProfile(setOf("mp3", "aac", "m4a", "flac", "alac", "wav"), false)
        assertTrue(jf.streamUrl(t, 0, ios).contains("/stream?static=true"))
        assertTrue(jf.streamUrl(t.copy(container = "ogg"), 0, ios).contains("TranscodingContainer=mp3"))
        val plex = PlexClient(ServerAccount("p", ServerKind.PLEX, "http://p:32400", "u", "A", "ptok", "P", ns = "pab"), c)
        val pt = Track("plex:pab~3", "S", "A", "Al", "plex:album:pab~2", container = "flac", uri = "/library/parts/1/2/file.flac")
        assertEquals("http://p:32400/library/parts/1/2/file.flac?X-Plex-Token=ptok", plex.streamUrl(pt, 0, StreamProfile(null, true)))
        assertTrue(plex.streamUrl(pt, 128, StreamProfile(null, true)).contains("/music/:/transcode/universal/start.mp3?path=%2Flibrary%2Fmetadata%2F3"))
    }
}
