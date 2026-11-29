package com.andy.jellywave.core.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.andy.jellywave.core.AppState
import com.andy.jellywave.core.Lyrics
import com.andy.jellywave.core.formatTime

/** The bar above the tabs: what's playing, play/pause, next; tap to open the full player. */
@Composable
fun PlayerBar(app: AppState, nav: Nav, wide: Boolean) {
    val p = app.player
    val t = p.current ?: return
    Column(Modifier.fillMaxWidth().background(JW.surface)) {
        // Only this reads the playhead, so the rest of the bar doesn't redraw while a song plays.
        Progress(app)
        Row(Modifier.fillMaxWidth().clickable { nav.nowPlaying = true }.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(app, t.art, 48.dp, px = 150)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                Text(t.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, color = JW.dim, fontSize = 13.sp)
            }
            if (wide) {
                IconButton(onClick = { p.toggleShuffle() }) { Icon(JwIcons.Shuffle, "Shuffle", tint = if (p.shuffle) JW.accent else JW.dim) }
                IconButton(onClick = { p.previous() }) { Icon(JwIcons.SkipPrevious, "Previous") }
            }
            FilledIconButton(onClick = { p.toggle() }) { Icon(if (p.playing) JwIcons.Pause else Icons.Rounded.PlayArrow, if (p.playing) "Pause" else "Play") }
            IconButton(onClick = { p.next() }) { Icon(JwIcons.SkipNext, "Next") }
            if (wide) {
                IconButton(onClick = { p.cycleRepeat() }) { RepeatIcon(p.repeat) }
                Icon(JwIcons.VolumeUp, null, tint = JW.dim, modifier = Modifier.padding(start = 8.dp))
                Slider(app.volume, { app.changeVolume(it) }, Modifier.width(120.dp))
            }
        }
    }
}

@Composable
private fun Progress(app: AppState) {
    val p = app.player
    val f = if (p.durationMs > 0) (p.positionMs.toFloat() / p.durationMs).coerceIn(0f, 1f) else 0f
    LinearProgressIndicator(progress = { f }, modifier = Modifier.fillMaxWidth().height(2.dp), color = JW.accent, trackColor = JW.surface2)
}

@Composable
private fun RepeatIcon(mode: Int) {
    Icon(if (mode == 2) JwIcons.RepeatOne else JwIcons.Repeat, "Repeat", tint = if (mode != 0) JW.accent else JW.dim)
}

/** The full player: art, seek bar, controls, and lyrics or the queue (side by side on wide screens). */
@Composable
fun NowPlayingScreen(app: AppState, nav: Nav, wide: Boolean) {
    val p = app.player
    val t = p.current
    if (t == null) { LaunchedEffect(Unit) { nav.nowPlaying = false }; return }
    var panel by rememberSaveable { mutableStateOf(if (wide) "lyrics" else "none") }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { nav.nowPlaying = false }) { Icon(Icons.Rounded.KeyboardArrowDown, "Close") }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { panel = if (panel == "lyrics") "none" else "lyrics" }) { Icon(JwIcons.Lyrics, "Lyrics", tint = if (panel == "lyrics") JW.accent else JW.dim) }
            IconButton(onClick = { panel = if (panel == "queue") "none" else "queue" }) { Icon(JwIcons.QueueMusic, "Queue", tint = if (panel == "queue") JW.accent else JW.dim) }
        }
        if (wide) {
            Row(Modifier.weight(1f).padding(horizontal = 24.dp)) {
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    PlayerMain(app, nav, Modifier.widthIn(max = 460.dp))
                }
                if (panel != "none") {
                    Spacer(Modifier.width(24.dp))
                    Box(Modifier.weight(1f).fillMaxHeight()) { Panel(app, nav, panel) }
                }
            }
        } else if (panel == "none") {
            Column(Modifier.weight(1f).padding(horizontal = 24.dp), verticalArrangement = Arrangement.Center) { PlayerMain(app, nav, Modifier) }
        } else {
            Box(Modifier.weight(1f)) { Panel(app, nav, panel) }
            MiniControls(app)
        }
    }
}

