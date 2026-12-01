package com.andy.jellywave.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.andy.jellywave.Engine
import com.andy.jellywave.Eq
import com.andy.jellywave.Library
import com.andy.jellywave.LyricLine
import com.andy.jellywave.PlayerUi
import com.andy.jellywave.Settings
import com.andy.jellywave.SleepTimer
import com.andy.jellywave.Track
import com.andy.jellywave.formatTime
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/** Now playing themes: whole-screen styles, chosen in Settings → Themes (separate from Look's colors). */
object NpThemes {
    class Info(val id: String, val name: String, val description: String)

    val all = listOf(
        Info("default", "Sonicwave", "The standard player: blurred cover art, waveform and visualizer."),
        Info("glass", "Glass", "Big cover that shrinks when paused, flowing colors from the album, clean thin controls."),
        Info("wheel", "Click Wheel", "A classic pocket MP3 player: little screen, scroll wheel to scrub, MENU to go back."),
        Info("turntable", "Turntable", "A spinning record with the cover as its label. The arm follows the song; drag the record to scratch."),
        Info("vhs", "VHS", "Rewind to 1989: on-screen display, scanlines, tracking noise and lyrics as captions."),
        Info("cassette", "Cassette", "A mixtape with your cover on the label, turning reels and chunky tape-deck keys."),
        Info("neon", "Neon", "Synthwave night drive: glowing grid, striped sun and neon controls."),
    )
}

/** Everything a theme needs from the now playing screen. */
class NpCtx(
    val t: Track,
    val tint: Color,
    val pos: Long,
    val dur: Long,
    val wave: FloatArray?,
    val lyrics: List<LyricLine>?,
    val scrubMs: Long?,
    val onScrub: (Long?) -> Unit,
    val showLyrics: Boolean,
    val setLyrics: (Boolean) -> Unit,
    val openSheet: (String) -> Unit,
    val onClose: () -> Unit,
) {
    val progress: Float get() = if (dur > 0) ((scrubMs ?: pos).toFloat() / dur).coerceIn(0f, 1f) else 0f
}

@Composable
fun ThemedNowPlaying(theme: String, c: NpCtx) {
    Box(Modifier.fillMaxSize()) {
        when (theme) {
            "glass" -> GlassTheme(c)
            "wheel" -> WheelTheme(c)
            "turntable" -> TurntableTheme(c)
            "vhs" -> VhsTheme(c)
            "cassette" -> CassetteTheme(c)
            "neon" -> NeonTheme(c)
        }
        // The click wheel shows lyrics on its own little screen; every other theme opens them full screen.
        if (c.showLyrics && theme != "wheel") LyricsOverlay(c)
    }
}

// ---------------------------------------------------------------- shared pieces

@Composable
private fun LyricsOverlay(c: NpCtx) {
    Box(Modifier.fillMaxSize().background(JW.bg).clickable(enabled = false) {}) {
        BlurredArt(c.t)
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(c.t.title, fontWeight = FontWeight.Bold, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(c.t.artist, color = JW.dim, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = PlayerUi::toggle) {
                    Icon(if (PlayerUi.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Play/pause")
                }
                IconButton(onClick = { c.setLyrics(false) }) { Icon(Icons.Rounded.Close, "Close lyrics") }
            }
            LyricsView(c.t, c.lyrics, c.scrubMs, Modifier.weight(1f).fillMaxWidth().padding(top = 8.dp))
        }
    }
}

/** Lyrics, EQ, sleep, speed, devices and queue, as plain icons in the theme's colors. */
@Composable
private fun ThemeActions(c: NpCtx, color: Color, on: Color, modifier: Modifier = Modifier, lyrics: Boolean = true) {
    val nav = LocalNav.current
    @Composable
    fun b(icon: ImageVector, label: String, active: Boolean, onClick: () -> Unit) {
        IconButton(onClick = onClick) { Icon(icon, label, tint = if (active) on else color, modifier = Modifier.size(22.dp)) }
    }
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround, verticalAlignment = Alignment.CenterVertically) {
        if (lyrics) b(Icons.Rounded.FormatQuote, "Lyrics", c.showLyrics) { c.setLyrics(!c.showLyrics) }
        b(Icons.Rounded.Equalizer, "EQ", Eq.enabled) { nav.push(Route.EqR) }
        b(Icons.Rounded.Timer, "Sleep timer", SleepTimer.active) { c.openSheet("sleep") }
        b(Icons.Rounded.Speed, "Speed", PlayerUi.speed != 1f || PlayerUi.pitch != 1f) { c.openSheet("speed") }
        b(Icons.Rounded.Cast, "Devices", Engine.casting) { nav.push(Route.DevicesR) }
        b(Icons.AutoMirrored.Rounded.QueueMusic, "Queue", false) { c.openSheet("queue") }
    }
}

/** Close, and the song menu (with favorite), in the theme's colors. */
@Composable
private fun ThemeTopBar(c: NpCtx, color: Color, title: String? = null, font: FontFamily? = null) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = c.onClose) { Icon(Icons.Rounded.KeyboardArrowDown, "Close", tint = color, modifier = Modifier.size(30.dp)) }
        Text(
            title ?: c.t.album, color = color.copy(alpha = 0.8f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            fontFamily = font, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.weight(1f),
        )
        val fav = Library.isFavorite(c.t)
        IconButton(onClick = { Library.toggleFavorite(c.t) }) {
            Icon(if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, "Favorite", tint = color)
        }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "More", tint = color) }
            TrackMenu(listOf(c.t), menu, { menu = false })
        }
    }
}

/** A seek bar that's just a line: drag or tap to move through the song. */
@Composable
private fun ThemeProgress(
    c: NpCtx, fg: Color, track: Color, timeColor: Color,
    thick: Dp = 4.dp, font: FontFamily? = null, square: Boolean = false, showTimes: Boolean = true,
) {
    var drag by remember { mutableStateOf<Float?>(null) }
    val frac = drag ?: c.progress
    val shape = if (square) RoundedCornerShape(0.dp) else RoundedCornerShape(50)
    Column(Modifier.fillMaxWidth()) {
        Box(
            Modifier.fillMaxWidth().height(28.dp)
                .pointerInput(c.dur) {
                    detectTapGestures { o -> if (c.dur > 0) PlayerUi.seekTo((o.x / size.width * c.dur).toLong()) }
                }
                .pointerInput(c.dur) {
                    detectHorizontalDragGestures(
                        onDragStart = { o -> drag = (o.x / size.width).coerceIn(0f, 1f); c.onScrub((drag!! * c.dur).toLong()) },
                        onDragEnd = { drag?.let { PlayerUi.seekTo((it * c.dur).toLong()) }; drag = null; c.onScrub(null) },
                        onDragCancel = { drag = null; c.onScrub(null) },
                    ) { _, dx ->
                        drag = ((drag ?: frac) + dx / size.width).coerceIn(0f, 1f)
                        c.onScrub((drag!! * c.dur).toLong())
                    }
                },
            contentAlignment = Alignment.CenterStart,
        ) {
            val h = if (drag != null) thick * 2 else thick
            Box(Modifier.fillMaxWidth().height(h).clip(shape).background(track))
            Box(Modifier.fillMaxWidth(frac).height(h).clip(shape).background(fg))
        }
        if (showTimes) {
            Row(Modifier.fillMaxWidth()) {
                Text(formatTime(c.scrubMs ?: c.pos), color = timeColor, fontSize = 12.sp, fontFamily = font)
                Spacer(Modifier.weight(1f))
                Text("-" + formatTime((c.dur - (c.scrubMs ?: c.pos)).coerceAtLeast(0)), color = timeColor, fontSize = 12.sp, fontFamily = font)
            }
        }
    }
}

