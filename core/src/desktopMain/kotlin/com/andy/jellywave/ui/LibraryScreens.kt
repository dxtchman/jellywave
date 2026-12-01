package com.andy.jellywave.ui

import androidx.compose.foundation.layout.aspectRatio

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Brush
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.TrendingUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import coil3.compose.AsyncImage
import com.andy.jellywave.ArtistAbout
import com.andy.jellywave.ArtistInfo
import com.andy.jellywave.Taste
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.border
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.runtime.produceState
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.andy.jellywave.Downloads
import com.andy.jellywave.Server
import com.andy.jellywave.Letters
import com.andy.jellywave.Library
import com.andy.jellywave.PlayerUi
import com.andy.jellywave.Settings
import com.andy.jellywave.Source
import com.andy.jellywave.Track
import com.andy.jellywave.formatTime
import kotlinx.coroutines.launch

private val tabs = listOf("For you", "Songs", "Albums", "Artists", "Playlists", "Shows", "Folders", "Genres", "Radio")

private val trackOrder = compareBy<Track>({ it.discNo }, { it.trackNo }, { it.title.lowercase() })

@Composable
fun HomeScreen() {
    val nav = LocalNav.current
    val tracks by remember { derivedStateOf { Library.visible() } }
    val pager = rememberPagerState(initialPage = Settings.homeTab.coerceIn(0, tabs.size - 1)) { tabs.size }
    val tab = pager.currentPage
    val scope = rememberCoroutineScope()
    val tabRow = rememberLazyListState()
    // Search happens right here, under the name and the source chips. What it looks through is worked out when you
    // tap the box, or quietly a while after the app opens (not straight away: everything else is loading then).
    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var warm by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(45_000); warm = true }
    val searchIndex = rememberSearchIndex(tracks, active = searching || warm, hurry = searching)
    val focusManager = LocalFocusManager.current
    val closeSearch = { query = ""; searching = false; focusManager.clearFocus() }
    BackHandler(searching) { closeSearch() }
    LaunchedEffect(pager.currentPage) {
        Settings.homeTab = pager.currentPage
        // Keep the selected tab name in view when you swipe to it.
        val visible = tabRow.layoutInfo.visibleItemsInfo
        if (visible.none { it.index == pager.currentPage && it.offset >= 0 && it.offset + it.size <= tabRow.layoutInfo.viewportEndOffset }) {
            tabRow.animateScrollToItem((pager.currentPage - 1).coerceAtLeast(0))
        }
    }

    Column(Modifier.fillMaxSize()) {
        val wide = LocalWide.current
        // Pages chosen in the desktop's sidebar show here.
        LaunchedEffect(Settings.homeTab) { if (pager.currentPage != Settings.homeTab) pager.scrollToPage(Settings.homeTab.coerceIn(0, tabs.size - 1)) }
        // Sonicwave Web opened from Jellyfin, phone layout: the way back, top left.
        if (!wide) BackToJellyfin(Modifier.padding(start = 8.dp, top = 4.dp))
        Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 4.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            // A wide window has the name, Stats and Settings in its sidebar already.
            FitTitle(if (wide) tabs[tab] else "Sonicwave", 26.sp, Modifier.weight(1f))
            if (Server.signedIn) {
                if (Library.syncing) {
                    CircularProgressIndicator(Modifier.size(20.dp).padding(2.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(14.dp))
                } else {
                    IconButton(onClick = { Library.sync(showToast = true) }) { Icon(Icons.Rounded.Refresh, "Sync ${Server.label}") }
                }
            }
            if (!wide) {
                IconButton(onClick = { nav.push(Route.DjR) }) { Icon(com.andy.jellywave.dj.DjDeckIcon, "DJ Deck") }
                IconButton(onClick = { nav.push(Route.StatsR) }) { Icon(Icons.Rounded.BarChart, "Stats") }
                IconButton(onClick = { nav.push(Route.SettingsR) }) { Icon(Icons.Rounded.Settings, "Settings") }
            }
        }

        SourceChips()

        // Search, right where you look for things: between where songs come from and the tabs.
        SearchBox(query, searching, onQuery = { query = it }, onOpen = { searching = true }, onClose = closeSearch)

        // A first sync bringing the rest of the songs in while the first ones already show.
        if (Library.filling && tracks.isNotEmpty()) LoadingStrip()

        if (Settings.offline) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).clip(RoundedCornerShape(8.dp)).background(JW.surface2).padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.CloudOff, null, tint = JW.accent, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Offline mode: phone songs and downloads only", fontSize = 13.sp, color = JW.dim, modifier = Modifier.weight(1f))
                Text("Turn off", color = JW.accent, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clickable { Settings.offline = false })
            }
        }

        Box(Modifier.weight(1f)) {
        Column(Modifier.fillMaxSize()) {
        LazyRow(state = tabRow, contentPadding = PaddingValues(horizontal = 10.dp)) {
            itemsIndexed(tabs) { i, name ->
                val sel = i == tab
                Column(
                    Modifier.clickable { scope.launch { pager.animateScrollToPage(i) } }.padding(horizontal = 10.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(name, fontSize = 16.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium, color = if (sel) JW.text else JW.dim)
                    Spacer(Modifier.height(4.dp))
                    Box(Modifier.width(22.dp).height(3.dp).clip(RoundedCornerShape(2.dp)).background(if (sel) JW.accent else Color.Transparent))
                }
            }
        }

        // Swipe left and right between the tabs, like Finamp.
        HorizontalPager(pager, Modifier.weight(1f), beyondViewportPageCount = 1, key = { tabs[it] }) { page ->
            Box(Modifier.fillMaxSize()) {
            if (tracks.isEmpty() && page != 4 && page != 5 && page != 8) {
                LibraryEmpty()
            } else {
                when (page) {
                    0 -> ForYouTab()
                    1 -> SongsTab(tracks)
                    2 -> AlbumsTab(tracks)
                    3 -> ArtistsTab(tracks)
                    4 -> PlaylistsTab()
                    5 -> ShowsTab()
                    8 -> RadioTab()
                    6 -> FoldersTab(tracks)
                    else -> GenresTab(tracks)
                }
            }
            }
        }
        }
        if (searching) SearchResults(query, searchIndex, Modifier.fillMaxSize().background(JW.bg))
        }
    }
}

/** One line of [text] at up to [max], made a little smaller only when the space is too narrow for all of it. */
@Composable
private fun FitTitle(text: String, max: androidx.compose.ui.unit.TextUnit, modifier: Modifier) {
    androidx.compose.foundation.layout.BoxWithConstraints(modifier) {
        val measurer = androidx.compose.ui.text.rememberTextMeasurer()
        val width = remember(text, max) {
            measurer.measure(text, TextStyle(fontSize = max, fontWeight = FontWeight.ExtraBold), softWrap = false, maxLines = 1).size.width
        }
        val room = constraints.maxWidth
        val size = if (width <= room || width == 0) max else max * (room.toFloat() / width * 0.97f)
        Text(text, fontSize = size, fontWeight = FontWeight.ExtraBold, color = JW.text, maxLines = 1, softWrap = false)
    }
}

