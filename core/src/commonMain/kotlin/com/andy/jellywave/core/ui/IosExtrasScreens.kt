package com.andy.jellywave.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.SubcomposeAsyncImage
import com.andy.jellywave.core.AppState
import com.andy.jellywave.core.RadioBrowser
import com.andy.jellywave.core.RadioMine
import com.andy.jellywave.core.SmartPlaylists
import com.andy.jellywave.core.SmartPlaylists.Field
import com.andy.jellywave.core.SmartPlaylists.Kind
import com.andy.jellywave.core.SmartPlaylists.Op
import com.andy.jellywave.core.SmartPlaylists.Rule
import com.andy.jellywave.core.SmartPlaylists.Smart
import com.andy.jellywave.core.SmartPlaylists.Sort
import com.andy.jellywave.core.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

// The iPhone app's Radio and smart playlist screens.

private val radioGenres = listOf("house", "techno", "dubstep", "drum and bass", "edm", "trance", "hip hop", "rnb", "pop", "rock", "jazz", "lofi", "chillout", "classical", "country", "news")

/** Internet radio: search, your stations, popular and most liked ones, and genres. */
@Composable
fun RadioScreen(app: AppState, nav: Nav) {
    var query by remember { mutableStateOf("") }
    var pick by remember { mutableStateOf(if (RadioMine.favorites(app).isNotEmpty()) "fav" else "popular") }
    var stations by remember { mutableStateOf<List<RadioBrowser.Station>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val mine = RadioMine.version
    LaunchedEffect(query, pick, mine) {
        error = null
        val q = query.trim()
        if (q.isEmpty() && (pick == "fav" || pick == "recent")) {
            stations = if (pick == "fav") RadioMine.favorites(app) else RadioMine.recent(app)
            return@LaunchedEffect
        }
        if (q.isNotEmpty()) delay(350)
        stations = null
        stations = runCatching {
            when {
                q.length >= 2 -> RadioBrowser.search(q)
                pick == "liked" -> RadioBrowser.mostLiked()
                pick == "popular" -> RadioBrowser.popular()
                else -> RadioBrowser.byTag(pick)
            }
        }.getOrElse { error = "Couldn't reach the radio directory. Check your connection and try again."; emptyList() }
    }
    Column(Modifier.fillMaxSize()) {
        TopBar("Radio", nav)
        OutlinedTextField(
            value = query, onValueChange = { query = it }, singleLine = true, placeholder = { Text("Search radio stations") },
            trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, "Clear") } },
            shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        )
        if (query.isBlank()) {
            val chips = buildList {
                if (RadioMine.favorites(app).isNotEmpty()) add("fav" to "Favorites")
                if (RadioMine.recent(app).isNotEmpty()) add("recent" to "Recent")
                add("popular" to "Popular"); add("liked" to "Most liked")
                radioGenres.forEach { add(it to it.replaceFirstChar { c -> c.uppercase() }) }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                chips.forEach { (id, label) -> FilterChip(selected = pick == id, onClick = { pick = id }, label = { Text(label) }) }
            }
        }
        val list = stations
        when {
            list == null -> Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            error != null -> Text(error!!, color = JW.dim, modifier = Modifier.padding(24.dp))
            list.isEmpty() -> Text(if (pick == "fav") "Heart a station to keep it here." else "No stations found.", color = JW.dim, modifier = Modifier.padding(24.dp))
            else -> LazyColumn(Modifier.fillMaxSize()) {
                items(list, key = { it.id + it.url }) { s -> StationRow(app, s) }
                item { Text("Stations from radio-browser.info", color = JW.faint, fontSize = 11.sp, modifier = Modifier.padding(16.dp)) }
            }
        }
    }
}

