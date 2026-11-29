package com.andy.jellywave.ui

import android.graphics.drawable.BitmapDrawable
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
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreVert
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
import androidx.compose.material.icons.rounded.MicOff
import com.andy.jellywave.Karaoke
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
import androidx.compose.ui.zIndex
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import coil.imageLoader
import coil.request.ImageRequest
import com.andy.jellywave.Library
import com.andy.jellywave.LyricLine
import com.andy.jellywave.Lyrics
import com.andy.jellywave.PlayerUi
import com.andy.jellywave.Settings
import com.andy.jellywave.SleepTimer
import com.andy.jellywave.Source
import com.andy.jellywave.Track
import com.andy.jellywave.Viz
import com.andy.jellywave.Waveforms
import com.andy.jellywave.formatTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.abs

/** Pulls a color out of the cover art for the background, like Poweramp does. */
@Composable
fun rememberArtColor(art: String?): Color {
    val ctx = LocalContext.current
    var color by remember { mutableStateOf(JW.accent.copy(alpha = 0.5f)) }
    LaunchedEffect(art, Settings.dynamicColors) {
        if (art == null || !Settings.dynamicColors) {
            color = JW.accent.copy(alpha = 0.5f)
            return@LaunchedEffect
        }
        val model = Library.artModel(art, 200) ?: return@LaunchedEffect
        val req = ImageRequest.Builder(ctx).data(model).allowHardware(false).size(160).build()
        val bmp = (ctx.imageLoader.execute(req).drawable as? BitmapDrawable)?.bitmap ?: return@LaunchedEffect
        val p = withContext(Dispatchers.Default) { androidx.palette.graphics.Palette.from(bmp).generate() }
        val sw = p.vibrantSwatch ?: p.lightVibrantSwatch ?: p.dominantSwatch ?: p.mutedSwatch ?: return@LaunchedEffect
        color = Color(sw.rgb)
    }
    return animateColorAsState(color, tween(600), label = "artColor").value
}

/**
 * Finamp's look: the cover art, heavily blurred, fills the background behind the player, with a dark fade
 * on top so the controls stay easy to read. Follows the "colors from cover art" setting.
 */
