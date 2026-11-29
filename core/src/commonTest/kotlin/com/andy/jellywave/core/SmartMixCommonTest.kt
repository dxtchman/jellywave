package com.andy.jellywave.core

import com.andy.jellywave.mix.Daylist
import com.andy.jellywave.mix.MixSong
import com.andy.jellywave.mix.PromptMix
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The shared Daylist and sentence playlists, run on every platform (the iPhone's regex engine included). */
class SmartMixCommonTest {
    private val lib = (0 until 30).map { i ->
        val artist = listOf("Beyoncé", "Sigur Rós", "Daft Punk")[i % 3]
        MixSong("k$i", "Song $i", artist, artist, "Album", listOf(listOf("R&B", "Post-Rock", "House")[i % 3]), 1995 + i, 200_000, 0, 0, -1f)
    }

    @Test fun accentsAndPunctuation() {
        assertEquals("sigur rós post rock", com.andy.jellywave.mix.norm("Sigur Rós — Post-Rock!"))
        val q = PromptMix.parse("songs by Beyoncé from the 2010s", lib.flatMap { it.genres }.toSet(), lib.map { it.artist }.toSet())
        assertEquals(listOf("Beyoncé"), q.onlyArtists)
        assertEquals(2010..2019, q.years)
        val keys = PromptMix.build(q, lib, 0, 1)
        assertTrue(keys.isNotEmpty() && keys.all { k -> lib.first { it.key == k }.artist == "Beyoncé" })
    }

    @Test fun daylistNames() {
        val r = Daylist.build(lib, emptyList(), 7, 10, 0, 1)!!
        assertTrue(r.title.endsWith("sunday morning"), r.title)
    }
}
