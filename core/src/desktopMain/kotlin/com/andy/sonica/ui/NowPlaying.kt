package com.andy.sonica.ui

import androidx.compose.foundation.layout.wrapContentWidth

import androidx.compose.ui.draw.drawBehind

import androidx.compose.foundation.interaction.collectIsHoveredAsState

import androidx.compose.ui.draw.drawWithCache

import androidx.compose.foundation.layout.fillMaxHeight

import androidx.compose.material3.FilterChipDefaults

import androidx.compose.material3.FilterChip

import androidx.compose.ui.graphics.luminance

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.layout.offset
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.ThumbDownOffAlt
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.AllInclusive
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Button
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.MicOff
import com.andy.sonica.Karaoke
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.RoundedCornerShape
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.zIndex
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import com.andy.sonica.Library
import com.andy.sonica.LyricLine
import com.andy.sonica.Lyrics
import com.andy.sonica.PlayerUi
import com.andy.sonica.Settings
import com.andy.sonica.SleepTimer
import com.andy.sonica.Source
import com.andy.sonica.Track
import com.andy.sonica.Viz
import com.andy.sonica.Waveforms
import com.andy.sonica.formatTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * The song's waveform as the seek bar, exactly as in the player (ripple, beat pulse, the old and new songs'
 * waveforms sliding during a blend, the times underneath). The full player and the desktop's player bar both use
 * this one, so they always look the same.
 */
@Composable
internal fun SongWaveform(pos: Long, dur: Long, wave: FloatArray?, live: Boolean = Settings.visualizer, height: androidx.compose.ui.unit.Dp = 56.dp, times: Boolean = true, onScrub: (Long?) -> Unit) {
    // During an Automix blend the waveform morphs from the old song's shape into the new one's.
    val blend = com.andy.sonica.Automix.now
    val fromWave by androidx.compose.runtime.produceState<FloatArray?>(null, blend?.fromKey) {
        value = blend?.fromKey?.let { com.andy.sonica.Library.get(it) }?.let { runCatching { Waveforms.load(it) }.getOrNull() }
    }
    val morph by androidx.compose.runtime.produceState(1f, blend) {
        val b = blend
        if (b == null) { value = 1f; return@produceState }
        while (true) {
            val p = ((android.os.SystemClock.elapsedRealtime() - b.startedAt).toFloat() / b.ms.coerceAtLeast(1)).coerceIn(0f, 1f)
            value = p
            if (p >= 1f) break
            frameSlot()
        }
    }
    // The waveform is always there: a flat one in the same style until the song's own is ready.
    SeekBar(
        pos, dur, wave ?: FlatWave.takeIf { Settings.waveform }, fromWave.takeIf { blend != null }, morph,
        blend?.let { if (it.beatMatched) "Automix • " + com.andy.sonica.Automix.styleName(it.style) else "Crossfade" },
        live = live, height = height, times = times, onScrub = onScrub,
    )
}

/** A waveform in the seek bar's style, flat, while a song's own is still being measured. */
internal val FlatWave = FloatArray(com.andy.sonica.Waveform.BARS) { 0.32f }

/** Pulls a color out of the cover art for the background, like Poweramp does. */
@Composable
fun rememberArtColor(art: String?): Color = rememberArtColors(art).first

/**
 * Two colors from the cover: its vivid one (what the background is tinted with) and a second, clearly different
 * one when it has one (otherwise the first again). Worked out once per cover and remembered (ArtColors).
 */
@Composable
fun rememberArtColors(art: String?): Pair<Color, Color> {
    val p = artPaletteOf(art)
    val a = animateColorAsState(p[0], tween(SONG_FADE_MS), label = "artColor").value
    val b = animateColorAsState(p.getOrElse(1) { p[0] }, tween(SONG_FADE_MS), label = "artColor2").value
    return a to b
}

/** A cover's colors as they are now (worked out in the background the first time; until then, the accent). */
@Composable
private fun artPaletteOf(art: String?): List<Color> {
    val fallback = listOf(JW.accent.copy(alpha = 0.5f))
    var colors by remember { mutableStateOf(fallback) }
    LaunchedEffect(art, Settings.dynamicColors) {
        if (art == null || !Settings.dynamicColors) {
            colors = fallback
            return@LaunchedEffect
        }
        // The size the library shows covers at, so it's usually downloaded already.
        val model = Library.artModel(art, 300) ?: return@LaunchedEffect
        val found = withContext(Dispatchers.IO) { com.andy.sonica.ArtColors.colors(model.toString()) } ?: return@LaunchedEffect
        colors = pickPalette(Color(found.first), found.second.map { Color(it) })
    }
    return colors
}

/** Hue (0–360) and saturation (0–1) of a color. */
private fun hueSat(c: Color): Pair<Float, Float> {
    val max = maxOf(c.red, c.green, c.blue)
    val min = minOf(c.red, c.green, c.blue)
    val d = max - min
    if (d <= 0f) return 0f to 0f
    val h = when (max) {
        c.red -> 60f * (((c.green - c.blue) / d) % 6f)
        c.green -> 60f * ((c.blue - c.red) / d + 2f)
        else -> 60f * ((c.red - c.green) / d + 4f)
    }
    return ((h + 360f) % 360f) to (if (max == 0f) 0f else d / max)
}

/** How far apart two colors are round the color wheel, in degrees. */
private fun hueGap(a: Color, b: Color): Float {
    val d = abs(hueSat(a).first - hueSat(b).first) % 360f
    return if (d > 180f) 360f - d else d
}

/** Of a cover's colors, a second one to go with [first]: a clearly different hue that isn't grey, if it has one. */
private fun secondColor(first: Color, others: List<Color>): Color =
    others.firstOrNull { hueGap(it, first) >= 35f && hueSat(it).second > 0.25f } ?: first

/**
 * Up to three of a cover's colors for gradients: [first], then ones clearly different from it and from each other
 * (not grey), in the order that sweeps most smoothly round the color wheel (blue, green, yellow…).
 */
internal fun pickPalette(first: Color, others: List<Color>): List<Color> {
    val picked = mutableListOf<Color>()
    for (c in others) {
        if (picked.size == 2) break
        if (hueSat(c).second < 0.22f) continue
        if (hueGap(c, first) < 28f || picked.any { hueGap(it, c) < 28f }) continue
        picked += c
    }
    val ordered = if (picked.size == 2 &&
        hueGap(first, picked[1]) + hueGap(picked[1], picked[0]) < hueGap(first, picked[0]) + hueGap(picked[0], picked[1])) picked.reversed() else picked
    return listOf(first) + ordered
}

/**
 * The song's colors for the waveform, the cover's ring and the play button: lifted when dark so they show on the
 * dark player, and never all alike (then the main one's neighbours round the color wheel join it).
 */
internal fun wavePalette(p: List<Color>): List<Color> {
    fun lift(x: Color): Color {
        val o = x.copy(alpha = 1f)
        return if (o.luminance() < 0.25f) lerp(o, Color.White, 0.45f) else o
    }
    val l = p.map { lift(it) }.ifEmpty { listOf(JW.accent) }
    val a = l.first()
    val distinct = l.filterIndexed { i, c -> i == 0 || l.take(i).all { hueGap(it, c) >= 20f || abs(it.luminance() - c.luminance()) >= 0.15f } }
    return when {
        distinct.size >= 2 -> distinct
        else -> listOf(a, lerp(shiftHue(a, 30f), Color.White, 0.12f), lerp(shiftHue(a, 60f), Color.White, 0.25f))
    }
}

/** A color part way along [stops] (0 = the first, 1 = the last). */
internal fun along(stops: List<Color>, f: Float): Color {
    if (stops.size == 1) return stops[0]
    val x = f.coerceIn(0f, 1f) * (stops.size - 1)
    val i = x.toInt().coerceAtMost(stops.size - 2)
    return lerp(stops[i], stops[i + 1], x - i)
}

/** [stops] there and back, for things that go all the way round (a ring). */
internal fun loopOf(stops: List<Color>): List<Color> = if (stops.size == 1) listOf(stops[0], stops[0]) else stops + stops.dropLast(1).reversed()

/**
 * The song's three colors (SongGradient: a sweep through its cover's colors, bright for the dark player) for the
 * waveform, the cover's ring, the play button and the lyrics, gliding over when the song changes. The accent's
 * shades when colors from covers are off, or until the cover's are worked out.
 */
@Composable
fun rememberSongPalette(art: String?): List<Color> {
    var found by remember { mutableStateOf<List<Color>?>(null) }
    LaunchedEffect(art, Settings.dynamicColors) {
        if (art == null || !Settings.dynamicColors) {
            found = null
            return@LaunchedEffect
        }
        // The size the library shows covers at, so it's usually downloaded already.
        val model = Library.artModel(art, 300) ?: return@LaunchedEffect
        val song = withContext(Dispatchers.IO) { com.andy.sonica.ArtColors.song(model.toString()) } ?: return@LaunchedEffect
        found = song.map { Color(it) }
    }
    val p = found ?: wavePalette(listOf(JW.accent))
    val a = animateColorAsState(p[0], tween(SONG_FADE_MS), label = "song0").value
    val b = animateColorAsState(p.getOrElse(1) { p[0] }, tween(SONG_FADE_MS), label = "song1").value
    val c = animateColorAsState(p.getOrElse(2) { p.last() }, tween(SONG_FADE_MS), label = "song2").value
    return listOf(a, b, c)
}

/** [c] moved [deg] degrees round the color wheel (same strength and brightness). */
private fun shiftHue(c: Color, deg: Float): Color {
    val (h, s) = hueSat(c)
    val v = maxOf(c.red, c.green, c.blue)
    val hh = ((h + deg) % 360f + 360f) % 360f / 60f
    val f = hh - kotlin.math.floor(hh)
    val p = v * (1 - s)
    val q = v * (1 - s * f)
    val t = v * (1 - s * (1 - f))
    val (r, g, b) = when (hh.toInt() % 6) {
        0 -> Triple(v, t, p); 1 -> Triple(q, v, p); 2 -> Triple(p, v, t)
        3 -> Triple(p, q, v); 4 -> Triple(t, p, v); else -> Triple(v, p, q)
    }
    return Color(r, g, b)
}

/**
 * Finamp's look: the cover art, heavily blurred, fills the background behind the player, with a dark fade
 * on top so the controls stay easy to read. Follows the "colors from cover art" setting.
 */
@Composable
internal fun androidx.compose.foundation.layout.BoxScope.BlurredArt(t: Track) {
    if (!Settings.dynamicColors) return
    val model = Library.artModel(t.art ?: com.andy.sonica.ArtLookup.urlFor(t), 300) ?: return
    // Blurred once, small, and drawn stretched: the same look as blurring live, at a fraction of the cost (live
    // blurring redrew the whole window's blur on every frame of the spinning disc).
    val blurred by androidx.compose.runtime.produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, model) {
        value = withContext(Dispatchers.IO) { com.andy.sonica.ArtColors.blurred(model.toString()) }
    }
    val img = blurred
    androidx.compose.animation.Crossfade(img, Modifier.matchParentSize(), androidx.compose.animation.core.tween(SONG_FADE_MS + 150), label = "blur") { b ->
        if (b != null) androidx.compose.foundation.layout.Spacer(Modifier.fillMaxSize().drawWithCache {
            // Stretched to this size once (not on every frame), then copied 1:1.
            val w = size.width.toInt().coerceAtLeast(1)
            val h = size.height.toInt().coerceAtLeast(1)
            val scaled = androidx.compose.ui.graphics.ImageBitmap(w, h)
            val k = maxOf(w.toFloat() / b.width, h.toFloat() / b.height)
            val sw = (b.width * k).toInt(); val sh = (b.height * k).toInt()
            androidx.compose.ui.graphics.drawscope.CanvasDrawScope().draw(this, layoutDirection, androidx.compose.ui.graphics.Canvas(scaled), size) {
                drawImage(b, dstOffset = androidx.compose.ui.unit.IntOffset((w - sw) / 2, (h - sh) / 2), dstSize = androidx.compose.ui.unit.IntSize(sw, sh),
                    filterQuality = androidx.compose.ui.graphics.FilterQuality.Low)
            }
            onDrawBehind { drawImage(scaled, alpha = 0.75f) }
        })
    }
    Box(
        Modifier.matchParentSize().background(
            Brush.verticalGradient(
                0f to JW.bg.copy(alpha = 0.25f),
                0.45f to JW.bg.copy(alpha = 0.45f),
                1f to JW.bg.copy(alpha = 0.88f),
            ),
        ),
    )
}

