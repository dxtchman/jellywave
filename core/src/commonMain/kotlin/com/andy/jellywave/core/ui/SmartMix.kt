package com.andy.jellywave.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.andy.jellywave.core.AppState
import com.andy.jellywave.core.Track
import com.andy.jellywave.core.json
import com.andy.jellywave.mix.Daylist
import com.andy.jellywave.mix.MixPlay
import com.andy.jellywave.mix.MixSong
import com.andy.jellywave.mix.PromptMix
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.Clock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.offsetAt
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

/**
 * When songs were played (newest 5000), for the daylist, For You and playlists from a sentence. Each sign-in keeps
 * its own (plays_<account>.json), so two people sharing a phone don't mix. In a private session nothing is noted.
 */
object PlayHistory {
    @Serializable
    private data class Play(val k: String, val t: Long)

    private var plays: MutableList<Play>? = null
    private var loadedFor: String? = null

    private fun file(id: String) = "plays_$id.json"

    private fun load(app: AppState): MutableList<Play> {
        val id = app.active?.id ?: ""
        plays?.let { if (loadedFor == id) return it }
        val prefs = app.platform.settings
        var text = app.files.read(file(id))
        // Before each sign-in had its own, everything went in plays.json: it goes to the first one that opens.
        if (text == null && id.isNotEmpty() && !prefs.getBoolean("plays_split", false)) {
            text = app.files.read("plays.json")
            prefs.putBoolean("plays_split", true)
            if (text != null) { app.files.write(file(id), text); app.files.delete("plays.json") }
        }
        val list = text?.let { runCatching { json.decodeFromString(ListSerializer(Play.serializer()), it) }.getOrNull() }.orEmpty().toMutableList()
        plays = list
        loadedFor = id
        return list
    }

    fun all(app: AppState): List<MixPlay> = load(app).map { MixPlay(it.k, it.t) }

    /** Notes each song that plays for 30 seconds or more. */
    suspend fun follow(app: AppState) {
        androidx.compose.runtime.snapshotFlow { app.player.current?.key to app.player.playing }
            .distinctUntilChanged()
            .collect { (key, playing) ->
                if (key == null || !playing) return@collect
                delay(30_000)
                if (app.player.current?.key != key || app.privateSession) return@collect
                val id = app.active?.id ?: return@collect
                val list = load(app)
                if (list.lastOrNull()?.k == key) return@collect
                list += Play(key, Clock.System.now().epochSeconds)
                while (list.size > 5000) list.removeAt(0)
                val text = json.encodeToString(ListSerializer(Play.serializer()), list.toList())
                app.scope.launch(Dispatchers.Default) { app.files.write(file(id), text) }
            }
    }
}

private fun mixSongs(app: AppState, history: List<MixPlay>): List<MixSong> {
    val counts = HashMap<String, Int>()
    val last = HashMap<String, Long>()
    history.forEach { p -> counts[p.key] = (counts[p.key] ?: 0) + 1; if (p.at > (last[p.key] ?: 0)) last[p.key] = p.at }
    // Songs given a thumbs down never come up in anything made for you.
    return app.allowed(app.tracks).map { t ->
        MixSong(
            key = t.key, title = t.title, artist = t.artist, albumArtist = t.albumArtist, album = t.album, genres = t.genreList,
            year = t.year, durationMs = t.durationMs, addedAt = t.addedAt, plays = counts[t.key] ?: 0,
            favorite = t.id in app.favorites, lastPlayedAt = last[t.key] ?: 0,
        )
    }
}

private data class DaylistNow(val title: String, val subtitle: String, val tracks: List<Track>, val part: Daylist.Part)

private fun buildDaylist(app: AppState): DaylistNow? {
    val tz = TimeZone.currentSystemDefault()
    val now = Clock.System.now()
    val local = now.toLocalDateTime(tz)
    val history = PlayHistory.all(app)
    val r = Daylist.build(
        mixSongs(app, history), history, local.dayOfWeek.isoDayNumber, local.hour,
        tz.offsetAt(now).totalSeconds, local.year * 1000 + local.dayOfYear,
    ) ?: return null
    return DaylistNow(r.title, r.subtitle, r.keys.mapNotNull { app.track(it) }, r.part)
}

private fun partColors(p: Daylist.Part): Pair<Color, Color> = when (p) {
    Daylist.Part.LATE_NIGHT -> Color(0xFF0F2027) to Color(0xFF2C5364)
    Daylist.Part.EARLY_MORNING -> Color(0xFFFFB88C) to Color(0xFFDE6262)
    Daylist.Part.MORNING -> Color(0xFFF7971E) to Color(0xFFFFD200)
    Daylist.Part.AFTERNOON -> Color(0xFF56CCF2) to Color(0xFF2F80ED)
    Daylist.Part.EVENING -> Color(0xFFEE0979) to Color(0xFFFF6A00)
    Daylist.Part.NIGHT -> Color(0xFF41295A) to Color(0xFF2F0743)
}

/** Rebuilt when the library changes and whenever the part of the day changes (checked every minute). */
@Composable
private fun rememberDaylist(app: AppState): DaylistNow? {
    val tracks = app.tracks
    val favorites = app.favorites
    return produceState<DaylistNow?>(null, tracks, favorites) {
        while (true) {
            val d = withContext(Dispatchers.Default) { buildDaylist(app) }
            value = d
            val part = d?.part
            do { delay(60_000) } while (part != null && Daylist.Part.of(Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()).hour) == part)
        }
    }.value
}