/**
 * A turning angle (degrees) that spins up and coasts down like something with weight. [degPerSec] is the speed
 * while playing. Returns the angle and a function to turn it by hand (for scratching).
 */
@Composable
private fun rememberSpin(degPerSec: Float, playing: Boolean, held: Boolean = false): androidx.compose.runtime.FloatState {
    // Returned as a state and read only while drawing, so the record turning redraws the record, not the screen.
    val angleState = remember { mutableFloatStateOf(0f) }
    var angle by angleState
    var vel by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(degPerSec, playing, held) {
        var last = 0L
        while (true) {
            withFrameNanos { now ->
                if (last != 0L) {
                    val dt = ((now - last) / 1e9f).coerceAtMost(0.05f)
                    val target = if (playing && !held) degPerSec else 0f
                    vel += (target - vel) * min(1f, dt * 2.5f)
                    if (!held) angle = (angle + vel * dt) % 360f
                }
                last = now
            }
            if (!playing && abs(vel) < 0.5f) { vel = 0f; break }
        }
    }
    return angleState
}

/** The lyric line being sung right now (for themes that show it small). */
@Composable
private fun currentLyric(lines: List<LyricLine>?, scrubMs: Long?): Pair<String?, String?> {
    val head by rememberPlayhead()
    val l = lines ?: return null to null
    if (l.isEmpty() || l.first().timeMs < 0) return null to null
    val now = scrubMs ?: head
    val i = l.indexOfLast { it.timeMs <= now + com.andy.jellywave.Lyrics.LEAD_MS }
    return l.getOrNull(i)?.text?.ifBlank { "♪" } to l.getOrNull(i + 1)?.text
}

// ---------------------------------------------------------------- Glass

@Composable
private fun GlassTheme(c: NpCtx) {
    val base = if (c.tint.alpha < 0.9f) lerp(Color(0xFF2A2440), JW.accent, 0.35f) else c.tint
    val deep = lerp(base, Color(0xFF07070C), 0.62f)
    val light = lerp(base, Color.White, 0.18f)
    val dark = lerp(base, Color.Black, 0.35f)
    val flow = rememberInfiniteTransition(label = "glass")
    val a by flow.animateFloat(0f, 1f, infiniteRepeatable(tween(16000, easing = LinearEasing), RepeatMode.Reverse), label = "a")
    val b by flow.animateFloat(0f, 1f, infiniteRepeatable(tween(23000, easing = LinearEasing), RepeatMode.Reverse), label = "b")
    val playing = PlayerUi.isPlaying
    val scale by animateFloatAsState(if (playing) 1f else 0.8f, spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessLow), label = "scale")
    var menu by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize().background(deep)) {
        // Slowly drifting blobs of the album's colors, blurred together.
        Canvas(Modifier.fillMaxSize().blur(90.dp)) {
            val r = size.width * 0.75f
            drawCircle(light, r, Offset(size.width * (0.15f + 0.7f * a), size.height * (0.18f + 0.1f * b)))
            drawCircle(dark, r, Offset(size.width * (0.95f - 0.7f * b), size.height * (0.62f + 0.12f * a)))
            drawCircle(base, r * 0.8f, Offset(size.width * 0.5f, size.height * (0.4f + 0.25f * sin(a * PI.toFloat()))))
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.05f), Color.Black.copy(alpha = 0.35f)))))
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 28.dp)) {
            Box(
                Modifier.align(Alignment.CenterHorizontally).padding(top = 10.dp).size(44.dp, 5.dp).clip(RoundedCornerShape(50))
                    .background(Color.White.copy(alpha = 0.45f)).clickable(onClick = c.onClose),
            )
            Spacer(Modifier.weight(0.5f))
            Box(Modifier.fillMaxWidth().aspectRatio(1f), contentAlignment = Alignment.Center) {
                Art(
                    c.t.art,
                    Modifier.fillMaxSize().graphicsLayer {
                        scaleX = scale; scaleY = scale
                        shadowElevation = if (playing) 48f else 14f
                        shape = RoundedCornerShape(12.dp); clip = true
                    },
                    corner = 12.dp, size = 1000, track = c.t,
                )
            }
            Spacer(Modifier.weight(0.5f))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(c.t.title, color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(c.t.artist, color = Color.White.copy(alpha = 0.6f), fontSize = 19.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                val fav = Library.isFavorite(c.t)
                Box(Modifier.size(34.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.16f)).clickable { Library.toggleFavorite(c.t) }, contentAlignment = Alignment.Center) {
                    Icon(if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, "Favorite", tint = Color.White, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.width(10.dp))
                Box {
                    Box(Modifier.size(34.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.16f)).clickable { menu = true }, contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.MoreHoriz, "More", tint = Color.White, modifier = Modifier.size(20.dp))
                    }
                    TrackMenu(listOf(c.t), menu, { menu = false })
                }
            }
            Spacer(Modifier.height(14.dp))
            ThemeProgress(c, Color.White.copy(alpha = 0.9f), Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0.55f), thick = 6.dp)
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = PlayerUi::previous, modifier = Modifier.size(64.dp)) { Icon(Icons.Rounded.FastRewind, "Previous", tint = Color.White, modifier = Modifier.size(46.dp)) }
                IconButton(onClick = PlayerUi::toggle, modifier = Modifier.size(84.dp)) {
                    Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Play/pause", tint = Color.White, modifier = Modifier.size(70.dp))
                }
                IconButton(onClick = PlayerUi::next, modifier = Modifier.size(64.dp)) { Icon(Icons.Rounded.FastForward, "Next", tint = Color.White, modifier = Modifier.size(46.dp)) }
            }
            Spacer(Modifier.weight(0.25f))
            ThemeActions(c, Color.White.copy(alpha = 0.7f), Color.White, Modifier.padding(bottom = 6.dp))
        }
    }
}

