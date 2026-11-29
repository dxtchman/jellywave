package com.andy.jellywave.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.andy.jellywave.CastDevices
import com.andy.jellywave.Server
import com.andy.jellywave.Library
import com.andy.jellywave.PlayLog
import com.andy.jellywave.PlayerUi
import com.andy.jellywave.Podcast
import com.andy.jellywave.Podcasts
import com.andy.jellywave.Remote
import com.andy.jellywave.RemoteDevice
import com.andy.jellywave.Resume
import com.andy.jellywave.Source
import com.andy.jellywave.TagEditor
import com.andy.jellywave.Track
import com.andy.jellywave.formatTime
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

// ---------------- Devices: Chromecast + other Jellyfin apps ----------------

@Composable
fun DevicesScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var remote by remember { mutableStateOf<List<RemoteDevice>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var tick by remember { mutableIntStateOf(0) }
    DisposableEffect(Unit) {
        CastDevices.startScan(ctx)
        onDispose { CastDevices.stopScan() }
    }
    LaunchedEffect(tick) {
        if (!Server.signedIn || !Server.api.hasRemoteDevices || com.andy.jellywave.Settings.offline) return@LaunchedEffect
        while (true) {
            try {
                remote = Remote.devices()
                error = null
            } catch (e: Exception) {
                error = e.message
            }
            delay(5000)
        }
    }
    fun send(block: suspend () -> Unit) = scope.launch {
        try { block(); delay(600); tick++ } catch (e: Exception) { Library.toast("Couldn't reach that device: ${e.message}") }
    }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            TopBar("Devices")
            SectionTitle("Cast to a TV or speaker")
            val casting = CastDevices.castingTo
            if (casting != null) {
                ListRow("Casting to $casting", "Your queue is playing there", icon = Icons.Rounded.CastConnected, onClick = {}) {
                    TextButton(onClick = { CastDevices.disconnect() }) { Text("Stop") }
                }
            }
            if (CastDevices.devices.isEmpty()) {
                Text(
                    "Looking for Chromecasts and Google TVs on your Wi-Fi…",
                    color = JW.dim, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                )
            }
        }
        items(CastDevices.devices.filter { !it.selected }, key = { "c" + it.id }) { d ->
            ListRow(d.name, d.description.ifBlank { "Chromecast" }, icon = Icons.Rounded.Cast, onClick = { CastDevices.select(d.id) })
        }
        item {
            SectionTitle("Control other ${Server.label} apps")
            when {
                !Server.signedIn || !Server.api.hasRemoteDevices -> Text("Sign in to Jellyfin or Emby to see your TV, PC and other devices here.", color = JW.dim, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp))
                error != null -> Text("Couldn't load devices: $error", color = Color(0xFFFF6B6B), fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp))
                remote == null -> Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                remote!!.isEmpty() -> Text("No other ${Server.label} apps are open right now.", color = JW.dim, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp))
            }
        }
        items(remote ?: emptyList(), key = { "r" + it.id }) { d ->
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).clip(RoundedCornerShape(14.dp)).background(JW.surface2).padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Devices, null, tint = JW.accent)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(d.name, fontWeight = FontWeight.Bold)
                        Text(d.nowPlaying?.let { (if (d.paused) "Paused: " else "Playing: ") + it } ?: d.client, color = JW.dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { send { Remote.command(d.id, "PreviousTrack") } }) { Icon(Icons.Rounded.SkipPrevious, "Previous") }
                    IconButton(onClick = { send { Remote.command(d.id, "PlayPause") } }) { Icon(Icons.Rounded.Pause, "Play/pause") }
                    IconButton(onClick = { send { Remote.command(d.id, "NextTrack") } }) { Icon(Icons.Rounded.SkipNext, "Next") }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = {
                        val keys = PlayerUi.keys
                        val ids = keys.mapNotNull { Library.get(it) }.filter { Server.owns(it) }.map { it.id }
                        if (ids.isEmpty()) Library.toast("Your queue has no ${Server.label} songs to send")
                        else send {
                            val curId = Library.get(PlayerUi.currentKey)?.takeIf { Server.owns(it) }?.id
                            Remote.playOn(d.id, ids, ids.indexOf(curId).coerceAtLeast(0))
                            PlayerUi.controller?.pause()
                            Library.toast("Playing on ${d.name}")
                        }
                    }) {
                        Icon(Icons.AutoMirrored.Rounded.QueueMusic, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("Play my queue here")
                    }
                }
            }
        }
        item {
            Text(
                "Songs from your media server cast directly. Songs on your phone are sent over your Wi-Fi while casting.",
                color = JW.faint, fontSize = 12.sp, modifier = Modifier.padding(16.dp),
            )
        }
    }
}

