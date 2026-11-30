package com.andy.jellywave.core.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.andy.jellywave.core.Album
import com.andy.jellywave.core.AppState
import com.andy.jellywave.core.RemotePlaylist
import com.andy.jellywave.core.Track
import com.andy.jellywave.core.albumsOf
import com.andy.jellywave.core.artistsOf
import com.andy.jellywave.core.norm
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Albums and artists are worked out off the main thread whenever the library changes. */
@Composable
private fun rememberAlbums(app: AppState): List<Album>? {
    val tracks = app.tracks
    return produceState<List<Album>?>(null, tracks) { value = withContext(Dispatchers.Default) { albumsOf(tracks) } }.value
}

@Composable
private fun NoServer(app: AppState, nav: Nav) {
    if (app.active == null) {
        EmptyState("No server yet", "Sign in to your Jellyfin, Emby or Plex server to see your music.") {
            Button(onClick = { nav.go(Screen.AddServer) }) { Text("Add a server") }
        }
    } else if (app.syncing) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator()
            Spacer(Modifier.height(12.dp))
            Text("Loading your library…", color = JW.dim)
        }
    } else {
        EmptyState("No songs", app.syncError?.let { "Couldn't load the library: $it" } ?: "This server has no music yet.") {
            Button(onClick = { app.sync() }) { Text("Try again") }
        }
    }
}

@Composable
fun HomeScreen(app: AppState, nav: Nav, wide: Boolean) {
    val albums = rememberAlbums(app)
    if (app.tracks.isEmpty()) {
        Column { TopBar("Sonicwave", nav); NoServer(app, nav) }
        return
    }
    HomeLayout.load(app)
    var arranging by remember { mutableStateOf(false) }
    val recent = remember(albums) { albums?.sortedByDescending { a -> a.tracks.maxOf { it.addedAt } }?.take(20).orEmpty() }
    val favs = remember(app.tracks, app.favorites) { app.tracks.filter { it.id in app.favorites } }
    val forYou = rememberForYou(app)
    val cardW = if (wide) 170.dp else 140.dp
    // Hold a section's title to arrange Home.
    val title: @Composable (String) -> Unit = { text -> HoldTitle(text) { arranging = true } }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            TopBar("Sonicwave", nav) {
                IconButton(onClick = { nav.go(Screen.Stats) }) { Icon(JwIcons.BarChart, "Your stats and Wrapped") }
                if (app.syncing) CircularProgressIndicator(Modifier.padding(12.dp).width(20.dp), strokeWidth = 2.dp)
                else IconButton(onClick = { app.sync() }) { Icon(Icons.Rounded.Refresh, "Sync") }
            }
        }
        item {
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = { app.player.play(app.allowed(app.tracks), shuffled = true) }) {
                    Icon(JwIcons.Shuffle, null); Spacer(Modifier.width(6.dp)); Text("Shuffle all")
                }
                if (favs.isNotEmpty()) Button(onClick = { app.player.play(favs, shuffled = true) }) { Text("Favorites") }
            }
        }
        item { Spacer(Modifier.height(8.dp)); BrowseChips(nav) }
        for (section in HomeLayout.visible()) when (section) {
            "daylist" -> item(key = "daylist") { DaylistCard(app, nav) }
            "prompt" -> item(key = "prompt") { PromptCard(nav) }
            "added" -> if (recent.isNotEmpty()) {
                item(key = "added_t") { title("Recently added") }
                item(key = "added") {
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        items(recent, key = { it.key }) { a -> AlbumCard(app, a, Modifier.width(cardW)) { nav.go(Screen.AlbumDetail(a.key)) } }
                    }
                }
            }
            "playlists" -> if (app.playlists.isNotEmpty()) {
                item(key = "playlists_t") { title("Playlists") }
                item(key = "playlists") {
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        items(app.playlists, key = { it.id }) { p -> PlaylistCard(app, p, Modifier.width(140.dp)) { nav.go(Screen.PlaylistDetail(p.id, p.name)) } }
                    }
                }
            }
            "favorites" -> if (favs.isNotEmpty()) {
                item(key = "favorites_t") { title("Favorites") }
                itemsIndexed(favs.take(50), key = { _, t -> "f" + t.key }) { i, t -> SongRow(app, nav, t, favs, i) }
            }
            else -> forYou?.let { forYouSection(app, nav, wide, it, section, title) }
        }
        item {
            TextButton(onClick = { arranging = true }, modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp)) { Text("Arrange Home") }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
    if (arranging) CustomizeHomeDialog(app) { arranging = false }
}

