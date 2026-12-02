package com.andy.jellywave.ui

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.ui.input.pointer.isSecondaryPressed

import androidx.compose.foundation.layout.heightIn

import androidx.compose.foundation.border

import androidx.compose.ui.draw.shadow

import androidx.compose.foundation.gestures.detectHorizontalDragGestures

import androidx.compose.foundation.gestures.detectTapGestures

import androidx.compose.foundation.interaction.collectIsHoveredAsState

import androidx.compose.foundation.hoverable
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AllInclusive
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material.icons.rounded.ThumbDownOffAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import com.andy.jellywave.AiKaraoke
import com.andy.jellywave.DesktopPlayback
import com.andy.jellywave.Dj
import com.andy.jellywave.Eq
import com.andy.jellywave.Files
import com.andy.jellywave.Library
import com.andy.jellywave.OutputRoute
import com.andy.jellywave.PcVoice
import com.andy.jellywave.PlayerUi
import com.andy.jellywave.Server
import com.andy.jellywave.ServerAccount
import com.andy.jellywave.ServerKind
import com.andy.jellywave.Servers
import com.andy.jellywave.Settings
import com.andy.jellywave.TasteProfile
import com.andy.jellywave.YourTaste
import com.andy.jellywave.core.AudioEngine
import com.andy.jellywave.formatTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.swing.SwingUtilities

/**
 * Waits for the next animation slot. Every moving part of the player (the disc, the waveform's ripple, the
 * visualizer, the lyrics) wakes on the same clock-aligned slots, so they share one redraw instead of each causing
 * its own: on a window drawn without the GPU that is the difference between ~30 and ~100 full redraws a second.
 * Slots are 33 ms (40 ms when drawing without the GPU); longer waits are rounded to a slot boundary.
 */
suspend fun frameSlot(ms: Long = 33) {
    val slot = if (DesktopUi.software) 40L else 33L
    val now = System.currentTimeMillis()
    val target = ((now + maxOf(ms, slot)) / slot) * slot
    delay((target - now).coerceAtLeast(1))
}

/** The smallest a library tile (album, song, artist) gets: album-sized in a wide window, three across when narrow. */
@Composable
fun libraryCell(): androidx.compose.ui.unit.Dp = if (LocalWide.current) 150.dp else 108.dp

/** Right-click (a computer's way of "hold"), alongside a long press, which still works. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
fun Modifier.onRightClick(action: () -> Unit): Modifier =
    onPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Press) { e -> if (e.buttons.isSecondaryPressed) action() }

/**
 * The player's options (radio, sleep timer, speed, Automix) on a computer: a card in the middle of the window over a
 * dimmed page, instead of the phone's bottom sheet. Click outside it or press Escape to close.
 */
@Composable
internal fun DesktopPopup(onDismiss: () -> Unit, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    BackHandler { onDismiss() }
    val outside = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)).clickable(interactionSource = outside, indication = null, onClick = onDismiss),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.widthIn(max = 480.dp).fillMaxWidth(0.9f).heightIn(max = 680.dp)
                .shadow(24.dp, RoundedCornerShape(22.dp))
                .clip(RoundedCornerShape(22.dp)).background(JW.surface)
                .border(1.dp, JW.text.copy(alpha = 0.08f), RoundedCornerShape(22.dp))
                .clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) {}
                .padding(top = 16.dp, bottom = 10.dp),
        ) { content() }
    }
}

/** True in a wide desktop window (sidebar and player bar): pages leave out what the sidebar already has. */
val LocalWide = androidx.compose.runtime.staticCompositionLocalOf { false }

/** The desktop window's own bits: its message bar. */
object DesktopUi {
    var message by mutableStateOf<String?>(null)
    /** True when the window draws without the GPU (some Linux setups): animations run at a lower rate. */
    @Volatile var software = false
    private var shownAt = 0L

    fun show(m: String) {
        message = m
        shownAt = System.currentTimeMillis()
    }
}

