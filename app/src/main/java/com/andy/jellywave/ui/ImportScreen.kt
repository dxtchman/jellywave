package com.andy.jellywave.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.andy.jellywave.History
import com.andy.jellywave.Library
import com.andy.jellywave.Server
import com.andy.jellywave.ServerKind
import com.andy.jellywave.Settings
import com.andy.jellywave.mix.ImportBatch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class Service(val name: String, val how: String, val url: String)

private val services = listOf(
    Service("Spotify", "Account → Privacy → Download your data. Tick Extended streaming history (every play; can take a few days) and Account data (liked songs and playlists). Pick the .zip you're sent, as it is.", "https://www.spotify.com/account/privacy/"),
    Service("YouTube Music", "Google Takeout: choose only YouTube and YouTube Music, and set the history format to JSON. Pick the .zip.", "https://takeout.google.com/"),
    Service("Apple Music", "privacy.apple.com → Request a copy of your data → Apple Media Services information. Pick the .zip (it has Apple Music - Play History Daily Tracks.csv).", "https://privacy.apple.com/"),
    Service("Deezer", "Account settings → Privacy → My personal data → download. Pick the .xlsx file.", "https://www.deezer.com/account/privacy"),
    Service("Any playlist", "A CSV with Track Name and Artist Name columns (Exportify, TuneMyMusic, Soundiiz...). Each file becomes a playlist.", "https://exportify.net/"),
)