// ---------------- Stats and Wrapped ----------------

@Composable
fun StatsScreen() {
    var period by remember { mutableIntStateOf(1) }
    var wrapped by remember { mutableStateOf(false) }
    val stats = remember(period, Library.playCounts) { PlayLog.stats(period) }
    val periods = listOf("7 days", "30 days", "This year", "All time")
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        TopBar("Your stats")
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(periods) { i, p ->
                FilterChip(
                    selected = period == i, onClick = { period = i }, label = { Text(p) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = JW.accent.copy(alpha = 0.22f), selectedLabelColor = JW.text),
                )
            }
        }
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatTile("Minutes", "%,d".format(stats.minutes), Modifier.weight(1f))
            StatTile("Plays", "%,d".format(stats.plays), Modifier.weight(1f))
            StatTile("Artists", "${stats.artistCount}", Modifier.weight(1f))
        }
        Button(onClick = { wrapped = true }, enabled = stats.plays > 0, modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth()) {
            Text("Play your ${if (period == 2) "year" else periods[period].lowercase()} Wrapped")
        }
        if (stats.plays == 0) {
            EmptyState("Nothing yet", "Stats start counting from this version. A song counts once you've heard half of it.")
        } else {
            SectionTitle("Top songs")
            stats.topSongs.take(5).forEachIndexed { i, (t, n) ->
                ListRow("${i + 1}. ${t.title}", "${t.artist} • $n plays", art = t.art, onClick = { PlayerUi.play(listOf(t)) })
            }
            SectionTitle("Top artists")
            stats.topArtists.take(5).forEachIndexed { i, (a, n) -> RankRow(i, a, "$n plays") }
            SectionTitle("Top albums")
            stats.topAlbums.take(5).forEachIndexed { i, (a, n) -> RankRow(i, a, "$n plays") }
            if (stats.topGenres.isNotEmpty()) {
                SectionTitle("Top genres")
                stats.topGenres.take(5).forEachIndexed { i, (a, n) -> RankRow(i, a, "$n plays") }
            }
            SectionTitle("When you listen")
            HourChart(stats.byHour, Modifier.fillMaxWidth().height(120.dp).padding(horizontal = 16.dp))
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                listOf("12a", "6a", "12p", "6p", "12a").forEachIndexed { i, l ->
                    Text(l, color = JW.faint, fontSize = 11.sp, modifier = Modifier.weight(1f), textAlign = if (i == 4) TextAlign.End else TextAlign.Start)
                }
            }
            Spacer(Modifier.height(40.dp))
        }
    }
    if (wrapped) Wrapped(stats, periods[period]) { wrapped = false }
}

@Composable
private fun StatTile(label: String, value: String, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(JW.surface2).padding(12.dp)) {
        Text(value, fontWeight = FontWeight.ExtraBold, fontSize = 22.sp, color = JW.accent)
        Text(label, color = JW.dim, fontSize = 12.sp)
    }
}

@Composable
private fun RankRow(i: Int, title: String, sub: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("${i + 1}", color = JW.accent, fontWeight = FontWeight.Bold, modifier = Modifier.width(28.dp))
        Text(title, fontSize = 15.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(sub, color = JW.dim, fontSize = 13.sp)
    }
}

