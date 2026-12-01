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
import androidx.compose.material3.AlertDialog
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
import java.io.File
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
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.Swipe
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.andy.jellywave.BuildConfigInfo
import com.andy.jellywave.Downloads
import com.andy.jellywave.Eq
import com.andy.jellywave.Server
import com.andy.jellywave.ServerAccount
import com.andy.jellywave.Servers
import com.andy.jellywave.Library
import com.andy.jellywave.Lyrics
import com.andy.jellywave.PlayerUi
import com.andy.jellywave.Settings
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.drawText
import kotlin.math.roundToInt
import kotlin.math.abs

private val qualities = listOf(0 to "Original (no transcoding)", 320 to "320 kbps", 256 to "256 kbps", 192 to "192 kbps", 128 to "128 kbps", 96 to "96 kbps")

@Composable
private fun Section(title: String) {
    Text(title, color = JW.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 20.dp, top = 22.dp, bottom = 2.dp))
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

// ---------------- Settings: a short main page, one page per topic ----------------

private class SettingsPageInfo(val id: String, val title: String, val icon: ImageVector)

private val settingsPages = listOf(
    SettingsPageInfo("taste", "Your taste", Icons.Rounded.AutoAwesome),
    SettingsPageInfo("playback", "Playback and sound", Icons.Rounded.PlayCircle),
    SettingsPageInfo("dj", "DJ", Icons.Rounded.GraphicEq),
    SettingsPageInfo("lyrics", "Lyrics", Icons.Rounded.Subtitles),
    SettingsPageInfo("streaming", "Streaming and data", Icons.Rounded.Wifi),
    SettingsPageInfo("downloads", "Downloads", Icons.Rounded.DownloadDone),
    SettingsPageInfo("library", "Library", Icons.Rounded.LibraryMusic),
    SettingsPageInfo("look", "Look", Icons.Rounded.Palette),
    SettingsPageInfo("gestures", "Gestures", Icons.Rounded.Swipe),
    SettingsPageInfo("sharing", "Sharing and privacy", Icons.Rounded.Share),
    SettingsPageInfo("backup", "Backup and storage", Icons.Rounded.Restore),
    SettingsPageInfo("account", "Account and servers", Icons.Rounded.Dns),
)

private fun qualityName(kbps: Int) = if (kbps == 0) "Original quality" else "$kbps kbps"

/** One plain line under each topic on the main page: how it's set right now. */
private fun settingsSummary(id: String): String = when (id) {
    "taste" -> com.andy.jellywave.TasteProfile.let { p ->
        if (p.genres.isEmpty() && p.artists.isEmpty()) "Pick your genres and artists" else p.describe()
    }
    "playback" -> listOfNotNull(
        if (Settings.crossfadeSec > 0) "Crossfade ${Settings.crossfadeSec} s" else "Gapless",
        if (Eq.enabled) "EQ on" else "EQ off",
        if (Settings.replayGain) "Even loudness" else null,
    ).joinToString(" • ")
    "dj" -> "Voice: " + com.andy.jellywave.DjVoice.describe().substringBefore(" (") + if (Settings.djAi) " • AI-written lines" else ""
    "lyrics" -> (if (Settings.onlineLyrics) "Found automatically" else "Only lyrics you already have") + if (Settings.lockLyrics) " • on the lock screen" else ""
    "streaming" -> when {
        Settings.offline -> "Offline mode: nothing streams"
        Settings.dataSaver -> "${qualityName(Settings.quality)} on Wi-Fi • data saver on mobile"
        Settings.mobileQuality == 0 -> "${qualityName(Settings.quality)} on Wi-Fi and mobile data"
        else -> "${qualityName(Settings.quality)} on Wi-Fi • ${qualityName(Settings.mobileQuality)} on mobile"
    }
    "downloads" -> if (Downloads.done.isEmpty()) "Nothing downloaded yet"
        else "${"%,d".format(Downloads.done.size)} songs • %.1f GB".format(Locale.US, Downloads.totalBytes / 1_073_741_824.0)
    "library" -> "${"%,d".format(Library.local.size)} songs on this phone • ${"%,d".format(com.andy.jellywave.Analysis.count)} analyzed"
    "look" -> (if (Settings.lightMode) "Light" else "Dark") + " • " + JW.accents.getOrElse(Settings.accent) { JW.accents[0] }.first + " • " +
        (NpThemes.all.firstOrNull { it.id == Settings.npTheme }?.name ?: "Sonicwave") + " player"
    "gestures" -> "Swipe right: ${swipeName(Settings.swipeRight)} • left: ${swipeName(Settings.swipeLeft)}"
    "sharing" -> listOfNotNull(
        if (com.andy.jellywave.privateSession()) "Private session on" else null,
        if (Settings.lfmSession.isNotBlank()) "Last.fm" else null,
        if (Settings.lbToken.isNotBlank()) "ListenBrainz" else null,
        if (Settings.discordWebhook.isNotBlank()) "Discord" else null,
    ).joinToString(" • ").ifEmpty { "Scrobbling, Discord and private listening" }
    "backup" -> com.andy.jellywave.Files.lastBackup()?.let {
        "Backed up automatically • " + DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(it.lastModified()))
    } ?: "Back up, restore and free up space"
    "account" -> Servers.all().size.let { n -> if (n <= 1) "Sign in, add a server or run setup again" else "$n servers • switch, add or sign out" }
    else -> ""
}

private fun swipeName(id: String) = (swipeActions.firstOrNull { it.id == id }?.label ?: "Nothing").lowercase()

@Composable
fun SettingsScreen() {
    val ctx = LocalContext.current
    val nav = LocalNav.current
    fun open(id: String) = nav.push(Route.SettingsPageR(id))
    @Composable fun row(id: String) {
        val p = settingsPages.first { it.id == id }
        CategoryRow(p.icon, p.title, settingsSummary(id)) { open(id) }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        TopBar("Settings")
        AccountCard { open("account") }

        SettingsCard("Listening") {
            row("taste"); row("playback"); row("dj"); row("lyrics")
        }
        SettingsCard("Your music") {
            row("streaming"); row("downloads"); row("library")
        }
        SettingsCard("The app") {
            row("look"); row("gestures"); row("sharing"); row("backup"); row("account")
        }
        UpdatesCard()
        Text(
            "Sonicwave ${BuildConfigInfo.version(ctx)}",
            color = JW.faint, fontSize = 12.sp, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 22.dp, bottom = 40.dp),
        )
    }
}

