package com.andy.jellywave

import com.andy.jellywave.mix.MixPlay
import com.andy.jellywave.mix.MixSong
import com.andy.jellywave.mix.TasteModel
import com.andy.jellywave.mix.TasteModel.Event
import com.andy.jellywave.mix.TasteModel.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class TasteModelTest {
    private val now = 1_800_000_000L
    private val day = 86_400L
    private fun song(key: String, artist: String, plays: Int = 0, fav: Boolean = false) =
        MixSong(key, key, artist, artist, "album", listOf("electronic"), plays = plays, favorite = fav)

    private val lib = listOf(
        song("a1", "Artist A"), song("a2", "Artist A"), song("a3", "Artist A"),
        song("b1", "Artist B"), song("b2", "Artist B"),
        song("c1", "Artist C", plays = 40), song("d1", "Artist D", fav = true),
    )

    private fun play(k: String, daysAgo: Int = 1, ms: Long = 200_000) = Event(k, now - daysAgo * day, ms, 200_000, Kind.PLAY)
    private fun skip(k: String, daysAgo: Int = 1) = Event(k, now - daysAgo * day, 8_000, 200_000, Kind.SKIP)

    @Test fun playsCountForAndSkipsAgainst() {
        val m = TasteModel.build(listOf(play("a1"), play("a1"), skip("b1"), skip("b1", 40)), emptyList(), lib, nowSec = now)
        assertTrue(m.score(lib[0]) > 0)
        assertTrue(m.score(lib[3]) < 0)
        // Artist A's other songs get a lift from a1; Artist B's from b1's skips go the other way.
        assertTrue(m.score(lib[1]) > m.score(lib[4]))
    }

    @Test fun likesAndServerPlayCountsCount() {
        val m = TasteModel.build(emptyList(), emptyList(), lib, nowSec = now)
        assertTrue(m.score(lib[5]) > 0) // 40 plays on the server
        assertTrue(m.score(lib[6]) > m.score(lib[0])) // a like beats nothing
    }

    @Test fun oldListeningFades() {
        val recent = TasteModel.build(listOf(play("a1", 2)), emptyList(), lib, nowSec = now)
        val old = TasteModel.build(listOf(play("a1", 400)), emptyList(), lib, nowSec = now)
        assertTrue(recent.songs.getValue("a1") > old.songs.getValue("a1") * 4)
    }

    @Test fun dontPlayThisAndUndo() {
        val nope = Event("a2", now - 100, 0, 0, Kind.DISLIKE)
        val m = TasteModel.build(listOf(nope), emptyList(), lib, nowSec = now)
        assertTrue("a2" in m.avoid)
        assertEquals(-100f, m.score(lib[1]))
        val undone = TasteModel.build(listOf(nope, Event("a2", now - 50, 0, 0, Kind.UNDISLIKE)), emptyList(), lib, nowSec = now)
        assertFalse("a2" in undone.avoid)
    }

    @Test fun lettingASkippedSongBackInClearsItWithoutMakingItAFavorite() {
        val skips = listOf(skip("b2", 3), skip("b2", 1))
        val before = TasteModel.build(skips, emptyList(), lib, nowSec = now)
        assertTrue("b2" in before.avoid)
        val after = TasteModel.build(skips + Event("b2", now - 10, 0, 0, Kind.UNDISLIKE), emptyList(), lib, nowSec = now)
        assertFalse("b2" in after.avoid)
        // Taking back a "don't play this" that was never given changes nothing else.
        assertEquals(before.songs.getValue("b2"), after.songs.getValue("b2"), 1e-4f)
        // Skipped twice more afterwards: left out again.
        val again = TasteModel.build(skips + Event("b2", now - 10, 0, 0, Kind.UNDISLIKE) + skip("b2", 0) + skip("b2", 0).copy(at = now - 1), emptyList(), lib, nowSec = now)
        assertTrue("b2" in again.avoid)
    }

    @Test fun dislikingTwiceThenUndoingEndsWhereItStarted() {
        val base = TasteModel.build(listOf(play("a1")), emptyList(), lib, nowSec = now)
        val m = TasteModel.build(
            listOf(play("a1"), Event("a1", now - 30, 0, 0, Kind.DISLIKE), Event("a1", now - 20, 0, 0, Kind.DISLIKE), Event("a1", now - 10, 0, 0, Kind.UNDISLIKE)),
            emptyList(), lib, nowSec = now,
        )
        assertFalse("a1" in m.avoid)
        assertEquals(base.songs.getValue("a1"), m.songs.getValue("a1"), 1e-4f)
    }

    @Test fun skippedOverAndOverIsAvoidedForAWhile() {
        val m = TasteModel.build(listOf(skip("b2", 3), skip("b2", 1)), emptyList(), lib, nowSec = now)
        assertTrue("b2" in m.avoid)
        // Played through after the skips: forgiven.
        val forgiven = TasteModel.build(listOf(skip("b2", 5), skip("b2", 4), play("b2", 1)), emptyList(), lib, nowSec = now)
        assertFalse("b2" in forgiven.avoid)
        // Long ago: forgiven too.
        val longAgo = TasteModel.build(listOf(skip("b2", 90), skip("b2", 80)), emptyList(), lib, nowSec = now)
        assertFalse("b2" in longAgo.avoid)
    }

    @Test fun historyCounts() {
        val m = TasteModel.build(emptyList(), List(10) { MixPlay("b1", now - it * day) }, lib, nowSec = now)
        assertTrue(m.score(lib[3]) > 0)
    }

    @Test fun eventLinesRoundTrip() {
        val e = Event("jf:abc123", now, 123_000, 200_000, Kind.SKIP)
        assertEquals(e, Event.parse(e.line()))
        assertNull(Event.parse("garbage"))
        assertEquals(Kind.SKIP, Event.classify(10_000, 200_000, userLeft = true))
        assertEquals(Kind.PLAY, Event.classify(10_000, 200_000, userLeft = false)) // it ended by itself (a short track)
        assertEquals(Kind.PLAY, Event.classify(120_000, 200_000, userLeft = true))
    }

    @Test fun drawLeansTowardLikedButStaysVaried() {
        val pool = (1..50).map { it }
        val r = Random(4)
        val picks = (0 until 200).flatMap { TasteModel.leaningDraw(pool, 5, { if (it <= 10) 3f else 0f }, r) }
        val liked = picks.count { it <= 10 }
        assertTrue("leans toward liked: $liked of ${picks.size}", liked > picks.size * 0.5)
        assertTrue("still varied", picks.toSet().size > 30)
    }
}