@Composable
private fun HourChart(hours: IntArray, modifier: Modifier) {
    val max = (hours.maxOrNull() ?: 0).coerceAtLeast(1)
    val accent = JW.accent
    Canvas(modifier) {
        val w = size.width / 24
        for (h in 0 until 24) {
            val v = hours[h].toFloat() / max
            val x = h * w + w / 2
            drawLine(accent.copy(alpha = 0.3f + 0.7f * v), Offset(x, size.height), Offset(x, size.height - (v * size.height).coerceAtLeast(3f)), strokeWidth = w * 0.6f, cap = StrokeCap.Round)
        }
    }
}

/** Full-screen story cards summarizing your listening, like Spotify Wrapped. Tap to go to the next card. */
@Composable
private fun Wrapped(stats: PlayLog.Stats, period: String, onClose: () -> Unit) {
    data class Card(val top: String, val big: String, val bottom: String, val c1: Long, val c2: Long)
    val cards = buildList {
        add(Card("Your $period", "Wrapped", "Tap to start", 0xFF8E2DE2, 0xFF4A00E0))
        add(Card("You listened for", "%,d minutes".format(stats.minutes), "That's ${"%.1f".format(Locale.US, stats.minutes / 60.0)} hours of music", 0xFFFF416C, 0xFFFF4B2B))
        stats.topArtists.firstOrNull()?.let { add(Card("Your top artist", it.first, "${it.second} plays", 0xFF11998E, 0xFF38EF7D)) }
        stats.topSongs.firstOrNull()?.let { add(Card("Your top song", it.first.title, "by ${it.first.artist} • ${it.second} plays", 0xFFF7971E, 0xFFFFD200)) }
        stats.topGenres.firstOrNull()?.let { add(Card("Your top genre", it.first, "${it.second} plays", 0xFF3A7BD5, 0xFF00D2FF)) }
        add(Card("You played", "${stats.artistCount} artists", if (stats.newArtists > 0) "${stats.newArtists} of them were new to you" else "", 0xFFED213A, 0xFF93291E))
        stats.busiestDay?.let { add(Card("Your biggest day", it, "You couldn't stop listening", 0xFF141E30, 0xFF6A3093)) }
        add(
            Card(
                "Your top 5",
                stats.topSongs.take(5).mapIndexed { i, p -> "${i + 1}. ${p.first.title}" }.joinToString("\n"),
                "Thanks for listening", 0xFFB66CF0, 0xFF00A4DC,
            ),
        )
    }
    var i by remember { mutableIntStateOf(0) }
    val c = cards[i.coerceIn(0, cards.size - 1)]
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(c.c1), Color(c.c2))))
                .clickable { if (i < cards.size - 1) i++ else onClose() },
        ) {
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                cards.indices.forEach { k -> Box(Modifier.weight(1f).height(3.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = if (k <= i) 0.95f else 0.3f))) }
            }
            IconButton(onClick = onClose, modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(top = 16.dp)) { Icon(Icons.Rounded.Close, "Close", tint = Color.White) }
            Column(Modifier.align(Alignment.Center).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(c.top, color = Color.White.copy(alpha = 0.85f), fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(12.dp))
                Text(c.big, color = Color.White, fontSize = if (c.big.length > 30) 24.sp else 40.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center, lineHeight = if (c.big.length > 30) 34.sp else 46.sp)
                Spacer(Modifier.height(12.dp))
                Text(c.bottom, color = Color.White.copy(alpha = 0.85f), fontSize = 16.sp, textAlign = TextAlign.Center)
            }
        }
    }
}

// ---------------- Podcasts and audiobooks ----------------