@Composable
fun MiniPlayer(onOpen: () -> Unit) {
    val t = PlayerUi.current ?: return
    // Tinted with the cover's color, like Finamp's mini player.
    val tint = rememberArtColor(t.art ?: com.andy.sonica.ArtLookup.urlFor(t))
    var progress by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(t.key) {
        while (true) {
            val d = PlayerUi.duration()
            progress = if (d > 0) (PlayerUi.position().toFloat() / d).coerceIn(0f, 1f) else 0f
            frameSlot(500)
        }
    }
    var drag by remember { mutableFloatStateOf(0f) }
    Column(
        Modifier.fillMaxWidth().background(JW.surface)
            .background(Brush.horizontalGradient(listOf(lerp(JW.surface, tint, 0.42f), lerp(JW.surface, tint, 0.14f))))
            .clickable(onClick = onOpen)
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        if (drag < -120) PlayerUi.next() else if (drag > 120) PlayerUi.previous()
                        drag = 0f
                    },
                    onHorizontalDrag = { _, amount -> drag += amount },
                )
            }
            .pointerInput(Unit) {
                var dy = 0f
                detectVerticalDragGestures(onDragEnd = { if (dy < -60) onOpen(); dy = 0f }, onVerticalDrag = { _, a -> dy += a })
            },
    ) {
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier.fillMaxWidth().height(2.dp),
            color = JW.accent,
            trackColor = Color.Transparent,
        )
        Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            // The song playing as a small spinning record (or its cover), like the big one in the player.
            // Where every frame is drawn whole (the web version, a PC without a graphics card) it turns 20 times a second:
            // it's under every screen while music plays.
            CoverArt(t, PlayerUi.isPlaying, Modifier.size(46.dp), corner = 6.dp, artSize = 300, speed = PlayerUi.speed, fps = if (DesktopUi.software) 20 else 0)
            Spacer(Modifier.width(10.dp))
            androidx.compose.animation.Crossfade(t, Modifier.weight(1f), tween(SONG_FADE_MS), label = "mini song") { s ->
                Column {
                    Text(s.title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(s.artist, color = JW.dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            IconButton(onClick = PlayerUi::toggle) {
                if (PlayerUi.buffering && !PlayerUi.isPlaying) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                else Icon(if (PlayerUi.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Play/pause", modifier = Modifier.size(30.dp))
            }
            IconButton(onClick = PlayerUi::next) { Icon(Icons.Rounded.SkipNext, "Next", modifier = Modifier.size(28.dp)) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun NowPlayingScreen(onClose: () -> Unit) {
    val nav = LocalNav.current
    val t = PlayerUi.current
    val artColors = rememberArtColors(t?.art ?: t?.let { com.andy.sonica.ArtLookup.urlFor(it) })
    val tint = artColors.first
    // The song's own colors (from its cover) for the waveform, the cover's ring, the play button, the time while
    // dragging and the lyrics.
    val songPalette = rememberSongPalette(t?.art ?: t?.let { com.andy.sonica.ArtLookup.urlFor(it) })
    val songColors = songPalette.first() to songPalette.last()
    // The page's own colour (from the cover) for the cover border and the play button, lifted on dark covers.
    val vizColor = remember(tint) {
        val c = tint.copy(alpha = 1f)
        if (c.luminance() < 0.25f) lerp(c, Color.White, 0.45f) else c
    }
    var showLyrics by remember { mutableStateOf(Settings.lyricsOpen) }
    // One reading of the music for the waveform, the cover's border and the play button.
    LiveVizDriver((Settings.visualizer || Settings.vizPulse || Settings.artViz) && !com.andy.sonica.Engine.casting)
    // Whatever's in memory already (the songs around this one are got ready in advance: Upcoming) shows at once.
    var lyricLines by remember(t?.key) { mutableStateOf(t?.let { Lyrics.cached(it.key) }) }
    LaunchedEffect(t?.key, Lyrics.updated) { if (t != null) lyricLines = Lyrics.load(t) }
    var wave by remember(t?.key) { mutableStateOf(t?.takeIf { Settings.waveform }?.let { Waveforms.cached(it.key) }) }
    LaunchedEffect(t?.key, Settings.waveform) { wave = if (t != null && Settings.waveform) Waveforms.load(t) else null }
    var sheet by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(DesktopNp.openSheet) { DesktopNp.openSheet?.let { sheet = it; DesktopNp.openSheet = null } }
    var menu by remember { mutableStateOf(false) }
    /** The share sheet (pick a look, then share it) is open. */
    var sharing by remember { mutableStateOf(false) }
    LaunchedEffect(UiState.pendingOpen) {
        if (UiState.pendingOpen == "menu" && t != null) menu = true
        UiState.pendingOpen = null
    }
    // Where your finger is on the seek bar while you drag it; the lyrics follow it.
    var scrubMs by remember(t?.key) { mutableStateOf<Long?>(null) }

    var pos by remember { mutableLongStateOf(0L) }
    var dur by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        while (true) {
            pos = PlayerUi.position()
            dur = PlayerUi.duration()
            frameSlot(if (showLyrics) 100 else 250)
        }
    }

    val bg = Brush.verticalGradient(
        listOf(lerp(JW.bg, tint, 0.55f), lerp(JW.bg, tint, 0.18f), JW.bg),
    )

    Box(
        Modifier.fillMaxSize().background(JW.bg).background(bg)
            .clickable(enabled = false) {}
            .pointerInput(Unit) {
                var dy = 0f
                detectVerticalDragGestures(onDragEnd = { if (dy > 150) onClose(); dy = 0f }, onVerticalDrag = { _, a -> dy += a })
            },
    ) {
        if (t == null) {
            Column(Modifier.fillMaxSize().statusBarsPadding()) {
                IconButton(onClick = onClose) { Icon(Icons.Rounded.KeyboardArrowDown, "Close") }
                EmptyState("Nothing playing", "Pick a song from your library.")
            }
            return@Box
        }
        // Themes (Settings → Themes) each draw the whole screen their own way; the sheets below are shared.
        if (Settings.npTheme != "default" && NpThemes.all.any { it.id == Settings.npTheme }) {
            ThemedNowPlaying(
                Settings.npTheme,
                NpCtx(
                    t = t, tint = tint, pos = pos, dur = dur, wave = wave, lyrics = lyricLines, scrubMs = scrubMs,
                    onScrub = { scrubMs = it }, showLyrics = showLyrics,
                    setLyrics = { showLyrics = it; Settings.lyricsOpen = it }, openSheet = { sheet = it }, onClose = onClose,
                ),
            )
            return@Box
        }
        BlurredArt(t)
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
        // A wide window: the player on the left, the lyrics (or what's up next) beside it instead of over the cover.
        val wideNp = maxWidth >= 900.dp
        // Half the window each: the player (disc, song, waveform, controls) and the lyrics or what's up next.
        val leftWidth = maxWidth * 0.5f
        // The player side scales up as a whole to fill its half, as far as the window's height allows.
        val npScale = if (wideNp) minOf(leftWidth / 470.dp, maxHeight / 780.dp, 1.6f).coerceAtLeast(1f) else 1f
        val baseDensity = androidx.compose.ui.platform.LocalDensity.current
        val scaled = androidx.compose.ui.unit.Density(baseDensity.density * npScale, baseDensity.fontScale)
        val lyricsHere = showLyrics && !wideNp
        Row(Modifier.fillMaxSize()) {
        Box((if (wideNp) Modifier.width(leftWidth) else Modifier.fillMaxWidth()).fillMaxHeight()) {
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides scaled) {
        Column(
            Modifier.fillMaxSize()
                .statusBarsPadding().navigationBarsPadding().padding(horizontal = if (wideNp) 32.dp else 20.dp, vertical = if (wideNp) 10.dp else 0.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.Rounded.KeyboardArrowDown, "Close", modifier = Modifier.size(30.dp)) }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    // The tag, with the song's format and bitrate added ("JELLYFIN • STREAMING • FLAC • 1,008 KBPS").
                    val quality by androidx.compose.runtime.produceState(com.andy.sonica.Quality.cached(t.key) ?: "", t.key) { value = com.andy.sonica.Quality.of(t) }
                    val tag = when {
                        com.andy.sonica.Dj.active -> "DJ" + com.andy.sonica.Dj.setLabel.takeIf { it.isNotBlank() }?.let { " • " + it.uppercase() }.orEmpty()
                        t.source == Source.JELLYFIN -> (if (com.andy.sonica.Server.owns(t)) com.andy.sonica.Server.label.uppercase() else "SERVER") + if (com.andy.sonica.Downloads.has(t.id)) " • DOWNLOADED" else " • STREAMING"
                        else -> "ON THIS PHONE"
                    }
                    // Where it's from on one line, how it's stored on the next (never wrapping in the middle).
                    Text(tag, fontSize = 11.sp, letterSpacing = 1.2.sp, color = JW.dim, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    Text(quality.uppercase().ifBlank { " " }, fontSize = 10.sp, letterSpacing = 1.2.sp, color = JW.faint, maxLines = 1,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
                IconButton(onClick = { nav.push(Route.DevicesR) }) {
                    Icon(Icons.Rounded.Cast, "Cast and devices", tint = if (com.andy.sonica.Engine.casting) JW.accent else JW.text)
                }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "More") }
                    TrackMenu(listOf(t), menu, { menu = false })
                }
            }

            Box(Modifier.fillMaxWidth().weight(1f).padding(top = 2.dp, bottom = 4.dp), contentAlignment = Alignment.Center) {
                AnimatedContent(lyricsHere, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "lyrics") { lyrics ->
                    if (lyrics) {
                        LyricsView(t, lyricLines, scrubMs, Modifier.fillMaxSize(), songColors.first, songPalette)
                    } else {
                        var drag by remember { mutableFloatStateOf(0f) }
                        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            // A square that always fits the space it has (a little under full width, so the lyric
                            // preview gets room): never cropped, never over the buttons below, and the same size
                            // while the lyrics fade in and out.
                            val pulse = Settings.vizPulse
                            val ring = if (pulse) 28.dp else 0.dp
                            // Sing and Start DJ always sit in the same place: at the left and right of the record, their
                            // bottoms level with its bottom. A square picture fits between them, its bottom level with
                            // theirs (just narrow enough to leave them room at its sides).
                            val square = !Settings.discArt
                            val buttonW = 52.dp
                            val buttonH = 48.dp
                            // The lyric being sung lives under the record in this same space, centered between the
                            // record and the title (so any room left over is shared, not all above the lyric).
                            val lyricH = 10.dp + with(androidx.compose.ui.platform.LocalDensity.current) { 58.sp.toDp() }
                            val room = maxHeight - lyricH
                            // The record and the square picture are the same size (just narrow enough for Sing and
                            // Start DJ at their sides) and sit at the top, so the lyric gets the room under them.
                            val side = minOf(maxWidth * 0.94f - ring, maxWidth - (buttonW - 12.dp) * 2 - ring, room - ring)
                            val artTop = ring / 2
                            val artBottom = artTop + side
                            // Sing and Start DJ: their bottoms level with the bottom of the record or picture.
                            val buttonsTop = artBottom - buttonH
                            val place = Alignment.TopCenter
                            val ringTop = artTop - ring / 2
                            val lyricTop = artBottom + ring / 2
                            // The song as a spinning disc (the cover printed on it), its square cover, or the AI
                            // visualizer: tap to go round them. With the beat ring (or border) round the record or
                            // cover when the visualizer is on.
                            val pictureGestures = Modifier
                                .pointerInput("viz") {
                                    detectTapGestures(onTap = { nextPicture() }, onLongPress = {
                                        Settings.vizPulse = !Settings.vizPulse
                                        Library.toast(if (Settings.vizPulse) "Cover and play button visualizer on" else "Cover and play button visualizer off")
                                    })
                                }
                                .pointerInput(t.key) {
                                    detectHorizontalDragGestures(
                                        onDragEnd = {
                                            if (drag < -150) PlayerUi.next() else if (drag > 150) PlayerUi.previous()
                                            drag = 0f
                                        },
                                        onHorizontalDrag = { _, a -> drag += a },
                                    )
                                }
                            if (Settings.artViz) {
                                AiVisualizer(
                                    t,
                                    songPalette,
                                    Modifier.align(place).offset(y = artTop).size(side).clip(RoundedCornerShape(18.dp)).then(pictureGestures),
                                    smooth = !DesktopUi.software,
                                )
                            } else {
                                if (pulse) { if (Settings.discArt) DiscVizRing(side, songPalette, Modifier.align(place).offset(y = ringTop).size(side + 28.dp)) else ArtVizBorder(side, songPalette, Modifier.align(place).offset(y = ringTop).size(side + 28.dp)) }
                                CoverArt(
                                    t,
                                    PlayerUi.isPlaying,
                                    Modifier.align(place).offset(y = artTop).size(side).then(pictureGestures),
                                    corner = 18.dp,
                                    artSize = 1000,
                                    speed = PlayerUi.speed,
                                    fps = if (DesktopUi.software) 30 else 0,
                                )
                            }
                            // Sing (left) and the DJ (right).
                            Box(Modifier.align(Alignment.TopStart).offset(x = (-6).dp, y = buttonsTop)) {
                                LabeledSideButton(Icons.Rounded.Mic, "Sing", Karaoke.on) { val was = Karaoke.on; Karaoke.toggle(); if (!was) { showLyrics = true; Settings.lyricsOpen = true } }
                            }
                            Box(Modifier.align(Alignment.TopEnd).offset(x = 6.dp, y = buttonsTop)) { DjSideButton() }
                            // The lyric being sung, the whole width, centered in the space between the record and the title.
                            Box(Modifier.align(Alignment.TopCenter).offset(y = lyricTop).fillMaxWidth().height((maxHeight - lyricTop).coerceAtLeast(lyricH)), contentAlignment = Alignment.Center) {
                                Box(Modifier.fillMaxWidth().height(lyricH)) {
                                    androidx.compose.animation.Crossfade(lyricLines, Modifier.fillMaxSize(), tween(SONG_FADE_MS), label = "lyric") { lines ->
                                        if (lines != null && lines.isNotEmpty() && lines.first().timeMs >= 0) LyricPreview(lines, scrubMs, songColors.first, songPalette) { showLyrics = true; Settings.lyricsOpen = true }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Turning Sing on from the cover opens the lyrics (that's where you sing along).
            val onSing = { if (!showLyrics) { showLyrics = true; Settings.lyricsOpen = true }; DesktopNp.rightPane = "lyrics" }
            // The vocal slider, only while singing.
            if (Karaoke.on) SingControls(onSing = onSing)
            if (lyricsHere) {
                // With all the lyrics open above: Sing and the DJ in a row of their own.
                Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
                    LabeledSideButton(Icons.Rounded.Mic, "Sing", Karaoke.on) { val was = Karaoke.on; Karaoke.toggle(); if (!was) onSing() }
                    Spacer(Modifier.weight(1f))
                    DjSideButton()
                }
            }
            // During an Automix blend the waveform morphs from the old song's shape into the new one's.
            val blend = com.andy.sonica.Automix.now
            val fromWave by androidx.compose.runtime.produceState<FloatArray?>(null, blend?.fromKey) {
                value = blend?.fromKey?.let { com.andy.sonica.Library.get(it) }?.let { runCatching { Waveforms.load(it) }.getOrNull() }
            }
            val morph by androidx.compose.runtime.produceState(1f, blend) {
                val b = blend
                if (b == null) { value = 1f; return@produceState }
                while (true) {
                    val p = ((android.os.SystemClock.elapsedRealtime() - b.startedAt).toFloat() / b.ms.coerceAtLeast(1)).coerceIn(0f, 1f)
                    value = p
                    if (p >= 1f) break
                    delay(33)
                }
            }
            // The title, album and artist together, centered (long names scroll, like the title); then the buttons (thumbs
            // down and block on the left; share, add and the heart on the right) just over the waveform.
            val edge = 10.dp
            val button = 50.dp
            // The icons a size up from the rest of the player's small buttons.
            val icon = 30.dp
            androidx.compose.animation.Crossfade(t, Modifier.fillMaxWidth(), tween(SONG_FADE_MS), label = "title") { s ->
                androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    // A title that's a little too long shrinks to fit on one line (down to 17); only longer ones scroll.
                    // Measured with exactly the style it's drawn in (the theme's letter spacing included).
                    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
                    val base = androidx.compose.material3.LocalTextStyle.current.merge(androidx.compose.ui.text.TextStyle(fontSize = 23.sp, fontWeight = FontWeight.Bold))
                    val full = remember(s.title, base) { measurer.measure(s.title, base, softWrap = false, maxLines = 1).size.width }
                    val room = constraints.maxWidth
                    val size = if (full <= room || full == 0) 23.sp else (23f * room / full * 0.95f).coerceAtLeast(17f).sp
                    // The title sweeps through the song's colors.
                    Text(
                        s.title, fontSize = size, fontWeight = FontWeight.Bold, maxLines = 1, textAlign = TextAlign.Center,
                        modifier = Modifier.basicMarquee(),
                        style = if (songPalette.size >= 2) androidx.compose.material3.LocalTextStyle.current.merge(androidx.compose.ui.text.TextStyle(brush = Brush.horizontalGradient(songPalette)))
                        else androidx.compose.material3.LocalTextStyle.current,
                    )
                }
            }
            androidx.compose.animation.Crossfade(t, Modifier.fillMaxWidth(), tween(SONG_FADE_MS), label = "album") { s ->
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text(
                        s.album.ifBlank { " " },
                        fontSize = 15.sp,
                        lineHeight = 19.sp,
                        color = JW.text.copy(alpha = 0.8f),
                        maxLines = 1,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.basicMarquee().clickable { onClose(); nav.push(Route.AlbumR(s.albumKey)) },
                    )
                }
            }
            androidx.compose.animation.Crossfade(t, Modifier.fillMaxWidth(), tween(SONG_FADE_MS), label = "artist") { s ->
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text(
                        s.artist,
                        fontSize = 15.sp,
                        lineHeight = 19.sp,
                        color = JW.dim,
                        maxLines = 1,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.basicMarquee().clickable { onClose(); nav.push(Route.ArtistR(s.artistOrAlbumArtist)) },
                    )
                }
            }
            // The buttons just over the waveform, with a little room between them.
            Box(Modifier.fillMaxWidth().height(button), contentAlignment = Alignment.Center) {
                Row(Modifier.align(Alignment.CenterStart).offset(x = -edge)) {
                    val disliked = com.andy.sonica.YourTaste.isDisliked(t)
                    SideButton(if (disliked) Icons.Rounded.ThumbDown else Icons.Rounded.ThumbDownOffAlt, "Don't play this", disliked, size = icon, box = button) {
                        if (disliked) {
                            com.andy.sonica.YourTaste.allow(t)
                            Library.toast("It can come up again")
                        } else {
                            com.andy.sonica.YourTaste.dislike(t)
                            Library.toast("Got it: it won't come up on your front page, in mixes, the DJ or radio")
                            com.andy.sonica.PlayerUi.next()
                        }
                    }
                    SideButton(Icons.Rounded.Block, "Block this song", false, size = icon, box = button) { UiState.blocking = t }
                }
                Row(Modifier.align(Alignment.CenterEnd).offset(x = edge)) {
                    SideButton(Icons.Rounded.Share, "Share", false, size = icon, box = button) { sharing = true }
                    SideButton(Icons.Rounded.AddCircleOutline, "Add to a playlist", false, size = icon, box = button) { UiState.addToPlaylist = listOf(t) }
                    val fav = Library.isFavorite(t)
                    SideButton(if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, "Favorite", fav, size = icon + 2.dp, box = button) { Library.toggleFavorite(t) }
                }
            }
            Spacer(Modifier.height(6.dp))
            Box {
                SeekBar(pos, dur, wave, fromWave.takeIf { blend != null }, morph, null, songPalette = songPalette) { scrubMs = it }
                // During a blend, its name ("Automix • Filter sweep") over the top of the waveform, fading as it ends.
                val b = blend
                if (b != null && morph < 1f) {
                    Text(
                        if (b.beatMatched) "Automix • " + com.andy.sonica.Automix.styleName(b.style) else "Crossfade",
                        fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                        color = songColors.first.copy(alpha = (1f - morph * morph).coerceIn(0.3f, 1f)),
                        modifier = Modifier.align(Alignment.TopCenter).offset(y = (-6).dp).clip(RoundedCornerShape(10.dp))
                            .background(Color.Black.copy(alpha = 0.45f)).padding(horizontal = 8.dp, vertical = 1.dp),
                    )
                }
            }

            // The play button's box is bigger than the button (room for its waves), and the times sit at the far left and
            // right while it's in the middle: so the row reaches up between the two times. The title, buttons and
            // waveform sit right over the play button, and the cover gets the space.
            Row(
                Modifier.fillMaxWidth().layout { m, c ->
                    val p = m.measure(c)
                    val up = 26.dp.roundToPx()
                    layout(p.width, p.height - up) { p.place(0, -up) }
                },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = PlayerUi::toggleShuffle) {
                    Icon(Icons.Rounded.Shuffle, "Shuffle", tint = if (PlayerUi.shuffle) JW.accent else JW.dim)
                }
                IconButton(onClick = PlayerUi::previous, modifier = Modifier.size(56.dp)) {
                    Icon(Icons.Rounded.SkipPrevious, "Previous", modifier = Modifier.size(40.dp))
                }
                PlayBubble(songPalette)
                IconButton(onClick = PlayerUi::next, modifier = Modifier.size(56.dp)) {
                    Icon(Icons.Rounded.SkipNext, "Next", modifier = Modifier.size(40.dp))
                }
                // Tap: repeat off / all / one. Hold: choose a radio mode.
                val radioOn = Settings.radioMode != "off"
                val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
                // A small "hold" under the button (outside the round button, whose clip would cut it off).
                Box(contentAlignment = Alignment.Center) {
                    Box(
                        Modifier.size(48.dp).clip(CircleShape).onRightClick { sheet = "radio" }.combinedClickable(
                            onClick = PlayerUi::cycleRepeat,
                            onLongClick = {
                                haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                                sheet = "radio"
                            },
                        ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            when {
                                radioOn -> Icons.Rounded.Radio
                                PlayerUi.repeat == Player.REPEAT_MODE_ONE -> Icons.Rounded.RepeatOne
                                else -> Icons.Rounded.Repeat
                            },
                            if (radioOn) "Radio: ${com.andy.sonica.Radio.title(Settings.radioMode)}" else "Repeat",
                            tint = if (radioOn || PlayerUi.repeat != Player.REPEAT_MODE_OFF) JW.accent else JW.dim,
                        )
                    }
                    // Always there: holding opens what plays after the queue (radio and more).
                    // On a computer it's a right-click (holding still works too); on a touch screen, holding (like the phone app).
                    Text(if (com.andy.sonica.WebHost.touchScreen) "hold" else "right click", fontSize = 10.sp, color = JW.dim, maxLines = 1, softWrap = false,
                        modifier = Modifier.align(Alignment.BottomCenter).offset(y = 14.dp).wrapContentWidth(unbounded = true))
                }
            }

            Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.SpaceAround) {
                ActionButton(Icons.Rounded.FormatQuote, "Lyrics", if (wideNp) DesktopNp.rightPane == "lyrics" else showLyrics) {
                    if (wideNp) DesktopNp.rightPane = "lyrics" else { showLyrics = !showLyrics; Settings.lyricsOpen = showLyrics }
                }
                ActionButton(Icons.Rounded.Equalizer, "EQ", com.andy.sonica.Eq.enabled) { nav.push(Route.EqR) }
                ActionButton(Icons.Rounded.Timer, sleepLabel(), SleepTimer.active) { sheet = "sleep" }
                ActionButton(Icons.Rounded.Speed, if (PlayerUi.speed != 1f) "%.2fx".format(PlayerUi.speed) else "Speed", PlayerUi.speed != 1f || PlayerUi.pitch != 1f) { sheet = "speed" }
                // Automix on or off, right here (also in Settings → Playback and sound).
                // Tap: on or off. Hold: style, length and the other Automix options.
                ActionButton(Icons.Rounded.AllInclusive, "Automix", Settings.beatmatch, onLongClick = { sheet = "automix" }) {
                    Settings.beatmatch = !Settings.beatmatch
                    com.andy.sonica.Library.toast(if (Settings.beatmatch) "Automix on (right-click the button for styles and options)" else "Automix off")
                }
                ActionButton(Icons.AutoMirrored.Rounded.QueueMusic, "Queue", wideNp && DesktopNp.rightPane == "queue") { if (wideNp) DesktopNp.rightPane = "queue" else sheet = "queue" }
            }
        }
        }
        }
        if (wideNp) {
            // The lyrics side at the same scale as the player side, so both halves read as one page.
            Box(Modifier.weight(1f).fillMaxHeight()) {
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides scaled) {
            Column(Modifier.fillMaxSize().statusBarsPadding().padding(top = 18.dp, end = 24.dp, bottom = 14.dp, start = 4.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(start = 8.dp, bottom = 8.dp)) {
                    listOf("lyrics" to "Lyrics", "queue" to "Up next").forEach { (id, label) ->
                        FilterChip(
                            selected = DesktopNp.rightPane == id,
                            onClick = { DesktopNp.rightPane = id },
                            label = { Text(label) },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = JW.accent.copy(alpha = 0.22f), selectedLabelColor = JW.text),
                        )
                    }
                }
                Box(Modifier.fillMaxSize().clip(RoundedCornerShape(18.dp)).background(Color.Black.copy(alpha = 0.18f)).padding(top = 8.dp)) {
                    if (DesktopNp.rightPane == "queue") QueueSheet()
                    else LyricsView(t, lyricLines, scrubMs, Modifier.fillMaxSize().padding(horizontal = 12.dp), songColors.first)
                }
            }
            }
            }
        }
        }
        }
    }

    if (sharing && t != null) {
        ShareSongSheet(
            t,
            NpCtx(
                t = t, tint = tint, pos = pos, dur = dur, wave = wave, lyrics = lyricLines, scrubMs = null,
                onScrub = {}, showLyrics = false, setLyrics = {}, openSheet = {}, onClose = {},
            ),
        ) { sharing = false }
    }

    if (sheet != null && LocalWide.current) {
        DesktopPopup({ sheet = null }) {
            when (sheet) {
                "queue" -> QueueSheet()
                "sleep" -> SleepSheet { sheet = null }
                "radio" -> RadioSheet { sheet = null }
                "automix" -> Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(bottom = 16.dp)) {
                    Text("Automix", fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
                    AutomixOptions()
                }
                else -> SpeedSheet()
            }
        }
    } else if (sheet != null) {
        val state = rememberModalBottomSheetState(skipPartiallyExpanded = sheet == "queue")
        ModalBottomSheet(onDismissRequest = { sheet = null }, sheetState = state, containerColor = JW.surface) {
            when (sheet) {
                "queue" -> QueueSheet()
                "sleep" -> SleepSheet { sheet = null }
                "radio" -> RadioSheet { sheet = null }
                "automix" -> Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(bottom = 24.dp)) {
                    Text("Automix", fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
                    AutomixOptions()
                }
                else -> SpeedSheet()
            }
        }
    }
}

