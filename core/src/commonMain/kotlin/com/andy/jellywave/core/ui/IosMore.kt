package com.andy.jellywave.core.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.andy.jellywave.core.AppState
import com.andy.jellywave.core.ArtLookup
import com.andy.jellywave.core.ArtistBios
import com.andy.jellywave.core.RadioModes
import com.andy.jellywave.core.Track
import kotlinx.datetime.Clock

// ---------------------------------------------------------------- covers found online

/** A song's cover: the server's, or one found online for its album (looked up the first time it's shown). */
@Composable
fun rememberArt(app: AppState, t: Track): String? {
    t.art?.let { return it }
    val found = ArtLookup.urlFor(app, t)
    if (found == null && app.artLookup) LaunchedEffect(t.albumKey) { ArtLookup.request(app, t) }
    return found
}

// ---------------------------------------------------------------- radio modes (hold repeat)

/** The repeat button: tap to change repeat, hold to pick what plays when the queue runs out (radio). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RepeatAndRadio(app: AppState) {
    val p = app.player
    var open by remember { mutableStateOf(false) }
    Box {
        Column(
            Modifier.clip(RoundedCornerShape(24.dp)).combinedClickable(onClick = { p.cycleRepeat() }, onLongClick = { open = true }).padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(if (p.repeat == 2) JwIcons.RepeatOne else JwIcons.Repeat, "Repeat (hold for radio)", tint = if (p.repeat != 0) JW.accent else JW.dim)
            Text(if (p.radioMode == "off") "hold" else RadioModes.title(p.radioMode), color = if (p.radioMode == "off") JW.faint else JW.accent, fontSize = 10.sp, maxLines = 1)
        }
        DropdownMenu(open, { open = false }) {
            Text("When the queue runs out", color = JW.dim, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
            DropdownMenuItem({ Text("Stop", fontWeight = if (p.radioMode == "off") FontWeight.Bold else FontWeight.Normal) }, { open = false; p.changeRadio("off") })
            RadioModes.modes.forEach { m ->
                val usable = m.id != "sonic" || app.sound.map != null
                DropdownMenuItem(
                    {
                        Column(Modifier.width(260.dp)) {
                            Text(m.title, fontWeight = if (p.radioMode == m.id) FontWeight.Bold else FontWeight.Normal, color = if (p.radioMode == m.id) JW.accent else JW.text)
                            Text(if (usable) m.subtitle else "Needs your PC's sound map", color = JW.dim, fontSize = 12.sp)
                        }
                    },
                    { open = false; p.changeRadio(m.id) },
                    enabled = usable,
                )
            }
        }
    }
}


// ---------------------------------------------------------------- genres, recently played, most played

/** Quick ways in at the top of Home: genres, what you played lately, what you play most. */
@Composable
fun BrowseChips(nav: Nav) {
    LazyRow(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        item { AssistChip(onClick = { nav.go(Screen.Genres) }, label = { Text("Genres") }) }
        item { AssistChip(onClick = { nav.go(Screen.History("recent")) }, label = { Text("Recently played") }) }
        item { AssistChip(onClick = { nav.go(Screen.History("most")) }, label = { Text("Most played") }) }
    }
}

