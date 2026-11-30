package com.andy.jellywave.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The iPhone app's Navidrome / Subsonic client: its MD5, the sign-in token, answers and songs. */
class SubsonicCommonTest {
    @Test fun md5MatchesTheStandard() {
        assertEquals("d41d8cd98f00b204e9800998ecf8427e", Md5.hex(""))
        assertEquals("9e107d9d372bb6826bd81d3542a419d6", Md5.hex("The quick brown fox jumps over the lazy dog"))
        // The Subsonic API's own example.
        assertEquals("26719a1196d2a940705a59634eb18eab", Md5.hex("sesamec19b2d"))
        assertEquals(32, Md5.hex("x".repeat(1000)).length)
    }

    @Test fun signInKeepsATokenNotThePassword() {
        val saved = SubsonicClient.savedToken("sesame", "c19b2d")
        assertEquals("c19b2d:26719a1196d2a940705a59634eb18eab", saved)
        assertTrue(SubsonicClient.authQuery("joe", saved).startsWith("u=joe&t=26719a1196d2a940705a59634eb18eab&s=c19b2d&v="))
    }

    @Test fun errorsAndSongs() {
        val e = runCatching { SubsonicClient.parseResponse("""{"subsonic-response":{"status":"failed","error":{"code":40,"message":"x"}}}""") }.exceptionOrNull()
        assertEquals("Wrong user name or password", e?.message)
        val t = SubsonicClient.parseSong(
            parseObj("""{"id":"abc","title":"Numb","album":"Meteora","albumId":"al9","artist":"Linkin Park","duration":185,"suffix":"FLAC",
                "coverArt":"al-al9","genres":[{"name":"Rock"},{"name":"Nu Metal"}],"replayGain":{"trackGain":-6.5}}"""),
            "s1",
        )
        assertEquals("sub:s1~abc", t.key)
        assertEquals("sub:album:s1~al9", t.albumKey)
        assertEquals(185_000L, t.durationMs)
        assertEquals("Rock|Nu Metal", t.genres)
        assertEquals("flac", t.container)
        assertEquals(-6.5f, t.gainDb)
        assertNull(SubsonicClient.parseSong(parseObj("""{"id":"1","title":"x"}""")).art)
    }
}