/** Updates: whether Sonicwave keeps itself up to date, what's happening now, and the button to install. */
@Composable
private fun UpdatesCard() {
    val ctx = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    SettingsCard("Updates") {
        SwitchRow(
            "Keep Sonicwave up to date",
            "Checks for a new version a few times a day and downloads it, ready to install.",
            com.andy.jellywave.Settings.autoUpdate,
        ) { com.andy.jellywave.Settings.autoUpdate = it }
        val ready = com.andy.jellywave.Updater.ready
        val status = com.andy.jellywave.Updater.status
        if (ready != null) {
            ClickRow("Install build $ready", status.ifBlank { "Ready to install" }) { com.andy.jellywave.Updater.install(ctx) }
        } else {
            ClickRow(
                if (com.andy.jellywave.Updater.checking) "Checking for updates…" else "Check for updates",
                status.ifBlank { "You have build ${com.andy.jellywave.Updater.currentBuild(ctx)}" },
            ) { scope.launch { com.andy.jellywave.Updater.check(ctx, manual = true) } }
        }
        ClickRow("Share the error log", "What went wrong the last times a song couldn't play, to send to the developer") {
            com.andy.jellywave.ShareCard.shareText(ctx, "Sonicwave build ${com.andy.jellywave.Updater.currentBuild(ctx)} playback errors\n\n" + com.andy.jellywave.PlayErrors.text())
        }
        com.andy.jellywave.Updater.progress?.let { p ->
            androidx.compose.material3.LinearProgressIndicator(
                progress = { p }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), color = JW.accent,
            )
        }
    }
}

/** Who you are and which server, at the top of Settings. */
@Composable
private fun AccountCard(onClick: () -> Unit) {
    Row(
        Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(JW.surface)
            .clickable(onClick = onClick).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val name = Settings.userName.ifBlank { if (Server.signedIn) "Signed in" else "Not signed in" }
        Box(Modifier.size(48.dp).clip(CircleShape).background(JW.accent), contentAlignment = Alignment.Center) {
            Text(name.take(1).uppercase(), color = Color.Black, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(name, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (Server.signedIn) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ServerLogo(Server.kind, Modifier.size(14.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(Settings.serverName.ifBlank { Server.label }, color = JW.dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(
                    when {
                        Library.syncing -> "Syncing…"
                        Library.syncError != null -> "Last sync failed"
                        Library.lastSync > 0 -> "${"%,d".format(Library.remote.size)} songs • synced " +
                            DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(Library.lastSync))
                        else -> "Not synced yet"
                    },
                    color = if (Library.syncError != null) Color(0xFFFF6B6B) else JW.faint, fontSize = 12.sp,
                )
            } else {
                Text("Only songs on this phone and downloads. Tap to sign in.", color = JW.dim, fontSize = 13.sp)
            }
        }
        if (Server.signedIn) {
            if (Library.syncing) CircularProgressIndicator(Modifier.padding(12.dp).size(22.dp), strokeWidth = 2.dp)
            else IconButton(onClick = { Library.sync(showToast = true) }, enabled = !Settings.offline) { Icon(Icons.Rounded.Sync, "Sync now", tint = JW.dim) }
        }
    }
}

@Composable
private fun SettingsCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Text(title, color = JW.dim, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 28.dp, top = 18.dp, bottom = 6.dp))
    Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(JW.surface).padding(vertical = 4.dp), content = content)
}

@Composable
private fun CategoryRow(icon: ImageVector, title: String, summary: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(38.dp).clip(CircleShape).background(JW.accent.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = JW.accent, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            if (summary.isNotEmpty()) Text(summary, color = JW.dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = JW.faint)
    }
}

/** A grey explanation under some settings. */
@Composable
private fun Note(text: String) {
    Text(text, color = JW.faint, fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
}

/** One topic's page (opened from the main Settings page). */
@Composable
fun SettingsPage(id: String) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        TopBar(settingsPages.firstOrNull { it.id == id }?.title ?: "Settings")
        when (id) {
            "account" -> AccountSettings()
            "taste" -> TasteSettings()
            "playback" -> PlaybackSettings()
            "dj" -> DjSettings()
            "lyrics" -> LyricsSettings()
            "streaming" -> StreamingSettings()
            "downloads" -> DownloadSettings()
            "library" -> LibrarySettings()
            "look" -> LookSettings()
            "gestures" -> GestureSettings()
            "sharing" -> SharingSettings()
            "backup" -> BackupSettings()
        }
        Spacer(Modifier.height(40.dp))
    }
}

