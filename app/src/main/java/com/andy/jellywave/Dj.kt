package com.andy.jellywave

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.random.Random

/**
 * Jellywave's DJ, like Spotify's: an endless queue built in short sets from your mixes, with a voice that talks
 * the way Spotify's does.
 *
 * Starting is instant: the next session is always being prepared in the background ([prepare]): its first set
 * picked, your listening summed, the opening line written and already made by the PC and saved on the phone,
 * the first songs pre-loaded. Start DJ just plays it. While it plays, the next sets are made a few songs ahead,
 * and their lines are made by the PC long before they're needed.
 *
 * What it says comes from your own listening ([DjScript]); when it talks is worked out by PlaybackService's
 * talk-over, which fits each line into the end of one song and the quiet start of the next ([introMs]).
 * Interludes, skits and very short tracks are never picked. "Switch it up" and requests ("melodic EDM") build
 * a new set on the spot, and a request keeps the DJ on that vibe for a few sets.
 */
object Dj {
    var active by mutableStateOf(false)
        private set
    var setLabel by mutableStateOf("")
        private set
    /** True while a switch or a request is being put together (the buttons show it). */
    var working by mutableStateOf(false)
    /** True when a session is prepared, so Start DJ plays and talks right away. */
    var ready by mutableStateOf(false)
        private set

    /** Track key -> what the DJ says just before that song (set intros and the odd mid-set line). */
    val intros = ConcurrentHashMap<String, String>()
    /** Unused since the opening line is one prepared line; kept for PlaybackService. */
    @Volatile var opener: String? = null
    /** Track key -> set name, for the "now playing" label. */
    val labels = ConcurrentHashMap<String, String>()
    /** Track key -> how long its quiet start lasts (ms), from its waveform: room for the DJ to talk. */
    val introMs = ConcurrentHashMap<String, Long>()

    /** Everything one DJ session remembers. */
    private class Session {
        val used = HashSet<String>()
        var step = 0
        var setsMade = 0
        var lastKey: String? = null
        val script = DjScript()
        @Volatile var mixes: List<Mix> = emptyList()
        var mixesAt = 0L
        /** A request that's still going: songs left from its playlist, and what it was understood as. */
        var requestPool: ArrayDeque<Track>? = null
        var requestSummary = ""
    }

    private class Prepared(val session: Session, val tracks: List<Track>, val labels: Map<String, String>, val intros: Map<String, String>, val at: Long)

