package com.andy.jellywave

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.security.MessageDigest

/** True while a private session is on: nothing is recorded, reported or shared. */
fun privateSession(): Boolean = Settings.privateUntil > System.currentTimeMillis()

// ---------------- Other Jellyfin devices ----------------

/** A Jellyfin app on another device (TV, PC, phone) that this phone can control. */
data class RemoteDevice(
    val id: String,
    val name: String,
    val client: String,
    val nowPlaying: String?,
    val paused: Boolean,
)

object Remote {
    private fun base() = JellyfinApi.apiBase(Server.kind, Settings.server)
    private fun Request.Builder.signed() = apply { Server.api.authHeaders().forEach { (k, v) -> header(k, v) } }

    suspend fun devices(): List<RemoteDevice> = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("${base()}/Sessions?ControllableByUserId=${Settings.userId}&ActiveWithinSeconds=960")
            .signed()
            .build()
        val body = Server.http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            r.body?.string() ?: "[]"
        }
        val arr = JSONArray(body)
        (0 until arr.length()).map { arr.getJSONObject(it) }
            .filter { it.str("DeviceId") != Settings.deviceId && it.optBoolean("SupportsRemoteControl", true) }
            .map { o ->
                val np = o.optJSONObject("NowPlayingItem")
                RemoteDevice(
                    id = o.str("Id"),
                    name = o.str("DeviceName", "Device"),
                    client = o.str("Client"),
                    nowPlaying = np?.let { n -> listOf(n.str("Name"), n.optJSONArray("Artists")?.optString(0).orEmpty()).filter { it.isNotBlank() }.joinToString(" • ") },
                    paused = o.optJSONObject("PlayState")?.optBoolean("IsPaused") == true,
                )
            }
    }

    private suspend fun post(path: String) = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url(base() + path)
            .signed()
            .post("".toRequestBody(null))
            .build()
        Server.http.newCall(req).execute().use { r -> if (!r.isSuccessful) throw IOException("HTTP ${r.code}") }
    }

    /** command: PlayPause, NextTrack, PreviousTrack, Stop */
    suspend fun command(sessionId: String, command: String) = post("/Sessions/$sessionId/Playing/$command")

    /** Plays these Jellyfin songs on the other device. */
    suspend fun playOn(sessionId: String, itemIds: List<String>, startIndex: Int) =
        post("/Sessions/$sessionId/Playing?playCommand=PlayNow&itemIds=${itemIds.take(300).joinToString(",") { it.substringAfter('~') }}&startIndex=$startIndex")
}

// ---------------- Scrobbling: ListenBrainz and Last.fm ----------------

object Scrobbler {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = "application/json".toMediaType()
    private const val LASTFM = "https://ws.audioscrobbler.com/2.0/"

    var lastError by mutableStateOf<String?>(null)
        private set

    private fun md5(s: String) = MessageDigest.getInstance("MD5").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun mainArtist(t: Track) = t.artist.split(", ").first()

    fun nowPlaying(t: Track) {
        if (privateSession()) return
        scope.launch {
            if (Settings.lbToken.isNotBlank()) runCatching { listenBrainz("playing_now", listOf(t to 0L)) }
            if (Settings.lfmSession.isNotBlank()) runCatching {
                lastfm(mapOf("method" to "track.updateNowPlaying", "artist" to mainArtist(t), "track" to t.title, "album" to t.album, "duration" to (t.durationMs / 1000).toString()))
            }
        }
    }

    /** Records a finished listen. Failed ones are kept and retried later. */
    fun scrobble(t: Track, startedAtSec: Long) {
        if (privateSession()) return
        if (Settings.lbToken.isBlank() && Settings.lfmSession.isBlank()) return
        val p = Settings.prefs
        p.edit().putString("scrobble_queue", (p.getString("scrobble_queue", "")!! + "\n" + t.key + "|" + startedAtSec).trim()).apply()
        flush()
    }

    fun flush() {
        scope.launch {
            val p = Settings.prefs
            val lines = p.getString("scrobble_queue", "")!!.split('\n').filter { it.contains('|') }
            if (lines.isEmpty()) return@launch
            val items = lines.mapNotNull { l -> Library.get(l.substringBefore('|'))?.let { it to l.substringAfter('|').toLong() } }
            var ok = true
            try {
                if (Settings.lbToken.isNotBlank()) items.chunked(50).forEach { listenBrainz("import", it) }
                if (Settings.lfmSession.isNotBlank()) items.chunked(50).forEach { chunk ->
                    val params = HashMap<String, String>()
                    params["method"] = "track.scrobble"
                    chunk.forEachIndexed { i, (t, ts) ->
                        params["artist[$i]"] = mainArtist(t)
                        params["track[$i]"] = t.title
                        params["album[$i]"] = t.album
                        params["timestamp[$i]"] = ts.toString()
                        params["duration[$i]"] = (t.durationMs / 1000).toString()
                    }
                    lastfm(params)
                }
                withContext(Dispatchers.Main) { lastError = null }
            } catch (e: Exception) {
                ok = false
                withContext(Dispatchers.Main) { lastError = e.message }
            }
            if (ok) p.edit().putString("scrobble_queue", "").apply()
        }
    }