/** Bring listening history, liked songs and playlists over from other apps, for Stats, Wrapped and mixes. */
@Composable
fun ImportScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf<String?>(null) }
    var preview by remember { mutableStateOf<History.Preview?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var lfmUser by remember { mutableStateOf(Settings.lfmUser) }
    var lfmKey by remember { mutableStateOf(Settings.lfmKey) }
    var lbUser by remember { mutableStateOf("") }
    var forgetting by remember { mutableStateOf(false) }
    var showMissing by remember { mutableStateOf(false) }

    fun run(label: String, from: String? = null, block: suspend () -> ImportBatch) {
        busy = label
        message = null
        preview = null
        scope.launch {
            runCatching {
                val b = block()
                withContext(Dispatchers.Default) { History.preview(b) }.also { it.from = from }
            }.onSuccess { p ->
                preview = p
                if (p.batch.isEmpty) message = (p.batch.notes.firstOrNull() ?: "Nothing to import in that.")
            }.onFailure { message = "Couldn't import: ${it.message}" }
            busy = null
        }
    }

    // Spotify sign-in: what it read goes through the same preview as a file (heart, copy playlists).
    var spotifyArtists by remember { mutableStateOf<List<String>>(emptyList()) }
    androidx.compose.runtime.LaunchedEffect(com.andy.jellywave.Spotify.result) {
        com.andy.jellywave.Spotify.take()?.let { r ->
            spotifyArtists = r.artists
            run("Finding your Spotify songs in your library…", from = "Spotify") { r.batch }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) run("Reading ${uris.size} file${if (uris.size == 1) "" else "s"}…") { History.readFiles(ctx, uris) }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        TopBar("Import your history")
        Text(
            "Bring your plays, liked songs and playlists from other apps. They fill your Stats and Wrapped and make your mixes and daylist smarter. Songs are matched to your library by artist and title.",
            color = JW.dim, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp),
        )

        val p = preview
        val b = busy
        if (b != null) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Text(b, color = JW.dim, modifier = Modifier.padding(start = 12.dp))
            }
        }
        message?.let { Text(it, color = JW.accent, fontSize = 14.sp, modifier = Modifier.padding(16.dp)) }
        if (p != null && !p.batch.isEmpty) PreviewCard(p, showMissing, { showMissing = !showMissing }) { msg -> message = msg; preview = null }
        if (spotifyArtists.isNotEmpty() && Server.signedIn) SpotifyArtistsCard(spotifyArtists) { msg -> message = msg; spotifyArtists = emptyList() }

        if (com.andy.jellywave.Spotify.available) {
            SectionTitle("Spotify")
            Text(
                "Sign in to bring over your liked songs and playlists, and your top artists for your picks. Spotify needs the account that made Sonicwave's Spotify app to still have Premium, so do this before you cancel.",
                color = JW.dim, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp),
            )
            com.andy.jellywave.Spotify.status?.let { Text(it, color = JW.accent, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
            com.andy.jellywave.Spotify.error?.let { Text(it, color = androidx.compose.ui.graphics.Color(0xFFFF6B6B), fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
            Button(
                onClick = { com.andy.jellywave.Spotify.signIn(ctx) },
                enabled = busy == null && com.andy.jellywave.Spotify.status == null,
                colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = androidx.compose.ui.graphics.Color(0xFF1DB954), contentColor = androidx.compose.ui.graphics.Color.Black),
                modifier = Modifier.padding(16.dp).fillMaxWidth(),
            ) { Text("Continue with Spotify", fontWeight = FontWeight.Bold) }
        }

        SectionTitle("From a download")
        services.forEach { s ->
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                Text(s.name, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                Text(s.how, color = JW.dim, fontSize = 13.sp)
                Text("Open ${Uri.parse(s.url).host}", color = JW.accent, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp).clickable {
                    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(s.url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                })
            }
        }
        Button(onClick = { picker.launch(arrayOf("*/*")) }, enabled = busy == null, modifier = Modifier.padding(16.dp).fillMaxWidth()) { Text("Choose files (.zip, .json, .csv, .xlsx)") }

        SectionTitle("From an account")
        Column(Modifier.padding(horizontal = 16.dp)) {
            Text("Last.fm: every scrobble. Needs a free API key (last.fm/api/account/create).", color = JW.dim, fontSize = 13.sp)
            OutlinedTextField(lfmUser, { lfmUser = it }, label = { Text("Last.fm username") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(lfmKey, { lfmKey = it }, label = { Text("Last.fm API key") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedButton(onClick = {
                Settings.lfmKey = lfmKey.trim()
                run("Fetching your Last.fm scrobbles…") { History.lastFm(lfmUser.trim(), lfmKey.trim()) { page, pages -> busy = "Fetching your Last.fm scrobbles… page $page of $pages" } }
            }, enabled = busy == null && lfmUser.isNotBlank() && lfmKey.isNotBlank(), modifier = Modifier.padding(top = 6.dp)) { Text("Import from Last.fm") }
            Spacer(Modifier.height(12.dp))
            Text("ListenBrainz: every listen, no key needed.", color = JW.dim, fontSize = 13.sp)
            OutlinedTextField(lbUser, { lbUser = it }, label = { Text("ListenBrainz username") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedButton(onClick = {
                run("Fetching your ListenBrainz listens…") { History.listenBrainz(lbUser.trim()) { n -> busy = "Fetching your ListenBrainz listens… $n so far" } }
            }, enabled = busy == null && lbUser.isNotBlank(), modifier = Modifier.padding(top = 6.dp)) { Text("Import from ListenBrainz") }
        }

        if (Server.signedIn) {
            SectionTitle("From your server")
            Text(
                if (Server.kind == ServerKind.PLEX) "Plex remembers every play (Plexamp too). Brings them all in." else "${Server.label} remembers how often and when you last played each song. Plays already counted by Sonicwave aren't added twice.",
                color = JW.dim, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp),
            )
            OutlinedButton(onClick = { run("Reading your ${Server.label} history…") { History.fromServer() } }, enabled = busy == null, modifier = Modifier.padding(16.dp)) { Text("Import from ${Server.label}") }
        }

        val imported = History.imported().size
        if (imported > 0) {
            SectionTitle("Imported so far")
            Text("%,d plays from other apps.".format(imported), color = JW.dim, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp))
            TextButton(onClick = { forgetting = true }, modifier = Modifier.padding(horizontal = 8.dp)) { Text("Forget imported history", color = JW.dim) }
        }
        Spacer(Modifier.height(40.dp))
    }
    if (forgetting) {
        AlertDialog(
            onDismissRequest = { forgetting = false },
            title = { Text("Forget imported history?") },
            text = { Text("Plays imported from other apps leave your Stats and Wrapped. Your own Sonicwave plays, playlists and favorites stay.") },
            confirmButton = { TextButton(onClick = { History.forgetImported(); forgetting = false; message = "Imported history forgotten." }) { Text("Forget") } },
            dismissButton = { TextButton(onClick = { forgetting = false }) { Text("Cancel") } },
        )
    }
}

/** Your top and followed Spotify artists that are in your library, added to your genre and artist picks. */
@Composable
private fun SpotifyArtistsCard(names: List<String>, done: (String) -> Unit) {
    val keys = remember(names) { names.map { com.andy.jellywave.Taste.normName(it) }.toSet() }
    val here = remember(names, Library.remote) {
        Library.remote.map { it.artistOrAlbumArtist.split(", ").first() }.distinct().filter { com.andy.jellywave.Taste.normName(it) in keys }
    }
    if (here.isEmpty()) return
    val already = com.andy.jellywave.TasteProfile.artists.map { com.andy.jellywave.Taste.normName(it) }.toSet()
    val adding = here.filter { com.andy.jellywave.Taste.normName(it) !in already }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).clip(RoundedCornerShape(16.dp)).background(JW.surface).padding(16.dp)) {
        Text("Your Spotify artists", fontWeight = FontWeight.Bold, fontSize = 18.sp)
        Text("${here.size} are in your library: " + here.take(5).joinToString(", ") + if (here.size > 5) "…" else "", color = JW.dim, fontSize = 13.sp)
        OutlinedButton(onClick = {
            com.andy.jellywave.TasteProfile.close(com.andy.jellywave.TasteProfile.genres, com.andy.jellywave.TasteProfile.artists + adding)
            done("Added ${adding.size} artists to your picks.")
        }, enabled = adding.isNotEmpty(), modifier = Modifier.padding(top = 6.dp)) {
            Text(if (adding.isEmpty()) "Already in your picks" else "Add ${adding.size} to your picks")
        }
    }
}

@Composable
private fun PreviewCard(p: History.Preview, showMissing: Boolean, toggleMissing: () -> Unit, done: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val r = p.result
    var savedPlays by remember(p) { mutableStateOf(false) }
    var savedLists by remember(p) { mutableStateOf(false) }
    var hearting by remember(p) { mutableStateOf<String?>(null) }
    val names = mapOf("spotify" to "Spotify", "youtube" to "YouTube Music", "apple" to "Apple Music", "deezer" to "Deezer", "lastfm" to "Last.fm", "listenbrainz" to "ListenBrainz", "plex" to "Plex", "jellyfin" to "Jellyfin", "emby" to "Emby", "subsonic" to "Navidrome / Subsonic", "import" to "your files")
    val source = p.from ?: p.sources.maxByOrNull { it.value }?.key?.let { names[it] ?: it } ?: "import"
    Column(Modifier.fillMaxWidth().padding(16.dp).clip(RoundedCornerShape(16.dp)).background(JW.surface).padding(16.dp)) {
        Text("Ready to import", fontWeight = FontWeight.Bold, fontSize = 18.sp)
        if (r.listens.isNotEmpty()) {
            Text("%,d plays from %s (%,d of them are songs in your library)".format(r.listens.size, p.sources.keys.joinToString(", ") { names[it] ?: it }, r.matchedListens), color = JW.dim, fontSize = 13.sp)
            Button(onClick = {
                val n = History.save(p)
                savedPlays = true
                done(if (n > 0) "Added %,d plays to your history.".format(n) else "Those plays were already imported.")
            }, enabled = !savedPlays, modifier = Modifier.padding(top = 6.dp)) { Text(if (savedPlays) "Added" else "Add to my Stats and Wrapped") }
        }
        if (r.playlists.isNotEmpty()) {
            Text("${r.playlists.size} playlists (${r.playlists.sumOf { it.second.size }} songs found in your library)", color = JW.dim, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
            OutlinedButton(onClick = { val n = History.savePlaylists(p, source); savedLists = true; done("Made $n playlists.") }, enabled = !savedLists) {
                Text(if (savedLists) "Made" else "Make ${r.playlists.size} playlists")
            }
        }
        if (r.liked.isNotEmpty()) {
            Text("${r.liked.size} liked songs found in your library", color = JW.dim, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
            OutlinedButton(onClick = {
                val ids = Library.addFavorites(r.liked)
                hearting = "Hearting on ${Server.label}…"
                scope.launch {
                    var fails = 0
                    ids.forEachIndexed { i, id ->
                        runCatching { Server.api.setFavorite(id, true) }.onFailure { fails++ }
                        hearting = "Hearting on ${Server.label}… ${i + 1} of ${ids.size}"
                    }
                    hearting = "Done"
                    done("Hearted ${r.liked.size} songs" + if (fails > 0) " ($fails couldn't be saved on ${Server.label})" else ".")
                }
            }, enabled = hearting == null) { Text(hearting ?: "Heart ${r.liked.size} songs") }
        }
        if (r.missing.isNotEmpty()) {
            Text(
                "${"%,d".format(r.missing.size)} songs aren't in your library" + if (showMissing) "" else " (show)",
                color = JW.accent, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp).clickable { toggleMissing() },
            )
            if (showMissing) r.missing.take(50).forEach { (a, t, n) ->
                Text("$a – $t" + if (n > 0) " ($n plays)" else "", color = JW.dim, fontSize = 12.sp)
            }
        }
        p.batch.notes.take(5).forEach { Text(it, color = JW.faint, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp)) }
    }
}