    @Volatile private var session = Session()
    @Volatile private var prepared: Prepared? = null
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "jw-dj").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 } }
    private val main = Handler(Looper.getMainLooper())
    private val plan = listOf("onrepeat", "picks", "daily", "mood", "genre", "rediscover", "fresh", "favorites", "picks", "daily", "decade", "mood", "genre", "rediscover")
    private val r = Random(System.currentTimeMillis())
    private const val READY_KEEP_MS = 4 * 3600_000L
    private val mixLock = Any()

    // ------------------------------------------------------------------ facts

    /** Your listening, summed per song (history can be 100k+ listens): made in the background, kept 20 minutes. */
    private class Stat(var plays: Int = 0, var first: Long = Long.MAX_VALUE, var last: Long = 0, val years: HashMap<Int, Int> = HashMap())
    @Volatile private var stats: Map<String, Stat> = emptyMap()
    @Volatile private var artistPlays: Map<String, Int> = emptyMap()
    @Volatile private var statsAt = 0L

    private fun refreshStats() {
        if (System.currentTimeMillis() - statsAt < 20 * 60_000L && stats.isNotEmpty()) return
        val per = HashMap<String, Stat>()
        val byArtist = HashMap<String, Int>()
        val cal = Calendar.getInstance()
        runCatching {
            for (l in History.all()) {
                val a = Taste.normName(l.artist)
                if (a.isNotEmpty()) byArtist[a] = (byArtist[a] ?: 0) + 1
                val key = l.key ?: continue
                val s = per.getOrPut(key) { Stat() }
                s.plays++
                if (l.at < s.first) s.first = l.at
                if (l.at > s.last) s.last = l.at
                cal.timeInMillis = l.at * 1000
                val y = cal.get(Calendar.YEAR)
                s.years[y] = (s.years[y] ?: 0) + 1
            }
        }
        stats = per
        artistPlays = byArtist
        statsAt = System.currentTimeMillis()
    }

    /** Account names aren't names: the DJ says "hey" rather than "hey admin". Set a DJ name in Settings. */
    private val notNames = setOf("admin", "administrator", "root", "user", "guest", "test", "jellyfin", "emby", "plex", "owner", "default", "me", "music", "media", "server")

    private fun name(): String {
        val n = Settings.djName.ifBlank { Settings.userName }.trim()
        if (n.isEmpty() || n.lowercase() in notNames || n.any { it.isDigit() || it == '@' || it == '_' } || n.length > 24) return ""
        return n.split(' ').first().replaceFirstChar { it.uppercase() }
    }

    private fun moment(s: Session): DjScript.Moment {
        val c = Calendar.getInstance()
        val wd = (c.get(Calendar.DAY_OF_WEEK) + 5) % 7 + 1 // Calendar: Sunday = 1 -> 7, Monday = 2 -> 1
        return DjScript.Moment(c.get(Calendar.HOUR_OF_DAY), wd, name(), c.get(Calendar.YEAR), s.setsMade)
    }

    /** What the DJ knows about a song. Never touches the network: bios come from what's already on the phone. */
    private fun facts(t: Track): DjScript.Song {
        val s = stats[t.key]
        val now = System.currentTimeMillis()
        val top = s?.years?.maxByOrNull { it.value }
        val artistName = t.artistOrAlbumArtist.split(", ").first()
        val about = runCatching { ArtistInfo.cached(artistName) }.getOrNull()
        return DjScript.Song(
            title = t.title,
            artist = t.artist.ifBlank { t.albumArtist },
            album = t.album,
            year = t.year,
            genre = t.genre,
            plays = s?.plays ?: 0,
            topYear = top?.key ?: 0,
            topYearPlays = top?.value ?: 0,
            firstYear = s?.first?.takeIf { it != Long.MAX_VALUE }?.let { Calendar.getInstance().apply { timeInMillis = it * 1000 }.get(Calendar.YEAR) } ?: 0,
            lastPlayedDays = s?.last?.takeIf { it > 0 }?.let { ((now / 1000 - it) / 86400).toInt() } ?: -1,
            liked = Library.isFavorite(t),
            addedDays = t.addedAt.takeIf { it > 0 }?.let { ((now - (if (it < 10_000_000_000L) it * 1000 else it)) / 86_400_000L).toInt() } ?: -1,
            fans = Analysis.artistFans[Taste.normName(artistName)] ?: about?.fans ?: 0,
            bio = about?.bio?.let { DjScript.bioSentence(it) }.orEmpty(),
            artistPlays = artistPlays[Taste.normName(artistName)] ?: 0,
        )
    }

    /** How a set sounds, from the PC's sound map: the mood tag these songs lean into most, if any clearly. */
    private fun vibe(tracks: List<Track>): String {
        val m = Sound.map ?: return ""
        val rows = tracks.map { m.rowOfKey(it.key) }.filter { it >= 0 }
        if (rows.size < 3) return ""
        val moods = listOf("chill", "sad", "happy", "energetic", "aggressive", "party", "romantic", "dark", "dreamy", "acoustic", "lofi", "workout")
        return moods.mapNotNull { tag -> m.tagScores(tag)?.let { z -> tag to rows.map { z[it].toDouble() }.average() } }
            .filter { it.second > 0.8 }.maxByOrNull { it.second }?.first.orEmpty()
    }

    private val notSongs = Regex("\\b(interlude|skit|intro|outro|prelude|intermission|interview|commentary|segue|reprise)\\b", RegexOption.IGNORE_CASE)

    /** Songs the DJ plays: no interludes, skits or tracks under 1:40 (talking over them sounds broken). */
    private fun djOk(t: Track) = (t.durationMs <= 0 || t.durationMs >= 100_000) && !notSongs.containsMatchIn(t.title)

    // ------------------------------------------------------------------ in the background, after a set is made

    /**
     * Looks up what the set's artists are about (for later lines) and how long each song's quiet start lasts
     * (so the talk-over can use it). Neither blocks anything: the set is already playing or queued.
     */
    private fun learnAbout(tracks: List<Track>) = worker.execute {
        for (t in tracks) {
            if (!introMs.containsKey(t.key)) {
                val w = runCatching { kotlinx.coroutines.runBlocking { kotlinx.coroutines.withTimeoutOrNull(4000) { Waveforms.load(t) } } }.getOrNull()
                if (w != null) introMs[t.key] = quietStart(w, t.durationMs)
            }
        }
        for (a in tracks.map { it.artistOrAlbumArtist.split(", ").first() }.distinct()) {
            if (ArtistInfo.cached(a) == null) runCatching { kotlinx.coroutines.runBlocking { kotlinx.coroutines.withTimeoutOrNull(5000) { ArtistInfo.load(a) } } }
        }
    }

    /** How long a song takes to get going, from its waveform: until it's about as loud as its middle. */
    fun quietStart(wave: FloatArray, durationMs: Long): Long {
        val n = wave.size
        if (n < 20 || durationMs <= 0) return 0
        val body = wave.copyOfRange(n / 5, n * 4 / 5).sorted()
        val typical = body[body.size / 2]
        if (typical <= 0.05f) return 0
        val i = wave.indexOfFirst { it >= typical * 0.75f }.coerceAtLeast(0)
        return (i.toLong() * durationMs / n).coerceIn(0, 30_000)
    }

    // ------------------------------------------------------------------ sets

    private fun freshMixes(s: Session): List<Mix> {
        if (System.currentTimeMillis() - s.mixesAt > 30 * 60_000L || s.mixes.isEmpty()) {
            // One at a time: the session being prepared and the one playing can both want mixes.
            s.mixes = synchronized(mixLock) { Mixes.build() }
            s.mixesAt = System.currentTimeMillis()
        }
        return s.mixes
    }

    /** Orders songs so they flow: by sound (starting near the last song) when the PC's map has them, else by tempo. */
    private fun flow(s: Session, picked: List<Track>): List<Track> {
        val m = Sound.map
        return when {
            m != null && picked.count { m.rowOfKey(it.key) >= 0 } >= 3 -> {
                val keys = com.andy.jellywave.mix.Sonic.flow(m, picked.map { it.key }, s.lastKey)
                keys.mapNotNull { k -> picked.firstOrNull { it.key == k } }
            }
            picked.count { Analysis.get(it.key) != null } >= 3 -> picked.sortedBy { Analysis.get(it.key)?.bpm ?: 999 }
            else -> picked
        }
    }

    /** Picks [min] to [min] + [spread] - 1 songs from [pool], at most two per artist. */
    private fun choose(pool: List<Track>, min: Int = 4, spread: Int = 3, shuffle: Boolean = true): List<Track> {
        val size = min + r.nextInt(spread)
        val picked = ArrayList<Track>()
        val perArtist = HashMap<String, Int>()
        for (t in if (shuffle) pool.shuffled(r) else pool) {
            val a = t.artistOrAlbumArtist.lowercase()
            if ((perArtist[a] ?: 0) >= 2) continue
            perArtist[a] = (perArtist[a] ?: 0) + 1
            picked += t
            if (picked.size >= size) break
        }
        return picked
    }

    /**
     * Records a set and writes what the DJ says for it into [labelsOut]/[introsOut]: the intro (made by [intro])
     * on the first song, and on about half the sets a short line before a song in the middle. Every line is
     * sent to the PC right away, so it's made long before it's needed.
     */
    private fun commit(
        s: Session, ordered: List<Track>, label: String, kind: String, subtitle: String,
        labelsOut: MutableMap<String, String>, introsOut: MutableMap<String, String>,
        intro: (DjScript.Set, DjScript.Moment, DjScript.Song?) -> String,
    ): List<Track> {
        val previous = s.lastKey?.let { Library.get(it) }?.let { facts(it) }
        ordered.forEach { s.used += it.key; labelsOut[it.key] = label }
        s.lastKey = ordered.last().key
        val songs = ordered.map { facts(it) }
        val set = DjScript.Set(kind, label, subtitle, songs, vibe(ordered))
        val m = moment(s)
        val line = intro(set, m, previous)
        if (line.isNotBlank()) {
            introsOut[ordered[0].key] = line
            DjVoice.prepare(line)
        }
        if (ordered.size >= 4 && r.nextInt(100) < 50) {
            val i = 2 + r.nextInt(ordered.size - 2)
            s.script.between(songs[i - 1], songs[i], m)?.let { mid ->
                introsOut[ordered[i].key] = mid
                DjVoice.prepare(mid)
            }
        }
        s.setsMade++
        learnAbout(ordered)
        return ordered
    }

    /** The next set for session [s]. Off the main thread. */
    private fun nextSetIn(
        s: Session, labelsOut: MutableMap<String, String>, introsOut: MutableMap<String, String>,
        opening: Boolean = false, avoidKind: String? = null, switching: Boolean = false,
    ): List<Track> = synchronized(s) {
        // A request keeps going for a few sets while its playlist has songs left.
        val pool = s.requestPool
        if (pool != null && !switching) {
            val left = pool.filter { it.key !in s.used }
            if (left.size >= 3) {
                val picked = choose(left.take(16), min = 4, spread = 2, shuffle = false)
                pool.removeAll { it in picked || it.key in s.used }
                val label = setLabel.ifBlank { "Your request" }
                return commit(s, flow(s, picked), label, "request", s.requestSummary, labelsOut, introsOut) { set, m, _ ->
                    s.script.requestMore(s.requestSummary, set, m)
                }
            }
            s.requestPool = null
        }
        val mixes = freshMixes(s)
        repeat(plan.size) {
            val kind = plan[s.step % plan.size]
            s.step++
            if (kind == avoidKind) return@repeat
            for (mix in mixes.filter { it.kind == kind }.shuffled(r)) {
                val candidates = mix.tracks.filter { it.key !in s.used && djOk(it) }
                if (candidates.size < 3) continue
                val picked = choose(candidates)
                if (picked.size < 3) continue
                return commit(s, flow(s, picked), mix.title, mix.kind, mix.subtitle, labelsOut, introsOut) { set, m, prev ->
                    when {
                        opening -> s.script.opening(set, m)
                        switching -> s.script.switchUp(set, m)
                        else -> s.script.setIntro(set, m, prev)
                    }
                }
            }
        }
        // Nothing fit the plan (small or untagged library): play a random set.
        val all = Library.visible().filter { djOk(it) }
        val left = all.filter { it.key !in s.used }.ifEmpty { s.used.clear(); all }
        val picked = left.shuffled(r).take(5)
        if (picked.isEmpty()) return picked
        commit(s, picked, "Shuffle", "shuffle", "", labelsOut, introsOut) { set, m, prev -> if (opening) s.script.opening(set, m) else s.script.setIntro(set, m, prev) }
    }

    /** A request as a set for [s]; the rest of its playlist keeps the DJ going in that direction. */
    private fun requestIn(s: Session, text: String, labelsOut: MutableMap<String, String>, introsOut: MutableMap<String, String>, opening: Boolean): List<Track> {
        val (q, list) = SmartMixes.prompt(text, r.nextInt())
        val pool = list.filter { it.key !in s.used && djOk(it) }
        if (pool.size < 3) return emptyList()
        return synchronized(s) {
            val picked = choose(pool.take(12), min = 5, spread = 2, shuffle = false)
            s.requestPool = ArrayDeque(pool.filter { it !in picked }.take(40))
            s.requestSummary = q.summary
            val label = text.trim().replaceFirstChar { it.uppercase() }.take(40)
            commit(s, flow(s, picked), label, "request", q.summary, labelsOut, introsOut) { set, m, _ ->
                val l = s.script.request(text, q.summary, set, q.closest)
                if (opening) s.script.greeting(m) + " " + l else l
            }
        }
    }

    // ------------------------------------------------------------------ preparing a session ahead

    /**
     * Makes sure a DJ session is ready to start instantly: first set, opening line made by the PC and saved on
     * the phone, first songs pre-loaded. Cheap when one is already ready. Safe to call often (app start, after a
     * sync, after the DJ starts).
     */
    fun prepare(force: Boolean = false) = worker.execute {
        runCatching {
            val p = prepared ?: loadSaved()?.also { prepared = it }
            val fresh = p != null && System.currentTimeMillis() - p.at < READY_KEEP_MS && p.tracks.all { Library.get(it.key) != null }
            if (fresh && !force) {
                // Still make sure the line is on the phone (the PC may have been off when it was prepared).
                p!!.intros[p.tracks[0].key]?.let { DjVoice.prepare(it) }
                main.post { ready = true }
                return@runCatching
            }
            if (Library.visible().isEmpty()) return@runCatching
            refreshStats()
            val s = Session()
            val labelsOut = HashMap<String, String>()
            val introsOut = HashMap<String, String>()
            val set = nextSetIn(s, labelsOut, introsOut, opening = true)
            if (set.isEmpty()) return@runCatching
            val made = Prepared(s, set, labelsOut, introsOut, System.currentTimeMillis())
            prepared = made
            save(made)
            Preload.standby(set.take(2))
            main.post { ready = true }
        }
    }

    private fun save(p: Prepared) {
        val o = JSONObject().put("at", p.at).put("keys", JSONArray(p.tracks.map { it.key }))
            .put("labels", JSONObject(p.labels as Map<*, *>)).put("intros", JSONObject(p.intros as Map<*, *>))
        Settings.prefs.edit().putString("dj_ready", o.toString()).apply()
    }

    /** The session prepared before the app was closed, if its songs are still here. */
    private fun loadSaved(): Prepared? = runCatching {
        val o = JSONObject(Settings.prefs.getString("dj_ready", null) ?: return null)
        val keys = o.getJSONArray("keys").let { a -> (0 until a.length()).map { a.getString(it) } }
        val tracks = keys.mapNotNull { Library.get(it) }
        if (tracks.size != keys.size || tracks.isEmpty()) return null
        fun map(name: String) = o.getJSONObject(name).let { j -> j.keys().asSequence().associateWith { j.getString(it) } }
        val s = Session().apply { used += keys; lastKey = keys.last(); setsMade = 1 }
        Prepared(s, tracks, map("labels"), map("intros"), o.getLong("at"))
    }.getOrNull()

    // ------------------------------------------------------------------ the running session

    /**
     * Starts a DJ session and returns its first set. Instant when one was prepared (the usual case). With
     * [ask], the first set is that request. Call it off the main thread.
     */
    fun begin(ask: String? = null): List<Track> {
        DjVoice.warmUp()
        intros.clear()
        labels.clear()
        opener = null
        val p = if (ask == null) (prepared ?: loadSaved())?.takeIf { it.tracks.all { t -> Library.get(t.key) != null } } else null
        val first: List<Track>
        if (p != null) {
            prepared = null
            Settings.prefs.edit().remove("dj_ready").apply()
            main.post { ready = false }
            session = p.session
            labels.putAll(p.labels)
            intros.putAll(p.intros)
            first = p.tracks
            learnAbout(first)
        } else {
            refreshStats()
            val s = Session()
            session = s
            first = ask?.let { requestIn(s, it, labels, intros, opening = true) }?.takeIf { it.isNotEmpty() }
                ?: nextSetIn(s, labels, intros, opening = true)
        }
        active = first.isNotEmpty()
        // Get the next session ready in a while (not now: the first songs and lines come first).
        if (active) main.postDelayed({ prepare(force = prepared == null) }, 90_000)
        return first
    }

    fun stop() {
        if (!active) return
        active = false
        opener = null
        intros.clear()
        labels.clear()
        setLabel = ""
        prepare()
    }

    fun onTrackStarted(key: String?) {
        if (key != null) labels[key]?.let { setLabel = it }
    }

    /** The next short set of 4–6 songs, never repeating a song in this session. Call it off the main thread. */
    fun nextSet(): List<Track> = nextSetIn(session, labels, intros)

    /** "Switch it up": a different kind of set right away (and the end of any request). Off the main thread. */
    fun switchUp(currentKey: String?): List<Track> {
        val s = session
        val kind = labels[currentKey]?.let { label -> s.mixes.firstOrNull { it.title == label }?.kind }
        synchronized(s) { s.requestPool = null }
        return nextSetIn(s, labels, intros, avoidKind = kind, switching = true)
    }

    /** A request like "something chill from the 90s": a set now, and more like it for the next few sets. */
    fun request(text: String): List<Track> = requestIn(session, text, labels, intros, opening = false)
}