/** Hold the repeat button: what to play when the queue runs out. */
@Composable
internal fun RadioSheet(onDone: () -> Unit) {
    val icons = mapOf(
        "similar" to Icons.Rounded.Hearing,
        "continuous" to Icons.Rounded.Route,
        "album" to Icons.Rounded.Album,
        "reshuffle" to Icons.Rounded.Shuffle,
        "random" to Icons.Rounded.Casino,
    )
    Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 12.dp)) {
        Text("Radio", fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 24.dp))
        Text(
            "What to play when your queue runs out. Looping the queue is off while radio is on.",
            color = JW.dim, fontSize = 13.sp, modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 2.dp, bottom = 8.dp),
        )
        @Composable
        fun row(id: String, title: String, subtitle: String, icon: androidx.compose.ui.graphics.vector.ImageVector) {
            val sel = Settings.radioMode == id
            Row(
                Modifier.fillMaxWidth().clickable { PlayerUi.setRadio(id); onDone() }.padding(horizontal = 24.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(icon, null, tint = if (sel) JW.accent else JW.text, modifier = Modifier.size(26.dp))
                Spacer(Modifier.width(18.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = if (sel) JW.accent else JW.text)
                    Text(subtitle, fontSize = 13.sp, color = JW.dim)
                }
                if (sel) Icon(Icons.Rounded.Check, null, tint = JW.accent)
            }
        }
        com.andy.sonica.Radio.modes.forEach { m -> row(m.id, m.title, m.subtitle, icons[m.id] ?: Icons.Rounded.Radio) }
        androidx.compose.material3.HorizontalDivider(Modifier.padding(horizontal = 24.dp, vertical = 4.dp), color = JW.surface2)
        row("off", "Radio off", "Stop when the queue ends (or loop it with the repeat button)", Icons.Rounded.Block)
    }
}

