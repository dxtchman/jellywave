package com.andy.jellywave

import kotlinx.coroutines.launch

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.andy.jellywave.ui.AddToPlaylistDialog
import com.andy.jellywave.ui.AlbumScreen
import com.andy.jellywave.ui.ArtistScreen
import com.andy.jellywave.ui.EqScreen
import com.andy.jellywave.ui.FolderScreen
import com.andy.jellywave.ui.GenreScreen
import com.andy.jellywave.ui.HomeScreen
import com.andy.jellywave.ui.JW
import com.andy.jellywave.ui.JellywaveTheme
import com.andy.jellywave.ui.LocalNav
import com.andy.jellywave.ui.MiniPlayer
import com.andy.jellywave.ui.MixScreen
import com.andy.jellywave.ui.Nav
import com.andy.jellywave.ui.NowPlayingScreen
import com.andy.jellywave.ui.RemotePlaylistScreen
import com.andy.jellywave.ui.Route
import com.andy.jellywave.ui.SearchScreen
import com.andy.jellywave.ui.SelectionBar
import com.andy.jellywave.ui.SettingsScreen
import com.andy.jellywave.ui.SmartScreen
import com.andy.jellywave.ui.UiState
import com.andy.jellywave.ui.UserPlaylistScreen
import com.andy.jellywave.ui.VoiceScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Library.init(this)
        opened(intent)
        setContent {
            JellywaveTheme {
                Surface(color = JW.bg) { App() }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // The DJ starts instantly: wake the PC's voice and have a session ready while you look around.
        PcVoice.warm()
        com.andy.jellywave.ui.UiState.scope.launch {
            kotlinx.coroutines.delay(4_000)
            YourTaste.rebuild()
            Dj.prepare()
            Dj.prepareFallbacks()
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Files.autoBackup() }
            Updater.check(this@MainActivity, manual = false)
        }
        PlayerUi.connect(this)
    }

    override fun onStop() {
        super.onStop()
        PlayerUi.release()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        opened(intent)
    }

    /** The notification and widgets open the player ("player") or the playing song's options ("menu"). */
    private fun opened(i: Intent?) {
        i?.getStringExtra(OPEN)?.let { UiState.pendingOpen = it }
        i?.removeExtra(OPEN)
    }

    companion object {
        const val OPEN = "jw_open"
    }
}

object BuildConfigInfo {
    fun version(ctx: Context): String = try {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: ""
    } catch (e: Exception) {
        ""
    }
}

