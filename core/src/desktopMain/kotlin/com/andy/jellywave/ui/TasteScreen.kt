package com.andy.jellywave.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.andy.jellywave.Library
import com.andy.jellywave.YourTaste
import com.andy.jellywave.mix.GenreFamilies
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * What Sonicwave has learned about your taste (YourTaste / mix/TasteModel): your sounds, the artists and genres
 * you lean toward, and the songs it leaves out, with a way to let one back in or start over.
 */
@Composable
fun TasteScreen() {
    var confirm by remember { mutableStateOf(false) }
    var resetting by remember { mutableStateOf(false) }
    val version = YourTaste.version
    data class View(val listens: Int, val liked: Int, val artists: List<Pair<String, Float>>, val families: List<Pair<String, Float>>, val avoid: List<com.andy.jellywave.Track>)
    val v by produceState<View?>(null, version) {
        value = withContext(Dispatchers.Default) {
            val m = YourTaste.model
            val nameOf = Library.visible().associate { com.andy.jellywave.mix.norm(it.artistOrAlbumArtist) to it.artistOrAlbumArtist }
            View(
                listens = YourTaste.eventCount(),
                liked = m.songs.count { it.value > 0.8f },
                artists = m.artists.entries.filter { it.value > 0 }.sortedByDescending { it.value }.take(12).map { (nameOf[it.key] ?: it.key) to it.value },
                families = m.families.entries.filter { it.value > 0 }.sortedByDescending { it.value }.take(8)
                    .mapNotNull { (id, x) -> GenreFamilies.family(id)?.let { it.name to x } },
                avoid = m.avoid.mapNotNull { Library.get(it) }.sortedBy { it.title.lowercase() },
            )
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        TopBar("Your taste", "Learned from what you play, skip and like")
        val view = v
        if (view == null) {
            Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { androidx.compose.material3.CircularProgressIndicator() }
            return@Column
        }
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Tile("Listens", "%,d".format(view.listens), Modifier.weight(1f))
            Tile("Songs liked", "%,d".format(view.liked), Modifier.weight(1f))
            Tile("Left out", "%,d".format(view.avoid.size), Modifier.weight(1f))
        }
        if (YourTaste.model.isEmpty()) {
            Text(
                "Nothing learned yet. Play some music: songs you play through count for them, songs you skip early count against them, and likes count most.",
                color = JW.dim, fontSize = 14.sp, modifier = Modifier.padding(16.dp),
            )
        }

        val sounds = YourTaste.model.sounds
        if (sounds.isNotEmpty()) {
            Heading("Your sounds", "Each one is a Daily Mix")
            sounds.forEachIndexed { i, s ->
                Bar(
                    "Sound ${i + 1}: " + s.topArtists.joinToString(", ").ifBlank { "your mix" },
                    s.topFamily?.let { GenreFamilies.family(it)?.name }.orEmpty(),
                    s.share,
                )
            }
        }
        if (view.artists.isNotEmpty()) {
            Heading("Artists you lean toward", null)
            val top = view.artists.first().second
            view.artists.forEach { (name, x) -> Bar(name, null, x / top) }
        }
        if (view.families.isNotEmpty()) {
            Heading("Genres", null)
            val top = view.families.first().second
            view.families.forEach { (name, x) -> Bar(name, null, x / top) }
        }
        if (view.avoid.isNotEmpty()) {
            Heading("Left out", "\"Don't play this\", or skipped again and again lately. Tap one to let it back in.")
            view.avoid.forEach { t ->
                ListRow(t.title, t.artist, art = t.art, onClick = {
                    YourTaste.allow(t)
                    Library.toast("${t.title} can come up again")
                })
            }
        }
        Spacer(Modifier.height(20.dp))
        OutlinedButton(onClick = { confirm = true }, enabled = !resetting, modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth()) {
            Text(if (resetting) "Starting over…" else "Reset what Sonicwave learned")
        }
        Text(
            "Your likes, playlists and play counts on the server aren't touched.",
            color = JW.faint, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        Spacer(Modifier.height(32.dp))
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Start over?") },
            text = { Text("Sonicwave forgets what it learned from your listening, on this phone and your other devices. Mixes and the DJ go back to your likes, play counts and picked genres until it learns again.") },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    resetting = true
                    YourTaste.reset { resetting = false; Library.toast("Starting fresh") }
                }) { Text("Reset") }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Heading(title: String, sub: String?) {
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 22.dp, bottom = 6.dp)) {
        Text(title, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        if (sub != null) Text(sub, color = JW.dim, fontSize = 12.sp)
    }
}

/** A name with a bar showing how much (0..1). */
@Composable
private fun Bar(name: String, sub: String?, amount: Float) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(name, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (!sub.isNullOrBlank()) {
                Spacer(Modifier.width(8.dp))
                Text(sub, color = JW.dim, fontSize = 12.sp)
            }
        }
        Spacer(Modifier.height(4.dp))
        Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(JW.surface2)) {
            Box(Modifier.fillMaxWidth(amount.coerceIn(0.03f, 1f)).height(6.dp).clip(RoundedCornerShape(3.dp)).background(JW.accent))
        }
    }
}

@Composable
private fun Tile(label: String, value: String, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(JW.surface).padding(14.dp)) {
        Text(value, fontWeight = FontWeight.ExtraBold, fontSize = 22.sp)
        Text(label, color = JW.dim, fontSize = 12.sp)
    }
}
