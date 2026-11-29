package com.andy.jellywave.core

import com.andy.jellywave.mix.MixSong
import com.andy.jellywave.mix.PromptMix
import com.andy.jellywave.mix.Sonic
import com.andy.jellywave.mix.SoundMap
import com.andy.jellywave.mix.songIdentity
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SonicTest {
    /**
     * A sound map file like the PC's, in 8 dimensions: three groups of songs along an arc (calm, middle, loud),
     * a fourth group pointing somewhere else entirely, and a little of each song's own character, so songs in a
     * group are alike but not copies (about 90% alike, as on real maps).
     */
    private fun vec(a: Double, n: Int, other: Boolean = false): FloatArray {
        val v = FloatArray(8)
        if (other) v[7] = 1f else { v[0] = cos(a).toFloat(); v[1] = sin(a).toFloat(); v[2] = 0.3f }
        val r = kotlin.random.Random(n * 101 + 7)
        for (k in 3..6) v[k] = (r.nextFloat() - 0.5f) * 0.7f
        return SoundMap.normalize(v)
    }

    private fun mapFile(vectors: Map<String, FloatArray>, tags: Map<String, FloatArray>): ByteArray {
        val out = ArrayList<Byte>()
        fun i32(v: Int) { for (k in 0 until 4) out += ((v shr (8 * k)) and 255).toByte() }
        fun f32(v: Float) = i32(v.toBits())
        "JWS1".forEach { out += it.code.toByte() }
        i32(1); i32(vectors.size); i32(8); i32(tags.size)
        for ((name, v) in tags) {
            val nb = name.encodeToByteArray()
            out += (nb.size and 255).toByte(); out += 0
            nb.forEach { out += it }
            v.forEach { f32(it) }
        }
        for ((id, v) in vectors) {
            for (k in 0 until 16) out += id.substring(k * 2, k * 2 + 2).toInt(16).toByte()
            val scale = v.maxOf { kotlin.math.abs(it) } / 127f
            f32(scale)
            v.forEach { out += kotlin.math.round(it / scale).toInt().toByte() }
        }
        return out.toByteArray()
    }

    private fun id(n: Int) = n.toString(16).padStart(32, '0')
    private fun group(key: String) = key.removePrefix("jf:").toInt(16) / 10
    // 0..9 calm (0 rad), 10..19 middle (0.8), 20..29 loud (1.6), 30..39 something else entirely.
    private val vectors = (0 until 40).associate { id(it) to vec((it / 10) * 0.8, it, other = it >= 30) }
    private val tagPoints = mapOf("chill" to SoundMap.normalize(floatArrayOf(1f, 0f, 0.3f, 0f, 0f, 0f, 0f, 0f)), "metal" to SoundMap.normalize(floatArrayOf(cos(1.7).toFloat(), sin(1.7).toFloat(), 0.3f, 0f, 0f, 0f, 0f, 0f)))
    private val map = SoundMap.parse(mapFile(vectors, tagPoints))!!
    private val songs = (0 until 40).map { MixSong("jf:${id(it)}", "Song $it", "Artist ${it % 7}", "", "Album", emptyList()) }
    private val loud = SoundMap.normalize(floatArrayOf(cos(1.6).toFloat(), sin(1.6).toFloat(), 0.3f, 0f, 0f, 0f, 0f, 0f))

    @Test fun readsTheFile() {
        assertEquals(40, map.size)
        assertEquals(8, map.dim)
        assertEquals(setOf("chill", "metal"), map.tags.keys)
        assertTrue(map.rowOfKey("jf:${id(3)}") >= 0)
        assertEquals(-1, map.rowOfKey("local:5"))
        val same = map.sim(map.row(id(0)), map.row(id(1)))
        assertTrue(same in 0.75f..0.97f, "alike but not copies: $same")
    }

    @Test fun radioStaysCloseAndVaries() {
        val r = Sonic.radio(map, songs, listOf("jf:${id(0)}"), emptySet(), 6, 1)
        assertEquals(6, r.size)
        assertTrue(r.all { group(it) == 0 }, "all from the calm group: $r")
        assertTrue("jf:${id(0)}" !in r)
        // No artist twice in a row.
        val artists = r.map { k -> songs.first { it.key == k }.artist }
        assertTrue(artists.zipWithNext().none { it.first == it.second })
    }

    @Test fun adventureWalksFromOneToTheOther() {
        val path = Sonic.adventure(map, songs, "jf:${id(0)}", "jf:${id(25)}", steps = 6)
        assertEquals("jf:${id(0)}", path.first())
        assertEquals("jf:${id(25)}", path.last())
        assertEquals(7, path.size)
        val groups = path.map { group(it) }
        assertTrue(groups.zipWithNext().all { it.second >= it.first }, "moves steadily from calm to loud: $groups")
        assertTrue(1 in groups, "passes through the middle")
    }

    @Test fun flowKeepsAlikeSongsTogether() {
        val keys = listOf(0, 25, 1, 26, 2, 27).map { "jf:${id(it)}" }
        val ordered = Sonic.flow(map, keys).map { group(it) }
        assertEquals(1, ordered.zipWithNext().count { it.first != it.second }, "one change of group: $ordered")
    }

    @Test fun sentencesFindSongsBySound() {
        val q = PromptMix.parse("something heavy and loud", emptyList(), emptyList())
        val r = PromptMix.make(q, songs, 0, 1, PromptMix.SoundInput(map, loud))
        assertTrue(r.heard)
        assertTrue(r.keys.isNotEmpty())
        assertEquals(10, r.keys.count { group(it) == 2 }, "every loud song: ${r.keys}")
        assertTrue(r.keys.count { group(it) == 2 } >= r.keys.size * 0.7, "mostly loud songs: ${r.keys}")
        assertTrue(r.keys.none { group(it) == 0 || group(it) == 3 }, "none of the calm or unrelated: ${r.keys}")
    }

    @Test fun moodsWorkFromTheMapWithoutThePc() {
        val q = PromptMix.parse("chill songs", emptyList(), emptyList())
        val r = PromptMix.make(q, songs, 0, 2, PromptMix.SoundInput(map))
        assertEquals(10, r.keys.count { group(it) == 0 }, "every calm song: ${r.keys}")
        assertTrue(r.keys.count { group(it) == 0 } >= r.keys.size * 0.7 && r.keys.none { group(it) >= 2 }, "mostly calm, nothing loud or unrelated: ${r.keys}")
    }

    @Test fun leavesOutWhatWasSaidNo() {
        val q = PromptMix.parse("anything, no metal", emptyList(), emptyList())
        val r = PromptMix.make(q, songs, 0, 3, PromptMix.SoundInput(map))
        assertTrue(r.keys.none { group(it) == 2 }, "no loud songs: ${r.keys}")
    }

    @Test fun describesOnlyTheSound() {
        assertEquals("chill 90s hip hop for studying", PromptMix.describe("Make me an hour of chill 90s hip hop for studying, no Drake"))
        assertEquals("dark rainy night drive", PromptMix.describe("dark rainy night drive"))
        assertEquals("sad", PromptMix.describe("sad songs I haven't heard in a while"))
        assertEquals("", PromptMix.describe("my favorites"))
        val (main, excl) = PromptMix.captions("upbeat songs, no metal", PromptMix.parse("upbeat songs, no metal", emptyList(), emptyList()))
        assertEquals(listOf("Music that is upbeat.", "A upbeat song."), main)
        assertEquals(3, PromptMix.captions("songs for the gym", PromptMix.parse("songs for the gym", emptyList(), emptyList())).first.size)
        assertEquals(listOf("A metal song."), excl)
    }

    @Test fun creditsFromMusicBrainz() {
        val o = parseObj(
            """{"id":"rec1","relations":[
              {"type":"producer","artist":{"name":"Rick Rubin"}},
              {"type":"mix","artist":{"name":"Andy Wallace"}},
              {"type":"instrument","attributes":["guitar"],"artist":{"name":"John Frusciante"}},
              {"type":"performance","work":{"relations":[
                 {"type":"composer","artist":{"name":"Anthony Kiedis"}},{"type":"lyricist","artist":{"name":"Anthony Kiedis"}}]}}]}""",
        )
        val r = Credits.parse(o)
        assertEquals(listOf("Written by", "Produced by", "Performed by", "Engineering"), r.groups.map { it.first })
        assertEquals("Composer, Lyricist", r.groups[0].second.single().role)
        assertEquals("Guitar", r.groups[2].second.single().role)
        assertNotNull(r.link)
    }

    @Test fun copiesOfASongCountOnce() {
        assertEquals(songIdentity("Pink Floyd", "Another Brick in the Wall, Pt. 2"), songIdentity("Pink Floyd", "Another Brick in the Wall, Part II"))
        assertEquals(songIdentity("Rise Against", "But Tonight We Dance"), songIdentity("Rise Against", "But Tonight We Dance (live)"))
        assertEquals(songIdentity("Avicii", "Levels"), songIdentity("Avicii", "Levels - Radio Edit"))
        assertTrue(songIdentity("Avicii", "Levels") != songIdentity("Avicii", "Wake Me Up"))
    }

    @Test fun captionsLeaveOutArtistNames() {
        val q = PromptMix.parse("songs like Avicii but heavier", emptyList(), listOf("Avicii"))
        assertEquals(listOf("Avicii"), q.likeArtists)
        assertEquals("Music that is heavier.", PromptMix.captions("songs like Avicii but heavier", q).first.first())
        assertEquals("fall asleep", PromptMix.describe("something to fall asleep to"))
        assertEquals(listOf("sleep"), PromptMix.parse("something to fall asleep to", emptyList(), emptyList()).moods)
    }
}
