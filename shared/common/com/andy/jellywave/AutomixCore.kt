package com.andy.jellywave

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/**
 * Automix, shared by every app: the blend styles and how one is picked, tempo folding, putting songs in an order
 * that mixes, planning each change (where to switch, how long, how much to stretch the tempo) and the volume and
 * effect curves during a blend. Double and half time count as the same tempo (a 70 BPM song mixes with a 140 one).
 */
object AutomixCore {
    val styles = listOf(
        "blend" to "Smooth blend",
        "bassswap" to "Bass swap",
        "filter" to "Filter sweep",
        "echo" to "Echo out",
        "mix" to "Mix it up (best for each change)",
    )
    fun styleName(id: String) = styles.firstOrNull { it.first == id }?.second ?: "Smooth blend"
    val styleHelp = mapOf(
        "blend" to "Both songs crossfade smoothly.",
        "bassswap" to "The next song comes in without its bass, then the basses swap on the beat, like a club DJ.",
        "filter" to "The old song thins out as a filter sweeps up through it.",
        "echo" to "The old song stops on an echo that fades away under the new one.",
        "mix" to "Picks the best style for each change: a bass swap between two energetic songs whose beats line up, a filter sweep into a calmer song, an echo out when the beats don't line up, a smooth blend for quiet songs.",
    )

    /**
     * How a DJ would move between two songs, from their energy (0 calm … 1 intense) and whether the beats line up:
     * energetic songs on matched beats swap their basses; a big song into a calmer one fades out under a rising
     * filter; when the beats don't line up, energetic songs leave on an echo (it hides the clash); quiet or
     * acoustic songs simply blend.
     */
    fun bestStyle(from: Float?, to: Float?, beatMatched: Boolean): String {
        val a = from?.takeIf { it >= 0f } ?: 0.5f
        val b = to?.takeIf { it >= 0f } ?: 0.5f
        return when {
            a < 0.35f && b < 0.35f -> "blend"
            !beatMatched -> if (a >= 0.5f) "echo" else "blend"
            a - b > 0.25f -> "filter"
            b - a > 0.2f -> "bassswap"
            (a + b) / 2 >= 0.5f -> "bassswap"
            else -> "blend"
        }
    }

    /** Picks styles for one listener: the chosen one, or with "mix" the best, never the same more than three times running. */
    class StylePicker {
        private val recent = ArrayDeque<String>()
        fun pick(chosen: String, fromEnergy: Float?, toEnergy: Float?, beatMatched: Boolean): String {
            if (chosen != "mix") return chosen
            val style = bestStyle(fromEnergy, toEnergy, beatMatched)
            val out = if (recent.size >= 3 && recent.all { it == style }) (if (style == "bassswap") "filter" else if (style == "blend") "bassswap" else "blend") else style
            recent.addLast(out)
            while (recent.size > 3) recent.removeFirst()
            return out
        }
    }

    fun fold(bpm: Double): Double {
        var b = bpm
        while (b >= 170.0) b /= 2
        while (b < 85.0) b *= 2
        return b
    }

    /** A song's tempo from its beat length in ms, folded into 85–170 BPM, or null if it hasn't been measured. */
    fun bpmOfPeriod(period: Float?): Double? = period?.takeIf { it > 200f }?.let { fold(60_000.0 / it) }

    /** How far apart two (folded) tempos are, as a fraction: 0.05 = 5%. */
    fun distance(a: Double, b: Double): Double {
        val d = abs(ln(a / b))
        return minOf(d, abs(d - ln(2.0)))
    }

