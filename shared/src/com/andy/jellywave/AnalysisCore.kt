package com.andy.jellywave

import java.nio.ShortBuffer
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.roundToInt
import kotlin.math.sqrt

// Plain Kotlin with no Android code, so the app and the PC analyzer (analyzer/) measure songs identically.

/**
 * What a song was measured as. period = exact beat length in ms (0 = unknown),
 * phase = time of one beat in ms from the start of the song. energy < 0 means measuring failed.
 */
class Feat(val bpm: Int, val energy: Float, val period: Float = 0f, val phase: Float = 0f)

/**
 * Decodes audio starting near [startUs] (0 = the start) for about [maxUs] (0 = to the end), handing 16-bit PCM
 * chunks to onChunk(buffer, channels, sampleRate, time of the chunk in µs from the start of the song).
 * onChunk returns false to stop early. Returns false if the file couldn't be decoded.
 */
typealias PcmDecoder = (startUs: Long, maxUs: Long, onChunk: (ShortBuffer, Int, Int, Long) -> Boolean) -> Boolean

/** Measures a song's tempo, beat grid and energy from two 40 s windows. */
object AnalysisCore {
    /**
     * Bumped whenever the math changes, so results measured the old way are measured again.
     * 2: exact envelope step length and fractional beat length (version 1 assumed 5 ms steps, whole-step beats).
     */
    const val VERSION = 2
    /**
     * Loudness envelope of a 40 s window, about 200 values per second, plus where it starts in the song.
     * stepMs is the exact length of one value: sampleRate / 200 samples, so 4.989 ms at 44.1 kHz, not 5.
     */
    private class Window(val env: FloatArray, val n: Int, val startMs: Double, val sumSq: Double, val total: Long, val stepMs: Double)

    fun analyze(durationMs: Long, decode: PcmDecoder): Feat? {
        // Two 40 s windows (about 25% and 62% in) give tempo, energy, and an exact beat grid.
        val longEnough = durationMs > 150_000
        val wa = window(decode, if (durationMs > 100_000) durationMs * 250L else 0L) ?: return null
        val a = beats(wa)
        val rmsDb = 10.0 * log10(wa.sumSq / wa.total + 1e-12)
        val loud = ((rmsDb + 28.0) / 20.0).coerceIn(0.0, 1.0)
        val energy = (0.65 * loud + 0.35 * a.onset).toFloat()
        val periodA = a.lag * wa.stepMs
        val phaseA = wa.startMs + a.offset * wa.stepMs
        var period = periodA
        if (longEnough) {
            val wb = window(decode, durationMs * 620L)
            if (wb != null) {
                val b = beats(wb)
                val periodB = b.lag * wb.stepMs
                if (abs(periodB - periodA) <= 2 * wa.stepMs) {
                    val coarse = (periodA + periodB) / 2
                    val phaseB = wb.startMs + b.offset * wb.stepMs
                    val beatsBetween = ((phaseB - phaseA) / coarse).roundToInt()
                    if (beatsBetween > 20) {
                        val exact = (phaseB - phaseA) / beatsBetween
                        if (abs(exact - coarse) / coarse < 0.03) period = exact
                    }
                }
            }
        }
        return Feat((60000.0 / period).roundToInt(), energy, period.toFloat(), phaseA.toFloat())
    }

    private fun window(decode: PcmDecoder, startUs: Long): Window? {
        val env = FloatArray(9000)
        var envN = 0
        var acc = 0.0
        var n = 0
        var frame = 0
        var sumSq = 0.0
        var total = 0L
        var first = -1L
        var rate = 0
        decode(startUs, 40_000_000L) { buf, ch, sr, pts ->
            if (first < 0) first = pts
            if (frame == 0) {
                frame = (sr / 200).coerceAtLeast(1)
                rate = sr
            }
            val c = ch.coerceAtLeast(1)
            while (buf.remaining() >= c) {
                var m = 0f
                for (i in 0 until c) m += buf.get()
                val x = m / (c * 32768f)
                val sq = (x * x).toDouble()
                acc += sq
                sumSq += sq
                total++
                n++
                if (n >= frame) {
                    if (envN < env.size) env[envN++] = sqrt(acc / n).toFloat()
                    acc = 0.0
                    n = 0
                }
            }
            envN < env.size
        }
        if (envN < 2000 || total == 0L || first < 0 || rate <= 0) return null
        return Window(env, envN, first / 1000.0, sumSq, total, frame * 1000.0 / rate)
    }

    /** Beat length and the position of one beat, both in envelope steps (fractional), plus onset strength 0..1. */
    private class Beats(val lag: Double, val offset: Double, val onset: Float)

    private fun beats(w: Window): Beats {
        val o = FloatArray(w.n)
        var mean = 0f
        for (i in 1 until w.n) {
            val d = ln(1f + 60f * w.env[i]) - ln(1f + 60f * w.env[i - 1])
            o[i] = if (d > 0f) d else 0f
            mean += o[i]
        }
        mean /= w.n
        val onset = (mean / 0.02f).coerceIn(0f, 1f)
        for (i in 0 until w.n) o[i] -= mean

        // Tempo: the lag where the onset curve best matches itself, leaning towards ~120 BPM.
        val minLag = 67
        val maxLag = 200
        val score = DoubleArray(maxLag + 2)
        var bestLag = 100
        var best = 0.0
        for (lag in minLag..maxLag) {
            var s = 0.0
            val lim = w.n - lag
            var i = 0
            while (i < lim) {
                s += o[i] * o[i + lag]
                i++
            }
            val bpm = 60000.0 / (lag * w.stepMs)
            val z = ln(bpm / 120.0) / ln(2.0) / 0.7
            score[lag] = s / lim * exp(-0.5 * z * z)
            if (score[lag] > best) {
                best = score[lag]
                bestLag = lag
            }
        }
        // A beat is rarely a whole number of steps, and over a 40 s window even a fraction adds up. Try beat
        // lengths in 0.02-step increments around the peak, with every starting offset, and keep the pair whose
        // evenly spaced beats land on the most onsets: that gives both the exact beat length and where beats fall.
        var lag = bestLag.toDouble()
        var bestOff = 0
        var bestSum = -1e9
        var cand = bestLag - 0.6
        while (cand <= bestLag + 0.6 + 1e-9) {
            for (off in 0 until bestLag) {
                var s = 0.0
                var k = 0
                while (true) {
                    val i = (off + k * cand).roundToInt()
                    if (i >= w.n) break
                    s += o[i]
                    if (i > 0) s += 0.5 * o[i - 1]
                    if (i + 1 < w.n) s += 0.5 * o[i + 1]
                    k++
                }
                if (s > bestSum) {
                    bestSum = s
                    bestOff = off
                    lag = cand
                }
            }
            cand += 0.02
        }
        return Beats(lag, bestOff.toDouble(), onset)
    }
}
