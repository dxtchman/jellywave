package com.andy.jellywave.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.andy.jellywave.BuildConfigInfo
import com.andy.jellywave.Downloads
import com.andy.jellywave.Eq
import com.andy.jellywave.Jellyfin
import com.andy.jellywave.Library
import com.andy.jellywave.Lyrics
import com.andy.jellywave.PlayerUi
import com.andy.jellywave.Settings
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date
import java.util.Locale

private val qualities = listOf(0 to "Original (no transcoding)", 320 to "320 kbps", 256 to "256 kbps", 192 to "192 kbps", 128 to "128 kbps", 96 to "96 kbps")

@Composable
private fun Section(title: String) {
    Text(title.uppercase(), color = JW.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp, modifier = Modifier.padding(start = 20.dp, top = 22.dp, bottom = 4.dp))
}

@Composable
private fun SwitchRow(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp)
            if (subtitle != null) Text(subtitle, color = JW.dim, fontSize = 13.sp)
        }
        Switch(checked, onChange)
    }
}

@Composable
private fun ChoiceRow(title: String, options: List<Pair<Int, String>>, selected: Int, onSelect: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Column(Modifier.fillMaxWidth().clickable { open = true }.padding(horizontal = 20.dp, vertical = 10.dp)) {
            Text(title, fontSize = 16.sp)
            Text(options.firstOrNull { it.first == selected }?.second ?: options[0].second, color = JW.dim, fontSize = 13.sp)
        }
        DropdownMenu(open, { open = false }) {
            options.forEach { (v, label) ->
                DropdownMenuItem(text = { Text(label, color = if (v == selected) JW.accent else JW.text) }, onClick = { open = false; onSelect(v) })
            }
        }
    }
}

@Composable
private fun StringChoiceRow(title: String, options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Column(Modifier.fillMaxWidth().clickable { open = true }.padding(horizontal = 20.dp, vertical = 10.dp)) {
            Text(title, fontSize = 16.sp)
            Text(options.firstOrNull { it.first == selected }?.second ?: options[0].second, color = JW.dim, fontSize = 13.sp)
        }
        DropdownMenu(open, { open = false }) {
            options.forEach { (v, label) ->
                DropdownMenuItem(text = { Text(label, color = if (v == selected) JW.accent else JW.text) }, onClick = { open = false; onSelect(v) })
            }
        }
    }
}

@Composable
private fun ClickRow(title: String, subtitle: String?, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 12.dp)) {
        Text(title, fontSize = 16.sp)
        if (subtitle != null) Text(subtitle, color = JW.dim, fontSize = 13.sp)
    }
}