/**
 * Starts the app on the desktop, the way the phone's Application and MainActivity do: settings, the library,
 * the player and the DJ's background preparation. Call once, before the window opens.
 */
fun startDesktop(dataDir: String, engine: AudioEngine, openUrl: (String) -> Unit) {
    Toast.shower = { m -> SwingUtilities.invokeLater { DesktopUi.show(m) } }
    Context.opener = { i ->
        val link = i.data?.toString()
        if (link != null && (link.startsWith("http") || link.startsWith("mailto:"))) openUrl(link)
    }
    val dir = File(dataDir).apply { mkdirs() }
    val ctx = Context(dir, File(dir, "cache").apply { mkdirs() })
    migrateOldDesktopSignIns(ctx)
    Library.init(ctx)
    DesktopPlayback.start(engine)
    // The player's state exists before anything watches it (Sing watches the song from a snapshot).
    PlayerUi.connect(ctx)
    AiKaraoke.start()
    OutputRoute.start()
    // The DJ starts instantly: wake the PC's voice and have a session ready while you look around.
    PcVoice.warm()
    UiState.scope.launch {
        delay(4_000)
        // New or changed music files in the folders picked on this computer (only those are read again).
        Library.scanLocal()
        YourTaste.rebuild()
        Dj.prepare()
        Dj.prepareFallbacks()
        withContext(Dispatchers.IO) { Files.autoBackup() }
        com.andy.jellywave.Updater.check(ctx, manual = false)
    }
}

/**
 * The older desktop app kept its sign-ins in Java preferences: they come over once, so nobody has to sign in
 * again after updating.
 */
private fun migrateOldDesktopSignIns(ctx: Context) {
    val prefs = ctx.getSharedPreferences("jellywave", Context.MODE_PRIVATE)
    if (prefs.contains("servers")) return
    val old = runCatching { java.util.prefs.Preferences.userRoot().node("com/andy/jellywave").get("servers", null) }.getOrNull() ?: return
    runCatching {
        val arr = org.json.JSONArray(old)
        val out = org.json.JSONArray()
        var first: String? = null
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val a = ServerAccount(
                o.optString("id").ifEmpty { Servers.newId() }, ServerKind.of(o.optString("kind")), o.optString("url"), o.optString("userId"),
                o.optString("userName"), o.optString("token"), o.optString("serverName"), o.optString("ns"), o.optString("machineId"), o.optString("alt"),
            )
            out.put(a.toJson())
            if (first == null) first = a.id
        }
        if (out.length() == 0) return
        prefs.edit().putString("servers", out.toString()).putBoolean("setup_done", true).commit()
        val active = runCatching { java.util.prefs.Preferences.userRoot().node("com/andy/jellywave").get("active", null) }.getOrNull()
        val pick = (0 until out.length()).map { out.getJSONObject(it) }.firstOrNull { it.optString("id") == active } ?: out.getJSONObject(0)
        prefs.edit()
            .putString("server_account", pick.optString("id")).putString("server", pick.optString("url")).putString("token", pick.optString("token"))
            .putString("user_id", pick.optString("uid")).putString("user_name", pick.optString("user")).putString("server_name", pick.optString("name"))
            .putString("server_kind", pick.optString("kind")).putString("server_ns", pick.optString("ns")).putString("plex_machine", pick.optString("machine"))
            .commit()
    }
}

/** Everything inside the window: pictures loaded from the servers (cached on disk), the theme, the app. */
@Composable
fun DesktopWindowContent(dataDir: String) {
    coil3.compose.setSingletonImageLoaderFactory { ctx ->
        coil3.ImageLoader.Builder(ctx)
            .components { add(coil3.network.ktor3.KtorNetworkFetcherFactory(httpClient = { com.andy.jellywave.core.Http.client })) }
            .memoryCache { coil3.memory.MemoryCache.Builder().maxSizePercent(ctx, 0.2).build() }
            // On disk on a computer; a browser keeps covers in its own cache (it has no files for this one).
            .apply { if (!com.andy.jellywave.WebHost.isWeb) diskCache { coil3.disk.DiskCache.Builder().directory(okio.Path.Companion.run { "$dataDir/images".toPath() }).maxSizeBytes(400L * 1024 * 1024).build() } }
            .build()
    }
    // Dark unless Settings → Look picks light (the full-screen player stays dark either way), like the phone.
    JellywaveTheme(dark = !Settings.lightMode) {
        androidx.compose.material3.Surface(color = JW.bg) { DesktopApp() }
    }
}

