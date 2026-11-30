package com.andy.jellywave.core.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil3.compose.AsyncImage
import com.andy.jellywave.core.AppState
import com.andy.jellywave.core.Lyrics
import com.andy.jellywave.core.RadioBrowser
import com.andy.jellywave.core.Track
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The songs waiting to be put in a playlist (the "add to a playlist" box is open while this isn't null). */
object PlaylistPicker {
    var tracks by mutableStateOf<List<Track>?>(null)
}

/** Picks one of the server's playlists for [PlaylistPicker.tracks], or makes a new one with them. */
@Composable
fun AddToPlaylistDialog(app: AppState) {
    val tracks = PlaylistPicker.tracks ?: return
    var naming by remember(tracks) { mutableStateOf(false) }
    var name by remember(tracks) { mutableStateOf("") }
    var busy by remember(tracks) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun close() { PlaylistPicker.tracks = null }
    fun run(block: suspend () -> Boolean) {
        busy = true
        scope.launch { if (block()) close(); busy = false }
    }
    AlertDialog(
        onDismissRequest = { if (!busy) close() },
        title = { Text(if (naming) "New playlist" else "Add to a playlist") },
        text = {
            if (naming) {
                OutlinedTextField(name, { name = it }, singleLine = true, placeholder = { Text("Name") }, modifier = Modifier.fillMaxWidth())
            } else {
                LazyColumn(Modifier.heightIn(max = 380.dp)) {
                    item {
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { naming = true }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(44.dp).clip(RoundedCornerShape(6.dp)).background(JW.surface2), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Add, null) }
                            Spacer(Modifier.width(12.dp))
                            Text("New playlist", fontWeight = FontWeight.SemiBold)
                        }
                    }
                    items(app.playlists, key = { it.id }) { p ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(enabled = !busy) { run { app.addToPlaylist(p, tracks) } }.padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Cover(app, p.art, 44.dp, px = 120)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(p.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${p.count} songs", color = JW.dim, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (naming) TextButton(onClick = { run { app.newPlaylist(name.trim(), tracks) } }, enabled = name.isNotBlank() && !busy) { Text("Make it") }
        },
        dismissButton = {
            TextButton(onClick = { if (naming) naming = false else close() }, enabled = !busy) { Text(if (naming) "Back" else "Cancel") }
        },
    )
}

/** The line being sung and the next one, under the title (tap for all the lyrics). Only for timed lyrics. */
@Composable
fun LyricPreview(app: AppState, color: Color, onOpen: () -> Unit) {
    val p = app.player
    val lines = p.lyrics
    Box(Modifier.fillMaxWidth().height(58.dp)) {
        if (lines == null || lines.isEmpty() || lines.first().timeMs < 0) return@Box
        val cur by remember(lines) { derivedStateOf { Lyrics.current(lines, p.positionMs) } }
        Crossfade(cur, Modifier.fillMaxSize().clickable(onClick = onOpen), tween(250), label = "lyric line") { i ->
            Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                val now = lines.getOrNull(i)?.text?.ifBlank { "♪" } ?: "♪"
                val next = lines.getOrNull(i + 1)?.text.orEmpty()
                Text(now, color = color, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(next, color = JW.dim, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** The cover, heavily blurred, filling the player behind everything, darkened toward the bottom for the controls. */
@Composable
fun BlurredCover(app: AppState, art: String?, modifier: Modifier = Modifier) {
    Box(modifier) {
        Crossfade(art, Modifier.fillMaxSize(), tween(450), label = "blurred cover") { a ->
            val url = remember(a, app.active) { app.imageUrl(a, 200) }
            if (url != null) {
                AsyncImage(url, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().blur(60.dp).graphicsLayer { alpha = 0.6f })
            }
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to JW.bg.copy(alpha = 0.35f), 0.55f to JW.bg.copy(alpha = 0.7f), 1f to JW.bg.copy(alpha = 0.94f))))
    }
}

/** "JELLYFIN • STREAMING" over the song's format ("FLAC • 1,008 KBPS"), above the cover. */
@Composable
fun FormatLine(app: AppState, t: Track) {
    val radio = RadioBrowser.isRadio(t)
    val q by produceState<String?>(null, t.key) { value = if (radio) null else app.quality(t) }
    val top = (if (app.privateSession) "PRIVATE • " else "") +
        (if (radio) "INTERNET RADIO" else listOfNotNull(app.active?.kind?.label?.uppercase(), "STREAMING").joinToString(" • "))
    val converted = if (!radio && app.quality > 0) " → ${app.quality} KBPS" else ""
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(top, color = JW.text.copy(alpha = 0.72f), fontSize = 11.sp, letterSpacing = 1.6.sp, maxLines = 1)
        Text((q?.uppercase() ?: "") + converted, color = JW.text.copy(alpha = 0.5f), fontSize = 11.sp, letterSpacing = 1.2.sp, maxLines = 1)
    }
}

/** One of the buttons along the bottom of the player: an icon with a word under it. */
@Composable
fun PlayerAction(icon: ImageVector, label: String, active: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, label, tint = if (active) JW.accent else JW.text, modifier = Modifier.size(24.dp))
        Spacer(Modifier.height(3.dp))
        Text(label, color = if (active) JW.accent else JW.dim, fontSize = 12.sp, maxLines = 1)
    }
}

/** Sleep timer: stop after a while, or at the end of the song. Shows the minutes left while it's on. */
@Composable
fun SleepAction(app: AppState) {
    val p = app.player
    var open by remember { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(kotlinx.datetime.Clock.System.now().toEpochMilliseconds()) }
    LaunchedEffect(p.sleepAtMs) {
        while (p.sleepAtMs != null) {
            now = kotlinx.datetime.Clock.System.now().toEpochMilliseconds()
            delay(5_000)
        }
    }
    val label = when {
        p.sleepAfterSong -> "End of song"
        p.sleepAtMs != null -> "${(((p.sleepAtMs ?: 0) - now) / 60_000 + 1).coerceAtLeast(1)} min"
        else -> "Sleep"
    }
    Box {
        PlayerAction(JwIcons.Bedtime, label, p.sleepAtMs != null || p.sleepAfterSong) { open = true }
        DropdownMenu(open, { open = false }) {
            val on = p.sleepAtMs != null || p.sleepAfterSong
            if (on) DropdownMenuItem({ Text("Turn off") }, { open = false; p.setSleep(0) })
            for (m in listOf(15, 30, 45, 60, 90)) DropdownMenuItem({ Text("$m minutes") }, { open = false; p.setSleep(m) })
            DropdownMenuItem({ Text("End of this song") }, { open = false; p.setSleep(0, endOfSong = true) })
        }
    }
}

/** Playback speed (the pitch stays the same). */
@Composable
fun SpeedAction(app: AppState) {
    var open by remember { mutableStateOf(false) }
    val s = app.speed
    Box {
        PlayerAction(JwIcons.Speed, if (s == 1f) "Speed" else speedText(s), s != 1f) { open = true }
        DropdownMenu(open, { open = false }) {
            for (v in listOf(0.75f, 0.9f, 1f, 1.1f, 1.25f, 1.5f, 2f)) {
                DropdownMenuItem(
                    { Text(if (v == 1f) "Normal" else speedText(v)) },
                    { open = false; app.changeSpeed(v) },
                    trailingIcon = { if (v == s) Icon(Icons.Rounded.Check, null, tint = JW.accent) },
                )
            }
        }
    }
}

private fun speedText(v: Float): String {
    val hundredths = kotlin.math.round(v * 100).toInt()
    val whole = hundredths / 100
    val frac = (hundredths % 100).toString().padStart(2, '0').trimEnd('0')
    return (if (frac.isEmpty()) "$whole" else "$whole.$frac") + "×"
}

/**
 * The queue: drag a song by its handle to move it, swipe it left to take it out (not the one playing), tap to
 * play it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueList(app: AppState, nav: Nav) {
    val p = app.player
    val state = rememberLazyListState(initialFirstVisibleItemIndex = p.index.coerceAtLeast(0))
    var dragFrom by remember { mutableStateOf<Int?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    val rowPx = with(LocalDensity.current) { 60.dp.toPx() }
    // Each entry keeps its key while songs move around it (the same song twice gets "#1", "#2"…).
    val keys = remember(p.queue) {
        val seen = HashMap<String, Int>()
        p.queue.map { t -> val n = (seen[t.key] ?: 0) + 1; seen[t.key] = n; "${t.key}#$n" }
    }
    LazyColumn(Modifier.fillMaxSize(), state = state) {
        itemsIndexed(p.queue, key = { i, _ -> keys.getOrElse(i) { "x$i" } }) { i, t ->
            val index by rememberUpdatedState(i)
            val playingThis = i == p.index
            val dragging = dragFrom == i
            val dismiss = rememberSwipeToDismissBoxState(confirmValueChange = { v ->
                if (v == SwipeToDismissBoxValue.EndToStart && index != p.index) { p.removeAt(index); true } else false
            })
            SwipeToDismissBox(
                dismiss,
                enableDismissFromStartToEnd = false,
                enableDismissFromEndToStart = !playingThis,
                modifier = Modifier.zIndex(if (dragging) 1f else 0f).graphicsLayer { translationY = if (dragging) dragOffset else 0f },
                backgroundContent = {
                    Box(Modifier.fillMaxSize().background(Color(0xFFB3261E)).padding(end = 24.dp), contentAlignment = Alignment.CenterEnd) {
                        Icon(Icons.Rounded.Delete, "Remove", tint = Color.White)
                    }
                },
            ) {
                Row(
                    Modifier.fillMaxWidth().height(60.dp).background(if (dragging) JW.surface2 else JW.bg).clickable { p.playAt(index) }
                        .padding(start = 16.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Cover(app, rememberArt(app, t), 42.dp, px = 120)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (playingThis) JW.accent else JW.text)
                        Text(t.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, color = JW.dim, fontSize = 13.sp)
                    }
                    Box(
                        Modifier.size(48.dp).pointerInput(Unit) {
                            detectDragGestures(
                                onDragStart = { dragFrom = index; dragOffset = 0f },
                                onDragEnd = { dragFrom = null; dragOffset = 0f },
                                onDragCancel = { dragFrom = null; dragOffset = 0f },
                            ) { change, amount ->
                                change.consume()
                                val from = dragFrom ?: return@detectDragGestures
                                dragOffset += amount.y
                                if (dragOffset > rowPx / 2 && from < p.queue.size - 1) {
                                    p.move(from, from + 1); dragFrom = from + 1; dragOffset -= rowPx
                                } else if (dragOffset < -rowPx / 2 && from > 0) {
                                    p.move(from, from - 1); dragFrom = from - 1; dragOffset += rowPx
                                }
                            }
                        },
                        contentAlignment = Alignment.Center,
                    ) { Icon(JwIcons.DragHandle, "Move", tint = JW.faint) }
                }
            }
        }
    }
}
