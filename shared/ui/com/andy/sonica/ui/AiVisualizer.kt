package com.andy.sonica.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.andy.sonica.Analysis
import com.andy.sonica.Genres
import com.andy.sonica.PlayerUi
import com.andy.sonica.Track
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

// The AI visualizer: in the player, in place of the record or the cover (tap the picture to go round the three). It
// moves with what's playing (the live spectrum, LiveViz) and on the song's own beat (its measured beat grid when it
// has one, else the beat heard in the bass), in the song's colors, and it picks its look for each song from what the
// song is: its genre, tempo and energy. Shared by the Android app and the desktop and web app (shared/ui).

/** The looks the visualizer can take. */
enum class VizLook(val label: String) {
    /** Rings sent out on every beat and bars all the way round: dance and electronic music. */
    PULSE("Pulse"),
    /** Slow ribbons of light: calm music. */
    AURORA("Aurora"),
    /** A living shape swelling with the bass: hip-hop, R&B, groove. */
    BLOOM("Bloom"),
    /** Sparks flying out, faster with the energy: rock and anything loud. */
    SHARDS("Shards"),
}

/** The look picked for a song, and what it was picked from (shown for a moment when the song starts). */
class VizChoice(val look: VizLook, val why: String)

/** Picks the visualizer's look for a song from what it is. */
object VizBrain {
    private val electronic = listOf("electronic", "edm", "house", "techno", "trance", "dnb", "drum and bass", "dubstep", "bass", "dance", "electro", "hardstyle", "garage", "synthwave")
    private val loud = listOf("rock", "metal", "punk", "emo", "grunge", "hardcore", "alternative", "indie rock")
    private val groove = listOf("hiphop", "hip-hop", "hip hop", "rap", "trap", "rnb", "r&b", "soul", "funk", "reggae", "afrobeat", "drill")
    private val calm = listOf("chill", "ambient", "lofi", "lo-fi", "jazz", "classical", "acoustic", "folk", "piano", "soundtrack", "score", "blues", "new age", "country", "meditation")

    /** Genre names as people write them (the families are short ids). */
    private val names = mapOf("hiphop" to "Hip-hop", "rnb" to "R&B", "dnb" to "Drum & bass", "edm" to "EDM", "lofi" to "Lo-fi", "r&b" to "R&B")

    fun pick(t: Track): VizChoice {
        val f = Analysis.get(t.key)
        val tags = (Genres.cached()[t.key].orEmpty() + (t.genres.ifBlank { t.genre }).lowercase().split(',', ';', '/', '|').map { it.trim() })
            .filter { it.isNotEmpty() }
        fun has(words: List<String>) = tags.any { g -> words.any { w -> g == w || g.contains(w) } }
        val bpm = f?.bpm ?: 0
        val energy = f?.energy ?: -1f
        val look = when {
            has(electronic) -> VizLook.PULSE
            has(loud) -> VizLook.SHARDS
            has(groove) -> VizLook.BLOOM
            has(calm) -> VizLook.AURORA
            energy in 0f..0.34f -> VizLook.AURORA
            bpm >= 118 && energy > 0.55f -> VizLook.PULSE
            energy > 0.62f -> VizLook.SHARDS
            else -> VizLook.BLOOM
        }
        val why = ArrayList<String>()
        tags.firstOrNull { it.length in 2..24 }?.let { g ->
            why += names[g] ?: g.split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
        }
        if (bpm > 0) why += "$bpm BPM"
        if (energy >= 0f) why += when {
            energy > 0.66f -> "high energy"
            energy < 0.33f -> "calm"
            else -> "steady"
        }
        return VizChoice(look, why.joinToString(" · "))
    }
}

/** What the visualizer keeps from frame to frame: smoothed levels, the beat, things in motion. */
private class VizState {
    var lastNanos = 0L
    var time = 0f
    var spin = 0f
    var travel = 0f
    /** 1 right on the beat, falling to 0 before the next. */
    var beat = 0f
    var beatIndex = Long.MIN_VALUE
    var bassAvg = 0f
    var lastOnsetMs = 0L
    /** Seconds since each recent beat sent out a ring (-1: none). */
    val rings = FloatArray(8) { -1f }
    var ringNext = 0
    val levels = FloatArray(LiveViz.BANDS)
    var bass = 0f
    var energy = 0f

