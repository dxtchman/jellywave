package com.andy.jellywave

import androidx.compose.ui.input.key.Key
import com.andy.jellywave.dj.DjBiquad
import com.andy.jellywave.dj.DjCurves
import com.andy.jellywave.dj.DjKeys
import com.andy.jellywave.dj.DjMidiMap
import com.andy.jellywave.dj.DjTrack
import com.andy.jellywave.dj.MidiKey
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ShortBuffer
import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.sin

/** The DJ Deck's maths: what the knobs, faders and filters do, the song buffer, the beat grid, keys and controllers. */
class DjDeckTest {
    private val sr = 44_100.0

    private fun track() = Track(
        "local:1", Source.LOCAL, "Test", "Artist", "Album", "a", "", 180_000, 1, 1, 2024, "", null, null, "", "", null, 0, "flac", "house",
    )

    /** Level (dB) of a sine at [hz] after [f]. */
    private fun through(f: DjBiquad, hz: Double): Double {
        val n = 44_100
        val buf = FloatArray(n * 2) { i -> (0.5 * sin(2 * PI * hz * (i / 2) / sr)).toFloat() }
        f.process(buf, n)
        var peak = 0f
        for (i in n until n * 2) peak = maxOf(peak, kotlin.math.abs(buf[i])) // after it has settled
        return 20 * log10(peak / 0.5)
    }

    @Test fun eqKnobsGoFromAKillToPlusSix() {
        assertEquals(-40.0, DjCurves.eqDb(-1f), 0.01)
        assertEquals(0.0, DjCurves.eqDb(0f), 0.01)
        assertEquals(6.0, DjCurves.eqDb(1f), 0.01)
        assertTrue(DjCurves.eqDb(-0.5f) in -15.0..-5.0)
    }

    @Test fun lowKillTakesTheBassAndLeavesTheHighs() {
        val lo = DjBiquad().apply { shelf(220.0, DjCurves.eqDb(-1f), sr, high = false) }
        assertTrue("bass ${through(lo, 50.0)}", through(lo, 50.0) < -30)
        lo.reset()
        assertTrue("highs ${through(lo, 6000.0)}", through(lo, 6000.0) > -1)
    }

    @Test fun highKillTakesTheHighsAndLeavesTheBass() {
        val hi = DjBiquad().apply { shelf(3200.0, DjCurves.eqDb(-1f), sr, high = true) }
        assertTrue(through(hi, 12_000.0) < -30)
        hi.reset()
        assertTrue(through(hi, 60.0) > -1)
    }

    @Test fun filterKnobSweepsLowPassLeftAndHighPassRight() {
        assertEquals(120.0, DjCurves.filterHz(-1f), 1.0)
        assertEquals(7000.0, DjCurves.filterHz(1f), 10.0)
        val lp = DjBiquad().apply { pass(DjCurves.filterHz(-1f), 1.1, sr, high = false, on = true) }
        assertTrue(through(lp, 5000.0) < -40)
        val hp = DjBiquad().apply { pass(DjCurves.filterHz(1f), 1.1, sr, high = true, on = true) }
        assertTrue(through(hp, 100.0) < -40)
        // In the middle it does nothing at all.
        val off = DjBiquad().apply { pass(1000.0, 1.1, sr, high = false, on = false) }
        assertEquals(0.0, through(off, 5000.0), 0.01)
    }

    @Test fun crossfaderCurves() {
        val (a0, b0) = DjCurves.xfade(0f, sharp = false)
        assertEquals(1f, a0, 0.01f); assertEquals(1f, b0, 0.01f)
        val (aL, bL) = DjCurves.xfade(-1f, sharp = false)
        assertEquals(1f, aL, 0.01f); assertEquals(0f, bL, 0.01f)
        val (aR, bR) = DjCurves.xfade(1f, sharp = false)
        assertEquals(0f, aR, 0.01f); assertEquals(1f, bR, 0.01f)
        // Sharp: both full until the very edge, then cut.
        val (sa, sb) = DjCurves.xfade(0.9f, sharp = true)
        assertEquals(1f, sa, 0.01f); assertEquals(1f, sb, 0.01f)
        assertEquals(0f, DjCurves.xfade(1f, sharp = true).first, 0.01f)
    }