@Composable
internal fun androidx.compose.foundation.layout.BoxScope.BlurredArt(t: Track) {
    if (!Settings.dynamicColors || android.os.Build.VERSION.SDK_INT < 31) return
    val ctx = LocalContext.current
    val model = Library.artModel(t.art ?: com.andy.jellywave.ArtLookup.urlFor(t), 300) ?: return
    coil.compose.AsyncImage(
        model = ImageRequest.Builder(ctx).data(model).crossfade(700).build(),
        contentDescription = null,
        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
        alpha = 0.75f,
        modifier = Modifier.matchParentSize().blur(70.dp),
    )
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
    val tint = rememberArtColor(t.art ?: com.andy.jellywave.ArtLookup.urlFor(t))
    var progress by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(t.key) {
        while (true) {
            val d = PlayerUi.duration()
            progress = if (d > 0) (PlayerUi.position().toFloat() / d).coerceIn(0f, 1f) else 0f
            delay(500)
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
            Art(t.art, Modifier.size(44.dp), corner = 6.dp, size = 150, track = t)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(t.title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(t.artist, color = JW.dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
    val tint = rememberArtColor(t?.art ?: t?.let { com.andy.jellywave.ArtLookup.urlFor(it) })
    var showLyrics by remember { mutableStateOf(Settings.lyricsOpen) }
    var lyricLines by remember(t?.key) { mutableStateOf<List<LyricLine>?>(null) }
    LaunchedEffect(t?.key, Lyrics.updated) { if (t != null) lyricLines = Lyrics.load(t) }
    var wave by remember(t?.key) { mutableStateOf<FloatArray?>(null) }
    LaunchedEffect(t?.key, Settings.waveform) { wave = if (t != null && Settings.waveform) Waveforms.load(t) else null }
    var sheet by remember { mutableStateOf<String?>(null) }
    var menu by remember { mutableStateOf(false) }
    // Where your finger is on the seek bar while you drag it; the lyrics follow it.
    var scrubMs by remember(t?.key) { mutableStateOf<Long?>(null) }

    var pos by remember { mutableLongStateOf(0L) }
    var dur by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        while (true) {
            pos = PlayerUi.position()
            dur = PlayerUi.duration()
            delay(if (showLyrics) 100 else 250)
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
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.Rounded.KeyboardArrowDown, "Close", modifier = Modifier.size(30.dp)) }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        when {
                            com.andy.jellywave.Dj.active -> "DJ • " + com.andy.jellywave.Dj.setLabel.uppercase()
                            t.source == Source.JELLYFIN -> (if (com.andy.jellywave.Server.owns(t)) com.andy.jellywave.Server.label.uppercase() else "SERVER") + if (com.andy.jellywave.Downloads.has(t.id)) " • DOWNLOADED" else " • STREAMING"
                            else -> "ON THIS PHONE"
                        },
                        fontSize = 11.sp, letterSpacing = 1.5.sp, color = JW.dim,
                    )
                    Text(t.album, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { nav.push(Route.DevicesR) }) {
                    Icon(Icons.Rounded.Cast, "Cast and devices", tint = if (com.andy.jellywave.Engine.casting) JW.accent else JW.text)
                }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "More") }
                    TrackMenu(listOf(t), menu, { menu = false })
                }
            }

            Box(Modifier.fillMaxWidth().weight(1f).padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                AnimatedContent(showLyrics, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "lyrics") { lyrics ->
                    if (lyrics) {
                        LyricsView(t, lyricLines, scrubMs, Modifier.fillMaxSize())
                    } else {
                        var drag by remember { mutableFloatStateOf(0f) }
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Art(
                                t.art,
                                Modifier.fillMaxWidth().aspectRatio(1f)
                                    .pointerInput(t.key) {
                                        detectHorizontalDragGestures(
                                            onDragEnd = {
                                                if (drag < -150) PlayerUi.next() else if (drag > 150) PlayerUi.previous()
                                                drag = 0f
                                            },
                                            onHorizontalDrag = { _, a -> drag += a },
                                        )
                                    },
                                corner = 18.dp,
                                size = 1000,
                                track = t,
                            )
                        }
                    }
                }
            }

            if (Settings.visualizer && !showLyrics) VizBars(Modifier.fillMaxWidth().height(34.dp).padding(bottom = 6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(t.title, fontSize = 23.sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.basicMarquee())
                    Text(
                        t.artist,
                        fontSize = 16.sp,
                        color = JW.dim,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clickable { nav.push(Route.ArtistR(t.artistOrAlbumArtist)) },
                    )
                }
                val fav = Library.isFavorite(t)
                IconButton(onClick = { Library.toggleFavorite(t) }) {
                    Icon(if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, "Favorite", tint = if (fav) JW.accent else JW.text)
                }
            }

            val ll = lyricLines
            if (!showLyrics && ll != null && ll.isNotEmpty() && ll.first().timeMs >= 0) {
                LyricPreview(ll, scrubMs) { showLyrics = true; Settings.lyricsOpen = true }
            }
            SeekBar(pos, dur, wave) { scrubMs = it }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = PlayerUi::toggleShuffle) {
                    Icon(Icons.Rounded.Shuffle, "Shuffle", tint = if (PlayerUi.shuffle) JW.accent else JW.dim)
                }
                IconButton(onClick = PlayerUi::previous, modifier = Modifier.size(56.dp)) {
                    Icon(Icons.Rounded.SkipPrevious, "Previous", modifier = Modifier.size(40.dp))
                }
                FilledIconButton(
                    onClick = PlayerUi::toggle,
                    modifier = Modifier.size(76.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = JW.text, contentColor = JW.bg),
                ) {
                    if (PlayerUi.buffering && !PlayerUi.isPlaying) CircularProgressIndicator(Modifier.size(30.dp), color = JW.bg, strokeWidth = 3.dp)
                    else Icon(if (PlayerUi.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Play/pause", modifier = Modifier.size(44.dp))
                }
                IconButton(onClick = PlayerUi::next, modifier = Modifier.size(56.dp)) {
                    Icon(Icons.Rounded.SkipNext, "Next", modifier = Modifier.size(40.dp))
                }
                // Tap: repeat off / all / one. Hold: choose a radio mode.
                val radioOn = Settings.radioMode != "off"
                val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
                Box(
                    Modifier.size(48.dp).clip(CircleShape).combinedClickable(
                        onClick = PlayerUi::cycleRepeat,
                        onLongClick = { haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress); sheet = "radio" },
                    ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        when {
                            radioOn -> Icons.Rounded.Radio
                            PlayerUi.repeat == Player.REPEAT_MODE_ONE -> Icons.Rounded.RepeatOne
                            else -> Icons.Rounded.Repeat
                        },
                        if (radioOn) "Radio: ${com.andy.jellywave.Radio.title(Settings.radioMode)}" else "Repeat",
                        tint = if (radioOn || PlayerUi.repeat != Player.REPEAT_MODE_OFF) JW.accent else JW.dim,
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.SpaceAround) {
                ActionButton(Icons.Rounded.FormatQuote, "Lyrics", showLyrics) { showLyrics = !showLyrics; Settings.lyricsOpen = showLyrics }
                ActionButton(Icons.Rounded.Equalizer, "EQ", com.andy.jellywave.Eq.enabled) { nav.push(Route.EqR) }
                ActionButton(Icons.Rounded.Timer, sleepLabel(), SleepTimer.active) { sheet = "sleep" }
                ActionButton(Icons.Rounded.Speed, if (PlayerUi.speed != 1f) "%.2fx".format(PlayerUi.speed) else "Speed", PlayerUi.speed != 1f || PlayerUi.pitch != 1f) { sheet = "speed" }
                ActionButton(Icons.AutoMirrored.Rounded.QueueMusic, "Queue", false) { sheet = "queue" }
            }
        }
    }

    if (sheet != null) {
        val state = rememberModalBottomSheetState(skipPartiallyExpanded = sheet == "queue")
        ModalBottomSheet(onDismissRequest = { sheet = null }, sheetState = state, containerColor = JW.surface) {
            when (sheet) {
                "queue" -> QueueSheet()
                "sleep" -> SleepSheet { sheet = null }
                "radio" -> RadioSheet { sheet = null }
                else -> SpeedSheet()
            }
        }
    }
}

