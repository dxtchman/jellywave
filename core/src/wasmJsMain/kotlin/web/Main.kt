package com.andy.jellywave.core

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.window.ComposeViewport
import com.andy.jellywave.JellyfinApi
import com.andy.jellywave.Server
import com.andy.jellywave.Servers
import com.andy.jellywave.WebHost
import com.andy.jellywave.ui.DesktopWindowContent
import com.andy.jellywave.ui.Setup
import com.andy.jellywave.ui.UiState
import com.andy.jellywave.ui.startDesktop
import kotlinx.browser.document
import kotlinx.browser.window
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Where the app keeps its files in the browser (IndexedDB, through the java.io.File stand-in). */
private const val DATA_DIR = "/sonicwave"

/**
 * The web version: the PC app itself (its code compiled for the browser, see jvm/), with the browser's audio player.
 * index.html reads the saved files in first, then loads this. A narrow window gets the phone layout, a wide one the
 * PC's, exactly as the PC app does.
 */
fun main() {
    // The page reads the saved files while this code loads (index.html): the app starts once they're in.
    println("Sonicwave: app code loaded")
    jsWhenFilesReady { startApp() }
}

private fun jsWhenFilesReady(go: () -> Unit): Unit = js("{ if (globalThis.swWhenFilesReady) globalThis.swWhenFilesReady(go); else go(); }")

