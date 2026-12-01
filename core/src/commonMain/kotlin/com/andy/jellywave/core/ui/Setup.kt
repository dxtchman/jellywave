package com.andy.jellywave.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.andy.jellywave.core.AppState
import com.andy.jellywave.core.JellyfinClient
import com.andy.jellywave.core.SubsonicClient
import com.andy.jellywave.core.PlexClient
import com.andy.jellywave.core.ServerAccount
import com.andy.jellywave.core.ServerKind
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** First run, and Settings › Add a server: pick Jellyfin, Emby or Plex, then sign in. */
@Composable
fun SetupScreen(app: AppState, nav: Nav, firstRun: Boolean) {
    // Served from inside Jellyfin: that's the server, so straight to signing in to it.
    var kind by remember { mutableStateOf(if (firstRun && app.platform.hostServer != null) ServerKind.JELLYFIN else null) }
    fun done(a: ServerAccount) {
        app.addAccount(a)
        app.toast("Signed in to ${a.title}")
        app.finishSetup()
        if (firstRun) nav.root(Screen.Home) else nav.root(Screen.Home)
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = 560.dp).fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LocalBackToHost.current?.let { if (firstRun) BackToJellyfin(it) }
                if (kind != null || !firstRun) IconButton(onClick = { if (kind != null) kind = null else nav.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                Spacer(Modifier.weight(1f))
                if (firstRun) TextButton(onClick = { app.finishSetup() }) { Text("Skip", color = JW.dim) }
            }
            val k = kind
            if (k == null) {
                Text("Where's your music?", fontSize = 30.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Text("Pick your media server. You can add more and switch between them in Settings.", color = JW.dim, fontSize = 15.sp)
                Spacer(Modifier.height(20.dp))
                KindCard(JwIcons.Dns, "Jellyfin", "Free and open source. Password or Quick Connect code.") { kind = ServerKind.JELLYFIN }
                KindCard(JwIcons.Storage, "Emby", "Sign in with your Emby username and password.") { kind = ServerKind.EMBY }
                KindCard(JwIcons.PlayCircle, "Plex", "Sign in with your Plex account at plex.tv/link.") { kind = ServerKind.PLEX }
                KindCard(JwIcons.Storage, "Navidrome / Subsonic", "Navidrome, Gonic, Airsonic or any Subsonic server: user name and password.") { kind = ServerKind.SUBSONIC }
            } else {
                Text("Sign in to ${k.label}", fontSize = 26.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(12.dp))
                if (k == ServerKind.PLEX) PlexSignIn(app, ::done) else PasswordSignIn(app, k, ::done)
            }
        }
    }
}

@Composable
private fun KindCard(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp).clip(RoundedCornerShape(16.dp)).background(JW.surface)
            .border(1.dp, JW.surface2, RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = JW.accent, modifier = Modifier.size(32.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = JW.dim, fontSize = 13.sp)
        }
    }
}