    /**
     * [keys] in an order that mixes, starting with [start] when it's there. Small lists (a DJ set) are chained
     * nearest tempo first. Big ones (shuffling a whole library) go through tempo bins 4% wide: up from the
     * starting tempo, all the way down, then back up to it, so every neighbour is in the same or the next bin.
     * Songs with no measured tempo go last. Shuffled within each step, so it's different every time.
     */
    fun order(keys: List<String>, bpm: (String) -> Double?, start: String?, rnd: Random = Random): List<String> {
        if (keys.size <= 2) return keys
        val tempo = keys.associateWith { bpm(it) }
        val unknown = keys.filter { tempo[it] == null }.shuffled(rnd)
        val known = keys.filter { tempo[it] != null && it != start }.shuffled(rnd)
        val first = start?.takeIf { it in tempo }
        val out = ArrayList<String>(keys.size)
        if (first != null) out += first
        if (known.size <= 24) {
            var cur = first?.let { tempo[it] } ?: known.firstOrNull()?.let { tempo[it] }
            val left = known.toMutableList()
            while (left.isNotEmpty()) {
                val c = cur
                val next = if (c == null) left.first() else left.minBy { distance(tempo[it]!!, c) + rnd.nextDouble() * 0.004 }
                left.remove(next)
                out += next
                cur = tempo[next]
            }
        } else {
            fun bin(k: String) = floor(ln(tempo[k]!! / 85.0) / ln(1.04)).toInt()
            val bins = known.groupBy(::bin).toList().sortedBy { it.first }.toMap()
            val startBin = first?.let { if (tempo[it] != null) bin(it) else null } ?: bins.keys.toList().random(rnd)
            val (lo, hi) = bins.keys.first() to bins.keys.last()
            val halves = bins.mapValues { (_, v) -> v.take((v.size + 1) / 2) to v.drop((v.size + 1) / 2) }
            for (b in startBin..hi) halves[b]?.let { out += it.first }
            for (b in hi downTo lo) halves[b]?.let { out += it.second }
            for (b in lo until startBin) halves[b]?.let { out += it.first }
        }
        if (first == null && start != null && start in keys) out.add(0, start)
        return out + unknown.filter { it != start }
    }

    /** What's known about a song for mixing: beat length and the time of one beat (ms), energy 0–1. */
    class Beat(val period: Float, val phase: Float, val energy: Float)

    /**
     * A planned change. [switchAt] is where in the old song the blend starts, [fadeMs] how long it lasts, [ratio]
     * the tempo the new song starts at (to match the old one), [nextStart] where in the new song it starts.
     */
    data class Plan(
        val switchAt: Long,
        val fadeMs: Long,
        val ratio: Float,
        val nextStart: Long,
        val beatPeriod: Float,
        val style: String,
        val automix: Boolean,
    ) {
        val beatMatched: Boolean get() = beatPeriod > 0f
    }

    /** The settings a plan needs. */
    class Options(
        /** Automix on (beat matching and blends). */
        val automix: Boolean,
        /** Blend length in beats (8, 16, 32). */
        val beats: Int,
        /** How far the tempo may be stretched, in percent. */
        val stretch: Int,
        /** Crossfade length in seconds when not beat-matched (0 = back to back). */
        val crossfadeSec: Int,
        val crossfadeSameAlbum: Boolean,
        /** The DJ is on: it always blends. */
        val dj: Boolean,
        /** The chosen style, or "mix". */
        val style: String,
    )