@OptIn(ExperimentalComposeUiApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
private fun startApp() {
    // The loading screen (index.html) stays up until the app has drawn the library: reading a big saved library in and
    // drawing it the first time takes a few seconds on a phone, which was a blank, stuck-looking page before.
    jsLoading("Opening your library…")
    WebHost.isWeb = true
    WebHost.touchScreen = jsTouchScreen()
    // A browser draws the whole page again for every frame of any animation (a phone's 1440x3120 screen, for a record
    // turning in the corner): animations go at the pace the PC uses without a graphics card (about 25-30 a second).
    com.andy.jellywave.ui.DesktopUi.software = true
    println("Sonicwave: app started")
    jsStarted()
    // Served from a Jellyfin server's web folder (…/web/sonicwave/): that's the server, the way back is there, and
    // Jellyfin's page may have a sign-in to reuse.
    val path = jsPath()
    val at = path.indexOf("/web/")
    val jellyfin = if (at >= 0) jsOrigin() + path.substring(0, at) else null
    if (jellyfin != null) {
        WebHost.jellyfinUrl = jellyfin
        WebHost.backToJellyfin = { jsBackTo("$jellyfin/web/") }
    }
    WebHost.sharePicture = { png, name, text -> jsSharePng(latin1(png), name, text) }
    // The DJ Deck: the browser's audio pulls the mix block by block, and decodes the songs.
    com.andy.jellywave.dj.DjPlatform.pull = { render ->
        jsDjStart { n ->
            val buf = FloatArray(n * 2)
            render(buf, n)
            CharArray(n * 2) { (buf[it].coerceIn(-1f, 1f) * 32767f).toInt().toChar() }.concatToString()
        }
    }
    com.andy.jellywave.dj.DjPlatform.pullStop = { jsDjStop() }
    com.andy.jellywave.dj.DjPlatform.decoder = { src, chunk, done ->
        var rate = 44_100
        jsDecode(src, { r -> rate = r }, { s, frames ->
            val sb = java.nio.ShortBuffer.allocate(frames * 2)
            for (i in 0 until frames * 2) sb.put(s[i].code.toShort())
            sb.flip()
            chunk(sb, 2, rate)
        }, { ok -> done(ok) })
    }
    WebHost.keepScreenOn = { on -> jsWakeLock(on) }
    WebHost.readTracks = { path -> readSavedTracks(path) }
    WebHost.compactAnalysis = { path -> compactAnalysis(path) }
    WebHost.timed("starting up") { startDesktop(DATA_DIR, WebEngine()) { url -> window.open(url, "_blank") } }
    // The loading screen's wave in the color picked in Settings → Look, next time.
    runCatching { jsSaveAccent(cssColor(com.andy.jellywave.ui.JW.accent.toArgb())) }
    // Inside Jellyfin: always whoever is signed in to Jellyfin's page (see followJellyfinUser).
    val page = if (jellyfin != null) jsJellyfinSignIn() else null
    if (jellyfin != null && page != null) followJellyfinUser(jellyfin, page.substringBefore('\n'), page.substringAfter('\n', ""))
    // A picture of someone else's main screen (another account signed in since) never shows.
    jsKeepSnapshotOf(if (Server.signedIn) com.andy.jellywave.Settings.userId else "")
    ComposeViewport(document.body!!) {
        val focus = androidx.compose.ui.platform.LocalFocusManager.current
        val inputMode = androidx.compose.ui.platform.LocalInputModeManager.current
        val root = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
        // Changed to have the whole screen drawn again, for the picture kept for the next start (see snapshots below).
        val redraw = androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(0) }
        // The PC app's keys (on its window there), plus moving between buttons with the arrow keys or a TV remote. The
        // whole app has focus from the start, so keys arrive before anything is clicked (Compose only sends keys to
        // what has focus); a text field still gets its own keys first.
        androidx.compose.foundation.layout.Box(
            androidx.compose.ui.Modifier.fillMaxSize()
                .drawBehind { redraw.intValue }
                .focusRequester(root)
                .focusable()
                .onKeyEvent { e -> webKeys(e, focus, inputMode) },
        ) {
            // A TV remote or the keyboard's arrow keys move between buttons: the one picked shows plainly (a 30% wash, where
            // it's a faint 10% normally). Touch and mouse don't pick buttons this way, so taps look the same as ever.
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.material3.LocalRippleConfiguration provides androidx.compose.material3.RippleConfiguration(
                    rippleAlpha = androidx.compose.material.ripple.RippleAlpha(draggedAlpha = 0.16f, focusedAlpha = 0.30f, hoveredAlpha = 0.08f, pressedAlpha = 0.10f),
                ),
            ) {
                DesktopWindowContent(DATA_DIR)
            }
        }
        androidx.compose.runtime.LaunchedEffect(Unit) { runCatching { root.requestFocus() } }
        // Away with the loading screen once the saved library is in and has been drawn (a first visit has none to read:
        // the app's own loading page then shows the songs coming in).
        androidx.compose.runtime.LaunchedEffect(Unit) {
            androidx.compose.runtime.snapshotFlow { com.andy.jellywave.Library.loaded && !WebHost.signingIn }.first { it }
            androidx.compose.runtime.withFrameNanos { }
            androidx.compose.runtime.withFrameNanos { }
            println("Sonicwave: library on screen")
            jsLoaded()
            keepSnapshots(redraw)
        }
    }
}

/**
 * Keys nothing on screen took (a text field keeps its own): space plays or pauses, Ctrl (Cmd) + arrows and the media
 * keys skip, Escape or a TV remote's Back goes back (to Jellyfin from the main screen), and the arrow keys move
 * between buttons, so a TV remote or a keyboard can work the whole app (Enter or OK presses the one picked).
 */
@OptIn(ExperimentalComposeUiApi::class)
private fun webKeys(e: KeyEvent, focus: androidx.compose.ui.focus.FocusManager, inputMode: androidx.compose.ui.input.InputModeManager): Boolean {
    if (e.type != KeyEventType.KeyDown) return false
    val mod = e.isCtrlPressed || e.isMetaPressed
    return when {
        e.key == Key.Spacebar || e.key == Key.MediaPlayPause -> { com.andy.jellywave.PlayerUi.toggle(); true }
        e.key == Key.MediaNext || (mod && e.key == Key.DirectionRight) -> { com.andy.jellywave.PlayerUi.next(); true }
        e.key == Key.MediaPrevious || (mod && e.key == Key.DirectionLeft) -> { com.andy.jellywave.PlayerUi.previous(); true }
        // Escape and Back (index.html turns the Back key of LG and Samsung remotes into Escape).
        e.key == Key.Escape || e.key == Key.Back -> {
            if (!androidx.activity.compose.BackDispatcher.back()) WebHost.backToJellyfin?.invoke()
            true
        }
        e.key == Key.DirectionUp -> arrow(FocusDirection.Up, focus, inputMode)
        e.key == Key.DirectionDown -> arrow(FocusDirection.Down, focus, inputMode)
        e.key == Key.DirectionLeft -> arrow(FocusDirection.Left, focus, inputMode)
        e.key == Key.DirectionRight -> arrow(FocusDirection.Right, focus, inputMode)
        else -> false
    }
}

