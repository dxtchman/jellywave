package com.andy.jellywave.core

import com.andy.jellywave.core.SmartPlaylists.Field
import com.andy.jellywave.core.SmartPlaylists.Op
import com.andy.jellywave.core.SmartPlaylists.Rule
import com.andy.jellywave.core.SmartPlaylists.Smart
import com.andy.jellywave.core.SmartPlaylists.Sort
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The iPhone app's radio directory reading and smart playlist rules. */
class IosExtrasTest {
    @Test fun radioStations() {
        val list = RadioBrowser.parse(
            """[{"stationuuid":"a1","name":" Deep House ","url_resolved":"https://x/live","tags":"house,deep house","country":"Germany","codec":"MP3","bitrate":128,"lastcheckok":1},
                {"stationuuid":"b2","name":"Broken","url_resolved":"https://y","lastcheckok":0}]""",
        )
        assertEquals(1, list.size)
        assertEquals("house, deep house • Germany • MP3 128 kbps", list[0].about)
        val t = list[0].track()
        assertEquals("radio:a1", t.key)
        assertEquals("https://x/live", t.uri)
        assertTrue(RadioBrowser.isRadio(t))
    }

    @Test fun smartRules() {
        val now = 1_800_000_000L
        val songs = listOf(
            Track("jf:1", "Bass Drop", "A", "X", "x", genre = "Dubstep", year = 2016, durationMs = 240_000, addedAt = now - 3 * 86_400),
            Track("jf:2", "Slow Jam", "B", "Y", "y", genre = "R&B", year = 1998, durationMs = 300_000, addedAt = now - 400 * 86_400),
            Track("jf:3", "Wobble", "C", "Z", "z", genre = "Dubstep", genres = "Dubstep|Riddim", year = 2020, durationMs = 180_000, addedAt = now - 40 * 86_400),
        )
        val f = SmartPlaylists.Facts(mapOf("jf:1" to 10, "jf:2" to 1), mapOf("jf:1" to now - 86_400, "jf:2" to now - 200 * 86_400), { it.key == "jf:3" }, now, 1)
        fun run(s: Smart) = SmartPlaylists.evaluate(s, songs, f).map { it.title }
        assertEquals(listOf("Bass Drop", "Wobble"), run(Smart("x", "", rules = listOf(Rule(Field.GENRE, Op.CONTAINS, "dub")), sort = Sort.TITLE)))
        assertEquals(listOf("Wobble"), run(Smart("x", "", rules = listOf(Rule(Field.PLAYED, Op.NEVER)))))
        assertEquals(listOf("Bass Drop", "Wobble"), run(Smart("x", "", false, listOf(Rule(Field.YEAR, Op.GT, "2015"), Rule(Field.FAVORITE, Op.YES)), Sort.TITLE)))
        assertEquals(listOf("Bass Drop"), run(Smart("x", "", sort = Sort.MOST_PLAYED, maxSongs = 1)))
    }
}
