package com.andy.jellywave

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.andy.jellywave.mix.MixPlay
import com.andy.jellywave.mix.TasteModel
import com.andy.jellywave.mix.TasteModel.Event
import com.andy.jellywave.mix.TasteModel.Kind
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * The signed-in user's taste, learned from what they do (shared mix/TasteModel.kt does the learning).
 *
 * Every listen is logged here, per Jellyfin user: how much was heard, whether it was skipped, and "don't play
 * this". The log is sent to the PC companion (taste.py) and merged with what other phones sent for the same
 * user, so a user's taste follows them and two people sharing a phone don't mix. The model is rebuilt in the
 * background now and then; mixes, the DJ, radio and sentence playlists read [model].
 */
object YourTaste {
    @Volatile var model: TasteModel = TasteModel.EMPTY
        private set
    /** Goes up when the model changes, so mixes rebuild. */
    var version by mutableIntStateOf(0)
        private set

    private val exec = Executors.newSingleThreadExecutor { Thread(it, "jw-taste").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 } }
    private val main = Handler(Looper.getMainLooper())
    private val http by lazy { Server.http.newBuilder().callTimeout(20, TimeUnit.SECONDS).build() }
    @Volatile private var builtFor = ""
    @Volatile private var sinceBuild = 0
    /**
     * What the model was built from (the songs, plays, favorites and how many listens were logged), the same each time
     * the app opens for the same things (unlike [version]); "" until it's been built since the app opened.
     */
    @Volatile var stamp = ""
        private set

    // ------------------------------------------------------------------ the log

    private fun user(): String = if (Server.signedIn) Settings.userId.replace("-", "").lowercase() else "local"
    private fun file(uid: String = user()) = File(Library.app.filesDir, Servers.pk("taste_$uid.log"))

    /** Records a finished listen (called by the player when a song is left or ends). */
    fun listened(key: String, listenedMs: Long, durationMs: Long, userLeft: Boolean) {
        if (privateSession() || listenedMs < 1_000) return
        val t = Library.get(key) ?: return
        if (Library.isAudiobook(t) || t.source == Source.PODCAST) return
        add(Event(key, System.currentTimeMillis() / 1000, listenedMs, durationMs.coerceAtLeast(t.durationMs), Event.classify(listenedMs, durationMs, userLeft)))
    }

    /** "Don't play this": never again in the DJ, mixes or radio (until [allow]). */
    fun dislike(t: Track) {
        disliked = disliked + t.key
        Engine.buttonsChanged?.invoke()
        add(Event(t.key, System.currentTimeMillis() / 1000, 0, t.durationMs, Kind.DISLIKE))
        rebuild(force = true)
    }

    fun allow(t: Track) {
        disliked = disliked - t.key
        Engine.buttonsChanged?.invoke()
        add(Event(t.key, System.currentTimeMillis() / 1000, 0, t.durationMs, Kind.UNDISLIKE))
        rebuild(force = true)
    }

    /** Songs given a thumbs down (kept in memory: the player asks on every redraw). */
    var disliked by androidx.compose.runtime.mutableStateOf(setOf<String>())
        private set

    fun isDisliked(t: Track) = t.key in disliked

    private fun add(e: Event) = exec.execute {
        runCatching { file().appendText(e.line() + "\n") }
        if (++sinceBuild >= 4) rebuild()
    }

    fun events(): List<Event> = runCatching { file().readLines().mapNotNull { Event.parse(it) } }.getOrDefault(emptyList())

    // ------------------------------------------------------------------ following the user to other phones

    private fun url() = Settings.server.trimEnd('/') + "/jellywave/voice/taste/events"

    /**
     * Sends this phone's new lines to the PC and takes back everything the user's other phones sent. Safe to
     * call often (after each library sync).
     */
    fun sync() {
        // The web version doesn't make the page wait for the PC (asleep, it can take a while to answer).
        if (WebHost.isWeb) webScope.launch { syncNow() } else exec.execute { kotlinx.coroutines.runBlocking { syncNow() } }
    }
    private val webScope by lazy { kotlinx.coroutines.MainScope() }

    private suspend fun syncNow() {
        if (!Server.signedIn || !Server.hasCompanion || Settings.offline || !Server.online()) return
        val uid = user()
        val f = file(uid)
        val p = Settings.prefs
        val sentKey = Servers.pk("taste_sent_$uid")
        val gotKey = Servers.pk("taste_got_$uid")
        runCatching {
            val lines = if (f.exists()) f.readLines() else emptyList()
            val sent = p.getInt(sentKey, 0).coerceAtMost(lines.size)
            val fresh = lines.drop(sent).filter { Event.parse(it) != null }
            if (fresh.isNotEmpty()) {
                val req = Request.Builder().url(url()).header("X-Jellywave-Auth", Server.authHeader())
                    .post(fresh.joinToString("\n").toRequestBody("text/plain".toMediaType())).build()
                http.newCall(req).await().use { r -> if (r.isSuccessful) p.edit().putInt(sentKey, lines.size).apply() }
            }
            val since = p.getLong(gotKey, 0L)
            val req = Request.Builder().url(url() + "?since=" + (since - 1).coerceAtLeast(0)).header("X-Jellywave-Auth", Server.authHeader()).build()
            val theirs = http.newCall(req).await().use { r -> if (r.isSuccessful) r.body?.string().orEmpty() else return@runCatching }
            val mine = (if (f.exists()) f.readLines() else emptyList()).toHashSet()
            val news = theirs.lines().filter { it.isNotBlank() && it !in mine && Event.parse(it) != null }
            if (news.isNotEmpty()) {
                f.appendText(news.joinToString("\n") + "\n")
                // What came from the PC is already there: don't send it back.
                p.edit().putInt(sentKey, p.getInt(sentKey, 0) + news.size).apply()
                rebuild(force = true)
            }
            val newest = theirs.lines().mapNotNull { Event.parse(it)?.at }.maxOrNull()
            if (newest != null) p.edit().putLong(gotKey, newest).apply()
        }
    }

    // ------------------------------------------------------------------ the model

    /** Rebuilds the model in the background (cheap to call; only works when something changed). */
    fun rebuild(force: Boolean = false) = exec.execute {
        val tracks = Library.visible()
        if (tracks.isEmpty()) return@execute
        val id = "${user()}|${tracks.size}|${Sound.songs}|${Library.jfFavorites.size + Library.localFavorites.size}|${Library.playCounts.size}"
        if (!force && id == builtFor && sinceBuild < 4) return@execute
        runCatching {
            val events = events()
            // Plays counted before this log began (and imported from other apps) are history; after that, the log
            // has every listen already.
            val logStart = events.minOfOrNull { it.at } ?: Long.MAX_VALUE
            val history = PlayLog.all().filter { it.at < logStart }.map { MixPlay(it.key, it.at) } +
                History.imported().mapNotNull { l -> l.key?.let { MixPlay(it, l.at) } }
            val songs = SmartMixes.songs(tracks, emptyList(), withTaste = false)
            val m = WebHost.timed("learning your taste") { TasteModel.build(events, history, songs, Genres.of(tracks), Sound.map, System.currentTimeMillis() / 1000) }
            model = m
            val nope = HashSet<String>()
            for (e in events.sortedBy { it.at }) when (e.kind) { Kind.DISLIKE -> nope += e.key; Kind.UNDISLIKE -> nope -= e.key; else -> {} }
            main.post { disliked = nope; Engine.buttonsChanged?.invoke() }
            builtFor = id
            sinceBuild = 0
            stamp = "$id|${events.size}"
            main.post { version++ }
        }
    }

    /** Forgets everything learned for this user, here and on the PC. Likes and play counts on the server stay. */
    fun reset(done: () -> Unit) = exec.execute {
        val uid = user()
        runCatching { file(uid).delete() }
        Settings.prefs.edit().remove(Servers.pk("taste_sent_$uid")).remove(Servers.pk("taste_got_$uid")).apply()
        if (Server.signedIn && Server.hasCompanion && !Settings.offline) runCatching {
            http.newCall(Request.Builder().url(url()).header("X-Jellywave-Auth", Server.authHeader()).delete().build()).execute().close()
        }
        builtFor = ""
        sinceBuild = 0
        stamp = ""
        rebuild(force = true)
        main.post(done)
    }

    /** Another account is signed in: its own taste, rebuilt from its own log; nothing carries over. */
    fun accountChanged() {
        model = TasteModel.EMPTY
        builtFor = ""
        sinceBuild = 0
        stamp = ""
        main.post { disliked = emptySet(); version++ }
        rebuild(force = true)
    }

    /** How many listens have been logged (for the taste screen): "don't play this" and taking it back aren't listens. */
    fun eventCount(): Int = events().count { it.kind == Kind.PLAY || it.kind == Kind.SKIP }

        /** One line about what was learned, for Settings. */
    fun describe(): String {
        val m = model
        if (m.isEmpty()) return "Still learning: play some music"
        val sounds = m.sounds.take(3).joinToString(", ") { s -> s.topArtists.take(2).joinToString(" & ").ifBlank { "your mix" } }
        return "${m.songs.count { it.value > 0.8f }} songs you like" + (if (sounds.isNotEmpty()) " • sounds like $sounds" else "") +
            (if (m.avoid.isNotEmpty()) " • ${m.avoid.size} left out" else "")
    }
}