/** The search box on the home screen: type right in it; the X (or back) closes the search. */
@Composable
private fun SearchBox(query: String, open: Boolean, onQuery: (String) -> Unit, onOpen: () -> Unit, onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val shape = RoundedCornerShape(8.dp)
    // Square-cornered and outlined like the source chips above it.
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).height(46.dp)
            .clip(shape).background(JW.surface2)
            .border(1.dp, if (open) JW.accent.copy(alpha = 0.7f) else androidx.compose.material3.MaterialTheme.colorScheme.outline, shape)
            .clickable { focus.requestFocus(); keyboard?.show() }
            .padding(start = 14.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Search, null, tint = if (open) JW.accent else JW.dim, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (query.isEmpty()) Text("Songs, albums, artists", color = JW.dim, fontSize = 15.sp, maxLines = 1)
            BasicTextField(
                value = query,
                onValueChange = onQuery,
                singleLine = true,
                textStyle = TextStyle(color = JW.text, fontSize = 15.sp),
                cursorBrush = SolidColor(JW.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus).onFocusChanged { if (it.isFocused) onOpen() },
            )
        }
        if (open) IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, "Close search", tint = JW.dim) }
        else Spacer(Modifier.width(12.dp))
    }
}

@Composable
private fun SourceChips() {
    val showJf = Server.signedIn || Library.remote.isNotEmpty()
    if (!showJf) return
    // "This computer" once music folders on it are picked (Settings → Library).
    val options = listOfNotNull(0 to "All", (1 to "This computer").takeIf { Library.local.isNotEmpty() }, 2 to Server.label, 3 to "Downloaded")
    LazyRow(contentPadding = PaddingValues(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(options) { (i, label) ->
            FilterChip(
                selected = Settings.sourceFilter == i,
                onClick = { Settings.sourceFilter = i },
                label = { Text(label) },
                leadingIcon = if (i == 2) ({ ServerLogo(Server.kind, Modifier.size(16.dp)) }) else null,
                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = JW.accent.copy(alpha = 0.22f), selectedLabelColor = JW.text),
            )
        }
    }
}

@Composable
private fun LibraryEmpty() {
    val nav = LocalNav.current
    when {
        !Library.loaded || Library.scanning || Library.syncing -> LibraryLoading()
        Settings.sourceFilter == 3 || (Settings.offline && Settings.sourceFilter == 2) ->
            EmptyState("No downloads yet", "Use ⋮ → Download on any ${Server.label} song, album or playlist to keep it on your phone.")
        !Library.hasAudioPermission() && !Server.signedIn -> EmptyState(
            "Welcome to Sonicwave",
            "Allow access to the music on your phone, or connect your Jellyfin, Emby or Plex server.",
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = { UiState.requestPermission() }) { Text("Allow music access") }
                TextButton(onClick = { Setup.add() }) { Text("Connect a server") }
            }
        }
        else -> EmptyState("No songs here", "Nothing matches this filter yet.") {
            if (!Server.signedIn) TextButton(onClick = { Setup.add() }) { Text("Connect a server") }
        }
    }
}

/**
 * The library being read in or downloaded with nothing to show yet: what's happening and how far it's got, instead of
 * an empty page. The first songs take its place as soon as they're in.
 */
@Composable
private fun LibraryLoading() {
    val got = Library.syncGot
    val total = Library.syncTotal
    val counting = Library.syncing && total > 0
    val p by androidx.compose.animation.core.animateFloatAsState(if (counting) (got.toFloat() / total).coerceIn(0f, 1f) else 0f, label = "loading")
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(Icons.Rounded.LibraryMusic, null, tint = JW.accent, modifier = Modifier.size(52.dp))
        Spacer(Modifier.height(16.dp))
        Text(
            when {
                Library.syncing -> "Getting your music from ${Server.label}"
                Library.scanning -> "Looking for music"
                else -> "Opening your library"
            },
            fontSize = 20.sp, fontWeight = FontWeight.Bold, color = JW.text, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            when {
                counting -> "${songCount(got)} of ${songCount(total)} songs"
                Library.syncing -> "Connecting…"
                else -> "Just a moment…"
            },
            fontSize = 14.sp, color = JW.dim, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(20.dp))
        val bar = Modifier.widthIn(max = 320.dp).fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp))
        if (counting) androidx.compose.material3.LinearProgressIndicator(progress = { p }, modifier = bar, color = JW.accent, trackColor = JW.surface2)
        else androidx.compose.material3.LinearProgressIndicator(modifier = bar, color = JW.accent, trackColor = JW.surface2)
        if (Library.syncing) {
            Spacer(Modifier.height(14.dp))
            Text("Your songs show up here as they arrive.", fontSize = 13.sp, color = JW.faint, textAlign = TextAlign.Center)
        }
    }
}

/** A first sync still bringing songs in while the first ones show: how far it's got, under the search box. */
@Composable
private fun LoadingStrip() {
    val got = Library.syncGot
    val total = Library.syncTotal
    val p by androidx.compose.animation.core.animateFloatAsState(if (total > 0) (got.toFloat() / total).coerceIn(0f, 1f) else 0f, label = "loading")
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp)) {
        Text(
            if (total > 0 && got < total) "Loading your library · ${songCount(got)} of ${songCount(total)} songs" else "Loading your library · almost done",
            fontSize = 12.sp, color = JW.dim,
        )
        Spacer(Modifier.height(5.dp))
        androidx.compose.material3.LinearProgressIndicator(
            progress = { p },
            modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)),
            color = JW.accent,
            trackColor = JW.surface2,
        )
    }
}

/** 21450 -> "21,450". */
private fun songCount(n: Int): String {
    val s = n.toString()
    val out = StringBuilder(s.length + s.length / 3)
    for (i in s.indices) {
        if (i > 0 && (s.length - i) % 3 == 0) out.append(',')
        out.append(s[i])
    }
    return out.toString()
}

private val songSorts = listOf("Title", "Artist", "Album", "Recently added", "Most played", "Duration")

fun sortSongs(tracks: List<Track>, sort: Int): List<Track> = when (sort) {
    1 -> tracks.sortedWith(compareBy<Track>({ it.artist.lowercase() }, { it.album.lowercase() }, { it.discNo }, { it.trackNo }))
    2 -> tracks.sortedWith(compareBy<Track>({ it.album.lowercase() }, { it.discNo }, { it.trackNo }))
    3 -> tracks.sortedByDescending { it.addedAt }
    4 -> { val c = Library.playCounts; tracks.sortedByDescending { c[it.key] ?: 0 } }
    5 -> tracks.sortedByDescending { it.durationMs }
    else -> tracks.sortedBy { it.title.lowercase() }
}