/**
 * Inside Jellyfin, Sonicwave is always whoever is signed in to Jellyfin's page, so on a shared computer nobody sees the
 * last person's music: the same person as before, nothing changes; someone signed in here before, their account (at
 * this page's address); someone new, the last account is put aside (kept, not forgotten) and they're signed in with the
 * page's sign-in, or get the usual sign-in if that doesn't work. Not knowing who it is (an older Jellyfin page), the
 * sign-in kept here stays.
 */
private fun followJellyfinUser(server: String, token: String, userId: String) {
    if (!Server.signedIn) {
        signInFromJellyfin(server, token, setupIfItFails = false)
        return
    }
    if (userId.isEmpty()) return
    fun norm(s: String) = s.replace("-", "").lowercase()
    fun theirs(a: com.andy.jellywave.ServerAccount) = a.kind == com.andy.jellywave.ServerKind.JELLYFIN && norm(a.userId) == norm(userId)
    // The account in use is listed (so it's found again after switching away), and if it's theirs, that's that: the
    // sign-in in use is what counts, listed or not.
    Servers.ensureActiveListed()
    if (com.andy.jellywave.Settings.serverKind == com.andy.jellywave.ServerKind.JELLYFIN.name && norm(com.andy.jellywave.Settings.userId) == norm(userId)) return
    val saved = Servers.all().firstOrNull { theirs(it) }
    if (saved != null) {
        val here = if (com.andy.jellywave.ServerAddress.normalize(saved.url) == com.andy.jellywave.ServerAddress.normalize(server)) saved else saved.copy(url = server)
        if (here != saved) Servers.update(here)
        Servers.switchTo(here)
        return
    }
    Servers.leave()
    signInFromJellyfin(server, token, setupIfItFails = true)
}

/**
 * Signed in as whoever is signed in to Jellyfin's page, by approving a Quick Connect code with that page's sign-in. If
 * it doesn't work, the usual sign-in shows (Jellyfin, with the address filled in).
 */
private fun signInFromJellyfin(server: String, token: String, setupIfItFails: Boolean) {
    WebHost.signingIn = true
    jsLoading("Signing in…")
    UiState.scope.launch {
        delay(300) // let "Signing in…" show first
        runCatching { JellyfinApi.fromHostLogin(server, token) }
            .onSuccess { a ->
                Servers.add(a)
                Setup.close(true)
            }
            .onFailure { if (setupIfItFails) Setup.add() }
        WebHost.signingIn = false
    }
}

private fun jsPath(): String = js("location.pathname")

private fun jsOrigin(): String = js("location.origin")

/** The Jellyfin page we came from (Back keeps its place), or Jellyfin's home when opened some other way. */
private fun jsBackTo(home: String): Unit = js(
    "{ if (document.referrer && document.referrer.indexOf(home) === 0 && history.length > 1) history.back(); else location.assign(home); }"
)

/**
 * Who is signed in to Jellyfin's own web page in this browser: its token and user id ("token\nuserId"), from this
 * server's entry if it has one, else the server it used last; or null when nobody is.
 */