/** Pages that read best as a column rather than stretched across a wide window. */
private fun narrowRoute(r: Route): Boolean = when (r) {
    Route.SettingsR, is Route.SettingsPageR, Route.EqR, Route.AutoEqR, Route.RoomTuneR, Route.TasteR, Route.VoiceR, Route.DevicesR,
    Route.ImportR, Route.StatsR, Route.PodcastSearchR -> true
    else -> false
}

/** The whole app: the phone's layout in a narrow window; a sidebar, the page and a full player bar in a wide one. */
@Composable
fun DesktopApp(onNav: (Nav) -> Unit = {}) {
    var stack by remember { mutableStateOf(listOf<Route>(Route.Home)) }
    var playerOpen by remember { mutableStateOf(false) }
    val holder = rememberSaveableStateHolder()

    LaunchedEffect(Unit) {
        Setup.checkFirstRun()
        // The web version keeps its saved library for longer: each visit (and each new version) would otherwise
        // download the whole library again. The sync button still syncs any time.
        val every = if (com.andy.jellywave.WebHost.isWeb) 6 * 3_600_000L else 30 * 60_000L
        if (Server.signedIn && System.currentTimeMillis() - Library.lastSync > every && !Settings.offline) Library.sync()
        // No songs saved for the server (cleared, or never finished): get them now rather than show an empty app.
        else Library.whenLoaded { if (Server.signedIn && !Settings.offline && Library.remote.isEmpty()) Library.sync() else TasteProfile.check() }
    }
    LaunchedEffect(UiState.pendingOpen) { if (UiState.pendingOpen != null) playerOpen = true }
    // The web version keeps a picture of the main screen for its next start (WebHost.atHome).
    if (com.andy.jellywave.WebHost.isWeb) {
        val atHome by remember {
            derivedStateOf {
                !playerOpen && stack.size == 1 && stack.last() == Route.Home && !Setup.open && !TasteProfile.asking && UiState.selected.isEmpty()
            }
        }
        LaunchedEffect(atHome) { com.andy.jellywave.WebHost.atHome = atHome }
    }
    // The web version: the screen stays on while music plays (Settings → Look → Keep the screen on), like the phone.
    val keepOn = Settings.keepScreenOn && PlayerUi.isPlaying
    LaunchedEffect(keepOn) { com.andy.jellywave.WebHost.keepScreenOn?.invoke(keepOn) }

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
    LaunchedEffect(nav) { onNav(nav) }
    BackHandler(enabled = playerOpen || stack.size > 1 || stack.last() != Route.Home || UiState.selected.isNotEmpty()) { nav.pop() }

    CompositionLocalProvider(LocalNav provides nav) {
        BoxWithConstraints(Modifier.fillMaxSize().background(JW.bg)) {
            val wide = maxWidth >= 880.dp
            CompositionLocalProvider(LocalWide provides wide) {
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.weight(1f)) {
                    // The DJ Deck uses the whole window (it has its own back button).
                    if (wide && stack.last() != Route.DjR) Sidebar(stack.firstOrNull() ?: Route.Home, stack.last()) { r, tab ->
                        playerOpen = false
                        UiState.clearSelection()
                        if (tab != null) Settings.homeTab = tab
                        stack = listOf(r)
                    }
                    Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.TopCenter) {
                        val route = stack.last()
                        val cap: Dp? = if (wide && narrowRoute(route)) 820.dp else null
                        Box(if (cap != null) Modifier.fillMaxHeight().widthIn(max = cap).fillMaxWidth() else Modifier.fillMaxSize()) {
                            holder.SaveableStateProvider(route.toString()) { RouteContent(route) }
                        }
                    }
                }
                SelectionBar()
                // The DJ Deck has its own transport and mixer: no player bar under it.
                if (stack.last() != Route.DjR) {
                    if (wide) DesktopPlayerBar(playerOpen, onOpen = { playerOpen = true }) else MiniPlayer(onOpen = { playerOpen = true })
                }
            }
            AnimatedVisibility(visible = playerOpen, enter = slideInVertically { it }, exit = slideOutVertically { it }) {
                JellywaveTheme(dark = true) { NowPlayingScreen(onClose = { playerOpen = false }) }
            }
            DesktopNp.barSheet?.let { which ->
                DesktopPopup({ DesktopNp.barSheet = null }) {
                    when (which) {
                        "radio" -> RadioSheet { DesktopNp.barSheet = null }
                    }
                }
            }
            AddToPlaylistDialog()
            BlockDialog()
            AdventureDialog()
            CreditsDialog()
            TagEditorDialog()
            TastePicker()
            ServerSetup()
            UpdatePrompt()
            DesktopMessage(Modifier.align(Alignment.BottomCenter).padding(bottom = if (wide) 108.dp else 88.dp))
            DebugControl.Hook(nav) { playerOpen = it }
            }
        }
    }
}

