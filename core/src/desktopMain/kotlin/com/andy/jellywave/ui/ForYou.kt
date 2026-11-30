package com.andy.jellywave.ui

import androidx.compose.foundation.background
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AssistChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.ImeAction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.andy.jellywave.Dj
import com.andy.jellywave.Mix
import com.andy.jellywave.Mixes
import com.andy.jellywave.PlayerUi
import com.andy.jellywave.Settings

private val personalKinds = setOf("daylist", "onrepeat", "picks", "daily", "genre", "rediscover", "fresh", "favorites")

@Composable
fun ForYouTab() {
    val nav = LocalNav.current
    // The daylist changes with the time of day, and every mix is made fresh every 4 hours (midnight, 4, 8, noon,
    // 4 pm, 8 pm): rebuild when either changes.
    val part by produceState("${dayPart()}|${Mixes.slot()}") { while (true) { delay(60_000); value = "${dayPart()}|${Mixes.slot()}" } }
    // Built off the main thread: building every mix for 20k songs on it froze the app (tapping the heart, which
    // changes the favorites the mixes depend on, took seconds to respond).
    val mixKey = listOf(part, com.andy.jellywave.Library.playCounts.size, com.andy.jellywave.Library.jfFavorites.size + com.andy.jellywave.Library.localFavorites.size, com.andy.jellywave.Library.visible().size,
        com.andy.jellywave.TasteProfile.version, com.andy.jellywave.YourTaste.version, com.andy.jellywave.Analysis.count / 25)
    // Right away: the mixes from last time (kept on disk), then the fresh ones when anything they depend on changed.
    // Rebuilt once things settle (songs being analyzed, a sync coming in): a burst of changes makes one rebuild, not
    // a queue of them back to back, each taking seconds.
    val mixes by produceState(Mixes.cached(), mixKey) {
        if (value.isEmpty()) withContext(Dispatchers.Default) { Mixes.restore() }.let { if (it.isNotEmpty()) value = it }
        if (value.isNotEmpty()) delay(2_000)
        value = withContext(Dispatchers.Default) { Mixes.build() }
    }
    val personal = mixes.filter { it.kind in personalKinds }
    val moods = mixes.filter { it.kind == "mood" }
    val decades = mixes.filter { it.kind == "decade" }

    // The sections in the order picked, the hidden ones left out (the button at the bottom arranges them).
    val layout = remember(Settings.forYouLayout) { ForYouLayout.read() }
    val shown = layout.filter { it.second }.map { it.first }
    var customizing by remember { mutableStateOf(false) }
    val rows = rememberForYouRows(shown)

    LazyVerticalGrid(
        columns = GridCells.Adaptive(160.dp),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        for (id in shown) when (id) {
            // One box for the DJ and for playlists from a sentence.
            "dj" -> item(span = { GridItemSpan(maxLineSpan) }) { DjCard { nav.push(Route.PromptR(it)) } }
            "made" -> section("Made for you", personal) { nav.push(Route.MixR(it.id)) }
            "moods" -> {
                section("Moods", moods) { nav.push(Route.MixR(it.id)) }
                if (moods.isEmpty() && mixes.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Text(
                            "Mood mixes are built from genre tags. Songs without a genre won't show up in moods yet.",
                            color = JW.faint, fontSize = 12.sp, modifier = Modifier.padding(12.dp),
                        )
                    }
                }
            }
            "decades" -> section("Decades", decades) { nav.push(Route.MixR(it.id)) }
            "recent" -> rowSection("Recently played", rows.recent) { list ->
                itemsIndexed(list, key = { _, t -> "r" + t.key }) { i, t -> Box(Modifier.width(132.dp)) { SongCard(t, true) { PlayerUi.play(list, i) } } }
            }
            "added" -> rowSection("Recently added", rows.added) { list ->
                items(list, key = { "a" + it.key }) { a -> Box(Modifier.width(140.dp)) { AlbumCard(a) { nav.push(Route.AlbumR(a.key)) } } }
            }
            "playlists" -> rowSection("Your playlists", rows.playlists) { list ->
                items(list, key = { "p" + it.id }) { p -> PlaylistTile(p) { nav.push(p.route) } }
            }
            "artists" -> rowSection("Your top artists", rows.artists) { list ->
                items(list, key = { "t" + it.first }) { (name, plays) ->
                    val cover = rows.artistCovers[name]
                    Box(Modifier.width(120.dp)) { ArtistCard(name, null, cover, "$plays plays", true) { nav.push(Route.ArtistR(name)) } }
                }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.Center) {
                androidx.compose.material3.OutlinedButton(onClick = { customizing = true }) {
                    Icon(Icons.Rounded.Tune, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Customize For you")
                }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) { Spacer(Modifier.height(24.dp)) }
    }
    if (customizing) CustomizeForYou { customizing = false }
}

/**
 * The sections For you can show: which are shown and in what order is up to you ("Customize For you"). The DJ,
 * Made for you, Moods and Decades are the usual ones; the rest are rows from your own library.
 */
object ForYouLayout {
    class Section(val id: String, val title: String, val about: String)

    val all = listOf(
        Section("dj", "DJ", "Your DJ, and playlists from a sentence"),
        Section("made", "Made for you", "Daylist, On Repeat, Daily Mixes and more"),
        Section("recent", "Recently played", "The songs you played last"),
        Section("moods", "Moods", "Mixes by feel"),
        Section("decades", "Decades", "Mixes by era"),
        Section("added", "Recently added", "Albums new to your library"),
        Section("playlists", "Your playlists", "Yours and your server's"),
        Section("artists", "Your top artists", "Who you play most"),
    )
    private val usual = listOf("dj", "made", "recent", "moods", "decades")

    /** Every section in order, and whether it's shown. */
    fun read(): List<Pair<String, Boolean>> {
        val saved = Settings.forYouLayout.split(',').filter { it.isNotBlank() }
            .map { if (it.startsWith('-')) it.drop(1) to false else it to true }
            .filter { p -> all.any { it.id == p.first } }.distinctBy { it.first }
        val base = saved.ifEmpty { all.map { it.id to (it.id in usual) } }
        // Sections added in a later version come in at the end, hidden.
        return base + all.map { it.id }.filter { id -> base.none { it.first == id } }.map { it to false }
    }

    fun write(list: List<Pair<String, Boolean>>) {
        Settings.forYouLayout = list.joinToString(",") { (if (it.second) "" else "-") + it.first }
    }

    fun reset() { Settings.forYouLayout = "" }
}

/** A playlist as a tile in a row: yours or your server's. */
class PlaylistItem(val id: String, val name: String, val art: String?, val first: com.andy.jellywave.Track?, val count: Int, val route: Route)

/** What For you's rows show, worked out off the main thread (only for the rows shown). */
class ForYouRows(
    val recent: List<com.andy.jellywave.Track> = emptyList(),
    val added: List<com.andy.jellywave.Album> = emptyList(),
    val playlists: List<PlaylistItem> = emptyList(),
    val artists: List<Pair<String, Int>> = emptyList(),
    val artistCovers: Map<String, com.andy.jellywave.Track> = emptyMap(),
)

@Composable
private fun rememberForYouRows(shown: List<String>): ForYouRows {
    val lib = com.andy.jellywave.Library
    val key = listOf(shown, lib.recentPlays.firstOrNull(), lib.recentPlays.size, lib.visible().size, lib.userPlaylists.size, lib.remotePlaylists.size, lib.playCounts.size)
    val rows by produceState(ForYouRows(), key) {
        value = withContext(Dispatchers.Default) {
            val tracks = lib.visible()
            ForYouRows(
                recent = if ("recent" in shown) lib.recentPlays.asSequence().mapNotNull { lib.get(it) }.distinctBy { it.key }.take(20).toList() else emptyList(),
                added = if ("added" in shown) lib.albums(tracks).sortedByDescending { a -> a.tracks.maxOf { it.addedAt } }.take(20) else emptyList(),
                playlists = if ("playlists" in shown) {
                    lib.userPlaylists.map { p ->
                        val first = p.keys.firstNotNullOfOrNull { lib.get(it) }
                        PlaylistItem(p.id, p.name, first?.art, first, p.keys.size, Route.UserPlaylistR(p.id))
                    } + lib.remotePlaylists.map { p -> PlaylistItem(p.id, p.name, p.art, null, p.count, Route.RemotePlaylistR(p.id, p.name)) }
                } else emptyList(),
                artists = if ("artists" in shown) {
                    val counts = lib.playCounts
                    tracks.groupBy { it.artistOrAlbumArtist }.map { (a, ts) -> a to ts.sumOf { counts[it.key] ?: 0 } }
                        .filter { it.second > 0 && it.first.isNotBlank() }.sortedByDescending { it.second }.take(15)
                } else emptyList(),
                artistCovers = if ("artists" in shown) tracks.filter { it.art != null }.associateBy { it.artistOrAlbumArtist } else emptyMap(),
            )
        }
    }
    return rows
}

/** A titled row that scrolls sideways (nothing when it has nothing to show). */
private fun <T> LazyGridScope.rowSection(title: String, list: List<T>, content: androidx.compose.foundation.lazy.LazyListScope.(List<T>) -> Unit) {
    if (list.isEmpty()) return
    item(span = { GridItemSpan(maxLineSpan) }) {
        Column {
            Text(title, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.padding(start = 8.dp, top = 18.dp, bottom = 4.dp))
            androidx.compose.foundation.lazy.LazyRow(contentPadding = PaddingValues(horizontal = 0.dp)) { content(list) }
        }
    }
}

@Composable
private fun PlaylistTile(p: PlaylistItem, onClick: () -> Unit) {
    Column(Modifier.width(140.dp).clickable(onClick = onClick).padding(8.dp)) {
        Art(p.art, Modifier.fillMaxWidth().aspectRatio(1f), corner = 10.dp, track = p.first)
        Spacer(Modifier.height(6.dp))
        Text(p.name, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        Text("${p.count} songs", color = JW.dim, fontSize = 12.sp, maxLines = 1)
    }
}

/** Arrange For you: drag sections up and down, switch them on and off. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun CustomizeForYou(onDone: () -> Unit) {
    val sheet = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val list = remember { androidx.compose.runtime.mutableStateListOf<Pair<String, Boolean>>().apply { addAll(ForYouLayout.read()) } }
    val state = androidx.compose.foundation.lazy.rememberLazyListState()
    val reorder = remember {
        ReorderState(
            state, header = 1, minPos = 0, count = { list.size },
            onMove = { a, b -> list.add(b, list.removeAt(a)) },
            onDrop = { _, _ -> ForYouLayout.write(list.toList()) },
        )
    }
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onDone, sheetState = sheet, containerColor = JW.surface) {
        androidx.compose.foundation.lazy.LazyColumn(state = state, modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Customize For you", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Text("Hold ≡ and drag to move a section; switch the ones you want.", color = JW.dim, fontSize = 13.sp)
                    }
                    androidx.compose.material3.TextButton(onClick = { ForYouLayout.reset(); list.clear(); list.addAll(ForYouLayout.read()) }) { Text("Reset") }
                }
                Spacer(Modifier.height(8.dp))
            }
            itemsIndexed(list, key = { _, it -> it.first }) { i, (id, on) ->
                val sec = ForYouLayout.all.first { it.id == id }
                val lazyIndex = i + 1
                val dragging = reorder.isDragging(lazyIndex)
                Box(
                    if (dragging) Modifier.zIndex(1f).graphicsLayer { translationY = reorder.offset; shadowElevation = 12f }
                    else Modifier.animateItem(),
                ) {
                    Row(
                        Modifier.fillMaxWidth().background(JW.surface).padding(start = 8.dp, end = 16.dp, top = 2.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        DragHandle(reorder, lazyIndex)
                        Column(Modifier.weight(1f)) {
                            Text(sec.title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = if (on) JW.text else JW.dim)
                            Text(sec.about, fontSize = 12.sp, color = JW.dim, maxLines = 1)
                        }
                        androidx.compose.material3.Switch(checked = on, onCheckedChange = { v ->
                            list[i] = id to v
                            ForYouLayout.write(list.toList())
                        })
                    }
                }
            }
        }
    }
}

private fun LazyGridScope.section(title: String, list: List<Mix>, onOpen: (Mix) -> Unit) {
    if (list.isEmpty()) return
    item(span = { GridItemSpan(maxLineSpan) }) {
        Text(title, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.padding(start = 8.dp, top = 18.dp, bottom = 4.dp))
    }
    items(list, key = { it.id }) { m -> MixCard(m) { onOpen(m) } }
}

private fun dayPart() = com.andy.jellywave.mix.Daylist.Part.of(java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY))

private val promptExamples = listOf("dark rainy night drive", "an hour of upbeat songs, no metal", "sad songs I haven't heard in a while", "chill 90s hip hop for studying", "songs like Avicii but heavier")

/** The playlist made from a sentence, with what was understood, a "try again" and "save as a playlist". */
@Composable
fun PromptScreen(text: String) {
    var seed by remember { mutableIntStateOf(kotlin.random.Random.nextInt()) }
    val result by produceState<Pair<com.andy.jellywave.mix.PromptMix.Query, List<com.andy.jellywave.Track>>?>(null, text, seed) {
        value = withContext(Dispatchers.Default) { com.andy.jellywave.SmartMixes.prompt(text, seed) }
    }
    val title = com.andy.jellywave.mix.PromptMix.title(text)
    val r = result
    val tracks = r?.second.orEmpty()
    TrackListScreen(
        title,
        r?.let { (q, ts) -> (if (q.summary.isNotBlank()) "Understood: ${q.summary} • " else "") + "${ts.size} songs" } ?: "Making your playlist…",
        tracks,
        loading = r == null,
        empty = "Nothing in your library matched. Try other words, or fewer of them.",
    ) {
        IconButton(onClick = { seed++ }) { Icon(Icons.Rounded.Refresh, "Make it again") }
        IconButton(onClick = {
            com.andy.jellywave.Library.createPlaylist(title, tracks.map { it.key })
            // On the server too, so it shows up in every app.
            val ids = tracks.filter { com.andy.jellywave.Server.owns(it) }.map { it.id }
            if (ids.isNotEmpty() && com.andy.jellywave.Server.signedIn && !Settings.offline) {
                UiState.scope.launch {
                    runCatching { com.andy.jellywave.Server.api.createPlaylist(title, ids) }
                        .onSuccess { com.andy.jellywave.Library.refreshPlaylists(); com.andy.jellywave.Library.toast("Saved \"$title\" here and on ${com.andy.jellywave.Server.label}") }
                        .onFailure { com.andy.jellywave.Library.toast("Saved \"$title\" on your phone (the server said: ${it.message})") }
                }
            } else {
                com.andy.jellywave.Library.toast("Saved as the playlist \"$title\"")
            }
        }, enabled = tracks.isNotEmpty()) { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, "Save as a playlist") }
    }
}

@Composable
private fun DjCard(onPlaylist: (String) -> Unit) {
    val brush = Brush.linearGradient(listOf(JW.accent, Color(0xFF3B1E6E), Color(0xFF0E0F14)))
    var ask by rememberSaveable { mutableStateOf("") }
    val playDj = { val t = ask.trim(); if (t.isNotEmpty() && !Dj.working) { PlayerUi.djRequest(t); ask = "" } }
    val makeList = { val t = ask.trim(); if (t.isNotEmpty()) onPlaylist(t) }
    val white = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black)
    val glass = ButtonDefaults.buttonColors(containerColor = Color.White.copy(alpha = 0.2f), contentColor = Color.White)
    // Kept short, so more of Made for you shows under it: what it's doing and its button on one row, and Play with
    // DJ / Make playlist only once something's typed.
    val compact = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 4.dp)
    Box(
        Modifier.fillMaxWidth().padding(8.dp).clip(RoundedCornerShape(22.dp)).background(brush).padding(start = 16.dp, end = 10.dp, top = 6.dp, bottom = 14.dp),
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.GraphicEq, null, tint = Color.White, modifier = Modifier.size(26.dp))
                Spacer(Modifier.width(8.dp))
                Text("DJ", fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, color = Color.White, maxLines = 1, modifier = Modifier.weight(1f))
                IconButton(onClick = { Settings.djVoice = !Settings.djVoice }) {
                    Icon(
                        if (Settings.djVoice) Icons.AutoMirrored.Rounded.VolumeUp else Icons.AutoMirrored.Rounded.VolumeOff,
                        if (Settings.djVoice) "Voice on" else "Voice off",
                        tint = Color.White,
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 6.dp)) {
                androidx.compose.animation.AnimatedContent(
                    targetState = Dj.working,
                    transitionSpec = { androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(220)) togetherWith androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(220)) },
                    label = "dj status",
                    modifier = Modifier.weight(1f),
                ) { working ->
                    if (working) DjWorking(Dj.workingLabel)
                    else Text(
                        if (Dj.active) "Now playing: ${Dj.setLabel.ifBlank { "your mix" }}"
                        else "A host who knows your listening, talking between songs.",
                        color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp, lineHeight = 17.sp, maxLines = 2,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(10.dp))
                if (Dj.active) {
                    Button(onClick = { PlayerUi.djSwitch() }, enabled = !Dj.working, colors = white, contentPadding = compact, modifier = Modifier.height(40.dp)) {
                        Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                        Text(if (Dj.working && Dj.workingLabel.startsWith("Switching")) "Switching…" else "Switch it up")
                    }
                    Spacer(Modifier.width(6.dp))
                    FilledIconButton(onClick = { Dj.stop() }, colors = androidx.compose.material3.IconButtonDefaults.filledIconButtonColors(containerColor = Color.White.copy(alpha = 0.2f), contentColor = Color.White), modifier = Modifier.size(40.dp)) {
                        Icon(Icons.Rounded.Stop, "Stop the DJ")
                    }
                } else {
                    Button(onClick = { PlayerUi.startDj() }, enabled = !Dj.working, colors = white, contentPadding = compact, modifier = Modifier.height(40.dp)) {
                        Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(4.dp)); Text(if (Dj.working) "Starting…" else "Start DJ")
                    }
                }
            }
            // Ask for anything: the DJ plays it (and stays in that lane for a while), or it becomes a playlist.
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = ask,
                onValueChange = { ask = it.take(140) },
                modifier = Modifier.fillMaxWidth().padding(end = 6.dp),
                singleLine = true,
                placeholder = { Text("Ask for anything: \"two hours of melodic edm\"", color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp, maxLines = 1) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { playDj() }),
                colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                    focusedBorderColor = Color.White, unfocusedBorderColor = Color.White.copy(alpha = 0.4f), cursorColor = Color.White,
                ),
            )
            androidx.compose.animation.AnimatedVisibility(ask.isNotBlank()) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 8.dp)) {
                    Button(onClick = playDj, enabled = !Dj.working, colors = white) {
                        Icon(Icons.Rounded.GraphicEq, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Play with DJ")
                    }
                    Button(onClick = makeList, colors = glass) {
                        Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Make playlist")
                    }
                }
            }
            val recent = remember { com.andy.jellywave.PromptHistory.all().map { it.text }.distinct().take(8) }
            val chips = (recent + promptExamples).distinct().take(10)
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                chips.forEach { ex ->
                    AssistChip(
                        onClick = { ask = ex },
                        label = { Text(ex, fontSize = 12.sp, color = Color.White) },
                        border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.35f)),
                    )
                }
            }
        }
    }
}