@Composable
private fun StationRow(app: AppState, s: RadioBrowser.Station) {
    val playing = app.player.current?.key == "radio:${s.id}"
    val fav = remember(RadioMine.version, s.id) { RadioMine.isFavorite(app, s.id) }
    Row(
        Modifier.fillMaxWidth().clickable { RadioMine.play(app, s) }.padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(52.dp).clip(RoundedCornerShape(10.dp)).background(JW.surface2), contentAlignment = Alignment.Center) {
            Icon(JwIcons.Radio, null, tint = JW.faint, modifier = Modifier.size(24.dp))
            if (s.favicon.isNotBlank()) SubcomposeAsyncImage(model = s.favicon, contentDescription = null, modifier = Modifier.fillMaxSize())
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(s.name, fontWeight = FontWeight.SemiBold, color = if (playing) JW.accent else JW.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(s.about, color = JW.dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClick = { RadioMine.toggleFavorite(app, s) }) {
            Icon(if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, if (fav) "Unfavorite" else "Favorite", tint = if (fav) JW.accent else JW.dim)
        }
    }
}

/** The smart playlists on the Playlists page: each one, and + to make one. */
@Composable
fun SmartPlaylistList(app: AppState, nav: Nav) {
    val all = remember(SmartPlaylists.version, app.active) { SmartPlaylists.all(app) }
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Smart playlists", fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f).padding(top = 8.dp))
            IconButton(onClick = { nav.go(Screen.SmartEdit(null)) }) { Icon(Icons.Rounded.Add, "New smart playlist") }
        }
        if (all.isEmpty()) Text("Tap + to make one from rules, like \"dubstep, played fewer than 3 times\". It keeps itself up to date.", color = JW.dim, fontSize = 13.sp)
        all.forEach { s ->
            Column(Modifier.fillMaxWidth().clickable { nav.go(Screen.SmartPlaylist(s.id)) }.padding(vertical = 8.dp)) {
                Text(s.name, fontWeight = FontWeight.SemiBold)
                Text(SmartPlaylists.summary(s), color = JW.dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.height(8.dp))
        Text("Server playlists", fontSize = 20.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun SmartPlaylistScreen(app: AppState, nav: Nav, id: String) {
    val s = remember(id, SmartPlaylists.version) { SmartPlaylists.get(app, id) }
    if (s == null) {
        Column { TopBar("Smart playlist", nav); EmptyState("This smart playlist was deleted", "") }
        return
    }
    val tracks by produceState<List<Track>?>(null, s, app.tracks) {
        value = withContext(Dispatchers.Default) { SmartPlaylists.evaluate(s, app.tracks, SmartPlaylists.facts(app)) }
    }
    var deleting by remember { mutableStateOf(false) }
    val list = tracks.orEmpty()
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            TopBar(s.name, nav) {
                IconButton(onClick = { nav.go(Screen.SmartEdit(id)) }) { Icon(Icons.Rounded.Edit, "Edit the rules") }
                IconButton(onClick = { deleting = true }) { Icon(Icons.Rounded.Delete, "Delete") }
            }
            Text("${list.size} songs • ${SmartPlaylists.summary(s)}", color = JW.dim, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp))
            PlayShuffleRow(app, list)
            if (tracks == null) Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            else if (list.isEmpty()) Text("No songs match these rules yet. Edit them to find some.", color = JW.dim, modifier = Modifier.padding(16.dp))
        }
        itemsIndexed(list, key = { _, t -> t.key }) { i, t -> SongRow(app, nav, t, list, i) }
    }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text("Delete \"${s.name}\"?") },
            text = { Text("The rules go; your songs stay.") },
            confirmButton = { TextButton(onClick = { deleting = false; SmartPlaylists.delete(app, id); nav.back() }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text("Cancel") } },
        )
    }
}

