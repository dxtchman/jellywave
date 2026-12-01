package com.andy.jellywave.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.SubcomposeAsyncImage
import com.andy.jellywave.core.AppState
import com.andy.jellywave.core.Track
import com.andy.jellywave.core.formatTime
import kotlinx.coroutines.launch

/** Cover art from the server, with a note icon while it loads or when there's none. */
@Composable
fun Cover(app: AppState, art: String?, size: Dp, modifier: Modifier = Modifier, corner: Dp = 6.dp, px: Int = 300) {
    val url = remember(art, app.active) { app.imageUrl(art, px) }
    val shape = RoundedCornerShape(corner)
    Box(modifier.size(size).clip(shape).background(JW.surface2), contentAlignment = Alignment.Center) {
        if (url == null) {
            Icon(JwIcons.MusicNote, null, tint = JW.faint, modifier = Modifier.size(size / 2.5f))
        } else {
            SubcomposeAsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                error = { Icon(JwIcons.MusicNote, null, tint = JW.faint, modifier = Modifier.size(size / 2.5f)) },
            )
        }
    }
}

@Composable
fun TopBar(title: String, nav: Nav, actions: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        val toHost = LocalBackToHost.current
        if (nav.canGoBack) IconButton(onClick = { nav.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
        else if (toHost != null) BackToJellyfin(toHost)
        else Spacer(Modifier.width(12.dp))
        Text(title, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        actions()
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = modifier.padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 8.dp))
}

@Composable
fun EmptyState(title: String, body: String, action: (@Composable () -> Unit)? = null) {
    Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        Text(body, color = JW.dim, fontSize = 14.sp)
        if (action != null) { Spacer(Modifier.height(16.dp)); action() }
    }
}

@Composable
fun PlayShuffleRow(app: AppState, tracks: List<Track>, extra: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Button(onClick = { app.player.play(tracks) }, enabled = tracks.isNotEmpty()) {
            Icon(Icons.Rounded.PlayArrow, null); Spacer(Modifier.width(6.dp)); Text("Play")
        }
        OutlinedButton(onClick = { app.player.play(tracks, shuffled = true) }, enabled = tracks.isNotEmpty()) {
            Icon(JwIcons.Shuffle, null); Spacer(Modifier.width(6.dp)); Text("Shuffle")
        }
        extra()
    }
}

/** One song in a list: tap plays [list] from it. */
@Composable
fun SongRow(app: AppState, nav: Nav, t: Track, list: List<Track>, index: Int, showArt: Boolean = true, number: Int? = null) {
    val current = app.player.current?.key == t.key
    var menu by remember { mutableStateOf(false) }
    SwipeSong(app, t) {
    Row(
        Modifier.fillMaxWidth().clickable { app.player.play(list, index) }.padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (number != null) {
            Text(if (number > 0) number.toString() else "", color = if (current) JW.accent else JW.dim, fontSize = 14.sp, modifier = Modifier.width(28.dp))
        } else if (showArt) {
            Cover(app, rememberArt(app, t), 44.dp, px = 120)
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (current) JW.accent else JW.text, fontSize = 15.sp)
            Text(
                if (number != null) t.artist else "${t.artist} • ${t.album}",
                maxLines = 1, overflow = TextOverflow.Ellipsis, color = JW.dim, fontSize = 13.sp,
            )
        }
        Text(formatTime(t.durationMs), color = JW.faint, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 8.dp))
        IconButton(onClick = { app.toggleFavorite(t) }) {
            val fav = app.isFavorite(t)
            Icon(if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, if (fav) "Unfavorite" else "Favorite", tint = if (fav) JW.accent else JW.faint)
        }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "More", tint = JW.dim) }
            SongMenu(app, nav, t, menu) { menu = false }
        }
    }
    }
}

@Composable
fun SongMenu(app: AppState, nav: Nav, t: Track, open: Boolean, onDismiss: () -> Unit) {
    DropdownMenu(expanded = open, onDismissRequest = onDismiss) {
        MenuItem("Play next", JwIcons.QueueMusic) { onDismiss(); app.player.playNext(t) }
        MenuItem("Add to queue", JwIcons.PlaylistAdd) { onDismiss(); app.player.addToQueue(t) }
        MenuItem("Add to a playlist…", JwIcons.AddCircleOutline) { onDismiss(); PlaylistPicker.tracks = listOf(t) }
        MenuItem("Instant mix", JwIcons.AutoAwesome) { onDismiss(); instantMix(app, t.id) }
        MenuItem("Go to album", JwIcons.Album) { onDismiss(); nav.go(Screen.AlbumDetail(t.albumKey)) }
        MenuItem("Go to artist", Icons.Rounded.Person) { onDismiss(); nav.go(Screen.ArtistDetail(t.artistOrAlbumArtist)) }
        if (app.sound.has(t)) {
            MenuItem("Sonic radio", JwIcons.Waves) { onDismiss(); sonicRadio(app, t) }
            MenuItem("Sonic Adventure…", JwIcons.Route) { onDismiss(); SonicUi.adventureFrom = t }
        }
        MenuItem("Credits", JwIcons.Info) { onDismiss(); SonicUi.creditsFor = t }
        if (app.isDisliked(t)) MenuItem("Play this again", JwIcons.ThumbDown) { onDismiss(); app.toggleDislike(t) }
        else MenuItem("Don't play this", JwIcons.ThumbDownOutline) { onDismiss(); app.toggleDislike(t) }
    }
}

@Composable
fun MenuItem(text: String, icon: ImageVector, onClick: () -> Unit) {
    DropdownMenuItem(text = { Text(text) }, leadingIcon = { Icon(icon, null) }, onClick = onClick)
}

fun instantMix(app: AppState, id: String) {
    val s = app.server ?: return
    app.scope.launch {
        runCatching { s.instantMix(id, app.tracks) }
            .onSuccess { if (it.isEmpty()) app.toast("No mix for this one") else app.player.play(it) }
            .onFailure { app.toast("Instant mix failed: ${it.message}") }
    }
}

/** Opened from inside Jellyfin: going back there (see [Platform.backToHost]), or null. */
val LocalBackToHost = androidx.compose.runtime.staticCompositionLocalOf<(() -> Unit)?> { null }

/** "‹ Jellyfin", top left when opened from inside Jellyfin. */
@Composable
fun BackToJellyfin(onClick: () -> Unit, modifier: Modifier = Modifier) {
    androidx.compose.material3.TextButton(onClick = onClick, modifier = modifier, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp)) {
        Icon(Icons.AutoMirrored.Rounded.ArrowBack, null, tint = JW.dim, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(4.dp))
        Text("Jellyfin", color = JW.dim, fontSize = 14.sp, maxLines = 1)
    }
}