/** The DJ at work: bars rising and falling in a wave, with what it's doing. */
@Composable
private fun DjWorking(label: String) {
    val t = androidx.compose.animation.core.rememberInfiniteTransition(label = "dj working")
    val phase by t.animateFloat(
        initialValue = 0f, targetValue = (2 * Math.PI).toFloat(),
        androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(1100, easing = androidx.compose.animation.core.LinearEasing)),
        label = "phase",
    )
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.height(22.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
            repeat(5) { i ->
                val h: Float = 0.35f + 0.65f * ((kotlin.math.sin((phase - i * 0.9f).toDouble()).toFloat() + 1f) / 2f)
                Box(Modifier.width(4.dp).height(20.dp * h).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.55f + 0.45f * h)))
            }
        }
        Spacer(Modifier.width(10.dp))
        Text(label.ifBlank { "Working on it…" }, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}

@Composable
private fun MixCard(m: Mix, onClick: () -> Unit) {
    Column(Modifier.clickable(onClick = onClick).padding(8.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(14.dp))) {
            Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(m.c1), Color(m.c2)))))
            Art(
                m.tracks.firstNotNullOfOrNull { it.art },
                Modifier.align(Alignment.BottomEnd).fillMaxSize(0.62f).padding(0.dp),
                corner = 0.dp,
                size = 300,
            )
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(listOf(Color(m.c1).copy(alpha = 0.9f), Color(m.c1).copy(alpha = 0.35f), Color.Transparent)),
                ),
            )
            Text(
                m.title,
                color = Color.White,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 19.sp,
                lineHeight = 22.sp,
                modifier = Modifier.padding(12.dp),
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(m.subtitle, color = JW.dim, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun MixScreen(id: String) {
    val mix by remember(id) { derivedStateOf { Mixes.byId(id) } }
    val m = mix
    if (m == null) {
        Column { TopBar("Mix"); EmptyState("Mix not available", "Mixes refresh daily as your library and listening change.") }
        return
    }
    TrackListScreen(m.title, "${m.subtitle} • ${m.tracks.size} songs", m.tracks)
}
