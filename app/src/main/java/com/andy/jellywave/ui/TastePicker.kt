package com.andy.jellywave.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.andy.jellywave.Analysis
import com.andy.jellywave.Server
import com.andy.jellywave.Library
import com.andy.jellywave.Taste
import com.andy.jellywave.TasteProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The first-run picker: favorite genres, then top artists from those genres. Shown once to every Jellyfin user
 * (see [TasteProfile]) and again from Settings. Only well-known genres and artists are offered (see [Taste]).
 */
@Composable
fun TastePicker() {
    if (!TasteProfile.asking) return
    val tracks = Library.remote
    val fans = Analysis.artistFans
    val artists by produceState<List<Taste.ArtistInfo>?>(null, tracks, fans) {
        value = withContext(Dispatchers.Default) { Taste.artists(tracks, fans) }
    }
    val choices = remember(artists) { artists?.let { Taste.genreChoices(it) } }
    var images by remember { mutableStateOf(emptyMap<String, String>()) }
    LaunchedEffect(Unit) { images = runCatching { Server.api.artistImages() }.getOrDefault(emptyMap()) }

    val editing = TasteProfile.genres.isNotEmpty() || TasteProfile.artists.isNotEmpty()
    var step by remember { mutableStateOf(0) }
    var genres by remember { mutableStateOf(TasteProfile.genres) }
    // Picked artists by key, with their names (kept even if they're not in the list right now).
    var picked by remember { mutableStateOf(TasteProfile.artists.associateBy { Taste.normName(it) }) }

    fun finish() = TasteProfile.close(genres, picked.values.toList())
    fun skip() = TasteProfile.close(null, null)
    // Only from Run setup again: never on the very first setup or a new phone's first picks (Spotify only lets a
    // few people sign in through Sonicwave, so for most it would fail). It's always on the Import page.
    var spotifyStep by remember { mutableStateOf(com.andy.jellywave.Spotify.available && TasteProfile.fromSetup && !Setup.firstRun) }

    BackHandler { if (step == 1) step = 0 else if (spotifyStep) spotifyStep = false else skip() }

    Box(
        Modifier.fillMaxSize()
            .background(JW.bg)
            .background(Brush.verticalGradient(0f to JW.accent.copy(alpha = 0.32f), 0.45f to Color.Transparent))
            // Nothing behind the picker reacts to touches.
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
    ) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (step == 1) IconButton(onClick = { step = 0 }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                else Spacer(Modifier.size(48.dp))
                StepDots(if (spotifyStep) -1 else step, Modifier.weight(1f))
                TextButton(onClick = { if (spotifyStep) spotifyStep = false else skip() }) {
                    Text(if (spotifyStep) "Not now" else if (editing) "Cancel" else "Skip", color = JW.dim)
                }
            }
            if (spotifyStep) {
                SpotifyStep(artists, choices, Modifier.weight(1f)) { g, a ->
                    if (g.isNotEmpty()) genres = (genres + g).distinct()
                    if (a.isNotEmpty()) picked = picked + a
                    spotifyStep = false
                }
                return@Column
            }

            AnimatedContent(
                targetState = step,
                transitionSpec = {
                    val dir = if (targetState > initialState) 1 else -1
                    (slideInHorizontally { it * dir / 3 } + fadeIn()) togetherWith (slideOutHorizontally { -it * dir / 3 } + fadeOut())
                },
                modifier = Modifier.weight(1f),
                label = "taste-step",
            ) { s ->
                when {
                    artists == null || choices == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                    s == 0 -> GenreStep(choices, genres, images) { id ->
                        genres = if (id in genres) genres - id else genres + id
                    }
                    else -> ArtistStep(artists!!, genres, picked.keys, images) { a ->
                        picked = if (a.key in picked) picked - a.key else picked + (a.key to a.name)
                    }
                }
            }

            val canGo = if (step == 0) genres.isNotEmpty() || choices?.isEmpty() == true else picked.isNotEmpty()
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Button(
                    onClick = { if (step == 0) step = 1 else finish() },
                    enabled = canGo && artists != null,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    shape = RoundedCornerShape(26.dp),
                ) {
                    Text(
                        when {
                            step == 0 -> "Next"
                            picked.isEmpty() -> "Pick at least one artist"
                            else -> "Done (${picked.size})"
                        },
                        fontSize = 16.sp, fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

/**
 * "Coming from Spotify?": sign in, and Sonicwave picks your genres and artists from what you play there, hearts
 * your liked songs and copies your playlists (only songs in your library; nothing from Spotify is kept).
 */
@Composable
private fun SpotifyStep(
    artists: List<Taste.ArtistInfo>?,
    choices: List<Taste.GenreChoice>?,
    modifier: Modifier,
    done: (genres: List<String>, picked: Map<String, String>) -> Unit,
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val sp = com.andy.jellywave.Spotify
    var found by remember { mutableStateOf<com.andy.jellywave.Spotify.Result?>(null) }
    val preview by produceState<com.andy.jellywave.History.Preview?>(null, found) {
        value = found?.let { r -> withContext(Dispatchers.Default) { com.andy.jellywave.History.preview(r.batch) } }
    }
    LaunchedEffect(sp.result) { sp.take()?.let { found = it } }
    var heart by remember { mutableStateOf(true) }
    var copy by remember { mutableStateOf(true) }
    // Your Spotify artists that are in your library, and the genres they play.
    val matched = remember(found, artists) {
        val names = found?.artists?.map { Taste.normName(it) }?.toSet().orEmpty()
        artists.orEmpty().filter { it.key in names }
    }
    val genreIds = remember(matched, choices) {
        val score = HashMap<String, Int>()
        for (a in matched) for ((g, n) in a.genreSongs) score[g] = (score[g] ?: 0) + n
        choices.orEmpty().map { it.genre.id }.filter { (score[it] ?: 0) > 0 }.sortedByDescending { score[it] }.take(6)
    }

    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        Header("Coming from Spotify?", "Sign in and Sonicwave picks your genres and artists from what you play there, hearts your liked songs and copies your playlists. Only songs you have are used.")
        val p = preview
        Column(Modifier.padding(horizontal = 20.dp)) {
            when {
                sp.status != null -> Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 16.dp)) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(sp.status.orEmpty(), color = JW.dim)
                }
                found != null && p == null -> Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 16.dp)) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(12.dp))
                    Text("Finding your Spotify songs in your library…", color = JW.dim)
                }
                p != null -> {
                    Text("Found on your Spotify", fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp, bottom = 4.dp))
                    if (p.result.liked.isNotEmpty()) SpotifyCheck("Heart ${"%,d".format(p.result.liked.size)} liked songs you have", heart) { heart = it }
                    if (p.result.playlists.isNotEmpty()) SpotifyCheck("Copy ${p.result.playlists.size} playlists (${"%,d".format(p.result.playlists.sumOf { it.second.size })} songs you have)", copy) { copy = it }
                    Text(
                        if (matched.isEmpty()) "None of your top Spotify artists are in this library yet."
                        else "${matched.size} of your Spotify artists are here: " + matched.take(4).joinToString(", ") { it.name } + if (matched.size > 4) "…" else "",
                        color = JW.dim, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp),
                    )
                    if (p.result.missing.isNotEmpty()) {
                        Text("${"%,d".format(p.result.missing.size)} Spotify songs aren't in your library.", color = JW.faint, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
            sp.error?.let { Text(it, color = Color(0xFFFF6B6B), fontSize = 14.sp, modifier = Modifier.padding(top = 10.dp)) }
        }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
        val p = preview
        Button(
            onClick = {
                if (p == null) sp.signIn(ctx)
                else {
                    sp.apply(p, heart, copy) { msg -> if (msg.isNotBlank()) com.andy.jellywave.Library.toast(msg) }
                    done(genreIds, matched.associate { it.key to it.name })
                }
            },
            enabled = sp.status == null && (found == null || p != null),
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(26.dp),
            colors = if (p == null) androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Color(0xFF1DB954), contentColor = Color.Black)
                else androidx.compose.material3.ButtonDefaults.buttonColors(),
        ) {
            Text(if (p == null) (if (sp.error != null) "Try again" else "Continue with Spotify") else "Next", fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun SpotifyCheck(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.material3.Checkbox(checked, onChange)
        Text(label, fontSize = 15.sp)
    }
}

@Composable
private fun StepDots(step: Int, modifier: Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.Center) {
        repeat(2) { i ->
            Box(
                Modifier.padding(horizontal = 4.dp).size(width = if (i == step) 22.dp else 8.dp, height = 8.dp)
                    .clip(CircleShape).background(if (i == step) JW.accent else JW.faint),
            )
        }
    }
}