@Composable
private fun SongsTab(tracks: List<Track>) {
    val sorted by remember(tracks) { derivedStateOf { sortSongs(tracks, Settings.songSort) } }
    val grid = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    val letters = remember(sorted, Settings.songSort) {
        when (Settings.songSort) {
            0 -> Letters.firstIndex(sorted) { it.title }
            1 -> Letters.firstIndex(sorted) { it.artist }
            2 -> Letters.firstIndex(sorted) { it.album }
            else -> emptyMap()
        }
    }
    val cell = libraryCell()
    Box(Modifier.fillMaxSize()) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(cell),
        state = grid,
        contentPadding = PaddingValues(start = 8.dp, end = if (letters.size > 1) ScrubberWidth else 8.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Row(Modifier.fillMaxWidth().padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${sorted.size} songs", color = JW.dim, fontSize = 13.sp, modifier = Modifier.weight(1f))
                SortButton(songSorts, Settings.songSort) { Settings.songSort = it }
                TextButton(onClick = { PlayerUi.play(sorted, shuffled = true) }) {
                    Icon(Icons.Rounded.Shuffle, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Shuffle all")
                }
            }
        }
        itemsIndexed(sorted, key = { _, t -> t.key }) { i, t ->
            SongCard(t, small = cell < 140.dp) { PlayerUi.play(sorted, i) }
        }
    }
    LetterScrubber(letters) { i -> scope.launch { grid.scrollToItem(i + 1) } }
    }
}

@Composable
fun SortButton(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) {
            Icon(Icons.AutoMirrored.Rounded.Sort, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text(options.getOrElse(selected) { options[0] })
        }
        DropdownMenu(open, { open = false }) {
            options.forEachIndexed { i, o ->
                DropdownMenuItem(
                    text = { Text(o, color = if (i == selected) JW.accent else JW.text) },
                    onClick = { open = false; onSelect(i) },
                )
            }
        }
    }
}

private val albumSorts = listOf("Title", "Artist", "Year", "Recently added", "Favorites first")

@Composable
private fun AlbumsTab(tracks: List<Track>) {
    val nav = LocalNav.current
    val albums by remember(tracks) {
        derivedStateOf {
            val list = Library.albums(tracks)
            when (Settings.albumSort) {
                1 -> list.sortedWith(compareBy({ it.artist.lowercase() }, { it.year }))
                2 -> list.sortedByDescending { it.year }
                3 -> list.sortedByDescending { a -> a.tracks.maxOf { it.addedAt } }
                4 -> { val favs = Library.favAlbums; list.sortedBy { it.title.lowercase() }.sortedByDescending { it.key in favs } }
                else -> list.sortedBy { it.title.lowercase() }
            }
        }
    }
    val grid = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    val letters = remember(albums, Settings.albumSort) {
        when (Settings.albumSort) {
            0 -> Letters.firstIndex(albums) { it.title }
            1 -> Letters.firstIndex(albums) { it.artist }
            else -> emptyMap()
        }
    }
    Box(Modifier.fillMaxSize()) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(libraryCell()),
        state = grid,
        contentPadding = PaddingValues(start = 8.dp, end = if (letters.size > 1) ScrubberWidth else 8.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Row(Modifier.fillMaxWidth().padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${albums.size} albums", color = JW.dim, fontSize = 13.sp, modifier = Modifier.weight(1f))
                SortButton(albumSorts, Settings.albumSort) { Settings.albumSort = it }
            }
        }
        items(albums, key = { it.key }) { a -> AlbumCard(a) { nav.push(Route.AlbumR(a.key)) } }
    }
    LetterScrubber(letters) { i -> scope.launch { grid.scrollToItem(i + 1) } }
    }
}

@Composable
private fun ArtistsTab(tracks: List<Track>) {
    val nav = LocalNav.current
    var favFirst by rememberSaveable { mutableStateOf(false) }
    val artists = remember(tracks, favFirst, Library.favArtists) {
        val all = Library.artists(tracks)
        if (favFirst) all.filter { Library.isFavoriteArtist(it.name) } else all
    }
    val photos by androidx.compose.runtime.produceState(emptyMap<String, String>()) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { ArtistPhotos.get() }
    }
    val grid = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    // Artists are sorted without a leading "The", so file them that way too.
    val letters = remember(artists) { Letters.firstIndex(artists) { it.name.lowercase().removePrefix("the ") } }
    val cell = libraryCell()
    Box(Modifier.fillMaxSize()) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(cell),
        state = grid,
        contentPadding = PaddingValues(start = 8.dp, end = if (letters.size > 1) ScrubberWidth else 8.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${artists.size} artists", color = JW.dim, fontSize = 13.sp, modifier = Modifier.weight(1f))
                FilterChip(selected = favFirst, onClick = { favFirst = !favFirst }, label = { Text("Favorites") }, leadingIcon = { Icon(Icons.Rounded.Favorite, null, modifier = Modifier.size(16.dp)) })
            }
        }
        items(artists, key = { it.name.lowercase() }) { a ->
            val small = cell < 140.dp
            ArtistCard(
                name = a.name,
                picture = photos[a.name.lowercase()],
                cover = a.tracks.firstOrNull { it.art != null } ?: a.tracks.firstOrNull(),
                subtitle = (if (Library.isFavoriteArtist(a.name)) "♥ " else "") +
                    (if (small) "${a.tracks.size} songs" else "${a.albumCount} album${if (a.albumCount == 1) "" else "s"} • ${a.tracks.size} songs"),
                small = small,
            ) { nav.push(Route.ArtistR(a.name)) }
        }
    }
    LetterScrubber(letters) { i -> scope.launch { grid.scrollToItem(i + 1) } }
    }
}

