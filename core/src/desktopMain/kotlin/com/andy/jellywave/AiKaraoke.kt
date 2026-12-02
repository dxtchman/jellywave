package com.andy.jellywave

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.media3.common.MediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * AI karaoke from your PC (see the PC's karaoke.py), reached at <Jellyfin address>/jellywave/voice/karaoke/
 * through the same tunnel as the DJ voice:
 *
 *  - **Lyric timing**: songs that only have plain lyrics (no timestamps anywhere) are sent to the PC, which pulls
 *    the singer out of the song and lines each word up with the voice. The result is saved like any other lyrics.
 *  - **Sing mode vocals**: the PC splits the song into instrumental and vocals (one 4-channel file); the phone
 *    swaps it in for the song and the vocals slider mixes the two live, so the singer really disappears. The
 *    simpler on-phone filter ([Karaoke]) is used until it's ready, or when the PC is off.
 *
 * Songs only on the phone are found on the server by title, artist and length; if Jellyfin doesn't have them
 * they're uploaded on Wi-Fi (once the web server allows it).
 */
object AiKaraoke {
    private val scope = MainScope()
    private val main = Handler(Looper.getMainLooper())
    private val json = "application/json".toMediaType()
    @Volatile private var downUntil = 0L
    @Volatile private var uploadsBlocked = false
    @Volatile private var stemsBroken = false
    private const val EXTRA = "jw_stems"
    private const val POLL_MS = 2000L
    private const val GIVE_UP_MS = 4 * 60_000L

    /** Keys of songs whose lyrics are being timed right now, for the lyrics screen. */
    var timing by mutableStateOf(setOf<String>())
        private set

    /** What Sing mode's AI vocals are doing, for the lyrics screen ("" = nothing to say). */
    var status by mutableStateOf("")
        private set

    private val readyFiles = HashMap<String, String>() // track key -> stems file path on the server
    private var stemsJob: Job? = null
    private var stemsFor: String? = null

    fun usable() = Server.signedIn && Server.hasCompanion && !Settings.offline && System.currentTimeMillis() > downUntil

    private fun base() = Settings.server.trimEnd('/') + "/jellywave/voice/karaoke/"

    /** True for the stems address, which needs the Jellyfin sign-in header (added by the player's data source). */
    fun isStemsUrl(url: String) = url.contains("/jellywave/voice/karaoke/file/")

    fun isStems(item: MediaItem?) = item?.requestMetadata?.extras?.getBoolean(EXTRA) == true

    private fun uploadId(t: Track): String =
        MessageDigest.getInstance("SHA-1").digest(("jw:" + t.key).toByteArray()).joinToString("") { "%02x".format(it) }.take(32)

    private fun songBody(t: Track, upload: Boolean): JSONObject? = when (t.source) {
        Source.JELLYFIN -> JSONObject().put("item", t.id)
        Source.LOCAL -> if (upload) JSONObject().put("upload", uploadId(t))
        else JSONObject().put("title", t.title).put("artist", t.artist).put("duration", t.durationMs / 1000.0)
        Source.PODCAST -> null
    }

    private class Reply(val code: Int, val body: JSONObject)

    // await(): the web version doesn't make the page wait (Sing mode asks every few seconds while the PC works).
    private suspend fun post(path: String, body: JSONObject): Reply? = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder().url(base() + path).header("Authorization", Server.authHeader())
                .post(body.toString().toRequestBody(json)).build()
            Server.http.newCall(req).await().use { r ->
                val text = r.body?.string().orEmpty()
                // 502/504: the PC is off or the tunnel is down. Leave it alone for a few minutes.
                if (r.code == 502 || r.code == 503 || r.code == 504) { downUntil = System.currentTimeMillis() + 5 * 60_000; return@use null }
                Reply(r.code, runCatching { JSONObject(text) }.getOrDefault(JSONObject()))
            }
        } catch (e: Exception) {
            downUntil = System.currentTimeMillis() + 2 * 60_000
            null
        }
    }

    /** Sends a phone-only song to the PC. Only on Wi-Fi; false when it can't be sent. */
    private suspend fun upload(t: Track): Boolean = withContext(Dispatchers.IO) {
        if (uploadsBlocked || Server.onMeteredNetwork() || t.path.isEmpty()) return@withContext false
        val f = File(t.path)
        if (!f.canRead() || f.length() > 190L * 1024 * 1024) return@withContext false
        try {
            val ext = f.extension.lowercase().filter { it.isLetterOrDigit() }.take(8).ifEmpty { "audio" }
            val req = Request.Builder().url(base() + "upload?id=${uploadId(t)}&ext=$ext")
                .header("Authorization", Server.authHeader())
                .post(f.asRequestBody("application/octet-stream".toMediaType())).build()
            Server.http.newCall(req).await().use { r ->
                if (r.code == 413 || r.code == 404) uploadsBlocked = true // the web server doesn't take uploads (yet)
                r.isSuccessful
            }
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Asks the PC for [path] (stems or lyrics) and waits until it's done. Returns the finished reply, or null
     * (not on the server, PC off, failed, or taking too long).
     */
    private suspend fun await(path: String, t: Track, extra: JSONObject.() -> Unit, progress: (Float) -> Unit): JSONObject? {
        var upload = false
        val started = System.currentTimeMillis()
        while (System.currentTimeMillis() - started < GIVE_UP_MS) {
            if (!usable()) return null
            val body = songBody(t, upload)?.apply(extra) ?: return null
            val r = post(path, body) ?: return null
            when {
                r.code == 404 && t.source == Source.LOCAL && !upload -> {
                    // Not in Jellyfin: send the phone's copy (if allowed), then ask again by upload id.
                    if (!upload(t)) return null
                    upload = true
                    continue
                }
                r.code == 409 && t.source == Source.LOCAL -> {
                    if (!upload(t)) return null
                    continue
                }
                r.code != 200 -> return null
            }
            when (r.body.optString("state")) {
                "done" -> return r.body
                "error" -> return null
                else -> progress(r.body.optDouble("progress", 0.0).toFloat())
            }
            delay(POLL_MS)
        }
        return null
    }

    // ---------------- lyric timing ----------------

    private val asked = HashSet<String>()

    /**
     * Times plain lyrics with the PC, in the background. [done] gets the timed lyrics (enhanced LRC) on the main
     * thread, or isn't called. Each song is tried once per app run.
     */
    fun timeLyrics(t: Track, plain: String, done: (String) -> Unit) {
        scope.launch {
            if (t.source == Source.PODCAST || !usable() || !asked.add(t.key)) return@launch
            timing = timing + t.key
            try {
                // The web server limits how much can be sent; for long lyrics the PC uses its own copy.
                val send = plain.takeIf { it.isNotBlank() && it.toByteArray().size < 7000 }
                val r = await("lyrics", t, { if (send != null) put("lyrics", send) }) {}
                val lrc = r?.optString("lrc").orEmpty()
                if (Lyrics.hasWordTimes(lrc)) done(lrc)
            } finally {
                timing = timing - t.key
            }
        }
    }

    // ---------------- Sing mode stems ----------------

    /** Starts watching Sing mode and the playing song. Called once at startup. */
    fun start() {
        scope.launch {
            snapshotFlow { Karaoke.on to PlayerUi.currentKey }.collect { (on, key) ->
                val t = Library.get(key)
                if (!on || t == null) {
                    stemsJob?.cancel(); stemsJob = null; stemsFor = null
                    status = ""
                    return@collect
                }
                if (stemsFor == t.key) return@collect
                prepare(t)
            }
        }
    }

    private fun prepare(t: Track) {
        stemsJob?.cancel()
        stemsFor = t.key
        if (Engine.casting || Engine.bitPerfect || t.source == Source.PODCAST) { status = ""; return }
        if (isStems(Engine.player?.currentMediaItem)) { status = "AI vocals ✓"; prefetchNext(); return }
        if (stemsBroken) { status = "Sing mode isn't available on this song (AI vocals didn't play on this phone)"; return }
        if (!usable()) { status = "Sing mode needs your PC (it isn't reachable)"; return }
        stemsJob = scope.launch {
            status = "Getting this song ready for Sing mode… about 30 seconds"
            val r = await("stems", t, {}) { p -> status = "Getting this song ready for Sing mode… ${(p * 100).toInt()}%" }
            val file = r?.optString("file").orEmpty()
            if (file.isEmpty()) {
                status = if (t.source == Source.LOCAL && uploadsBlocked) "Basic vocal filter (this song isn't on your server)"
                else "Basic vocal filter (AI vocals unavailable for this song)"
                return@launch
            }
            readyFiles[t.key] = file
            if (PlayerUi.currentKey == t.key && Karaoke.on) swapIn(t.key, current = true)
            status = "AI vocals ✓"
            prefetchNext()
        }
    }

    /** While singing, gets the next song in the queue ready too, so it starts with AI vocals. */
    private fun prefetchNext() {
        main.post {
            val p = Engine.player ?: return@post
            val i = p.nextMediaItemIndex
            if (i < 0 || i >= p.mediaItemCount) return@post
            val nextItem = p.getMediaItemAt(i)
            val next = Library.get(nextItem.mediaId) ?: return@post
            if (isStems(nextItem) || stemsBroken || next.source == Source.PODCAST || !usable()) return@post
            scope.launch {
                val r = await("stems", next, { put("soon", true) }) {}
                val file = r?.optString("file").orEmpty()
                if (file.isNotEmpty() && Karaoke.on) {
                    readyFiles[next.key] = file
                    swapIn(next.key, current = false)
                }
            }
        }
    }

    /** Puts the stems in place of the song in the queue (for the playing song, at the same spot in it). */
    private fun swapIn(key: String, current: Boolean) {
        main.post {
            val p = Engine.player ?: return@post
            if (Engine.casting) return@post
            val file = readyFiles[key] ?: return@post
            val idx = if (current) p.currentMediaItemIndex else p.nextMediaItemIndex
            if (idx < 0 || idx >= p.mediaItemCount) return@post
            val old = p.getMediaItemAt(idx)
            if (old.mediaId != key || isStems(old)) return@post
            val extras = Bundle(old.requestMetadata.extras ?: Bundle()).apply { putBoolean(EXTRA, true) }
            val item = old.buildUpon().setUri(base() + file)
                .setRequestMetadata(old.requestMetadata.buildUpon().setExtras(extras).build()).build()
            if (current) {
                val pos = p.currentPosition
                val playing = p.playWhenReady
                p.replaceMediaItem(idx, item)
                p.seekTo(idx, pos)
                p.playWhenReady = playing
            } else {
                p.replaceMediaItem(idx, item)
            }
        }
    }

    /**
     * The stems wouldn't play (the phone couldn't decode them): goes back to the normal song and sticks to the
     * on-phone filter. Called by the player on an error. True if it handled it.
     */
    fun recover(): Boolean {
        val p = Engine.player ?: return false
        val item = p.currentMediaItem ?: return false
        if (!isStems(item)) return false
        val normal = Library.mediaItemFor(item.mediaId) ?: return false
        val pos = p.currentPosition
        val idx = p.currentMediaItemIndex
        p.replaceMediaItem(idx, normal)
        p.seekTo(idx, pos)
        p.prepare()
        p.play()
        readyFiles.remove(item.mediaId)
        stemsBroken = true
        status = "Sing mode isn't available on this song (AI vocals didn't play on this phone)"
        return true
    }
}
