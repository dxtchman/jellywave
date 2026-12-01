package com.andy.jellywave.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.andy.jellywave.JellyfinApi
import com.andy.jellywave.Library
import com.andy.jellywave.PlexApi
import com.andy.jellywave.ServerAccount
import com.andy.jellywave.ServerKind
import com.andy.jellywave.Servers
import com.andy.jellywave.Settings
import com.andy.jellywave.TasteProfile
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The first-run setup (pick a server type, sign in), also opened from Settings to add a server or start over. */
object Setup {
    var open by mutableStateOf(false)
        private set
    /** True when started from "Run setup again" or the first run: the genre and artist picker follows. */
    private var fromStart = false

    /** First launch: show setup unless the app is already signed in (people updating from older versions). */
    fun checkFirstRun() {
        if (Settings.setupDone) return
        if (com.andy.jellywave.Server.signedIn) Settings.setupDone = true else { start(); firstRun = true }
    }

    /** The very first setup (not Run setup again): it skips the Spotify step, which only works for a few people. */
    var firstRun = false
        private set

    /** The whole first-run flow again: server type, sign-in, then genres and artists. */
    fun start() {
        fromStart = true
        open = true
    }

    /** Just adding (or signing in to) a server. */
    fun add() {
        fromStart = false
        open = true
    }

    fun close(signedIn: Boolean) {
        open = false
        Settings.setupDone = true
        // Starting over also redoes the genre and artist picks (they show once the new library has synced).
        if (signedIn && fromStart) {
            TasteProfile.askNext = true
            // The server's songs saved on the phone are already loaded for a server used before: ask now instead
            // of after the full sync (which took ~30 s for 20k songs). A new server still waits for its songs.
            TasteProfile.check()
        }
    }
}