@Composable
fun SettingsScreen() {
    val ctx = LocalContext.current
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    var lrcAccess by remember { mutableStateOf(Lyrics.canReadLrcFiles()) }
    LaunchedEffect(Unit) { lrcAccess = Lyrics.canReadLrcFiles() }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        TopBar("Settings")

        Section("Jellyfin")
        if (Jellyfin.signedIn) {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) {
                Text("Signed in as ${Settings.userName}", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text(listOf(Settings.serverName, Settings.server).filter { it.isNotBlank() }.joinToString(" • "), color = JW.dim, fontSize = 13.sp)
                Text(
                    when {
                        Library.syncing -> "Syncing…"
                        Library.syncError != null -> "Last sync failed: ${Library.syncError}"
                        Library.lastSync > 0 -> "${Library.remote.size} songs • synced ${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(Library.lastSync))}"
                        else -> "Not synced yet"
                    },
                    color = if (Library.syncError != null) Color(0xFFFF6B6B) else JW.dim,
                    fontSize = 13.sp,
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = { Library.sync(showToast = true) }, enabled = !Library.syncing && !Settings.offline) { Text("Sync now") }
                    OutlinedButton(onClick = {
                        scope.launch {
                            Jellyfin.logout()
                            Library.clearRemote()
                        }
                    }) { Text("Sign out") }
                }
            }
            ClickRow("Your genres and artists", com.andy.jellywave.TasteProfile.describe()) { com.andy.jellywave.TasteProfile.edit() }
        } else {
            LoginForm()
        }
        ChoiceRow("Streaming quality on Wi-Fi", qualities, Settings.quality) { Settings.quality = it }
        ChoiceRow("Streaming quality on mobile data", listOf(0 to "Same as Wi-Fi") + qualities.drop(1), Settings.mobileQuality) { Settings.mobileQuality = it }
        SwitchRow("Offline mode", "Only show phone songs and downloads. Nothing streams.", Settings.offline) {
            Settings.offline = it
            if (!it) Library.sync()
        }
        ChoiceRow(
            "Pre-load upcoming songs",
            listOf(0 to "Off", 1 to "Next song", 3 to "Next 3 songs", 5 to "Next 5 songs", 10 to "Next 10 songs"),
            Settings.preloadCount,
        ) { Settings.preloadCount = it }
        if (Settings.preloadCount > 0) {
            SwitchRow("Pre-load on mobile data too", "Uses some data ahead of time, so songs keep playing through tunnels and weak signal.", Settings.preloadOnMobile) { Settings.preloadOnMobile = it }
        }
        ChoiceRow(
            "Space for streamed songs",
            listOf(256 to "256 MB", 512 to "512 MB", 1024 to "1 GB", 2048 to "2 GB", 4096 to "4 GB", 8192 to "8 GB"),
            Settings.streamCacheMb,
        ) { Settings.streamCacheMb = it }
        Text(
            "Songs you stream are kept on the phone until this fills up, so replaying them uses no data. Pre-loaded songs are saved here too. The song that's playing also buffers up to 10 minutes ahead.",
            color = JW.faint, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 20.dp),
        )

        Section("Downloads")
        ChoiceRow(
            "Download quality",
            listOf(0 to "Original files (best quality)") + qualities.drop(1).map { it.first to "${it.second} Opus (smaller)" },
            Settings.downloadQuality,
        ) { Settings.downloadQuality = it }
        SwitchRow("Auto-download favorites", "Keeps your hearted songs and albums on this phone after each sync.", Settings.autoDlFavorites) {
            Settings.autoDlFavorites = it
            if (it) Library.sync()
        }
        SwitchRow("Auto-download on Wi-Fi only", null, Settings.autoDlWifiOnly) { Settings.autoDlWifiOnly = it }
        SwitchRow("Download only on Wi-Fi", "Songs you download on mobile data wait and start when you're back on Wi-Fi.", Settings.downloadWifiOnly) { Settings.downloadWifiOnly = it }
        ChoiceRow(
            "Download at the same time",
            listOf(1 to "1 song", 2 to "2 songs", 3 to "3 songs", 4 to "4 songs", 5 to "5 songs"),
            Settings.downloadParallel,
        ) { Settings.downloadParallel = it }
        val locs = remember(Downloads.done.size, Downloads.moving) { Downloads.locations() }
        var moveTo by remember { mutableStateOf<Downloads.Location?>(null) }
        StringChoiceRow(
            "Save downloads to",
            locs.map { it.id to "${it.label} (%.1f GB free)".format(Locale.US, it.free / 1_073_741_824.0) },
            Downloads.target().id,
        ) { id ->
            Settings.downloadLocation = id
            val to = locs.firstOrNull { it.id == id }
            if (to != null && Downloads.done.isNotEmpty() && Downloads.moving == 0) moveTo = to
        }
        if (locs.size < 2) {
            Text("Insert an SD card to save downloads there.", color = JW.faint, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 20.dp))
        }
        moveTo?.let { to ->
            ClickRow("Move existing downloads to ${to.label.lowercase()}", "New downloads go there now. Tap to move the ${Downloads.done.size} songs already downloaded too.") {
                Downloads.moveAll(to)
                moveTo = null
            }
        }
        if (Downloads.moving > 0) {
            Text("Moving downloads… ${Downloads.moving} left", color = JW.dim, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
        }
        if (Downloads.waitingForWifi) {
            Text("Downloads are waiting for Wi-Fi.", color = JW.dim, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
        }
        Text(
            "To keep a Jellyfin playlist downloaded, open it and tap the pin. Downloads keep going after you close the app.",
            color = JW.faint, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 20.dp),
        )
        ClickRow(
            "${Downloads.done.size} songs downloaded",
            "%.1f MB on this phone".format(Locale.US, Downloads.totalBytes / 1_048_576.0) + if (Downloads.progress.isNotEmpty()) " • ${Downloads.progress.size} in progress" else "",
        ) {}
        if (Downloads.done.isNotEmpty()) {
            var confirm by remember { mutableStateOf(false) }
            ClickRow(if (confirm) "Tap again to delete every download" else "Delete all downloads", null) {
                if (confirm) { Downloads.deleteAll(); confirm = false } else confirm = true
            }
        }

        Section("Playback")
        SwitchRow("ReplayGain / volume leveling", "Evens out loudness between songs using ReplayGain tags or Jellyfin's normalization.", Settings.replayGain) { Settings.replayGain = it }
        if (Settings.replayGain) {
            ChoiceRow(
                "Level by",
                listOf(0 to "Song (every song equally loud)", 1 to "Album (keeps an album's loud and quiet songs as the artist made them)"),
                Settings.rgMode,
            ) { Settings.rgMode = it }
            var pre by remember { mutableFloatStateOf(Settings.rgPreamp) }
            Column(Modifier.padding(horizontal = 20.dp)) {
                Text("Leveling preamp: %+.1f dB".format(Locale.US, pre), color = JW.dim, fontSize = 13.sp)
                Slider(pre, { pre = Math.round(it * 2) / 2f }, valueRange = -10f..10f, onValueChangeFinished = { Settings.rgPreamp = pre })
            }
        }
        SwitchRow("Skip silence", "Cuts silent gaps inside songs.", Settings.skipSilence) { PlayerUi.setSkipSilence(it) }
        SwitchRow("Resume where you left off", "Brings back your last queue when the app opens.", Settings.resumeOnStart) { Settings.resumeOnStart = it }
        ChoiceRow(
            "Crossfade",
            listOf(0 to "Off (gapless)", 2 to "2 seconds", 4 to "4 seconds", 6 to "6 seconds", 8 to "8 seconds", 10 to "10 seconds", 12 to "12 seconds"),
            Settings.crossfadeSec,
        ) { Settings.crossfadeSec = it }
        if (Settings.crossfadeSec > 0) {
            SwitchRow("Crossfade songs from the same album", "Off keeps albums and DJ mixes seamless.", Settings.crossfadeSameAlbum) { Settings.crossfadeSameAlbum = it }
        }
        Text("Songs blend into each other when crossfade is on, and play back-to-back with no gap when it's off.", color = JW.faint, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 20.dp))

        Section("DJ")
        SwitchRow("DJ talks between sets", "The DJ introduces each set out loud.", Settings.djVoice) { Settings.djVoice = it }
        ClickRow(
            "DJ voice",
            com.andy.jellywave.DjVoice.describe(),
        ) { nav.push(Route.VoiceR) }
        var djName by remember { mutableStateOf(Settings.djName) }
        OutlinedTextField(
            djName,
            { djName = it; Settings.djName = it },
            label = { Text("What the DJ calls you") },
            placeholder = { Text(Settings.userName.ifBlank { "Your name" }) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        )

        Section("Gestures")
        val swipeOptions = swipeActions.map { it.id }.zip(swipeActions.map { it.label })
        StringChoiceRow("Swipe a song right", swipeOptions, Settings.swipeRight) { Settings.swipeRight = it }
        StringChoiceRow("Swipe a song left", swipeOptions, Settings.swipeLeft) { Settings.swipeLeft = it }
        Text(
            "Long-press songs to select several at once. In your playlists and the queue, hold ≡ to drag songs into a new order.",
            color = JW.faint, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 20.dp),
        )

        Section("Library")
        ChoiceRow(
            "Hide phone audio shorter than",
            listOf(0 to "Show everything", 15 to "15 seconds", 30 to "30 seconds", 60 to "1 minute", 120 to "2 minutes"),
            Settings.minDurationSec,
        ) { Settings.minDurationSec = it; Library.scanLocal() }
        SwitchRow(
            "Analyze songs for smarter mixes",
            "Measures tempo and energy of songs on your phone and downloads, so moods work without genre tags. ${com.andy.jellywave.Analysis.count} songs measured so far.",
            Settings.analyze,
        ) {
            Settings.analyze = it
            if (it) com.andy.jellywave.Analysis.start()
        }
        SwitchRow(
            "Analyze streamed songs too",
            "Measures streamed songs you queue, play often or favorite, on Wi-Fi only, up to 150 at a time. Each one reads about 10 MB from your server.",
            Settings.analyzeStreams,
        ) {
            Settings.analyzeStreams = it
            if (it) com.andy.jellywave.Analysis.start()
        }
        ClickRow("Rescan phone music", if (Library.scanning) "Scanning…" else "${Library.local.size} songs on this phone") {
            if (!Library.hasAudioPermission()) UiState.requestPermission() else Library.scanLocal()
        }
        SwitchRow("Show source icons", "Cloud / downloaded icons next to Jellyfin songs.", Settings.showSourceBadges) { Settings.showSourceBadges = it }

        Section("Lyrics")
        SwitchRow(
            "Find lyrics automatically",
            "Looks up synced lyrics online (LRCLIB) for any song that doesn't have them, and saves them for offline use.",
            Settings.onlineLyrics,
        ) { Settings.onlineLyrics = it }
        ClickRow(
            if (lrcAccess) "Your own .lrc files: on" else "Use your own .lrc files (optional)",
            "Only needed if you keep .lrc files next to songs on your phone. Android asks for All files access to read them.",
        ) {
            val i = Intent(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + ctx.packageName))
            runCatching { ctx.startActivity(i) }
        }

        Section("Themes")
        Text(
            "How the now playing screen looks. Separate from Look below, which sets colors.",
            color = JW.dim, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
        )
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(NpThemes.all.size) { i ->
                val th = NpThemes.all[i]
                val sel = Settings.npTheme == th.id
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable { Settings.npTheme = th.id }.padding(2.dp)) {
                    ThemePreview(
                        th.id,
                        Modifier.size(92.dp, 148.dp).clip(RoundedCornerShape(14.dp))
                            .border(3.dp, if (sel) JW.accent else Color.Transparent, RoundedCornerShape(14.dp)),
                    )
                    Text(th.name, fontSize = 12.sp, color = if (sel) JW.accent else JW.dim, fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
        NpThemes.all.firstOrNull { it.id == Settings.npTheme }?.let { th ->
            Text(th.description, color = JW.dim, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp))
        }

        Section("Look")
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(JW.accents.size) { i ->
                val (name, c) = JW.accents[i]
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable { Settings.accent = i }.padding(4.dp)) {
                    Box(
                        Modifier.size(40.dp).clip(CircleShape).background(c)
                            .border(3.dp, if (Settings.accent == i) Color.White else Color.Transparent, CircleShape),
                    )
                    Text(name, fontSize = 11.sp, color = JW.dim)
                }
            }
        }
        SwitchRow("Colors from cover art", "Tints the now playing screen to match the album.", Settings.dynamicColors) { Settings.dynamicColors = it }

        SwitchRow("Visualizer", "Bars that move with the music on the now playing screen.", Settings.visualizer) { Settings.visualizer = it }
        SwitchRow("Waveform seek bar", "Shows the shape of the song.", Settings.waveform) { Settings.waveform = it }

        Section("Listening")
        ChoiceRow(
            "Volume level",
            listOf(3 to "Loud", 0 to "Normal", -5 to "Quiet"),
            Settings.rgLevel,
        ) { Settings.rgLevel = it }
        StringChoiceRow(
            "Radio (when your queue runs out)",
            listOf("off" to "Off") + com.andy.jellywave.Radio.modes.map { it.id to it.title },
            Settings.radioMode,
        ) { com.andy.jellywave.PlayerUi.setRadio(it) }
        SwitchRow("Smart Shuffle", "Shuffle slips in a recommended song after every few songs (marked ✨ in the queue).", Settings.smartShuffle) { Settings.smartShuffle = it }
        SwitchRow("Automix (DJ)", "The DJ matches tempo and lines up beats between songs it has analyzed.", Settings.beatmatch) { Settings.beatmatch = it }
        SwitchRow("Data saver", "Streams at 96 kbps and skips song analysis on mobile data.", Settings.dataSaver) { Settings.dataSaver = it }
        val privateOn = com.andy.jellywave.privateSession()
        SwitchRow(
            "Private session",
            if (privateOn) "On for the next few hours: nothing is added to stats, scrobbles, Jellyfin or Discord." else "Listen without it counting anywhere, for 6 hours.",
            privateOn,
        ) { Settings.privateUntil = if (it) System.currentTimeMillis() + 6 * 3600_000L else 0L }
        SwitchRow("Lyrics on the lock screen", "Shows the current lyric line in the notification and on the lock screen.", Settings.lockLyrics) { Settings.lockLyrics = it }
        SwitchRow("Find missing cover art", "Looks up covers online for albums that don't have one.", Settings.artLookup) { Settings.artLookup = it }

        Section("USB DAC")
        SwitchRow(
            "Bit-perfect USB output",
            "Sends songs to a USB DAC untouched, at their own sample rate (Android 14+). EQ, leveling, crossfade and speed are off while a DAC is plugged in." +
                com.andy.jellywave.BitPerfect.status.let { if (it.isNotEmpty()) "\n$it" else "" },
            Settings.bitPerfect,
        ) {
            Settings.bitPerfect = it
            com.andy.jellywave.Engine.reconfigure?.invoke()
        }

        Section("Connections")
        var lb by remember { mutableStateOf(Settings.lbToken) }
        OutlinedTextField(
            lb, { lb = it; Settings.lbToken = it.trim() }, label = { Text("ListenBrainz token") },
            placeholder = { Text("listenbrainz.org → Settings → User token") }, singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        )
        Spacer(Modifier.height(10.dp))
        if (Settings.lfmSession.isNotBlank()) {
            ClickRow("Last.fm: scrobbling as ${Settings.lfmUser}", "Tap to sign out") { Settings.lfmSession = ""; Settings.lfmUser = "" }
        } else {
            var key by remember { mutableStateOf(Settings.lfmKey) }
            var secret by remember { mutableStateOf(Settings.lfmSecret) }
            var user by remember { mutableStateOf("") }
            var pass by remember { mutableStateOf("") }
            Column(Modifier.padding(horizontal = 20.dp)) {
                Text("Last.fm needs your own free API account (last.fm/api/account/create).", color = JW.dim, fontSize = 13.sp)
                OutlinedTextField(key, { key = it; Settings.lfmKey = it.trim() }, label = { Text("Last.fm API key") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(secret, { secret = it; Settings.lfmSecret = it.trim() }, label = { Text("Shared secret") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(user, { user = it }, label = { Text("Last.fm username") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(pass, { pass = it }, label = { Text("Password") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                TextButton(enabled = key.isNotBlank() && secret.isNotBlank() && user.isNotBlank() && pass.isNotBlank(), onClick = {
                    scope.launch {
                        try { com.andy.jellywave.Scrobbler.lastfmLogin(user.trim(), pass); Library.toast("Last.fm connected") }
                        catch (e: Exception) { Library.toast(e.message ?: "Last.fm sign-in failed") }
                    }
                }) { Text("Connect Last.fm") }
            }
        }
        com.andy.jellywave.Scrobbler.lastError?.let { Text("Scrobbling problem: $it (will retry)", color = Color(0xFFFF6B6B), fontSize = 12.sp, modifier = Modifier.padding(horizontal = 20.dp)) }
        Spacer(Modifier.height(10.dp))
        var hook by remember { mutableStateOf(Settings.discordWebhook) }
        OutlinedTextField(
            hook, { hook = it; Settings.discordWebhook = it.trim() }, label = { Text("Discord webhook URL") },
            placeholder = { Text("Channel settings → Integrations → Webhooks") }, singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        )
        SwitchRow("Post what I'm playing to Discord", "Posts each song you listen to for 30+ seconds in that channel. You can also share a song from its ⋮ menu.", Settings.discordAuto) { Settings.discordAuto = it }

        Section("Backup and files")
        val importer = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) runCatching { com.andy.jellywave.Files.importM3u(ctx, uri) }.onSuccess { (name, tracks, missed) ->
                if (tracks.isEmpty()) Library.toast("No songs from that playlist are in your library")
                else { Library.createPlaylist(name, tracks.map { it.key }); Library.toast("Imported $name: ${tracks.size} songs" + if (missed > 0) ", $missed not found" else "") }
            }.onFailure { Library.toast("Import failed: ${it.message}") }
        }
        val backupLauncher = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json")) { uri ->
            if (uri != null) runCatching { com.andy.jellywave.Files.backup(ctx, uri) }.onSuccess { Library.toast("Backup saved") }.onFailure { Library.toast("Backup failed: ${it.message}") }
        }
        val restoreLauncher = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) runCatching { com.andy.jellywave.Files.restore(ctx, uri) }.onSuccess { Library.toast("Restored $it settings. Close and reopen Jellywave.") }.onFailure { Library.toast("Restore failed: ${it.message}") }
        }
        ClickRow("Import a playlist (.m3u)", "Matches its songs to your library and makes a playlist") { importer.launch(arrayOf("audio/x-mpegurl", "audio/mpegurl", "application/vnd.apple.mpegurl", "*/*")) }
        ClickRow("Back up everything", "Settings, playlists, favorites, EQ presets and listening history") { backupLauncher.launch("jellywave-backup.json") }
        ClickRow("Restore from backup", null) { restoreLauncher.launch(arrayOf("application/json", "*/*")) }
        var cacheMb by remember { mutableStateOf(-1f) }
        LaunchedEffect(Unit) {
            cacheMb = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                (ctx.cacheDir.walk().sumOf { if (it.isFile) it.length() else 0L } + java.io.File(ctx.filesDir, "wave").walk().sumOf { if (it.isFile) it.length() else 0L } +
                    com.andy.jellywave.Preload.usedBytes()) / 1048576f
            }
        }
        ClickRow("Clear cache", if (cacheMb >= 0) "%.1f MB of cover images, waveforms and streamed songs. Downloads aren't touched.".format(Locale.US, cacheMb) else null) {
            ctx.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
            java.io.File(ctx.filesDir, "wave").deleteRecursively()
            com.andy.jellywave.Preload.clear()
            cacheMb = 0f
            Library.toast("Cache cleared")
        }

        Section("About")
        Text("Jellywave ${BuildConfigInfo.version(ctx)}", color = JW.dim, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp))
        Spacer(Modifier.height(40.dp))
    }
}