@Composable
fun SmartEditScreen(app: AppState, nav: Nav, id: String?) {
    val start = remember(id) { id?.let { SmartPlaylists.get(app, it) } ?: Smart(SmartPlaylists.newId(), "", rules = listOf(Rule(Field.GENRE, Op.CONTAINS))) }
    var name by remember { mutableStateOf(start.name) }
    var matchAll by remember { mutableStateOf(start.matchAll) }
    val rules = remember { mutableStateListOf<Rule>().apply { addAll(start.rules) } }
    var sort by remember { mutableStateOf(start.sort) }
    var maxSongs by remember { mutableStateOf(if (start.maxSongs > 0) start.maxSongs.toString() else "") }
    var maxMinutes by remember { mutableStateOf(if (start.maxMinutes > 0) start.maxMinutes.toString() else "") }
    val draft = Smart(start.id, name.trim().ifBlank { "Smart playlist" }, matchAll, rules.toList(), sort, maxSongs.toIntOrNull() ?: 0, maxMinutes.toIntOrNull() ?: 0)
    val count by produceState(-1, draft) {
        delay(250)
        value = withContext(Dispatchers.Default) { SmartPlaylists.evaluate(draft, app.tracks, SmartPlaylists.facts(app)).size }
    }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        item {
            TopBar(if (id == null) "New smart playlist" else "Edit smart playlist", nav) {
                TextButton(onClick = {
                    SmartPlaylists.save(app, draft)
                    nav.back()
                    if (id == null) nav.go(Screen.SmartPlaylist(draft.id))
                }) { Text("Save", fontWeight = FontWeight.Bold) }
            }
            if (id == null) Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SmartPlaylists.starters.forEach { st ->
                    AssistChip(onClick = {
                        name = st.name; matchAll = st.matchAll; rules.clear(); rules.addAll(st.rules); sort = st.sort
                        maxSongs = if (st.maxSongs > 0) st.maxSongs.toString() else ""; maxMinutes = if (st.maxMinutes > 0) st.maxMinutes.toString() else ""
                    }, label = { Text(st.name) })
                }
            }
            OutlinedTextField(value = name, onValueChange = { name = it.take(60) }, singleLine = true, label = { Text("Name") }, modifier = Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                Text("Songs that match ")
                FilterChip(selected = matchAll, onClick = { matchAll = true }, label = { Text("all") })
                Spacer(Modifier.width(6.dp))
                FilterChip(selected = !matchAll, onClick = { matchAll = false }, label = { Text("any") })
                Text(" of these rules")
            }
        }
        itemsIndexed(rules) { i, r -> RuleEditor(r, { rules[i] = it }, { rules.removeAt(i) }) }
        item {
            TextButton(onClick = { rules.add(Rule(Field.GENRE, Op.CONTAINS)) }) { Icon(Icons.Rounded.Add, null); Spacer(Modifier.width(6.dp)); Text("Add a rule") }
            Row(verticalAlignment = Alignment.CenterVertically) { Text("Order", modifier = Modifier.width(72.dp)); Pick(sort.label, Sort.entries.map { it.label to { sort = it } }) }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                Text("At most", modifier = Modifier.width(72.dp))
                NumberBox(maxSongs, "songs") { maxSongs = it }
                Spacer(Modifier.width(8.dp))
                NumberBox(maxMinutes, "minutes") { maxMinutes = it }
            }
            Text(
                when { count < 0 -> "Counting…"; count == 1 -> "1 song matches"; else -> "$count songs match" },
                fontWeight = FontWeight.SemiBold, color = if (count == 0) JW.dim else JW.accent, modifier = Modifier.padding(top = 16.dp),
            )
            Text("It updates itself as your library and listening change.", color = JW.dim, fontSize = 13.sp)
            Spacer(Modifier.height(32.dp))
        }
    }
}

@Composable
private fun RuleEditor(r: Rule, onChange: (Rule) -> Unit, onRemove: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp).border(1.dp, JW.surface2, RoundedCornerShape(12.dp)).padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Pick(r.field.label, Field.entries.map { f -> f.label to { onChange(Rule(f, if (f.kind == r.field.kind) r.op else Op.forKind(f.kind).first(), if (f.kind == r.field.kind) r.a else "", if (f.kind == r.field.kind) r.b else "")) } })
            Spacer(Modifier.width(6.dp))
            Pick(r.op.label, Op.forKind(r.field.kind).map { o -> o.label to { onChange(r.copy(op = o)) } })
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onRemove) { Icon(Icons.Rounded.Close, "Remove this rule", tint = JW.dim) }
        }
        if (r.op.values >= 1) {
            val number = r.field.kind != Kind.TEXT
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 8.dp)) {
                OutlinedTextField(
                    value = r.a, onValueChange = { onChange(r.copy(a = it.take(60))) }, singleLine = true,
                    placeholder = { Text(if (number) "3" else "dubstep") },
                    keyboardOptions = KeyboardOptions(keyboardType = if (number) KeyboardType.Number else KeyboardType.Text), modifier = Modifier.weight(1f),
                )
                if (r.op.values == 2) {
                    Text("  and  ", color = JW.dim)
                    OutlinedTextField(value = r.b, onValueChange = { onChange(r.copy(b = it.take(20))) }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun Pick(label: String, options: List<Pair<String, () -> Unit>>) {
    var open by remember { mutableStateOf(false) }
    Box {
        AssistChip(onClick = { open = true }, label = { Text(label, maxLines = 1) }, trailingIcon = { Icon(Icons.Rounded.ArrowDropDown, null) })
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (text, pick) -> DropdownMenuItem(text = { Text(text) }, onClick = { open = false; pick() }) }
        }
    }
}

@Composable
private fun NumberBox(value: String, unit: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value, onValueChange = { v -> onChange(v.filter { it.isDigit() }.take(5)) }, singleLine = true,
        placeholder = { Text("any") }, suffix = { Text(unit, color = JW.dim) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.width(140.dp),
    )
}

/** In place of the seek bar while a radio station plays. */
@Composable
fun LiveRow() {
    Row(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.clip(RoundedCornerShape(50)).background(JW.accent.copy(alpha = 0.18f)).padding(horizontal = 10.dp, vertical = 4.dp)) {
            Text("● LIVE", color = JW.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(12.dp))
        Text("Internet radio", color = JW.dim, fontSize = 14.sp)
    }
}