/** A section title that opens "Arrange Home" when held. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun HoldTitle(text: String, onHold: () -> Unit) {
    SectionTitle(text, Modifier.combinedClickable(onClick = {}, onLongClick = onHold))
}

@Composable
fun AlbumCard(app: AppState, a: Album, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(modifier.clickable(onClick = onClick)) {
        BoxSquare { Cover(app, a.art ?: rememberArt(app, a.tracks.first()), it, corner = 10.dp, px = 400) }
        Spacer(Modifier.height(6.dp))
        Text(a.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        Text(a.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp, color = JW.dim)
    }
}

@Composable
fun PlaylistCard(app: AppState, p: RemotePlaylist, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(modifier.clickable(onClick = onClick)) {
        BoxSquare { Cover(app, p.art, it, corner = 10.dp, px = 400) }
        Spacer(Modifier.height(6.dp))
        Text(p.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        Text("${p.count} songs", fontSize = 12.sp, color = JW.dim)
    }
}

/** A square as wide as its parent, with its side length handed to [content]. */
@Composable
fun BoxSquare(content: @Composable (androidx.compose.ui.unit.Dp) -> Unit) {
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(1f)) { content(maxWidth) }
}

@Composable
fun SongsScreen(app: AppState, nav: Nav) {
    var filter by rememberSaveable { mutableStateOf("") }
    val sorted = remember(app.tracks) { app.tracks.sortedBy { it.title.lowercase() } }
    val shown = remember(sorted, filter) { if (filter.isBlank()) sorted else norm(filter).let { f -> sorted.filter { norm(it.title + it.artist + it.album).contains(f) } } }
    if (app.tracks.isEmpty()) { Column { TopBar("Songs", nav); NoServer(app, nav) }; return }
    LazyColumn(Modifier.fillMaxSize()) {
        item { TopBar("Songs", nav) }
        item {
            OutlinedTextField(filter, { filter = it }, placeholder = { Text("Filter ${sorted.size} songs") }, singleLine = true,
                leadingIcon = { Icon(Icons.Rounded.Search, null) }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
        }
        item { PlayShuffleRow(app, shown) }
        itemsIndexed(shown, key = { _, t -> t.key }) { i, t -> SongRow(app, nav, t, shown, i) }
    }
}

@Composable
fun AlbumsScreen(app: AppState, nav: Nav) {
    val albums = rememberAlbums(app)
    if (app.tracks.isEmpty()) { Column { TopBar("Albums", nav); NoServer(app, nav) }; return }
    LazyVerticalGrid(GridCells.Adaptive(150.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }) { TopBar("Albums", nav) }
        if (albums == null) item(span = { GridItemSpan(maxLineSpan) }) { CircularProgressIndicator(Modifier.padding(24.dp)) }
        else items(albums, key = { it.key }) { a -> AlbumCard(app, a) { nav.go(Screen.AlbumDetail(a.key)) } }
    }
}