@Composable
private fun AccountSettings() {
    val scope = rememberCoroutineScope()
    val accounts = remember(Servers.version, Settings.serverAccount, Settings.server) { Servers.all() }
    var removing by remember { mutableStateOf<ServerAccount?>(null) }
    if (Server.signedIn) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ServerLogo(Server.kind, Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("${Server.label} • signed in as ${Settings.userName}", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
            Text(listOf(Settings.serverName, Settings.server).filter { it.isNotBlank() }.joinToString(" • "), color = JW.dim, fontSize = 13.sp)
            Text(
                when {
                    Library.syncing -> "Syncing…"
                    Library.syncError != null -> "Last sync failed: ${Library.syncError}"
                    Library.lastSync > 0 -> "${"%,d".format(Library.remote.size)} songs • synced ${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(Library.lastSync))}"
                    else -> "Not synced yet"
                },
                color = if (Library.syncError != null) Color(0xFFFF6B6B) else JW.dim,
                fontSize = 13.sp,
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = { Library.sync(showToast = true) }, enabled = !Library.syncing && !Settings.offline) { Text("Sync now") }
                OutlinedButton(onClick = { Servers.active()?.let { removing = it } ?: scope.launch { Servers.signOut() } }) { Text("Sign out") }
            }
        }
    } else {
        Note("Not signed in to a media server. Only songs on this phone and downloads are shown.")
    }
    val others = accounts.filter { it.id != Settings.serverAccount || !Server.signedIn }
    if (others.isNotEmpty()) Section("Other servers")
    others.forEach { a ->
        Row(Modifier.fillMaxWidth().clickable { Servers.switchTo(a) }.padding(start = 20.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            ServerLogo(a.kind, Modifier.size(28.dp))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("Switch to ${a.title}", fontSize = 16.sp)
                Text("${a.kind.label} • ${a.userName}", color = JW.dim, fontSize = 13.sp)
            }
            TextButton(onClick = { removing = a }) { Text("Remove", color = JW.dim) }
        }
    }
    Section("Set up")
    ClickRow("Add a server", "Jellyfin, Emby or Plex") { Setup.add() }
    ClickRow("Run setup again", "Pick a server, sign in, then choose your genres and artists") { Setup.start() }
    removing?.let { a ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Sign out of ${a.title}?") },
            text = { Text("Its songs leave your library. Downloads stay on the phone and come back if you sign in to this server again.") },
            confirmButton = { TextButton(onClick = { removing = null; scope.launch { Servers.remove(a) } }) { Text("Sign out") } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun TasteSettings() {
    val ctx = LocalContext.current
    val nav = LocalNav.current
    val importer = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runCatching { com.andy.jellywave.Files.importM3u(ctx, uri) }.onSuccess { (name, tracks, missed) ->
            if (tracks.isEmpty()) Library.toast("No songs from that playlist are in your library")
            else { Library.createPlaylist(name, tracks.map { it.key }); Library.toast("Imported $name: ${tracks.size} songs" + if (missed > 0) ", $missed not found" else "") }
        }.onFailure { Library.toast("Import failed: ${it.message}") }
    }
    if (Server.signedIn) {
        ClickRow("Genres and artists you like", com.andy.jellywave.TasteProfile.describe()) { com.andy.jellywave.TasteProfile.edit() }
    }
    ClickRow("What Sonicwave has learned", com.andy.jellywave.YourTaste.describe()) { nav.push(Route.TasteR) }
    Note("Sonicwave learns from what you play, skip, like and thumbs-down. It shapes the DJ, your mixes and radio.")
    Section("Bring your music over")
    ClickRow("Import from other apps", "Plays, liked songs and playlists from Spotify, YouTube Music, Apple Music, Deezer, Last.fm and more") { nav.push(Route.ImportR) }
    ClickRow("Import a playlist file", "An .m3u playlist, matched to songs in your library") { importer.launch(arrayOf("audio/x-mpegurl", "audio/mpegurl", "application/vnd.apple.mpegurl", "*/*")) }
}

@Composable
private fun PlaybackSettings() {
    val nav = LocalNav.current
    Section("Between songs")
    ChoiceRow(
        "Crossfade",
        listOf(0 to "Off: songs play back to back, no gap", 2 to "2 seconds", 4 to "4 seconds", 6 to "6 seconds", 8 to "8 seconds", 10 to "10 seconds", 12 to "12 seconds"),
        Settings.crossfadeSec,
    ) { Settings.crossfadeSec = it }
    if (Settings.crossfadeSec > 0) {
        SwitchRow("Crossfade inside an album", "Off keeps albums and live sets seamless", Settings.crossfadeSameAlbum) { Settings.crossfadeSameAlbum = it }
    }
    AutomixOptions()

    Section("Volume")
    SwitchRow("Even out loudness", "Keeps every song about as loud as the one before", Settings.replayGain) { Settings.replayGain = it }
    if (Settings.replayGain) {
        ChoiceRow(
            "Even out by",
            listOf(0 to "Song: every song equally loud", 1 to "Album: keeps an album's quiet and loud songs as made"),
            Settings.rgMode,
        ) { Settings.rgMode = it }
        var pre by remember { mutableFloatStateOf(Settings.rgPreamp) }
        Column(Modifier.padding(horizontal = 20.dp)) {
            Text("Boost or cut: %+.1f dB".format(Locale.US, pre), color = JW.dim, fontSize = 13.sp)
            Slider(pre, { pre = Math.round(it * 2) / 2f }, valueRange = -10f..10f, onValueChangeFinished = { Settings.rgPreamp = pre })
        }
    }
    ChoiceRow("Volume level", listOf(3 to "Loud", 0 to "Normal", -5 to "Quiet"), Settings.rgLevel) { Settings.rgLevel = it }
    SwitchRow("Skip silence", "Cuts silent gaps inside songs", Settings.skipSilence) { PlayerUi.setSkipSilence(it) }

    Section("Equalizer and output")
    ClickRow("Equalizer", if (Eq.enabled) "On • ${Settings.eqPreset}" else "Off") { nav.push(Route.EqR) }
    // A browser can't hand songs to a USB DAC untouched: the web version leaves this out.
    if (!com.andy.jellywave.WebHost.isWeb) SwitchRow(
        "Bit-perfect USB output",
        "Sends songs to a USB DAC untouched (Android 14+). EQ, leveling and crossfade pause while it's plugged in." +
            com.andy.jellywave.BitPerfect.status.let { if (it.isNotEmpty()) "\n$it" else "" },
        Settings.bitPerfect,
    ) {
        Settings.bitPerfect = it
        com.andy.jellywave.Engine.reconfigure?.invoke()
    }

    Section("Queue")
    StringChoiceRow(
        "When the queue runs out",
        listOf("off" to "Stop playing") + com.andy.jellywave.Radio.modes.map { it.id to it.title },
        Settings.radioMode,
    ) { com.andy.jellywave.PlayerUi.setRadio(it) }
    SwitchRow("Smart Shuffle", "Slips in a recommended song every few songs when shuffling (marked ✨)", Settings.smartShuffle) { Settings.smartShuffle = it }
    SwitchRow("Pick up where you left off", "Brings back your last queue when you open the app", Settings.resumeOnStart) { Settings.resumeOnStart = it }
}

/**
 * Automix, like Spotify's and Apple Music's: on or off, how songs blend (style and length), how far tempos may be
 * nudged, and whether shuffle, the DJ and radio put songs in an order that mixes. Also opened by holding the
 * Automix button on the player.
 */
@Composable
internal fun AutomixOptions() {
    SwitchRow(
        "Automix",
        "Songs blend beat to beat, like a DJ. Songs that don't match use the crossfade setting (or play back to back).",
        Settings.beatmatch,
    ) { Settings.beatmatch = it }
    if (!Settings.beatmatch) return
    StringChoiceRow("Style", com.andy.jellywave.Automix.styles, Settings.automixStyle) { Settings.automixStyle = it }
    Note(com.andy.jellywave.Automix.styleHelp[Settings.automixStyle].orEmpty())
    ChoiceRow(
        "Blend length",
        listOf(8 to "Short (8 beats, about 4 seconds)", 16 to "Medium (16 beats, about 8 seconds)", 32 to "Long (32 beats, about 16 seconds)"),
        Settings.automixBeats,
    ) { Settings.automixBeats = it }
    SwitchRow(
        "Pick songs that mix",
        "Plays songs next that blend: shuffle, the DJ and radio go in tempo order, and in a playlist a song coming up soon that blends better moves up to play next. Albums play in order.",
        Settings.automixPick,
    ) { Settings.automixPick = it }
    ChoiceRow(
        "Tempo matching",
        listOf(4 to "Gentle: nudge tempo up to 4%", 8 to "Normal: up to 8%", 12 to "Wide: up to 12% (more blends, more audible)"),
        Settings.automixStretch,
    ) { Settings.automixStretch = it }
    SwitchRow("Blend inside an album", "Off keeps albums and live sets exactly as recorded", Settings.crossfadeSameAlbum) { Settings.crossfadeSameAlbum = it }
}

@Composable
private fun DjSettings() {
    val nav = LocalNav.current
    ClickRow("Voice", com.andy.jellywave.DjVoice.describe()) { nav.push(Route.VoiceR) }
    SwitchRow("DJ talks", "Introduces songs and chats between them. Off: the DJ just picks the music.", Settings.djVoice) { Settings.djVoice = it }
    SwitchRow(
        "AI-written lines",
        "Your PC's AI rewrites each line from real facts about the song, so it sounds more natural. Off: built-in lines.",
        Settings.djAi,
    ) { Settings.djAi = it }
    var djName by remember { mutableStateOf(Settings.djName) }
    OutlinedTextField(
        djName,
        { djName = it; Settings.djName = it },
        label = { Text("What the DJ calls you") },
        placeholder = { Text(Settings.userName.ifBlank { "Your name" }) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
    )
    Note("Start the DJ from For You. Leave the name empty and it uses your server name.")
}

@Composable
private fun LyricsSettings() {
    val ctx = LocalContext.current
    var lrcAccess by remember { mutableStateOf(Lyrics.canReadLrcFiles()) }
    LaunchedEffect(Unit) { lrcAccess = Lyrics.canReadLrcFiles() }
    SwitchRow("Find lyrics automatically", "Looks them up online when a song has none, and keeps them for offline", Settings.onlineLyrics) { Settings.onlineLyrics = it }
    SwitchRow("Lyrics on the lock screen", "Shows the current line in the notification", Settings.lockLyrics) { Settings.lockLyrics = it }
    ClickRow(
        if (lrcAccess) "Your own .lrc files: on" else "Use your own .lrc files",
        "Only if you keep .lrc files next to songs on this phone. Android asks for file access.",
    ) {
        val i = Intent(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + ctx.packageName))
        runCatching { ctx.startActivity(i) }
    }
}

@Composable
private fun StreamingSettings() {
    Section("Quality")
    ChoiceRow("On Wi-Fi", qualities, Settings.quality) { Settings.quality = it }
    ChoiceRow("On mobile data", listOf(0 to "Same as Wi-Fi") + qualities.drop(1), Settings.mobileQuality) { Settings.mobileQuality = it }
    SwitchRow("Data saver", "96 kbps on mobile data, and no song analysis", Settings.dataSaver) { Settings.dataSaver = it }
    SwitchRow("Offline mode", "Only songs on this phone and downloads. Nothing streams.", Settings.offline) {
        Settings.offline = it
        if (!it) Library.sync()
    }

    Section("No gaps, no buffering")
    ChoiceRow(
        "Load upcoming songs early",
        listOf(0 to "Off", 1 to "Next song", 3 to "Next 3 songs", 5 to "Next 5 songs", 10 to "Next 10 songs"),
        Settings.preloadCount,
    ) { Settings.preloadCount = it }
    if (Settings.preloadCount > 0) {
        SwitchRow("On mobile data too", "Keeps music going through tunnels and weak signal", Settings.preloadOnMobile) { Settings.preloadOnMobile = it }
    }
    ChoiceRow(
        "Space for streamed songs",
        listOf(256 to "256 MB", 512 to "512 MB", 1024 to "1 GB", 2048 to "2 GB", 4096 to "4 GB", 8192 to "8 GB"),
        Settings.streamCacheMb,
    ) { Settings.streamCacheMb = it }
    SwitchRow(
        "Keep played music",
        "Songs you play stay on this computer (in the space above) and play without internet, even in offline mode.",
        Settings.keepPlayed,
    ) { Settings.keepPlayed = it }
    Note("Streamed songs stay on the phone until this space fills up, so playing them again uses no data.")
}

@Composable
private fun DownloadSettings() {
    Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
        Text("${"%,d".format(Downloads.done.size)} songs downloaded", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Text(
            "%.1f GB on this phone".format(Locale.US, Downloads.totalBytes / 1_073_741_824.0) +
                (if (Downloads.progress.isNotEmpty()) " • ${Downloads.progress.size} downloading" else "") +
                (if (Downloads.waitingForWifi) " • waiting for Wi-Fi" else "") +
                (if (Downloads.moving > 0) " • moving, ${Downloads.moving} left" else ""),
            color = JW.dim, fontSize = 13.sp,
        )
    }
    ChoiceRow(
        "Quality",
        listOf(0 to "Original files (best)") + qualities.drop(1).map { it.first to "${it.second} Opus (smaller)" },
        Settings.downloadQuality,
    ) { Settings.downloadQuality = it }
    val locs = remember(Downloads.done.size, Downloads.moving) { Downloads.locations() }
    var moveTo by remember { mutableStateOf<Downloads.Location?>(null) }
    StringChoiceRow(
        "Save to",
        locs.map { it.id to "${it.label} (%.1f GB free)".format(Locale.US, it.free / 1_073_741_824.0) },
        Downloads.target().id,
    ) { id ->
        Settings.downloadLocation = id
        val to = locs.firstOrNull { it.id == id }
        if (to != null && Downloads.done.isNotEmpty() && Downloads.moving == 0) moveTo = to
    }
    moveTo?.let { to ->
        ClickRow("Move what's already downloaded to ${to.label.lowercase()}", "New downloads go there now. Tap to move the ${Downloads.done.size} songs you already have.") {
            Downloads.moveAll(to)
            moveTo = null
        }
    }
    SwitchRow("Wi-Fi only", "Downloads started on mobile data wait for Wi-Fi", Settings.downloadWifiOnly) { Settings.downloadWifiOnly = it }
    ChoiceRow("At the same time", listOf(1 to "1 song", 2 to "2 songs", 3 to "3 songs", 4 to "4 songs", 5 to "5 songs"), Settings.downloadParallel) { Settings.downloadParallel = it }

    Section("Automatic")
    SwitchRow("Download your favorites", "Keeps hearted songs and albums on the phone after each sync", Settings.autoDlFavorites) {
        Settings.autoDlFavorites = it
        if (it) Library.sync()
    }
    if (Settings.autoDlFavorites) {
        SwitchRow("Only on Wi-Fi", null, Settings.autoDlWifiOnly) { Settings.autoDlWifiOnly = it }
    }
    Note("To keep a server playlist downloaded, open it and tap the pin." + if (locs.size < 2) " Insert an SD card to save downloads there." else "")

    if (Downloads.done.isNotEmpty()) {
        var confirm by remember { mutableStateOf(false) }
        Spacer(Modifier.height(8.dp))
        Text(
            if (confirm) "Tap again to delete every download" else "Delete all downloads",
            color = Color(0xFFFF6B6B), fontSize = 16.sp,
            modifier = Modifier.fillMaxWidth().clickable { if (confirm) { Downloads.deleteAll(); confirm = false } else confirm = true }
                .padding(horizontal = 20.dp, vertical = 12.dp),
        )
    }
}

@Composable
private fun LibrarySettings() {
    // Music files on this computer: the folders to scan.
    Section("Music on this computer")
    val folders = com.andy.jellywave.LocalFolders.folders
    for (f in folders) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Folder, null, tint = JW.dim, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(12.dp))
            Text(f, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            IconButton(onClick = { com.andy.jellywave.LocalFolders.remove(f); Library.scanLocal() }) {
                Icon(Icons.Rounded.Close, "Stop using this folder", tint = JW.dim)
            }
        }
    }
    ClickRow("Add a music folder", "Songs in it (and the folders inside it) join your library, next to your server's") {
        javax.swing.SwingUtilities.invokeLater {
            val chooser = javax.swing.JFileChooser(System.getProperty("user.home")).apply {
                fileSelectionMode = javax.swing.JFileChooser.DIRECTORIES_ONLY
                dialogTitle = "Pick a music folder"
                File(System.getProperty("user.home"), "Music").takeIf { it.isDirectory }?.let { currentDirectory = it }
            }
            if (chooser.showOpenDialog(null) == javax.swing.JFileChooser.APPROVE_OPTION) {
                chooser.selectedFile?.let { com.andy.jellywave.LocalFolders.add(it.absolutePath); Library.scanLocal() }
            }
        }
    }
    if (folders.isNotEmpty()) {
        ClickRow("Scan again", if (Library.scanning) "Scanning…" else "${"%,d".format(Library.local.size)} songs on this computer") { Library.scanLocal() }
    }
    ChoiceRow(
        "Hide audio files shorter than",
        listOf(0 to "Show everything", 15 to "15 seconds", 30 to "30 seconds", 60 to "1 minute", 120 to "2 minutes"),
        Settings.minDurationSec,
    ) { Settings.minDurationSec = it; Library.scanLocal() }
    SwitchRow("Find missing cover art", "Looks up covers online for albums without one", Settings.artLookup) { Settings.artLookup = it }

    // Songs blocked from the player or a song's menu: hidden everywhere here, still on the server.
    Section("Blocked songs")
    val blocked = com.andy.jellywave.Blocked.keys.toList()
    if (blocked.isEmpty()) {
        Note("None. Block a song with the ⊘ button in the player (or a song's menu) to hide it everywhere in Sonicwave without touching your server.")
    } else {
        blocked.forEach { key ->
            val t = Library.get(key)
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(t?.title ?: "A song that's no longer in your library", fontSize = 15.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    if (t != null) Text("${t.artist} • ${t.album}", color = JW.dim, fontSize = 13.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
                TextButton(onClick = { com.andy.jellywave.Blocked.unblock(key) }) { Text("Unblock") }
            }
        }
    }

    Section("Song analysis")
    SwitchRow(
        "Analyze songs on this phone",
        "Measures tempo and energy, so moods and Automix work. ${"%,d".format(com.andy.jellywave.Analysis.count)} done so far.",
        Settings.analyze,
    ) {
        Settings.analyze = it
        if (it) com.andy.jellywave.Analysis.start()
    }
    SwitchRow(
        "Analyze streamed songs too",
        "On Wi-Fi, for songs you queue, play often or like. About 10 MB each from your server.",
        Settings.analyzeStreams,
    ) {
        Settings.analyzeStreams = it
        if (it) com.andy.jellywave.Analysis.start()
    }
}

