package com.andy.jellywave.ui

import androidx.compose.foundation.background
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
    // The daylist changes with the time of day: rebuild when the part of the day changes.
    val part by produceState(dayPart()) { while (true) { delay(60_000); value = dayPart() } }
    val mixes by remember(part) { derivedStateOf { Mixes.build() } }
    val personal = mixes.filter { it.kind in personalKinds }
    val moods = mixes.filter { it.kind == "mood" }
    val decades = mixes.filter { it.kind == "decade" }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(160.dp),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) { PromptCard { nav.push(Route.PromptR(it)) } }
        item(span = { GridItemSpan(maxLineSpan) }) { DjCard() }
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

/** "Describe a playlist": type a sentence, get a playlist from your library. */
@Composable
private fun PromptCard(onMake: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val go = { if (text.isNotBlank()) onMake(text.trim()) }
    Column(Modifier.fillMaxWidth().padding(8.dp).clip(RoundedCornerShape(22.dp)).background(JW.surface).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.AutoAwesome, null, tint = JW.accent)
            Spacer(Modifier.width(8.dp))
            Text("Make a playlist", fontWeight = FontWeight.Bold, fontSize = 18.sp)
        }
        Text(
            if (com.andy.jellywave.Sound.songs > 0) "Describe it in your own words: a mood, a scene, a sound. Your PC listens to the sentence and finds songs that sound like it."
            else "Describe it in your own words. It's made from your library, on your phone.",
            color = JW.dim, fontSize = 13.sp,
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            text, { text = it }, Modifier.fillMaxWidth(),
            placeholder = { Text(promptExamples[0]) }, singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { go() }),
            trailingIcon = { IconButton(onClick = go, enabled = text.isNotBlank()) { Icon(Icons.AutoMirrored.Rounded.Send, "Make it") } },
        )
        val recent = remember { com.andy.jellywave.PromptHistory.all().take(8).map { it.text } }
        if (recent.isNotEmpty()) {
            Text("Recent", color = JW.dim, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                recent.forEach { ex -> AssistChip(onClick = { onMake(ex) }, label = { Text(ex, fontSize = 12.sp) }) }
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            promptExamples.forEach { ex -> AssistChip(onClick = { onMake(ex) }, label = { Text(ex, fontSize = 12.sp) }) }
        }
    }
}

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
private fun DjCard() {
    val brush = Brush.linearGradient(listOf(JW.accent, Color(0xFF3B1E6E), Color(0xFF0E0F14)))
    Box(
        Modifier.fillMaxWidth().padding(8.dp).clip(RoundedCornerShape(22.dp)).background(brush).padding(18.dp),
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.GraphicEq, null, tint = Color.White, modifier = Modifier.size(30.dp))
                Spacer(Modifier.width(8.dp))
                Text("DJ", fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, color = Color.White, modifier = Modifier.weight(1f))
                IconButton(onClick = { Settings.djVoice = !Settings.djVoice }) {
                    Icon(
                        if (Settings.djVoice) Icons.AutoMirrored.Rounded.VolumeUp else Icons.AutoMirrored.Rounded.VolumeOff,
                        if (Settings.djVoice) "Voice on" else "Voice off",
                        tint = Color.White,
                    )
                }
            }
            Text(
                if (Dj.active) "Now playing: ${Dj.setLabel.ifBlank { "your mix" }}"
                else "An endless mix of your music with a voice host who knows your listening. It moves through what you've had on repeat, throwbacks, moods and new finds, and talks between songs like a real DJ.",
                color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp,
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (Dj.active) {
                    Button(
                        onClick = { PlayerUi.djSwitch() },
                        enabled = !Dj.working,
                        colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
                    ) { Icon(Icons.Rounded.Refresh, null); Spacer(Modifier.width(6.dp)); Text(if (Dj.working) "Switching…" else "Switch it up") }
                    Button(
                        onClick = { Dj.stop() },
                        colors = ButtonDefaults.buttonColors(containerColor = Color.White.copy(alpha = 0.2f), contentColor = Color.White),
                    ) { Icon(Icons.Rounded.Stop, null); Spacer(Modifier.width(6.dp)); Text("Stop") }
                } else {
                    Button(
                        onClick = { PlayerUi.startDj() },
                        colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
                    ) { Icon(Icons.Rounded.PlayArrow, null); Spacer(Modifier.width(6.dp)); Text(if (Dj.working) "Starting…" else "Start DJ") }
                }
            }
            // Requests, like Spotify's DJ: say what you're in the mood for and the next set is that.
            var ask by rememberSaveable { mutableStateOf("") }
            val send = { val t = ask.trim(); if (t.isNotEmpty() && !Dj.working) { PlayerUi.djRequest(t); ask = "" } }
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = ask,
                onValueChange = { ask = it.take(120) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = { Text("Ask the DJ: \"something chill from the 90s\"", color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp) },
                trailingIcon = {
                    IconButton(onClick = send, enabled = ask.isNotBlank() && !Dj.working) {
                        Icon(Icons.AutoMirrored.Rounded.Send, "Ask the DJ", tint = Color.White)
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { send() }),
                colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                    focusedBorderColor = Color.White, unfocusedBorderColor = Color.White.copy(alpha = 0.4f), cursorColor = Color.White,
                ),
            )
        }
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