@Composable
private fun PlaylistsTab() {
    val nav = LocalNav.current
    var creating by remember { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            ListRow("Favorites", "${Library.localFavorites.size + Library.jfFavorites.size} songs", icon = Icons.Rounded.Favorite, onClick = { nav.push(Route.SmartR("favorites")) })
            ListRow("Recently added", null, icon = Icons.Rounded.NewReleases, onClick = { nav.push(Route.SmartR("recent")) })
            ListRow("Recently played", null, icon = Icons.Rounded.History, onClick = { nav.push(Route.SmartR("played")) })
            ListRow("Most played", null, icon = Icons.Rounded.TrendingUp, onClick = { nav.push(Route.SmartR("most")) })
            if (Server.signedIn || Downloads.done.isNotEmpty()) {
                ListRow("Downloaded", "${Downloads.done.size} songs", icon = Icons.Rounded.DownloadDone, onClick = { nav.push(Route.SmartR("downloaded")) })
            }
        }
        // Smart playlists: made from rules, they update themselves.
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionTitle("Smart playlists", Modifier.weight(1f))
                IconButton(onClick = { nav.push(Route.SmartEditR(null)) }) { Icon(Icons.Rounded.Add, "New smart playlist") }
            }
        }
        val smart = com.andy.jellywave.SmartPlaylists.let { sp -> sp.version.let { sp.all() } }
        if (smart.isEmpty()) {
            item {
                Text(
                    "Tap + to make one from rules, like \"dubstep, played fewer than 3 times\". It keeps itself up to date.",
                    color = JW.dim, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
        }
        items(smart, key = { "sp" + it.id }) { sp ->
            ListRow(sp.name, com.andy.jellywave.SmartPlaylists.summary(sp), icon = Icons.Rounded.AutoAwesome, onClick = { nav.push(Route.SmartPlaylistR(sp.id)) })
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionTitle("Your playlists", Modifier.weight(1f))
                IconButton(onClick = { creating = true }) { Icon(Icons.Rounded.Add, "New playlist") }
            }
        }
        if (Library.userPlaylists.isEmpty()) {
            item { Text("Tap + to make one, or use ⋮ → Add to playlist on any song.", color = JW.dim, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp)) }
        }
        items(Library.userPlaylists, key = { it.id }) { p ->
            ListRow(p.name, "${p.keys.size} songs", art = p.keys.firstNotNullOfOrNull { Library.get(it)?.art }, onClick = { nav.push(Route.UserPlaylistR(p.id)) })
        }
        if (Library.remotePlaylists.isNotEmpty()) {
            item { SectionTitle("${Server.label} playlists") }
            items(Library.remotePlaylists, key = { "jf" + it.id }) { p ->
                ListRow(p.name, "${p.count} songs", art = p.art, onClick = { nav.push(Route.RemotePlaylistR(p.id, p.name)) })
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
    if (creating) {
        NameDialog("New playlist", "") { name ->
            creating = false
            if (name != null) Library.createPlaylist(name)
        }
    }
}

@Composable
fun NameDialog(title: String, initial: String, onDone: (String?) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = { onDone(null) },
        title = { Text(title) },
        text = { OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Name") }) },
        confirmButton = { TextButton(onClick = { onDone(name.ifBlank { "New playlist" }) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = { onDone(null) }) { Text("Cancel") } },
    )
}

@Composable
private fun FoldersTab(tracks: List<Track>) {
    val nav = LocalNav.current
    val folders = remember(tracks) { Library.folders(tracks) }
    if (folders.isEmpty()) {
        EmptyState("No folders", "Folders are for songs stored on your phone.")
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        items(folders, key = { it.path }) { f ->
            ListRow(f.name, "${f.tracks.size} songs • ${f.path}", icon = Icons.Rounded.Folder, onClick = { nav.push(Route.FolderR(f.path)) })
        }
    }
}

/** Artist photos from the media server (name in lower case → image), asked for once per app run. */
private object ArtistPhotos {
    @Volatile private var all: Map<String, String>? = null
    suspend fun get(): Map<String, String> = all ?: runCatching { com.andy.jellywave.Server.api.artistImages() }.getOrNull()
        ?.also { if (it.isNotEmpty()) all = it }.orEmpty()
}

private fun mainArtist(t: Track) = t.artistOrAlbumArtist.split(", ", "; ", " & ", " feat", " ft.").first().trim()

/**
 * One artist per genre for its card: someone you've played in it lately, or one of its biggest artists in your
 * library. A different one every 4 hours (with the mixes: midnight, 4, 8, noon, 4 pm, 8 pm).
 */
private fun genreFaces(list: List<Pair<com.andy.jellywave.mix.GenreFamilies.Family, List<Track>>>): Map<String, Pair<String, Track>> {
    val since = System.currentTimeMillis() / 1000 - 30 * 86400L
    val lately = HashMap<String, Int>()
    for (p in com.andy.jellywave.PlayLog.all()) if (p.at >= since) Library.get(p.key)?.let { lately.merge(mainArtist(it).lowercase(), 1, Int::plus) }
    val counts = Library.playCounts
    val slot = com.andy.jellywave.Mixes.slot()
    val out = HashMap<String, Pair<String, Track>>()
    for ((g, ts) in list) {
        val byArtist = ts.groupBy { mainArtist(it) }.filterKeys { it.isNotBlank() && !it.equals("various artists", true) }
        if (byArtist.isEmpty()) continue
        val recent = byArtist.keys.filter { (lately[it.lowercase()] ?: 0) > 0 }.sortedByDescending { lately[it.lowercase()] }.take(5)
        val biggest = byArtist.entries.sortedByDescending { (_, songs) -> songs.size + songs.sumOf { counts[it.key] ?: 0 } }.map { it.key }.take(6)
        val pool = (recent + biggest).distinct()
        val name = pool[kotlin.random.Random(slot * 31 + g.id.hashCode()).nextInt(pool.size)]
        val songs = byArtist.getValue(name)
        out[g.id] = name to (songs.firstOrNull { it.art != null } ?: songs.first())
    }
    return out
}

@Composable
private fun GenresTab(tracks: List<Track>) {
    val nav = LocalNav.current
    // Familiar genres (Hip-Hop & Rap, House, Trance…) instead of every raw tag: tags in real libraries are a mess
    // ("Dance;Dance-Pop;Drum And Bass;…" as one genre). Sorted off the main thread, with an artist for each card.
    val slot = com.andy.jellywave.Mixes.slot()
    val families by androidx.compose.runtime.produceState<Pair<List<Pair<com.andy.jellywave.mix.GenreFamilies.Family, List<Track>>>, Map<String, Pair<String, Track>>>?>(null, tracks, slot) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val fams = com.andy.jellywave.Genres.byFamily(tracks)
            fams to genreFaces(fams)
        }
    }
    val photos by androidx.compose.runtime.produceState(emptyMap<String, String>()) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { ArtistPhotos.get() }
    }
    val list = families?.first
    val faces = families?.second.orEmpty()
    when {
        list == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { androidx.compose.material3.CircularProgressIndicator() }
        list.isEmpty() -> EmptyState("No genres", "Your songs don't have genre tags yet.")
        // Columns by the space there is: two on a phone-sized window, up to seven big cards on a wide screen.
        else -> androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
            val cols = (maxWidth / 330.dp).let { kotlin.math.round(it).toInt() }.coerceIn(2, 7)
            LazyVerticalGrid(GridCells.Fixed(cols), Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(8.dp)) {
            items(list.size, key = { list[it].first.id }) { i ->
                val (g, ts) = list[i]
                val face = faces[g.id]
                // The card keeps its shape and everything on it grows with it, so wide windows get bigger cards
                // rather than thin strips.
                androidx.compose.foundation.layout.BoxWithConstraints(
                    Modifier.padding(6.dp).fillMaxWidth().aspectRatio(1.5f).clip(RoundedCornerShape(14.dp))
                        .background(Brush.linearGradient(listOf(Color(g.c1), Color(g.c2))))
                        .clickable { nav.push(Route.GenreR(g.id)) },
                ) {
                    val k = (maxWidth / 156.dp).coerceIn(1f, 2.6f)
                    if (face != null) {
                        // Tilted in the corner, like the genre cards in other music apps.
                        Art(
                            photos[face.first.lowercase()] ?: face.second.art,
                            Modifier.align(Alignment.BottomEnd).offset(x = 14.dp * k, y = 10.dp * k).size(76.dp * k)
                                .graphicsLayer { rotationZ = 22f },
                            corner = 6.dp * k,
                            size = if (k > 1.4f) 400 else 200,
                            track = face.second,
                        )
                    }
                    Column(Modifier.fillMaxSize().padding(12.dp * k)) {
                        // The name grows more gently than the card, so long names like Alternative still fit on a line.
                        val tk = 1f + (k - 1f) * 0.55f
                        Text(g.name, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp * tk, lineHeight = 20.sp * tk, maxLines = 2,
                            modifier = Modifier.fillMaxWidth(0.66f))
                        Spacer(Modifier.weight(1f))
                        Text("${"%,d".format(ts.size)} songs", color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp * (1f + (k - 1f) * 0.55f))
                    }
                }
            }
            }
        }
    }
}

