package com.andy.jellywave.ui

import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.andy.jellywave.Library
import com.andy.jellywave.SmartPlaylists
import com.andy.jellywave.SmartPlaylists.Field
import com.andy.jellywave.SmartPlaylists.Kind
import com.andy.jellywave.SmartPlaylists.Op
import com.andy.jellywave.SmartPlaylists.Rule
import com.andy.jellywave.SmartPlaylists.Smart
import com.andy.jellywave.SmartPlaylists.Sort
import com.andy.jellywave.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

// The same file is in the Android app (app/.../ui/SmartPlaylistScreens.kt) and the desktop app (core/src/desktopMain/.../ui/SmartPlaylistScreens.kt).

/** A smart playlist's songs right now: play, shuffle, edit its rules, keep a copy as a normal playlist. */
@Composable
fun SmartPlaylistScreen(id: String) {
    val nav = LocalNav.current
    val s = remember(id, SmartPlaylists.version) { SmartPlaylists.get(id) }
    if (s == null) {
        Column { TopBar("Smart playlist"); EmptyState("This smart playlist was deleted", "") }
        return
    }
    val tracks by produceState<List<Track>?>(null, s, Library.visible().size, Library.playCounts.size) {
        value = withContext(Dispatchers.Default) { SmartPlaylists.evaluate(s, Library.visible(), SmartPlaylists.facts()) }
    }
    var deleting by remember { mutableStateOf(false) }
    val list = tracks.orEmpty()
    TrackListScreen(
        s.name, "${list.size} songs • ${SmartPlaylists.summary(s)}", list, loading = tracks == null,
        empty = "No songs match these rules yet. Edit them to find some.",
    ) {
        IconButton(onClick = { nav.push(Route.SmartEditR(id)) }) { Icon(Icons.Rounded.Edit, "Edit the rules") }
        IconButton(onClick = {
            if (list.isNotEmpty()) {
                Library.createPlaylist(s.name, list.map { it.key })
                Library.toast("Saved a copy as the playlist \"${s.name}\"")
            }
        }) { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, "Keep a copy as a playlist") }
        IconButton(onClick = { deleting = true }) { Icon(Icons.Rounded.Delete, "Delete") }
    }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text("Delete \"${s.name}\"?") },
            text = { Text("The rules go; your songs stay.") },
            confirmButton = { TextButton(onClick = { deleting = false; SmartPlaylists.delete(id); nav.pop() }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text("Cancel") } },
        )
    }
}

