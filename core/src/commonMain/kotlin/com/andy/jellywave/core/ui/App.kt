package com.andy.jellywave.core.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.ImageLoader
import coil3.compose.setSingletonImageLoaderFactory
import coil3.disk.DiskCache
import coil3.network.ktor3.KtorNetworkFetcherFactory
import coil3.request.crossfade
import com.andy.jellywave.core.AppState
import com.andy.jellywave.core.AudioEngine
import com.andy.jellywave.core.Http
import com.andy.jellywave.core.JellyfinClient
import com.andy.jellywave.core.Platform
import kotlinx.coroutines.delay
import okio.Path.Companion.toPath

sealed interface Screen {
    data object Home : Screen
    data object Songs : Screen
    data object Albums : Screen
    data object Artists : Screen
    data object Playlists : Screen
    data object Search : Screen
    data object Settings : Screen
    data object Equalizer : Screen
    data object AddServer : Screen
    data class AlbumDetail(val key: String) : Screen
    data class ArtistDetail(val name: String) : Screen
    data class PlaylistDetail(val id: String, val name: String) : Screen
    data object Daylist : Screen
    data object Stats : Screen
    data object Import : Screen
    /** A playlist made from a typed sentence. */
    data class Prompt(val text: String) : Screen
    data object Radio : Screen
    data class SmartPlaylist(val id: String) : Screen
    /** Making (null) or changing a smart playlist. */
    data class SmartEdit(val id: String?) : Screen
    /** One of the For You mixes. */
    data class MixDetail(val id: String) : Screen
    data object Genres : Screen
    data class Genre(val name: String) : Screen
    /** "recent" or "most". */
    data class History(val kind: String) : Screen
}

/** A stack of screens, and whether the full-screen player is open. */
class Nav {
    val stack = mutableStateListOf<Screen>(Screen.Home)
    val current: Screen get() = stack.last()
    val canGoBack: Boolean get() = stack.size > 1
    var nowPlaying by mutableStateOf(false)

    fun go(s: Screen) {
        nowPlaying = false
        if (current != s) stack.add(s)
    }

    fun root(s: Screen) {
        nowPlaying = false
        stack.clear()
        stack.add(s)
    }

    /** Returns false when there was nothing to go back from. */
    fun back(): Boolean = when {
        nowPlaying -> { nowPlaying = false; true }
        stack.size > 1 -> { stack.removeAt(stack.size - 1); true }
        else -> false
    }
}

private data class Tab(val screen: Screen, val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab(Screen.Home, "Home", Icons.Rounded.Home),
    Tab(Screen.Songs, "Songs", JwIcons.MusicNote),
    Tab(Screen.Albums, "Albums", JwIcons.Album),
    Tab(Screen.Artists, "Artists", Icons.Rounded.Person),
    Tab(Screen.Playlists, "Playlists", JwIcons.QueueMusic),
    Tab(Screen.Search, "Search", Icons.Rounded.Search),
    Tab(Screen.Radio, "Radio", JwIcons.Radio),
    Tab(Screen.Settings, "Settings", Icons.Rounded.Settings),
)

/** The whole app, for every platform. Each platform passes its own [Platform] and audio player. */
@Composable
fun JellywaveApp(platform: Platform, engine: AudioEngine, onState: (AppState, Nav) -> Unit = { _, _ -> }) {
    val app = remember { AppState(platform, engine) }
    val nav = remember { Nav() }
    LaunchedEffect(Unit) { onState(app, nav) }
    // Remembers when songs are played, so the daylist learns what you like at each time of day.
    LaunchedEffect(app) { PlayHistory.follow(app) }
    setSingletonImageLoaderFactory { ctx ->
        ImageLoader.Builder(ctx)
            .components { add(KtorNetworkFetcherFactory(httpClient = { Http.client })) }
            .apply { if (platform.diskImageCache) diskCache { DiskCache.Builder().directory("${platform.dataDir}/images".toPath()).maxSizeBytes(300L * 1024 * 1024).build() } }
            .crossfade(true)
            .build()
    }
    LaunchedEffect(app.loaded) { if (app.loaded) app.player.restore() }
    // Opened from inside Jellyfin's own web page the first time: signed in as whoever is signed in there. If that
    // doesn't work, the usual sign-in screen shows.
    var hostSignIn by remember { mutableStateOf(platform.hostServer?.token != null && app.accounts.isEmpty()) }
    LaunchedEffect(Unit) {
        val host = platform.hostServer
        val token = host?.token
        if (hostSignIn && token != null) {
            runCatching { JellyfinClient.fromHostLogin(app.client, host.url, token) }.getOrNull()?.let {
                app.addAccount(it)
                app.finishSetup()
            }
            hostSignIn = false
        }
    }
    // The screen stays on while music plays and the app is open; paused, it times out as usual.
    val keepOn = app.keepScreenOn && app.player.playing
    LaunchedEffect(keepOn) { app.platform.keepScreenOn(keepOn) }

    val toHost: (() -> Unit)? = if (platform.hostServer != null) ({ platform.backToHost() }) else null
    androidx.compose.runtime.CompositionLocalProvider(LocalBackToHost provides toHost) {
        JellywaveTheme {
            Surface(Modifier.fillMaxSize(), color = JW.bg) {
                Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                    if (hostSignIn) Text("Signing in…", Modifier.align(Alignment.Center), color = JW.dim)
                    else if (!app.setupDone) SetupScreen(app, nav, firstRun = true) else MainLayout(app, nav)
                    Message(app, Modifier.align(Alignment.BottomCenter).padding(bottom = 96.dp))
                    AdventureDialog(app)
                    CreditsDialog(app)
                    AddToPlaylistDialog(app)
                }
            }
        }
    }
}

