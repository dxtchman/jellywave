package com.andy.jellywave.core.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.andy.jellywave.core.AppState
import com.andy.jellywave.core.Track
import kotlin.math.abs
import kotlin.math.min

// The iPhone app's spinning record (the Android and desktop apps have their own, in ui/Disc.kt).

/**
 * The song as a spinning picture disc (its cover printed on a record, turning while it plays and coasting to a stop
 * on pause) or as its square cover, whichever was picked (tap the big one to switch). The picture fades when the
 * song changes, and the record keeps turning through it.
 */
@Composable
fun SongCover(app: AppState, t: Track, size: Dp, corner: Dp, px: Int, modifier: Modifier = Modifier, tapToSwitch: Boolean = false) {
    val tap = if (tapToSwitch) Modifier.pointerInput(Unit) { detectTapGestures(onTap = { app.toggleDiscArt() }) } else Modifier
    Crossfade(app.discArt, modifier.size(size).then(tap), tween(350), label = "cover style") { disc ->
        if (disc) SpinningRecord(app, t, size, px) else Crossfade(t, Modifier.fillMaxSize(), tween(350), label = "cover") { s -> Cover(app, rememberArt(app, s), size, corner = corner, px = px) }
    }
}

@Composable
private fun SpinningRecord(app: AppState, t: Track, size: Dp, px: Int) {
    val playing = app.player.playing
    var angle by remember { mutableFloatStateOf(0f) }
    var vel by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(playing) {
        var last = 0L
        while (true) {
            withFrameNanos { now ->
                if (last != 0L) {
                    val dt = ((now - last) / 1e9f).coerceAtMost(0.05f)
                    vel += ((if (playing) 45f else 0f) - vel) * min(1f, dt * 1.8f)
                    angle = (angle + vel * dt) % 360f
                }
                last = now
            }
            if (!playing && abs(vel) < 0.3f) { vel = 0f; break }
        }
    }
    Box(Modifier.size(size).clip(CircleShape), contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxSize().graphicsLayer { rotationZ = angle; scaleX = 1.1f; scaleY = 1.1f }) {
            Crossfade(t, Modifier.fillMaxSize(), tween(350), label = "record") { s -> Cover(app, rememberArt(app, s), size, corner = 0.dp, px = px) }
        }
        Canvas(Modifier.fillMaxSize()) {
            val r = this.size.minDimension / 2
            var rr = r * 0.985f
            var k = 0
            while (rr > r * 0.30f) {
                drawCircle(Color.Black.copy(alpha = if (k % 11 == 0) 0.16f else 0.05f), rr, style = Stroke(1.2f))
                rr -= maxOf(r * 0.012f, 2.2f)
                k++
            }
            drawCircle(Color.Black.copy(alpha = 0.55f), r * 0.995f, style = Stroke(r * 0.02f))
            drawCircle(Color.Black.copy(alpha = 0.22f), r * 0.30f, style = Stroke(r * 0.012f))
            drawCircle(Color.White.copy(alpha = 0.10f), r * 0.155f)
            drawCircle(Color(0xFF0B0B0D), r * 0.045f)
            drawCircle(
                Brush.sweepGradient(0f to Color.Transparent, 0.10f to Color.White.copy(alpha = 0.13f), 0.20f to Color.Transparent,
                    0.60f to Color.Transparent, 0.70f to Color.White.copy(alpha = 0.10f), 0.80f to Color.Transparent),
                r,
            )
        }
    }
}