    /**
     * Plans the change from the current song into the next. [pos] is where the current song is now, [dur] its length,
     * [nextDur] the next one's (0 if unknown). Null means back to back (gapless, no blend).
     *
     * With Automix on (or the DJ) every change blends, whatever the songs: beat-matched (tempo stretched, on the
     * bar, over the chosen number of beats) when both tempos are known and close enough, otherwise a blend fitted
     * to the songs (the crossfade length, or 6 seconds, shortened for short songs or when there's little time left).
     * Songs on the same album blend too. Only spoken word (audiobooks, podcasts) is never blended. With Automix off
     * it's the crossfade setting (off = gapless), which leaves albums seamless unless crossfading albums is on.
     */
    fun plan(
        o: Options, a: Beat?, b: Beat?, pos: Long, dur: Long, sameAlbum: Boolean, spoken: Boolean, picker: StylePicker, nextDur: Long = 0,
    ): Plan? {
        if (spoken || dur <= 0) return null
        val automix = o.automix || o.dj
        if (o.automix && a != null && b != null && a.period > 200f && b.period > 200f) {
            var ratio = b.period / a.period
            while (ratio > 1.45f) ratio /= 2f
            while (ratio < 0.69f) ratio *= 2f
            val stretch = 1f + o.stretch.coerceIn(2, 16) / 100f
            if (ratio in (1f / stretch)..stretch) {
                val fade = (o.beats.coerceIn(4, 64) * a.period).toLong()
                val last = dur - fade - 1500
                if (last > 30_000 && (nextDur <= 0 || nextDur > fade * 2)) {
                    val bar = 4 * a.period
                    val k = floor((last - a.phase) / bar).toLong()
                    val switchAt = (a.phase + k * bar).toLong()
                    if (switchAt > pos + 4000) {
                        val nextStart = (((b.phase % b.period) + b.period) % b.period).toLong()
                        val style = picker.pick(o.style, a.energy, b.energy, beatMatched = true)
                        return Plan(switchAt, fade, ratio, nextStart, a.period, style, automix = true)
                    }
                }
            }
        }
        if (!automix) {
            // Automix off: the crossfade setting.
            val sec = o.crossfadeSec
            if (sec <= 0 || dur < sec * 2000L + 5000) return null
            if (!o.crossfadeSameAlbum && sameAlbum) return null
            val switchAt = dur - sec * 1000L
            if (switchAt <= pos + 3500) return null
            return Plan(switchAt, sec * 1000L, 1f, 0L, 0f, "blend", automix = false)
        }
        // Automix: a blend that always fits, in the chosen style.
        val want = if (o.crossfadeSec > 0) o.crossfadeSec * 1000L else 6000L
        var fade = minOf(want, dur / 3, if (nextDur > 0) nextDur / 3 else want).coerceAtLeast(1500L)
        var switchAt = dur - fade
        if (switchAt <= pos + 1500) {
            // Little of the song left (you skipped in late): blend over what's left.
            switchAt = pos + 1500
            fade = dur - switchAt
        }
        if (fade < 800) return null
        val style = picker.pick(o.style, a?.energy, b?.energy, beatMatched = false)
        return Plan(switchAt, fade, 1f, 0L, 0f, style, automix = true)
    }

    /** The two songs' volumes and the effects at [x] (0 → 1) through a blend in [style]. */
    class Mix {
        var inVol = 0f
        var outVol = 1f
        /** Bass cut on the new song and the old one (bass swap). */
        var inLowCut = 0f
        var outLowCut = 0f
        /** High-pass on the old song (filter sweep), 0 = off. */
        var outHighpassHz = 0f
        /** Echo on the old song (echo out). */
        var outEchoSend = 0f
        var outDry = 1f
    }

    fun mixAt(style: String, x: Float, m: Mix) {
        m.inLowCut = 0f; m.outLowCut = 0f; m.outHighpassHz = 0f; m.outEchoSend = 0f; m.outDry = 1f
        when (style) {
            // The new song comes in without its bass; halfway, the basses swap over on the beat.
            "bassswap" -> {
                val swap = ((x - 0.45f) / 0.1f).coerceIn(0f, 1f)
                m.inLowCut = 1f - swap
                m.outLowCut = swap
                m.inVol = (x / 0.35f).coerceIn(0f, 1f)
                m.outVol = 1f - ((x - 0.6f) / 0.4f).coerceIn(0f, 1f)
            }
            // A high-pass sweeps up through the old song as it fades.
            "filter" -> {
                m.outHighpassHz = (30.0 * (2000.0 / 30.0).pow(x.toDouble())).toFloat()
                m.inVol = sin(x * PI / 2).toFloat()
                m.outVol = cos(x * PI / 2).toFloat()
            }
            // The old song drops out into an echo of its last beats, which dies away under the new one.
            "echo" -> {
                m.outEchoSend = if (x < 0.22f) 1f else 0f
                m.outDry = 1f - (x / 0.2f).coerceIn(0f, 1f)
                m.inVol = sin(x * PI / 2).toFloat()
                m.outVol = 1f
            }
            else -> {
                m.inVol = sin(x * PI / 2).toFloat()
                m.outVol = cos(x * PI / 2).toFloat()
            }
        }
    }
}