private fun jsJellyfinSignIn(): String? = js(
    """(function () {
    try {
        var c = JSON.parse(localStorage.getItem('jellyfin_credentials') || '{}');
        var s = (c.Servers || []).filter(function (x) { return x.AccessToken; });
        if (!s.length) return null;
        var here = location.origin.toLowerCase();
        var at = function (x) {
            return [x.ManualAddress, x.LocalAddress, x.RemoteAddress].some(function (a) { return a && String(a).toLowerCase().indexOf(here) === 0; }) ? 1 : 0;
        };
        s.sort(function (a, b) { return (at(b) - at(a)) || ((b.DateLastAccessed || 0) - (a.DateLastAccessed || 0)); });
        return s[0].AccessToken + '\n' + (s[0].UserId || '');
    } catch (e) { return null; }
})()"""
)

private fun latin1(b: ByteArray): String { val sb = StringBuilder(b.size); for (x in b) sb.append((x.toInt() and 0xFF).toChar()); return sb.toString() }

/** The phone's share menu with the picture where the browser has one; otherwise it's downloaded. */
private fun jsSharePng(latin1: String, name: String, text: String): Unit = js(
    """{
    var b = new Uint8Array(latin1.length);
    for (var i = 0; i < latin1.length; i++) b[i] = latin1.charCodeAt(i) & 255;
    var blob = new Blob([b], { type: 'image/png' });
    var download = function () {
        var a = document.createElement('a');
        a.href = URL.createObjectURL(blob);
        a.download = name;
        document.body.appendChild(a); a.click(); a.remove();
        setTimeout(function () { URL.revokeObjectURL(a.href); }, 10000);
    };
    try {
        var file = new File([blob], name, { type: 'image/png' });
        if (navigator.canShare && navigator.canShare({ files: [file] })) navigator.share({ files: [file], text: text }).catch(function () {});
        else download();
    } catch (e) { download(); }
}"""
)

/** The Screen Wake Lock: held while wanted, taken again when the tab comes back (browsers drop it when hidden). */
private fun jsWakeLock(on: Boolean): Unit = js(
    """{
    globalThis.swWakeWanted = on;
    globalThis.swWakeApply = globalThis.swWakeApply || function () {
        if (globalThis.swWakeWanted && document.visibilityState === 'visible' && navigator.wakeLock && !globalThis.swWake) {
            navigator.wakeLock.request('screen').then(function (s) {
                globalThis.swWake = s;
                s.addEventListener('release', function () { globalThis.swWake = null; });
            }).catch(function () {});
        } else if (!globalThis.swWakeWanted && globalThis.swWake) {
            globalThis.swWake.release();
            globalThis.swWake = null;
        }
    };
    if (!globalThis.swWakeHooked) {
        globalThis.swWakeHooked = true;
        document.addEventListener('visibilitychange', function () { globalThis.swWakeApply(); });
    }
    globalThis.swWakeApply();
}"""
)

private fun jsDjStart(pull: (Int) -> String): Int = js("globalThis.SwAudio.djStart(pull)")
private fun jsDjStop(): Unit = js("globalThis.SwAudio.djStop()")
private fun jsDecode(url: String, onBegin: (Int) -> Unit, onChunk: (String, Int) -> Boolean, onDone: (Boolean) -> Unit): Unit =
    js("globalThis.SwAudio.decode(url, function (rate, ms) { onBegin(rate); }, onChunk, onDone)")

/** An arrow key: keyboard mode (buttons can take focus then), and focus moves that way, or into the app at first. */
@OptIn(ExperimentalComposeUiApi::class)
private fun arrow(dir: FocusDirection, focus: androidx.compose.ui.focus.FocusManager, inputMode: androidx.compose.ui.input.InputModeManager): Boolean {
    inputMode.requestInputMode(androidx.compose.ui.input.InputMode.Keyboard)
    if (focus.moveFocus(dir)) return true
    return focus.moveFocus(FocusDirection.Enter)
}

private fun jsLoading(text: String): Unit = js("{ if (globalThis.swLoading) globalThis.swLoading(text); }")
private fun jsLoaded(): Unit = js("{ if (globalThis.swLoaded) globalThis.swLoaded(); }")
private fun jsStarted(): Unit = js("{ if (globalThis.swStarted) globalThis.swStarted(); }")
private fun jsSaveAccent(css: String): Unit = js("{ try { localStorage.setItem('sonicwave-accent', css); } catch (e) {} }")