    @Test fun faderIsFullAtTheTopAndSilentAtTheBottom() {
        assertEquals(1f, DjCurves.fader(1f), 0.001f)
        assertEquals(0f, DjCurves.fader(0f), 0.001f)
        assertTrue(DjCurves.fader(0.5f) in 0.2f..0.4f)
    }

    @Test fun songBufferKeepsTheSamplesAndAWaveform() {
        val t = DjTrack(track())
        t.begin(44_100, 2000)
        val frames = 88_200
        val sb = ShortBuffer.allocate(frames * 2)
        for (i in 0 until frames) { val v = (2_000 * sin(2 * PI * 440 * i / 44_100.0)).toInt().toShort(); sb.put(v); sb.put(v) }
        sb.flip()
        t.append(sb, 2)
        t.finish()
        assertEquals(frames, t.loaded)
        assertTrue(t.done)
        assertTrue(t.waveSteps > 200)
        // Exact at whole frames; between frames it's smooth.
        val out = FloatArray(2)
        t.interp(1000.0, out, 0)
        assertEquals(t.sample(1000, 0), out[0], 1e-6f)
        t.interp(1000.5, out, 0)
        assertTrue(kotlin.math.abs(out[0] - (t.sample(1000, 0) + t.sample(1001, 0)) / 2) < 0.01f)
        // A quiet song (this tone is about -27 dB) gets turned up, by at most 9 dB.
        assertEquals(9f, t.autoGainDb, 0.01f)
    }

    @Test fun beatGridIsCountedTheWayDjsDo() {
        val t = DjTrack(track())
        t.begin(44_100, 1000)
        t.setGrid(60_000.0 / 63, 120.0) // measured at half time
        assertEquals(126.0, t.bpm, 0.01)
        t.setGrid(60_000.0 / 260, 0.0) // measured at double time
        assertEquals(130.0, t.bpm, 0.01)
        assertEquals(0.0, t.phase, 0.01)
    }

    @Test fun keysAreTheMixxxLayout() {
        assertEquals("A.play", DjKeys.map[Key.D])
        assertEquals("B.play", DjKeys.map[Key.L])
        assertEquals("A.cue", DjKeys.map[Key.F])
        assertEquals("B.cue", DjKeys.map[Key.Semicolon])
        assertEquals("A.hot1", DjKeys.map[Key.Z])
        assertEquals("B.hot1", DjKeys.map[Key.M])
        assertEquals("A.sync", DjKeys.map[Key.One])
        assertEquals("B.sync", DjKeys.map[Key.Six])
        assertEquals("A.loopDouble", DjKeys.control(Key.W, shift = true))
        // Every control on one key only (so the hints on the buttons are right).
        val dup = DjKeys.map.values.groupBy { it }.filter { it.value.size > 1 }.keys
        assertTrue("on two keys: $dup", dup.isEmpty())
        assertEquals("D", DjKeys.hint("A.play"))
        assertNull(DjKeys.hint("A.hot5"))
    }

    @Test fun pioneerMappingAndLearnedMappingsSurviveSaving() {
        val m = DjMidiMap.pioneer400
        assertEquals("A.play", m.bindings[MidiKey(false, 0, 0x0B)])
        assertEquals("B.play", m.bindings[MidiKey(false, 1, 0x0B)])
        assertEquals("mix.xfader", m.bindings[MidiKey(true, 6, 0x1F)])
        assertEquals("A.hot1", m.bindings[MidiKey(false, 7, 0x00)])
        assertEquals(DjMidiMap.pioneer400, DjMidiMap.forDevice("DDJ-FLX4 MIDI 1"))
        val back = DjMidiMap.fromJson(JSONObject(m.toJson().toString()))
        assertEquals(m.bindings, back.bindings)
        assertEquals(m.inverted, back.inverted)
        assertNull(DjMidiMap.forDevice("Some Keyboard"))
    }
}