    fun step(key: String, playing: Boolean) {
        val now = System.nanoTime()
        val dt = if (lastNanos == 0L) 0f else ((now - lastNanos) / 1e9f).coerceIn(0f, 0.1f)
        lastNanos = now
        val live = LiveViz.levels
        val k = min(1f, dt * 16f)
        for (i in levels.indices) levels[i] += (live[i] - levels[i]) * k
        bass += (LiveViz.bass - bass) * k
        energy += (LiveViz.energy - energy) * min(1f, dt * 6f)
        // The beat: from the song's measured beat grid when it has one (exactly on time), else heard in the bass.
        var hit = false
        val f = Analysis.get(key)
        if (playing && f != null && f.period > 0f) {
            val idx = floor((PlayerUi.position() - f.phase) / f.period).toLong()
            if (idx != beatIndex) {
                hit = beatIndex != Long.MIN_VALUE && idx == beatIndex + 1
                beatIndex = idx
            }
        } else if (playing) {
            bassAvg += (bass - bassAvg) * min(1f, dt * 2f)
            val ms = now / 1_000_000
            if (bass > bassAvg * 1.3f + 0.06f && ms - lastOnsetMs > 260) {
                hit = true
                lastOnsetMs = ms
            }
        }
        if (hit && energy > 0.02f) {
            beat = 1f
            rings[ringNext] = 0f
            ringNext = (ringNext + 1) % rings.size
        }
        beat = max(0f, beat - dt * 3.2f)
        for (i in rings.indices) if (rings[i] >= 0f) {
            rings[i] += dt
            if (rings[i] > RING_LIFE) rings[i] = -1f
        }
        val go = if (playing) 1f else 0.15f
        time += dt * go
        spin += dt * (0.06f + energy * 0.45f) * go
        travel += dt * (0.10f + energy * 0.85f + beat * 0.6f) * go
    }

    /** The level [u] of the way round a circle that goes low to high and back (so it joins up), smoothly between bands. */
    fun around(u: Float): Float {
        val n = LiveViz.BANDS
        val p = ((u % 1f + 1f) % 1f) * n * 2
        val i = floor(p).toInt()
        val f = p - i
        fun at(j: Int): Float { val m = ((j % (2 * n)) + 2 * n) % (2 * n); return levels[if (m < n) m else 2 * n - 1 - m] }
        return at(i) * (1 - f) + at(i + 1) * f
    }

    fun band(from: Int, to: Int): Float {
        var s = 0f
        for (i in from until to) s += levels[i.coerceIn(0, levels.size - 1)]
        return s / max(1, to - from)
    }

    companion object {
        const val RING_LIFE = 2.2f
    }
}

/**
 * The AI visualizer, filling [modifier]: the look picked for [t] (see [VizBrain]), moving with the music in the song's
 * [palette]. The first few seconds of each song say which look was picked and why. [smooth] redraws it at the
 * screen's own rate while music plays (else as often as the music is read, about 30 times a second).
 */
@Composable
fun AiVisualizer(t: Track, palette: List<Color>, modifier: Modifier, smooth: Boolean = true) {
    val choice = remember(t.key) { VizBrain.pick(t) }
    val st = remember { VizState() }
    val loop = remember(palette) { loopOf(glowing(palette)) }
    val playing = PlayerUi.isPlaying
    var frame by remember { mutableLongStateOf(0L) }
    if (smooth) LaunchedEffect(playing) { while (playing) withFrameNanos { frame = it } }
    var label by remember(t.key) { mutableStateOf(true) }
    LaunchedEffect(t.key) {
        kotlinx.coroutines.delay(5_000)
        label = false
    }
    Box(modifier) {
        Canvas(Modifier.fillMaxSize()) {
            // Read in here, so each new reading of the music (and each frame, when smooth) redraws it.
            @Suppress("UNUSED_VARIABLE") val tick = LiveViz.frame + frame
            st.step(t.key, playing)
            backdrop(loop, st)
            when (choice.look) {
                VizLook.PULSE -> pulse(loop, st)
                VizLook.AURORA -> aurora(loop, st)
                VizLook.BLOOM -> bloom(loop, st)
                VizLook.SHARDS -> shards(loop, st)
            }
        }
        AnimatedVisibility(label, Modifier.align(Alignment.TopStart).padding(10.dp), enter = fadeIn(), exit = fadeOut()) {
            Column(
                Modifier.clip(RoundedCornerShape(10.dp)).background(Color.Black.copy(alpha = 0.38f)).padding(horizontal = 9.dp, vertical = 5.dp),
            ) {
                Text("AI visualizer · ${choice.look.label}", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Color.White.copy(alpha = 0.92f))
                if (choice.why.isNotEmpty()) Text(choice.why, fontSize = 10.sp, color = Color.White.copy(alpha = 0.7f))
            }
        }
    }
}

private const val TAU = (2 * PI).toFloat()

/**
 * The song's colors made to glow on black: bright and saturated, and with neighbours in hue added when the cover is
 * mostly one color (one orange blob otherwise).
 */