@Composable
fun DaylistCard(app: AppState, nav: Nav) {
    val d = rememberDaylist(app) ?: return
    val (c1, c2) = partColors(d.part)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).clip(RoundedCornerShape(18.dp))
            .background(Brush.linearGradient(listOf(c1, c2))).clickable { nav.go(Screen.Daylist) }.padding(18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("daylist", color = Color.White.copy(alpha = 0.8f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(d.title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
            Text(d.subtitle, color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp)
        }
        FilledIconButton(onClick = { app.player.play(d.tracks) }) { Icon(Icons.Rounded.PlayArrow, "Play daylist") }
    }
}

@Composable
fun DaylistScreen(app: AppState, nav: Nav) {
    val d = rememberDaylist(app)
    LazyColumn(Modifier.fillMaxSize()) {
        item { TopBar(d?.let { "daylist • ${it.title}" } ?: "daylist", nav) }
        if (d == null) {
            item { Text("Your daylist needs at least 10 songs in the library.", color = JW.dim, modifier = Modifier.padding(16.dp)) }
        } else {
            item { Text(d.subtitle, color = JW.dim, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp)) }
            item { PlayShuffleRow(app, d.tracks) }
            itemsIndexed(d.tracks, key = { _, t -> t.key }) { i, t -> SongRow(app, nav, t, d.tracks, i) }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

private val examples = listOf("chill 90s hip hop for studying", "an hour of upbeat songs, no metal", "sad songs I haven't heard in a while", "fast workout songs 140 bpm")

/** "Make a playlist": type a sentence, get a playlist from your library. */
@Composable
fun PromptCard(nav: Nav) {
    var text by rememberSaveable { mutableStateOf("") }
    val go = { if (text.isNotBlank()) nav.go(Screen.Prompt(text.trim())) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).clip(RoundedCornerShape(18.dp)).background(JW.surface).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(JwIcons.AutoAwesome, null, tint = JW.accent)
            Spacer(Modifier.width(8.dp))
            Text("Make a playlist", fontWeight = FontWeight.Bold, fontSize = 18.sp)
        }
        Text("Describe it in your own words: a mood, a scene, a sound. It's made from your library.", color = JW.dim, fontSize = 13.sp)
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            text, { text = it }, Modifier.fillMaxWidth(), placeholder = { Text(examples[0]) }, singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go), keyboardActions = KeyboardActions(onGo = { go() }),
            trailingIcon = { IconButton(onClick = go, enabled = text.isNotBlank()) { Icon(Icons.AutoMirrored.Rounded.Send, "Make it") } },
        )
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            examples.forEach { ex -> AssistChip(onClick = { nav.go(Screen.Prompt(ex)) }, label = { Text(ex, fontSize = 12.sp) }) }
        }
    }
}

@Composable
fun PromptScreen(app: AppState, nav: Nav, text: String) {
    var seed by remember { mutableIntStateOf(kotlin.random.Random.nextInt()) }
    val tracks = app.tracks
    val result = produceState<Pair<PromptMix.Query, List<Track>>?>(null, text, seed, tracks) {
        value = withContext(Dispatchers.Default) {
            val history = PlayHistory.all(app)
            val q = PromptMix.parse(text, tracks.flatMap { it.genreList }.toSet(), tracks.flatMap { listOf(it.artistOrAlbumArtist) + it.artist.split(", ") }.toSet())
            // With the PC's sound map, the sentence is heard and songs are matched by how they sound.
            val sound = app.sound.map?.let { m ->
                val (main, excl) = PromptMix.captions(text, q)
                val vecs = app.sound.text(main + excl)
                PromptMix.SoundInput(m, vecs?.take(main.size)?.let { com.andy.jellywave.mix.SoundMap.average(it) }, vecs?.drop(main.size).orEmpty())
            }
            val r = PromptMix.make(q, mixSongs(app, history), Clock.System.now().epochSeconds, seed, sound)
            q.copy(closest = !r.exact, heard = r.heard) to r.keys.mapNotNull { app.track(it) }
        }
    }.value
    val title = PromptMix.title(text)
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            TopBar(title, nav) {
                IconButton(onClick = { seed++ }) { Icon(Icons.Rounded.Refresh, "Make it again") }
                IconButton(onClick = {
                    val list = result?.second.orEmpty()
                    val s = app.server ?: return@IconButton
                    app.scope.launch {
                        runCatching { s.createPlaylist(title, list.map { it.id }) }
                            .onSuccess { app.toast("Saved as the playlist \"$title\""); app.sync() }
                            .onFailure { app.toast("Couldn't save the playlist: ${it.message}") }
                    }
                }, enabled = !result?.second.isNullOrEmpty()) { Icon(JwIcons.PlaylistAdd, "Save as a playlist") }
            }
        }
        val r = result
        when {
            r == null -> item { CircularProgressIndicator(Modifier.padding(24.dp)) }
            r.second.isEmpty() -> item { Text("Nothing in your library matched. Try other words, or fewer of them.", color = JW.dim, modifier = Modifier.padding(16.dp)) }
            else -> {
                item {
                    Text(
                        (if (r.first.summary.isNotBlank()) "Understood: ${r.first.summary} • " else "") + "${r.second.size} songs",
                        color = JW.dim, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
                item { PlayShuffleRow(app, r.second) }
                itemsIndexed(r.second, key = { i, t -> "$i" + t.key }) { i, t -> SongRow(app, nav, t, r.second, i) }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}