@Composable
fun App() {
    // The screen stays on while music plays and the app is in front (like YouTube); paused, it times out as usual.
    val view = androidx.compose.ui.platform.LocalView.current
    val keepOn = Settings.keepScreenOn && PlayerUi.isPlaying
    androidx.compose.runtime.DisposableEffect(keepOn) {
        view.keepScreenOn = keepOn
        onDispose { view.keepScreenOn = false }
    }
    var stack by remember { mutableStateOf(listOf<Route>(Route.Home)) }
    var playerOpen by rememberSaveable { mutableStateOf(false) }
    // Status bar and navigation bar icons: light on the dark app and player, dark in light mode.
    val activity = androidx.compose.ui.platform.LocalContext.current as? androidx.activity.ComponentActivity
    val darkBars = !Settings.lightMode || playerOpen
    LaunchedEffect(darkBars) {
        val t = android.graphics.Color.TRANSPARENT
        val style = if (darkBars) androidx.activity.SystemBarStyle.dark(t) else androidx.activity.SystemBarStyle.light(t, t)
        activity?.enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
    }
    val holder = rememberSaveableStateHolder()

    val perms = remember {
        if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.READ_MEDIA_AUDIO, Manifest.permission.POST_NOTIFICATIONS)
        else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        Library.scanLocal()
    }
    LaunchedEffect(Unit) {
        UiState.requestPermission = { launcher.launch(perms) }
        com.andy.jellywave.ui.Setup.checkFirstRun()
        if (!Library.hasAudioPermission()) launcher.launch(perms) else Library.scanLocal()
        if (Server.signedIn && System.currentTimeMillis() - Library.lastSync > 30 * 60_000L && !Settings.offline) Library.sync()
        // No songs saved for the server (cleared, or never finished): get them now rather than show an empty app.
        else Library.whenLoaded { if (Server.signedIn && !Settings.offline && Library.remote.isEmpty()) Library.sync() else TasteProfile.check() }
    }

    LaunchedEffect(UiState.pendingOpen) { if (UiState.pendingOpen != null) playerOpen = true }

    val nav = remember {
        Nav(
            push = { r ->
                playerOpen = false
                UiState.clearSelection()
                if (stack.lastOrNull() != r) stack = stack + r
            },
            pop = {
                when {
                    UiState.selected.isNotEmpty() -> UiState.clearSelection()
                    playerOpen -> playerOpen = false
                    stack.size > 1 -> {
                        holder.removeState(stack.last().toString())
                        stack = stack.dropLast(1)
                    }
                    // A page opened on its own (the DJ Deck from the sidebar): back goes Home.
                    stack.last() != Route.Home -> stack = listOf(Route.Home)
                }
            },
            openPlayer = { playerOpen = true },
        )
    }
    BackHandler(enabled = playerOpen || stack.size > 1 || stack.last() != Route.Home || UiState.selected.isNotEmpty()) { nav.pop() }

    CompositionLocalProvider(LocalNav provides nav) {
        Box(Modifier.fillMaxSize().background(JW.bg)) {
            Column(Modifier.fillMaxSize().imePadding()) {
                Box(Modifier.weight(1f).statusBarsPadding()) {
                    val route = stack.last()
                    holder.SaveableStateProvider(route.toString()) {
                        when (route) {
                            Route.Home -> HomeScreen()
                            is Route.AlbumR -> AlbumScreen(route.key)
                            is Route.ArtistR -> ArtistScreen(route.name)
                            is Route.FolderR -> FolderScreen(route.path)
                            is Route.GenreR -> GenreScreen(route.name)
                            is Route.UserPlaylistR -> UserPlaylistScreen(route.id)
                            is Route.RemotePlaylistR -> RemotePlaylistScreen(route.id, route.name)
                            is Route.SmartR -> SmartScreen(route.kind)
                            is Route.SmartPlaylistR -> com.andy.jellywave.ui.SmartPlaylistScreen(route.id)
                            is Route.SmartEditR -> com.andy.jellywave.ui.SmartEditScreen(route.id)
                            Route.Search -> SearchScreen()
                            Route.SettingsR -> SettingsScreen()
                            is Route.SettingsPageR -> com.andy.jellywave.ui.SettingsPage(route.page)
                            Route.TasteR -> com.andy.jellywave.ui.TasteScreen()
                            Route.EqR -> EqScreen()
                            Route.AutoEqR -> com.andy.jellywave.ui.AutoEqScreen()
                            Route.RoomTuneR -> com.andy.jellywave.ui.RoomTuneScreen()
                            is Route.MixR -> MixScreen(route.id)
                            is Route.PromptR -> com.andy.jellywave.ui.PromptScreen(route.text)
                            Route.VoiceR -> VoiceScreen()
                            Route.DevicesR -> com.andy.jellywave.ui.DevicesScreen()
                            Route.StatsR -> com.andy.jellywave.ui.StatsScreen()
                            Route.DjR -> com.andy.jellywave.dj.DjDeckScreen()
                            Route.ImportR -> com.andy.jellywave.ui.ImportScreen()
                            is Route.PodcastR -> com.andy.jellywave.ui.PodcastScreen(route.feed)
                            Route.PodcastSearchR -> com.andy.jellywave.ui.PodcastSearchScreen()
                        }
                    }
                }
                SelectionBar()
                // The DJ Deck has its own transport and mixer: no mini player over its crossfader.
                if (stack.last() != Route.DjR) MiniPlayer(onOpen = { playerOpen = true })
                Spacer(Modifier.navigationBarsPadding())
            }
            AnimatedVisibility(
                visible = playerOpen,
                enter = slideInVertically { it },
                exit = slideOutVertically { it },
            ) {
                // The full-screen player is always dark (its glow and colors are made for it), even in light mode.
                com.andy.jellywave.ui.JellywaveTheme(dark = true) { NowPlayingScreen(onClose = { playerOpen = false }) }
            }
            AddToPlaylistDialog()
            com.andy.jellywave.ui.BlockDialog()
            com.andy.jellywave.ui.AdventureDialog()
            com.andy.jellywave.ui.CreditsDialog()
            com.andy.jellywave.ui.TagEditorDialog()
            com.andy.jellywave.ui.TastePicker()
            com.andy.jellywave.ui.ServerSetup()
            com.andy.jellywave.ui.UpdatePrompt()
        }
    }
}