// ---------------- Detail screens ----------------

private fun allTracks(): List<Track> = com.andy.jellywave.Blocked.filter(Library.local + Library.remote)

@Composable
fun AlbumScreen(key: String) {
    val nav = LocalNav.current
    val tracks = remember(key, Library.local, Library.remote, com.andy.jellywave.Blocked.keys) { allTracks().filter { it.albumKey == key }.sortedWith(trackOrder) }
    val album = remember(tracks) { Library.albums(tracks).firstOrNull() }
    if (album == null) {
        Column { TopBar("Album"); EmptyState("Album not found", "It may have been removed from your library.") }
        return
    }
    var menu by remember { mutableStateOf(false) }
    val multiDisc = tracks.map { it.discNo }.distinct().size > 1
    // The header fades down from the cover's color, like Finamp.
    val tint = rememberArtColor(album.art)
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(lerp(JW.bg, tint, 0.5f), lerp(JW.bg, tint, 0.15f), JW.bg)))) {
            TopBar("") {
                val favAlbum = Library.isFavoriteAlbum(album.key)
                IconButton(onClick = { Library.toggleFavoriteAlbum(album.key) }) {
                    Icon(if (favAlbum) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, "Favorite album", tint = if (favAlbum) JW.accent else JW.text)
                }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "More") }
                    TrackMenu(tracks, menu, { menu = false }, showGoTo = false)
                }
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Art(album.art, Modifier.size(230.dp), corner = 14.dp, size = 700)
                Spacer(Modifier.height(14.dp))
                Text(album.title, fontSize = 22.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Text(
                    album.artist,
                    color = JW.accent,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clickable { nav.push(Route.ArtistR(album.artist)) }.padding(4.dp),
                )
                Text(
                    listOfNotNull(album.year.takeIf { it > 0 }?.toString(), "${tracks.size} songs", formatTime(tracks.sumOf { it.durationMs }))
                        .joinToString(" • "),
                    color = JW.dim, fontSize = 13.sp,
                )
            }
            PlayShuffleRow(tracks) {
                if (album.tracks.any { Server.owns(it) } && Server.signedIn && !Settings.offline) {
                    IconButton(onClick = { Server.albumId(album.key)?.let { instantMix(it) } }) { Icon(Icons.Rounded.AutoAwesome, "Instant mix") }
                }
                DownloadAllButton(tracks)
            }
            }
        }
        itemsIndexed(tracks, key = { _, t -> t.key }) { i, t ->
            if (multiDisc && (i == 0 || tracks[i - 1].discNo != t.discNo)) {
                Text("Disc ${t.discNo}", color = JW.dim, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 16.dp, top = 10.dp))
            }
            TrackRow(t, onClick = { PlayerUi.play(tracks, i) }, number = t.trackNo, showArt = false)
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
fun ArtistScreen(name: String) {
    val nav = LocalNav.current
    val tracks = remember(name, Library.local, Library.remote, com.andy.jellywave.Blocked.keys) {
        val n = name.trim().lowercase()
        allTracks().filter { it.artistOrAlbumArtist.trim().lowercase() == n || it.artist.lowercase().split(", ").contains(n) }
    }
    val albums = remember(tracks) { Library.albums(tracks).sortedByDescending { it.year } }
    val songs = remember(tracks) { tracks.sortedWith(compareBy<Track>({ -it.year }, { it.album.lowercase() }, { it.discNo }, { it.trackNo })) }
    val tint = rememberArtColor(albums.firstNotNullOfOrNull { it.art })
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(lerp(JW.bg, tint, 0.45f), JW.bg)))) {
            TopBar(name, "${albums.size} albums • ${songs.size} songs") {
                val fav = Library.isFavoriteArtist(name)
                IconButton(onClick = { Library.toggleFavoriteArtist(name) }) {
                    Icon(if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, "Favorite artist", tint = if (fav) JW.accent else JW.text)
                }
            }
            PlayShuffleRow(songs) {
                val jfId = tracks.firstOrNull { Server.owns(it) }?.id
                if (jfId != null && Server.signedIn && !Settings.offline) {
                    IconButton(onClick = { instantMix(jfId) }) { Icon(Icons.Rounded.AutoAwesome, "Instant mix") }
                }
                DownloadAllButton(songs)
            }
            }
            if (albums.isNotEmpty()) {
                SectionTitle("Albums")
                LazyRow(contentPadding = PaddingValues(horizontal = 8.dp)) {
                    items(albums, key = { it.key }) { a ->
                        Box(Modifier.width(150.dp)) { AlbumCard(a) { nav.push(Route.AlbumR(a.key)) } }
                    }
                }
            }
            ArtistAboutSection(name)
            SectionTitle("Songs")
        }
        itemsIndexed(songs, key = { _, t -> t.key }) { i, t -> TrackRow(t, onClick = { PlayerUi.play(songs, i) }) }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

