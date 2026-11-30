package com.andy.jellywave

import com.andy.jellywave.SmartPlaylists.Field
import com.andy.jellywave.SmartPlaylists.Op
import com.andy.jellywave.SmartPlaylists.Rule
import com.andy.jellywave.SmartPlaylists.Smart
import com.andy.jellywave.SmartPlaylists.Sort
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

/** Smart playlists: rules, matching all or any, sorting, limits, and saving. */
class SmartPlaylistTest {
    private val now = 1_800_000_000L

    private fun t(id: Int, title: String, genre: String, year: Int, mins: Int, addedDaysAgo: Int) = Track(
        "local:$id", Source.LOCAL, title, "Artist $id", "Album", "a$id", "", mins * 60_000L, 1, 1, year, "", null, null, "", "", null,
        now - addedDaysAgo * 86_400L, "flac", genre,
    )

    private val songs = listOf(
        t(1, "Bass Drop", "Dubstep", 2016, 4, 3),
        t(2, "Slow Jam", "R&B", 1998, 5, 400),
        t(3, "Wobble", "Dubstep|Riddim", 2020, 3, 40),
        t(4, "Deep One", "Deep House", 2012, 7, 10),
    )

    private val facts = SmartPlaylists.Facts(
        plays = mapOf("local:1" to 10, "local:2" to 1, "local:4" to 5),
        lastPlayed = mapOf("local:1" to now - 2 * 86_400L, "local:2" to now - 200 * 86_400L, "local:4" to now - 100 * 86_400L),
        favorite = { it.key == "local:2" || it.key == "local:3" },
        disliked = { false },
        bpm = { mapOf("local:1" to 140.0, "local:3" to 150.0, "local:4" to 122.0)[it.key] },
        energy = { mapOf("local:1" to 0.9f, "local:3" to 0.8f, "local:4" to 0.5f)[it.key] },
        onDevice = { true },
        nowSec = now,
        day = 1,
    )

    private fun run(s: Smart) = SmartPlaylists.evaluate(s, songs, facts).map { it.title }

    @Test fun textRulesLookAtEveryGenre() {
        assertEquals(listOf("Bass Drop", "Wobble"), run(Smart("x", "", rules = listOf(Rule(Field.GENRE, Op.CONTAINS, "dub")), sort = Sort.TITLE)))
        assertEquals(listOf("Wobble"), run(Smart("x", "", rules = listOf(Rule(Field.GENRE, Op.IS, "riddim")))))
        assertEquals(listOf("Deep One", "Slow Jam"), run(Smart("x", "", rules = listOf(Rule(Field.GENRE, Op.NOT_CONTAINS, "dubstep")), sort = Sort.TITLE)))
    }

    @Test fun allOrAny() {
        val rules = listOf(Rule(Field.YEAR, Op.GT, "2015"), Rule(Field.FAVORITE, Op.YES))
        assertEquals(listOf("Wobble"), run(Smart("x", "", true, rules, Sort.TITLE)))
        assertEquals(listOf("Bass Drop", "Slow Jam", "Wobble"), run(Smart("x", "", false, rules, Sort.TITLE)))
    }

    @Test fun numbersDaysAndNever() {
        assertEquals(listOf("Bass Drop", "Wobble"), run(Smart("x", "", rules = listOf(Rule(Field.TEMPO, Op.BETWEEN, "130", "160")), sort = Sort.TEMPO)))
        assertEquals(listOf("Wobble"), run(Smart("x", "", rules = listOf(Rule(Field.PLAYED, Op.NEVER)))))
        assertEquals(listOf("Slow Jam", "Deep One"), run(Smart("x", "", rules = listOf(Rule(Field.PLAYED, Op.NOT_WITHIN, "90"), Rule(Field.PLAYS, Op.GT, "0")), sort = Sort.FORGOTTEN)))
        assertEquals(listOf("Bass Drop", "Deep One"), run(Smart("x", "", rules = listOf(Rule(Field.ADDED, Op.WITHIN, "30")), sort = Sort.NEWEST)))
        assertEquals(listOf("Deep One"), run(Smart("x", "", rules = listOf(Rule(Field.LENGTH, Op.GT, "6")))))
    }

    @Test fun sortingAndLimits() {
        assertEquals(listOf("Bass Drop", "Deep One"), run(Smart("x", "", sort = Sort.MOST_PLAYED, maxSongs = 2)))
        // About 8 minutes: songs are added while there's time left (the last one may run over).
        assertEquals(listOf("Bass Drop", "Deep One"), run(Smart("x", "", sort = Sort.TITLE, maxMinutes = 8)))
    }

    @Test fun savedAndReadBack() {
        val s = Smart("sp1", "Workout", false, listOf(Rule(Field.TEMPO, Op.BETWEEN, "120", "180"), Rule(Field.FAVORITE, Op.NO)), Sort.ENERGY, 40, 60)
        assertEquals(s, Smart.fromJson(JSONObject(s.toJson().toString())))
        assertEquals("Tempo (BPM) between 120 and 180 or Hearted no", SmartPlaylists.summary(s))
    }
}