// ---------------------------------------------------------------- Click Wheel

@Composable
private fun WheelTheme(c: NpCtx) {
    val haptic = LocalHapticFeedback.current
    val live by rememberUpdatedState(c) // gesture handlers outlive a frame: read the latest song state through this
    var scrub by remember { mutableStateOf<Long?>(null) }
    val ink = Color(0xFF1B1D21)
    Box(
        Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFFF6F6F4), Color(0xFFDADAD6)))),
    ) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(18.dp))
            // The little screen.
            Column(
                Modifier.fillMaxWidth().aspectRatio(1.3f).shadow(3.dp, RoundedCornerShape(10.dp)).clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF2A2C30)).padding(4.dp).clip(RoundedCornerShape(7.dp))
                    .background(Brush.verticalGradient(listOf(Color(0xFFF1F5F8), Color(0xFFD3DCE5)))),
            ) {
                Row(
                    Modifier.fillMaxWidth().height(22.dp).background(Brush.verticalGradient(listOf(Color(0xFFFAFAFA), Color(0xFFCFD3D8)))).padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(if (PlayerUi.isPlaying) Icons.Rounded.PlayArrow else Icons.Rounded.Pause, null, tint = ink, modifier = Modifier.size(14.dp))
                    Text("Now Playing", color = ink, fontSize = 12.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                    Canvas(Modifier.size(22.dp, 10.dp)) {
                        drawRoundRect(ink, size = Size(size.width - 3, size.height), cornerRadius = CornerRadius(2f), style = Stroke(1.5f))
                        drawRect(ink, Offset(size.width - 3, size.height * 0.3f), Size(3f, size.height * 0.4f))
                        drawRect(Color(0xFF3BB54A), Offset(2.5f, 2.5f), Size((size.width - 8) * 0.8f, size.height - 5))
                    }
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0xFF9AA3AD)))
                if (c.showLyrics) {
                    WheelLyrics(c, ink, Modifier.weight(1f))
                } else {
                    Row(Modifier.weight(1f).fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Art(c.t.art, Modifier.fillMaxHeight().aspectRatio(1f).shadow(2.dp), corner = 2.dp, size = 400, track = c.t)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            val i = PlayerUi.order.indexOf(PlayerUi.index).coerceAtLeast(0)
                            Text("${i + 1} of ${PlayerUi.order.size.coerceAtLeast(1)}", color = Color(0xFF5B636D), fontSize = 11.sp)
                            Text(c.t.title, color = ink, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(c.t.artist, color = ink, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(c.t.album, color = Color(0xFF5B636D), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                // Classic glossy progress bar; a diamond shows where you're scrubbing to.
                val shown = scrub ?: c.scrubMs ?: c.pos
                val frac = if (c.dur > 0) (shown.toFloat() / c.dur).coerceIn(0f, 1f) else 0f
                Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                    Box(Modifier.fillMaxWidth().height(10.dp).border(1.dp, Color(0xFF7D8792), RoundedCornerShape(2.dp)).background(Color.White)) {
                        Box(Modifier.fillMaxWidth(frac).fillMaxHeight().background(Brush.verticalGradient(listOf(Color(0xFF9CC6F0), Color(0xFF2F6DB5)))))
                        if (scrub != null) {
                            Canvas(Modifier.fillMaxSize()) {
                                val x = size.width * frac
                                val p = Path().apply { moveTo(x, 0f); lineTo(x + 6, size.height / 2); lineTo(x, size.height); lineTo(x - 6, size.height / 2); close() }
                                drawPath(p, ink)
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth()) {
                        Text(formatTime(shown), color = ink, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.weight(1f))
                        Text("-" + formatTime((c.dur - shown).coerceAtLeast(0)), color = ink, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            // The wheel: MENU closes, ⏮ ⏭ skip, ⏯ plays; drag around it to scrub; the center shows lyrics.
            BoxWithConstraints(Modifier.fillMaxWidth(0.86f).aspectRatio(1f), contentAlignment = Alignment.Center) {
                val dim = Color(0xFFA6A8AC)
                var lastAngle by remember { mutableStateOf<Float?>(null) }
                var accum by remember { mutableFloatStateOf(0f) }
                Box(
                    Modifier.fillMaxSize().shadow(6.dp, CircleShape).clip(CircleShape)
                        .background(Brush.verticalGradient(listOf(Color(0xFFFFFFFF), Color(0xFFE4E4E2))))
                        .border(1.dp, Color(0xFFC4C4C2), CircleShape)
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onTap = { o ->
                                    val cx = size.width / 2f; val cy = size.height / 2f
                                    val dx = o.x - cx; val dy = o.y - cy
                                    val d = hypot(dx, dy)
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    when {
                                        d < size.width * 0.19f -> live.setLyrics(!live.showLyrics)
                                        abs(dy) > abs(dx) && dy < 0 -> live.onClose()
                                        abs(dy) > abs(dx) -> PlayerUi.toggle()
                                        dx < 0 -> PlayerUi.previous()
                                        else -> PlayerUi.next()
                                    }
                                },
                                onLongPress = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); live.openSheet("queue") },
                            )
                        }
                        .pointerInput(c.dur) {
                            detectDragGestures(
                                onDragStart = { o -> lastAngle = atan2(o.y - size.height / 2f, o.x - size.width / 2f); accum = 0f; scrub = live.pos },
                                onDragEnd = { scrub?.let { PlayerUi.seekTo(it) }; scrub = null; lastAngle = null },
                                onDragCancel = { scrub = null; lastAngle = null },
                            ) { change, _ ->
                                val ang = atan2(change.position.y - size.height / 2f, change.position.x - size.width / 2f)
                                val prev = lastAngle ?: ang
                                var d = ang - prev
                                if (d > PI) d -= (2 * PI).toFloat()
                                if (d < -PI) d += (2 * PI).toFloat()
                                lastAngle = ang
                                accum += d
                                // A click every 15°, each one 4 seconds through the song.
                                val step = (PI / 12).toFloat()
                                while (abs(accum) >= step) {
                                    val dir = if (accum > 0) 1 else -1
                                    accum -= dir * step
                                    scrub = ((scrub ?: live.pos) + dir * 4000L).coerceIn(0L, live.dur.coerceAtLeast(0))
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                            }
                        },
                )
                Text("MENU", color = dim, fontWeight = FontWeight.Bold, fontSize = 15.sp, letterSpacing = 1.sp, modifier = Modifier.align(Alignment.TopCenter).padding(top = maxWidth * 0.08f))
                Icon(Icons.Rounded.SkipPrevious, "Previous", tint = dim, modifier = Modifier.align(Alignment.CenterStart).padding(start = maxWidth * 0.07f).size(30.dp))
                Icon(Icons.Rounded.SkipNext, "Next", tint = dim, modifier = Modifier.align(Alignment.CenterEnd).padding(end = maxWidth * 0.07f).size(30.dp))
                Row(Modifier.align(Alignment.BottomCenter).padding(bottom = maxWidth * 0.08f)) {
                    Icon(Icons.Rounded.PlayArrow, null, tint = dim, modifier = Modifier.size(22.dp))
                    Icon(Icons.Rounded.Pause, "Play/pause", tint = dim, modifier = Modifier.size(22.dp))
                }
                Box(
                    Modifier.fillMaxSize(0.36f).shadow(2.dp, CircleShape).clip(CircleShape)
                        .background(Brush.verticalGradient(listOf(Color(0xFFEDEDEB), Color(0xFFFFFFFF))))
                        .border(1.dp, Color(0xFFC9C9C7), CircleShape),
                )
            }
            Spacer(Modifier.weight(0.6f))
            ThemeActions(c, Color(0xFF8A8C90), JW.accent, lyrics = false)
        }
    }
}

@Composable
private fun WheelLyrics(c: NpCtx, ink: Color, modifier: Modifier) {
    val l = c.lyrics
    val (now, next) = currentLyric(l, c.scrubMs)
    Box(modifier.fillMaxWidth().padding(10.dp), contentAlignment = Alignment.Center) {
        when {
            l == null -> Text("Loading lyrics…", color = ink, fontSize = 13.sp)
            l.isEmpty() -> Text("No lyrics for this song", color = ink, fontSize = 13.sp)
            now == null -> Text(
                l.joinToString("\n") { it.text }, color = ink, fontSize = 12.sp,
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
            )
            else -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(now, color = ink, fontSize = 17.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 3)
                if (next != null) Text(next, color = Color(0xFF6B737D), fontSize = 13.sp, textAlign = TextAlign.Center, maxLines = 2, modifier = Modifier.padding(top = 6.dp))
            }
        }
    }
}

// ---------------------------------------------------------------- Turntable

@Composable
private fun TurntableTheme(c: NpCtx) {
    val cream = Color(0xFFF3E6CF)
    val live by rememberUpdatedState(c)
    val playing = PlayerUi.isPlaying
    var held by remember { mutableStateOf(false) }
    var manual by remember { mutableFloatStateOf(0f) }
    var seekAcc by remember { mutableFloatStateOf(0f) }
    val spin = rememberSpin(200f * PlayerUi.speed, playing, held) // 33⅓ rpm = 200° a second
    // The tone arm rests off the record when stopped, sets down at the edge, and creeps inward as the song plays.
    val armTarget = if (playing || c.pos > 0) 17f + 19f * c.progress else -6f
    val arm by animateFloatAsState(if (playing) armTarget else -6f, tween(900), label = "arm")
    val grain = remember { List(70) { Random.nextFloat() to Random.nextFloat() } }

    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF6B4428), Color(0xFF3A2314))))) {
        Canvas(Modifier.fillMaxSize()) {
            grain.forEachIndexed { i, (y, a) ->
                val yy = size.height * y
                drawLine(Color.Black.copy(alpha = 0.05f + 0.07f * a), Offset(0f, yy), Offset(size.width, yy + (i % 7 - 3) * 6f), strokeWidth = 1f + a * 2f)
            }
        }
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 16.dp)) {
            ThemeTopBar(c, cream, font = FontFamily.Serif)
            // The deck.
            BoxWithConstraints(
                Modifier.fillMaxWidth().aspectRatio(1f).shadow(10.dp, RoundedCornerShape(14.dp)).clip(RoundedCornerShape(14.dp))
                    .background(Brush.linearGradient(listOf(Color(0xFF2E2E30), Color(0xFF1A1A1B), Color(0xFF2A2A2C)))),
            ) {
                val w = maxWidth
                // Platter + record (turns).
                Box(
                    Modifier.size(w * 0.86f).align(Alignment.Center).offset(x = -w * 0.04f)
                        .pointerInput(c.dur) {
                            detectTapGestures { PlayerUi.toggle() }
                        }
                        .pointerInput(c.dur) {
                            var last = 0f
                            detectDragGestures(
                                onDragStart = { o -> held = true; last = atan2(o.y - size.height / 2f, o.x - size.width / 2f); seekAcc = 0f },
                                onDragEnd = {
                                    held = false
                                    if (abs(seekAcc) > 50) PlayerUi.seekTo((live.pos + seekAcc.toLong()).coerceIn(0, live.dur))
                                },
                                onDragCancel = { held = false },
                            ) { ch, _ ->
                                val a = atan2(ch.position.y - size.height / 2f, ch.position.x - size.width / 2f)
                                var d = Math.toDegrees((a - last).toDouble()).toFloat()
                                if (d > 180) d -= 360f
                                if (d < -180) d += 360f
                                last = a
                                manual += d
                                seekAcc += d / 200f * 1000f // a turn of the record is 1.8 s of music
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(Modifier.fillMaxSize()) {
                        val r = size.minDimension / 2
                        // Platter rim with strobe dots.
                        drawCircle(Brush.sweepGradient(listOf(Color(0xFF9A9A9E), Color(0xFFDADADF), Color(0xFF8A8A8E), Color(0xFFD0D0D4), Color(0xFF9A9A9E))), r)
                        rotate(spin.floatValue + manual) {
                            for (k in 0 until 90) {
                                val ang = k * 4f * PI.toFloat() / 180f
                                drawCircle(Color(0xFF555559), 2.2f, Offset(center.x + cos(ang) * r * 0.965f, center.y + sin(ang) * r * 0.965f))
                            }
                        }
                        drawCircle(Color(0xFF0B0B0C), r * 0.93f)
                        // Grooves.
                        var rr = r * 0.9f
                        var k = 0
                        while (rr > r * 0.36f) {
                            drawCircle(Color.White.copy(alpha = if (k % 9 == 0) 0.07f else 0.025f), rr, style = Stroke(1f))
                            rr -= 3.2f; k++
                        }
                    }
                    Art(
                        c.t.art,
                        Modifier.fillMaxSize(0.36f).graphicsLayer { rotationZ = spin.floatValue + manual }.clip(CircleShape),
                        corner = 200.dp, size = 500, track = c.t,
                    )
                    // Light falling on the record (doesn't turn).
                    Canvas(Modifier.fillMaxSize()) {
                        val r = size.minDimension / 2 * 0.93f
                        drawCircle(
                            Brush.sweepGradient(
                                0f to Color.Transparent, 0.12f to Color.White.copy(alpha = 0.10f), 0.22f to Color.Transparent,
                                0.62f to Color.Transparent, 0.72f to Color.White.copy(alpha = 0.08f), 0.82f to Color.Transparent,
                            ),
                            r,
                        )
                        drawCircle(Brush.radialGradient(listOf(Color(0xFFEEEEEE), Color(0xFF8A8A8A))), r * 0.035f)
                    }
                }
                // Tone arm.
                Canvas(Modifier.fillMaxSize()) {
                    val pivot = Offset(size.width * 0.88f, size.height * 0.14f)
                    val len = size.width * 0.66f
                    val th = Math.toRadians(arm.toDouble()).toFloat()
                    val dir = Offset(-sin(th), cos(th))
                    val tip = pivot + dir * len
                    drawCircle(Brush.radialGradient(listOf(Color(0xFFE6E6EA), Color(0xFF6C6C70))), size.width * 0.065f, pivot)
                    drawCircle(Color(0xFF2B2B2D), size.width * 0.03f, pivot)
                    drawLine(Color(0xFF3A3A3C), pivot, pivot - dir * size.width * 0.12f, strokeWidth = size.width * 0.05f, cap = StrokeCap.Round)
                    drawLine(Color.Black.copy(alpha = 0.35f), pivot + Offset(8f, 10f), tip + Offset(8f, 10f), strokeWidth = size.width * 0.018f, cap = StrokeCap.Round)
                    drawLine(Brush.linearGradient(listOf(Color(0xFFF2F2F4), Color(0xFF9C9CA0)), pivot, tip), pivot, tip, strokeWidth = size.width * 0.018f, cap = StrokeCap.Round)
                    rotate(arm + 25f, tip) {
                        drawRoundRect(Color(0xFF1E1E20), tip - Offset(size.width * 0.03f, 0f), Size(size.width * 0.06f, size.width * 0.085f), CornerRadius(6f))
                        drawRect(Color(0xFFB8392B), tip + Offset(-size.width * 0.012f, size.width * 0.06f), Size(size.width * 0.024f, size.width * 0.02f))
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Text(c.t.title, color = cream, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 22.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(c.t.artist, color = cream.copy(alpha = 0.7f), fontFamily = FontFamily.Serif, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.weight(1f))
            ThemeProgress(c, cream, cream.copy(alpha = 0.2f), cream.copy(alpha = 0.6f), thick = 3.dp, font = FontFamily.Serif)
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                DeckButton("START\nSTOP", Modifier.weight(1.4f), lit = playing) { PlayerUi.toggle() }
                DeckButton("◀◀", Modifier.weight(0.8f)) { PlayerUi.previous() }
                DeckButton("▶▶", Modifier.weight(0.8f)) { PlayerUi.next() }
                val fast = PlayerUi.speed > 1.2f
                DeckButton("33", Modifier.weight(0.7f), lit = !fast) { PlayerUi.setPlayback(1f, 1f) }
                DeckButton("45", Modifier.weight(0.7f), lit = fast) { PlayerUi.setPlayback(1.35f, 1.35f) }
            }
            ThemeActions(c, cream.copy(alpha = 0.75f), Color(0xFFFFC145))
        }
    }
}

@Composable
private fun DeckButton(label: String, modifier: Modifier, lit: Boolean = false, onClick: () -> Unit) {
    Box(
        modifier.height(52.dp).shadow(3.dp, RoundedCornerShape(6.dp)).clip(RoundedCornerShape(6.dp))
            .background(Brush.verticalGradient(listOf(Color(0xFFE2E2E4), Color(0xFFA9A9AD))))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = Color(0xFF1E1E20), fontSize = 12.sp, lineHeight = 13.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        if (lit) Box(Modifier.align(Alignment.TopEnd).padding(5.dp).size(6.dp).clip(CircleShape).background(Color(0xFFFF6A3D)))
    }
}

// ---------------------------------------------------------------- VHS

@Composable
private fun VhsTheme(c: NpCtx) {
    val mono = FontFamily.Monospace
    val osd = TextStyle(color = Color.White, fontFamily = mono, fontWeight = FontWeight.Bold, shadow = Shadow(Color.Black, Offset(3f, 3f), 0f))
    val playing = PlayerUi.isPlaying
    val time = rememberInfiniteTransition(label = "vhs")
    val band by time.animateFloat(-0.2f, 1.2f, infiniteRepeatable(tween(5200, easing = LinearEasing)), label = "band")
    val blink by time.animateFloat(0f, 1f, infiniteRepeatable(tween(1000, easing = LinearEasing)), label = "blink")
    val jitter by time.animateFloat(-1f, 1f, infiniteRepeatable(tween(90, easing = LinearEasing), RepeatMode.Reverse), label = "jit")
    val scrubbing = c.scrubMs != null
    val seed = remember { Random(42) }

    Box(Modifier.fillMaxSize().background(Color(0xFF050608))) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 14.dp)) {
            ThemeTopBar(c, Color(0xFFCFD6FF), title = "VCR", font = mono)
            // The TV picture.
            BoxWithConstraints(
                Modifier.fillMaxWidth().aspectRatio(4f / 3f).clip(RoundedCornerShape(18.dp)).background(Color(0xFF0012A8)),
            ) {
                val shake = if (!playing) jitter * 2f else 0f
                Box(Modifier.fillMaxSize().graphicsLayer { translationY = shake }) {
                    // A little colour bleed: red and cyan copies nudged sideways under the picture.
                    Art(c.t.art, Modifier.fillMaxSize().graphicsLayer { translationX = -5f; alpha = 0.55f }, corner = 0.dp, size = 800, track = c.t)
                    Box(Modifier.fillMaxSize().background(Color(0x33FF0000)))
                    Art(c.t.art, Modifier.fillMaxSize().graphicsLayer { translationX = 4f; alpha = 0.85f }, corner = 0.dp, size = 800, track = c.t)
                    Box(Modifier.fillMaxSize().background(Color(0x1400FFFF)))
                }
                Canvas(Modifier.fillMaxSize()) {
                    // Scanlines.
                    var y = 0f
                    while (y < size.height) { drawRect(Color.Black.copy(alpha = 0.28f), Offset(0f, y), Size(size.width, 1.6f)); y += 4f }
                    // Tracking noise rolling down the picture (thicker while you scrub).
                    val bh = if (scrubbing) size.height * 0.22f else size.height * 0.06f
                    val by = size.height * (if (scrubbing) (band * 3f) % 1f else band)
                    repeat(if (scrubbing) 260 else 90) {
                        val x = seed.nextFloat() * size.width
                        val yy = by + seed.nextFloat() * bh
                        drawRect(Color.White.copy(alpha = 0.25f + 0.5f * seed.nextFloat()), Offset(x, yy), Size(4f + seed.nextFloat() * 30f, 1.5f))
                    }
                    drawRect(Brush.radialGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f)), center, size.maxDimension * 0.7f))
                }
                // On-screen display.
                val mode = when {
                    scrubbing && (c.scrubMs ?: 0) < c.pos -> "◀◀ REW"
                    scrubbing -> "▶▶ FF"
                    playing -> "PLAY ▶"
                    else -> "PAUSE ❚❚"
                }
                Text(mode, style = osd.copy(fontSize = 22.sp), modifier = Modifier.padding(14.dp).graphicsLayer { alpha = if (!playing && blink > 0.5f) 0f else 1f })
                Text("SP", style = osd.copy(fontSize = 20.sp), modifier = Modifier.align(Alignment.TopEnd).padding(14.dp))
                val ms = c.scrubMs ?: c.pos
                Text(
                    "%d:%02d:%02d".format(ms / 3_600_000, (ms / 60_000) % 60, (ms / 1000) % 60),
                    style = osd.copy(fontSize = 18.sp), modifier = Modifier.align(Alignment.BottomStart).padding(14.dp),
                )
                // Lyrics as closed captions.
                val (line, _) = currentLyric(c.lyrics, c.scrubMs)
                if (line != null && line != "♪") {
                    Text(
                        line.uppercase(), color = Color.White, fontFamily = mono, fontSize = 13.sp, textAlign = TextAlign.Center,
                        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 40.dp, start = 18.dp, end = 18.dp)
                            .background(Color.Black.copy(alpha = 0.85f)).padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            Text("▶ " + c.t.title.uppercase(), style = osd.copy(fontSize = 18.sp, color = Color(0xFF9DFF9D)), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(c.t.artist.uppercase(), style = osd.copy(fontSize = 14.sp, color = Color(0xFFCFD6FF), fontWeight = FontWeight.Normal), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.weight(1f))
            // Tape counter.
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("COUNTER", color = Color(0xFF7D86B8), fontFamily = mono, fontSize = 11.sp)
                Spacer(Modifier.width(8.dp))
                Text(
                    "%04d".format(((c.scrubMs ?: c.pos) / 1000) % 10000), color = Color(0xFFFF5A3D), fontFamily = mono, fontSize = 20.sp,
                    fontWeight = FontWeight.Bold, modifier = Modifier.background(Color(0xFF1A0A06)).padding(horizontal = 6.dp),
                )
            }
            ThemeProgress(c, Color(0xFFCFD6FF), Color(0xFF22263A), Color(0xFF7D86B8), thick = 3.dp, font = mono, square = true, showTimes = false)
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                VcrButton("◀◀ REW", Modifier.weight(1f)) { PlayerUi.previous() }
                VcrButton(if (playing) "❚❚ PAUSE" else "▶ PLAY", Modifier.weight(1.2f), lit = playing) { PlayerUi.toggle() }
                VcrButton("FF ▶▶", Modifier.weight(1f)) { PlayerUi.next() }
                VcrButton("⏏", Modifier.weight(0.6f)) { c.onClose() }
            }
            ThemeActions(c, Color(0xFF8E97C8), Color(0xFF9DFF9D))
        }
    }
}