@Composable
private fun Message(app: AppState, modifier: Modifier) {
    val m = app.message ?: return
    LaunchedEffect(m) { delay(3500); if (app.message == m) app.message = null }
    Snackbar(modifier.padding(horizontal = 16.dp)) { Text(m) }
}

@Composable
private fun MainLayout(app: AppState, nav: Nav) {
    val holder = rememberSaveableStateHolder()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 720.dp
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.weight(1f)) {
                if (wide) {
                    val toHost = LocalBackToHost.current
                    NavigationRail(containerColor = JW.surface, modifier = Modifier.fillMaxHeight(), header = toHost?.let { { BackToJellyfin(it) } }) {
                        tabs.forEach { t ->
                            NavigationRailItem(
                                selected = nav.stack.first() == t.screen,
                                onClick = { nav.root(t.screen) },
                                icon = { Icon(t.icon, t.label) },
                                label = { Text(t.label, fontSize = 11.sp) },
                            )
                        }
                    }
                }
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    val s = nav.current
                    holder.SaveableStateProvider(s.toString() + nav.stack.size) { ScreenContent(app, nav, s, wide) }
                }
            }
            if (app.player.current != null) PlayerBar(app, nav, wide)
            if (!wide) {
                NavigationBar(containerColor = JW.surface) {
                    tabs.filter { it.screen != Screen.Artists && it.screen != Screen.Playlists }.forEach { t ->
                        NavigationBarItem(
                            selected = nav.stack.first() == t.screen,
                            onClick = { nav.root(t.screen) },
                            icon = { Icon(t.icon, t.label) },
                            label = { Text(t.label, fontSize = 11.sp) },
                        )
                    }
                }
            }
        }
        AnimatedVisibility(nav.nowPlaying, enter = slideInVertically { it }, exit = slideOutVertically { it }) {
            Box(Modifier.fillMaxSize().background(JW.bg)) { NowPlayingScreen(app, nav, wide) }
        }
    }
}

@Composable
private fun ScreenContent(app: AppState, nav: Nav, s: Screen, wide: Boolean) {
    when (s) {
        Screen.Home -> HomeScreen(app, nav, wide)
        Screen.Songs -> SongsScreen(app, nav)
        Screen.Albums -> AlbumsScreen(app, nav)
        Screen.Artists -> ArtistsScreen(app, nav)
        Screen.Playlists -> PlaylistsScreen(app, nav)
        Screen.Search -> SearchScreen(app, nav)
        Screen.Settings -> SettingsScreen(app, nav)
        Screen.Equalizer -> EqualizerScreen(app, nav)
        Screen.AddServer -> SetupScreen(app, nav, firstRun = false)
        is Screen.AlbumDetail -> AlbumScreen(app, nav, s.key)
        is Screen.ArtistDetail -> ArtistScreen(app, nav, s.name)
        is Screen.PlaylistDetail -> PlaylistScreen(app, nav, s.id, s.name)
        Screen.Daylist -> DaylistScreen(app, nav)
        Screen.Stats -> StatsScreen(app, nav)
        Screen.Import -> ImportScreen(app, nav)
        is Screen.Prompt -> PromptScreen(app, nav, s.text)
        Screen.Radio -> RadioScreen(app, nav)
        is Screen.SmartPlaylist -> SmartPlaylistScreen(app, nav, s.id)
        is Screen.SmartEdit -> SmartEditScreen(app, nav, s.id)
        is Screen.MixDetail -> MixScreen(app, nav, s.id)
        Screen.Genres -> GenresScreen(app, nav)
        is Screen.Genre -> GenreScreen(app, nav, s.name)
        is Screen.History -> HistoryScreen(app, nav, s.kind)
    }
}
