package com.andy.jellywave

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ShortBuffer
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

class AnalysisCoreTest {
    /** A decoder that plays a synthetic click track: a short decaying 1 kHz burst on every beat. */
    private fun clicks(bpm: Double, firstBeatMs: Double, durationMs: Long, sr: Int = 44100, ch: Int = 2): PcmDecoder =
        { startUs, maxUs, onChunk ->
            val period = 60_000.0 / bpm
            val endUs = if (maxUs > 0) minOf(startUs + maxUs + 1_000_000, durationMs * 1000) else durationMs * 1000
            var frame = startUs * sr / 1_000_000
            val endFrame = endUs * sr / 1_000_000
            val chunk = 4096
            var go = true
            while (go && frame < endFrame) {
                val n = minOf(chunk.toLong(), endFrame - frame).toInt()
                val buf = ShortArray(n * ch)
                for (i in 0 until n) {
                    val tMs = (frame + i) * 1000.0 / sr
                    val sinceBeat = ((tMs - firstBeatMs) % period + period) % period
                    val amp = if (sinceBeat < 60) exp(-sinceBeat / 12.0) * 0.8 else 0.0
                    val v = (amp * sin(2 * PI * 1000 * tMs / 1000.0) * 32767).toInt().toShort()
                    for (c in 0 until ch) buf[i * ch + c] = v
                }
                go = onChunk(ShortBuffer.wrap(buf), ch, sr, (frame * 1_000_000L) / sr)
                frame += n
            }
            true
        }

    @Test fun findsTempoAndBeatGrid() {
        val f = AnalysisCore.analyze(200_000, clicks(120.0, 30.0, 200_000))
        assertNotNull(f)
        f!!
        assertEquals(120, f.bpm)
        assertEquals(500f, f.period, 2f)
        // The phase is one beat's time from the song start, so it must sit on the 500 ms grid that starts at 30 ms.
        val off = ((f.phase - 30f) % 500f + 500f) % 500f
        assertTrue("phase ${f.phase} is off the beat grid", off < 15f || off > 485f)
        assertTrue(f.energy in 0f..1f)
    }

    @Test fun handlesOtherTempos() {
        val f = AnalysisCore.analyze(180_000, clicks(140.0, 0.0, 180_000, sr = 48000))
        assertNotNull(f)
        assertEquals(140, f!!.bpm)
    }

    @Test fun beatGridHoldsForTemposBetweenSteps() {
        // 123.4 BPM is 486.2 ms a beat: not a whole number of envelope steps at 44.1 kHz.
        val f = AnalysisCore.analyze(240_000, clicks(123.4, 210.0, 240_000))
        assertNotNull(f)
        f!!
        assertEquals(123, f.bpm)
        assertEquals(486.22f, f.period, 1f)
        val period = 60_000f / 123.4f
        val off = ((f.phase - 210f) % period + period) % period
        assertTrue("phase ${f.phase} is off the beat grid", off < 15f || off > period - 15f)
    }

    @Test fun failsCleanlyWhenNothingDecodes() {
        assertNull(AnalysisCore.analyze(200_000) { _, _, _ -> false })
    }
}