@Composable
private fun RouteContent(route: Route) {
    when (route) {
        Route.Home -> HomeScreen()
        is Route.AlbumR -> AlbumScreen(route.key)
        is Route.ArtistR -> ArtistScreen(route.name)
        is Route.FolderR -> FolderScreen(route.path)
        is Route.GenreR -> GenreScreen(route.name)
        is Route.UserPlaylistR -> UserPlaylistScreen(route.id)
        is Route.RemotePlaylistR -> RemotePlaylistScreen(route.id, route.name)
        is Route.SmartR -> SmartScreen(route.kind)
        is Route.SmartPlaylistR -> SmartPlaylistScreen(route.id)
        is Route.SmartEditR -> SmartEditScreen(route.id)
        Route.Search -> SearchScreen()
        Route.SettingsR -> SettingsScreen()
        is Route.SettingsPageR -> SettingsPage(route.page)
        Route.TasteR -> TasteScreen()
        Route.EqR -> EqScreen()
        Route.AutoEqR -> AutoEqScreen()
        Route.RoomTuneR -> RoomTuneScreen()
        is Route.MixR -> MixScreen(route.id)
        is Route.PromptR -> PromptScreen(route.text)
        Route.VoiceR -> VoiceScreen()
        Route.DevicesR -> DevicesScreen()
        Route.StatsR -> StatsScreen()
        Route.DjR -> com.andy.jellywave.dj.DjDeckScreen()
        Route.ImportR -> ImportScreen()
        is Route.PodcastR -> PodcastScreen(route.feed)
        Route.PodcastSearchR -> PodcastSearchScreen()
    }
}

@Composable
private fun DesktopMessage(modifier: Modifier) {
    val m = DesktopUi.message
    LaunchedEffect(m) { if (m != null) { delay(5000); if (DesktopUi.message == m) DesktopUi.message = null } }
    // Kept on screen while it fades out.
    var shown by remember { mutableStateOf(m) }
    if (m != null) shown = m
    androidx.compose.animation.AnimatedVisibility(
        m != null, modifier,
        enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.slideInVertically { it / 2 },
        exit = androidx.compose.animation.fadeOut(),
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp).widthIn(min = 420.dp, max = 820.dp)
                .shadow(16.dp, RoundedCornerShape(16.dp))
                .clip(RoundedCornerShape(16.dp)).background(JW.surface2)
                .border(1.dp, JW.accent.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                .clickable { DesktopUi.message = null }
                .padding(horizontal = 26.dp, vertical = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(JW.accent))
            Spacer(Modifier.width(16.dp))
            Text(shown.orEmpty(), color = JW.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, lineHeight = 24.sp)
        }
    }
}