@Composable
private fun sleepLabel(): String {
    if (SleepTimer.endOfTrack) return "End of song"
    if (SleepTimer.endsAt <= 0) return "Sleep"
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(SleepTimer.endsAt) { while (true) { now = System.currentTimeMillis(); delay(1000) } }
    return formatTime((SleepTimer.endsAt - now).coerceAtLeast(0))
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun ActionButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, on: Boolean, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    Column(
        Modifier.clip(CircleShape).then(if (onLongClick != null) Modifier.onRightClick(onLongClick) else Modifier)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick).padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, label, tint = if (on) JW.accent else JW.text, modifier = Modifier.size(22.dp))
        Text(label, fontSize = 11.sp, color = if (on) JW.accent else JW.dim, maxLines = 1)
    }
}

@Composable
internal fun SeekBar(pos: Long, dur: Long, wave: FloatArray?, from: FloatArray? = null, morph: Float = 1f, blendLabel: String? = null, height: androidx.compose.ui.unit.Dp = 56.dp, times: Boolean = true, live: Boolean = Settings.visualizer, songPalette: List<Color>? = null, onScrub: (Long?) -> Unit = {}) {
    // A radio station is live: no seeking, just what's on.
    if (com.andy.sonica.RadioBrowser.isRadio(PlayerUi.current)) {
        LiveBar(songPalette?.first() ?: JW.accent)
        return
    }
    var dragging by remember { mutableStateOf(false) }
    var value by remember { mutableFloatStateOf(0f) }
    // After a seek, keep showing where you let go until the player has actually moved there.
    var pending by remember { mutableStateOf<Long?>(null) }
    val target = pending
    LaunchedEffect(pos) {
        val t = pending
        if (t != null && abs(pos - t) < 1500) pending = null
    }
    LaunchedEffect(target) {
        if (target != null) {
            delay(2500)
            pending = null
        }
    }
    val shownMs = when {
        dragging -> (value * dur).toLong()
        target != null -> target
        else -> pos
    }
    val shown = if (dragging) value else if (dur > 0) (shownMs.toFloat() / dur).coerceIn(0f, 1f) else 0f
    val scrub = if (dragging || target != null) shownMs else null
    val report by rememberUpdatedState(onScrub)
    LaunchedEffect(scrub) { report(scrub) }
    val played = if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f
    // The song's own colors (from its cover, like the background and the visualizer), sweeping along the waveform.
    val song = PlayerUi.current
    val palette = songPalette ?: rememberSongPalette(song?.let { it.art ?: com.andy.sonica.ArtLookup.urlFor(it) })
    val colors = palette.first() to palette.last()
    val onChange: (Float) -> Unit = { dragging = true; value = it }
    val onDone: () -> Unit = {
        val ms = (value * dur).toLong()
        pending = ms
        PlayerUi.seekTo(ms)
        dragging = false
    }
    Column {
        if (wave != null) {
            WaveBar(wave, shown, if (dragging) played else null, onChange, onDone, from, morph, live, height, palette)
        } else {
            // No waveform (yet): a bar in the song's colors, the same height so nothing moves when the shape arrives.
            GradientSeekBar(shown, palette, dragging, onChange, onDone)
        }
        if (times) Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
            Text(
                formatTime(shownMs), fontSize = 12.sp, modifier = Modifier.weight(1f),
                color = if (dragging) colors.first else JW.dim, fontWeight = if (dragging) FontWeight.Bold else null,
            )
            if (blendLabel != null && morph < 1f) {
                Text(blendLabel, fontSize = 11.sp, color = colors.first.copy(alpha = (1f - morph * morph).coerceIn(0.3f, 1f)), fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 8.dp))
            }
            Text("-" + formatTime((dur - shownMs).coerceAtLeast(0)), fontSize = 12.sp, color = JW.dim)
        }
    }
}

/**
 * The seek bar drawn as the song's waveform. Tap or drag anywhere on it. Played bars sweep from the song's first
 * color to its second (from its cover: [colors]) along the bar, what's still to come is grey. While playing, the bars ripple gently and the ones around the playhead
 * pulse with the music (bass in the middle, highs toward the edges) with a soft glow. During a blend, the old song's
 * waveform slides away to the left as the new one comes in from the right. While you drag ([playing] is where the
 * song really is), the stretch between there and your finger turns white, with a line at your finger.
 */
