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

    // The styles, tempo maths and song order are shared with the other apps (shared/common/.../AutomixCore.kt).
    val styles = AutomixCore.styles
    fun styleName(id: String) = AutomixCore.styleName(id)
    val styleHelp = AutomixCore.styleHelp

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

    fun bestStyle(from: Float?, to: Float?, beatMatched: Boolean): String = AutomixCore.bestStyle(from, to, beatMatched)

    /** A song's tempo, folded into 85–170 BPM, or null if it hasn't been measured. */
    fun bpmOf(key: String): Double? = Analysis.get(key)?.period?.takeIf { it > 200f }?.let { fold(60_000.0 / it) }

    fun fold(bpm: Double): Double = AutomixCore.fold(bpm)

    /** How far apart two (folded) tempos are, as a fraction: 0.05 = 5%. */
    fun distance(a: Double, b: Double): Double = AutomixCore.distance(a, b)

    /** [keys] in an order that mixes, starting with [start] (see [AutomixCore.order]). */
    fun order(keys: List<String>, bpm: (String) -> Double?, start: String?, rnd: Random = Random): List<String> = AutomixCore.order(keys, bpm, start, rnd)
}