// ------------------------------------------------------------------ sidebar (wide windows)

private class SideItem(val label: String, val icon: ImageVector, val route: Route, val tab: Int? = null)

private val sideTop = listOf(
    SideItem("Home", Icons.Rounded.Home, Route.Home, 0),
    SideItem("Search", Icons.Rounded.Search, Route.Search),
    SideItem("DJ Deck", com.andy.jellywave.dj.DjDeckIcon, Route.DjR),
)
private val sideLibrary = listOf(
    SideItem("Songs", Icons.Rounded.MusicNote, Route.Home, 1),
    SideItem("Albums", Icons.Rounded.Album, Route.Home, 2),
    SideItem("Artists", Icons.Rounded.Person, Route.Home, 3),
    SideItem("Playlists", Icons.AutoMirrored.Rounded.PlaylistPlay, Route.Home, 4),
    SideItem("Genres", Icons.Rounded.GridView, Route.Home, 7),
    SideItem("Radio", Icons.Rounded.Radio, Route.Home, 8),
)
private val sideMore = listOf(
    SideItem("Stats", Icons.Rounded.BarChart, Route.StatsR),
    SideItem("Import", Icons.Rounded.FileDownload, Route.ImportR),
    SideItem("Settings", Icons.Rounded.Settings, Route.SettingsR),
)