@Composable
private fun LoginForm() {
    val scope = rememberCoroutineScope()
    var server by remember { mutableStateOf(Settings.server) }
    var user by remember { mutableStateOf(Settings.userName) }
    var pass by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var qcSecret by remember { mutableStateOf<String?>(null) }
    var qcCode by remember { mutableStateOf("") }
    LaunchedEffect(qcSecret) {
        val secret = qcSecret ?: return@LaunchedEffect
        try {
            var done = false
            var tries = 0
            while (!done && tries < 100) {
                kotlinx.coroutines.delay(3000)
                tries++
                if (Jellyfin.quickConnectPoll(server, secret)) {
                    val name = Jellyfin.quickConnectFinish(server, secret)
                    Library.toast("Signed in as $name")
                    Library.sync(showToast = true)
                    done = true
                }
            }
            if (!done) error = "Quick Connect timed out. Try again."
        } catch (e: Exception) {
            error = "Quick Connect failed: ${e.message}"
        }
        qcSecret = null
    }
    Column(Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) {
        Text("Connect your Jellyfin server to stream, download and sync favorites.", color = JW.dim, fontSize = 13.sp)
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            server, { server = it }, label = { Text("Server address") }, placeholder = { Text("192.168.1.20:8096 or jelly.example.com") },
            singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next), modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(user, { user = it }, label = { Text("Username") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(
            pass, { pass = it }, label = { Text("Password") }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done), modifier = Modifier.fillMaxWidth(),
        )
        if (error != null) Text(error!!, color = Color(0xFFFF6B6B), fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
        if (qcSecret != null) {
            Text(
                "Quick Connect code: $qcCode",
                fontSize = 22.sp, fontWeight = FontWeight.Bold, color = JW.accent, modifier = Modifier.padding(top = 10.dp),
            )
            Text(
                "On a device that's already signed in to Jellyfin, open your user menu → Quick Connect and enter this code. Waiting…",
                color = JW.dim, fontSize = 13.sp,
            )
        }
        Spacer(Modifier.height(10.dp))
        TextButton(
            onClick = {
                error = null
                scope.launch {
                    try {
                        val (secret, code) = Jellyfin.quickConnectStart(server)
                        qcCode = code
                        qcSecret = secret
                    } catch (e: Exception) {
                        error = "Quick Connect isn't available: ${e.message}"
                    }
                }
            },
            enabled = !busy && server.isNotBlank() && qcSecret == null,
        ) { Text("Sign in with a Quick Connect code instead") }
        Button(
            onClick = {
                busy = true
                error = null
                scope.launch {
                    try {
                        val name = Jellyfin.login(server, user.trim(), pass)
                        Library.toast("Signed in as $name")
                        Library.sync(showToast = true)
                    } catch (e: Exception) {
                        error = e.message ?: e.toString()
                    }
                    busy = false
                }
            },
            enabled = !busy && server.isNotBlank() && user.isNotBlank(),
        ) {
            if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = JW.bg) else Text("Sign in")
        }
    }
}

