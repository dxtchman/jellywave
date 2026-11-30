package com.andy.jellywave.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.andy.jellywave.Settings
import com.andy.jellywave.Track
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

// Also in the Android app (app/.../ui/Disc.kt); this copy waits on the desktop's shared animation slots.

/**
 * A turning angle (degrees) that spins up and coasts down like something with weight: [degPerSec] while [playing],
 * easing to a stop when paused. Read it only while drawing, so the disc turning redraws the disc, not the screen.
 */
@Composable
fun rememberDiscSpin(degPerSec: Float, playing: Boolean, fps: Int = 0): FloatState {
    val angleState = remember { mutableFloatStateOf(0f) }
    var angle by angleState
    var vel by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(degPerSec, playing) {
        var last = 0L
        while (true) {
            // [fps] > 0 turns it at most that many times a second (cheaper where drawing is done without a GPU).
            if (fps > 0) frameSlot(1000L / fps)
            withFrameNanos { now ->
                if (last != 0L) {
                    val dt = ((now - last) / 1e9f).coerceAtMost(if (fps > 0) 0.2f else 0.05f)
                    val target = if (playing) degPerSec else 0f
                    vel += (target - vel) * min(1f, dt * 1.8f)
                    angle = (angle + vel * dt) % 360f
                }
                last = now
            }
            if (!playing && abs(vel) < 0.3f) { vel = 0f; break }
        }
    }
    return angleState
}

/**
 * The song as a spinning picture disc: its cover printed on a record, with fine grooves, a label ring and the
 * spindle hole, turning while the song plays (an unhurried 8 seconds a turn, so the art stays easy to see) and
 * coasting to a stop on pause. The light on it doesn't turn, so it reads as a real, shiny disc.
 */
@Composable
fun SpinningDisc(t: Track, playing: Boolean, modifier: Modifier = Modifier, speed: Float = 1f, fps: Int = 0, artSize: Int = 1000) {
    val spin = rememberDiscSpin(45f * speed.coerceIn(0.5f, 2f), playing, fps)
    Box(modifier.clip(CircleShape), contentAlignment = Alignment.Center) {
        SmoothArt(
            t,
            // A touch larger than the disc, so covers that come with a thin white frame don't show it as a square
            // edge going round. (It keeps turning through a song change: only the picture fades.)
            Modifier.fillMaxSize().graphicsLayer { rotationZ = spin.floatValue; scaleX = 1.1f; scaleY = 1.1f },
            corner = 2000.dp,
            size = artSize,
        )
        // The grooves, rings and light don't turn: drawn into a picture once for this size, then just copied.
        androidx.compose.foundation.layout.Spacer(Modifier.fillMaxSize().drawWithCache {
            val img = androidx.compose.ui.graphics.ImageBitmap(size.width.toInt().coerceAtLeast(1), size.height.toInt().coerceAtLeast(1))
            androidx.compose.ui.graphics.drawscope.CanvasDrawScope().draw(this, layoutDirection, androidx.compose.ui.graphics.Canvas(img), size) { discOverlay() }
            onDrawBehind { drawImage(img) }
        })
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.discOverlay() {
        run {
            val r = size.minDimension / 2
            // Grooves: very fine rings over the picture, a little stronger every so often like the tracks of a record.
            var rr = r * 0.985f
            var k = 0
            while (rr > r * 0.30f) {
                drawCircle(Color.Black.copy(alpha = if (k % 11 == 0) 0.16f else 0.05f), rr, style = Stroke(1.2f))
                // At least ~2 px apart, so a small record (the mini player) isn't muddied by grooves.
                rr -= maxOf(r * 0.012f, 2.2f)
                k++
            }
            // The rim and the label ring round the middle.
            drawCircle(Color.Black.copy(alpha = 0.55f), r * 0.995f, style = Stroke(r * 0.02f))
            drawCircle(Color.Black.copy(alpha = 0.22f), r * 0.30f, style = Stroke(r * 0.012f))
            drawCircle(Color.White.copy(alpha = 0.10f), r * 0.155f)
            drawCircle(Color.Black.copy(alpha = 0.35f), r * 0.155f, style = Stroke(r * 0.008f))
            // The spindle hole.
            drawCircle(Color(0xFF0B0B0D), r * 0.045f)
            drawCircle(Color.White.copy(alpha = 0.18f), r * 0.045f, style = Stroke(r * 0.006f))
            // Light falling on it from above (it doesn't turn with the disc).
            drawCircle(
                Brush.sweepGradient(
                    0f to Color.Transparent, 0.10f to Color.White.copy(alpha = 0.13f), 0.20f to Color.Transparent,
                    0.60f to Color.Transparent, 0.70f to Color.White.copy(alpha = 0.10f), 0.80f to Color.Transparent,
                ),
                r,
            )
            drawCircle(
                Brush.radialGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.18f)), center, r),
                r,
            )
        }
}

