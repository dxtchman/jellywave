package com.andy.jellywave.core.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.andy.jellywave.core.AppState
import com.andy.jellywave.core.Credits
import com.andy.jellywave.core.Track
import com.andy.jellywave.mix.MixSong
import com.andy.jellywave.mix.Sonic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the sonic and credits dialogs are showing (set from the song menu). */
object SonicUi {
    var adventureFrom by mutableStateOf<Track?>(null)
    var creditsFor by mutableStateOf<Track?>(null)
}

private fun songsFor(app: AppState): List<MixSong> = app.allowed(app.tracks).map { t ->
    MixSong(key = t.key, title = t.title, artist = t.artist, albumArtist = t.albumArtist, album = t.album, genres = t.genreList,
        year = t.year, durationMs = t.durationMs, addedAt = t.addedAt, favorite = t.id in app.favorites)
}

/** Plays a song and then songs that sound like it. */
fun sonicRadio(app: AppState, t: Track) {
    val m = app.sound.map ?: return
    app.scope.launch {
        val keys = withContext(Dispatchers.Default) { Sonic.radio(m, songsFor(app), listOf(t.key), emptySet(), 50, kotlin.random.Random.nextInt()) }
        val list = keys.mapNotNull { app.track(it) }
        if (list.size < 4) app.toast("Not enough songs on the sound map yet") else app.player.play(listOf(t) + list)
    }
}

/** Sonic Adventure: pick where to end up, then play the path there. */
@Composable
fun AdventureDialog(app: AppState) {
    val from = SonicUi.adventureFrom ?: return
    val m = app.sound.map ?: run { SonicUi.adventureFrom = null; return }
    var q by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val results by produceState(emptyList<Track>(), q) {
        val f = q.trim().lowercase()
        value = if (f.length < 2) emptyList() else withContext(Dispatchers.Default) {
            app.tracks.filter { it.key != from.key && m.rowOfKey(it.key) >= 0 && "${it.title} ${it.artist}".lowercase().contains(f) }.take(40)
        }
    }
    AlertDialog(
        onDismissRequest = { SonicUi.adventureFrom = null },
        title = { Text("Sonic Adventure") },
        text = {
            Column {
                Text("From ${from.title} by ${from.artist} to… The songs in between change a little at a time.", color = JW.dim, fontSize = 13.sp)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(q, { q = it }, placeholder = { Text("Search for the song to end on") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (busy) CircularProgressIndicator(Modifier.padding(16.dp).align(Alignment.CenterHorizontally))
                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    items(results, key = { it.key }) { t ->
                        Row(Modifier.fillMaxWidth().clickable(enabled = !busy) {
                            busy = true
                            app.scope.launch {
                                val keys = withContext(Dispatchers.Default) { Sonic.adventure(m, songsFor(app), from.key, t.key) }
                                val path = keys.mapNotNull { app.track(it) }
                                busy = false
                                SonicUi.adventureFrom = null
                                if (path.size < 3) app.toast("Couldn't find a path between those two") else {
                                    app.player.play(path)
                                    app.toast("Sonic Adventure: ${path.size} songs to ${t.title}")
                                }
                            }
                        }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(t.artist, color = JW.dim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Sonic.likeness(m, from.key, t.key)?.let { Text("$it%", color = JW.faint, fontSize = 12.sp) }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = { SonicUi.adventureFrom = null }) { Text("Cancel") } },
    )
}

/** Who made the song (from MusicBrainz). */
@Composable
fun CreditsDialog(app: AppState) {
    val t = SonicUi.creditsFor ?: return
    val result by produceState<Pair<Boolean, Credits.Result?>>(false to null, t.key) {
        value = true to runCatching { Credits.load(app, t) }.getOrNull()
    }
    val (done, r) = result
    AlertDialog(
        onDismissRequest = { SonicUi.creditsFor = null },
        title = { Text("Credits") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("${t.title} • ${t.artist}", color = JW.dim, fontSize = 13.sp)
                Spacer(Modifier.height(10.dp))
                when {
                    !done -> CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
                    r == null || r.groups.isEmpty() -> Text("MusicBrainz has no credits for this song yet.", color = JW.dim)
                    else -> r.groups.forEach { (title, people) ->
                        Text(title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, modifier = Modifier.padding(top = 8.dp, bottom = 2.dp))
                        people.forEach { p ->
                            Row(Modifier.padding(vertical = 2.dp)) {
                                Text(p.name, modifier = Modifier.weight(1f), fontSize = 14.sp)
                                Spacer(Modifier.width(8.dp))
                                Text(p.role, color = JW.dim, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { SonicUi.creditsFor = null }) { Text("Close") } },
        dismissButton = { r?.link?.let { link -> TextButton(onClick = { app.platform.openUrl(link) }) { Text("MusicBrainz") } } },
    )
}
