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

    LazyVerticalGrid(
        columns = GridCells.Adaptive(160.dp),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        // One box for the DJ and for playlists from a sentence.
        item(span = { GridItemSpan(maxLineSpan) }) { DjCard { nav.push(Route.PromptR(it)) } }
        section("Made for you", personal) { nav.push(Route.MixR(it.id)) }
        section("Moods", moods) { nav.push(Route.MixR(it.id)) }
        section("Decades", decades) { nav.push(Route.MixR(it.id)) }
        if (moods.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    "Mood mixes are built from genre tags. Songs without a genre won't show up in moods yet.",
                    color = JW.faint, fontSize = 12.sp, modifier = Modifier.padding(12.dp),
                )
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) { Spacer(Modifier.height(24.dp)) }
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