@Composable
fun GenresScreen(app: AppState, nav: Nav) {
    val genres = remember(app.tracks) {
        app.tracks.flatMap { t -> t.genreList.map { it.trim() to t } }.filter { it.first.isNotBlank() }
            .groupBy({ it.first.lowercase() }, { it }).map { (_, v) -> v.first().first to v.map { it.second }.distinctBy { it.key } }
            .sortedByDescending { it.second.size }
    }
    LazyColumn(Modifier.fillMaxSize()) {
        item { TopBar("Genres", nav) }
        items(genres, key = { it.first }) { (g, ts) ->
            Row(Modifier.fillMaxWidth().clickable { nav.go(Screen.Genre(g)) }.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Cover(app, ts.firstNotNullOfOrNull { it.art }, 48.dp, px = 120)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(g, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${ts.size} songs • ${ts.map { it.artistOrAlbumArtist }.distinct().take(3).joinToString(", ")}", color = JW.dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}


@Composable
fun GenreScreen(app: AppState, nav: Nav, name: String) {
    val list = remember(app.tracks, name) {
        app.tracks.filter { t -> t.genreList.any { it.trim().equals(name, ignoreCase = true) } }.sortedWith(compareBy({ it.artistOrAlbumArtist.lowercase() }, { it.album.lowercase() }, { it.discNo }, { it.trackNo }))
    }
    LazyColumn(Modifier.fillMaxSize()) {
        item { TopBar(name, nav) }
        item { PlayShuffleRow(app, list) }
        itemsIndexed(list, key = { _, t -> t.key }) { i, t -> SongRow(app, nav, t, list, i) }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

/** "recent": what you played, newest first; "most": what you play most, with how many times. */
@Composable
fun HistoryScreen(app: AppState, nav: Nav, kind: String) {
    val rows = remember(app.tracks, kind) {
        val plays = PlayHistory.all(app)
        if (kind == "most") {
            plays.groupingBy { it.key }.eachCount().entries.sortedByDescending { it.value }.take(200)
                .mapNotNull { (k, n) -> app.track(k)?.let { it to "$n plays" } }
        } else {
            val now = Clock.System.now().epochSeconds
            plays.sortedByDescending { it.at }.distinctBy { it.key }.take(200).mapNotNull { p -> app.track(p.key)?.let { it to ago(now - p.at) } }
        }
    }
    val list = rows.map { it.first }
    LazyColumn(Modifier.fillMaxSize()) {
        item { TopBar(if (kind == "most") "Most played" else "Recently played", nav) }
        if (rows.isEmpty()) item { Text("Nothing played on this phone yet.", color = JW.dim, modifier = Modifier.padding(16.dp)) }
        else item { PlayShuffleRow(app, list) }
        itemsIndexed(rows, key = { i, r -> "$i" + r.first.key }) { i, (t, note) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { SongRow(app, nav, t, list, i) }
                Text(note, color = JW.faint, fontSize = 11.sp, modifier = Modifier.padding(end = 12.dp))
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

private fun ago(sec: Long): String = when {
    sec < 3600 -> "${(sec / 60).coerceAtLeast(1)} min ago"
    sec < 86_400 -> "${sec / 3600} h ago"
    sec < 86_400 * 30 -> "${sec / 86_400} d ago"
    else -> "${sec / (86_400 * 30)} mo ago"
}

// ---------------------------------------------------------------- artist bios

/** The artist's bio under their name: four lines, tap for the rest. */
@Composable
fun ArtistBio(app: AppState, name: String) {
    val bio by produceState(ArtistBios.cached(name), name, app.active) { value = ArtistBios.load(app, name) }
    val text = bio?.takeIf { it.isNotBlank() } ?: return
    var open by remember(name) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).clip(RoundedCornerShape(12.dp)).background(JW.surface).clickable { open = !open }.padding(14.dp)) {
        Text("About", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
        Spacer(Modifier.padding(top = 4.dp))
        Text(text, color = JW.dim, fontSize = 14.sp, lineHeight = 20.sp, maxLines = if (open) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis)
        if (!open) Text("More", color = JW.accent, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
    }
}

// ---------------------------------------------------------------- arranging Home

/** The parts of Home that can be moved and hidden, in their order. */
object HomeLayout {
    val all = listOf(
        "daylist" to "Daylist", "prompt" to "Make a playlist", "made" to "Made for you", "recent" to "Recently played",
        "artists" to "Your top artists", "moods" to "Moods", "decades" to "Decades", "added" to "Recently added",
        "playlists" to "Playlists", "favorites" to "Favorites",
    )

    var order by mutableStateOf(all.map { it.first })
        private set
    var hidden by mutableStateOf(emptySet<String>())
        private set
    private var loaded = false

    fun load(app: AppState) {
        if (loaded) return
        loaded = true
        val s = app.platform.settings
        val saved = s.getString("home_layout", "").split(',').filter { id -> all.any { it.first == id } }
        order = saved + all.map { it.first }.filter { it !in saved }
        hidden = s.getString("home_hidden", "").split(',').filter { it.isNotBlank() }.toSet()
    }

    fun save(app: AppState, newOrder: List<String>, newHidden: Set<String>) {
        order = newOrder
        hidden = newHidden
        app.platform.settings.putString("home_layout", newOrder.joinToString(","))
        app.platform.settings.putString("home_hidden", newHidden.joinToString(","))
    }

    fun visible(): List<String> = order.filter { it !in hidden }
}

/** Move Home's parts up and down, and pick which show. */
@Composable
fun CustomizeHomeDialog(app: AppState, onDone: () -> Unit) {
    var order by remember { mutableStateOf(HomeLayout.order) }
    var hidden by remember { mutableStateOf(HomeLayout.hidden) }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text("Arrange Home") },
        text = {
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                itemsIndexed(order, key = { _, id -> id }) { i, id ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(id !in hidden, { on -> hidden = if (on) hidden - id else hidden + id })
                        Text(HomeLayout.all.firstOrNull { it.first == id }?.second ?: id, modifier = Modifier.weight(1f))
                        IconButton(onClick = { order = order.toMutableList().apply { add(i - 1, removeAt(i)) } }, enabled = i > 0) { Icon(Icons.Rounded.KeyboardArrowUp, "Move up") }
                        IconButton(onClick = { order = order.toMutableList().apply { add(i + 1, removeAt(i)) } }, enabled = i < order.size - 1) { Icon(Icons.Rounded.KeyboardArrowDown, "Move down") }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { HomeLayout.save(app, order, hidden); onDone() }) { Text("Done") } },
        dismissButton = { TextButton(onClick = { order = HomeLayout.all.map { it.first }; hidden = emptySet() }) { Text("Reset") } },
    )
}

// ---------------------------------------------------------------- swiping songs

val swipeActions = listOf("next" to "Play next", "queue" to "Add to queue", "playlist" to "Add to a playlist", "none" to "Nothing")

private fun swipeIcon(action: String): ImageVector = when (action) {
    "next" -> JwIcons.QueueMusic
    "queue" -> JwIcons.PlaylistAdd
    else -> JwIcons.AddCircleOutline
}

/** A song row that does something when swiped right or left (Settings → Gestures), then slides back. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SwipeSong(app: AppState, t: Track, content: @Composable () -> Unit) {
    val right = app.swipeRight
    val left = app.swipeLeft
    if (right == "none" && left == "none") { content(); return }
    fun run(action: String) {
        when (action) {
            "next" -> { app.player.playNext(t); app.toast("Plays next") }
            "queue" -> { app.player.addToQueue(t); app.toast("Added to the queue") }
            "playlist" -> PlaylistPicker.tracks = listOf(t)
        }
    }
    val state = rememberSwipeToDismissBoxState(confirmValueChange = { v ->
        when (v) {
            SwipeToDismissBoxValue.StartToEnd -> run(right)
            SwipeToDismissBoxValue.EndToStart -> run(left)
            else -> {}
        }
        false
    })
    SwipeToDismissBox(
        state,
        enableDismissFromStartToEnd = right != "none",
        enableDismissFromEndToStart = left != "none",
        backgroundContent = {
            val toRight = state.dismissDirection == SwipeToDismissBoxValue.StartToEnd
            val action = if (toRight) right else left
            Row(
                Modifier.fillMaxSize().background(JW.accent.copy(alpha = 0.85f)).padding(horizontal = 20.dp),
                horizontalArrangement = if (toRight) Arrangement.Start else Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(swipeIcon(action), null, tint = androidx.compose.ui.graphics.Color.Black, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(8.dp))
                Text(swipeActions.firstOrNull { it.first == action }?.second.orEmpty(), color = androidx.compose.ui.graphics.Color.Black, fontWeight = FontWeight.SemiBold)
            }
        },
    ) { Box(Modifier.background(JW.bg)) { content() } }
}