internal fun glowing(palette: List<Color>): List<Color> {
    val hsv = palette.ifEmpty { listOf(Color(0xFFFF7A1A), Color(0xFF8A3CFF)) }.map { hsvOf(it) }
    var spread = 0f
    for (a in hsv) for (b in hsv) {
        val d = kotlin.math.abs(a[0] - b[0]).let { min(it, 360f - it) }
        // Grey has no hue to speak of.
        if (a[1] > 0.15f && b[1] > 0.15f) spread = max(spread, d)
    }
    val main = hsv.maxByOrNull { it[1] * it[2] } ?: hsv[0]
    val list = if (spread >= 45f) hsv else listOf(main, floatArrayOf(main[0] + 38f, main[1], main[2]), floatArrayOf(main[0] - 38f, main[1], main[2]))
    return list.map { Color.hsv(((it[0] % 360f) + 360f) % 360f, it[1].coerceIn(0.55f, 0.95f), it[2].coerceIn(0.85f, 1f)) }
}

/** [hue 0..360, saturation 0..1, value 0..1] of [c]. */
private fun hsvOf(c: Color): FloatArray {
    val mx = max(c.red, max(c.green, c.blue))
    val mn = min(c.red, min(c.green, c.blue))
    val d = mx - mn
    val h = when {
        d == 0f -> 0f
        mx == c.red -> 60f * (((c.green - c.blue) / d) % 6f)
        mx == c.green -> 60f * ((c.blue - c.red) / d + 2f)
        else -> 60f * ((c.red - c.green) / d + 4f)
    }
    return floatArrayOf((h + 360f) % 360f, if (mx == 0f) 0f else d / mx, mx)
}

/** A steady pseudo-random number in 0..1 for (i, k): the same every frame, so things stay where they are. */
private fun rnd(i: Int, k: Int): Float {
    val x = sin(i * 12.9898f + k * 78.233f) * 43758.547f
    return x - floor(x)
}

private fun DrawScope.backdrop(loop: List<Color>, st: VizState) {
    drawRect(Color(0xFF07070C))
    val m = size.minDimension
    drawRect(
        Brush.radialGradient(listOf(along(loop, 0f).copy(alpha = 0.26f + 0.22f * st.beat), Color.Transparent), center, m * (0.62f + 0.12f * st.bass)),
    )
    val far = Offset(size.width * (0.5f + 0.32f * cos(st.time * 0.13f)), size.height * (0.5f + 0.32f * sin(st.time * 0.11f)))
    drawRect(Brush.radialGradient(listOf(along(loop, 0.5f).copy(alpha = 0.16f), Color.Transparent), far, m * 0.7f))
}

/** Rings sent out on every beat, bars all the way round a glowing core. */
private fun DrawScope.pulse(loop: List<Color>, st: VizState) {
    val m = size.minDimension
    val r0 = m * (0.19f + 0.035f * st.beat + 0.02f * st.bass)
    for (age in st.rings) if (age >= 0f) {
        val k = age / VizState.RING_LIFE
        drawCircle(along(loop, k), radius = r0 + k * m * 0.58f, alpha = (1f - k) * 0.55f, style = Stroke((1f - k) * 5.dp.toPx() + 1f))
    }
    val n = 72
    val bar = m * 0.011f
    for (i in 0 until n) {
        val u = i / n.toFloat()
        val a = u * TAU + st.spin
        val v = sqrt(st.around(u)).coerceAtMost(1f)
        val len = m * (0.015f + 0.25f * v)
        val c = cos(a)
        val s = sin(a)
        val from = Offset(center.x + c * (r0 + m * 0.012f), center.y + s * (r0 + m * 0.012f))
        val to = Offset(center.x + c * (r0 + len), center.y + s * (r0 + len))
        val col = along(loop, u)
        if (v > 0.5f) drawLine(col.copy(alpha = 0.2f * v), from, to, strokeWidth = bar * 2.6f, cap = StrokeCap.Round)
        drawLine(col.copy(alpha = 0.45f + 0.55f * v), from, to, strokeWidth = bar, cap = StrokeCap.Round)
    }
    drawCircle(
        Brush.radialGradient(listOf(Color.White.copy(alpha = 0.8f), along(loop, 0.15f).copy(alpha = 0.55f), Color.Transparent), center, r0),
        r0,
    )
}

