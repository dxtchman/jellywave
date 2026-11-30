package com.andy.jellywave.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.andy.jellywave.Album
import com.andy.jellywave.ArtLookup
import com.andy.jellywave.DiscordShare
import com.andy.jellywave.Downloads
import com.andy.jellywave.Server
import com.andy.jellywave.Library
import com.andy.jellywave.Mixes
import com.andy.jellywave.PlayerUi
import com.andy.jellywave.Settings
import com.andy.jellywave.Source
import com.andy.jellywave.Track
import com.andy.jellywave.formatTime
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch

sealed interface Route {
    data object Home : Route
    data class AlbumR(val key: String) : Route
    data class ArtistR(val name: String) : Route
    data class FolderR(val path: String) : Route
    data class GenreR(val name: String) : Route
    data class UserPlaylistR(val id: String) : Route
    data class RemotePlaylistR(val id: String, val name: String) : Route
    /** favorites, recent, played, most, downloaded */
    data class SmartR(val kind: String) : Route
    data class SmartPlaylistR(val id: String) : Route
    /** Making (null) or changing a smart playlist. */
    data class SmartEditR(val id: String?) : Route
    data object Search : Route
    data object SettingsR : Route
    /** One topic inside Settings (account, playback, dj, …). */
    data class SettingsPageR(val page: String) : Route
    data object TasteR : Route
    data object EqR : Route
    data object AutoEqR : Route
    /** Room tuning for speakers (measured with the phone's microphone). */
    data object RoomTuneR : Route
    data class MixR(val id: String) : Route
    /** A playlist made from a typed sentence. */
    data class PromptR(val text: String) : Route
    data object VoiceR : Route
    data object DevicesR : Route
    data object StatsR : Route
    /** The DJ Deck: two decks and a mixer. */
    data object DjR : Route
    /** Importing listening history, liked songs and playlists from other apps. */
    data object ImportR : Route
    data class PodcastR(val feed: String) : Route
    data object PodcastSearchR : Route
}

class Nav(val push: (Route) -> Unit, val pop: () -> Unit, val openPlayer: () -> Unit)

val LocalNav = staticCompositionLocalOf<Nav> { error("Nav not provided") }

object UiState {
    val scope = MainScope()
    var addToPlaylist by mutableStateOf<List<Track>?>(null)
    /** The song waiting for "Block this song?" to be answered (the box is open while it isn't null). */
    var blocking by mutableStateOf<Track?>(null)
    var editTags by mutableStateOf<Track?>(null)
    var requestPermission: () -> Unit = {}
    /** Set when the notification or a widget opened the app: "player" or "menu" (the playing song's options). */
    var pendingOpen by mutableStateOf<String?>(null)

    // Multi-select
    var selected by mutableStateOf(listOf<Track>())
        private set
    var selectedKeys by mutableStateOf(setOf<String>())
        private set
    var selectionPlaylist by mutableStateOf<String?>(null)
        private set

    fun toggle(t: Track, playlistId: String?) {
        if (t.key in selectedKeys) {
            selected = selected.filter { it.key != t.key }
            selectedKeys = selectedKeys - t.key
        } else {
            if (selected.isEmpty()) selectionPlaylist = playlistId
            else if (selectionPlaylist != playlistId) selectionPlaylist = null
            selected = selected + t
            selectedKeys = selectedKeys + t.key
        }
        if (selected.isEmpty()) selectionPlaylist = null
    }

    fun clearSelection() {
        selected = emptyList()
        selectedKeys = emptySet()
        selectionPlaylist = null
    }
}

