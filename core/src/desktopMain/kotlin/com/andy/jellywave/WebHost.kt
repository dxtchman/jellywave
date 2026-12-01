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
    /** The Jellyfin server this page is served from (Sonicwave Web inside Jellyfin), or null. */
    var jellyfinUrl: String? = null
    /** Back to the Jellyfin page Sonicwave was opened from, or null when it wasn't opened from Jellyfin. */
    var backToJellyfin: (() -> Unit)? = null
    /** Signing in with the Jellyfin page's sign-in (setup shows "Signing in…" meanwhile). */
    var signingIn by mutableStateOf(false)
}
