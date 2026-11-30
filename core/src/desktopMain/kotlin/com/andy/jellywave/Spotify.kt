package com.andy.jellywave

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.andy.jellywave.mix.ImportBatch
import com.andy.jellywave.mix.ImportedPlaylist
import com.andy.jellywave.mix.ImportedSong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.FormBody
import okhttp3.Request
import org.json.JSONObject
import java.net.ServerSocket
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.TimeUnit

/**
 * "Continue with Spotify": signs in to the listener's own Spotify account (Authorization Code with PKCE, no
 * secret) and reads what they've made there: liked songs, their own playlists, top and followed artists.
 *
 * Spotify only accepts https or 127.0.0.1 sign-in addresses now, so the phone catches the sign-in itself: a tiny
 * listener on 127.0.0.1 waits while the browser is open, and the page it answers with sends you back to the app.
 *
 * Spotify's terms: nothing read here is kept or sent anywhere. It only hearts matching songs in your own library,
 * makes playlists of your own files and picks your genres and artists; it never goes to the DJ's AI writer.
 * Spotify needs the developer app's owner to have Premium, so this works while you still have it.
 */
object Spotify {
    /** From the app at developer.spotify.com/dashboard, registered under the old name, Jellywave (not secret: PKCE doesn't use one). */
    const val CLIENT_ID = "d1d87d5bc4024622a6206fc85b09db48"
    private const val PORT = 8977
    const val REDIRECT = "http://127.0.0.1:$PORT/spotify-callback"
    private const val SCOPES = "user-library-read playlist-read-private playlist-read-collaborative user-top-read user-follow-read"

    val available get() = CLIENT_ID.isNotBlank()

    /** What was read, for the import screen and the first-run picker. */
    class Result(val batch: ImportBatch, val topArtists: List<String>, val followed: List<String>) {
        /** Top artists first (they say the most), then the ones you follow. */
        val artists: List<String> get() = (topArtists + followed).distinctBy { Taste.normName(it) }
    }

    /** "Waiting for Spotify…", "Reading your liked songs… 1,200", or null when idle. */
    var status by mutableStateOf<String?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    /** The latest read, until someone uses it ([take]). */
    var result by mutableStateOf<Result?>(null)
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val http by lazy { Server.http.newBuilder().callTimeout(30, TimeUnit.SECONDS).build() }
    @Volatile private var listening: ServerSocket? = null

    fun take(): Result? = result.also { result = null }