/** Hold the repeat button: what to play when the queue runs out. */
@Composable
private fun RadioSheet(onDone: () -> Unit) {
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
        com.andy.jellywave.Radio.modes.forEach { m -> row(m.id, m.title, m.subtitle, icons[m.id] ?: Icons.Rounded.Radio) }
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
private fun ActionButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, on: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.clip(CircleShape).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, label, tint = if (on) JW.accent else JW.text, modifier = Modifier.size(22.dp))
        Text(label, fontSize = 11.sp, color = if (on) JW.accent else JW.dim, maxLines = 1)
    }
}

@Composable
private fun SeekBar(pos: Long, dur: Long, wave: FloatArray?, onScrub: (Long?) -> Unit = {}) {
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
    val onChange: (Float) -> Unit = { dragging = true; value = it }
    val onDone: () -> Unit = {
        val ms = (value * dur).toLong()
        pending = ms
        PlayerUi.seekTo(ms)
        dragging = false
    }
    Column {
        if (wave != null) {
            WaveBar(wave, shown, if (dragging) played else null, onChange, onDone)
        } else {
            Slider(
                value = shown,
                onValueChange = onChange,
                onValueChangeFinished = onDone,
                colors = SliderDefaults.colors(
                    thumbColor = if (dragging) JW.accent else JW.text,
                    activeTrackColor = if (dragging) JW.accent else JW.text,
                    inactiveTrackColor = JW.text.copy(alpha = 0.2f),
                ),
            )
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
            Text(
                formatTime(shownMs), fontSize = 12.sp, modifier = Modifier.weight(1f),
                color = if (dragging) JW.accent else JW.dim, fontWeight = if (dragging) FontWeight.Bold else null,
            )
            Text("-" + formatTime((dur - shownMs).coerceAtLeast(0)), fontSize = 12.sp, color = JW.dim)
        }
    }
}