/**
 * The song as the spinning record or as its square cover with rounded [corner]s, whichever was picked by tapping the
 * big one in the player (everywhere the song is shown follows it), fading from one to the other.
 */
@Composable
fun CoverArt(t: Track, playing: Boolean, modifier: Modifier, corner: Dp, artSize: Int, speed: Float = 1f, fps: Int = 0) {
    androidx.compose.animation.Crossfade(Settings.discArt, modifier, label = "cover") { disc ->
        if (disc) SpinningDisc(t, playing, Modifier.fillMaxSize(), speed, fps, artSize)
        else SmoothArt(t, Modifier.fillMaxSize(), corner = corner, size = artSize)
    }
}

/**
 * A song's cover that changes smoothly when the song does: the old cover stays until the new one is loaded (at
 * most a moment), then fades into it, so a skip never shows an empty disc or a hard cut.
 */
@Composable
fun SmoothArt(t: Track, modifier: Modifier, corner: Dp, size: Int) {
    var shown by remember { mutableStateOf(t) }
    LaunchedEffect(t.key) {
        if (t.key == shown.key) { shown = t; return@LaunchedEffect }
        kotlinx.coroutines.withTimeoutOrNull(1200) { loadCover(t, size) }
        shown = t
    }
    androidx.compose.animation.Crossfade(shown, modifier, androidx.compose.animation.core.tween(SONG_FADE_MS), label = "cover") { s ->
        Art(s.art, Modifier.fillMaxSize(), corner = corner, size = size, track = s)
    }
}

/** How long a song change takes to fade everything over (cover, background, colors, titles, waveform). */
const val SONG_FADE_MS = 350

/** Loads a cover into the image cache (memory), so showing it next is instant. */
suspend fun loadCover(t: Track, size: Int) {
    val model = com.andy.jellywave.Library.artModel(t.art ?: com.andy.jellywave.ArtLookup.urlFor(t), size) ?: return
    val loader = coil3.SingletonImageLoader.get(coil3.PlatformContext.INSTANCE)
    loader.execute(coil3.request.ImageRequest.Builder(coil3.PlatformContext.INSTANCE).data(model).build())
}

/** The cover visualizer for the disc: bars all the way round it, moving with the music, and a glow on the beat. */
@Composable
fun DiscVizRing(side: Dp, palette: List<Color>, modifier: Modifier) {
    val loop = loopOf(palette)
    Canvas(modifier) {
        // Read in here, so every new reading of the music redraws the ring.
        @Suppress("UNUSED_VARIABLE") val tick = LiveViz.frame
        val r = side.toPx() / 2
        val bass = LiveViz.bass
        // The glow, the song's colors running round it, swelling with the bass.
        val glow = 2.dp.toPx() + 9.dp.toPx() * bass
        drawCircle(Brush.sweepGradient(loop + loop.drop(1), center), r + glow / 2, alpha = 0.12f + 0.40f * bass, style = Stroke(glow))
        val total = 96
        // Each bar starts under the record (drawn over them), so it pushes out from behind it.
        val under = 8.dp.toPx()
        val gap = 2.dp.toPx()
        val maxLen = 15.dp.toPx()
        val stroke = (2 * PI.toFloat() * r / total) * 0.5f
        for (k in 0 until total) {
            val a = (k.toFloat() / total) * 2 * PI.toFloat() - PI.toFloat() / 2
            // The spectrum mirrored all the way round so it joins up at the top; quiet parts lifted so it moves more.
            val m = (k * LiveViz.BANDS * 2 / total)
            val band = if (m < LiveViz.BANDS) m else 2 * LiveViz.BANDS - 1 - m
            val lv = kotlin.math.sqrt(LiveViz.levels[band.coerceIn(0, LiveViz.BANDS - 1)]).coerceAtMost(1f)
            val out = gap + 1.5.dp.toPx() + maxLen * lv
            val c = cos(a)
            val s = sin(a)
            val from = Offset(center.x + c * (r - under), center.y + s * (r - under))
            val to = Offset(center.x + c * (r + out), center.y + s * (r + out))
            // Round the ring through the song's colors and back, twice.
            val col = along(loop, ((k * 2f / total) % 1f))
            if (lv > 0.55f) drawLine(col.copy(alpha = 0.22f * lv), from, to, strokeWidth = stroke * 2.4f, cap = StrokeCap.Round)
            drawLine(androidx.compose.ui.graphics.lerp(col, Color.White, 0.25f * lv).copy(alpha = 0.45f + 0.55f * lv), from, to, strokeWidth = stroke, cap = StrokeCap.Round)
        }
    }
}