@Composable
private fun WaveBar(
    wave: FloatArray, progress: Float, playing: Float?, onChange: (Float) -> Unit, onDone: () -> Unit,
    from: FloatArray? = null, morph: Float = 1f, live: Boolean = false, height: androidx.compose.ui.unit.Dp = 56.dp,
    palette: List<Color> = listOf(JW.accent),
) {
    val change by rememberUpdatedState(onChange)
    val done by rememberUpdatedState(onDone)
    val bands = LiveViz.BANDS
    val levels = LiveViz.levels
    val moving = PlayerUi.isPlaying
    // The ripple's clock (~30 frames a second while playing); the music itself comes from [LiveViz].
    var clock by remember { mutableFloatStateOf(0f) }
    // (Only when the ripple is shown: the player bar's waveform doesn't ripple, so it needn't redraw 30 times a second.)
    LaunchedEffect(moving, live) {
        while (moving && live) {
            clock = (System.nanoTime() / 1_000_000_000.0).toFloat() % 1000f
            frameSlot()
        }
    }
    @Suppress("UNUSED_VARIABLE") val tick = LiveViz.frame
    // Each song's bars scaled to its own quietest and loudest parts: loud, heavily mastered songs no longer fill the
    // whole height (blocky, with no room left to move), and every song keeps headroom for the pulse.
    val shaped = remember(wave) { LiveViz.shape(wave) }
    // A new song: its bars grow out of the last song's shape instead of jumping (not during a blend, which slides).
    var lastShape by remember { mutableStateOf<FloatArray?>(null) }
    var fromShape by remember { mutableStateOf<FloatArray?>(null) }
    val grow = remember { androidx.compose.animation.core.Animatable(1f) }
    LaunchedEffect(shaped) {
        val before = lastShape
        lastShape = shaped
        if (before != null && before !== shaped && before.size == shaped.size && from == null) {
            fromShape = before
            grow.snapTo(0f)
            grow.animateTo(1f, tween(SONG_FADE_MS + 100))
            fromShape = null
        }
    }
    val shapedFrom = remember(from) { from?.let { LiveViz.shape(it) } }
    val c1 = palette.first()
    val c2 = palette.last()
    Canvas(
        Modifier.fillMaxWidth().height(height).padding(vertical = 4.dp)
            .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
            .pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                change((down.position.x / size.width).coerceIn(0f, 1f))
                drag(down.id) { c ->
                    c.consume()
                    change((c.position.x / size.width).coerceIn(0f, 1f))
                }
                done()
            }
        },
    ) {
        val t = clock
        @Suppress("UNUSED_VARIABLE") val vizTick = LiveViz.frame
        val mid = size.height / 2f
        // The song's colors from one end to the other (blue, green, yellow…).
        val played = Brush.horizontalGradient(if (palette.size == 1) listOf(c1, c1) else palette, startX = 0f, endX = size.width)
        fun colorAt(x: Float) = along(palette, x / size.width)
        // What's still to come: grey with a hint of the song's colors.
        fun restAt(x: Float) = lerp(Color.White, colorAt(x), 0.3f).copy(alpha = 0.24f)
        val bass = (levels[0] + levels[1] + levels[2]) / 3f
        // Blend: the old waveform moves out to the left while the new one slides in behind it.
        val p = if (from != null && morph < 1f) morph * morph * (3f - 2f * morph) else 1f

        fun drawWave(arr: FloatArray, shiftX: Float, fade: Float, isNew: Boolean, headFrac: Float) {
            val n = arr.size
            if (n == 0) return
            val w = size.width / n
            val head = (headFrac * n).toInt()
            val zone = (n * 0.22f).toInt().coerceAtLeast(8)
            val headX = shiftX + headFrac * size.width
            // Bars stay under 82% of the height, so the playhead line is always the tallest thing here.
            val maxH = size.height * 0.82f
            // Past the playhead, the color fades into grey over a short stretch.
            val fadeW = size.width * 0.06f
            for (i in 0 until n) {
                val x = shiftX + i * w + w / 2f
                if (x < -w || x > size.width + w) continue
                val f = (i + 0.5f) / n
                val fs = fromShape
                val k = grow.value
                var h = (if (isNew && fs != null && k < 1f) fs[i] + (arr[i] - fs[i]) * k else arr[i]) * size.height
                var glow = 0f
                if (moving) {
                    // A wave travelling along the bars, every bar breathing with the bass…
                    h *= 1f + 0.09f * kotlin.math.sin(i * 0.33f - t * 3.6f) + 0.16f * bass
                    // …and the bars around the playhead jumping with the music (both songs, all through a blend).
                    if (live && playing == null) {
                        val d = abs(i - head)
                        if (d < zone) {
                            val near = 1f - d.toFloat() / zone
                            val lv = levels[(d * bands / zone).coerceIn(0, bands - 1)] * near
                            h *= 1f + 2.2f * lv
                            glow = lv
                        }
                    }
                }
                val grow = if (playing != null) 1f + 0.35f * (1f - (abs(f - progress) * n / 3f)).coerceIn(0f, 1f) else 1f
                val hh = (h * grow).coerceIn(w * 0.6f, maxH)
                val top = Offset(x, mid - hh / 2f)
                val bottom = Offset(x, mid + hh / 2f)
                // A bar counts as played once the playhead reaches its left edge, so the color always meets the line.
                val isPlayed = if (isNew) (x - w / 2f) <= headX else true
                if (glow > 0.12f && isPlayed && isNew) drawLine(colorAt(x).copy(alpha = (0.3f * glow * fade).coerceAtMost(0.25f)), top, bottom, strokeWidth = w * 1.8f, cap = StrokeCap.Round)
                when {
                    !isNew -> drawLine(c2.copy(alpha = 0.55f * fade), top, bottom, strokeWidth = w * 0.62f, cap = StrokeCap.Round)
                    playing != null && f > minOf(playing, progress) && f <= maxOf(playing, progress) ->
                        drawLine(Color.White.copy(alpha = fade), top, bottom, strokeWidth = w * 0.62f, cap = StrokeCap.Round)
                    isPlayed -> drawLine(played, top, bottom, strokeWidth = w * 0.62f, cap = StrokeCap.Round, alpha = fade)
                    playing == null && x - headX < fadeW -> {
                        val k = ((x - headX) / fadeW).coerceIn(0f, 1f)
                        val c = lerp(colorAt(x).copy(alpha = 0.85f), restAt(x), k * k)
                        drawLine(c.copy(alpha = c.alpha * fade), top, bottom, strokeWidth = w * 0.62f, cap = StrokeCap.Round)
                    }
                    else -> drawLine(restAt(x).let { it.copy(alpha = it.alpha * fade) }, top, bottom, strokeWidth = w * 0.62f, cap = StrokeCap.Round)
                }
            }
        }

        val newShift = if (p < 1f && from != null) (1f - p) * size.width else 0f
        if (p < 1f && shapedFrom != null) {
            // The old song (near its end) slides off to the left as the new one comes in from the right.
            drawWave(shapedFrom, -p * size.width, 1f - p, isNew = false, headFrac = 0.97f)
            drawWave(shaped, newShift, 0.35f + 0.65f * p, isNew = true, headFrac = progress)
        } else {
            drawWave(shaped, 0f, 1f, isNew = true, headFrac = progress)
        }
        // A light sheen toward the tips of the bars (only over them: the waveform is drawn in its own layer).
        drawRect(
            Brush.verticalGradient(0f to Color.White.copy(alpha = 0.40f), 0.5f to Color.Transparent, 1f to Color.White.copy(alpha = 0.40f)),
            blendMode = androidx.compose.ui.graphics.BlendMode.SrcAtop,
        )
        if (playing != null) {
            val fx = progress * size.width
            drawLine(Color.White, Offset(fx, 0f), Offset(fx, size.height), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
        } else {
            // The playhead: a light line where the song is, taller than every bar, riding in with the new song.
            val fx = newShift + progress * size.width
            drawLine(Color(0xFFD9DBE3).copy(alpha = 0.85f + 0.15f * bass), Offset(fx, 1.dp.toPx()), Offset(fx, size.height - 1.dp.toPx()), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
        }
    }
}

/**
 * The music, read once for everything on the player that moves with it. [levels] lean on what changes (a beat, a
 * drop) more than on how loud it is overall, so loud, heavily mastered songs still pulse instead of sitting at full.
 */
object LiveViz {
    const val BANDS = 24
    val levels = FloatArray(BANDS)
    private val avg = FloatArray(BANDS)
    private val raw = FloatArray(BANDS)
    var frame by mutableIntStateOf(0)
    val bass: Float get() = (levels[0] + levels[1] + levels[2]) / 3f
    val energy: Float get() = levels.average().toFloat()

    fun update(spectrum: FloatArray, moving: Boolean) {
        for (i in 0 until BANDS) {
            val v = if (moving) spectrum[i * spectrum.size / BANDS] else 0f
            raw[i] = if (v > raw[i]) raw[i] * 0.35f + v * 0.65f else raw[i] * 0.85f + v * 0.15f
            avg[i] = avg[i] * 0.97f + raw[i] * 0.03f
            val punch = ((raw[i] - avg[i] * 0.8f) * 2.4f).coerceIn(0f, 1f)
            levels[i] = (0.45f * raw[i] + 0.55f * punch).coerceIn(0f, 1f)
        }
        frame++
    }

    /** A waveform scaled to the song itself: 14% of the height at its quietest, 60% at its loudest. */
    fun shape(w: FloatArray): FloatArray {
        if (w.isEmpty()) return w
        val sorted = w.sorted()
        val lo = sorted[(sorted.size * 0.1).toInt().coerceIn(0, sorted.size - 1)]
        val hi = sorted.last().coerceAtLeast(lo + 0.01f)
        return FloatArray(w.size) { i -> 0.14f + 0.46f * ((w[i] - lo) / (hi - lo)).coerceIn(0f, 1f).let { Math.pow(it.toDouble(), 1.4).toFloat() } }
    }
}

/** The big picture in the player, round the three: the record, the square cover, the AI visualizer. */
internal fun nextPicture() {
    when {
        Settings.artViz -> { Settings.artViz = false; Settings.discArt = true }
        Settings.discArt -> Settings.discArt = false
        else -> Settings.artViz = true
    }
}

/** Keeps [LiveViz] reading the music while the player is open and something moves with it. */
@Composable
internal fun LiveVizDriver(active: Boolean) {
    val moving = PlayerUi.isPlaying
    if (active) {
        DisposableEffect(Unit) {
            Viz.enabled = true
            onDispose { Viz.enabled = false }
        }
    }
    LaunchedEffect(active, moving) {
        val tmp = FloatArray(36)
        while (active && (moving || LiveViz.levels.any { it > 0.01f })) {
            Viz.spectrum(tmp)
            LiveViz.update(tmp, moving)
            frameSlot()
        }
    }
}

/** Bars all the way round the cover, moving with the music, and a soft glow that swells on the beat. */
@Composable
private fun ArtVizBorder(side: androidx.compose.ui.unit.Dp, palette: List<Color>, modifier: Modifier) {
    val loop = loopOf(palette)
    Canvas(modifier) {
        // Read in here, so every new reading of the music redraws the border.
        @Suppress("UNUSED_VARIABLE") val tick = LiveViz.frame
        val s = side.toPx()
        val left = (size.width - s) / 2f
        val top = (size.height - s) / 2f
        val r = 18.dp.toPx()
        val bass = LiveViz.bass
        // The glow, the song's colors running round it.
        val glow = 2.dp.toPx() + 9.dp.toPx() * bass
        drawRoundRect(Brush.sweepGradient(loop + loop.drop(1), center), Offset(left - glow / 2, top - glow / 2),
            androidx.compose.ui.geometry.Size(s + glow, s + glow), androidx.compose.ui.geometry.CornerRadius(r + glow / 2),
            alpha = 0.12f + 0.40f * bass, style = androidx.compose.ui.graphics.drawscope.Stroke(width = glow))
        // The bars: 18 a side, the spectrum mirrored all the way round so it joins up, quick to jump. Each starts
        // under the picture (drawn over them), so it pushes out from behind it.
        val per = 18
        val total = per * 4
        val under = 8.dp.toPx()
        val gap = 2.dp.toPx()
        val maxLen = 15.dp.toPx()
        val stroke = (s - 2 * r) / per * 0.5f
        for (k in 0 until total) {
            val edge = k / per
            val i = k % per
            val f = (i + 0.5f) / per
            val at = r + f * (s - 2 * r)
            val m = (k * LiveViz.BANDS * 2 / total)
            val band = if (m < LiveViz.BANDS) m else 2 * LiveViz.BANDS - 1 - m
            val lv = kotlin.math.sqrt(LiveViz.levels[band.coerceIn(0, LiveViz.BANDS - 1)]).coerceAtMost(1f)
            val out = gap + 1.5.dp.toPx() + maxLen * lv
            val (start, end) = when (edge) {
                0 -> Offset(left + at, top + under) to Offset(left + at, top - out)
                1 -> Offset(left + s - under, top + at) to Offset(left + s + out, top + at)
                2 -> Offset(left + s - at, top + s - under) to Offset(left + s - at, top + s + out)
                else -> Offset(left + under, top + s - at) to Offset(left - out, top + s - at)
            }
            val c = along(loop, (k + 0.5f) / total)
            if (lv > 0.55f) drawLine(c.copy(alpha = 0.22f * lv), start, end, strokeWidth = stroke * 2.4f, cap = StrokeCap.Round)
            drawLine(lerp(c, Color.White, 0.25f * lv).copy(alpha = 0.45f + 0.55f * lv), start, end, strokeWidth = stroke, cap = StrokeCap.Round)
        }
    }
}

/** The play button: swells a little with the bass, with a soft ring around it. Long-press turns that off and on. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PlayBubble(palette: List<Color>) {
    @Suppress("UNUSED_VARIABLE") val tick = LiveViz.frame
    val pulse = Settings.vizPulse && PlayerUi.isPlaying
    val bass = if (pulse) LiveViz.bass else 0f
    val first = palette.first()
    Box(Modifier.size(92.dp), contentAlignment = Alignment.Center) {
        if (pulse) {
            // Soft waves round the button: a solid circle right against it, its outer edge swirling and breathing
            // with the music (the bass swells it, the mids and highs ripple it), in the song's colors.
            Canvas(Modifier.fillMaxSize()) {
                @Suppress("UNUSED_VARIABLE") val again = LiveViz.frame
                val t = (System.nanoTime() / 1_000_000_000.0 % 1000.0).toFloat()
                val lv = LiveViz.levels
                val low = LiveViz.bass
                val mid = (lv[4] + lv[5] + lv[6] + lv[7] + lv[8]) / 5f
                val high = (lv[12] + lv[14] + lv[16] + lv[18]) / 4f
                val base = 38.dp.toPx() * (1f + 0.05f * low)
                val sweep = Brush.sweepGradient(loopOf(palette), center)
                fun blob(extra: Float, depth: Float, phase: Float): androidx.compose.ui.graphics.Path {
                    val p = androidx.compose.ui.graphics.Path()
                    val n = 120
                    for (i in 0..n) {
                        val a = i * (2f * kotlin.math.PI.toFloat()) / n
                        val w = 0.55f * kotlin.math.sin(3f * a + t * 1.3f + phase) * (0.35f + low) +
                            0.30f * kotlin.math.sin(5f * a - t * 1.9f + phase * 1.7f) * (0.25f + mid) +
                            0.15f * kotlin.math.sin(8f * a + t * 2.6f) * high
                        // Only outwards: the edge never comes in closer than the circle round the button.
                        val r = base + extra + depth * (0.5f + 0.5f * w.coerceIn(-1f, 1f))
                        val x = center.x + kotlin.math.cos(a) * r
                        val y = center.y + kotlin.math.sin(a) * r
                        if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
                    }
                    p.close()
                    return p
                }
                drawPath(blob(1.5.dp.toPx(), 6.dp.toPx() * (0.5f + 0.5f * mid + 0.3f * low), 2.1f), sweep, alpha = 0.16f + 0.24f * mid)
                drawPath(blob(1.dp.toPx(), 3.5.dp.toPx() * (0.5f + 0.6f * low), 0f), sweep, alpha = 0.34f + 0.36f * low)
                drawCircle(sweep, radius = base + 1.dp.toPx(), alpha = 0.75f, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.dp.toPx()))
            }
        }
        Box(
            Modifier.size(76.dp).graphicsLayer { val k = 1f + 0.05f * bass; scaleX = k; scaleY = k }
                .clip(CircleShape).background(lerp(JW.text, first, 0.16f))
                .combinedClickable(
                    onClick = PlayerUi::toggle,
                    onLongClick = {
                        Settings.vizPulse = !Settings.vizPulse
                        Library.toast(if (Settings.vizPulse) "Cover and play button visualizer on" else "Cover and play button visualizer off")
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (PlayerUi.buffering && !PlayerUi.isPlaying) CircularProgressIndicator(Modifier.size(30.dp), color = JW.bg, strokeWidth = 3.dp)
            else Icon(if (PlayerUi.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Play/pause", tint = JW.bg, modifier = Modifier.size(44.dp))
        }
    }
}


/**
 * The song's position, updated every frame while it plays (so lyrics change on the beat, not up to a quarter
 * second late), and a few times a second while paused.
 */
@Composable
internal fun rememberPlayhead(): State<Long> {
    val s = remember { mutableLongStateOf(PlayerUi.position()) }
    LaunchedEffect(Unit) {
        // About 30 times a second while playing: plenty for lyrics and the seek bar. Every frame (120 a second on
        // some phones) redrew the whole Now Playing screen nonstop and made taps feel stuck.
        while (true) {
            if (PlayerUi.isPlaying) { s.longValue = PlayerUi.position(); frameSlot() }
            else { s.longValue = PlayerUi.position(); frameSlot(250) }
        }
    }
    return s
}

/** The lyric line being sung, under the song title. */
@Composable
private fun LyricPreview(lines: List<LyricLine>, scrubMs: Long?, highlight: Color = JW.accent, palette: List<Color> = emptyList(), onOpen: () -> Unit) {
    val head = rememberPlayhead()
    val scrub by rememberUpdatedState(scrubMs)
    // Which line is being sung, worked out from the playhead (30 times a second) without redrawing this until the
    // line actually changes.
    val idx by remember(lines) { derivedStateOf { val now = scrub ?: head.value; lines.indexOfLast { it.timeMs <= now + Lyrics.LEAD_MS } } }
    // The line being sung (up to two lines long) and, dimmer, the one after it when that fits.
    var wrapped by remember { mutableStateOf(false) }
    val measured = remember { { r: androidx.compose.ui.text.TextLayoutResult -> wrapped = r.lineCount > 1 } }
    Column(Modifier.fillMaxSize().clickable(onClick = onOpen), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(
            lines.getOrNull(idx)?.text?.ifBlank { "♪" } ?: "♪",
            // White, and the song's color while seeking.
            color = if (scrubMs != null) highlight else JW.text.copy(alpha = 0.92f),
            fontSize = 22.sp,
            fontWeight = FontWeight.SemiBold,
            lineHeight = 28.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            onTextLayout = measured,
        )
        val next = lines.drop(idx + 1).firstOrNull { it.text.isNotBlank() }?.text
        if (next != null && !wrapped) {
            Text(next, color = JW.dim, fontSize = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun LyricsView(t: Track, lines: List<LyricLine>?, scrubMs: Long?, modifier: Modifier, highlight: Color = JW.accent, palette: List<Color> = emptyList()) {
    val l = lines
    // Sing mode ends when you leave the lyrics, so the vocals don't stay quiet without you knowing why.
    DisposableEffect(Unit) { onDispose { Karaoke.set(false) } }
    when {
        l == null -> Box(modifier, contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        l.isEmpty() -> Box(modifier, contentAlignment = Alignment.Center) {
            Text(
                when {
                    !Settings.onlineLyrics -> "No lyrics found.\n\nTurn on online lyrics in Settings → Lyrics to look them up automatically."
                    Settings.offline -> "No saved lyrics for this song.\nThey'll be looked up when you're back online."
                    else -> "No lyrics found for this song."
                },
                color = JW.dim, textAlign = TextAlign.Center,
            )
        }
        else -> Column(modifier) {
            val synced = l.first().timeMs >= 0
            if (t.key in com.andy.sonica.Lyrics.aiKeys) {
                // Nobody had these lyrics (or had the wrong ones): the PC wrote them by listening. Say so.
                Row(Modifier.padding(bottom = 6.dp).clip(RoundedCornerShape(50)).background(highlight.copy(alpha = 0.18f)).padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(androidx.compose.material.icons.Icons.Rounded.AutoAwesome, null, tint = highlight, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("AI transcribed", color = highlight, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            if (!synced && t.key in com.andy.sonica.AiKaraoke.timing) {
                Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = highlight)
                    Spacer(Modifier.width(8.dp))
                    Text("Timing these lyrics on your PC…", color = JW.dim, fontSize = 12.sp)
                }
            }
            val scrubbing = scrubMs != null
            val head = rememberPlayhead()
            val scrub by rememberUpdatedState(scrubMs)
            val now = remember { derivedStateOf { scrub ?: head.value } }
            val current by remember(l) { derivedStateOf { if (synced) l.indexOfLast { it.timeMs <= now.value + Lyrics.LEAD_MS } else -1 } }
            val sing = Karaoke.on
            val state = rememberLazyListState()
            // Picking lines to share: long-press a line to start, tap more, then share a card or the text.
            val picked = remember(l) { androidx.compose.runtime.mutableStateListOf<Int>() }
            val picking = picked.isNotEmpty()
            // The line being sung stays in the middle, with lines above and below. Scrolling yourself stops the
            // following (a button brings you back, or it picks up again after 8 seconds untouched).
            var following by remember(l) { mutableStateOf(true) }
            var touchedAt by remember { mutableStateOf(0L) }
            LaunchedEffect(state) {
                state.interactionSource.interactions.collect { i ->
                    if (i is androidx.compose.foundation.interaction.DragInteraction.Start) following = false
                    touchedAt = System.currentTimeMillis()
                }
            }
            LaunchedEffect(following, touchedAt) { if (!following) { delay(8_000); following = true } }
            suspend fun centre(animate: Boolean) {
                val idx = current
                if (idx < 0) return
                var item = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == idx }
                if (item == null) {
                    state.scrollToItem(idx)
                    item = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == idx } ?: return
                }
                val info = state.layoutInfo
                val delta = (item.offset + item.size / 2 - (info.viewportStartOffset + info.viewportEndOffset) / 2).toFloat()
                // While you scrub the seek bar the lyrics jump along with your finger; otherwise they glide.
                if (animate) state.animateScrollBy(delta, androidx.compose.animation.core.tween(450)) else state.scrollBy(delta)
            }
            LaunchedEffect(current, following) { if (following && current >= 0) centre(animate = !scrubbing) }
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val edge = maxHeight * 0.42f
            LazyColumn(
                Modifier.fillMaxSize()
                    // Lines fade out toward the top and bottom edges (not when drawing without the GPU: the
                    // offscreen pass would redraw the whole pane on every lyric tick; the web version draws with it).
                    .then(if (DesktopUi.software && !com.andy.sonica.WebHost.isWeb) Modifier else Modifier.graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        drawRect(
                            Brush.verticalGradient(0f to Color.Transparent, 0.14f to Color.Black, 0.86f to Color.Black, 1f to Color.Transparent),
                            blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
                        )
                    }),
                state = state, contentPadding = PaddingValues(vertical = edge),
            ) {
                itemsIndexed(l) { i, line ->
                    val active = i == current
                    val size = if (!synced) 18.sp else if (sing) 28.sp else 24.sp
                    val isPicked = i in picked
                    val lineHover = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                    val lineHovered by lineHover.collectIsHoveredAsState()
                    val rowMod = Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            androidx.compose.animation.animateColorAsState(
                                if (isPicked) highlight.copy(alpha = 0.16f) else Color.Transparent, androidx.compose.animation.core.tween(140), label = "pick",
                            ).value,
                        )
                        .drawBehind {
                            // (drawContext.size: "size" here is the lyric's font size.)
                            val h = drawContext.size.height
                            if (isPicked) drawRoundRect(highlight, androidx.compose.ui.geometry.Offset(0f, h * 0.2f),
                                androidx.compose.ui.geometry.Size(3.dp.toPx(), h * 0.6f), androidx.compose.ui.geometry.CornerRadius(2.dp.toPx()))
                        }
                        .combinedClickable(
                            interactionSource = lineHover,
                            indication = null,
                            onClick = {
                                if (picking) { if (isPicked) picked.remove(i) else if (picked.size < 8 && line.text.isNotBlank()) picked.add(i) }
                                else if (synced) PlayerUi.seekTo(line.timeMs)
                            },
                            onLongClick = { if (line.text.isNotBlank()) { if (isPicked) picked.remove(i) else if (picked.size < 8) picked.add(i) } },
                        )
                        .padding(vertical = if (synced) 8.dp else 3.dp, horizontal = 10.dp)
                    // Word by word: always in sing mode, and in normal lyrics when the file times each word.
                    if (synced && active && !scrubbing && !picking && (sing || line.cues.isNotEmpty()) && line.text.isNotBlank()) {
                        KaraokeLine(line, l.getOrNull(i + 1)?.timeMs, now, size, rowMod)
                    } else {
                        Text(
                            line.text.ifBlank { "♪" },
                            fontSize = size,
                            lineHeight = if (!synced) 26.sp else size * 1.3f,
                            fontWeight = if (synced) FontWeight.Bold else FontWeight.Medium,
                            color = when {
                                !synced || isPicked -> JW.text
                                active -> if (scrubbing) highlight else JW.text
                                lineHovered -> JW.text.copy(alpha = 0.85f)
                                i < current -> JW.text.copy(alpha = 0.35f)
                                else -> JW.text.copy(alpha = if (sing) 0.42f else 0.5f)
                            },
                            modifier = rowMod,
                        )
                    }
                }
            }
            if (!following && current >= 0) {
                val above = current < (state.layoutInfo.visibleItemsInfo.firstOrNull()?.index ?: 0)
                val scope = rememberCoroutineScope()
                Row(
                    Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp).clip(RoundedCornerShape(20.dp))
                        .background(JW.surface2.copy(alpha = 0.95f))
                        .clickable { following = true; scope.launch { centre(animate = true) } }
                        .padding(horizontal = 16.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(if (above) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown, null, tint = highlight, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Back to the song", color = JW.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            }
            if (picking) ShareLyricsBar(t, picked.sorted().map { l[it].text }) { picked.clear() }
        }
    }
}

/** Shown while lyric lines are picked: share them as a card or as text. */
@Composable
private fun ShareLyricsBar(t: Track, lines: List<String>, onDone: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    val text = lines.joinToString("\n") + "\n\n— ${t.title}, ${t.artist}"
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("${lines.size} line${if (lines.size == 1) "" else "s"}", color = JW.dim, fontSize = 13.sp, modifier = Modifier.padding(start = 12.dp).weight(1f))
        TextButton(onClick = onDone) { Text("Cancel", color = JW.dim) }
        TextButton(onClick = { com.andy.sonica.ShareCard.shareText(ctx, text); onDone() }) { Text("Text") }
        androidx.compose.material3.Button(onClick = {
            busy = true
            scope.launch {
                val cover = runCatching { com.andy.sonica.ShareCard.cover(ctx, t) }.getOrNull()
                val bmp = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { com.andy.sonica.ShareCard.lyrics(lines, t.title, t.artist, cover) }
                com.andy.sonica.ShareCard.share(ctx, bmp, text)
                busy = false
                onDone()
            }
        }, enabled = !busy, modifier = Modifier.padding(end = 8.dp)) { Text("Share card") }
    }
}

/** The line being sung, lighting up word by word like a karaoke screen. */
@Composable
private fun KaraokeLine(line: LyricLine, nextMs: Long?, now: State<Long>, size: androidx.compose.ui.unit.TextUnit, modifier: Modifier) {
    val timing = remember(line, nextMs) { Lyrics.timing(line, nextMs) }
    val sung = Lyrics.sungChars(line.text, timing.first, timing.second, now.value)
    val bright = JW.text
    val text = line.text
    val styled = buildAnnotatedString {
        val full = sung.toInt().coerceIn(0, text.length)
        withStyle(SpanStyle(color = bright)) { append(text, 0, full) }
        // A soft edge a few letters wide, so the light moves smoothly instead of jumping a letter at a time.
        for (j in full until text.length) {
            val a = (1f - (j - sung + 1f) / 3f).coerceIn(0f, 1f)
            withStyle(SpanStyle(color = bright.copy(alpha = 0.38f + 0.62f * a))) { append(text[j]) }
        }
    }
    Text(styled, fontSize = size, lineHeight = size * 1.3f, fontWeight = FontWeight.Bold, modifier = modifier)
}

/** Sing mode and its vocals slider. */
@Composable
private fun SingControls(onSing: () -> Unit = {}) {
    val status = com.andy.sonica.AiKaraoke.status
    if (Karaoke.on && status.isNotEmpty()) {
        Text(status, color = JW.dim, fontSize = 12.sp, modifier = Modifier.fillMaxWidth().padding(start = 16.dp, top = 4.dp))
    }
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        val sing = Karaoke.on
        // (Sing itself is the button above the title; this row is just the vocals slider while singing.)
        if (sing) Spacer(Modifier.width(8.dp))
        if (!sing) Spacer(Modifier.weight(1f))
        if (sing) {
            Icon(Icons.Rounded.MicOff, "Vocals off", tint = JW.dim, modifier = Modifier.size(18.dp).clickable { Karaoke.changeVocals(0f) })
            Slider(
                Karaoke.vocals, { Karaoke.changeVocals(it) },
                modifier = Modifier.weight(1f).padding(horizontal = 6.dp),
                colors = SliderDefaults.colors(thumbColor = JW.accent, activeTrackColor = JW.accent),
            )
            Icon(Icons.Rounded.Mic, "Vocals full", tint = JW.dim, modifier = Modifier.size(18.dp).clickable { Karaoke.changeVocals(1f) })
            Spacer(Modifier.width(12.dp))
        }
        if (com.andy.sonica.Dj.active && !sing) {
            // Switch it up, with the DJ's icon (in the lyrics view; the player has it above the title).
            SwitchItUpButton()
        }
    }
}

/** Switch it up: tap for a different kind of set; hold to ask the DJ for anything. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SwitchItUpButton() {
    var asking by remember { mutableStateOf(false) }
    var held by remember { mutableStateOf(Settings.prefs.getBoolean("held_switch", false)) }
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val working = com.andy.sonica.Dj.working
    val color = if (working) JW.accent.copy(alpha = 0.6f) else JW.accent
    Box {
        Row(
            Modifier.clip(RoundedCornerShape(20.dp)).combinedClickable(
                onClick = { if (!working) com.andy.sonica.PlayerUi.djSwitch() },
                onLongClick = {
                    haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                    if (!held) { held = true; Settings.prefs.edit().putBoolean("held_switch", true).apply() }
                    asking = true
                },
            ).padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.GraphicEq, null, tint = color, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                if (working && com.andy.sonica.Dj.workingLabel.startsWith("Switching")) "Switching…" else "Switch it up",
                color = color, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
            )
        }
        // Like the repeat button: a small hint until it's been held once.
        if (!held) Text("hold to ask", fontSize = 10.sp, color = JW.dim, modifier = Modifier.align(Alignment.BottomCenter).offset(y = 6.dp))
    }
    if (asking) AskDjDialog { asking = false }
}

/** "Ask the DJ for anything" from the player: the same as the box on For You. */
@Composable
private fun AskDjDialog(onDone: () -> Unit) {
    var text by remember { mutableStateOf("") }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    val send = {
        val t = text.trim()
        if (t.isNotEmpty() && !com.andy.sonica.Dj.working) com.andy.sonica.PlayerUi.djRequest(t)
        onDone()
    }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDone,
        icon = { Icon(Icons.Rounded.GraphicEq, null, tint = JW.accent) },
        title = { Text("Ask the DJ") },
        text = {
            androidx.compose.material3.OutlinedTextField(
                text, { text = it },
                placeholder = { Text("Anything: \"two hours of melodic edm\"", fontSize = 14.sp) },
                singleLine = true,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Send),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSend = { send() }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
            LaunchedEffect(Unit) { focus.requestFocus() }
        },
        confirmButton = { TextButton(onClick = send, enabled = text.isNotBlank()) { Text("Play") } },
        dismissButton = { TextButton(onClick = onDone) { Text("Cancel") } },
    )
}

@Composable
private fun QueueSheet() {
    val order = PlayerUi.order
    val keys = PlayerUi.keys
    val cur = PlayerUi.index
    val pos = order.indexOf(cur).coerceAtLeast(0)
    val upcoming = order.drop(pos)
    val state = rememberLazyListState()
    val local = remember(upcoming, keys) { mutableStateListOf<Int>().apply { addAll(upcoming) } }
    // Rows are known by their song (and which copy, if it's queued twice), not by their place: after a removal the
    // next song took over the removed row's place, and with it its swiped-away state (a red bar left behind).
    val rowIds = remember(keys) { val seen = HashMap<String, Int>(); keys.map { k -> val n = (seen[k] ?: 0) + 1; seen[k] = n; "$k#$n" } }
    val canDrag = true
    val reorder = remember(upcoming, keys) {
        ReorderState(
            state, header = 0, minPos = 1, count = { local.size },
            onMove = { a, b -> local.add(b, local.removeAt(a)) },
            // Without shuffle, upcoming songs are the playlist from the current song on.
            onDrop = { from, to -> PlayerUi.move(cur + from, cur + to) },
        )
    }
    Column(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Up next", fontWeight = FontWeight.Bold, fontSize = 20.sp)
                Text(
                    "${upcoming.size} songs • ${formatTime(upcoming.sumOf { Library.get(keys.getOrNull(it))?.durationMs ?: 0L })}" +
                        (if (PlayerUi.shuffle) " • shuffled" else "") + " • hold ≡ to reorder, swipe to remove",
                    color = JW.dim, fontSize = 12.sp,
                )
            }
            TextButton(onClick = PlayerUi::clearUpcoming) { Text("Clear") }
        }
        HorizontalDivider(Modifier.padding(top = 8.dp, bottom = 4.dp), color = JW.text.copy(alpha = 0.08f))
        // Opens with the song that's playing fully in view at the top (it used to open part-scrolled under the header).
        LaunchedEffect(Unit) { state.scrollToItem(0) }
        Box(Modifier.fillMaxWidth().weight(1f)) {
        LazyColumn(state = state, modifier = Modifier.fillMaxSize().padding(end = 12.dp)) {
            itemsIndexed(local, key = { _, w -> rowIds.getOrElse(w) { "q$w" } }) { i, w ->
                val t = Library.get(keys.getOrNull(w)) ?: return@itemsIndexed
                val isCur = w == cur
                val dragging = reorder.isDragging(i)
                val hover = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                val hovered by hover.collectIsHoveredAsState()
                val row: @Composable () -> Unit = {
                    // See-through, so the player's cover color shows behind the list like everywhere else; the song
                    // playing and the one under the mouse are lifted a little, without the flat grey box.
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 1.dp).clip(RoundedCornerShape(10.dp))
                            .background(
                                androidx.compose.animation.animateColorAsState(
                                    when {
                                        dragging -> JW.surface2
                                        hovered -> Color.White.copy(alpha = 0.06f)
                                        isCur -> Color.White.copy(alpha = 0.035f)
                                        else -> Color.Transparent
                                    },
                                    androidx.compose.animation.core.tween(140), label = "row",
                                ).value,
                            )
                            .drawBehind {
                                // The song playing: a short accent bar at the left edge.
                                if (isCur) drawRoundRect(JW.accent, androidx.compose.ui.geometry.Offset(0f, size.height * 0.22f),
                                    androidx.compose.ui.geometry.Size(3.dp.toPx(), size.height * 0.56f), androidx.compose.ui.geometry.CornerRadius(2.dp.toPx()))
                            }
                            .clickable(interactionSource = hover, indication = null) { PlayerUi.jumpTo(w) }
                            .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Art(t.art, Modifier.size(42.dp), corner = 6.dp, size = 150)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(t.title, color = if (isCur) JW.accent else JW.text, fontWeight = if (isCur) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text((if (t.key in PlayerUi.smartKeys) "✨ Recommended • " else "") + if (isCur) "Now playing • ${t.artist}" else t.artist, color = JW.dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (!isCur && canDrag) DragHandle(reorder, i) else Spacer(Modifier.size(48.dp))
                    }
                }
                Box(
                    if (dragging) Modifier.zIndex(1f).graphicsLayer { translationY = reorder.offset; shadowElevation = 12f }
                    else Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null),
                ) {
                    if (isCur || reorder.draggingIndex != null) row() else SwipeToRemove(onRemove = { PlayerUi.removeAt(w) }) { row() }
                }
            }
        }
        androidx.compose.foundation.VerticalScrollbar(
            androidx.compose.foundation.rememberScrollbarAdapter(state),
            Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(vertical = 4.dp, horizontal = 2.dp),
            style = androidx.compose.foundation.ScrollbarStyle(
                minimalHeight = 32.dp, thickness = 6.dp, shape = RoundedCornerShape(3.dp), hoverDurationMillis = 250,
                unhoverColor = JW.text.copy(alpha = 0.22f), hoverColor = JW.text.copy(alpha = 0.5f),
            ),
        )
        }
    }
}

@Composable
private fun SleepSheet(onDone: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
        Text("Sleep timer", fontWeight = FontWeight.Bold, fontSize = 20.sp)
        Text("Music fades out and pauses.", color = JW.dim, fontSize = 13.sp)
        Spacer(Modifier.height(8.dp))
        listOf(5, 10, 15, 20, 30, 45, 60, 90).chunked(4).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { m ->
                    TextButton(onClick = { SleepTimer.start(m); onDone() }, modifier = Modifier.weight(1f).clip(CircleShape).background(JW.surface2)) {
                        Text("$m min")
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        TextButton(onClick = { SleepTimer.atEndOfTrack(); onDone() }, modifier = Modifier.fillMaxWidth()) { Text("At the end of this song") }
        if (SleepTimer.active) TextButton(onClick = { SleepTimer.cancel(); onDone() }, modifier = Modifier.fillMaxWidth()) { Text("Turn off timer", color = JW.accent) }
    }
}

@Composable
private fun SpeedSheet() {
    var speed by remember { mutableFloatStateOf(PlayerUi.speed) }
    var pitch by remember { mutableFloatStateOf(PlayerUi.pitch) }
    var skip by remember { mutableStateOf(Settings.skipSilence) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
        Text("Speed & pitch", fontWeight = FontWeight.Bold, fontSize = 20.sp)
        Spacer(Modifier.height(12.dp))
        Text("Speed  %.2fx".format(speed), color = JW.dim)
        Slider(speed, { speed = (it * 20).let { v -> Math.round(v) / 20f } }, valueRange = 0.5f..2f, onValueChangeFinished = { PlayerUi.setPlayback(speed, pitch) })
        Text("Pitch  %.2fx".format(pitch), color = JW.dim)
        Slider(pitch, { pitch = (it * 20).let { v -> Math.round(v) / 20f } }, valueRange = 0.5f..2f, onValueChangeFinished = { PlayerUi.setPlayback(speed, pitch) })
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Skip silence", modifier = Modifier.weight(1f))
            Switch(skip, { skip = it; PlayerUi.setSkipSilence(it) })
        }
        TextButton(onClick = { speed = 1f; pitch = 1f; PlayerUi.setPlayback(1f, 1f) }) { Text("Reset") }
        if (abs(speed - 1f) > 0.01f && abs(pitch - 1f) < 0.01f) Text("Tip: set pitch to match speed for a nightcore / slowed effect.", color = JW.faint, fontSize = 12.sp)
    }
}

/** One of the round buttons beside the title (Sing, block, thumbs down, share, add, heart). */
@Composable
private fun SideButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, active: Boolean, size: androidx.compose.ui.unit.Dp = 26.dp,
    box: androidx.compose.ui.unit.Dp = 46.dp, onClick: () -> Unit,
) {
    Box(Modifier.size(box).clip(CircleShape).clickable(onClickLabel = label, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = if (active) JW.accent else JW.text, modifier = Modifier.size(size))
    }
}