@Composable
fun ServerSetup() {
    if (!Setup.open) return
    // Sonicwave Web inside Jellyfin: that's the server, so straight to signing in to it.
    var kind by remember { mutableStateOf(if (com.andy.jellywave.WebHost.jellyfinUrl != null && !com.andy.jellywave.Server.signedIn) ServerKind.JELLYFIN else null) }
    BackHandler { if (kind != null) kind = null else Setup.close(false) }

    Box(
        Modifier.fillMaxSize()
            .background(JW.bg)
            .background(Brush.verticalGradient(0f to JW.accent.copy(alpha = 0.32f), 0.45f to Color.Transparent))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
    ) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
            Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (com.andy.jellywave.WebHost.backToJellyfin != null) BackToJellyfin()
                else if (kind != null) IconButton(onClick = { kind = null }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                else Spacer(Modifier.size(48.dp))
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { Setup.close(false) }) { Text(if (Settings.setupDone) "Cancel" else "Skip", color = JW.dim) }
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)) {
                val k = kind
                if (com.andy.jellywave.WebHost.signingIn) {
                    Spacer(Modifier.height(80.dp))
                    Text("Signing in…", color = JW.dim, fontSize = 18.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
                } else if (k == null) {
                    Text("Where's your music?", fontSize = 30.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Pick your media server. You can add more servers and switch between them later in Settings.",
                        color = JW.dim, fontSize = 15.sp,
                    )
                    Spacer(Modifier.height(14.dp))
                    // Dark or light from the start (dark is the default; it's in Settings → Look later too).
                    ThemeToggle()
                    Spacer(Modifier.height(14.dp))
                    KindCard({ ServerLogo(ServerKind.JELLYFIN, it) }, "Jellyfin", "Free and open source. Password or Quick Connect code.") { kind = ServerKind.JELLYFIN }
                    KindCard({ ServerLogo(ServerKind.EMBY, it) }, "Emby", "Sign in with your Emby username and password.") { kind = ServerKind.EMBY }
                    KindCard({ ServerLogo(ServerKind.PLEX, it) }, "Plex", "Sign in with your Plex account at plex.tv/link.") { kind = ServerKind.PLEX }
                    KindCard({ ServerLogo(ServerKind.SUBSONIC, it) }, "Navidrome / Subsonic", "Navidrome, Gonic, Airsonic or any Subsonic server: user name and password.") { kind = ServerKind.SUBSONIC }
                    // A browser can't open music files by folder, so the web version has no "just this phone".
                    if (!com.andy.jellywave.WebHost.isWeb) KindCard({ Icon(Icons.Rounded.PhoneAndroid, null, tint = JW.accent, modifier = it) }, "Just this phone", "Play the music files on this phone. You can add a server later.") { Setup.close(false) }
                } else {
                    Text("Sign in to ${if (k == ServerKind.SUBSONIC) "Navidrome / Subsonic" else k.label}", fontSize = 26.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(12.dp))
                    ServerSignIn(k) { Setup.close(true) }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun KindCard(icon: @Composable (Modifier) -> Unit, title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp).clip(RoundedCornerShape(16.dp))
            .background(JW.surface).border(1.dp, JW.surface2, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon(Modifier.size(34.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = JW.dim, fontSize = 13.sp)
        }
    }
}

/** Saves the new sign-in and switches to it (the switch starts a sync). */
private fun finish(a: ServerAccount, done: () -> Unit) {
    Servers.add(a)
    Library.toast("Signed in to ${a.title} as ${a.userName.ifBlank { a.kind.label }}")
    done()
}

/** The sign-in form for one kind of server. */
@Composable
fun ServerSignIn(kind: ServerKind, done: () -> Unit) {
    if (kind == ServerKind.PLEX) PlexSignIn(done) else PasswordSignIn(kind, done)
}

@Composable
private fun PasswordSignIn(kind: ServerKind, done: () -> Unit) {
    val scope = rememberCoroutineScope()
    val same = Settings.serverKind == kind.name
    var server by remember { mutableStateOf(Settings.server.takeIf { same && it.isNotBlank() } ?: if (kind == ServerKind.JELLYFIN) com.andy.jellywave.WebHost.jellyfinUrl.orEmpty() else "") }
    var user by remember { mutableStateOf(if (same) Settings.userName else "") }
    var pass by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var qcSecret by remember { mutableStateOf<String?>(null) }
    var qcCode by remember { mutableStateOf("") }
    LaunchedEffect(qcSecret) {
        val secret = qcSecret ?: return@LaunchedEffect
        try {
            var tries = 0
            while (tries < 100) {
                delay(3000)
                tries++
                if (JellyfinApi.quickConnectPoll(server, secret)) {
                    finish(JellyfinApi.quickConnectFinish(server, secret), done)
                    return@LaunchedEffect
                }
            }
            error = "Quick Connect timed out. Try again."
        } catch (e: Exception) {
            error = "Quick Connect failed: ${e.message}"
        }
        qcSecret = null
    }
    Column {
        OutlinedTextField(
            server, { server = it }, label = { Text("Server address") }, placeholder = { Text("192.168.1.20:8096 or music.example.com") },
            singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next), modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(user, { user = it }, label = { Text("Username") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(
            pass, { pass = it }, label = { Text("Password") }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done), modifier = Modifier.fillMaxWidth(),
        )
        if (error != null) Text(error!!, color = Color(0xFFFF6B6B), fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
        if (qcSecret != null) {
            Text("Quick Connect code: $qcCode", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = JW.accent, modifier = Modifier.padding(top = 10.dp))
            Text("On a device that's already signed in to Jellyfin, open your user menu → Quick Connect and enter this code. Waiting…", color = JW.dim, fontSize = 13.sp)
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(
                onClick = {
                    busy = true
                    error = null
                    scope.launch {
                        try {
                            finish(if (kind == ServerKind.SUBSONIC) com.andy.jellywave.SubsonicApi.login(server, user.trim(), pass) else JellyfinApi.login(kind, server, user.trim(), pass), done)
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
        if (kind == ServerKind.JELLYFIN) {
            TextButton(
                onClick = {
                    error = null
                    scope.launch {
                        try {
                            val (secret, code) = JellyfinApi.quickConnectStart(server)
                            qcCode = code
                            qcSecret = secret
                        } catch (e: Exception) {
                            error = "Quick Connect isn't available: ${e.message}"
                        }
                    }
                },
                enabled = !busy && server.isNotBlank() && qcSecret == null,
            ) { Text("Sign in with a Quick Connect code instead") }
        }
    }
}

@Composable
private fun PlexSignIn(done: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var pin by remember { mutableStateOf<Pair<Long, String>?>(null) }
    var userToken by remember { mutableStateOf<String?>(null) }
    var choices by remember { mutableStateOf<List<PlexApi.Choice>?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun connect(c: PlexApi.Choice, token: String) {
        busy = true
        error = null
        scope.launch {
            try {
                finish(PlexApi.connect(c, token), done)
            } catch (e: Exception) {
                error = e.message ?: e.toString()
            }
            busy = false
        }
    }

    // Waits for the code to be entered at plex.tv/link (codes last about 15 minutes).
    LaunchedEffect(pin) {
        val p = pin ?: return@LaunchedEffect
        try {
            repeat(400) {
                delay(2000)
                val t = PlexApi.pinPoll(p.first)
                if (t != null) {
                    userToken = t
                    pin = null
                    val list = PlexApi.servers(t)
                    when {
                        list.isEmpty() -> error = "This Plex account has no servers yet."
                        list.size == 1 -> connect(list[0], t)
                        else -> choices = list
                    }
                    return@LaunchedEffect
                }
            }
            error = "The code ran out. Try again."
        } catch (e: Exception) {
            error = "Plex sign-in failed: ${e.message}"
        }
        pin = null
    }

    Column {
        val p = pin
        val list = choices
        when {
            list != null && userToken != null -> {
                Text("Which server?", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                list.forEach { c ->
                    KindCard({ ServerLogo(ServerKind.PLEX, it) }, c.name, if (c.owned) "Your server" else "Shared with you") { if (!busy) connect(c, userToken!!) }
                }
            }
            p != null -> {
                Text("Go to plex.tv/link on any device and enter this code:", color = JW.dim, fontSize = 15.sp)
                Text(p.second, fontSize = 40.sp, fontWeight = FontWeight.Bold, color = JW.accent, modifier = Modifier.padding(vertical = 10.dp))
                OutlinedButton(onClick = {
                    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://plex.tv/link")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }) { Text("Open plex.tv/link") }
                Spacer(Modifier.height(8.dp))
                Text("Waiting for the code…", color = JW.dim, fontSize = 13.sp)
            }
            else -> {
                Text(
                    "You'll get a short code to enter at plex.tv/link, where you sign in to Plex. Sonicwave never sees your Plex password.",
                    color = JW.dim, fontSize = 15.sp,
                )
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = {
                        error = null
                        busy = true
                        scope.launch {
                            try {
                                pin = PlexApi.pinStart()
                            } catch (e: Exception) {
                                error = "Couldn't reach plex.tv: ${e.message}"
                            }
                            busy = false
                        }
                    },
                    enabled = !busy,
                ) { Text("Get a sign-in code") }
            }
        }
        if (busy && pin == null) CircularProgressIndicator(Modifier.padding(top = 12.dp).size(24.dp), strokeWidth = 2.dp)
        if (error != null) Text(error!!, color = Color(0xFFFF6B6B), fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
    }
}