@Composable
fun ArtistsScreen(app: AppState, nav: Nav) {
    val tracks = app.tracks
    val artists = produceState(emptyList<com.andy.jellywave.core.Artist>(), tracks) { value = withContext(Dispatchers.Default) { artistsOf(tracks) } }.value
    if (tracks.isEmpty()) { Column { TopBar("Artists", nav); NoServer(app, nav) }; return }
    LazyColumn(Modifier.fillMaxSize()) {
        item { TopBar("Artists", nav) }
        items(artists, key = { it.name }) { a ->
            Row(Modifier.fillMaxWidth().clickable { nav.go(Screen.ArtistDetail(a.name)) }.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Cover(app, a.art, 48.dp, corner = 24.dp, px = 120)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(a.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 15.sp)
                    Text("${a.albumCount} albums • ${a.tracks.size} songs", color = JW.dim, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
fun PlaylistsScreen(app: AppState, nav: Nav) {
    LazyVerticalGrid(GridCells.Adaptive(150.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }) { TopBar("Playlists", nav) }
        item(span = { GridItemSpan(maxLineSpan) }) { SmartPlaylistList(app, nav) }
        if (app.playlists.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
            Text(if (app.active == null) "Sign in to a server to see its playlists." else "No playlists on this server yet.", color = JW.dim, modifier = Modifier.padding(16.dp))
        }
        items(app.playlists, key = { it.id }) { p -> PlaylistCard(app, p) { nav.go(Screen.PlaylistDetail(p.id, p.name)) } }
    }
}

@Composable
fun AlbumScreen(app: AppState, nav: Nav, key: String) {
    val tracks = remember(app.tracks, key) {
        app.tracks.filter { it.albumKey == key }.sortedWith(compareBy({ it.discNo }, { it.trackNo }, { it.title.lowercase() }))
    }
    val first = tracks.firstOrNull()
    LazyColumn(Modifier.fillMaxSize()) {
        item { TopBar(first?.album ?: "Album", nav) }
        item {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Cover(app, tracks.firstNotNullOfOrNull { it.art } ?: tracks.firstOrNull()?.let { rememberArt(app, it) }, 160.dp, corner = 12.dp, px = 500)
                Spacer(Modifier.width(16.dp))
                Column {
                    Text(first?.album.orEmpty(), fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Text(first?.artistOrAlbumArtist.orEmpty(), color = JW.accent, fontSize = 15.sp, modifier = Modifier.clickable { first?.let { nav.go(Screen.ArtistDetail(it.artistOrAlbumArtist)) } })
                    val year = tracks.maxOfOrNull { it.year } ?: 0
                    Text(listOfNotNull(year.takeIf { it > 0 }?.toString(), "${tracks.size} songs").joinToString(" • "), color = JW.dim, fontSize = 13.sp)
                }
            }
        }
        item { PlayShuffleRow(app, tracks) }
        itemsIndexed(tracks, key = { _, t -> t.key }) { i, t -> SongRow(app, nav, t, tracks, i, number = t.trackNo) }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
fun ArtistScreen(app: AppState, nav: Nav, name: String) {
    val tracks = remember(app.tracks, name) { app.tracks.filter { it.artistOrAlbumArtist.trim() == name || it.artist.split(", ").contains(name) } }
    val albums = remember(tracks) { albumsOf(tracks).sortedByDescending { it.year } }
    val top = remember(tracks) { tracks.sortedBy { it.title.lowercase() } }
    LazyColumn(Modifier.fillMaxSize()) {
        item { TopBar(name, nav) }
        item { PlayShuffleRow(app, top) }
        item { ArtistBio(app, name) }
        if (albums.isNotEmpty()) {
            item { SectionTitle("Albums") }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(albums, key = { it.key }) { a -> AlbumCard(app, a, Modifier.width(140.dp)) { nav.go(Screen.AlbumDetail(a.key)) } }
                }
            }
        }
        item { SectionTitle("Songs") }
        itemsIndexed(top, key = { _, t -> t.key }) { i, t -> SongRow(app, nav, t, top, i) }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
fun PlaylistScreen(app: AppState, nav: Nav, id: String, name: String) {
    var tracks by remember { mutableStateOf<List<Track>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(id) {
        runCatching { app.playlistTracks(app.playlists.first { it.id == id }) }.onSuccess { tracks = it }.onFailure { error = it.message }
    }
    LazyColumn(Modifier.fillMaxSize()) {
        item { TopBar(name, nav) }
        val list = tracks
        when {
            error != null -> item { Text("Couldn't load this playlist: $error", color = JW.error, modifier = Modifier.padding(16.dp)) }
            list == null -> item { CircularProgressIndicator(Modifier.padding(24.dp)) }
            else -> {
                item { PlayShuffleRow(app, list) }
                itemsIndexed(list, key = { i, t -> "$i" + t.key }) { i, t -> SongRow(app, nav, t, list, i) }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
fun SearchScreen(app: AppState, nav: Nav) {
    var q by rememberSaveable { mutableStateOf("") }
    val tracks = app.tracks
    val results = produceState(Triple(emptyList<Track>(), emptyList<Album>(), emptyList<String>()), q, tracks) {
        val f = norm(q)
        value = if (f.length < 2) Triple(emptyList(), emptyList(), emptyList()) else withContext(Dispatchers.Default) {
            val songs = tracks.filter { norm(it.title).contains(f) }.take(50)
            val albums = albumsOf(tracks.filter { norm(it.album).contains(f) }).take(20)
            val artists = tracks.map { it.artistOrAlbumArtist }.distinct().filter { norm(it).contains(f) }.take(20)
            Triple(songs, albums, artists)
        }
    }.value
    LazyColumn(Modifier.fillMaxSize()) {
        item { TopBar("Search", nav) }
        item {
            OutlinedTextField(q, { q = it }, placeholder = { Text("Songs, albums, artists") }, singleLine = true,
                leadingIcon = { Icon(Icons.Rounded.Search, null) }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
        }
        val (songs, albums, artists) = results
        if (artists.isNotEmpty()) {
            item { SectionTitle("Artists") }
            items(artists, key = { "a$it" }) { a ->
                Text(a, fontSize = 15.sp, modifier = Modifier.fillMaxWidth().clickable { nav.go(Screen.ArtistDetail(a)) }.padding(horizontal = 16.dp, vertical = 10.dp))
            }
        }
        if (albums.isNotEmpty()) {
            item { SectionTitle("Albums") }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(albums, key = { it.key }) { a -> AlbumCard(app, a, Modifier.width(140.dp)) { nav.go(Screen.AlbumDetail(a.key)) } }
                }
            }
        }
        if (songs.isNotEmpty()) {
            item { SectionTitle("Songs") }
            itemsIndexed(songs, key = { _, t -> "s" + t.key }) { i, t -> SongRow(app, nav, t, songs, i) }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}