@Composable
private fun PasswordSignIn(app: AppState, kind: ServerKind, done: (ServerAccount) -> Unit) {
    val scope = rememberCoroutineScope()
    var server by remember { mutableStateOf(if (kind == ServerKind.JELLYFIN) app.platform.hostServer?.url.orEmpty() else "") }
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var qcSecret by remember { mutableStateOf<String?>(null) }
    var qcCode by remember { mutableStateOf("") }
    LaunchedEffect(qcSecret) {
        val secret = qcSecret ?: return@LaunchedEffect
        try {
            repeat(100) {
                delay(3000)
                if (JellyfinClient.quickConnectPoll(app.client, server, secret)) {
                    done(JellyfinClient.quickConnectFinish(app.client, server, secret))
                    return@LaunchedEffect
                }
            }
            error = "Quick Connect timed out. Try again."
        } catch (e: Exception) {
            error = "Quick Connect failed: ${e.message}"
        }
        qcSecret = null
    }
    fun signIn() {
        busy = true
        error = null
        scope.launch {
            try {
                done(if (kind == ServerKind.SUBSONIC) SubsonicClient.login(app.client, server, user.trim(), pass) else JellyfinClient.login(kind, app.client, server, user.trim(), pass))
            } catch (e: Exception) {
                error = e.message ?: e.toString()
            }
            busy = false
        }
    }
    OutlinedTextField(server, { server = it }, label = { Text("Server address") }, placeholder = { Text("192.168.1.20:8096 or music.example.com") },
        singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next), modifier = Modifier.fillMaxWidth())
    OutlinedTextField(user, { user = it }, label = { Text("Username") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(pass, { pass = it }, label = { Text("Password") }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done), modifier = Modifier.fillMaxWidth())
    error?.let { Text(it, color = JW.error, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp)) }
    if (qcSecret != null) {
        Text("Quick Connect code: $qcCode", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = JW.accent, modifier = Modifier.padding(top = 10.dp))
        Text("On a device that's signed in to Jellyfin, open your user menu → Quick Connect and enter this code. Waiting…", color = JW.dim, fontSize = 13.sp)
    }
    Spacer(Modifier.height(12.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Button(onClick = { signIn() }, enabled = !busy && server.isNotBlank() && user.isNotBlank()) {
            if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text("Sign in")
        }
        if (kind == ServerKind.JELLYFIN) {
            TextButton(onClick = {
                error = null
                scope.launch {
                    runCatching { JellyfinClient.quickConnectStart(app.client, server) }
                        .onSuccess { (s, c) -> qcCode = c; qcSecret = s }
                        .onFailure { error = "Quick Connect isn't available: ${it.message}" }
                }
            }, enabled = !busy && server.isNotBlank() && qcSecret == null) { Text("Use a Quick Connect code") }
        }
    }
}

@Composable
private fun PlexSignIn(app: AppState, done: (ServerAccount) -> Unit) {
    val scope = rememberCoroutineScope()
    var pin by remember { mutableStateOf<Pair<Long, String>?>(null) }
    var userToken by remember { mutableStateOf<String?>(null) }
    var choices by remember { mutableStateOf<List<PlexClient.Choice>?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun connect(c: PlexClient.Choice, token: String) {
        busy = true
        error = null
        scope.launch {
            runCatching { PlexClient.connect(app.client, c, token) }.onSuccess(done).onFailure { error = it.message }
            busy = false
        }
    }

    LaunchedEffect(pin) {
        val p = pin ?: return@LaunchedEffect
        try {
            repeat(400) {
                delay(2000)
                val t = PlexClient.pinPoll(app.client, p.first)
                if (t != null) {
                    userToken = t
                    pin = null
                    val list = PlexClient.servers(app.client, t)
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

    val p = pin
    val list = choices
    when {
        list != null && userToken != null -> {
            Text("Which server?", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            list.forEach { c -> KindCard(JwIcons.PlayCircle, c.name, if (c.owned) "Your server" else "Shared with you") { if (!busy) connect(c, userToken!!) } }
        }
        p != null -> {
            Text("Go to plex.tv/link on any device and enter this code:", color = JW.dim, fontSize = 15.sp)
            Text(p.second, fontSize = 40.sp, fontWeight = FontWeight.Bold, color = JW.accent, modifier = Modifier.padding(vertical = 10.dp))
            OutlinedButton(onClick = { app.platform.openUrl("https://plex.tv/link") }) { Text("Open plex.tv/link") }
            Spacer(Modifier.height(8.dp))
            Text("Waiting for the code…", color = JW.dim, fontSize = 13.sp)
        }
        else -> {
            Text("You'll get a short code to enter at plex.tv/link, where you sign in to Plex. Sonicwave never sees your Plex password.", color = JW.dim, fontSize = 15.sp)
            Spacer(Modifier.height(12.dp))
            Button(onClick = {
                error = null
                busy = true
                scope.launch {
                    runCatching { PlexClient.pinStart(app.client) }.onSuccess { pin = it }.onFailure { error = "Couldn't reach plex.tv: ${it.message}" }
                    busy = false
                }
            }, enabled = !busy) { Text("Get a sign-in code") }
        }
    }
    if (busy && pin == null) CircularProgressIndicator(Modifier.padding(top = 12.dp).size(24.dp), strokeWidth = 2.dp)
    error?.let { Text(it, color = JW.error, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp)) }
}