@Composable
fun ShowsTab() {
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    var refreshing by remember { mutableStateOf(false) }
    val books = Library.audiobooks
    val bookAlbums = remember(books) { Library.albums(books) }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionTitle("Podcasts", Modifier.weight(1f))
                IconButton(onClick = {
                    refreshing = true
                    scope.launch { Podcasts.refreshAll(); refreshing = false }
                }, enabled = !refreshing && Podcasts.subs.isNotEmpty()) {
                    if (refreshing) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Icon(Icons.Rounded.Refresh, "Check for new episodes")
                }
                IconButton(onClick = { nav.push(Route.PodcastSearchR) }) { Icon(Icons.Rounded.Search, "Find podcasts") }
            }
            if (Podcasts.subs.isEmpty()) {
                ListRow("Find a podcast", "Search and subscribe to any show", icon = Icons.Rounded.Podcasts, onClick = { nav.push(Route.PodcastSearchR) })
            }
        }
        items(Podcasts.subs, key = { it.feed }) { p ->
            val eps = Podcasts.episodes[p.feed] ?: emptyList()
            val newest = eps.firstOrNull()
            ListRow(p.title, newest?.let { "Latest: ${it.title}" } ?: p.author, art = p.art, onClick = { nav.push(Route.PodcastR(p.feed)) })
        }
        item {
            SectionTitle("Audiobooks")
            if (bookAlbums.isEmpty()) {
                Text(
                    if (Server.signedIn) "Audiobooks in your ${Server.label} library show up here after a sync." else "Connect Jellyfin or Emby to see your audiobooks.",
                    color = JW.dim, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
        }
        items(bookAlbums, key = { "b" + it.key }) { b ->
            val done = b.tracks.count { Resume.finished(it.key) }
            ListRow(b.title, "${b.artist} • " + if (done > 0) "$done of ${b.tracks.size} done" else "${b.tracks.size} parts", art = b.art, icon = if (b.art == null) Icons.Rounded.MenuBook else null, onClick = {
                val next = b.tracks.indexOfFirst { !Resume.finished(it.key) }.coerceAtLeast(0)
                PlayerUi.play(b.tracks, next)
            })
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
fun PodcastScreen(feed: String) {
    val scope = rememberCoroutineScope()
    val p = Podcasts.subs.firstOrNull { it.feed == feed } ?: searchCache[feed]
    var eps by remember(feed) { mutableStateOf(Podcasts.episodes[feed]) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(feed) {
        try { eps = Podcasts.refresh(feed) } catch (e: Exception) { if (eps == null) error = e.message }
    }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            TopBar(p?.title ?: "Podcast", p?.author)
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Art(p?.art, Modifier.size(110.dp), corner = 12.dp)
                Spacer(Modifier.width(16.dp))
                Column {
                    if (p != null && Podcasts.isSubscribed(feed)) OutlinedButton(onClick = { Podcasts.unsubscribe(feed) }) { Text("Unsubscribe") }
                    else if (p != null) Button(onClick = { scope.launch { runCatching { Podcasts.subscribe(p) } } }) { Text("Subscribe") }
                    val list = eps
                    if (!list.isNullOrEmpty()) TextButton(onClick = { PlayerUi.play(list.reversed().filter { !Resume.finished(it.key) }.ifEmpty { list }) }) { Text("Play unplayed, oldest first") }
                }
            }
            when {
                error != null -> Text("Couldn't load episodes: $error", color = Color(0xFFFF6B6B), modifier = Modifier.padding(16.dp))
                eps == null -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            }
        }
        itemsIndexed(eps ?: emptyList(), key = { _, t -> t.key }) { i, t ->
            EpisodeRow(t) { PlayerUi.play(eps!!, i) }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun EpisodeRow(t: Track, onClick: () -> Unit) {
    val playing = PlayerUi.currentKey == t.key
    val prog = Resume.progress(t)
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp)) {
        Text(t.title, fontWeight = FontWeight.SemiBold, color = if (playing) JW.accent else if (prog >= 1f) JW.dim else JW.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
        val date = if (t.addedAt > 0) java.text.SimpleDateFormat("MMM d, yyyy", Locale.US).format(java.util.Date(t.addedAt * 1000)) else ""
        val left = if (prog in 0.01f..0.99f) " • ${formatTime(t.durationMs - (prog * t.durationMs).toLong())} left" else if (prog >= 1f) " • Played" else ""
        Text(listOf(date, if (t.durationMs > 0) formatTime(t.durationMs) else "").filter { it.isNotEmpty() }.joinToString(" • ") + left, color = JW.dim, fontSize = 13.sp)
        if (prog in 0.01f..0.99f) LinearProgressIndicator(progress = { prog }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp).height(3.dp))
    }
}

private val searchCache = HashMap<String, Podcast>()

@Composable
fun PodcastSearchScreen() {
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    var q by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Podcast>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    fun go() {
        if (q.isBlank()) return
        busy = true
        scope.launch {
            results = try { Podcasts.search(q) } catch (e: Exception) { Library.toast("Search failed: ${e.message}"); emptyList() }
            results.forEach { searchCache[it.feed] = it }
            busy = false
        }
    }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            TopBar("Find podcasts")
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    q, { q = it }, singleLine = true, label = { Text("Show name or topic") }, modifier = Modifier.weight(1f),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { go() }),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                )
                IconButton(onClick = { go() }) { if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Icon(Icons.Rounded.Search, "Search") }
            }
        }
        items(results, key = { it.feed }) { p ->
            ListRow(p.title, p.author, art = p.art, onClick = { nav.push(Route.PodcastR(p.feed)) }) {
                if (Podcasts.isSubscribed(p.feed)) Text("Subscribed", color = JW.accent, fontSize = 12.sp)
            }
        }
    }
}