// ---------------- Equalizer ----------------

@Composable
fun EqScreen() {
    var enabled by remember { mutableStateOf(Eq.enabled) }
    var bands by remember { mutableStateOf(Eq.bands.toList()) }
    var bass by remember { mutableFloatStateOf(Eq.bass) }
    var treble by remember { mutableFloatStateOf(Eq.treble) }
    var preamp by remember { mutableFloatStateOf(Eq.preamp) }
    var preset by remember { mutableStateOf(Settings.eqPreset) }
    var tick by remember { mutableIntStateOf(0) }
    var mono by remember { mutableStateOf(Eq.mono) }
    var balance by remember { mutableFloatStateOf(Eq.balance) }

    fun push(save: Boolean) {
        Eq.enabled = enabled
        Eq.bands = bands.toFloatArray()
        Eq.bass = bass
        Eq.treble = treble
        Eq.preamp = preamp
        Eq.mono = mono
        Eq.balance = balance
        if (save) { Settings.eqPreset = preset; Eq.save() } else Eq.version++
        tick++
    }

    val customs = remember(tick) {
        Settings.eqCustom.split('\n').filter { it.contains('=') }.associate { it.substringBefore('=') to Eq.parseBands(it.substringAfter('=')) }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        TopBar("Equalizer") {
            Switch(enabled, { enabled = it; push(true) }, modifier = Modifier.padding(end = 12.dp))
        }
        Text(
            "Jellywave's own 10-band EQ, so it sounds the same on speakers, wired and Bluetooth.",
            color = JW.dim, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp),
        )
        HeadphoneCorrectionCard()
        Spacer(Modifier.height(10.dp))
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val all = Eq.presets.entries.map { it.key to it.value } + customs.entries.map { it.key to it.value }
            items(all, key = { it.first }) { (name, values) ->
                FilterChip(
                    selected = preset == name,
                    onClick = {
                        preset = name
                        bands = values.toList()
                        enabled = true
                        push(true)
                    },
                    label = { Text(name) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = JW.accent.copy(alpha = 0.22f), selectedLabelColor = JW.text),
                )
            }
        }
        Spacer(Modifier.height(8.dp))

        Column(Modifier.padding(horizontal = 12.dp).alphaIf(!enabled)) {
            bands.forEachIndexed { i, v ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(Eq.labels[i], fontSize = 12.sp, color = JW.dim, modifier = Modifier.width(36.dp))
                    Slider(
                        value = v,
                        onValueChange = { nv ->
                            bands = bands.toMutableList().also { it[i] = Math.round(nv * 2) / 2f }
                            preset = "Custom"
                            if (!enabled) enabled = true
                            push(false)
                        },
                        onValueChangeFinished = { push(true) },
                        valueRange = -12f..12f,
                        modifier = Modifier.weight(1f),
                    )
                    Text("%+.1f".format(Locale.US, v), fontSize = 12.sp, color = JW.dim, modifier = Modifier.width(42.dp))
                }
            }
            Spacer(Modifier.height(10.dp))
            LabeledSlider("Bass", bass, -12f..12f, { bass = it; if (!enabled) enabled = true; push(false) }) { push(true) }
            LabeledSlider("Treble", treble, -12f..12f, { treble = it; if (!enabled) enabled = true; push(false) }) { push(true) }
            LabeledSlider("Preamp", preamp, -12f..6f, { preamp = it; push(false) }) { push(true) }
        }

        SwitchRow(
            "Separate EQ for each output",
            "Remembers a different EQ for the speaker, wired headphones and each Bluetooth device, and switches on its own. Now playing through: ${com.andy.jellywave.OutputRoute.name}.",
            Settings.eqPerDevice,
        ) {
            Settings.eqPerDevice = it
            if (it) Eq.saveRoute(com.andy.jellywave.OutputRoute.key)
        }
        SwitchRow("Mono", "Plays the same sound in both ears.", mono) { mono = it; push(true) }
        Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Balance", fontSize = 16.sp, modifier = Modifier.width(76.dp))
            Text("L", color = JW.dim, fontSize = 12.sp)
            Slider(
                balance,
                { balance = Math.round(it * 10) / 10f; push(false) },
                valueRange = -1f..1f,
                onValueChangeFinished = { push(true) },
                modifier = Modifier.weight(1f).padding(horizontal = 6.dp),
            )
            Text("R", color = JW.dim, fontSize = 12.sp)
        }

        var naming by remember { mutableStateOf(false) }
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = {
                bands = List(10) { 0f }; bass = 0f; treble = 0f; preamp = 0f; preset = "Flat"; push(true)
            }) { Text("Reset") }
            OutlinedButton(onClick = { naming = true }) { Text("Save as preset") }
        }
        if (naming) {
            NameDialog("Save preset", "My preset") { name ->
                naming = false
                if (name != null) {
                    val line = name.replace("=", "").replace("\n", "") + "=" + bands.joinToString(",")
                    Settings.eqCustom = (Settings.eqCustom.split('\n').filter { it.isNotBlank() && !it.startsWith(name + "=") } + line).joinToString("\n")
                    preset = name
                    push(true)
                }
            }
        }
        Text(
            "Tip: boosting lots of bands can clip. Lower the preamp if loud songs sound harsh. A soft limiter catches the peaks.",
            color = JW.faint, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 20.dp),
        )
        Spacer(Modifier.height(40.dp))
    }
}