/** Slow ribbons of light, rising with the music. */
private fun DrawScope.aurora(loop: List<Color>, st: VizState) {
    val w = size.width
    val h = size.height
    val layers = 4
    val steps = 56
    for (l in 0 until layers) {
        val lv = sqrt(st.band(l * 5, l * 5 + 6)).coerceAtMost(1f)
        val baseY = h * (0.34f + 0.13f * l) - h * 0.06f * lv
        val amp = h * (0.05f + 0.11f * lv + 0.025f * st.beat)
        val top = Path()
        val fill = Path()
        fill.moveTo(0f, h)
        for (i in 0..steps) {
            val u = i / steps.toFloat()
            val x = w * u
            val y = baseY + amp * (
                0.6f * sin(u * TAU * (1.1f + l * 0.33f) + st.time * (0.45f + 0.18f * l) + l * 1.7f) +
                    0.4f * sin(u * TAU * (2.6f + l * 0.21f) - st.time * (0.7f + 0.12f * l))
                )
            if (i == 0) top.moveTo(x, y) else top.lineTo(x, y)
            fill.lineTo(x, y)
        }
        fill.lineTo(w, h)
        fill.close()
        val col = along(loop, (l / layers.toFloat() + st.time * 0.01f) % 1f)
        drawPath(fill, Brush.verticalGradient(listOf(col.copy(alpha = 0.42f + 0.2f * lv), Color.Transparent), startY = baseY - amp, endY = baseY + h * 0.45f))
        drawPath(top, col.copy(alpha = 0.55f + 0.4f * lv), style = Stroke(width = (1.5f + 2.5f * lv) * density, cap = StrokeCap.Round))
    }
    // A few stars, twinkling with the treble.
    val hi = st.band(16, 24)
    for (i in 0 until 40) {
        val x = rnd(i, 1) * w
        val y = rnd(i, 2) * h * 0.55f
        val tw = 0.5f + 0.5f * sin(st.time * (1f + rnd(i, 3) * 2f) + i)
        drawCircle(Color.White, radius = (0.6f + 1.2f * rnd(i, 4)) * density, center = Offset(x, y), alpha = (0.15f + 0.6f * hi) * tw)
    }
}

/** A living shape: three layers turning against each other, pushed out by the spectrum and swelling with the bass. */
private fun DrawScope.bloom(loop: List<Color>, st: VizState) {
    val m = size.minDimension
    val n = 90
    for (layer in 0 until 3) {
        val base = m * (0.27f - layer * 0.055f) * (1f + 0.2f * st.bass + 0.08f * st.beat)
        val dir = if (layer % 2 == 0) 1f else -1.4f
        val path = Path()
        for (i in 0..n) {
            val u = i / n.toFloat()
            val a = u * TAU + st.spin * dir
            val v = sqrt(st.around(u + layer * 0.17f)).coerceAtMost(1f)
            val wob = 0.045f * sin(a * 3f + st.time * 1.1f + layer) + 0.03f * sin(a * 5f - st.time * 0.8f)
            val r = base * (1f + wob + 0.38f * v)
            val x = center.x + cos(a) * r
            val y = center.y + sin(a) * r
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        val col = along(loop, (layer / 3f + st.time * 0.015f) % 1f)
        drawPath(path, Brush.radialGradient(listOf(col.copy(alpha = 0.7f), col.copy(alpha = 0.12f)), center, base * 1.45f))
        drawPath(path, Color.White.copy(alpha = 0.18f + 0.3f * st.beat), style = Stroke(1.5f * density))
    }
}

/** Sparks flying out from the middle, faster with the energy, a burst on every beat. */
private fun DrawScope.shards(loop: List<Color>, st: VizState) {
    val m = size.minDimension
    val far = hypot(size.width, size.height) / 2f
    val n = 150
    for (i in 0 until n) {
        val a = rnd(i, 1) * TAU + st.spin * (0.2f + rnd(i, 2) * 0.5f)
        val speed = 0.35f + rnd(i, 2) * 0.9f
        val p = (st.travel * speed + rnd(i, 3)) % 1f
        val r = p * p * far
        val v = st.levels[(rnd(i, 4) * LiveViz.BANDS).toInt().coerceIn(0, LiveViz.BANDS - 1)]
        val len = m * (0.012f + 0.06f * p) * (1f + 1.6f * st.beat)
        val c = cos(a)
        val s = sin(a)
        val alpha = (p * 1.8f).coerceAtMost(1f) * (0.3f + 0.7f * v)
        drawLine(
            along(loop, rnd(i, 5)).copy(alpha = alpha),
            Offset(center.x + c * r, center.y + s * r),
            Offset(center.x + c * (r + len), center.y + s * (r + len)),
            strokeWidth = (1.1f + 2.4f * v) * density,
            cap = StrokeCap.Round,
        )
    }
    drawCircle(
        Brush.radialGradient(listOf(Color.White.copy(alpha = 0.35f * st.beat + 0.08f), Color.Transparent), center, m * (0.1f + 0.08f * st.beat)),
        m * (0.1f + 0.08f * st.beat),
    )
}