@Composable
private fun PlayerMain(app: AppState, nav: Nav, modifier: Modifier) {
    val p = app.player
    val t = p.current ?: return
    Column(modifier) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            Cover(app, t.art, maxWidth.coerceAtMost(460.dp), corner = 16.dp, px = 900, modifier = Modifier.align(Alignment.Center))
        }
        Spacer(Modifier.height(20.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(t.title, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(t.artist, color = JW.accent, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable { nav.go(Screen.ArtistDetail(t.artistOrAlbumArtist)) })
                Text(t.album, color = JW.dim, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable { nav.go(Screen.AlbumDetail(t.albumKey)) })
            }
            IconButton(onClick = { app.toggleFavorite(t) }) {
                val fav = app.isFavorite(t)
                Icon(if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, "Favorite", tint = if (fav) JW.accent else JW.dim)
            }
        }
        Spacer(Modifier.height(8.dp))
        SeekBar(app)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { p.toggleShuffle() }) { Icon(JwIcons.Shuffle, "Shuffle", tint = if (p.shuffle) JW.accent else JW.dim) }
            IconButton(onClick = { p.previous() }, Modifier.size(56.dp)) { Icon(JwIcons.SkipPrevious, "Previous", Modifier.size(36.dp)) }
            FilledIconButton(onClick = { p.toggle() }, Modifier.size(72.dp), colors = IconButtonDefaults.filledIconButtonColors(containerColor = JW.accent)) {
                Icon(if (p.playing) JwIcons.Pause else Icons.Rounded.PlayArrow, if (p.playing) "Pause" else "Play", Modifier.size(40.dp))
            }
            IconButton(onClick = { p.next() }, Modifier.size(56.dp)) { Icon(JwIcons.SkipNext, "Next", Modifier.size(36.dp)) }
            IconButton(onClick = { p.cycleRepeat() }) { RepeatIcon(p.repeat) }
        }
    }
}

@Composable
private fun SeekBar(app: AppState) {
    val p = app.player
    var dragging by remember { mutableStateOf<Float?>(null) }
    val dur = p.durationMs.coerceAtLeast(1)
    val f = dragging ?: (p.positionMs.toFloat() / dur).coerceIn(0f, 1f)
    Slider(f, { dragging = it }, onValueChangeFinished = { dragging?.let { p.seek((it * dur).toLong()) }; dragging = null })
    Row(Modifier.fillMaxWidth()) {
        Text(formatTime((f * dur).toLong()), color = JW.dim, fontSize = 12.sp)
        Spacer(Modifier.weight(1f))
        Text(formatTime(p.durationMs), color = JW.dim, fontSize = 12.sp)
    }
}

@Composable
private fun MiniControls(app: AppState) {
    val p = app.player
    Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp)) {
        SeekBar(app)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            IconButton(onClick = { p.previous() }) { Icon(JwIcons.SkipPrevious, "Previous") }
            FilledIconButton(onClick = { p.toggle() }) { Icon(if (p.playing) JwIcons.Pause else Icons.Rounded.PlayArrow, "Play/pause") }
            IconButton(onClick = { p.next() }) { Icon(JwIcons.SkipNext, "Next") }
        }
    }
}

@Composable
private fun Panel(app: AppState, nav: Nav, panel: String) {
    if (panel == "queue") QueuePanel(app, nav) else LyricsPanel(app)
}

@Composable
private fun LyricsPanel(app: AppState) {
    val p = app.player
    val lines = p.lyrics
    when {
        lines == null -> Text(if (p.lyricsLoading) "Looking for lyrics…" else "", color = JW.dim, modifier = Modifier.padding(24.dp))
        lines.isEmpty() -> Text("No lyrics for this song.", color = JW.dim, modifier = Modifier.padding(24.dp))
        lines.first().timeMs < 0 -> LazyColumn(Modifier.fillMaxSize().padding(horizontal = 24.dp)) {
            itemsIndexed(lines) { _, l -> Text(l.text, fontSize = 20.sp, color = JW.text, modifier = Modifier.padding(vertical = 6.dp)) }
        }
        else -> {
            val state = rememberLazyListState()
            // Reading the playhead only to pick the line: the list redraws when the line changes, not every frame.
            val cur by remember(lines) { derivedStateOf { Lyrics.current(lines, p.positionMs) } }
            LaunchedEffect(cur) { if (cur >= 0) state.animateScrollToItem((cur - 2).coerceAtLeast(0)) }
            LazyColumn(Modifier.fillMaxSize().padding(horizontal = 24.dp), state = state) {
                item { Spacer(Modifier.height(40.dp)) }
                itemsIndexed(lines) { i, l ->
                    val a by animateFloatAsState(if (i == cur) 1f else if (i < cur) 0.35f else 0.55f)
                    Text(
                        l.text.ifBlank { "♪" },
                        fontSize = 24.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Start,
                        color = JW.text.copy(alpha = a),
                        modifier = Modifier.fillMaxWidth().clickable { p.seek(l.timeMs) }.padding(vertical = 8.dp),
                    )
                }
                item { Spacer(Modifier.height(200.dp)) }
            }
        }
    }
}

@Composable
private fun QueuePanel(app: AppState, nav: Nav) {
    val p = app.player
    val state = rememberLazyListState(initialFirstVisibleItemIndex = p.index.coerceAtLeast(0))
    LazyColumn(Modifier.fillMaxSize(), state = state) {
        itemsIndexed(p.queue, key = { i, t -> "$i" + t.key }) { i, t ->
            Row(Modifier.fillMaxWidth().clickable { p.playAt(i) }.padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Cover(app, t.art, 40.dp, px = 120)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (i == p.index) JW.accent else JW.text)
                    Text(t.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, color = JW.dim, fontSize = 13.sp)
                }
                if (i != p.index) IconButton(onClick = { p.removeAt(i) }) { Icon(Icons.Rounded.Close, "Remove", tint = JW.faint) }
            }
        }
    }
}