/**
 * Sharing the song: pick how it looks, then share the picture (or just the words). The cards: the record, the square
 * cover, a tall story and frosted glass. And every player look from Settings → Look (Glass, Click Wheel, Turntable,
 * VHS, Cassette, Neon…), shared as a picture of the player itself in that look.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShareSongSheet(t: Track, look: NpCtx, onDone: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val looks = NpThemes.all.filter { it.id != "default" }
    val options = com.andy.sonica.ShareCard.songStyles.map { it.id to it.name } + looks.map { it.id to it.name }
    var pick by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(if (Settings.discArt) "record" else "square") }
    val isLook = looks.any { it.id == pick }
    val cover by androidx.compose.runtime.produceState<com.andy.sonica.Bitmap?>(null, t.key) {
        value = runCatching { com.andy.sonica.ShareCard.cover(context, t) }.getOrNull()
    }
    val preview by androidx.compose.runtime.produceState<com.andy.sonica.Bitmap?>(null, pick, cover, isLook) {
        value = null
        if (!isLook) value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            com.andy.sonica.ShareCard.song(t.title, t.artist, t.album, cover, pick, 0.5f)
        }
    }
    val layer = androidx.compose.ui.graphics.rememberGraphicsLayer()
    var busy by remember { mutableStateOf(false) }
    val text = "${t.title} — ${t.artist}"
    ModalBottomSheet(onDismissRequest = onDone, containerColor = JW.surface) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 12.dp)) {
            Text("Share", fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 20.dp))
            androidx.compose.foundation.lazy.LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(options.size) { i ->
                    val (id, name) = options[i]
                    androidx.compose.material3.FilterChip(selected = pick == id, onClick = { pick = id }, label = { Text(name) })
                }
            }
            Box(Modifier.fillMaxWidth().height(430.dp).padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                if (isLook) {
                    // The player in that look, phone-sized but shown small; what's recorded is the full-size picture.
                    // A phone's size, the way the player looks there.
                    val fullW = 412.dp
                    val fullH = 892.dp
                    val k = (414.dp / fullH).coerceAtMost(1f)
                    Box(
                        Modifier.size(fullW * k, fullH * k).clip(RoundedCornerShape(16.dp))
                            // Only a picture: taps don't reach the player's buttons.
                            .pointerInput(Unit) {
                                awaitPointerEventScope {
                                    while (true) awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial).changes.forEach { it.consume() }
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier.requiredSize(fullW, fullH)
                                .graphicsLayer { scaleX = k; scaleY = k }
                                .drawWithContent {
                                    layer.record { this@drawWithContent.drawContent() }
                                    drawLayer(layer)
                                },
                        ) {
                            SonicaTheme(dark = true) {
                                Box(Modifier.fillMaxSize().background(DarkColors.bg)) { ThemedNowPlaying(pick, look) }
                            }
                        }
                    }
                } else {
                    val p = preview
                    if (p == null) CircularProgressIndicator(color = JW.accent)
                    else androidx.compose.foundation.Image(p.toComposeImageBitmap(), "Preview", Modifier.fillMaxHeight().clip(RoundedCornerShape(16.dp)))
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = { com.andy.sonica.ShareCard.shareText(context, text); onDone() }, modifier = Modifier.weight(1f)) { Text("Just the words") }
                Button(
                    enabled = !busy,
                    onClick = {
                        busy = true
                        scope.launch {
                            val bmp = if (isLook) {
                                runCatching { org.jetbrains.skia.Image.makeFromBitmap(layer.toImageBitmap().asSkiaBitmap()) }.getOrNull()
                            } else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                                com.andy.sonica.ShareCard.song(t.title, t.artist, t.album, cover, pick, 1f)
                            }
                            busy = false
                            if (bmp == null) { Library.toast("Couldn't make the picture"); return@launch }
                            com.andy.sonica.ShareCard.share(context, bmp, text)
                            onDone()
                        }
                    },
                    modifier = Modifier.weight(1f),
                ) { Text(if (busy) "Making it…" else "Share") }
            }
        }
    }
}

/** An icon with its name under it, beside the lyric above the title (Sing, DJ). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LabeledSideButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, active: Boolean, onLongClick: (() -> Unit)? = null, onClick: () -> Unit,
) {
    Column(
        Modifier.width(52.dp).clip(RoundedCornerShape(12.dp)).combinedClickable(onClick = onClick, onLongClick = onLongClick).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, label, tint = if (active) JW.accent else JW.text, modifier = Modifier.size(24.dp))
        Text(label, fontSize = 11.sp, color = if (active) JW.accent else JW.dim, maxLines = 1)
    }
}

/** The DJ, above the title on the right: "Start DJ" while it's off; while it's on, tap to switch it up and hold to ask for anything. */
@Composable
private fun DjSideButton() {
    var asking by remember { mutableStateOf(false) }
    val active = com.andy.sonica.Dj.active
    val working = com.andy.sonica.Dj.working
    LabeledSideButton(
        Icons.Rounded.GraphicEq,
        when { !active -> "Start DJ"; working -> "Mixing…"; else -> "Switch" },
        active,
        onLongClick = { asking = true },
    ) {
        when {
            !active -> com.andy.sonica.PlayerUi.startDj()
            !working -> com.andy.sonica.PlayerUi.djSwitch()
        }
    }
    if (asking) AskDjDialog { asking = false }
}