@Composable
private fun Header(title: String, subtitle: String) {
    Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 12.dp)) {
        Text(title, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 32.sp)
        Spacer(Modifier.height(6.dp))
        Text(subtitle, fontSize = 14.sp, color = JW.dim)
    }
}

@Composable
private fun GenreStep(choices: List<Taste.GenreChoice>, picked: List<String>, images: Map<String, String>, onToggle: (String) -> Unit) {
    if (choices.isEmpty()) {
        Column {
            Header("What do you like?", "Your songs don't have genre tags Sonicwave recognizes yet, so let's go straight to artists.")
        }
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(150.dp),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Header("What do you like to listen to?", "Pick your favorite genres. You can change these any time in Settings.")
        }
        items(choices, key = { it.genre.id }) { c ->
            GenreTile(c, c.genre.id in picked, images) { onToggle(c.genre.id) }
        }
    }
}

@Composable
private fun GenreTile(c: Taste.GenreChoice, selected: Boolean, images: Map<String, String>, onClick: () -> Unit) {
    val g = c.genre
    val top = c.artists.firstOrNull()
    Box(
        Modifier.padding(6.dp).fillMaxWidth().aspectRatio(1.45f)
            .clip(RoundedCornerShape(16.dp))
            .background(Brush.linearGradient(listOf(Color(g.c1), Color(g.c2))))
            .then(if (selected) Modifier.border(BorderStroke(3.dp, Color.White), RoundedCornerShape(16.dp)) else Modifier)
            .clickable(onClick = onClick),
    ) {
        if (top != null) {
            Art(
                images[top.name.lowercase()] ?: top.art,
                Modifier.align(Alignment.BottomEnd).offset(x = 14.dp, y = 8.dp).size(78.dp).rotate(22f),
                corner = 6.dp,
                size = 200,
            )
        }
        Column(Modifier.padding(12.dp).fillMaxWidth(0.78f)) {
            Text(g.name, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, color = Color.White, lineHeight = 20.sp)
            Spacer(Modifier.height(4.dp))
            Text(
                c.artists.take(3).joinToString(", ") { it.name },
                fontSize = 11.sp, color = Color.White.copy(alpha = 0.85f), maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 14.sp,
            )
        }
        if (selected) CheckBadge(Modifier.align(Alignment.TopEnd).padding(8.dp), Color.White, Color.Black)
    }
}