    /** Opens Spotify's sign-in in the browser and reads everything once you agree. */
    fun signIn(ctx: Context) {
        if (!available || status != null) return
        error = null
        result = null
        val verifier = random(64)
        val state = random(16)
        val challenge = Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()), Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
        val url = Uri.parse("https://accounts.spotify.com/authorize").buildUpon()
            .appendQueryParameter("client_id", CLIENT_ID)
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("redirect_uri", REDIRECT)
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("code_challenge", challenge)
            .appendQueryParameter("state", state)
            .appendQueryParameter("scope", SCOPES)
            .build()
        status = "Waiting for Spotify…"
        scope.launch {
            try {
                val code = waitForCode(state)
                status = "Signed in. Reading your Spotify…"
                val token = exchange(code, verifier)
                result = read(token)
            } catch (e: Exception) {
                error = e.message ?: "Spotify sign-in didn't work"
            } finally {
                status = null
            }
        }
        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { cancel(); error = "No browser to sign in with" }
    }

    fun cancel() {
        runCatching { listening?.close() }
        listening = null
    }

    private fun random(n: Int): String {
        val chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~"
        val r = SecureRandom()
        return String(CharArray(n) { chars[r.nextInt(chars.length)] })
    }

    // ------------------------------------------------------------------ catching the sign-in on the phone

    /** Waits (up to 5 minutes) for the browser to come back to 127.0.0.1 with Spotify's answer. */
    private fun waitForCode(state: String): String {
        cancel()
        val server = ServerSocket(PORT, 4, java.net.InetAddress.getByName("127.0.0.1")).also { listening = it }
        // Every connection gets its own thread: browsers (Firefox especially) open a spare connection that never
        // sends anything, and waiting on that one used to hold up the real answer behind it.
        val answers = java.util.concurrent.LinkedBlockingQueue<kotlin.Result<String>>()
        val acceptor = Thread({
            while (!server.isClosed) {
                val sock = runCatching { server.accept() }.getOrNull() ?: break
                Thread({ handle(sock, state, answers) }, "jw-spotify-conn").apply { isDaemon = true }.start()
            }
        }, "jw-spotify-listen").apply { isDaemon = true; start() }
        try {
            val got = answers.poll(5, java.util.concurrent.TimeUnit.MINUTES) ?: throw IllegalStateException("Spotify sign-in timed out")
            return got.getOrThrow()
        } finally {
            runCatching { server.close() }
            acceptor.interrupt()
            if (listening === server) listening = null
        }
    }

    /** One browser connection: answers it, and passes Spotify's answer on if this was the one carrying it. */
    private fun handle(sock: java.net.Socket, state: String, answers: java.util.concurrent.BlockingQueue<kotlin.Result<String>>) {
        runCatching {
            sock.use { s ->
                s.soTimeout = 20_000
                val line = s.getInputStream().bufferedReader().readLine() ?: return // "GET /spotify-callback?code=…&state=… HTTP/1.1"
                val path = line.split(' ').getOrNull(1).orEmpty()
                if (!path.startsWith("/spotify-callback")) { reply(s, 404, "Not here."); return }
                val q = Uri.parse("http://127.0.0.1$path")
                val err = q.getQueryParameter("error")
                val code = q.getQueryParameter("code")
                when {
                    q.getQueryParameter("state") != state -> {
                        reply(s, 400, "That sign-in was for an older attempt. Go back to Sonicwave and try again.")
                        answers.offer(kotlin.Result.failure(IllegalStateException("Spotify sign-in expired: try again")))
                    }
                    err != null -> {
                        reply(s, 200, "Spotify said no ($err). You can go back to Sonicwave.")
                        answers.offer(kotlin.Result.failure(IllegalStateException(if (err == "access_denied") "You didn't allow Sonicwave on Spotify" else "Spotify: $err")))
                    }
                    code != null -> {
                        reply(s, 200, "Connected! Going back to Sonicwave…")
                        answers.offer(kotlin.Result.success(code))
                    }
                    else -> reply(s, 400, "Something was missing. Go back to Sonicwave and try again.")
                }
            }
        }
    }

    /** A small page that sends you straight back to the app (and has a button in case the browser asks first). */
    private fun reply(s: java.net.Socket, code: Int, text: String) {
        val back = "intent://spotify-done#Intent;scheme=jellywave;package=${Library.app.packageName};end"
        val html = """<!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1">
            |<meta http-equiv="refresh" content="0;url=$back"><title>Sonicwave</title></head>
            |<body style="background:#0E0F14;color:#fff;font-family:sans-serif;text-align:center;padding:60px 24px">
            |<h2>$text</h2><p><a href="jellywave://spotify-done" style="display:inline-block;margin-top:16px;padding:14px 28px;border-radius:26px;background:#FF7A1A;color:#000;text-decoration:none;font-weight:bold">Back to Sonicwave</a></p>
            |</body></html>""".trimMargin()
        val body = html.toByteArray()
        val head = "HTTP/1.1 $code OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${body.size}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n"
        s.getOutputStream().apply { write(head.toByteArray()); write(body); flush() }
    }

    private fun exchange(code: String, verifier: String): String {
        val form = FormBody.Builder()
            .add("grant_type", "authorization_code").add("code", code).add("redirect_uri", REDIRECT)
            .add("client_id", CLIENT_ID).add("code_verifier", verifier).build()
        val req = Request.Builder().url("https://accounts.spotify.com/api/token").post(form).build()
        return http.newCall(req).execute().use { r ->
            val body = r.body?.string().orEmpty()
            if (!r.isSuccessful) throw IllegalStateException("Spotify sign-in failed (${r.code})")
            JSONObject(body).getString("access_token")
        }
        // The token is only kept in memory for this one read; nothing about your Spotify account is saved.
    }

    // ------------------------------------------------------------------ reading

    private fun get(token: String, url: String): JSONObject {
        repeat(4) {
            val req = Request.Builder().url(if (url.startsWith("http")) url else "https://api.spotify.com/v1$url").header("Authorization", "Bearer $token").build()
            http.newCall(req).execute().use { r ->
                when {
                    r.isSuccessful -> return JSONObject(r.body?.string().orEmpty().ifBlank { "{}" })
                    r.code == 429 -> Thread.sleep(((r.header("Retry-After")?.toLongOrNull() ?: 2L).coerceIn(1, 30)) * 1000)
                    r.code == 403 || r.code == 404 -> return JSONObject() // not readable (e.g. someone else's playlist)
                    else -> throw IllegalStateException("Spotify answered ${r.code}")
                }
            }
        }
        throw IllegalStateException("Spotify is busy: try again in a minute")
    }

    /** Every page of a list ([key] is where the list sits, e.g. "artists" for followed artists). */
    private fun pages(token: String, first: String, key: String? = null, each: (JSONObject) -> Unit) {
        var url: String? = first
        var guard = 0
        while (url != null && guard++ < 400) {
            val o = get(token, url).let { if (key != null) it.optJSONObject(key) ?: JSONObject() else it }
            val items = o.optJSONArray("items") ?: break
            for (i in 0 until items.length()) items.optJSONObject(i)?.let(each)
            url = o.optString("next").takeIf { it.isNotBlank() && it != "null" }
        }
    }

    private fun song(t: JSONObject?): ImportedSong? {
        if (t == null || t.optString("type", "track") != "track") return null
        val title = t.optString("name").ifBlank { return null }
        val artists = t.optJSONArray("artists")
        val artist = (0 until (artists?.length() ?: 0)).map { artists!!.getJSONObject(it).optString("name") }.firstOrNull { it.isNotBlank() } ?: return null
        return ImportedSong(artist, title, t.optJSONObject("album")?.optString("name").orEmpty())
    }

    private fun read(token: String): Result {
        val me = get(token, "/me").optString("id")

        val liked = ArrayList<ImportedSong>()
        pages(token, "/me/tracks?limit=50") { o ->
            song(o.optJSONObject("track"))?.let { liked += it }
            if (liked.size % 250 == 0) status = "Reading your liked songs… ${"%,d".format(liked.size)}"
        }

        // Your own and shared playlists (Spotify no longer lets apps read anyone else's).
        val lists = ArrayList<Pair<String, String>>()
        pages(token, "/me/playlists?limit=50") { p ->
            val mine = p.optJSONObject("owner")?.optString("id") == me || p.optBoolean("collaborative")
            if (mine) lists += p.optString("id") to p.optString("name")
        }
        val playlists = ArrayList<ImportedPlaylist>()
        lists.forEachIndexed { i, (id, name) ->
            status = "Reading your playlists… ${i + 1} of ${lists.size}"
            val songs = ArrayList<ImportedSong>()
            pages(token, "/playlists/$id/items?limit=100") { o -> song(o.optJSONObject("item") ?: o.optJSONObject("track"))?.let { songs += it } }
            if (songs.isNotEmpty() && name.isNotBlank()) playlists += ImportedPlaylist(name, songs)
        }

        status = "Reading your top artists…"
        val top = ArrayList<String>()
        for (range in listOf("long_term", "medium_term")) {
            pages(token, "/me/top/artists?time_range=$range&limit=50") { a -> a.optString("name").takeIf { it.isNotBlank() }?.let { top += it } }
        }
        val topSongs = ArrayList<ImportedSong>()
        pages(token, "/me/top/tracks?time_range=long_term&limit=50") { t -> song(t)?.let { topSongs += it } }
        if (topSongs.size >= 5) playlists += ImportedPlaylist("Your top songs", topSongs)

        val followed = ArrayList<String>()
        pages(token, "/me/following?type=artist&limit=50", key = "artists") { a -> a.optString("name").takeIf { it.isNotBlank() }?.let { followed += it } }

        val notes = listOfNotNull(if (liked.isEmpty() && playlists.isEmpty()) "Nothing found on that Spotify account." else null)
        return Result(ImportBatch(playlists = playlists, liked = liked.distinct(), notes = notes), top.distinct(), followed.distinct())
    }

    // ------------------------------------------------------------------ using it

    /**
     * Hearts the liked songs you have (here and on your server) and copies the playlists. Runs in the background
     * so the picker or import screen can close.
     */
    fun apply(p: History.Preview, heart: Boolean, playlists: Boolean, done: (String) -> Unit = {}) {
        val r = p.result
        if (playlists && r.playlists.isNotEmpty()) History.savePlaylists(p, "Spotify")
        if (!heart || r.liked.isEmpty()) return done(if (playlists) "Copied ${r.playlists.size} playlists." else "")
        val ids = Library.addFavorites(r.liked)
        scope.launch {
            var fails = 0
            for (id in ids) runCatching { Server.api.setFavorite(id, true) }.onFailure { fails++ }
            Engine.buttonsChanged?.invoke()
            val msg = "Hearted ${r.liked.size} songs" + (if (playlists && r.playlists.isNotEmpty()) " and copied ${r.playlists.size} playlists" else "") +
                if (fails > 0) " ($fails couldn't be saved on ${Server.label})" else "."
            kotlinx.coroutines.withContext(Dispatchers.Main) { done(msg) }
        }
    }
}