/** AutoEQ: the measured correction for the headphones playing right now. */
@Composable
private fun HeadphoneCorrectionCard() {
    val nav = LocalNav.current
    val route = com.andy.jellywave.OutputRoute.name
    val speaker = com.andy.jellywave.OutputRoute.key == "speaker"
    var tick by remember { mutableIntStateOf(0) }
    val profile = remember(tick, route) { com.andy.jellywave.AutoEq.profile }
    val on = remember(tick, route) { com.andy.jellywave.AutoEq.enabled }
    Column(
        Modifier.padding(horizontal = 16.dp, vertical = 10.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(JW.surface2)
            .clickable(enabled = !speaker) { nav.push(Route.AutoEqR) }.padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Headphone correction", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    when {
                        speaker -> "Connect your headphones to pick their model."
                        profile == null -> "Pick your headphones for $route to make them sound neutral (AutoEQ)."
                        else -> "${profile.name} • ${profile.source}"
                    },
                    color = JW.dim, fontSize = 13.sp,
                )
            }
            if (profile != null && !speaker) {
                Switch(on, { com.andy.jellywave.AutoEq.setEnabled(it); tick++ })
            }
        }
        if (profile != null && !speaker) {
            Text("For $route. Runs before your EQ, so set your taste on top. Tap to change.", color = JW.faint, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

@Composable
private fun LabeledSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit, onDone: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 13.sp, color = JW.dim, modifier = Modifier.width(56.dp))
        Slider(value, { onChange(Math.round(it * 2) / 2f) }, valueRange = range, onValueChangeFinished = onDone, modifier = Modifier.weight(1f))
        Text("%+.1f".format(Locale.US, value), fontSize = 12.sp, color = JW.dim, modifier = Modifier.width(42.dp))
    }
}

private fun Modifier.alphaIf(dim: Boolean): Modifier = if (dim) this.alpha(0.45f) else this