/** Cover art. Pass [track] so a missing cover can be looked up online. */
@Composable
fun Art(art: String?, modifier: Modifier = Modifier, corner: Dp = 8.dp, size: Int = 300, track: Track? = null) {
    var failed by remember(art) { mutableStateOf(false) }
    // A cover that doesn't load is asked for once more, straight from the server (a bad copy kept on the phone
    // made it show the empty cover everywhere it was used, for good), before giving up on it.
    var retried by remember(art, size) { mutableStateOf(false) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val found = track?.let { ArtLookup.urls[it.albumKey] }?.takeIf { it.isNotEmpty() }
    if (track != null && art == null) LaunchedEffect(track.albumKey) { ArtLookup.request(track) }
    Box(
        modifier.clip(RoundedCornerShape(corner)).background(JW.surface2),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Rounded.MusicNote, null, tint = JW.text.copy(alpha = 0.25f), modifier = Modifier.fillMaxSize(0.42f))
        val model: Any? = if ((failed || art == null) && found != null) found else if (art != null && !failed) Library.artModel(art, size) else null
        if (model != null) {
            AsyncImage(
                model = if (!retried || model === found) model else coil.request.ImageRequest.Builder(ctx).data(model)
                    .diskCachePolicy(coil.request.CachePolicy.WRITE_ONLY).memoryCachePolicy(coil.request.CachePolicy.WRITE_ONLY).build(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                onError = { e ->
                    android.util.Log.w("JW-Art", "cover didn't load (retried=$retried): $model", e.result.throwable)
                    if (model !== found) {
                        if (!retried) retried = true
                        else { failed = true; track?.let { ArtLookup.request(it) } }
                    }
                },
            )
        }
    }
}

/** The server's own logo: Jellyfin, Emby or Plex. */
@Composable
fun ServerLogo(kind: com.andy.jellywave.ServerKind, modifier: Modifier = Modifier) {
    androidx.compose.foundation.Image(
        androidx.compose.ui.res.painterResource(
            when (kind) {
                com.andy.jellywave.ServerKind.JELLYFIN -> com.andy.jellywave.R.drawable.ic_logo_jellyfin
                com.andy.jellywave.ServerKind.EMBY -> com.andy.jellywave.R.drawable.ic_logo_emby
                com.andy.jellywave.ServerKind.PLEX -> com.andy.jellywave.R.drawable.ic_logo_plex
                com.andy.jellywave.ServerKind.SUBSONIC -> com.andy.jellywave.R.drawable.ic_logo_subsonic
            },
        ),
        contentDescription = kind.label,
        modifier = modifier,
    )
}

@Composable
fun TopBar(title: String, subtitle: String? = null, actions: @Composable () -> Unit = {}) {
    val nav = LocalNav.current
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = nav.pop) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, fontSize = 13.sp, color = JW.dim, maxLines = 1)
        }
        actions()
    }
}