@Composable
private fun VcrButton(label: String, modifier: Modifier, lit: Boolean = false, onClick: () -> Unit) {
    Box(
        modifier.height(46.dp).clip(RoundedCornerShape(3.dp))
            .background(Brush.verticalGradient(listOf(Color(0xFF3A3D48), Color(0xFF1B1D24))))
            .border(1.dp, Color(0xFF555A6A), RoundedCornerShape(3.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (lit) Color(0xFF9DFF9D) else Color(0xFFD8DCEB), fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 13.sp)
    }
}

// ---------------------------------------------------------------- Cassette

@Composable
private fun CassetteTheme(c: NpCtx) {
    val playing = PlayerUi.isPlaying
    val stripe = if (c.tint.alpha < 0.9f) Color(0xFFE85D3F) else c.tint
    // Tape moves at a steady speed, so the reel with less tape on it turns faster.
    val p = c.progress
    val leftR = 0.36f + 0.5f * (1 - p)
    val rightR = 0.36f + 0.5f * p
    val leftSpin = rememberSpin(180f / leftR, playing)
    val rightSpin = rememberSpin(180f / rightR, playing)
    val ink = Color(0xFF233A7A)

    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF39454F), Color(0xFF1D2329))))) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 16.dp)) {
            ThemeTopBar(c, Color(0xFFE8E2D4))
            Spacer(Modifier.height(10.dp))
            BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(1.58f)) {
                val w = maxWidth
                // Shell.
                Canvas(Modifier.fillMaxSize().shadow(12.dp, RoundedCornerShape(16.dp))) {
                    drawRoundRect(Brush.verticalGradient(listOf(Color(0xFF3B3B3E), Color(0xFF232325))), cornerRadius = CornerRadius(36f))
                    val sr = size.width * 0.018f
                    listOf(Offset(0.04f, 0.06f), Offset(0.96f, 0.06f), Offset(0.04f, 0.94f), Offset(0.96f, 0.94f), Offset(0.5f, 0.93f)).forEach { o ->
                        val ctr = Offset(size.width * o.x, size.height * o.y)
                        drawCircle(Color(0xFF8D8D92), sr, ctr)
                        drawLine(Color(0xFF3A3A3D), ctr - Offset(sr * 0.7f, 0f), ctr + Offset(sr * 0.7f, 0f), 2f)
                        drawLine(Color(0xFF3A3A3D), ctr - Offset(0f, sr * 0.7f), ctr + Offset(0f, sr * 0.7f), 2f)
                    }
                    // Bottom trapezoid with the tape holes.
                    val tz = Path().apply {
                        moveTo(size.width * 0.2f, size.height); lineTo(size.width * 0.26f, size.height * 0.8f)
                        lineTo(size.width * 0.74f, size.height * 0.8f); lineTo(size.width * 0.8f, size.height); close()
                    }
                    drawPath(tz, Color(0xFF2C2C2F))
                    listOf(0.33f, 0.45f, 0.55f, 0.67f).forEach { x -> drawCircle(Color(0xFF111112), size.width * 0.017f, Offset(size.width * x, size.height * 0.9f)) }
                }
                // Label.
                Column(
                    Modifier.padding(start = w * 0.07f, end = w * 0.07f, top = w * 0.05f).fillMaxWidth().height(w * 0.45f)
                        .clip(RoundedCornerShape(8.dp)).background(Color(0xFFF4EBD3)),
                ) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("A", color = Color(0xFFF4EBD3), fontWeight = FontWeight.Black, fontSize = 15.sp, modifier = Modifier.background(Color(0xFF2B2B2B)).padding(horizontal = 5.dp))
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(c.t.title, color = ink, fontFamily = FontFamily.Cursive, fontWeight = FontWeight.Bold, fontSize = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Box(Modifier.fillMaxWidth().height(1.dp).background(ink.copy(alpha = 0.25f)))
                            Text(c.t.artist, color = ink.copy(alpha = 0.85f), fontFamily = FontFamily.Cursive, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Art(c.t.art, Modifier.size(w * 0.11f), corner = 3.dp, size = 200, track = c.t)
                    }
                    Box(Modifier.fillMaxWidth().height(5.dp).background(stripe))
                    Spacer(Modifier.height(3.dp))
                    Box(Modifier.fillMaxWidth().height(5.dp).background(lerp(stripe, Color(0xFFFFC145), 0.5f)))
                }
                // Window with the reels.
                Box(
                    Modifier.align(Alignment.TopCenter).padding(top = w * 0.255f).size(w * 0.56f, w * 0.2f)
                        .clip(RoundedCornerShape(50)).background(Color(0xFF151517).copy(alpha = 0.92f)),
                ) {
                    Canvas(Modifier.fillMaxSize()) {
                        val hubR = size.height * 0.2f
                        val maxR = size.height * 0.62f
                        val lc = Offset(size.width * 0.24f, size.height / 2)
                        val rc = Offset(size.width * 0.76f, size.height / 2)
                        drawCircle(Color(0xFF4A3426), maxR * leftR, lc)
                        drawCircle(Color(0xFF4A3426), maxR * rightR, rc)
                        drawLine(Color(0xFF4A3426), lc + Offset(0f, maxR * leftR), rc + Offset(0f, maxR * rightR), 3f)
                        reel(lc, hubR, leftSpin.floatValue)
                        reel(rc, hubR, rightSpin.floatValue)
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
            Text(c.t.title, color = Color(0xFFF1EDE3), fontWeight = FontWeight.Bold, fontSize = 21.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(c.t.artist + " — " + c.t.album, color = Color(0xFFB9B4A8), fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.weight(1f))
            ThemeProgress(c, stripe, Color(0xFF4A535C), Color(0xFFB9B4A8), thick = 4.dp)
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TapeKey(Icons.Rounded.FastRewind, "Rewind", Modifier.weight(1f), down = false) { PlayerUi.previous() }
                TapeKey(Icons.Rounded.PlayArrow, "Play", Modifier.weight(1f), down = playing) { if (!playing) PlayerUi.toggle() }
                TapeKey(Icons.Rounded.FastForward, "Fast forward", Modifier.weight(1f), down = false) { PlayerUi.next() }
                TapeKey(Icons.Rounded.Stop, "Stop", Modifier.weight(1f), down = false) { if (playing) PlayerUi.toggle() }
            }
            ThemeActions(c, Color(0xFFC9C4B8), Color(0xFFFFC145))
        }
    }
}