// ---------------- Tag editor ----------------

@Composable
fun TagEditorDialog() {
    val t = UiState.editTags ?: return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var tags by remember(t.key) { mutableStateOf<TagEditor.Tags?>(null) }
    var saving by remember { mutableStateOf(false) }
    LaunchedEffect(t.key) { tags = TagEditor.read(t) }
    AlertDialog(
        onDismissRequest = { UiState.editTags = null },
        title = { Text("Edit tags") },
        text = {
            val cur = tags
            if (cur == null) CircularProgressIndicator()
            else Column(Modifier.verticalScroll(rememberScrollState())) {
                if (!TagEditor.canWrite()) {
                    Text("Saving needs All files access, so Android lets Jellywave change the file.", color = JW.dim, fontSize = 13.sp)
                    TextButton(onClick = {
                        runCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, android.net.Uri.parse("package:" + ctx.packageName))) }
                    }) { Text("Allow file access") }
                }
                @Composable
                fun field(label: String, v: String, set: (String) -> Unit) =
                    OutlinedTextField(v, set, label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                field("Title", cur.title) { tags = cur.copy(title = it) }
                field("Artist", cur.artist) { tags = cur.copy(artist = it) }
                field("Album", cur.album) { tags = cur.copy(album = it) }
                field("Album artist", cur.albumArtist) { tags = cur.copy(albumArtist = it) }
                field("Genre", cur.genre) { tags = cur.copy(genre = it) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(cur.year, { tags = cur.copy(year = it) }, label = { Text("Year") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(cur.track, { tags = cur.copy(track = it) }, label = { Text("Track #") }, singleLine = true, modifier = Modifier.weight(1f))
                }
            }
        },
        confirmButton = {
            TextButton(enabled = tags != null && !saving && TagEditor.canWrite(), onClick = {
                val v = tags ?: return@TextButton
                saving = true
                scope.launch {
                    try {
                        TagEditor.write(ctx, t, v)
                        Library.toast("Saved")
                        UiState.editTags = null
                    } catch (e: Throwable) {
                        Library.toast("Couldn't save: ${e.message ?: e.javaClass.simpleName}")
                    }
                    saving = false
                }
            }) { Text(if (saving) "Saving…" else "Save") }
        },
        dismissButton = { TextButton(onClick = { UiState.editTags = null }) { Text("Cancel") } },
    )
}