@Composable
private fun LookSettings() {
    Section("Dark or light")
    ThemeToggle(Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
    Note("Dark is the default. The full-screen player stays dark in both.")

    Section("Color")
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(JW.accents.size) { i ->
            val (name, c) = JW.accents[i]
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable { Settings.accent = i }.padding(4.dp)) {
                Box(
                    Modifier.size(40.dp).clip(CircleShape).background(c)
                        .border(3.dp, if (Settings.accent == i) JW.text else Color.Transparent, CircleShape),
                )
                Text(name, fontSize = 11.sp, color = if (Settings.accent == i) JW.text else JW.dim, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
    SwitchRow("Colors from cover art", "Tints the player to match the album", Settings.dynamicColors) { Settings.dynamicColors = it }

    Section("Screen")
    // Only the web version can keep a screen awake (a computer's own settings decide there).
    if (com.andy.jellywave.WebHost.isWeb) SwitchRow("Keep the screen on", "While music plays and Sonicwave is open, the screen doesn't go dark by itself", Settings.keepScreenOn) { Settings.keepScreenOn = it }

    Section("Player style")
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
    NpThemes.all.firstOrNull { it.id == Settings.npTheme }?.let { th -> Note(th.description) }
    SwitchRow("Visualizer", "The waveform pulses with the music (bars for songs without a waveform)", Settings.visualizer) { Settings.visualizer = it }
    SwitchRow("Cover and play button visualizer", "Bars round the cover and a play button that pulse with the music. Long-press either to turn it on or off.", Settings.vizPulse) { Settings.vizPulse = it }
    SwitchRow("Waveform seek bar", "Shows the shape of the song", Settings.waveform) { Settings.waveform = it }
    SwitchRow("Source icons", "A cloud or check mark next to server songs", Settings.showSourceBadges) { Settings.showSourceBadges = it }
}

@Composable
private fun GestureSettings() {
    val swipeOptions = swipeActions.map { it.id }.zip(swipeActions.map { it.label })
    StringChoiceRow("Swipe a song right", swipeOptions, Settings.swipeRight) { Settings.swipeRight = it }
    StringChoiceRow("Swipe a song left", swipeOptions, Settings.swipeLeft) { Settings.swipeLeft = it }
    Note("Long-press songs to pick several at once. In your playlists and the queue, hold ≡ to drag songs into a new order. Hold the repeat button for more options.")
}

@Composable
private fun SharingSettings() {
    val scope = rememberCoroutineScope()
    val privateOn = com.andy.jellywave.privateSession()
    SwitchRow(
        "Private session",
        if (privateOn) "On for the next few hours: nothing counts toward stats, scrobbles, your server or Discord" else "Listen for 6 hours without it counting anywhere",
        privateOn,
    ) { Settings.privateUntil = if (it) System.currentTimeMillis() + 6 * 3600_000L else 0L }

    Section("Scrobbling")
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
        var expanded by remember { mutableStateOf(false) }
        ClickRow("Connect Last.fm", if (expanded) "Needs your own free API account: last.fm/api/account/create" else "Tap to sign in") { expanded = !expanded }
        if (expanded) {
            var key by remember { mutableStateOf(Settings.lfmKey) }
            var secret by remember { mutableStateOf(Settings.lfmSecret) }
            var user by remember { mutableStateOf("") }
            var pass by remember { mutableStateOf("") }
            Column(Modifier.padding(horizontal = 20.dp)) {
                OutlinedTextField(key, { key = it; Settings.lfmKey = it.trim() }, label = { Text("Last.fm API key") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(secret, { secret = it; Settings.lfmSecret = it.trim() }, label = { Text("Shared secret") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(user, { user = it }, label = { Text("Last.fm username") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(pass, { pass = it }, label = { Text("Password") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                TextButton(enabled = key.isNotBlank() && secret.isNotBlank() && user.isNotBlank() && pass.isNotBlank(), onClick = {
                    scope.launch {
                        try { com.andy.jellywave.Scrobbler.lastfmLogin(user.trim(), pass); Library.toast("Last.fm connected") }
                        catch (e: Exception) { Library.toast(e.message ?: "Last.fm sign-in failed") }
                    }
                }) { Text("Connect") }
            }
        }
    }
    com.andy.jellywave.Scrobbler.lastError?.let { Text("Scrobbling problem: $it (will retry)", color = Color(0xFFFF6B6B), fontSize = 12.sp, modifier = Modifier.padding(horizontal = 20.dp)) }

    Section("Discord")
    var hook by remember { mutableStateOf(Settings.discordWebhook) }
    OutlinedTextField(
        hook, { hook = it; Settings.discordWebhook = it.trim() }, label = { Text("Discord webhook URL") },
        placeholder = { Text("Channel settings → Integrations → Webhooks") }, singleLine = true,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
    )
    SwitchRow("Post what I'm playing", "Each song you play for 30+ seconds goes to that channel. You can also share one from its ⋮ menu.", Settings.discordAuto) { Settings.discordAuto = it }
}

@Composable
private fun BackupSettings() {
    val ctx = LocalContext.current
    val backupLauncher = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) runCatching { com.andy.jellywave.Files.backup(ctx, uri) }.onSuccess { Library.toast("Backup saved") }.onFailure { Library.toast("Backup failed: ${it.message}") }
    }
    val restoreLauncher = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runCatching { com.andy.jellywave.Files.restore(ctx, uri) }.onSuccess { Library.toast("Restored $it settings. Close and reopen Sonicwave.") }.onFailure { Library.toast("Restore failed: ${it.message}") }
    }
    // The daily backup kept on the phone: one tap back to how things were.
    var confirmLast by remember { mutableStateOf(false) }
    val last = remember { com.andy.jellywave.Files.lastBackup() }
    val lastWhen = last?.let { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(it.lastModified())) }
    ClickRow("Restore last backup", lastWhen?.let { "From $it" } ?: "None yet: the first one is made today") {
        if (last != null) confirmLast = true
    }
    ClickRow("Save a backup file", "Settings, playlists, favorites, EQ and listening history") { backupLauncher.launch("sonicwave-backup.json") }
    ClickRow("Restore from a file", "A backup file you saved before") { restoreLauncher.launch(arrayOf("application/json", "*/*")) }
    Note("Sonicwave also backs itself up once a day and keeps the last 5.")
    if (confirmLast) {
        AlertDialog(
            onDismissRequest = { confirmLast = false },
            title = { Text("Restore the backup from $lastWhen?") },
            text = { Text("Settings, playlists, favorites, EQ, listening history and what Sonicwave learned about your taste go back to how they were then.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmLast = false
                    runCatching { com.andy.jellywave.Files.restoreLast() }
                        .onSuccess { Library.toast("Restored. Close and reopen Sonicwave.") }
                        .onFailure { Library.toast("Restore failed: ${it.message}") }
                }) { Text("Restore") }
            },
            dismissButton = { TextButton(onClick = { confirmLast = false }) { Text("Cancel") } },
        )
    }

    Section("Storage")
    var cacheMb by remember { mutableStateOf(-1f) }
    LaunchedEffect(Unit) {
        cacheMb = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            (ctx.cacheDir.walk().sumOf { if (it.isFile) it.length() else 0L } + java.io.File(ctx.filesDir, "wave").walk().sumOf { if (it.isFile) it.length() else 0L } +
                com.andy.jellywave.Preload.usedBytes()) / 1048576f
        }
    }
    ClickRow("Clear cache", if (cacheMb >= 0) "%.0f MB of covers, waveforms and streamed songs. Downloads stay.".format(Locale.US, cacheMb) else null) {
        ctx.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
        java.io.File(ctx.filesDir, "wave").deleteRecursively()
        com.andy.jellywave.Preload.clear()
        cacheMb = 0f
        Library.toast("Cache cleared")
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
    var freqs by remember { mutableStateOf(Eq.freqs.toList()) }
    var qs by remember { mutableStateOf(Eq.qs.toList()) }
    var headroom by remember { mutableStateOf(Eq.autoHeadroom) }
    var width by remember { mutableFloatStateOf(Eq.width) }
    var crossfeed by remember { mutableStateOf(Eq.crossfeed) }
    var editing by remember { mutableStateOf<Int?>(null) }

    fun push(save: Boolean) {
        Eq.enabled = enabled
        Eq.bands = bands.toFloatArray()
        Eq.freqs = freqs.toFloatArray()
        Eq.qs = qs.toFloatArray()
        Eq.autoHeadroom = headroom
        Eq.width = width
        Eq.crossfeed = crossfeed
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
            "Sonicwave's own EQ, the same on speakers, wired and Bluetooth. Tap a band's number to move it or make it wider or narrower.",
            color = JW.dim, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp),
        )
        // What you actually hear: every band, bass, treble and the headphone correction together.
        // Your bands (the bright line, a dot on each band) and the headphone correction under it (dashed), apart so
        // the sliders match the line they move.
        val curve = remember(tick, enabled, bands, bass, treble, freqs, qs) { Eq.responseDb(EqGraph.grid, correction = false) }
        val correction = remember(tick, com.andy.jellywave.AutoEq.profile, com.andy.jellywave.AutoEq.enabled) {
            com.andy.jellywave.AutoEq.profile?.takeIf { com.andy.jellywave.AutoEq.enabled }?.let { Eq.responseDb(EqGraph.grid, eq = false) }
        }
        EqGraph(curve, correction, if (enabled) freqs else emptyList(), Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().height(150.dp))
        if (correction != null) {
            Text(
                "Bright line: your EQ.  Dashed: headphone correction for ${com.andy.jellywave.AutoEq.profile?.name}.",
                color = JW.faint, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 20.dp),
            )
        }
        HeadphoneCorrectionCard()
        val ctx = LocalContext.current
        val importer = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            runCatching {
                val text = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) }
                val name = runCatching {
                    ctx.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
                }.getOrNull()?.substringBeforeLast('.')?.removeSuffix(" ParametricEQ")?.ifBlank { null } ?: "Your EQ file"
                com.andy.jellywave.AutoEqFormat.parseParametric(name, "your file", text)
            }.onSuccess { p ->
                if (p == null) Library.toast("No EQ filters in that file. It needs lines like \"Filter 1: ON PK Fc 105 Hz Gain 3.1 dB Q 0.7\".")
                else { com.andy.jellywave.AutoEq.use(p); tick++; Library.toast("Using ${p.name} (${p.filters.size} filters)") }
            }.onFailure { Library.toast("Couldn't read that file: ${it.message}") }
        }
        val nav = LocalNav.current
        Text(
            "Tune to your room (for speakers)",
            color = JW.accent, fontSize = 13.sp,
            modifier = Modifier.padding(horizontal = 16.dp).clip(RoundedCornerShape(8.dp))
                .clickable { nav.push(Route.RoomTuneR) }.padding(horizontal = 4.dp, vertical = 6.dp),
        )
        Text(
            "Import an EQ file (AutoEQ, EqualizerAPO, Wavelet)",
            color = JW.accent, fontSize = 13.sp,
            modifier = Modifier.padding(horizontal = 16.dp).clip(RoundedCornerShape(8.dp))
                .clickable { importer.launch(arrayOf("text/plain", "*/*")) }.padding(horizontal = 4.dp, vertical = 6.dp),
        )
        Spacer(Modifier.height(10.dp))
        // Presets by kind: genres, sounds, fixes, then your own. Each one fits 10 or 32 bands.
        val groups = listOf("Genre" to "Genres", "Sound" to "Sounds", "Fix" to "Fixes")
        val rows = groups.map { (g, title) -> title to Eq.builtIn.filter { it.group == g }.map { it.name to it.values } } +
            (if (customs.isNotEmpty()) listOf("Yours" to customs.entries.map { it.key to it.value }) else emptyList())
        rows.forEach { (title, list) ->
            Text(title, color = JW.faint, fontSize = 12.sp, modifier = Modifier.padding(start = 20.dp, top = 6.dp, bottom = 2.dp))
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(list, key = { title + it.first }) { (name, values) ->
                    FilterChip(
                        selected = preset == name,
                        onClick = {
                            preset = name
                            bands = Eq.presetFor(values, bands.size).toList()
                            enabled = true
                            push(true)
                        },
                        label = { Text(name) },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = JW.accent.copy(alpha = 0.22f), selectedLabelColor = JW.text),
                    )
                }
            }
        }
        // 10 bands an octave apart, 15 two-thirds of one, or 31 a third (the ISO standard pro graphic EQs use).
        Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Bands", fontSize = 15.sp, modifier = Modifier.padding(end = 4.dp))
            Eq.bandCounts.forEach { n ->
                FilterChip(
                    selected = bands.size == n,
                    onClick = {
                        if (bands.size != n) {
                            val to = Eq.defaultFreqsFor(n)
                            bands = Eq.resample(bands.toFloatArray(), freqs.toFloatArray(), to).map { Math.round(it * 2) / 2f }
                            freqs = to.toList()
                            qs = List(n) { Eq.defaultQ(n) }
                            push(true)
                        }
                    },
                    label = { Text("$n") },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = JW.accent.copy(alpha = 0.22f), selectedLabelColor = JW.text),
                )
            }
        }

        val defaults = remember(bands.size) { Eq.defaultFreqsFor(bands.size) }
        val defaultQ = Eq.defaultQ(bands.size)
        fun setBand(i: Int, nv: Float) {
            bands = bands.toMutableList().also { it[i] = Math.round(nv * 2) / 2f }
            preset = "Custom"
            if (!enabled) enabled = true
            push(false)
        }
        Column(Modifier.padding(horizontal = 12.dp).alphaIf(!enabled)) {
            run {
                // Upright sliders side by side (scrolling sideways when they don't fit); tap a number to fine-tune.
                androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
                val col = maxOf(38.dp, maxWidth / bands.size)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 4.dp)) {
                    bands.forEachIndexed { i, v ->
                        val moved = abs(freqs[i] - defaults[i]) > 0.5f || abs(qs[i] - defaultQ) > 0.01f
                        Column(Modifier.width(col), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(if (v == 0f) "0" else "%+.0f".format(Locale.US, v), fontSize = 10.sp, color = if (v != 0f) JW.text else JW.faint)
                            VerticalSlider(v, { setBand(i, it) }, { push(true) }, Modifier.height(190.dp).width(col))
                            Text(
                                Eq.freqLabel(freqs[i]), fontSize = 10.sp, color = if (moved) JW.accent else JW.dim, maxLines = 1,
                                modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { editing = i }.padding(vertical = 6.dp, horizontal = 2.dp),
                            )
                        }
                    }
                }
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

        val guard = remember(tick, enabled, bands, bass, treble, preamp, freqs, qs, headroom, com.andy.jellywave.AutoEq.profile, com.andy.jellywave.AutoEq.enabled) { Eq.guardDb() }
        SwitchRow(
            "Prevent clipping",
            if (!headroom) "Off: big boosts can distort on loud songs."
            else if (guard < -0.05f) "Turning everything down by %.1f dB so your boosts never distort.".format(Locale.US, -guard)
            else "Nothing is boosted past full volume right now.",
            headroom,
        ) { headroom = it; push(true) }
        Column(Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) {
            Text("Stereo width: " + when { width < 0.05f -> "mono"; abs(width - 1f) < 0.05f -> "as recorded"; width < 1f -> "narrower"; else -> "wider" }, fontSize = 16.sp)
            Slider(width, { width = Math.round(it * 20) / 20f; push(false) }, valueRange = 0f..2f, onValueChangeFinished = { push(true) })
        }
        SwitchRow(
            "Crossfeed",
            "For headphones: blends a little of each side into the other, like speakers in a room. Easier on the ears with old hard-panned recordings.",
            crossfeed,
        ) { crossfeed = it; push(true) }

        editing?.let { i ->
            EqBandDialog(
                i, freqs[i], qs[i], bands[i],
                onChange = { f, q, g ->
                    freqs = freqs.toMutableList().also { it[i] = f }
                    qs = qs.toMutableList().also { it[i] = q }
                    if (g != bands[i]) { bands = bands.toMutableList().also { it[i] = g }; preset = "Custom" }
                    if (!enabled) enabled = true
                    push(false)
                },
                onReset = {
                    freqs = freqs.toMutableList().also { it[i] = Eq.defaultFreqsFor(bands.size)[i] }
                    qs = qs.toMutableList().also { it[i] = Eq.defaultQ(bands.size) }
                    push(true)
                },
                onDone = { editing = null; push(true) },
            )
        }

        var naming by remember { mutableStateOf(false) }
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = {
                val n = bands.size
                bands = List(n) { 0f }; bass = 0f; treble = 0f; preamp = 0f; preset = "Flat"
                freqs = Eq.defaultFreqsFor(n).toList(); qs = List(n) { Eq.defaultQ(n) }; push(true)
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

/** The EQ's response curve: -15 to +15 dB, 20 Hz to 20 kHz, with a dot on each band. */
internal object EqGraph {
    val grid = FloatArray(120) { (20.0 * Math.pow(1000.0, it / 119.0)).toFloat() }
    fun x(f: Float, w: Float) = (kotlin.math.ln(f / 20f) / kotlin.math.ln(1000f) * w)
}

@Composable
internal fun EqGraph(curve: FloatArray, correction: FloatArray?, bandFreqs: List<Float>, modifier: Modifier) {
    val accent = JW.accent
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val label = androidx.compose.ui.text.TextStyle(color = JW.faint, fontSize = 10.sp)
    val ink = JW.text
    androidx.compose.foundation.Canvas(modifier.clip(RoundedCornerShape(14.dp)).background(JW.surface)) {
        val w = size.width
        val h = size.height
        val range = 15f
        fun y(db: Float) = h / 2 - db.coerceIn(-range, range) / range * (h / 2 - 8f)
        for (db in listOf(-12f, -6f, 6f, 12f)) drawLine(ink.copy(alpha = 0.05f), androidx.compose.ui.geometry.Offset(0f, y(db)), androidx.compose.ui.geometry.Offset(w, y(db)))
        drawLine(ink.copy(alpha = 0.14f), androidx.compose.ui.geometry.Offset(0f, y(0f)), androidx.compose.ui.geometry.Offset(w, y(0f)))
        for ((f, t) in listOf(100f to "100", 1000f to "1k", 10_000f to "10k")) {
            val xx = EqGraph.x(f, w)
            drawLine(ink.copy(alpha = 0.05f), androidx.compose.ui.geometry.Offset(xx, 0f), androidx.compose.ui.geometry.Offset(xx, h))
            drawText(measurer, t, androidx.compose.ui.geometry.Offset(xx + 4f, h - 30f), label)
        }
        drawText(measurer, "+12", androidx.compose.ui.geometry.Offset(6f, y(12f) - 14f), label)
        drawText(measurer, "-12", androidx.compose.ui.geometry.Offset(6f, y(-12f) - 14f), label)
        if (correction != null) {
            val c = androidx.compose.ui.graphics.Path()
            correction.forEachIndexed { i, db -> val xx = i / (correction.size - 1f) * w; if (i == 0) c.moveTo(xx, y(db)) else c.lineTo(xx, y(db)) }
            drawPath(c, ink.copy(alpha = 0.4f), style = androidx.compose.ui.graphics.drawscope.Stroke(
                width = 1.5.dp.toPx(), pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(10f, 8f)),
            ))
        }
        val line = androidx.compose.ui.graphics.Path()
        val fill = androidx.compose.ui.graphics.Path()
        curve.forEachIndexed { i, db ->
            val xx = i / (curve.size - 1f) * w
            if (i == 0) { line.moveTo(xx, y(db)); fill.moveTo(xx, y(0f)); fill.lineTo(xx, y(db)) } else { line.lineTo(xx, y(db)); fill.lineTo(xx, y(db)) }
        }
        fill.lineTo(w, y(0f)); fill.close()
        drawPath(fill, accent.copy(alpha = 0.16f))
        drawPath(line, accent, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.5.dp.toPx()))
        for (f in bandFreqs) {
            val xx = EqGraph.x(f, w)
            val idx = (xx / w * (curve.size - 1)).roundToInt().coerceIn(0, curve.size - 1)
            drawCircle(accent, 3.5.dp.toPx(), androidx.compose.ui.geometry.Offset(xx, y(curve[idx])))
        }
    }
}

