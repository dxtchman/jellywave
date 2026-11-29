package com.andy.jellywave.ui

import android.content.Intent
import android.net.Uri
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.andy.jellywave.Credits
import com.andy.jellywave.Library
import com.andy.jellywave.PlayerUi
import com.andy.jellywave.SmartMixes
import com.andy.jellywave.Sound
import com.andy.jellywave.Track
import com.andy.jellywave.mix.Sonic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the sonic and credits dialogs are showing (set from the song menu). */
object SonicUi {
    var adventureFrom by mutableStateOf<Track?>(null)
    var creditsFor by mutableStateOf<Track?>(null)

    /** Plays a song and then songs that sound like it. */
    fun radio(t: Track) {
        if (!Sound.has(t)) return Library.toast("This song isn't on your PC's sound map yet")
        UiState.scope.launch {
            val list = withContext(Dispatchers.Default) { SmartMixes.sonicRadio(listOf(t), emptySet(), 50) }
            if (list.size < 4) Library.toast("Not enough songs on the sound map yet") else PlayerUi.play(listOf(t) + list)
        }
    }
}

/** Sonic Adventure: pick where to end up, then play the path there. */
@Composable
fun AdventureDialog() {
    val from = SonicUi.adventureFrom ?: return
    var q by remember { mutableStateOf("") }
    val results by produceState(emptyList<Track>(), q) {
        val f = q.trim().lowercase()
        value = if (f.length < 2) emptyList() else withContext(Dispatchers.Default) {
            Library.visible().filter { it.key != from.key && Sound.has(it) && ("${it.title} ${it.artist}".lowercase().contains(f)) }.take(40)
        }
    }
    var busy by remember { mutableStateOf(false) }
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
                            UiState.scope.launch {
                                val path = withContext(Dispatchers.Default) { SmartMixes.adventure(from, t) }
                                busy = false
                                if (path.size < 3) Library.toast("Couldn't find a path between those two") else {
                                    PlayerUi.play(path)
                                    Library.toast("Sonic Adventure: ${path.size} songs to ${t.title}")
                                }
                                SonicUi.adventureFrom = null
                            }
                        }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(t.artist, color = JW.dim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Sound.map?.let { m -> Sonic.likeness(m, from.key, t.key)?.let { Text("$it%", color = JW.faint, fontSize = 12.sp) } }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = { SonicUi.adventureFrom = null }) { Text("Cancel") } },
    )
}

/** Who made the song: writers, producers, engineers, players (from your PC, MusicBrainz and Discogs). */
@Composable
fun CreditsDialog() {
    val t = SonicUi.creditsFor ?: return
    val ctx = LocalContext.current
    val result by produceState<Pair<Boolean, Credits.Result?>>(false to null, t.key) {
        value = true to withContext(Dispatchers.IO) { runCatching { Credits.load(t) }.getOrNull() }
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
                    r == null -> Text("Couldn't reach MusicBrainz right now. Try again in a minute.", color = JW.dim)
                    r.groups.isEmpty() -> Text("Nobody has listed credits for this song yet (MusicBrainz, Discogs or its tags).", color = JW.dim)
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
                if (r != null && r.groups.isNotEmpty()) Text("From ${r.source}", color = JW.faint, fontSize = 11.sp, modifier = Modifier.padding(top = 12.dp))
            }
        },
        confirmButton = { TextButton(onClick = { SonicUi.creditsFor = null }) { Text("Close") } },
        dismissButton = {
            r?.link?.let { link -> TextButton(onClick = { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link))) } }) { Text(if (link.contains("discogs")) "Discogs" else "MusicBrainz") } }
        },
    )
}
