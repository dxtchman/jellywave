package com.andy.jellywave

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class AutomixTest {
    @Test fun halfAndDoubleTimeAreTheSameTempo() {
        assertEquals(140.0, Automix.fold(70.0), 0.001)
        assertTrue(Automix.distance(Automix.fold(70.0), Automix.fold(141.0)) < 0.01)
    }

    @Test fun aSetIsChainedByTempo() {
        val bpm = mapOf("a" to 120.0, "b" to 150.0, "c" to 124.0, "d" to 128.0, "e" to 146.0)
        val o = Automix.order(bpm.keys.toList(), { bpm[it] }, "a", Random(1))
        assertEquals(listOf("a", "c", "d", "e", "b"), o)
    }

    @Test fun aWholeLibraryStepsThroughCloseTempos() {
        val r = Random(7)
        val bpm = (0 until 2000).associate { "s$it" to 85.0 + r.nextDouble() * 84.0 } + ("x" to 0.0)
        val keys = bpm.keys.toList()
        val o = Automix.order(keys, { k -> bpm[k]?.takeIf { it > 0 } }, "s0", Random(3))
        assertEquals(keys.size, o.size)
        assertEquals(keys.toSet(), o.toSet())
        assertEquals("s0", o.first())
        assertEquals("x", o.last()) // no tempo: at the end
        val known = o.dropLast(1)
        val jumps = known.zipWithNext { a, b -> Automix.distance(bpm[a]!!, bpm[b]!!) }
        // Neighbours sit in the same or the next 4% bin: under ~8% apart, with at most a couple of exceptions.
        assertTrue("too many big jumps: ${jumps.count { it > 0.085 }}", jumps.count { it > 0.085 } <= 2)
    }
}

class AutomixStyleTest {
    @Test fun picksLikeADj() {
        assertEquals("bassswap", Automix.bestStyle(0.8f, 0.75f, beatMatched = true))
        assertEquals("filter", Automix.bestStyle(0.85f, 0.4f, beatMatched = true))
        assertEquals("echo", Automix.bestStyle(0.8f, 0.7f, beatMatched = false))
        assertEquals("blend", Automix.bestStyle(0.2f, 0.25f, beatMatched = true))
        assertEquals("blend", Automix.bestStyle(0.3f, 0.6f, beatMatched = false))
    }
}