/** One band, fully adjustable: where it sits, how wide it is, and how much it lifts or cuts. */
@Composable
private fun EqBandDialog(i: Int, freq: Float, q: Float, gain: Float, onChange: (Float, Float, Float) -> Unit, onReset: () -> Unit, onDone: () -> Unit) {
    // Frequency and width move on log scales (20 Hz–20 kHz, Q 0.3–8), so the sliders feel even.
    fun fToT(f: Float) = (kotlin.math.ln(f / 20f) / kotlin.math.ln(1000f)).coerceIn(0f, 1f)
    fun tToF(t: Float) = (20f * Math.pow(1000.0, t.toDouble()).toFloat()).let { if (it < 1000f) Math.round(it).toFloat() else Math.round(it / 10f) * 10f }
    fun qToT(v: Float) = (kotlin.math.ln(v / 0.3f) / kotlin.math.ln(8f / 0.3f)).coerceIn(0f, 1f)
    fun tToQ(t: Float) = (0.3f * Math.pow((8f / 0.3f).toDouble(), t.toDouble()).toFloat()).let { Math.round(it * 100f) / 100f }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text("Band ${i + 1}") },
        text = {
            Column {
                Text("Frequency: ${Eq.freqLabel(freq)}${if (freq < 1000f) " Hz" else "Hz"}", fontSize = 15.sp)
                Slider(fToT(freq), { onChange(tToF(it), q, gain) })
                Text("Width: Q %.2f (%s)".format(Locale.US, q, when { q < 0.8f -> "wide"; q < 2f -> "medium"; else -> "narrow" }), fontSize = 15.sp, modifier = Modifier.padding(top = 6.dp))
                Slider(qToT(q), { onChange(freq, tToQ(it), gain) })
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                    Text("Gain: %+.1f dB".format(Locale.US, gain), fontSize = 15.sp, modifier = Modifier.weight(1f))
                    TextButton(onClick = { onChange(freq, q, (Math.round((gain - 0.1f) * 10) / 10f).coerceAtLeast(-12f)) }) { Text("−0.1") }
                    TextButton(onClick = { onChange(freq, q, (Math.round((gain + 0.1f) * 10) / 10f).coerceAtMost(12f)) }) { Text("+0.1") }
                }
                Slider(gain, { onChange(freq, q, Math.round(it * 2) / 2f) }, valueRange = -12f..12f)
            }
        },
        confirmButton = { TextButton(onClick = onDone) { Text("Done") } },
        dismissButton = { TextButton(onClick = onReset) { Text("Reset band") } },
    )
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
    val room = profile?.source == "measured in your room"
    Column(
        Modifier.padding(horizontal = 16.dp, vertical = 10.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(JW.surface2)
            .clickable { nav.push(if (speaker || room) Route.RoomTuneR else Route.AutoEqR) }.padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (speaker || room) "Room correction" else "Headphone correction", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    when {
                        speaker && profile != null -> "${profile.name} • ${profile.source}"
                        speaker -> "Tap to tune the phone speaker to your room."
                        profile == null -> "Pick your headphones for $route to make them sound neutral (AutoEQ)."
                        else -> "${profile.name} • ${profile.source}"
                    },
                    color = JW.dim, fontSize = 13.sp,
                )
            }
            if (profile != null) {
                Switch(on, { com.andy.jellywave.AutoEq.setEnabled(it); tick++ })
            }
        }
        if (profile != null) {
            Text("For $route. Runs before your EQ, so set your taste on top. Tap to change.", color = JW.faint, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

/** A slider standing up (for the 32-band EQ): drag up to boost, down to cut. */
@Composable
private fun VerticalSlider(value: Float, onChange: (Float) -> Unit, onDone: () -> Unit, modifier: Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Slider(
            value, onChange, valueRange = -12f..12f, onValueChangeFinished = onDone,
            modifier = Modifier
                .graphicsLayer { rotationZ = 270f; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0f) }
                .layout { measurable, constraints ->
                    val placeable = measurable.measure(
                        androidx.compose.ui.unit.Constraints(
                            minWidth = constraints.minHeight, maxWidth = constraints.maxHeight,
                            minHeight = constraints.minWidth, maxHeight = constraints.maxWidth,
                        ),
                    )
                    layout(placeable.height, placeable.width) { placeable.place(-placeable.width, 0) }
                }
                .fillMaxSize(),
        )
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
