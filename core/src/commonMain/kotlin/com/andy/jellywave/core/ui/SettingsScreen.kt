package com.andy.jellywave.core.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.andy.jellywave.core.AppState
import com.andy.jellywave.core.EqSettings
import com.andy.jellywave.core.ServerAccount
import kotlin.math.roundToInt

private val qualities = listOf(0 to "Original files", 320 to "320 kbps", 256 to "256 kbps", 192 to "192 kbps", 128 to "128 kbps", 96 to "96 kbps")

@Composable
fun SettingsScreen(app: AppState, nav: Nav) {
    var removing by remember { mutableStateOf<ServerAccount?>(null) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        TopBar("Settings", nav)
        SectionTitle("Servers")
        val a = app.active
        if (a != null) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                Text("${a.kind.label} • ${a.userName}", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text(listOf(a.serverName, a.url).filter { it.isNotBlank() }.joinToString(" • "), color = JW.dim, fontSize = 13.sp)
                Text(
                    when {
                        app.syncing -> "Syncing…"
                        app.syncError != null -> "Last sync failed: ${app.syncError}"
                        else -> "${app.tracks.size} songs"
                    },
                    color = if (app.syncError != null) JW.error else JW.dim, fontSize = 13.sp,
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = { app.sync() }, enabled = !app.syncing) { Text("Sync now") }
                    OutlinedButton(onClick = { removing = a }) { Text("Sign out") }
                }
            }
        } else {
            Text("Not signed in to a server.", color = JW.dim, modifier = Modifier.padding(horizontal = 16.dp))
        }
        app.accounts.filter { it.id != a?.id }.forEach { o ->
            Row(Modifier.fillMaxWidth().clickable { app.switchTo(o) }.padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Switch to ${o.title}", fontSize = 15.sp)
                    Text("${o.kind.label} • ${o.userName}", color = JW.dim, fontSize = 13.sp)
                }
                TextButton(onClick = { removing = o }) { Text("Remove", color = JW.dim) }
            }
        }
        ClickRow("Add a server", "Jellyfin, Emby or Plex") { nav.go(Screen.AddServer) }

        SectionTitle("Your music")
        ClickRow("Your stats and Wrapped", "Top songs, artists and when you listen") { nav.go(Screen.Stats) }
        ClickRow("Import listening history", "Plays, liked songs and playlists from Spotify, YouTube Music, Apple Music, Deezer, Last.fm and more") { nav.go(Screen.Import) }

        SectionTitle("Playback")
        ChoiceRow("Streaming quality", qualities, app.quality) { app.changeQuality(it) }
        if (app.player.engine.supportsCrossfade) {
            ChoiceRow("Crossfade", listOf(0 to "Off (gapless)", 2 to "2 seconds", 4 to "4 seconds", 6 to "6 seconds", 8 to "8 seconds", 12 to "12 seconds"), app.crossfade) { app.changeCrossfade(it) }
        }
        if (app.player.engine.supportsEq) {
            ClickRow("Equalizer", if (app.eq.enabled) "On" else "Off") { nav.go(Screen.Equalizer) }
        }
        SwitchRow("Find lyrics online", "Looks on LRCLIB when the server has no timed lyrics.", app.onlineLyrics) { app.changeOnlineLyrics(it) }

        SectionTitle("About")
        Text("Sonicwave for ${app.platform.name}", color = JW.dim, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp))
        Spacer(Modifier.height(32.dp))
    }
    removing?.let { r ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Sign out of ${r.title}?") },
            text = { Text("Its songs leave your library on this device.") },
            confirmButton = { TextButton(onClick = { removing = null; app.removeAccount(r) }) { Text("Sign out") } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun ClickRow(title: String, subtitle: String?, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(title, fontSize = 16.sp)
        if (subtitle != null) Text(subtitle, color = JW.dim, fontSize = 13.sp)
    }
}

@Composable
private fun SwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp)
            Text(subtitle, color = JW.dim, fontSize = 13.sp)
        }
        Switch(checked, onChange)
    }
}

@Composable
private fun ChoiceRow(title: String, options: List<Pair<Int, String>>, value: Int, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Column(Modifier.fillMaxWidth().clickable { open = true }.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(title, fontSize = 16.sp)
            Text(options.firstOrNull { it.first == value }?.second ?: "", color = JW.accent, fontSize = 13.sp)
        }
        DropdownMenu(open, { open = false }) {
            options.forEach { (v, label) -> DropdownMenuItem(text = { Text(label) }, onClick = { open = false; onPick(v) }) }
        }
    }
}

@Composable
fun EqualizerScreen(app: AppState, nav: Nav) {
    val eq = app.eq
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        TopBar("Equalizer", nav) { Switch(eq.enabled, { app.changeEq(eq.copy(enabled = it)) }, Modifier.padding(end = 12.dp)) }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            EqSettings.presets.keys.take(6).forEach { name ->
                FilterChip(selected = eq.bands == EqSettings.presets[name], onClick = { app.changeEq(eq.copy(enabled = true, bands = EqSettings.presets.getValue(name))) }, label = { Text(name, fontSize = 12.sp) })
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            EqSettings.presets.keys.drop(6).forEach { name ->
                FilterChip(selected = eq.bands == EqSettings.presets[name], onClick = { app.changeEq(eq.copy(enabled = true, bands = EqSettings.presets.getValue(name))) }, label = { Text(name, fontSize = 12.sp) })
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth().height(260.dp).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            eq.bands.forEachIndexed { i, g ->
                Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text((if (g > 0) "+" else "") + ((g * 10).roundToInt() / 10f).toString(), fontSize = 11.sp, color = JW.dim)
                    VerticalSlider(g, { v -> app.changeEq(eq.copy(enabled = true, bands = eq.bands.toMutableList().also { it[i] = v })) }, Modifier.weight(1f))
                    Text(EqSettings.labels[i], fontSize = 11.sp, color = JW.dim)
                }
            }
        }
        Column(Modifier.padding(16.dp)) {
            Text("Preamp ${((eq.preamp * 10).roundToInt() / 10f)} dB", color = JW.dim, fontSize = 13.sp)
            Slider(eq.preamp, { app.changeEq(eq.copy(preamp = it)) }, valueRange = -12f..6f)
        }
    }
}

/** A Material slider turned on its side, -12 to +12 dB. */
@Composable
private fun VerticalSlider(value: Float, onChange: (Float) -> Unit, modifier: Modifier) {
    Slider(
        value, onChange, valueRange = -12f..12f,
        modifier = modifier
            .graphicsLayer { rotationZ = 270f }
            .layout { measurable, constraints ->
                val p = measurable.measure(Constraints(minWidth = constraints.maxHeight, maxWidth = constraints.maxHeight, minHeight = 0, maxHeight = constraints.maxWidth))
                layout(p.height, p.width) { p.place(-(p.width - p.height) / 2, (p.width - p.height) / 2) }
            }
            .width(48.dp),
    )
}