@Composable
fun SourceBadge(t: Track) {
    if (t.source != Source.JELLYFIN || !Settings.showSourceBadges) return
    val p = Downloads.progress[t.id]
    when {
        p != null -> CircularProgressIndicator(progress = { p }, modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
        Downloads.done.contains(t.id) -> Icon(Icons.Rounded.DownloadDone, "Downloaded", tint = JW.accent, modifier = Modifier.size(15.dp))
        else -> Icon(Icons.Rounded.Cloud, Server.label, tint = JW.faint, modifier = Modifier.size(15.dp))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TrackRow(
    t: Track,
    onClick: () -> Unit,
    number: Int? = null,
    showArt: Boolean = true,
    playlistId: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    swipe: Boolean = true,
    onRemove: (() -> Unit)? = null,
) {
    val playing = PlayerUi.currentKey == t.key
    var menu by remember { mutableStateOf(false) }
    val selecting = UiState.selected.isNotEmpty()
    val isSelected = t.key in UiState.selectedKeys
    val haptic = LocalHapticFeedback.current
    SwipeActions(t, enabled = swipe && !selecting) {
    Row(
        Modifier.fillMaxWidth()
            .background(if (isSelected) JW.accent.copy(alpha = 0.16f) else Color.Transparent)
            .combinedClickable(
                onClick = { if (selecting) UiState.toggle(t, playlistId) else onClick() },
                onLongClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); UiState.toggle(t, playlistId) },
            )
            .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selecting) {
            Icon(
                if (isSelected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                null,
                tint = if (isSelected) JW.accent else JW.faint,
                modifier = Modifier.padding(end = 12.dp),
            )
        }
        if (showArt) {
            Art(t.art, Modifier.size(48.dp), corner = 6.dp, size = 150, track = t)
            Spacer(Modifier.width(12.dp))
        } else if (number != null) {
            Text(
                if (number > 0) number.toString() else "–",
                color = if (playing) JW.accent else JW.dim,
                fontSize = 14.sp,
                modifier = Modifier.width(32.dp),
            )
        }
        Column(Modifier.weight(1f)) {
            Text(
                t.title,
                color = if (playing) JW.accent else JW.text,
                fontWeight = if (playing) FontWeight.Bold else FontWeight.Medium,
                fontSize = 15.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                SourceBadge(t)
                if (t.source == Source.JELLYFIN && Settings.showSourceBadges) Spacer(Modifier.width(5.dp))
                Text(
                    if (showArt) "${t.artist} • ${t.album}" else "${t.artist} • ${formatTime(t.durationMs)}",
                    color = JW.dim,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (Library.isFavorite(t)) Icon(Icons.Rounded.Favorite, null, tint = JW.accent, modifier = Modifier.size(14.dp))
        if (trailing != null) trailing()
        if (!selecting) {
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "More", tint = JW.dim) }
                TrackMenu(listOf(t), menu, { menu = false }, playlistId = playlistId, onRemove = onRemove)
            }
        }
    }
    }
}

@Composable
private fun MenuItem(text: String, icon: ImageVector, onClick: () -> Unit) {
    DropdownMenuItem(text = { Text(text) }, leadingIcon = { Icon(icon, null) }, onClick = onClick)
}

/** The ⋮ menu for one or more songs. */
@Composable
fun TrackMenu(tracks: List<Track>, expanded: Boolean, onDismiss: () -> Unit, playlistId: String? = null, showGoTo: Boolean = true, onRemove: (() -> Unit)? = null) {
    val nav = LocalNav.current
    val t = tracks.firstOrNull() ?: return
    val single = tracks.size == 1
    val jfTracks = tracks.filter { Server.owns(it) }
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        MenuItem("Play next", Icons.Rounded.SkipNext) { onDismiss(); PlayerUi.playNext(tracks) }
        MenuItem("Add to queue", Icons.AutoMirrored.Rounded.QueueMusic) { onDismiss(); PlayerUi.addToQueue(tracks) }
        MenuItem("Add to playlist…", Icons.AutoMirrored.Rounded.PlaylistAdd) { onDismiss(); UiState.addToPlaylist = tracks }
        MenuItem("Send to DJ Deck", com.andy.jellywave.dj.DjDeckIcon) {
            onDismiss()
            tracks.forEach { com.andy.jellywave.dj.DjBrowser.add(it) }
            com.andy.jellywave.Library.toast(if (tracks.size == 1) "On the DJ Deck's list" else "${tracks.size} songs on the DJ Deck's list")
        }
        if (single) {
            val fav = Library.isFavorite(t)
            MenuItem(if (fav) "Remove from favorites" else "Add to favorites", if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder) {
                onDismiss(); Library.toggleFavorite(t)
            }
            if (showGoTo) {
                MenuItem("Go to album", Icons.Rounded.Album) { onDismiss(); nav.push(Route.AlbumR(t.albumKey)) }
                MenuItem("Go to artist", Icons.Rounded.Person) { onDismiss(); nav.push(Route.ArtistR(t.artistOrAlbumArtist)) }
            }
            MenuItem("Song radio", Icons.Rounded.Radio) {
                onDismiss()
                val mix = Mixes.radio(t)
                if (mix.size < 4) Library.toast("Not enough similar songs yet") else PlayerUi.play(mix)
            }
            if (Server.owns(t) && Server.signedIn && !Settings.offline) {
                MenuItem("Instant mix", Icons.Rounded.AutoAwesome) { onDismiss(); instantMix(t.id) }
            }
            if (com.andy.jellywave.Sound.has(t)) {
                MenuItem("Sonic radio", Icons.Rounded.GraphicEq) { onDismiss(); SonicUi.radio(t) }
                MenuItem("Sonic Adventure…", Icons.Rounded.Route) { onDismiss(); SonicUi.adventureFrom = t }
            }
            MenuItem("Credits", Icons.Rounded.Info) { onDismiss(); SonicUi.creditsFor = t }
            // "Don't play this" is the thumbs down in the player; letting a song back in stays here too.
            if (com.andy.jellywave.YourTaste.isDisliked(t)) {
                MenuItem("Play this again", Icons.Rounded.CheckCircle) { onDismiss(); com.andy.jellywave.YourTaste.allow(t); com.andy.jellywave.Library.toast("It can come up again") }
            }
            MenuItem("Block…", Icons.Rounded.Block) { onDismiss(); UiState.blocking = t }
            if (t.source == Source.LOCAL) {
                MenuItem("Edit tags", Icons.Rounded.Edit) { onDismiss(); UiState.editTags = t }
            }
            if (Settings.discordWebhook.isNotBlank()) {
                MenuItem("Share to Discord", Icons.Rounded.Share) { onDismiss(); DiscordShare.post(t, manual = true) }
            }
        }
        if (jfTracks.isNotEmpty()) {
            val allDone = jfTracks.all { Downloads.done.contains(it.id) }
            if (allDone) {
                MenuItem("Remove download", Icons.Rounded.Delete) { onDismiss(); Downloads.delete(jfTracks.map { it.id }) }
            } else if (Server.signedIn && !Settings.offline) {
                MenuItem("Download", Icons.Rounded.Download) { onDismiss(); Downloads.enqueue(jfTracks) }
            }
        }
        if (playlistId != null && single) {
            MenuItem("Remove from playlist", Icons.Rounded.RemoveCircleOutline) { onDismiss(); Library.removeFromPlaylist(playlistId, t.key) }
        }
        if (onRemove != null && single) {
            MenuItem("Remove from playlist", Icons.Rounded.RemoveCircleOutline) { onDismiss(); onRemove() }
        }
    }
}