/** A color as CSS ("#ff7a1a"). */
private fun cssColor(argb: Int): String = "#" + (argb and 0xFFFFFF).toString(16).padStart(6, '0')

/**
 * Keeps a picture of the main screen for the next start, which shows it the moment the page opens (index.html) while
 * the app gets ready underneath, so opening feels instant. Taken a few seconds after the library is on screen (once
 * the covers are in), and again when the main screen is back after a while; only of the main screen, with the whole
 * library in. Only the signed-in person's, and index.html shows it only to them.
 */
private suspend fun keepSnapshots(redraw: androidx.compose.runtime.MutableIntState) {
    var last = 0L
    androidx.compose.runtime.snapshotFlow { WebHost.atHome }.collect { home ->
        if (!home) return@collect
        delay(if (last == 0L) 5_000 else 2_000)
        val now = jvmcompat.JSystem.currentTimeMillis()
        if (!WebHost.atHome || now - last < 120_000 || !Server.signedIn) return@collect
        if (com.andy.jellywave.Library.filling || com.andy.jellywave.Library.visible().isEmpty()) return@collect
        last = now
        // Drawn again, and the picture taken right after (the browser clears what was drawn once it's on screen). A
        // frame that wasn't drawn gives a blank picture, which isn't kept: then another try.
        for (attempt in 0 until 3) {
            redraw.intValue++
            androidx.compose.runtime.withFrameNanos { jsSnapshotAfterDraw(com.andy.jellywave.Settings.userId) }
            delay(200)
            if (jsSnapshotTaken()) break
        }
    }
}

private fun jsSnapshotTaken(): Boolean = js("globalThis.swSnapTaken === true")

/**
 * Right after this frame is drawn (a microtask runs after the drawing, before the browser shows it and clears it): the
 * screen as a JPEG, at up to twice the page's size, saved with the page size and whose it is. A blank one isn't kept.
 */
private fun jsSnapshotAfterDraw(user: String): Unit = js(
    """{
    globalThis.swSnapTaken = false;
    queueMicrotask(function () {
        try {
            var c = document.querySelector('canvas');
            if (!c || !c.width || !c.height) return;
            var dpr = window.devicePixelRatio || 1, scale = Math.min(2, dpr) / dpr;
            var w = Math.round(c.width * scale), h = Math.round(c.height * scale);
            var o = document.createElement('canvas');
            o.width = w; o.height = h;
            var g = o.getContext('2d');
            g.drawImage(c, 0, 0, w, h);
            var px = g.getImageData(Math.floor(w / 2), Math.floor(h / 2), 1, 1).data, corner = g.getImageData(1, 1, 1, 1).data;
            if (px[3] < 255 || corner[3] < 255) return;
            var img = o.toDataURL('image/jpeg', 0.72);
            localStorage.setItem('sonicwave-snapshot', JSON.stringify({ img: img, w: innerWidth, h: innerHeight, user: user, at: Date.now() }));
            globalThis.swSnapTaken = true;
        } catch (e) {
            try { localStorage.removeItem('sonicwave-snapshot'); } catch (x) {}
        }
    });
}"""
)

/** Drops the kept picture when it isn't [user]'s (signed out, or another account). */
private fun jsKeepSnapshotOf(user: String): Unit = js(
    """{
    try {
        var s = JSON.parse(localStorage.getItem('sonicwave-snapshot') || 'null');
        if (s && (!user || s.user !== user)) localStorage.removeItem('sonicwave-snapshot');
    } catch (e) {}
}"""
)

/** A touch screen as the main way in (a phone or tablet, not a computer with a touch pad). */
private fun jsTouchScreen(): Boolean = js("!!(window.matchMedia && window.matchMedia('(pointer: coarse)').matches)")
