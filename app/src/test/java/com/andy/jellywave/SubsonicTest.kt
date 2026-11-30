package com.andy.jellywave

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** Navidrome / Subsonic: signing requests in, reading answers and songs, and timed lyrics. */
class SubsonicTest {
    @Test fun signInKeepsATokenNotThePassword() {
        val saved = SubsonicApi.savedToken("sesame", salt = "c19b2d")
        assertEquals("c19b2d:" + SubsonicApi.md5("sesamec19b2d"), saved)
        assertTrue(!saved.contains("sesame"))
        // The example from the Subsonic API's own documentation.
        assertEquals("26719a1196d2a940705a59634eb18eab", SubsonicApi.md5("sesamec19b2d"))
        val q = SubsonicApi.authQuery("joe", saved)
        assertTrue(q.startsWith("u=joe&t=26719a1196d2a940705a59634eb18eab&s=c19b2d&v="))
        assertTrue(q.endsWith("&f=json"))
    }

    @Test fun errorsSayWhatWentWrong() {
        val bad = """{"subsonic-response":{"status":"failed","version":"1.16.1","error":{"code":40,"message":"Wrong username or password"}}}"""
        val e = runCatching { SubsonicApi.parseResponse(bad) }.exceptionOrNull()
        assertTrue(e is IOException)
        assertEquals("Wrong user name or password", e!!.message)
        val notSubsonic = runCatching { SubsonicApi.parseResponse("<html>Jellyfin</html>") }.exceptionOrNull()
        assertTrue(notSubsonic!!.message!!.contains("Navidrome"))
        val ok = SubsonicApi.parseResponse("""{"subsonic-response":{"status":"ok","version":"1.16.1","type":"navidrome"}}""")
        assertEquals("navidrome", ok.str("type"))
    }

    @Test fun songsReadWithOpenSubsonicExtras() {
        val j = JSONObject(
            """{"id":"abc123","title":"Numb","album":"Meteora","albumId":"al9","artist":"Linkin Park","displayAlbumArtist":"Linkin Park",
               "track":13,"discNumber":1,"year":2003,"duration":185,"suffix":"FLAC","coverArt":"al-al9","created":"2024-05-01T10:00:00Z",
               "genres":[{"name":"Rock"},{"name":"Nu Metal"}],"replayGain":{"trackGain":-6.5,"albumGain":-7.1},"starred":"2024-06-01T00:00:00Z"}""",
        )
        val t = SubsonicApi.parseSong(j, "s1234")
        assertEquals("sub:s1234~abc123", t.key)
        assertEquals("s1234~abc123", t.id)
        assertEquals("sub:album:s1234~al9", t.albumKey)
        assertEquals(185_000L, t.durationMs)
        assertEquals("subimg:al-al9", t.art)
        assertEquals("flac", t.container)
        assertEquals("Rock", t.genre)
        assertEquals("Rock|Nu Metal", t.genres)
        assertEquals(-6.5f, t.gainDb!!, 0.001f)
        assertEquals(1714557600L, t.addedAt)
        // Plain Subsonic: one genre, no extras.
        val plain = SubsonicApi.parseSong(JSONObject("""{"id":"7","title":"X","artist":"A","album":"B","genre":"Jazz","duration":60}"""))
        assertEquals("Jazz", plain.genre)
        assertEquals("", plain.genres)
        assertNull(plain.gainDb)
        assertNull(plain.art)
    }

    @Test fun timedLyricsBecomeLrc() {
        val o = JSONObject("""{"synced":true,"offset":0,"line":[{"start":0,"value":"First"},{"start":61250,"value":"Second"}]}""")
        assertEquals("[00:00.00]First\n[01:01.25]Second", SubsonicApi.structuredToLrc(o))
        val plain = JSONObject("""{"synced":false,"line":[{"value":"Just words"}]}""")
        assertEquals("Just words", SubsonicApi.structuredToLrc(plain))
    }
}