/** Making or changing a smart playlist: its name, its rules, all or any, the order and a limit. */
@Composable
fun SmartEditScreen(id: String?) {
    val nav = LocalNav.current
    val start = remember(id) { id?.let { SmartPlaylists.get(it) } ?: Smart(SmartPlaylists.newId(), "", rules = listOf(Rule(Field.GENRE, Op.CONTAINS))) }
    var name by remember { mutableStateOf(start.name) }
    var matchAll by remember { mutableStateOf(start.matchAll) }
    val rules = remember { mutableStateListOf<Rule>().apply { addAll(start.rules) } }
    var sort by remember { mutableStateOf(start.sort) }
    var maxSongs by remember { mutableStateOf(if (start.maxSongs > 0) start.maxSongs.toString() else "") }
    var maxMinutes by remember { mutableStateOf(if (start.maxMinutes > 0) start.maxMinutes.toString() else "") }
    val draft = Smart(start.id, name.trim().ifBlank { "Smart playlist" }, matchAll, rules.toList(), sort, maxSongs.toIntOrNull() ?: 0, maxMinutes.toIntOrNull() ?: 0)
    val count by produceState(-1, draft) {
        delay(250)
        value = withContext(Dispatchers.Default) { SmartPlaylists.evaluate(draft, Library.visible(), SmartPlaylists.facts()).size }
    }
    val save = {
        SmartPlaylists.save(draft)
        nav.pop()
        if (id == null) nav.push(Route.SmartPlaylistR(draft.id))
    }
    Column(Modifier.fillMaxSize()) {
        TopBar(if (id == null) "New smart playlist" else "Edit smart playlist") {
            TextButton(onClick = save) { Text("Save", fontWeight = FontWeight.Bold) }
        }
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            if (id == null) item {
                Text("Start from one of these, or make your own below.", color = JW.dim, fontSize = 13.sp)
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SmartPlaylists.starters.forEach { st ->
                        AssistChip(onClick = {
                            name = st.name; matchAll = st.matchAll; rules.clear(); rules.addAll(st.rules); sort = st.sort
                            maxSongs = if (st.maxSongs > 0) st.maxSongs.toString() else ""; maxMinutes = if (st.maxMinutes > 0) st.maxMinutes.toString() else ""
                        }, label = { Text(st.name) })
                    }
                }
            }
            item {
                OutlinedTextField(
                    value = name, onValueChange = { name = it.take(60) }, singleLine = true, label = { Text("Name") },
                    modifier = Modifier.fillMaxWidth(), colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = JW.accent, cursorColor = JW.accent),
                )
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Songs that match ", fontSize = 15.sp)
                    FilterChip(selected = matchAll, onClick = { matchAll = true }, label = { Text("all") }, colors = chipColors())
                    Spacer(Modifier.width(6.dp))
                    FilterChip(selected = !matchAll, onClick = { matchAll = false }, label = { Text("any") }, colors = chipColors())
                    Text(" of these rules", fontSize = 15.sp)
                }
            }
            itemsIndexed(rules) { i, r -> RuleEditor(r, onChange = { rules[i] = it }, onRemove = { rules.removeAt(i) }) }
            item {
                TextButton(onClick = { rules.add(Rule(Field.GENRE, Op.CONTAINS)) }) {
                    Icon(Icons.Rounded.Add, null); Spacer(Modifier.width(6.dp)); Text("Add a rule")
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Order", fontSize = 15.sp, modifier = Modifier.width(72.dp))
                    Pick(sort.label, Sort.entries.map { it.label to { sort = it } })
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("At most", fontSize = 15.sp, modifier = Modifier.width(72.dp))
                    NumberBox(maxSongs, "songs") { maxSongs = it }
                    Spacer(Modifier.width(8.dp))
                    NumberBox(maxMinutes, "minutes") { maxMinutes = it }
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    when {
                        count < 0 -> "Counting…"
                        count == 1 -> "1 song matches"
                        else -> "$count songs match"
                    },
                    fontWeight = FontWeight.SemiBold, color = if (count == 0) JW.dim else JW.accent,
                )
                Text("It updates itself as your library and listening change.", color = JW.dim, fontSize = 13.sp)
                Spacer(Modifier.height(32.dp))
            }
        }
    }
}

@Composable
private fun chipColors() = FilterChipDefaults.filterChipColors(selectedContainerColor = JW.accent.copy(alpha = 0.22f), selectedLabelColor = JW.text)

/** One rule: what to look at, how, and the value(s). */
@Composable
private fun RuleEditor(r: Rule, onChange: (Rule) -> Unit, onRemove: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 6.dp).border(1.dp, JW.surface2, RoundedCornerShape(12.dp)).padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Pick(r.field.label, Field.entries.map { f -> f.label to { onChange(Rule(f, if (f.kind == r.field.kind) r.op else Op.forKind(f.kind).first(), if (f.kind == r.field.kind) r.a else "", if (f.kind == r.field.kind) r.b else "")) } })
            Spacer(Modifier.width(6.dp))
            Pick(r.op.label, Op.forKind(r.field.kind).map { o -> o.label to { onChange(r.copy(op = o)) } })
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onRemove) { Icon(Icons.Rounded.Close, "Remove this rule", tint = JW.dim) }
        }
        if (r.op.values >= 1) {
            val number = r.field.kind != Kind.TEXT
            val hint = when (r.field) {
                Field.GENRE -> "dubstep"; Field.ARTIST -> "Excision"; Field.TITLE -> "remix"; Field.ALBUM -> "live"; Field.FORMAT -> "flac"
                Field.YEAR -> "2015"; Field.PLAYS -> "3"; Field.LENGTH -> "5"; Field.TEMPO -> "140"; Field.ENERGY -> "70"; else -> "30"
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 8.dp)) {
                OutlinedTextField(
                    value = r.a, onValueChange = { onChange(r.copy(a = it.take(60))) }, singleLine = true, placeholder = { Text(hint) },
                    keyboardOptions = KeyboardOptions(keyboardType = if (number) KeyboardType.Number else KeyboardType.Text),
                    modifier = Modifier.weight(1f), colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = JW.accent, cursorColor = JW.accent),
                )
                if (r.op.values == 2) {
                    Text("  and  ", color = JW.dim)
                    OutlinedTextField(
                        value = r.b, onValueChange = { onChange(r.copy(b = it.take(20))) }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f), colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = JW.accent, cursorColor = JW.accent),
                    )
                }
            }
        }
    }
}

/** A value you pick from a list. */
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
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.width(140.dp), colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = JW.accent, cursorColor = JW.accent),
    )
}
