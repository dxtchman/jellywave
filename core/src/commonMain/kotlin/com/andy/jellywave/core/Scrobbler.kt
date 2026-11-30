package com.andy.jellywave.core

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/**
 * Scrobbling to ListenBrainz and Last.fm (like the Android app): "now playing" when a song starts, and a listen once
 * half of it (or four minutes) was heard. Each sign-in has its own accounts, kept on this phone. Listens that fail
 * to send are kept and sent with the next one. Nothing is sent in a private session.
 */
object Scrobbler {
    private const val LASTFM = "https://ws.audioscrobbler.com/2.0/"

    var lastError by mutableStateOf<String?>(null)
        private set

    /** A setting of the signed-in account's own. */
    private fun key(app: AppState, name: String) = "${app.active?.id ?: "none"}_$name"
    fun get(app: AppState, name: String): String = app.platform.settings.getString(key(app, name), "")
    fun set(app: AppState, name: String, value: String) { app.platform.settings.putString(key(app, name), value.trim()); version++ }

    /** Goes up when a setting changes, so the settings screen redraws. */
    var version by mutableStateOf(0)
        private set

    private fun lbToken(app: AppState) = get(app, "lb_token")
    private fun lfmSession(app: AppState) = get(app, "lfm_session")
    fun on(app: AppState) = lbToken(app).isNotBlank() || lfmSession(app).isNotBlank()

    private fun mainArtist(t: Track) = t.artist.split(", ").first()

    fun nowPlaying(app: AppState, t: Track) {
        if (app.privateSession || !on(app) || RadioBrowser.isRadio(t)) return
        app.scope.launch {
            if (lbToken(app).isNotBlank()) runCatching { listenBrainz(app, "playing_now", listOf(t to 0L)) }
            if (lfmSession(app).isNotBlank()) runCatching {
                lastfm(app, mapOf("method" to "track.updateNowPlaying", "artist" to mainArtist(t), "track" to t.title, "album" to t.album, "duration" to (t.durationMs / 1000).toString()))
            }
        }
    }

    /** A song was left or ended after [heardMs]: a listen when it was heard long enough. */
    fun listened(app: AppState, t: Track, heardMs: Long, startedAtSec: Long) {
        if (app.privateSession || !on(app) || RadioBrowser.isRadio(t) || startedAtSec <= 0) return
        val enough = heardMs >= 30_000 && (heardMs >= t.durationMs / 2 || heardMs >= 240_000)
        if (!enough) return
        val q = get(app, "scrobble_queue")
        set(app, "scrobble_queue", (q + "\n" + t.key + "|" + startedAtSec).trim())
        flush(app)
    }

    fun flush(app: AppState) {
        app.scope.launch {
            val lines = get(app, "scrobble_queue").split('\n').filter { it.contains('|') }
            if (lines.isEmpty()) return@launch
            val items = lines.mapNotNull { l -> app.track(l.substringBefore('|'))?.let { it to (l.substringAfter('|').toLongOrNull() ?: 0L) } }
            try {
                if (lbToken(app).isNotBlank()) items.chunked(50).forEach { listenBrainz(app, "import", it) }
                if (lfmSession(app).isNotBlank()) items.chunked(50).forEach { chunk ->
                    val params = HashMap<String, String>()
                    params["method"] = "track.scrobble"
                    chunk.forEachIndexed { i, (t, ts) ->
                        params["artist[$i]"] = mainArtist(t)
                        params["track[$i]"] = t.title
                        params["album[$i]"] = t.album
                        params["timestamp[$i]"] = ts.toString()
                        params["duration[$i]"] = (t.durationMs / 1000).toString()
                    }
                    lastfm(app, params)
                }
                lastError = null
                set(app, "scrobble_queue", "")
            } catch (e: Exception) {
                lastError = e.message
            }
        }
    }

    private suspend fun listenBrainz(app: AppState, type: String, items: List<Pair<Track, Long>>) {
        val payload = JsonArray(items.map { (t, ts) ->
            buildJsonObject {
                putJsonObject("track_metadata") {
                    put("artist_name", mainArtist(t))
                    put("track_name", t.title)
                    put("release_name", t.album)
                    putJsonObject("additional_info") { put("media_player", "Sonicwave"); put("duration_ms", t.durationMs) }
                }
                if (type != "playing_now") put("listened_at", ts)
            }
        })
        val body = buildJsonObject {
            put("listen_type", if (type == "import" && items.size == 1) "single" else type)
            put("payload", payload)
        }
        val r = Http.call("POST", "https://api.listenbrainz.org/1/submit-listens", mapOf("Authorization" to "Token ${lbToken(app)}"), body.toString())
        if (!r.ok) throw ServerError("ListenBrainz HTTP ${r.code}")
    }

    /** Last.fm's signature: every parameter (sorted, joined) and the shared secret, through md5. */
    internal fun sign(params: Map<String, String>, secret: String): String =
        Md5.hex(params.entries.sortedBy { it.key }.joinToString("") { it.key + it.value } + secret)

    private suspend fun lastfm(app: AppState, extra: Map<String, String>): kotlinx.serialization.json.JsonObject {
        val params = HashMap(extra)
        params["api_key"] = get(app, "lfm_key")
        lfmSession(app).takeIf { it.isNotBlank() }?.let { params["sk"] = it }
        params["api_sig"] = sign(params, get(app, "lfm_secret"))
        return lastfmPost(params)
    }

    private suspend fun lastfmPost(params: Map<String, String>): kotlinx.serialization.json.JsonObject {
        val form = (params + ("format" to "json")).entries.joinToString("&") { urlEnc(it.key) + "=" + urlEnc(it.value) }
        val r = Http.call("POST", LASTFM, body = form, type = "application/x-www-form-urlencoded")
        val o = parseObj(r.body)
        if (!r.ok || o.has("error")) throw ServerError("Last.fm: " + o.str("message", "HTTP ${r.code}"))
        return o
    }

    /** Signs in to Last.fm with your API key and secret and your account, and keeps the session (not the password). */
    suspend fun lastfmLogin(app: AppState, user: String, pass: String) {
        val params = hashMapOf("method" to "auth.getMobileSession", "username" to user.trim(), "password" to pass, "api_key" to get(app, "lfm_key"))
        params["api_sig"] = sign(params, get(app, "lfm_secret"))
        val o = lastfmPost(params)
        val session = o.obj("session")?.str("key").orEmpty()
        if (session.isEmpty()) throw ServerError("Last.fm sign-in failed")
        set(app, "lfm_session", session)
        set(app, "lfm_user", user)
    }

    fun lastfmLogout(app: AppState) { set(app, "lfm_session", ""); set(app, "lfm_user", "") }
}