fun instantMix(itemId: String) {
    UiState.scope.launch {
        try {
            val ts = Server.api.instantMix(itemId)
            if (ts.isEmpty()) return@launch Library.toast("${Server.label} had no mix for this")
            Library.remember(ts)
            PlayerUi.play(ts)
        } catch (e: Exception) {
            Library.toast("Instant mix failed: ${e.message}")
        }
    }
}

@Composable
fun PlayShuffleRow(tracks: List<Track>, extra: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Button(onClick = { PlayerUi.play(tracks) }, enabled = tracks.isNotEmpty()) {
            Icon(Icons.Rounded.PlayArrow, null); Spacer(Modifier.width(6.dp)); Text("Play")
        }
        OutlinedButton(onClick = { PlayerUi.play(tracks, shuffled = true) }, enabled = tracks.isNotEmpty()) {
            Icon(Icons.Rounded.Shuffle, null); Spacer(Modifier.width(6.dp)); Text("Shuffle")
        }
        Spacer(Modifier.weight(1f))
        extra()
    }
}

/** Download button for a set of Jellyfin songs (album, playlist...). */
@Composable
fun DownloadAllButton(tracks: List<Track>) {
    val jf = tracks.filter { Server.owns(it) }
    if (jf.isEmpty()) return
    val done = jf.count { Downloads.done.contains(it.id) }
    val busy = jf.any { Downloads.progress.containsKey(it.id) }
    IconButton(onClick = {
        if (done == jf.size) Downloads.delete(jf.map { it.id })
        else if (Server.signedIn && !Settings.offline) Downloads.enqueue(jf)
    }) {
        when {
            busy -> CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
            done == jf.size -> Icon(Icons.Rounded.DownloadDone, "Remove downloads", tint = JW.accent)
            else -> Icon(Icons.Rounded.Download, "Download all")
        }
    }
}