@Composable
private fun Sidebar(root: Route, current: Route, go: (Route, Int?) -> Unit) {
    Column(
        Modifier.width(232.dp).fillMaxHeight().background(JW.surface).verticalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 14.dp),
    ) {
        // Sonicwave Web opened from Jellyfin: the way back, at the very top.
        BackToJellyfin(Modifier.padding(bottom = 4.dp))
        Row(Modifier.padding(start = 10.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Sonicwave", fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, color = JW.text)
        }
        // The DJ, front and centre, like on the phone's For You page.
        Row(
            Modifier.fillMaxWidth().padding(bottom = 12.dp).clip(RoundedCornerShape(14.dp))
                .background(Brush.horizontalGradient(listOf(JW.accent, lerp(JW.accent, Color(0xFF7B2CBF), 0.6f))))
                .clickable(enabled = !Dj.working) { if (Dj.active) PlayerUi.djSwitch() else PlayerUi.startDj() }
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.AutoAwesome, null, tint = Color.White, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Column {
                Text(if (Dj.active) "Switch it up" else "DJ", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Text(if (Dj.working) Dj.workingLabel else if (Dj.active) "Change the vibe" else "Music picked for you", color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        sideTop.forEach { SideRow(it, selected(it, root, current), go) }
        SideHeader("Your library")
        sideLibrary.forEach { SideRow(it, selected(it, root, current), go) }
        SideHeader("More")
        sideMore.forEach { SideRow(it, selected(it, root, current), go) }
        Spacer(Modifier.weight(1f, fill = false))
        if (Server.signedIn) {
            Spacer(Modifier.height(18.dp))
            Row(Modifier.padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                ServerLogo(Server.kind, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("${Settings.userName} on ${Server.label}", color = JW.dim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

private fun selected(item: SideItem, root: Route, current: Route): Boolean = when {
    item.route == Route.Home -> root == Route.Home && current == Route.Home && Settings.homeTab == item.tab
    else -> root == item.route
}

@Composable
private fun SideHeader(text: String) {
    Text(text.uppercase(), color = JW.faint, fontSize = 11.sp, letterSpacing = 1.2.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = 12.dp, top = 18.dp, bottom = 6.dp))
}

@Composable
private fun SideRow(item: SideItem, on: Boolean, go: (Route, Int?) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (on) JW.accent.copy(alpha = 0.16f) else Color.Transparent)
            .clickable { go(item.route, item.tab) }.padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(item.icon, null, tint = if (on) JW.accent else JW.dim, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(14.dp))
        Text(item.label, color = if (on) JW.text else JW.text.copy(alpha = 0.85f), fontSize = 14.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium)
    }
}

// ------------------------------------------------------------------ the player bar (wide windows)

/**
 * A wide window's player bar: the song (opens the full player), the controls with the seek bar in the middle, and
 * lyrics, queue, Automix, EQ and volume on the right. Tinted with the cover's color like the phone's mini player.
 */
@Composable
private fun DesktopPlayerBar(playerOpen: Boolean, onOpen: () -> Unit) {
    // The whole bar drawn a little smaller than the rest of the app: the same look, less height.
    val base = androidx.compose.ui.platform.LocalDensity.current
    CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(base.density * 0.9f, base.fontScale)) {
        PlayerBarContent(playerOpen, onOpen)
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun PlayerBarContent(playerOpen: Boolean, onOpen: () -> Unit) {
    val t = PlayerUi.current ?: return
    // The music's reading for the waveform's beat pulse (the full player has its own while it's open).
    if (!playerOpen) LiveVizDriver(Settings.visualizer && !com.andy.jellywave.Engine.casting)
    val nav = LocalNav.current
    val tint = rememberArtColor(t.art ?: com.andy.jellywave.ArtLookup.urlFor(t))
    var pos by remember { mutableLongStateOf(0L) }
    var dur by remember { mutableLongStateOf(0L) }
    var scrubMs by remember(t.key) { mutableStateOf<Long?>(null) }
    LaunchedEffect(t.key) {
        while (true) {
            pos = PlayerUi.position()
            dur = PlayerUi.duration()
            frameSlot(250)
        }
    }
    var wave by remember(t.key) { mutableStateOf<FloatArray?>(null) }
    LaunchedEffect(t.key, Settings.waveform) { wave = if (Settings.waveform) com.andy.jellywave.Waveforms.load(t) else null }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
    // On a big screen the song (left) and the buttons and volume (right) are drawn larger, filling their sides, and
    // the waveform gets wider; the bar keeps its height.
    val grow = (maxWidth / 1600.dp).coerceIn(1f, 1.4f)
    val d = androidx.compose.ui.platform.LocalDensity.current
    val sideDensity = androidx.compose.ui.unit.Density(d.density * grow, d.fontScale)
    Column(Modifier.fillMaxWidth()) {
        // A hairline between the page and the bar.
        Box(Modifier.fillMaxWidth().height(1.dp).background(JW.text.copy(alpha = 0.06f)))
        Row(
            Modifier.fillMaxWidth().height(100.dp).background(JW.surface)
                .background(Brush.horizontalGradient(listOf(lerp(JW.surface, tint, 0.26f), lerp(JW.surface, tint, 0.06f), JW.surface)))
                .padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Left: the song (opens the full player), thumbs down and heart.
            Box(Modifier.weight(1f)) {
            CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides sideDensity) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier.weight(1f, fill = false).clip(RoundedCornerShape(10.dp)).clickable(onClick = onOpen).padding(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // The song playing as a small spinning record (or its cover), like the big one in the player.
                    CoverArt(t, PlayerUi.isPlaying, Modifier.size(58.dp), corner = 8.dp, artSize = 300, speed = PlayerUi.speed, fps = if (DesktopUi.software) 30 else 0)
                    Spacer(Modifier.width(14.dp))
                    androidx.compose.animation.Crossfade(t, animationSpec = androidx.compose.animation.core.tween(SONG_FADE_MS), label = "bar song") { s ->
                        Column {
                            Text(s.title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.height(2.dp))
                            Text(s.artist, color = JW.dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.clickable { nav.push(Route.ArtistR(s.artistOrAlbumArtist)) })
                        }
                    }
                }
                Spacer(Modifier.width(10.dp))
                val disliked = YourTaste.isDisliked(t)
                BarButton(if (disliked) Icons.Rounded.ThumbDown else Icons.Rounded.ThumbDownOffAlt, "Don't play this", disliked, 19.dp) {
                    if (disliked) { YourTaste.allow(t); Library.toast("It can come up again") }
                    else { YourTaste.dislike(t); Library.toast("Got it: it won't come up on your front page, in mixes, the DJ or radio"); PlayerUi.next() }
                }
                BarButton(Icons.Rounded.AddCircleOutline, "Add to a playlist", false, 20.dp) { UiState.addToPlaylist = listOf(t) }
                val fav = Library.isFavorite(t)
                BarButton(if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, "Favorite", fav, 21.dp) { Library.toggleFavorite(t) }
            }
            }
            }
            // Middle: the playback buttons, and under them the song's waveform with the times beside it.
            Column(
                Modifier.weight(1.4f).widthIn(max = 700.dp * grow).padding(horizontal = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    BarButton(Icons.Rounded.Shuffle, "Shuffle", PlayerUi.shuffle, 18.dp, onClick = PlayerUi::toggleShuffle)
                    BarButton(Icons.Rounded.SkipPrevious, "Previous", false, 26.dp, tint = JW.text, onClick = PlayerUi::previous)
                    Box(
                        Modifier.size(36.dp).clip(CircleShape).background(JW.text).clickable(onClick = PlayerUi::toggle),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(if (PlayerUi.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Play/pause", tint = JW.bg, modifier = Modifier.size(22.dp))
                    }
                    BarButton(Icons.Rounded.SkipNext, "Next", false, 26.dp, tint = JW.text, onClick = PlayerUi::next)
                    // Click: repeat off / all / one. Right-click (or hold): what plays when the queue runs out, as in the player.
                    val radioOn = Settings.radioMode != "off"
                    Box(contentAlignment = Alignment.Center) {
                        Box(
                            Modifier.size(36.dp).clip(CircleShape).onRightClick { DesktopNp.barSheet = "radio" }
                                .combinedClickable(onClick = PlayerUi::cycleRepeat, onLongClick = { DesktopNp.barSheet = "radio" }),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                if (radioOn) Icons.Rounded.Radio else if (PlayerUi.repeat == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                                if (radioOn) "Radio: ${com.andy.jellywave.Radio.title(Settings.radioMode)}" else "Repeat",
                                tint = if (radioOn || PlayerUi.repeat != Player.REPEAT_MODE_OFF) JW.accent else JW.dim,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Text(
                            if (com.andy.jellywave.WebHost.touchScreen) "hold" else "right click", fontSize = 9.sp, color = JW.dim, maxLines = 1, softWrap = false,
                            modifier = Modifier.align(Alignment.BottomCenter).offset(y = 5.dp).wrapContentWidth(unbounded = true),
                        )
                    }
                }
                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val shown = scrubMs ?: pos
                    Text(formatTime(shown), color = if (scrubMs != null) JW.accent else JW.dim, fontSize = 11.sp,
                        textAlign = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.width(40.dp))
                    Box(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                        // The same waveform as in the player and its lyrics view.
                        SongWaveform(pos, dur, wave, live = Settings.visualizer && !playerOpen, height = 34.dp, times = false) { scrubMs = it }
                    }
                    Text("-" + formatTime((dur - shown).coerceAtLeast(0)), color = JW.dim, fontSize = 11.sp, modifier = Modifier.width(44.dp))
                }
            }
            // Right: lyrics, up next, Automix, EQ and the volume.
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides sideDensity) {
            Row(horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                BarButton(Icons.Rounded.FormatQuote, "Lyrics", false, 19.dp) { Settings.lyricsOpen = true; DesktopNp.rightPane = "lyrics"; onOpen() }
                BarButton(Icons.AutoMirrored.Rounded.QueueMusic, "Up next", false, 20.dp) { DesktopNp.rightPane = "queue"; onOpen() }
                BarButton(Icons.Rounded.AllInclusive, "Automix", Settings.beatmatch, 20.dp) {
                    Settings.beatmatch = !Settings.beatmatch
                    Library.toast(if (Settings.beatmatch) "Automix on" else "Automix off")
                }
                BarButton(Icons.Rounded.Equalizer, "EQ", Eq.enabled, 20.dp) { nav.push(Route.EqR) }
                Spacer(Modifier.width(6.dp))
                var vol by remember { mutableFloatStateOf(DesktopPlayback.player.userVolume) }
                BarButton(if (vol <= 0f) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp, "Volume", false, 19.dp) {
                    vol = if (vol > 0f) 0f else 0.8f
                    DesktopPlayback.setUserVolume(vol)
                }
                VolumeSlider(vol, Modifier.width(120.dp)) { vol = it; DesktopPlayback.setUserVolume(it) }
            }
            }
            }
        }
    }
    }
}

/** One of the bar's icon buttons: dim, or the accent color when it's on, with a soft round hover. */
@Composable
private fun BarButton(icon: ImageVector, label: String, on: Boolean, size: Dp, tint: Color? = null, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(36.dp)) {
        Icon(icon, label, tint = tint ?: if (on) JW.accent else JW.dim, modifier = Modifier.size(size))
    }
}

/**
 * The volume: a slim track that fills as it goes up, with a small knob that grows under the mouse. Click or drag
 * anywhere on it, or use the mouse wheel over it.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun VolumeSlider(value: Float, modifier: Modifier = Modifier, onChange: (Float) -> Unit) {
    val hover = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    var dragging by remember { mutableStateOf(false) }
    val lit = hovered || dragging
    val change by androidx.compose.runtime.rememberUpdatedState(onChange)
    val current by androidx.compose.runtime.rememberUpdatedState(value)
    // The theme's colors, read here (drawing can't read the light or dark theme itself).
    val textColor = JW.text
    val accentColor = JW.accent
    androidx.compose.foundation.Canvas(
        modifier.height(28.dp)
            .hoverable(hover)
            .onPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Scroll) { e ->
                val dy = e.changes.firstOrNull()?.scrollDelta?.y ?: 0f
                if (dy != 0f) change((current - dy * 0.05f).coerceIn(0f, 1f))
            }
            .pointerInput(Unit) {
                detectTapGestures { o -> change((o.x / size.width).coerceIn(0f, 1f)) }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { o -> dragging = true; change((o.x / size.width).coerceIn(0f, 1f)) },
                    onDragEnd = { dragging = false },
                    onDragCancel = { dragging = false },
                ) { ch, _ -> change((ch.position.x / size.width).coerceIn(0f, 1f)) }
            },
    ) {
        val h = 4.dp.toPx()
        val y = size.height / 2
        val r = androidx.compose.ui.geometry.CornerRadius(h / 2)
        val x = size.width * value.coerceIn(0f, 1f)
        drawRoundRect(textColor.copy(alpha = 0.18f), androidx.compose.ui.geometry.Offset(0f, y - h / 2), androidx.compose.ui.geometry.Size(size.width, h), r)
        drawRoundRect(if (lit) accentColor else textColor.copy(alpha = 0.85f), androidx.compose.ui.geometry.Offset(0f, y - h / 2), androidx.compose.ui.geometry.Size(x, h), r)
        drawCircle(textColor, radius = (if (lit) 6.5f else 5f).dp.toPx(), center = androidx.compose.ui.geometry.Offset(x.coerceIn(5.dp.toPx(), size.width - 5.dp.toPx()), y))
    }
}

/** What the full player shows beside the cover in a wide window: the lyrics or what's up next. */
object DesktopNp {
    var rightPane by mutableStateOf("lyrics")
    /** Opens one of the player's options from outside it (the bar, testing). */
    var openSheet by mutableStateOf<String?>(null)
    /** One of the player's options opened from the player bar, shown over the page without opening the player. */
    var barSheet by mutableStateOf<String?>(null)
}