/** The seek bar for songs without a waveform: the played part sweeps through the song's colors; tap or drag to seek. */
@Composable
private fun GradientSeekBar(value: Float, palette: List<Color>, dragging: Boolean, onChange: (Float) -> Unit, onDone: () -> Unit) {
    val change by rememberUpdatedState(onChange)
    val done by rememberUpdatedState(onDone)
    val track = JW.text.copy(alpha = 0.16f)
    val stops = if (palette.size >= 2) palette else List(2) { palette.firstOrNull() ?: JW.accent }
    androidx.compose.foundation.Canvas(
        Modifier.fillMaxWidth().height(56.dp).padding(vertical = 4.dp)
            .pointerInput(Unit) { detectTapGestures { change((it.x / size.width).coerceIn(0f, 1f)); done() } }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { change((it.x / size.width).coerceIn(0f, 1f)) },
                    onDragEnd = { done() },
                    onDragCancel = { done() },
                ) { c, _ -> c.consume(); change((c.position.x / size.width).coerceIn(0f, 1f)) }
            },
    ) {
        val f = value.coerceIn(0f, 1f)
        val h = (if (dragging) 8.dp else 6.dp).toPx()
        val y = size.height / 2
        val r = androidx.compose.ui.geometry.CornerRadius(h / 2, h / 2)
        drawRoundRect(track, Offset(0f, y - h / 2), androidx.compose.ui.geometry.Size(size.width, h), r)
        if (f > 0f) drawRoundRect(Brush.horizontalGradient(stops, 0f, size.width), Offset(0f, y - h / 2), androidx.compose.ui.geometry.Size(size.width * f, h), r)
        val c = along(stops, f)
        drawCircle(c.copy(alpha = 0.3f), (if (dragging) 14.dp else 10.dp).toPx(), Offset(size.width * f, y))
        drawCircle(c, (if (dragging) 8.dp else 6.dp).toPx(), Offset(size.width * f, y))
    }
}