/**
 * The seek bar drawn as the song's waveform. Tap or drag anywhere on it. While you drag ([playing] is where the
 * song really is), the part between there and your finger lights up in the accent color, with a line at your finger.
 */
@Composable
private fun WaveBar(wave: FloatArray, progress: Float, playing: Float?, onChange: (Float) -> Unit, onDone: () -> Unit) {
    val change by rememberUpdatedState(onChange)
    val done by rememberUpdatedState(onDone)
    Canvas(
        Modifier.fillMaxWidth().height(52.dp).padding(vertical = 4.dp).pointerInput(Unit) {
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
        val n = wave.size
        val w = size.width / n
        val mid = size.height / 2f
        for (i in 0 until n) {
            val h = (wave[i] * size.height).coerceAtLeast(w * 0.6f)
            val x = i * w + w / 2f
            val f = (i + 0.5f) / n
            val color = when {
                playing == null -> if (f <= progress) JW.text else JW.text.copy(alpha = 0.25f)
                f <= minOf(playing, progress) -> JW.text
                f <= maxOf(playing, progress) -> JW.accent
                else -> JW.text.copy(alpha = 0.25f)
            }
            // Bars right under your finger grow a little, so you can see exactly where you are.
            val grow = if (playing != null) 1f + 0.35f * (1f - (abs(f - progress) * n / 3f)).coerceIn(0f, 1f) else 1f
            val hh = (h * grow).coerceAtMost(size.height)
            drawLine(
                color = color,
                start = Offset(x, mid - hh / 2f),
                end = Offset(x, mid + hh / 2f),
                strokeWidth = w * 0.62f,
                cap = StrokeCap.Round,
            )
        }
        if (playing != null) {
            val fx = progress * size.width
            drawLine(JW.accent, Offset(fx, 0f), Offset(fx, size.height), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
        }
    }
}

/** Live bars that move with the music. */
@Composable
private fun VizBars(modifier: Modifier) {
    val bands = 36
    val levels = remember { FloatArray(bands) }
    val tmp = remember { FloatArray(bands) }
    var frame by remember { mutableIntStateOf(0) }
    DisposableEffect(Unit) {
        Viz.enabled = true
        onDispose { Viz.enabled = false }
    }
    LaunchedEffect(Unit) {
        while (true) {
            Viz.spectrum(tmp)
            for (i in 0 until bands) {
                val v = tmp[i]
                levels[i] = if (v > levels[i]) levels[i] * 0.4f + v * 0.6f else levels[i] * 0.86f + v * 0.14f
            }
            frame++
            delay(33)
        }
    }
    Canvas(modifier) {
        if (frame < 0) return@Canvas
        val w = size.width / bands
        for (i in 0 until bands) {
            val h = (levels[i] * size.height).coerceAtLeast(2f)
            val x = i * w + w / 2f
            drawLine(
                color = JW.text.copy(alpha = 0.3f + 0.5f * levels[i]),
                start = Offset(x, size.height),
                end = Offset(x, size.height - h),
                strokeWidth = w * 0.55f,
                cap = StrokeCap.Round,
            )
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
            if (PlayerUi.isPlaying) { s.longValue = PlayerUi.position(); delay(33) }
            else { s.longValue = PlayerUi.position(); delay(250) }
        }
    }
    return s
}

/** The lyric line being sung, under the song title. */
@Composable
private fun LyricPreview(lines: List<LyricLine>, scrubMs: Long?, onOpen: () -> Unit) {
    val head by rememberPlayhead()
    val now = scrubMs ?: head
    val idx = lines.indexOfLast { it.timeMs <= now + Lyrics.LEAD_MS }
    Text(
        lines.getOrNull(idx)?.text?.ifBlank { "♪" } ?: "♪",
        color = if (scrubMs != null) JW.accent else JW.text.copy(alpha = 0.85f),
        fontSize = 15.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp).clickable(onClick = onOpen),
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun LyricsView(t: Track, lines: List<LyricLine>?, scrubMs: Long?, modifier: Modifier) {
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
            if (!synced && t.key in com.andy.jellywave.AiKaraoke.timing) {
                Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = JW.accent)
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
            LaunchedEffect(current) {
                if (current >= 0) {
                    // While you scrub the seek bar the lyrics jump along with your finger; otherwise they glide.
                    if (scrubbing) state.scrollToItem((current - 2).coerceAtLeast(0))
                    else state.animateScrollToItem((current - 2).coerceAtLeast(0))
                }
            }
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = state, contentPadding = PaddingValues(vertical = 40.dp)) {
                itemsIndexed(l) { i, line ->
                    val active = i == current
                    val size = if (!synced) 18.sp else if (sing) 28.sp else 24.sp
                    val isPicked = i in picked
                    val rowMod = Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isPicked) JW.accent.copy(alpha = 0.28f) else Color.Transparent)
                        .combinedClickable(
                            onClick = {
                                if (picking) { if (isPicked) picked.remove(i) else if (picked.size < 8 && line.text.isNotBlank()) picked.add(i) }
                                else if (synced) PlayerUi.seekTo(line.timeMs)
                            },
                            onLongClick = { if (line.text.isNotBlank()) { if (isPicked) picked.remove(i) else if (picked.size < 8) picked.add(i) } },
                        )
                        .padding(vertical = if (synced) 8.dp else 3.dp, horizontal = if (isPicked) 6.dp else 0.dp)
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
                                active -> if (scrubbing) JW.accent else JW.text
                                i < current -> JW.text.copy(alpha = 0.35f)
                                else -> JW.text.copy(alpha = if (sing) 0.42f else 0.5f)
                            },
                            modifier = rowMod,
                        )
                    }
                }
            }
            if (picking) ShareLyricsBar(t, picked.sorted().map { l[it].text }) { picked.clear() } else SingControls()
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
        TextButton(onClick = { com.andy.jellywave.ShareCard.shareText(ctx, text); onDone() }) { Text("Text") }
        androidx.compose.material3.Button(onClick = {
            busy = true
            scope.launch {
                val cover = runCatching { com.andy.jellywave.ShareCard.cover(ctx, t) }.getOrNull()
                val bmp = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { com.andy.jellywave.ShareCard.lyrics(lines, t.title, t.artist, cover) }
                com.andy.jellywave.ShareCard.share(ctx, bmp, text)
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
private fun SingControls() {
    val status = com.andy.jellywave.AiKaraoke.status
    if (Karaoke.on && status.isNotEmpty()) {
        Text(status, color = JW.dim, fontSize = 12.sp, modifier = Modifier.fillMaxWidth().padding(start = 16.dp, top = 4.dp))
    }
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        val sing = Karaoke.on
        TextButton(onClick = Karaoke::toggle) {
            Icon(Icons.Rounded.Mic, null, tint = if (sing) JW.accent else JW.dim, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
            Text("Sing", color = if (sing) JW.accent else JW.dim, fontWeight = if (sing) FontWeight.Bold else FontWeight.Medium)
        }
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
    }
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
        HorizontalDivider(Modifier.padding(top = 8.dp), color = JW.surface2)
        LazyColumn(state = state, modifier = Modifier.fillMaxWidth()) {
            itemsIndexed(local, key = { _, w -> "q$w" }) { i, w ->
                val t = Library.get(keys.getOrNull(w)) ?: return@itemsIndexed
                val isCur = w == cur
                val dragging = reorder.isDragging(i)
                val row: @Composable () -> Unit = {
                    Row(
                        Modifier.fillMaxWidth().background(if (isCur) JW.accent.copy(alpha = 0.12f) else JW.surface)
                            .clickable { PlayerUi.jumpTo(w) }.padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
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
                    else Modifier.animateItem(),
                ) {
                    if (isCur || reorder.draggingIndex != null) row() else SwipeToRemove(onRemove = { PlayerUi.removeAt(w) }) { row() }
                }
            }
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