@Composable
fun AlbumCard(a: Album, onClick: () -> Unit) {
    Column(Modifier.clickable(onClick = onClick).padding(8.dp)) {
        Art(a.art, Modifier.fillMaxWidth().aspectRatio(1f), corner = 10.dp, track = a.tracks.firstOrNull())
        Spacer(Modifier.size(6.dp))
        Text(a.title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(a.artist, color = JW.dim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * A song as a tile, like an album: its cover, the title (in the accent colour while it plays) and the artist, with
 * its ⋮ menu beside them. Tap to play, long-press to select (as in the lists), right-click for the menu on a
 * computer. [small]: the phone's three-across size.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SongCard(t: Track, small: Boolean, onClick: () -> Unit) {
    val playing = PlayerUi.currentKey == t.key
    var menu by remember { mutableStateOf(false) }
    val selecting = UiState.selected.isNotEmpty()
    val isSelected = t.key in UiState.selectedKeys
    val haptic = LocalHapticFeedback.current
    Column(
        Modifier.clip(RoundedCornerShape(12.dp))
            .background(if (isSelected) JW.accent.copy(alpha = 0.16f) else Color.Transparent)
            .combinedClickable(
                onClick = { if (selecting) UiState.toggle(t, null) else onClick() },
                onLongClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); UiState.toggle(t, null) },
            )
            .onRightClick { if (!selecting) menu = true }
            .padding(start = if (small) 5.dp else 8.dp, end = if (small) 5.dp else 8.dp, top = if (small) 5.dp else 8.dp, bottom = 2.dp),
    ) {
        Box {
            Art(t.art, Modifier.fillMaxWidth().aspectRatio(1f), corner = 10.dp, track = t)
            if (selecting) {
                Icon(
                    if (isSelected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                    null,
                    tint = if (isSelected) JW.accent else Color.White,
                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).size(22.dp),
                )
            }
        }
        Row(Modifier.padding(top = if (small) 4.dp else 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    t.title,
                    color = if (playing) JW.accent else JW.text,
                    fontWeight = if (playing) FontWeight.Bold else FontWeight.SemiBold,
                    fontSize = if (small) 13.sp else 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (Library.isFavorite(t)) {
                        Icon(Icons.Rounded.Favorite, null, tint = JW.accent, modifier = Modifier.size(11.dp))
                        Spacer(Modifier.width(3.dp))
                    }
                    Text(t.artist, color = JW.dim, fontSize = if (small) 11.sp else 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (!selecting) {
                Box {
                    Icon(
                        Icons.Rounded.MoreVert, "More", tint = JW.dim,
                        modifier = Modifier.clip(CircleShape).clickable { menu = true }.padding(if (small) 2.dp else 4.dp).size(18.dp),
                    )
                    TrackMenu(listOf(t), menu, { menu = false })
                }
            }
        }
    }
}

/** An artist as a tile: their photo (or one of their covers) in a circle, the name and how much of them you have. */
@Composable
fun ArtistCard(name: String, picture: String?, cover: Track?, subtitle: String, small: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(if (small) 5.dp else 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Art(picture ?: cover?.art, Modifier.fillMaxWidth().aspectRatio(1f), corner = 2000.dp, track = if (picture == null) cover else null)
        Spacer(Modifier.size(if (small) 5.dp else 8.dp))
        Text(
            name, fontWeight = FontWeight.SemiBold, fontSize = if (small) 13.sp else 14.sp, maxLines = 1,
            overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        Text(
            subtitle, color = JW.dim, fontSize = if (small) 11.sp else 12.sp, maxLines = 1,
            overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = modifier.padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 6.dp))
}

@Composable
fun ListRow(title: String, subtitle: String?, art: String? = null, icon: ImageVector? = null, round: Boolean = false, onClick: () -> Unit, trailing: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            Box(Modifier.size(52.dp).clip(if (round) CircleShape else RoundedCornerShape(8.dp)).background(JW.surface2), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = JW.accent)
            }
        } else {
            Art(art, Modifier.size(52.dp), corner = if (round) 26.dp else 8.dp, size = 150)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, color = JW.dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        trailing()
    }
}

/** "Block this song?": says what blocking does and where to undo it, and blocks only when you say so. */
@Composable
fun BlockDialog() {
    val t = UiState.blocking ?: return
    androidx.compose.material3.AlertDialog(
        onDismissRequest = { UiState.blocking = null },
        icon = { Icon(Icons.Rounded.Block, null) },
        title = { Text("Block this song?") },
        text = {
            Text(
                "\"${t.title}\" by ${t.artist} will be hidden everywhere in Sonicwave: albums, artists, search, playlists, mixes, " +
                    "radio and the DJ. It stays on your server and in other apps.\n\n" +
                    "You can unblock it any time in Settings → Library → Blocked songs.",
            )
        },
        confirmButton = { TextButton(onClick = { UiState.blocking = null; com.andy.jellywave.Blocked.block(t) }) { Text("Block", color = Color(0xFFFF6B6B)) } },
        dismissButton = { TextButton(onClick = { UiState.blocking = null }) { Text("Cancel") } },
    )
}

@Composable
fun AddToPlaylistDialog() {
    val tracks = UiState.addToPlaylist ?: return
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = { UiState.addToPlaylist = null },
        title = { Text(if (tracks.size == 1) "Add \"${tracks[0].title}\" to…" else "Add ${tracks.size} songs to…") },
        text = {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("New playlist") }, singleLine = true, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = {
                        Library.createPlaylist(name, tracks.map { it.key })
                        Library.toast("Created ${name.ifBlank { "New playlist" }}")
                        UiState.addToPlaylist = null
                    }, colors = ButtonDefaults.buttonColors()) { Text("Create") }
                }
                if (Library.userPlaylists.isNotEmpty()) {
                    HorizontalDivider(Modifier.padding(vertical = 10.dp))
                    LazyColumn(Modifier.heightIn(max = 190.dp)) {
                        items(Library.userPlaylists, key = { it.id }) { p ->
                            Text(
                                "${p.name}  ·  ${p.keys.size}",
                                fontSize = 16.sp,
                                modifier = Modifier.fillMaxWidth().clickable {
                                    Library.addToPlaylist(p.id, tracks.map { it.key })
                                    Library.toast("Added to ${p.name}")
                                    UiState.addToPlaylist = null
                                }.padding(vertical = 12.dp),
                            )
                        }
                    }
                }
                val jfIds = tracks.filter { Server.owns(it) }.map { it.id }
                if (jfIds.isNotEmpty() && Server.signedIn && !Settings.offline) {
                    HorizontalDivider(Modifier.padding(vertical = 10.dp))
                    Text("On your ${Server.label} server", color = JW.dim, fontSize = 12.sp)
                    TextButton(onClick = {
                        val n = name.ifBlank { "New playlist" }
                        UiState.addToPlaylist = null
                        UiState.scope.launch {
                            try {
                                Server.api.createPlaylist(n, jfIds)
                                Library.toast("Created $n on ${Server.label}")
                                Library.refreshPlaylists()
                            } catch (e: Exception) {
                                Library.toast("Couldn't create the playlist: ${e.message}")
                            }
                        }
                    }) { Text("Create \"${name.ifBlank { "New playlist" }}\" on ${Server.label}") }
                    LazyColumn(Modifier.heightIn(max = 160.dp)) {
                        items(Library.remotePlaylists, key = { "jf" + it.id }) { p ->
                            Text(
                                "${p.name}  ·  ${p.count}",
                                fontSize = 16.sp,
                                modifier = Modifier.fillMaxWidth().clickable {
                                    UiState.addToPlaylist = null
                                    UiState.scope.launch {
                                        try {
                                            Server.api.addToPlaylist(p.id, jfIds)
                                            Library.toast("Added to ${p.name} on ${Server.label}")
                                            Library.refreshPlaylists()
                                        } catch (e: Exception) {
                                            Library.toast("Couldn't add to ${p.name}: ${e.message}")
                                        }
                                    }
                                }.padding(vertical = 12.dp),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = { UiState.addToPlaylist = null }) { Text("Cancel") } },
    )
}

@Composable
fun EmptyState(title: String, body: String, action: (@Composable () -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.Rounded.MusicNote, null, tint = JW.faint, modifier = Modifier.size(48.dp))
        Spacer(Modifier.size(12.dp))
        Text(title, fontWeight = FontWeight.Bold, fontSize = 17.sp)
        Spacer(Modifier.size(6.dp))
        Text(body, color = JW.dim, fontSize = 14.sp)
        if (action != null) {
            Spacer(Modifier.size(16.dp))
            action()
        }
    }
}