private fun DrawScope.reel(ctr: Offset, r: Float, angle: Float) {
    drawCircle(Color(0xFFEDEDED), r, ctr)
    rotate(angle, ctr) {
        for (k in 0 until 6) {
            val a = k * 60f * PI.toFloat() / 180f
            drawLine(Color(0xFF5A5A5E), ctr + Offset(cos(a), sin(a)) * r * 0.35f, ctr + Offset(cos(a), sin(a)) * r * 0.95f, strokeWidth = r * 0.22f)
        }
    }
    drawCircle(Color(0xFF2A2A2C), r * 0.32f, ctr)
}

@Composable
private fun TapeKey(icon: ImageVector, label: String, modifier: Modifier, down: Boolean, onClick: () -> Unit) {
    val drop by animateFloatAsState(if (down) 5f else 0f, tween(120), label = "key")
    Box(modifier.height(60.dp)) {
        Box(Modifier.fillMaxSize().padding(top = 6.dp).clip(RoundedCornerShape(4.dp)).background(Color(0xFF15181B)))
        Box(
            Modifier.fillMaxWidth().height(54.dp).offset(y = drop.dp).clip(RoundedCornerShape(4.dp))
                .background(Brush.verticalGradient(if (down) listOf(Color(0xFFA9AEB4), Color(0xFF8C9197)) else listOf(Color(0xFFE6E9EC), Color(0xFFB9BEC4))))
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, label, tint = Color(0xFF26292D), modifier = Modifier.size(28.dp)) }
    }
}