    private fun listenBrainz(type: String, items: List<Pair<Track, Long>>) {
        val payload = JSONArray()
        items.forEach { (t, ts) ->
            val meta = JSONObject().put("artist_name", mainArtist(t)).put("track_name", t.title).put("release_name", t.album)
                .put("additional_info", JSONObject().put("media_player", "Jellywave").put("duration_ms", t.durationMs))
            val o = JSONObject().put("track_metadata", meta)
            if (type != "playing_now") o.put("listened_at", ts)
            payload.put(o)
        }
        val body = JSONObject().put("listen_type", if (type == "import" && items.size == 1) "single" else type).put("payload", payload)
        val req = Request.Builder().url("https://api.listenbrainz.org/1/submit-listens")
            .header("Authorization", "Token ${Settings.lbToken.trim()}")
            .post(body.toString().toRequestBody(json)).build()
        Server.http.newCall(req).execute().use { r -> if (!r.isSuccessful) throw IOException("ListenBrainz HTTP ${r.code}") }
    }

    private fun sign(params: Map<String, String>): String =
        md5(params.toSortedMap().entries.joinToString("") { it.key + it.value } + Settings.lfmSecret.trim())

    private fun lastfm(extra: Map<String, String>): JSONObject {
        val params = HashMap(extra)
        params["api_key"] = Settings.lfmKey.trim()
        if (Settings.lfmSession.isNotBlank()) params["sk"] = Settings.lfmSession
        params["api_sig"] = sign(params)
        val form = FormBody.Builder()
        params.forEach { (k, v) -> form.add(k, v) }
        form.add("format", "json")
        val req = Request.Builder().url(LASTFM).post(form.build()).build()
        Server.http.newCall(req).execute().use { r ->
            val o = JSONObject(r.body?.string() ?: "{}")
            if (!r.isSuccessful || o.has("error")) throw IOException("Last.fm: " + o.str("message", "HTTP ${r.code}"))
            return o
        }
    }

    /** Signs in to Last.fm with your API key/secret and account, and saves the session. */
    suspend fun lastfmLogin(user: String, pass: String) = withContext(Dispatchers.IO) {
        val params = hashMapOf("method" to "auth.getMobileSession", "username" to user, "password" to pass, "api_key" to Settings.lfmKey.trim())
        params["api_sig"] = sign(params)
        val form = FormBody.Builder()
        params.forEach { (k, v) -> form.add(k, v) }
        form.add("format", "json")
        val o = Server.http.newCall(Request.Builder().url(LASTFM).post(form.build()).build()).execute().use { r -> JSONObject(r.body?.string() ?: "{}") }
        if (o.has("error")) throw IOException(o.str("message", "Last.fm sign-in failed"))
        val key = o.getJSONObject("session").str("key")
        withContext(Dispatchers.Main) {
            Settings.lfmSession = key
            Settings.lfmUser = user
        }
    }
}

// ---------------- Discord: post what's playing to a channel ----------------

/**
 * Posts "now playing" to a Discord channel through a webhook (Server Settings → Integrations → Webhooks).
 * Discord doesn't let phone apps set your profile's status, so a channel post is the allowed way to share.
 */
object DiscordShare {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val h = Handler(Looper.getMainLooper())
    private var pending: Runnable? = null
    private var lastKey: String? = null

    /** Called when a song starts; posts only if it's still playing 30 seconds later, so skips don't spam. */
    fun songStarted(t: Track) {
        if (!Settings.discordAuto || Settings.discordWebhook.isBlank() || privateSession()) return
        pending?.let { h.removeCallbacks(it) }
        val r = Runnable {
            if (Engine.player?.currentMediaItem?.mediaId == t.key && lastKey != t.key) post(t)
        }
        pending = r
        h.postDelayed(r, 30_000)
    }

    fun post(t: Track, manual: Boolean = false) {
        val url = Settings.discordWebhook.trim()
        if (url.isBlank()) return Library.toast("Add a Discord webhook in Settings first")
        lastKey = t.key
        scope.launch {
            try {
                val art = t.art?.takeIf { Server.isServerArt(it) }?.let { Server.imageUrl(it, 300) }
                val embed = JSONObject()
                    .put("author", JSONObject().put("name", "${Settings.djName.ifBlank { Settings.userName.ifBlank { "Someone" } }} is listening to"))
                    .put("title", t.title)
                    .put("description", "${t.artist}\n*${t.album}*")
                    .put("color", 0xB66CF0)
                    .put("footer", JSONObject().put("text", "Jellywave"))
                if (art != null && !Settings.server.contains("192.168.") && !Settings.server.contains("://10.")) embed.put("thumbnail", JSONObject().put("url", art))
                val body = JSONObject().put("username", "Jellywave").put("embeds", JSONArray().put(embed))
                val req = Request.Builder().url(url).post(body.toString().toRequestBody("application/json".toMediaType())).build()
                Server.http.newCall(req).execute().use { r -> if (!r.isSuccessful) throw IOException("HTTP ${r.code}") }
                if (manual) withContext(Dispatchers.Main) { Library.toast("Shared to Discord") }
            } catch (e: Exception) {
                if (manual) withContext(Dispatchers.Main) { Library.toast("Discord post failed: ${e.message}") }
            }
        }
    }
}
