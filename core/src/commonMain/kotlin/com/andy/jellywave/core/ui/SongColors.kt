package com.andy.jellywave.core.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.SingletonImageLoader
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import com.andy.jellywave.core.AppState
import com.andy.jellywave.core.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The song's three colors (0xFFRRGGBB) from its cover, by SongGradient (the same as the Android and PC apps). */
internal expect fun coil3.Image.songColors(): IntArray?

/** Each cover's song colors, by address. Only touched on the main thread. */
private val songColorCache = HashMap<String, List<Color>>()

/** Before a cover's colors are worked out, or with no cover: the app's own color to blue. */
private fun plainColors() = listOf(JW.accent, lerp(JW.accent, JW.accent2, 0.5f), JW.accent2)

/**
 * The song's three colors from its cover — a sweep through the cover's colors, bright for the dark player — for the
 * seek bar, the play button, the current lyric and the glow behind the player. They glide over when the song changes.
 */
@Composable
fun rememberSongColors(app: AppState, t: Track?): List<Color> {
    val art = t?.let { rememberArt(app, it) }
    val url = remember(art, app.active) { app.imageUrl(art, 300) }
    val ctx = LocalPlatformContext.current
    var found by remember { mutableStateOf(url?.let { songColorCache[it] }) }
    LaunchedEffect(url) {
        if (url == null) {
            found = null
            return@LaunchedEffect
        }
        songColorCache[url]?.let { found = it; return@LaunchedEffect }
        val req = ImageRequest.Builder(ctx).data(url).size(96).build()
        val image = (SingletonImageLoader.get(ctx).execute(req) as? SuccessResult)?.image ?: return@LaunchedEffect
        val colors = withContext(Dispatchers.Default) { runCatching { image.songColors() }.getOrNull() }?.map { Color(it) } ?: return@LaunchedEffect
        if (songColorCache.size > 200) songColorCache.clear()
        songColorCache[url] = colors
        found = colors
    }
    val p = found ?: plainColors()
    val a by animateColorAsState(p[0], tween(350), label = "song0")
    val b by animateColorAsState(p.getOrElse(1) { p[0] }, tween(350), label = "song1")
    val c by animateColorAsState(p.getOrElse(2) { p.last() }, tween(350), label = "song2")
    return listOf(a, b, c)
}

/** A color part way along [stops] (0 = the first, 1 = the last). */
internal fun along(stops: List<Color>, f: Float): Color {
    if (stops.size == 1) return stops[0]
    val x = f.coerceIn(0f, 1f) * (stops.size - 1)
    val i = x.toInt().coerceAtMost(stops.size - 2)
    return lerp(stops[i], stops[i + 1], x - i)
}

/**
 * The seek bar in the song's colors: the played part sweeps through them, the rest is a dim track. Tap or drag
 * anywhere along it; [onDrag] follows the finger (0–1) and [onDone] says when it's let go.
 */
@Composable
fun SongSeekBar(fraction: Float, colors: List<Color>, onDrag: (Float) -> Unit, onDone: () -> Unit, modifier: Modifier = Modifier) {
    val drag by rememberUpdatedState(onDrag)
    val done by rememberUpdatedState(onDone)
    var held by remember { mutableStateOf(false) }
    Canvas(
        modifier.fillMaxWidth().height(36.dp)
            .pointerInput(Unit) { detectTapGestures { drag((it.x / size.width).coerceIn(0f, 1f)); done() } }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { held = true; drag((it.x / size.width).coerceIn(0f, 1f)) },
                    onDragEnd = { held = false; done() },
                    onDragCancel = { held = false; done() },
                ) { change, _ -> change.consume(); drag((change.position.x / size.width).coerceIn(0f, 1f)) }
            },
    ) {
        val f = fraction.coerceIn(0f, 1f)
        val h = (if (held) 8.dp else 5.dp).toPx()
        val y = size.height / 2
        val r = CornerRadius(h / 2, h / 2)
        drawRoundRect(JW.surface2, Offset(0f, y - h / 2), Size(size.width, h), r)
        if (f > 0f) drawRoundRect(Brush.horizontalGradient(colors, 0f, size.width), Offset(0f, y - h / 2), Size(size.width * f, h), r)
        val thumb = Offset(size.width * f, y)
        drawCircle(along(colors, f).copy(alpha = 0.25f), (if (held) 14.dp else 10.dp).toPx(), thumb)
        drawCircle(along(colors, f), (if (held) 8.dp else 6.dp).toPx(), thumb)
    }
}

/** The play / pause button filled with the song's colors. */
@Composable
fun SongPlayButton(playing: Boolean, colors: List<Color>, size: Dp, iconSize: Dp, onClick: () -> Unit) {
    Box(
        Modifier.size(size).clip(CircleShape).background(Brush.linearGradient(colors)).clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(if (playing) JwIcons.Pause else Icons.Rounded.PlayArrow, if (playing) "Pause" else "Play", Modifier.size(iconSize), tint = Color(0xFF121218))
    }
}

/** A thin line across the top of the bar showing how far through the song it is, in the song's colors. */
@Composable
fun SongProgressLine(fraction: Float, colors: List<Color>, modifier: Modifier = Modifier) {
    Canvas(modifier.fillMaxWidth().height(2.dp)) {
        drawRect(JW.surface2)
        val f = fraction.coerceIn(0f, 1f)
        if (f > 0f) drawRect(Brush.horizontalGradient(colors, 0f, size.width), size = Size(size.width * f, size.height))
    }
}