@Composable
private fun CheckBadge(modifier: Modifier, bg: Color, fg: Color) {
    Box(modifier.size(24.dp).clip(CircleShape).background(bg), contentAlignment = Alignment.Center) {
        Icon(Icons.Rounded.Check, "Picked", tint = fg, modifier = Modifier.size(17.dp))
    }
}

@Composable
private fun ArtistStep(
    artists: List<Taste.ArtistInfo>,
    genres: List<String>,
    picked: Set<String>,
    images: Map<String, String>,
    onToggle: (Taste.ArtistInfo) -> Unit,
) {
    var filter by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    val shown = remember(artists, genres, filter, query) {
        when {
            query.isNotBlank() -> Taste.searchArtists(artists, query)
            filter != null -> Taste.artistChoices(artists, listOf(filter!!))
            genres.isNotEmpty() -> Taste.artistChoices(artists, genres)
            else -> artists.filter { it.known }.sortedByDescending { it.weight }.take(60)
        }
    }
    val genreNames = genres.mapNotNull { Taste.genre(it)?.name }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(104.dp),
        contentPadding = PaddingValues(start = 10.dp, end = 10.dp, bottom = 12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column {
                Header(
                    "Now pick your top artists",
                    if (genreNames.isEmpty()) "Pick as many as you like." else "From ${genreNames.joinToString(", ")}. Pick as many as you like.",
                )
                OutlinedTextField(
                    query,
                    { query = it },
                    placeholder = { Text("Search artists") },
                    leadingIcon = { Icon(Icons.Rounded.Search, null) },
                    singleLine = true,
                    shape = RoundedCornerShape(28.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp),
                )
                if (genres.size > 1 && query.isBlank()) {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(top = 12.dp),
                    ) {
                        item { Chip("All", filter == null) { filter = null } }
                        items(genres) { id -> Chip(Taste.genre(id)?.name ?: id, filter == id) { filter = id } }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
        if (shown.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    if (query.isNotBlank()) "No well-known artists in your library match \"$query\"." else "No well-known artists here yet.",
                    color = JW.dim, fontSize = 14.sp, modifier = Modifier.padding(20.dp),
                )
            }
        }
        items(shown, key = { it.key }) { a ->
            ArtistBubble(a, a.key in picked, images[a.name.lowercase()] ?: a.art) { onToggle(a) }
        }
    }
}

@Composable
private fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(18.dp))
            .background(if (selected) JW.accent else JW.surface2)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (selected) Color.Black else JW.text)
    }
}

@Composable
private fun ArtistBubble(a: Taste.ArtistInfo, selected: Boolean, art: String?, onClick: () -> Unit) {
    Column(
        Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 8.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(92.dp)) {
            Art(
                art,
                Modifier.fillMaxSize()
                    .then(if (selected) Modifier.border(3.dp, JW.accent, CircleShape) else Modifier),
                corner = 46.dp,
                size = 240,
            )
            if (selected) {
                Box(Modifier.fillMaxSize().clip(CircleShape).background(JW.accent.copy(alpha = 0.25f)))
                CheckBadge(Modifier.align(Alignment.BottomEnd), JW.accent, Color.Black)
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            a.name, fontSize = 13.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 16.sp,
            color = if (selected) JW.accent else JW.text,
        )
    }
}
