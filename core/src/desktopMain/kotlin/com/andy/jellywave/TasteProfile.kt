package com.andy.jellywave

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * The genres and artists each Jellyfin user picked the first time they signed in. Saved on the phone and in the
 * user's display preferences on the server, so it follows them to other phones; every user (including ones who
 * signed in before this existed) is asked once.
 */
object TasteProfile {
    private const val SERVER_KEY = "jellywaveTaste"
    private val scope = MainScope()

    /** Picked genre ids (see [Taste.GENRES]), in the order they were picked. */
    var genres by mutableStateOf(listOf<String>())
        private set
    /** Picked artist names. */
    var artists by mutableStateOf(listOf<String>())
        private set
    /** Picked artists as [Taste.normName] keys. */
    var artistKeys by mutableStateOf(setOf<String>())
        private set
    /** True while the picker should be on screen. */
    var asking by mutableStateOf(false)
        private set
    /** The picks themselves, as a number: the same picks give the same one each time the app opens (unlike [version]). */
    fun stamp(): Int = (genres.joinToString(",") + "/" + artists.joinToString(",")).hashCode()

    /** Goes up whenever the picks change, so mixes rebuild. */
    var version by mutableIntStateOf(0)
        private set

    private var loadedFor: String? = null
    private var checking = false
    /** Set by "Run setup again": ask again once the (new) server's songs are in. */
    var askNext = false
    /** The picker was opened by setup (first run or Run setup again): it starts with "Continue with Spotify". */
    var fromSetup = false
    private var syncedForPicker = false

    private fun localKey(uid: String) = "taste_$uid"

    private fun use(json: String?) {
        val o = runCatching { JSONObject(json ?: "{}") }.getOrDefault(JSONObject())
        fun list(k: String) = o.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() } }.orEmpty()
        genres = list("genres").filter { Taste.genre(it) != null }
        artists = list("artists")
        artistKeys = artists.map { Taste.normName(it) }.filter { it.isNotEmpty() }.toSet()
        version++
    }

    /** Loads the signed-in user's picks from the phone (nothing when signed out). Not called during composition. */
    private fun loadLocal() {
        val uid = if (Server.signedIn) Settings.userId else ""
        if (loadedFor == uid) return
        loadedFor = uid
        use(if (uid.isEmpty()) null else Settings.prefs.getString(localKey(uid), null))
    }

    /**
     * Shows the picker if this user hasn't been through it. Waits for the first library sync, and checks the
     * server first in case they already picked on another phone. Safe to call often.
     */
    fun check() {
        loadLocal()
        if (!Server.signedIn || asking || checking) return
        // A first sync shows songs as they arrive: the picker waits for all of them (the sync checks again when done).
        if (Library.filling) return
        if (askNext && Library.remote.isNotEmpty()) {
            askNext = false
            fromSetup = true
            asking = true
            return
        }
        val uid = Settings.userId
        if (Settings.prefs.contains(localKey(uid))) return
        if (Library.remote.isEmpty()) return
        // Songs saved by older versions have one genre each and no artist popularity yet: sync once first so the
        // picker has both (the sync calls this again when it's done).
        if (!syncedForPicker && Server.online() && (Analysis.artistFans.isEmpty() || Library.remote.none { it.genres.isNotEmpty() })) {
            syncedForPicker = true
            if (!Library.syncing) Library.sync()
            return
        }
        checking = true
        scope.launch {
            val saved = runCatching { Server.api.getServerPref(SERVER_KEY) }
            checking = false
            if (uid != Settings.userId || !Server.signedIn) return@launch
            val json = saved.getOrNull()
            if (json != null && runCatching { JSONObject(json) }.isSuccess) {
                Settings.prefs.edit().putString(localKey(uid), json).apply()
                loadedFor = null
                loadLocal()
            } else {
                asking = true
            }
        }
    }

    /** Another account is signed in: its own genre and artist picks, right away (nothing of the last person's). */
    fun accountChanged() {
        loadedFor = null
        syncedForPicker = false
        loadLocal()
    }

    /** Opens the picker again (from Settings) to change the picks. */
    fun edit() {
        if (Server.signedIn) asking = true
    }

    /** Closes the picker. Skipping the first time counts as done, with nothing picked. */
    fun close(genres: List<String>?, artists: List<String>?) {
        asking = false
        fromSetup = false
        val uid = Settings.userId
        if (!Server.signedIn) return
        if (genres == null || artists == null) {
            if (Settings.prefs.contains(localKey(uid))) return
            save(uid, emptyList(), emptyList(), skipped = true)
        } else {
            save(uid, genres, artists, skipped = false)
        }
    }

    private fun save(uid: String, genres: List<String>, artists: List<String>, skipped: Boolean) {
        val json = JSONObject()
            .put("genres", JSONArray(genres))
            .put("artists", JSONArray(artists))
            .put("skipped", skipped)
            .put("at", System.currentTimeMillis() / 1000)
            .toString()
        Settings.prefs.edit().putString(localKey(uid), json).apply()
        loadedFor = uid
        use(json)
        scope.launch { runCatching { Server.api.setServerPref(SERVER_KEY, json) } }
    }

    /** "Hip-Hop & Rap, House • 6 artists", for Settings. */
    fun describe(): String {
        if (genres.isEmpty() && artists.isEmpty()) return "Not picked yet. Tap to pick your favorite genres and artists."
        val g = genres.mapNotNull { Taste.genre(it)?.name }.joinToString(", ")
        val a = if (artists.size == 1) "1 artist" else "${artists.size} artists"
        return listOf(g, a).filter { it.isNotBlank() }.joinToString(" • ")
    }
}