// ---------------------------------------------------------------- Neon

@Composable
private fun NeonTheme(c: NpCtx) {
    val pink = Color(0xFFFF2BD6)
    val cyan = Color(0xFF22F2FF)
    val playing = PlayerUi.isPlaying
    val t = rememberInfiniteTransition(label = "neon")
    val scroll by t.animateFloat(0f, 1f, infiniteRepeatable(tween(1600, easing = LinearEasing)), label = "grid")
    val pulse by t.animateFloat(0.55f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "pulse")
    val glow = if (playing) pulse else 0.5f
    val neonText = TextStyle(color = Color.White, shadow = Shadow(pink, Offset.Zero, 28f))

    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF0A0220), Color(0xFF240A45), Color(0xFF4B1263), Color(0xFF0A0220))))) {
        Canvas(Modifier.fillMaxSize()) {
            val horizon = size.height * 0.56f
            // Striped sun.
            val sunR = size.width * 0.36f
            val sc = Offset(size.width / 2, horizon - sunR * 0.15f)
            drawCircle(Brush.verticalGradient(listOf(Color(0xFFFFE45C), Color(0xFFFF6A3D), Color(0xFFFF2BD6)), sc.y - sunR, sc.y + sunR), sunR, sc)
            var k = 0
            var y = sc.y + sunR * 0.1f
            while (y < sc.y + sunR) {
                val h = 3f + k * 2.2f
                drawRect(Color(0xFF3A0E58), Offset(0f, y), Size(size.width, h))
                y += h + 14f - k; k++
                if (k > 10) break
            }
            drawRect(Color(0xFF0A0220), Offset(0f, horizon), Size(size.width, size.height - horizon))
            // Grid floor rushing toward you.
            val vp = Offset(size.width / 2, horizon)
            for (i in -12..12) {
                val x = size.width / 2 + i * size.width * 0.16f
                drawLine(pink.copy(alpha = 0.25f), vp, Offset(x * 3 - size.width, size.height), 6f)
                drawLine(pink.copy(alpha = 0.8f), vp, Offset(x * 3 - size.width, size.height), 1.6f)
            }
            for (i in 0 until 14) {
                val z = (i + scroll) / 14f
                val yy = horizon + (size.height - horizon) * z * z
                drawLine(pink.copy(alpha = 0.25f * z), Offset(0f, yy), Offset(size.width, yy), 6f)
                drawLine(pink.copy(alpha = 0.9f * z), Offset(0f, yy), Offset(size.width, yy), 1.6f)
            }
            drawLine(cyan.copy(alpha = 0.6f), Offset(0f, horizon), Offset(size.width, horizon), 2f)
        }
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            ThemeTopBar(c, cyan)
            Spacer(Modifier.weight(0.3f))
            Box(Modifier.fillMaxWidth(0.8f).aspectRatio(1f), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    for (i in 4 downTo 1) {
                        drawRoundRect(cyan.copy(alpha = 0.12f * glow), Offset(-i * 6f, -i * 6f), Size(size.width + i * 12f, size.height + i * 12f), CornerRadius(30f + i * 6f), style = Stroke(10f))
                    }
                    drawRoundRect(cyan.copy(alpha = glow), cornerRadius = CornerRadius(30f), style = Stroke(5f))
                }
                Art(c.t.art, Modifier.fillMaxSize().padding(6.dp), corner = 10.dp, size = 900, track = c.t)
            }
            Spacer(Modifier.weight(0.3f))
            Text(c.t.title, style = neonText.copy(fontSize = 24.sp, fontWeight = FontWeight.Black), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(c.t.artist, style = TextStyle(color = cyan, fontSize = 16.sp, shadow = Shadow(cyan, Offset.Zero, 16f)), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(10.dp))
            ThemeProgress(c, pink, Color.White.copy(alpha = 0.15f), cyan.copy(alpha = 0.8f), thick = 4.dp)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                NeonButton(Icons.Rounded.SkipPrevious, "Previous", cyan, 56.dp) { PlayerUi.previous() }
                NeonButton(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Play/pause", pink, 78.dp, glow) { PlayerUi.toggle() }
                NeonButton(Icons.Rounded.SkipNext, "Next", cyan, 56.dp) { PlayerUi.next() }
            }
            ThemeActions(c, cyan.copy(alpha = 0.75f), pink, Modifier.padding(top = 4.dp, bottom = 4.dp))
        }
    }
}