/** The artist's bio and photo, and similar artists (the ones in your library first). */
@Composable
private fun ArtistAboutSection(name: String) {
    val nav = LocalNav.current
    var about by remember(name) { mutableStateOf<ArtistAbout?>(ArtistInfo.cached(name)) }
    LaunchedEffect(name) { ArtistInfo.load(name)?.let { about = it } }
    val a = about ?: return
    val library = remember(Library.local, Library.remote) { allTracks().groupBy { Taste.normName(it.artistOrAlbumArtist) } }

    if (a.bio.isNotEmpty() || a.fans > 0) {
        SectionTitle("About")
        var open by remember(name) { mutableStateOf(false) }
        val uri = LocalUriHandler.current
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(16.dp)).background(JW.surface)
                .clickable(enabled = a.bio.isNotEmpty()) { open = !open }.padding(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (a.picture != null) {
                    AsyncImage(a.picture, null, contentScale = ContentScale.Crop, modifier = Modifier.size(64.dp).clip(CircleShape).background(JW.surface2))
                    Spacer(Modifier.width(12.dp))
                }
                Column {
                    Text(name, fontWeight = FontWeight.Bold, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (a.fans > 0) Text(ArtistInfo.fansText(a.fans) + " on Deezer", color = JW.dim, fontSize = 13.sp)
                }
            }
            if (a.bio.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    a.bio, color = JW.text.copy(alpha = 0.85f), fontSize = 14.sp, lineHeight = 20.sp,
                    maxLines = if (open) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis,
                )
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (open) "Show less" else "Read more", color = JW.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.weight(1f))
                    val link = a.link
                    Text(
                        "From ${a.source}" + if (link != null) " ↗" else "",
                        color = JW.dim, fontSize = 12.sp,
                        modifier = if (link != null) Modifier.clickable { runCatching { uri.openUri(link) } } else Modifier,
                    )
                }
            }
        }
    }

    if (a.similar.isNotEmpty()) {
        SectionTitle("Similar artists")
        // Ones you have come first (a stable sort keeps Deezer's order within each group).
        val sorted = remember(a, library) { a.similar.sortedByDescending { Taste.normName(it.name) in library } }
        LazyRow(contentPadding = PaddingValues(horizontal = 10.dp)) {
            items(sorted, key = { it.name }) { s ->
                val mine = library[Taste.normName(s.name)]
                Column(
                    Modifier.width(104.dp).clip(RoundedCornerShape(12.dp))
                        .clickable {
                            if (mine != null) nav.push(Route.ArtistR(mine.first().artistOrAlbumArtist))
                            else Library.toast("${s.name} isn't in your library")
                        }
                        .padding(6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(Modifier.size(88.dp).graphicsLayer { alpha = if (mine != null) 1f else 0.55f }) {
                        if (s.picture != null) {
                            AsyncImage(s.picture, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().clip(CircleShape).background(JW.surface2))
                        } else {
                            Art(mine?.firstNotNullOfOrNull { it.art }, Modifier.fillMaxSize(), corner = 44.dp, size = 200)
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(s.name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                    Text(
                        if (mine != null) "In your library" else if (s.fans > 0) ArtistInfo.fansText(s.fans) else " ",
                        color = if (mine != null) JW.accent else JW.dim, fontSize = 11.sp, maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
fun TrackListScreen(
    title: String,
    subtitle: String?,
    tracks: List<Track>,
    playlistId: String? = null,
    loading: Boolean = false,
    empty: String = "Nothing here yet.",
    onReorder: ((Int, Int) -> Unit)? = null,
    onRemove: ((Int, Track) -> Unit)? = null,
    /** Shown under the title and Play / Shuffle (a genre's search box and sub-genres). */
    header: (@Composable () -> Unit)? = null,
    actions: @Composable () -> Unit = {},
) {
    var menu by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val local = remember(tracks) { mutableStateListOf<Track>().apply { addAll(tracks) } }
    val drop by rememberUpdatedState(onReorder)
    val reorder = remember(onReorder != null) {
        if (onReorder == null) null else ReorderState(
            listState, header = 1, minPos = 0, count = { local.size },
            onMove = { a, b -> local.add(b, local.removeAt(a)) },
            onDrop = { a, b -> drop?.invoke(a, b) },
        )
    }
    val shown: List<Track> = if (reorder != null) local else tracks
    LazyColumn(Modifier.fillMaxSize(), state = listState) {
        item {
            TopBar(title, subtitle ?: "${tracks.size} songs • ${formatTime(tracks.sumOf { it.durationMs })}") {
                actions()
                if (tracks.isNotEmpty()) {
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "More") }
                        TrackMenu(tracks, menu, { menu = false }, showGoTo = false)
                    }
                }
            }
            if (tracks.isNotEmpty()) PlayShuffleRow(tracks) { DownloadAllButton(tracks) }
            header?.invoke()
        }
        if (loading) item { Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
        else if (tracks.isEmpty()) item { EmptyState("Empty", empty) }
        itemsIndexed(shown, key = { i, t -> if (reorder != null) "r" + t.key else "$i-${t.key}" }) { i, t ->
            val lazyIndex = i + 1
            val dragging = reorder?.isDragging(lazyIndex) == true
            Box(
                if (dragging) Modifier.zIndex(1f).graphicsLayer { translationY = reorder?.offset ?: 0f; shadowElevation = 12f }
                else Modifier.animateItem(),
            ) {
                TrackRow(
                    t,
                    onClick = { PlayerUi.play(shown, i) },
                    playlistId = playlistId,
                    trailing = if (reorder != null) { { DragHandle(reorder, lazyIndex) } } else null,
                    swipe = reorder?.draggingIndex == null,
                    onRemove = if (onRemove != null) { { onRemove(i, t) } } else null,
                )
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
fun FolderScreen(path: String) {
    val tracks = remember(path, Library.local, com.andy.jellywave.Blocked.keys) { com.andy.jellywave.Blocked.filter(Library.local.filter { it.folder == path }).sortedWith(trackOrder) }
    TrackListScreen(path.trimEnd('/').substringAfterLast('/').ifBlank { path }, path, tracks)
}

@Composable
fun GenreScreen(name: String) {
    val family = com.andy.jellywave.mix.GenreFamilies.family(name)
    if (family == null) {
        // An old link to a raw tag.
        val tracks by remember(name) { derivedStateOf { Library.visible().filter { com.andy.jellywave.Genres.hasTag(it, name) }.sortedBy { it.title.lowercase() } } }
        TrackListScreen(name, null, tracks)
        return
    }
    val all = Library.visible()
    val data by androidx.compose.runtime.produceState<Pair<List<Track>, List<Pair<String, Int>>>?>(null, name, all) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            // The songs whose main genre this is (every song is filed under one).
            val main = com.andy.jellywave.Genres.primaryOf(all)
            val ts = all.filter { main[it.key] == family.id }.sortedWith(compareBy({ it.artistOrAlbumArtist.lowercase() }, { it.album.lowercase() }, { it.trackNo }))
            ts to com.andy.jellywave.Genres.subGenres(family.id, ts)
        }
    }
    var sub by rememberSaveable(name) { mutableStateOf<String?>(null) }
    var query by rememberSaveable(name) { mutableStateOf("") }
    val (ts, subs) = data ?: (emptyList<Track>() to emptyList())
    val shown = remember(ts, sub, query) {
        val inSub = sub?.let { s -> ts.filter { com.andy.jellywave.Genres.hasTag(it, s) } } ?: ts
        // Search inside this genre: song, artist or album.
        val q = query.trim().lowercase()
        if (q.isEmpty()) inSub else inSub.filter { t -> t.title.lowercase().contains(q) || t.artist.lowercase().contains(q) || t.album.lowercase().contains(q) }
    }
    TrackListScreen(
        family.name, if (data == null) "Sorting…" else "${shown.size} songs", shown, loading = data == null,
        empty = if (query.isNotBlank()) "Nothing in ${family.name} matches \"${query.trim()}\"." else "Nothing here yet.",
        header = {
            // Search inside this genre, and its sub-genres to narrow it down.
            androidx.compose.material3.OutlinedTextField(
                query, { query = it },
                singleLine = true,
                placeholder = { Text("Search ${family.name}") },
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, "Clear") } },
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            )
            if (subs.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    subs.forEach { (tag, n) ->
                        FilterChip(selected = sub == tag, onClick = { sub = if (sub == tag) null else tag }, label = { Text("$tag  $n", fontSize = 12.sp) })
                    }
                }
            }
        },
    )
}

@Composable
fun SmartScreen(kind: String) {
    val tracks by remember(kind) {
        derivedStateOf {
            val vis = Library.visible()
            when (kind) {
                "favorites" -> vis.filter { Library.isFavorite(it) }.sortedBy { it.title.lowercase() }
                "recent" -> vis.sortedByDescending { it.addedAt }.take(300)
                "played" -> Library.recentPlays.mapNotNull { Library.get(it) }
                "most" -> { val c = Library.playCounts; vis.filter { (c[it.key] ?: 0) > 0 }.sortedByDescending { c[it.key] ?: 0 }.take(200) }
                else -> com.andy.jellywave.Blocked.filter(Library.remote).filter { Downloads.done.contains(it.id) }.sortedWith(compareBy({ it.artist.lowercase() }, { it.album.lowercase() }, { it.trackNo }))
            }
        }
    }
    val title = when (kind) {
        "favorites" -> "Favorites"; "recent" -> "Recently added"; "played" -> "Recently played"; "most" -> "Most played"; else -> "Downloaded"
    }
    val sub = if (kind == "downloaded") "${tracks.size} songs • ${"%.1f".format(Downloads.totalBytes / 1_048_576.0)} MB" else null
    TrackListScreen(title, sub, tracks, empty = if (kind == "favorites") "Tap the heart on a song to add it here." else "Nothing here yet.")
}

@Composable
fun UserPlaylistScreen(id: String) {
    val nav = LocalNav.current
    val p = Library.userPlaylists.firstOrNull { it.id == id }
    if (p == null) {
        Column { TopBar("Playlist"); EmptyState("Playlist deleted", "") }
        return
    }
    val tracks = com.andy.jellywave.Blocked.filter(p.keys.mapNotNull { Library.get(it) })
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val exporter = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("audio/x-mpegurl")) { uri ->
        if (uri != null) runCatching { com.andy.jellywave.Files.exportM3u(ctx, uri, tracks) }.onSuccess { Library.toast("Exported ${p.name}") }.onFailure { Library.toast("Export failed: ${it.message}") }
    }
    TrackListScreen(
        p.name, null, tracks, playlistId = p.id, empty = "Use ⋮ → Add to playlist on any song.",
        onReorder = { from, to -> Library.moveInPlaylist(p.id, from, to) },
    ) {
        IconButton(onClick = { exporter.launch("${p.name}.m3u8") }) { Icon(Icons.Rounded.IosShare, "Export as .m3u") }
        IconButton(onClick = { renaming = true }) { Icon(Icons.Rounded.Edit, "Rename") }
        IconButton(onClick = { deleting = true }) { Icon(Icons.Rounded.Delete, "Delete") }
    }
    if (renaming) NameDialog("Rename playlist", p.name) { n -> renaming = false; if (n != null) Library.renamePlaylist(p.id, n) }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text("Delete ${p.name}?") },
            text = { Text("The songs stay in your library.") },
            confirmButton = { TextButton(onClick = { deleting = false; Library.deletePlaylist(p.id); nav.pop() }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text("Cancel") } },
        )
    }
}

@Composable
fun RemotePlaylistScreen(id: String, name: String) {
    var entries by remember(id) { mutableStateOf<List<Pair<Track, String>>>(emptyList()) }
    var loading by remember(id) { mutableStateOf(true) }
    var error by remember(id) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(id) {
        try {
            if (Settings.offline) throw Exception("offline")
            val es = Server.api.playlistEntries(id)
            Library.remember(es.map { it.first })
            Library.cachePlaylist(id, es.map { it.first })
            // Blocked songs stay in the server's playlist, just not shown here.
            entries = es.filter { !com.andy.jellywave.Blocked.has(it.first) }
        } catch (e: Exception) {
            // Offline or unreachable: show the copy saved the last time this playlist was opened.
            val cached = Library.cachedPlaylist(id).filter { !com.andy.jellywave.Blocked.has(it) }.map { it to "" }
            entries = if (Settings.offline) cached.filter { Downloads.done.contains(it.first.id) } else cached
            if (cached.isEmpty() && !Settings.offline) error = e.message
        }
        loading = false
    }
    val tracks = entries.map { it.first }
    val pinned = id in Library.pinnedPlaylists
    val remove: (Int, Track) -> Unit = { i, _ ->
        val e = entries.getOrNull(i)
        if (e != null && e.second.isNotEmpty()) {
            scope.launch {
                try {
                    Server.api.removeFromPlaylist(id, listOf(e.second))
                    entries = entries - e
                    Library.refreshPlaylists()
                } catch (ex: Exception) {
                    Library.toast("Couldn't remove it: ${ex.message}")
                }
            }
        }
    }
    TrackListScreen(
        name, null, tracks, loading = loading,
        empty = error?.let { "Couldn't load this playlist: $it" } ?: if (Settings.offline) "None of this playlist is downloaded." else "This playlist is empty.",
        onRemove = if (Settings.offline) null else remove,
    ) {
        IconButton(onClick = { Library.togglePinned(id) }) {
            Icon(Icons.Rounded.PushPin, if (pinned) "Stop keeping downloaded" else "Keep downloaded", tint = if (pinned) JW.accent else JW.dim)
        }
    }
}

// ---------------- Search ----------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen() {
    val nav = LocalNav.current
    var q by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val all by remember { derivedStateOf { Library.visible() } }
    val index = rememberSearchIndex(all, active = true, hurry = true)
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(4.dp)) {
            IconButton(onClick = nav.pop) { Icon(Icons.Rounded.Close, "Close") }
            TextField(
                value = q,
                onValueChange = { q = it },
                placeholder = { Text("Songs, albums, artists") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = JW.surface2, unfocusedContainerColor = JW.surface2,
                    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                ),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.weight(1f).padding(end = 12.dp).focusRequester(focus),
            )
        }
        SearchResults(q, index, Modifier.fillMaxSize())
    }
}

