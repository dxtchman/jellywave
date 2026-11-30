package com.andy.jellywave

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray

/**
 * Blocked songs: gone from the whole app (albums, artists, search, playlists, mixes, radio, the DJ and the queue) but
 * left alone on the server. Stronger than the thumbs down, which only keeps a song out of what's picked for you.
 * Each sign-in keeps its own list (Settings → Library → Blocked songs, where they can be let back in).
 */
object Blocked {
    private var loadedFor: String? = null
    private var cache: Set<String> = emptySet()
    /** Goes up on every change, so whatever shows the list (or hides the songs) redraws. */
    private var version by mutableIntStateOf(0)

    private fun prefKey() = Servers.pk("blocked_songs")

    /** The blocked songs' keys, for the signed-in account. */
    val keys: Set<String>
        get() {
            @Suppress("UNUSED_EXPRESSION") version
            val acct = Settings.serverAccount
            if (loadedFor != acct) {
                loadedFor = acct
                cache = runCatching {
                    val a = JSONArray(Settings.prefs.getString(prefKey(), "[]"))
                    (0 until a.length()).map { a.getString(it) }.toSet()
                }.getOrDefault(emptySet())
            }
            return cache
        }

    fun has(t: Track) = t.key in keys

    /** [list] without blocked songs. */
    fun filter(list: List<Track>): List<Track> {
        val k = keys
        return if (k.isEmpty()) list else list.filter { it.key !in k }
    }

    private fun save(set: Set<String>) {
        cache = set
        version++
        Settings.prefs.edit().putString(prefKey(), JSONArray(set.toList()).toString()).apply()
    }

    /** Blocks a song: on to the next one if it's playing, and out of the queue. */
    fun block(t: Track) {
        save(keys + t.key)
        if (PlayerUi.currentKey == t.key) PlayerUi.next()
        PlayerUi.removeAll(t.key)
        Library.toast("Blocked. Let it back in from Settings → Library → Blocked songs.")
    }

    fun unblock(key: String) {
        save(keys - key)
        Library.toast("Unblocked")
    }
}