@Composable
private fun NeonButton(icon: ImageVector, label: String, color: Color, size: Dp, glow: Float = 0.7f, onClick: () -> Unit) {
    Box(Modifier.size(size).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val r = this.size.minDimension / 2 - 6f
            drawCircle(color.copy(alpha = 0.18f * glow), r + 4f, style = Stroke(12f))
            drawCircle(color.copy(alpha = glow), r, style = Stroke(3f))
        }
        Icon(icon, label, tint = color, modifier = Modifier.size(size * 0.5f))
    }
}

// ---------------------------------------------------------------- previews for Settings

/** A small picture of a theme for the Settings picker. */
@Composable
fun ThemePreview(id: String, modifier: Modifier) {
    Canvas(modifier) {
        val w = size.width; val h = size.height
        when (id) {
            "glass" -> {
                drawRect(Color(0xFF2A1840))
                drawCircle(Color(0xFFB66CF0).copy(alpha = 0.7f), w * 0.6f, Offset(w * 0.2f, h * 0.2f))
                drawCircle(Color(0xFF3D7BFF).copy(alpha = 0.5f), w * 0.6f, Offset(w * 0.9f, h * 0.8f))
                drawRoundRect(Color.White.copy(alpha = 0.85f), Offset(w * 0.15f, h * 0.14f), Size(w * 0.7f, w * 0.7f), CornerRadius(10f))
                drawRoundRect(Color.White, Offset(w * 0.15f, h * 0.78f), Size(w * 0.7f, 5f), CornerRadius(4f))
            }
            "wheel" -> {
                drawRect(Color(0xFFEDEDEB))
                drawRoundRect(Color(0xFFD7E0E8), Offset(w * 0.12f, h * 0.08f), Size(w * 0.76f, h * 0.36f), CornerRadius(8f))
                drawCircle(Color.White, w * 0.32f, Offset(w / 2, h * 0.7f))
                drawCircle(Color(0xFFC9C9C7), w * 0.32f, Offset(w / 2, h * 0.7f), style = Stroke(2f))
                drawCircle(Color(0xFFE6E6E4), w * 0.11f, Offset(w / 2, h * 0.7f))
            }
            "turntable" -> {
                drawRect(Color(0xFF5A3A22))
                drawCircle(Color(0xFF0B0B0C), w * 0.38f, Offset(w * 0.47f, h * 0.42f))
                drawCircle(Color(0xFFE85D3F), w * 0.13f, Offset(w * 0.47f, h * 0.42f))
                drawLine(Color(0xFFDDDDDD), Offset(w * 0.88f, h * 0.12f), Offset(w * 0.62f, h * 0.5f), 5f, cap = StrokeCap.Round)
            }
            "vhs" -> {
                drawRect(Color(0xFF0012A8))
                var y = 0f
                while (y < h) { drawRect(Color.Black.copy(alpha = 0.3f), Offset(0f, y), Size(w, 1.5f)); y += 4f }
                drawRect(Color.White, Offset(w * 0.1f, h * 0.1f), Size(w * 0.3f, 6f))
                drawRect(Color.White.copy(alpha = 0.7f), Offset(0f, h * 0.6f), Size(w, 3f))
            }
            "cassette" -> {
                drawRect(Color(0xFF39454F))
                drawRoundRect(Color(0xFF2B2B2E), Offset(w * 0.06f, h * 0.3f), Size(w * 0.88f, h * 0.4f), CornerRadius(10f))
                drawRoundRect(Color(0xFFF4EBD3), Offset(w * 0.12f, h * 0.33f), Size(w * 0.76f, h * 0.2f), CornerRadius(4f))
                drawCircle(Color.White, w * 0.08f, Offset(w * 0.33f, h * 0.6f))
                drawCircle(Color.White, w * 0.08f, Offset(w * 0.67f, h * 0.6f))
            }
            "neon" -> {
                drawRect(Brush.verticalGradient(listOf(Color(0xFF0A0220), Color(0xFF4B1263))))
                drawCircle(Brush.verticalGradient(listOf(Color(0xFFFFE45C), Color(0xFFFF2BD6))), w * 0.25f, Offset(w / 2, h * 0.5f))
                drawRect(Color(0xFF0A0220), Offset(0f, h * 0.56f), Size(w, h))
                for (i in 0 until 5) drawLine(Color(0xFFFF2BD6), Offset(0f, h * (0.6f + i * 0.09f)), Offset(w, h * (0.6f + i * 0.09f)), 2f)
            }
            else -> {
                drawRect(Brush.verticalGradient(listOf(lerp(DarkColors.bg, JW.accent, 0.45f), DarkColors.bg)))
                drawRoundRect(JW.accent.copy(alpha = 0.8f), Offset(w * 0.15f, h * 0.12f), Size(w * 0.7f, w * 0.7f), CornerRadius(12f))
                for (i in 0 until 14) {
                    val bh = h * (0.03f + 0.06f * abs(sin(i * 1.3f)))
                    drawRect(Color.White.copy(alpha = 0.8f), Offset(w * 0.12f + i * w * 0.055f, h * 0.82f - bh), Size(w * 0.03f, bh))
                }
            }
        }
    }
}
