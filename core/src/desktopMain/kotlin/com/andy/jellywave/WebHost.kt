package com.andy.jellywave

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * What the web version (Sonicwave Web, core/src/wasmJsMain) tells the app about where it runs. On the PC nothing
 * sets it, so everything here stays off.
 */
object WebHost {
    /** Running in a browser. */
    var isWeb = false
    /** A browser on a touch screen (a phone or tablet): hints say "hold", not "right click". */
    var touchScreen = false
    /** The Jellyfin server this page is served from (Sonicwave Web inside Jellyfin), or null. */
    var jellyfinUrl: String? = null
    /** Back to the Jellyfin page Sonicwave was opened from, or null when it wasn't opened from Jellyfin. */
    var backToJellyfin: (() -> Unit)? = null
    /** Shares a picture (the phone's share menu where the browser has one, or a download), or null on the PC. */
    var sharePicture: ((png: ByteArray, name: String, text: String) -> Unit)? = null
    /** Keeps the screen awake (Settings → Look → Keep the screen on), or null on the PC. */
    var keepScreenOn: ((Boolean) -> Unit)? = null
    /**
     * Reads a saved song list (the file at this path) the fast way, or null to read it the usual way. The web version's
     * own reader: reading a big library song by song through the browser's JSON took seconds on a phone.
     */
    var readTracks: ((path: String) -> List<Track>?)? = null
    /**
     * The server's sound measurements file (Analysis) as compact lines the app splits itself, or null to read it the
     * usual way: through the browser's JSON a value at a time it took ~4 s on a phone at every start.
     */
    var compactAnalysis: ((path: String) -> String?)? = null
    /** Signing in with the Jellyfin page's sign-in (setup shows "Signing in…" meanwhile). */
    var signingIn by mutableStateOf(false)
    /**
     * The main screen is showing with nothing over it (no player, page, setup or picker): what the app opens to. The
     * web version keeps a picture of it then, which its next start shows straight away while the app gets ready.
     */
    var atHome by mutableStateOf(false)

    /** Times [block] in the web version (printed to the browser's console), to see what keeps the page busy. */
    inline fun <T> timed(label: String, block: () -> T): T {
        if (!isWeb) return block()
        val t = System.currentTimeMillis()
        try {
            return block()
        } finally {
            println("Sonicwave: $label took ${System.currentTimeMillis() - t} ms")
        }
    }
}
