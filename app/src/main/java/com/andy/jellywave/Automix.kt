package com.andy.jellywave

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.ln
import kotlin.random.Random

/**
 * Automix: songs blend beat to beat (PlaybackService.makePlan does the blending), and with "Pick songs that mix"
 * the songs themselves are put in an order where neighbours have close tempos, so nearly every change can be
 * beat-matched. Double and half time count as the same tempo (a 70 BPM song mixes with a 140 BPM one).
 */
object Automix {
    /** A blend in progress, for the player's waveform animation. */
    class Transition(val fromKey: String, val toKey: String, val startedAt: Long, val ms: Long, val style: String, val beatMatched: Boolean)

    var now by mutableStateOf<Transition?>(null)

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

    /** The style for the next blend: the chosen one, or with "Mix it up" the best for these two songs. */
    fun pickStyle(fromKey: String? = null, toKey: String? = null, beatMatched: Boolean = true): String {
        val chosen = Settings.automixStyle
        if (chosen != "mix") return chosen
        val style = bestStyle(fromKey?.let { Analysis.get(it)?.energy }, toKey?.let { Analysis.get(it)?.energy }, beatMatched)
        // A little variety: never the same style more than three times running.
        val out = if (recent.size >= 3 && recent.all { it == style }) (if (style == "bassswap") "filter" else if (style == "blend") "bassswap" else "blend") else style
        recent.addLast(out)
        while (recent.size > 3) recent.removeFirst()
        return out
    }

    private val recent = ArrayDeque<String>()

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

    /** A song's tempo, folded into 85–170 BPM, or null if it hasn't been measured. */
    fun bpmOf(key: String): Double? = Analysis.get(key)?.period?.takeIf { it > 200f }?.let { fold(60_000.0 / it) }

    fun fold(bpm: Double): Double {
        var b = bpm
        while (b >= 170.0) b /= 2
        while (b < 85.0) b *= 2
        return b
    }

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
            val bins = known.groupBy(::bin).toSortedMap()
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
}
