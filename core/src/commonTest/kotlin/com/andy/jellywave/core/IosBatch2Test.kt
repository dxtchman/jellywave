package com.andy.jellywave.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The iPhone app's playlist files, Last.fm signing, bios and song radio. */
class IosBatch2Test {
    private val library = listOf(
        Track("jf:0123456789abcdef0123456789abcdef", "Kill Everybody (KOAN Sound remix)", "Skrillex", "Kill Everybody", "jf:a1"),
        Track("jf:b2", "Legend", "Apashe", "Renaissance", "jf:a2"),
        Track("jf:b3", "Miles Away (Soltan remix)", "Zomboy", "Neon Grave Remixed", "jf:a3"),
    )

    @Test fun m3u() {
        val text = "#EXTM3U\n#EXTINF:240,Apashe - Legend\n/music/apashe/legend.flac\nhttps://jf/Audio/0123456789abcdef0123456789abcdef/stream\n#EXTINF:1,Nobody - Missing\nx.mp3\n"
        val r = PlaylistFiles.read("Road trip.m3u8", text, library)
        assertEquals("Road trip", r.name)
        assertEquals(listOf("jf:b2", "jf:0123456789abcdef0123456789abcdef"), r.matched.map { it.key })
        assertEquals(1, r.missed)
    }

    @Test fun csvFromExportify() {
        val text = "\"Track URI\",\"Track Name\",\"Artist Name(s)\",\"Album Name\"\n" +
            "\"spotify:track:1\",\"Miles Away (Soltan Remix)\",\"Zomboy, Soltan\",\"Neon Grave\"\n" +
            "\"spotify:track:2\",\"Legend\",\"Apashe\",\"Renaissance\"\n"
        val r = PlaylistFiles.read("liked.csv", text, library)
        assertEquals(listOf("jf:b3", "jf:b2"), r.matched.map { it.key })
        assertEquals(listOf("a", "b, c", "say \"hi\""), PlaylistFiles.csvRow("a,\"b, c\",\"say \"\"hi\"\"\""))
    }

    @Test fun xspfAndPls() {
        val xspf = "<playlist><trackList><track><creator>Apashe</creator><title>Legend</title></track><track><creator>Zomboy</creator><title>Miles Away (Soltan remix)</title></track></trackList></playlist>"
        assertEquals(2, PlaylistFiles.read("a.xspf", xspf, library).matched.size)
        val pls = "[playlist]\nFile1=x.mp3\nTitle1=Apashe - Legend\nNumberOfEntries=1\n"
        assertEquals(listOf("jf:b2"), PlaylistFiles.read("a.pls", pls, library).matched.map { it.key })
    }

    @Test fun lastfmSignature() {
        // md5("api_keyKmethodauth.getMobileSessionpasswordPusernameU" + "S")
        assertEquals(Md5.hex("api_keyKmethodauth.getMobileSessionpasswordPusernameUS"),
            Scrobbler.sign(mapOf("username" to "U", "method" to "auth.getMobileSession", "password" to "P", "api_key" to "K"), "S"))
    }

    @Test fun bioText() {
        assertEquals("Zomboy is a British producer.\nHe makes dubstep & more.",
            ArtistBios.plain("Zomboy is a <b>British</b> producer.<br/>He makes dubstep &amp; more. <a href=\"https://www.last.fm/music/Zomboy\">Read more on Last.fm</a>"))
    }

    @Test fun songRadio() {
        val lib = (0 until 60).map { Track("jf:$it", "S$it", "Artist ${it % 6}", "Al", "jf:al${it % 10}", genre = if (it % 2 == 0) "Dubstep" else "Jazz", year = 2015) }
        val r = RadioModes.similarTo(lib[0], lib, emptySet())
        assertEquals("jf:0", r.first().key)
        assertTrue(r.drop(1).all { it.genre == "Dubstep" || it.artist == "Artist 0" })
        assertTrue(r.drop(1).groupBy { it.artist }.filterKeys { it != "Artist 0" }.values.all { it.size <= 3 })
    }
}