/**
 * The search index for [all] once [active], built in the background (null until it's ready; instant when it's been
 * built before). In a [hurry] (someone's searching) it uses every core; otherwise one low-priority thread, so it
 * never slows anything else down.
 */
@Composable
fun rememberSearchIndex(all: List<Track>, active: Boolean, hurry: Boolean): SearchIndex? {
    val index by produceState<SearchIndex?>(null, all, active, hurry) {
        if (active) value = withContext(if (hurry) Dispatchers.Default else quietThread) { SearchIndex.of(all) }
    }
    return index
}

/** One background thread at the lowest priority, for work nobody is waiting on. */
private val quietThread by lazy {
    java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "jw-search-index").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }
    }.asCoroutineDispatcher()
}

/** Artists, albums and songs matching [query], looked up off the main thread so typing never waits. */
@Composable
fun SearchResults(query: String, index: SearchIndex?, modifier: Modifier) {
    val nav = LocalNav.current
    val res by produceState(SearchIndex.Results.NONE, query, index) {
        if (index != null) value = withContext(Dispatchers.Default) { index.find(query) }
    }
    val asked = query.trim().length >= 2
    LazyColumn(modifier) {
        if (asked && index == null) item { Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
        if (res.artists.isNotEmpty()) {
            item { SectionTitle("Artists") }
            items(res.artists, key = { "ar" + it.name }) { a ->
                ListRow(a.name, "${a.tracks.size} songs", art = a.tracks.firstNotNullOfOrNull { it.art }, round = true, onClick = { nav.push(Route.ArtistR(a.name)) })
            }
        }
        if (res.albums.isNotEmpty()) {
            item { SectionTitle("Albums") }
            items(res.albums, key = { "al" + it.key }) { a ->
                ListRow(a.title, a.artist, art = a.art, onClick = { nav.push(Route.AlbumR(a.key)) })
            }
        }
        if (res.songs.isNotEmpty()) {
            item { SectionTitle("Songs") }
            itemsIndexed(res.songs, key = { _, t -> "s" + t.key }) { i, t -> TrackRow(t, onClick = { PlayerUi.play(res.songs, i) }) }
        }
        if (asked && index != null && res.query == query && res.isEmpty) {
            item { EmptyState("No results", "Try a different search.") }
        }
    }
}

/**
 * Everything search looks through, worked out once per library: each song's title, artist and album as plain
 * words, and the albums and artists with theirs. Every word of a search has to be in there somewhere ("numb
 * linkin park" finds Numb by Linkin Park), ignoring case, accents and punctuation; songs whose title matches
 * come first.
 */
class SearchIndex private constructor(
    private val songs: List<Track>,
    private val hay: Array<String>,
    private val titles: Array<String>,
    private val albums: List<com.andy.jellywave.Album>,
    private val albumHay: Array<String>,
    private val artists: List<com.andy.jellywave.Artist>,
    private val artistHay: Array<String>,
) {
    class Results(val query: String, val songs: List<Track>, val albums: List<com.andy.jellywave.Album>, val artists: List<com.andy.jellywave.Artist>) {
        val isEmpty get() = songs.isEmpty() && albums.isEmpty() && artists.isEmpty()
        companion object { val NONE = Results("", emptyList(), emptyList(), emptyList()) }
    }

    fun find(query: String): Results {
        val words = searchWords(query)
        if (query.trim().length < 2 || words.isEmpty()) return Results(query, emptyList(), emptyList(), emptyList())
        val joined = words.joinToString(" ")
        val hits = ArrayList<Long>()
        for (i in songs.indices) {
            val h = hay[i]
            if (!words.all { h.contains(it) }) continue
            val t = titles[i]
            val rank = when {
                t == joined -> 0
                t.startsWith(joined) -> 1
                words.all { t.contains(it) } -> 2
                words.any { t.contains(it) } -> 3
                else -> 4
            }
            hits += rank.toLong() shl 32 or i.toLong() // by rank, then in library order
        }
        hits.sort()
        val found = hits.asSequence().take(200).map { songs[(it and 0xFFFFFFFFL).toInt()] }.toList()
        val al = albums.indices.asSequence().filter { i -> words.all { albumHay[i].contains(it) } }.take(30).map { albums[it] }.toList()
        val ar = artists.indices.asSequence().filter { i -> words.all { artistHay[i].contains(it) } }.take(20).map { artists[it] }.toList()
        return Results(query, found, al, ar)
    }

    companion object {
        @Volatile private var cache: Pair<Long, SearchIndex>? = null

        /** The index for [all]: slow the first time for a library (call it off the main thread), then instant. */
        fun of(all: List<Track>): SearchIndex {
            var print = all.size.toLong()
            for (t in all) print = print * 31 + t.key.hashCode()
            cache?.let { if (it.first == print) return it.second }
            val albums = Library.albums(all)
            val artists = Library.artists(all)
            val index = SearchIndex(
                all,
                Array(all.size) { val t = all[it]; searchNorm("${t.title} ${t.artist} ${t.albumArtist} ${t.album}") },
                Array(all.size) { searchNorm(all[it].title) },
                albums, Array(albums.size) { searchNorm("${albums[it].title} ${albums[it].artist}") },
                artists, Array(artists.size) { searchNorm(artists[it].name) },
            )
            cache = print to index
            return index
        }
    }
}

@Composable
fun QueueIcon() = Icon(Icons.AutoMirrored.Rounded.QueueMusic, null)

@Composable
fun PlaylistPlayIcon() = Icon(Icons.AutoMirrored.Rounded.PlaylistPlay, null)

@Composable
fun PlaylistAddIcon() = Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, null)

@Composable
fun LibraryIcon() = Icon(Icons.Rounded.LibraryMusic, null)

/** Search text: lowercase, accents and punctuation removed ("Beyoncé!" -> "beyonce"). */
fun searchNorm(s: String): String {
    // Most titles are plain ASCII: those skip taking the accents off. Then one pass: letters and digits kept
    // (lowercase), "&" as "and", anything else a single space.
    val src = if (s.all { it.code < 128 }) s
    else java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFKD).replace(MARKS, "")
    val out = StringBuilder(src.length + 4)
    var gap = true
    for (ch in src) {
        val c = ch.lowercaseChar()
        when {
            c in 'a'..'z' || c in '0'..'9' -> { out.append(c); gap = false }
            c == '&' -> { if (!gap) out.append(' '); out.append("and "); gap = true }
            !gap -> { out.append(' '); gap = true }
        }
    }
    if (out.isNotEmpty() && out[out.length - 1] == ' ') out.setLength(out.length - 1)
    return out.toString()
}

private val MARKS = Regex("\\p{M}+")

fun searchWords(q: String): List<String> = searchNorm(q).split(' ').filter { it.isNotBlank() }
