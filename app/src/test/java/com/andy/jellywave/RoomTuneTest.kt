package com.andy.jellywave

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class RoomTuneTest {
    private fun filter(x: DoubleArray, k: DoubleArray): DoubleArray {
        var s1 = 0.0; var s2 = 0.0
        return DoubleArray(x.size) { i ->
            val v = x[i]
            val y = k[0] * v + s1
            s1 = k[1] * v - k[3] * y + s2
            s2 = k[2] * v - k[4] * y
            y
        }
    }

    @Test fun findsAndCorrectsARoomsBumpAndDip() {
        val sweep = RoomTune.sweep()
        val pre = RoomTune.SR
        val played = DoubleArray(pre + sweep.size + RoomTune.SR) { if (it in pre until pre + sweep.size) sweep[it - pre] else 0.0 }
        // A "room": +6 dB of boom at 100 Hz and a 5 dB dip at 3 kHz, heard through a little background noise.
        val boom = DoubleArray(5).also { Biquad.peaking(it, 100.0, 2.0, 6.0, RoomTune.SR.toDouble()) }
        val dip = DoubleArray(5).also { Biquad.peaking(it, 3000.0, 2.0, -5.0, RoomTune.SR.toDouble()) }
        val r = Random(1)
        val heard = filter(filter(played, boom), dip).map { it * 0.5 + (r.nextDouble() - 0.5) * 0.0005 }.toDoubleArray()
        val res = RoomTune.analyze(heard, played, "Test speaker")
        val at100 = RoomTune.grid.indices.minBy { kotlin.math.abs(RoomTune.grid[it] - 100f) }
        val at3k = RoomTune.grid.indices.minBy { kotlin.math.abs(RoomTune.grid[it] - 3000f) }
        assertTrue("bump measured ${res.measured[at100]}", res.measured[at100] > 4f)
        assertTrue("dip measured ${res.measured[at3k]}", res.measured[at3k] < -2.5f)
        // After the correction, both are much closer to even (the dip only up to the +4 dB boost limit).
        assertTrue("bump after ${res.corrected[at100]}", kotlin.math.abs(res.corrected[at100]) < 2f)
        assertTrue("dip after ${res.corrected[at3k]}", res.corrected[at3k] > res.measured[at3k] + 2f)
        assertTrue(res.profile.filters.size in 1..12)
    }

    @Test fun silenceIsTooQuiet() {
        val sweep = RoomTune.sweep()
        val played = DoubleArray(RoomTune.SR + sweep.size + RoomTune.SR) { if (it in RoomTune.SR until RoomTune.SR + sweep.size) sweep[it - RoomTune.SR] else 0.0 }
        val r = Random(2)
        val heard = DoubleArray(played.size) { (r.nextDouble() - 0.5) * 0.01 }
        val thrown = runCatching { RoomTune.analyze(heard, played, "x") }.exceptionOrNull()
        assertTrue("expected TooQuiet, got $thrown", thrown is RoomTune.TooQuiet)
    }
}
