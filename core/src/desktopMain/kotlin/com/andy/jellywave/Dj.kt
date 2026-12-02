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
 * Sonicwave's DJ, like Spotify's: an endless queue built in short sets from your mixes, with a voice that talks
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
    /** Set when a session starts, read by the player for its first song. */
    @Volatile var firstSongPending = false
    /** What's being put together, for the DJ card's animation ("Finding some melodic EDM…"). */
    var workingLabel by mutableStateOf("")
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
        /** Artists of the last few sets, newest last: a new set leans away from them, a switch avoids them all. */
        val recentArtists = ArrayDeque<List<String>>()
        /** The kinds of the last two switches, so tapping Switch it up again goes somewhere else again. */
        val switchKinds = ArrayDeque<String>()
    }

    /** Songs played in the last [hours] hours (any app session), plus whatever is playing now. */
    private fun recentlyHeard(hours: Int = 4): Set<String> {
        val since = System.currentTimeMillis() / 1000 - hours * 3600L
        val out = HashSet<String>()
        runCatching { for (p in PlayLog.all()) if (p.at >= since) out += p.key }
        // Skipped songs too (the taste log has every listen, however short).
        runCatching { for (e in YourTaste.events()) if (e.at >= since && (e.kind == com.andy.jellywave.mix.TasteModel.Kind.PLAY || e.kind == com.andy.jellywave.mix.TasteModel.Kind.SKIP)) out += e.key }
        Engine.player?.let { pl ->
            val now = if (Looper.myLooper() == Looper.getMainLooper()) pl.currentMediaItem?.mediaId
                else runCatching { kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.Main) { pl.currentMediaItem?.mediaId } }.getOrNull()
            now?.let { out += it }
        }
        return out
    }

    private fun artistOf(t: Track) = t.artistOrAlbumArtist.split(", ", " & ", " feat", " ft.", " x ").first().trim().lowercase()

    /** A set made ahead of time, for [who] (the account it was made for: never played to anyone else). */
    private class Prepared(val session: Session, val tracks: List<Track>, val labels: Map<String, String>, val intros: Map<String, String>, val at: Long, val who: String = who())

    /** The signed-in account and user: everything the DJ makes ahead belongs to exactly one of these. */
    private fun who() = Settings.serverAccount + "|" + Settings.userId

    /**
     * Another account is signed in: stop the DJ and forget everything made for the last one (its sets, its lines
     * with the last person's name, its listening stats), so nothing of theirs is ever said to the next person.
     */
    fun accountChanged() {
        main.post { stop() }
        prepared = null
        spare = null
        Settings.prefs.edit().remove("dj_ready").apply()
        stats = emptyMap()
        artistPlays = emptyMap()
        statsAt = 0L
        session = Session()
        main.post { ready = false }
        main.postDelayed({ prepareFallbacks(); prepare(force = true) }, 5_000)
    }

    @Volatile private var session = Session()
    @Volatile private var prepared: Prepared? = null
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "jw-dj").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 } }
    private val main = Handler(Looper.getMainLooper())
    private val plan = listOf("onrepeat", "picks", "daily", "mood", "genre", "rediscover", "fresh", "favorites", "picks", "daily", "decade", "mood", "genre", "rediscover")
    private val r = Random(System.currentTimeMillis())
    private const val READY_KEEP_MS = 4 * 3600_000L

    /**
     * Lines that fit any moment, made once and kept on the phone for good: when a song's own line isn't ready at
     * its moment (the PC busy, slow or off), the DJ says one of these instead of going quiet.
     */
    fun greetings(): List<String> {
        val n = name()
        val you = if (n.isNotEmpty()) " $n" else ""
        return listOf("Hey$you, it's your DJ. Let's get into it.", "What's up$you, DJ here. Here we go.", "Hey$you, welcome back. Let's go.")
    }
    val setChanges = listOf("Okay, switching it up.", "Let's keep it going.", "Here's something a little different.", "Alright, new set. Here we go.")

    /** A ready-to-play line for this moment, or null if none is on the phone yet. */
    fun fallback(opening: Boolean): String? = (if (opening) greetings() else setChanges).shuffled(r).firstOrNull { PcVoice.ready(it) }

    /** Gets the always-ready lines made by the PC and saved on the phone (once; they're kept). */
    fun prepareFallbacks() = worker.execute {
        // The web version has no PC voice to wait for (and a browser can't wait by sleeping).
        if (WebHost.isWeb) return@execute
        val until = System.currentTimeMillis() + 60_000
        while (!PcVoice.usable() && System.currentTimeMillis() < until) Thread.sleep(500)
        (greetings() + setChanges + acks).forEach { if (!PcVoice.ready(it)) DjVoice.prepare(it) }
    }

    /** What the DJ says the moment you ask for something, while it puts the set together (made ahead, so instant). */
    val acks = listOf("Okay, on it.", "You got it.", "Ooh, good call.", "Coming right up.", "Alright, let me find some.")
    fun ack(): String = acks.random(Random)
    private val mixLock = Any()
    /** Lines being rewritten by the PC's AI, one at a time (it takes a few seconds each). */
    private val writerExec = Executors.newSingleThreadExecutor { Thread(it, "jw-dj-writer").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }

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

    /** What the DJ calls you: the DJ name from Settings, else your username on the server. */
    private fun name(): String {
        val n = Settings.djName.ifBlank { Settings.userName }.trim()
        if (n.isEmpty() || n.length > 32) return ""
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
    private fun djOk(t: Track) = (t.durationMs <= 0 || t.durationMs >= 100_000) && !notSongs.containsMatchIn(t.title) && t.key !in YourTaste.model.avoid

    // ------------------------------------------------------------------ the PC's AI writing the lines

    /** What the AI may say: only these facts (djwriter.py checks every number it uses is in here). */
    private fun facts(mode: String, set: DjScript.Set, index: Int, m: DjScript.Moment, previous: DjScript.Song?): JSONObject {
        fun song(f: DjScript.Song) = JSONObject().apply {
            put("title", DjScript.speakTitle(f.title)); put("artist", DjScript.speakArtist(f.artist))
            if (f.album.isNotBlank()) put("album", DjScript.speakTitle(f.album))
            if (f.year > 0) put("released_in", f.year)
            if (f.plays > 0) put("times_you_played_it", f.plays)
            if (f.topYearPlays >= 8) { put("year_you_played_it_most", f.topYear); put("plays_that_year", f.topYearPlays) }
            if (f.lastPlayedDays >= 180) put("months_since_you_last_played_it", f.lastPlayedDays / 30)
            if (f.plays == 0) put("you_have_never_played_it", true)
            if (f.addedDays in 0..45) put("new_in_your_library", true)
            if (f.liked) put("one_of_your_liked_songs", true)
            if (f.fans in 1..25_000) put("artist_is_underground", true) else if (f.fans >= 8_000_000) put("artist_is_huge", true)
            if (f.bio.isNotBlank()) put("about_the_artist", f.bio)
        }
        val next = set.songs[index]
        return JSONObject()
            .put("this_line_is", when (mode) { "opening" -> "the opening line: greet the listener first"; "between" -> "a quick comment between two songs in a set"; "switch" -> "after the listener asked to switch it up"; else -> "the intro of a new set" })
            .put("listener", m.name.ifBlank { JSONObject.NULL })
            .put("when", DjScript.timeWord(m).removePrefix("for "))
            .put("set", JSONObject().put("kind", set.kind).put("name", set.title).put("vibe", DjScript.vibeWord(set.vibe).ifBlank { JSONObject.NULL }))
            .put("next", song(next))
            .put("coming_up_later", JSONArray(set.songs.drop(index + 1).map { DjScript.speakArtist(it.artist) }.distinct().take(3)))
            .apply { if (previous != null) put("just_played", JSONObject().put("title", DjScript.speakTitle(previous.title)).put("artist", DjScript.speakArtist(previous.artist))) }
    }

    private fun writeBody(draft: String, facts: JSONObject, max: Int) = JSONObject().put("draft", draft).put("facts", facts).put("max_chars", max)
        .put("next_title", facts.getJSONObject("next").optString("title")).put("next_artist", facts.getJSONObject("next").optString("artist"))

    /** The AI's version of a line, or the line itself (setting off, PC unreachable, or the AI's try didn't pass). Blocking. */
    private fun aiNow(line: String, facts: JSONObject, max: Int): String =
        if (!Settings.djAi) line else PcVoice.writeLine(writeBody(line, facts, max))?.takeIf { it.isNotBlank() } ?: line

    /**
     * Rewrites a line in the background; the new one replaces it for song [key] once the PC has said it (so
     * it's ready the moment it's needed), unless that song has already started.
     */
    private fun aiLater(key: String, line: String, facts: JSONObject, max: Int) {
        // Only worth it when the PC can voice it, which the web version can't.
        if (!Settings.djAi || WebHost.isWeb) return
        writerExec.execute {
            val better = aiNow(line, facts, max)
            if (better == line) return@execute
            DjVoice.prepare(better)
            val until = System.currentTimeMillis() + 90_000
            while (!PcVoice.ready(better) && System.currentTimeMillis() < until) Thread.sleep(500)
            if (PcVoice.ready(better) && intros.replace(key, line, better)) android.util.Log.i("JW-DJ", "AI line ready (${better.length} chars)")
        }
    }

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
        // Automix with "Pick songs that mix": tempo first, so the songs inside a set can blend beat to beat.
        if (Settings.beatmatch && Settings.automixPick && picked.count { Automix.bpmOf(it.key) != null } >= 3) {
            val start = s.lastKey
            val keys = picked.map { it.key } + listOfNotNull(start?.takeIf { k -> picked.none { it.key == k } })
            return Automix.order(keys, Automix::bpmOf, start).mapNotNull { k -> picked.firstOrNull { it.key == k } }
        }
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
        // Lean toward what you like (learned from your listening), still with surprises.
        val order = if (!shuffle) pool else {
            val taste = YourTaste.model
            if (taste.isEmpty()) pool.shuffled(r) else {
                val songs = SmartMixes.songs(pool, emptyList()).associateBy { it.key }
                com.andy.jellywave.mix.TasteModel.leaningDraw(pool, pool.size, { songs[it.key]?.taste ?: 0f }, r, temperature = 2.5f)
            }
        }
        for (t in order) {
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
        urgent: Boolean = false,
        aiSync: Boolean = false,
        intro: (DjScript.Set, DjScript.Moment, DjScript.Song?) -> String,
    ): List<Track> {
        val previous = s.lastKey?.let { Library.get(it) }?.let { facts(it) }
        ordered.forEach { s.used += it.key; labelsOut[it.key] = label }
        s.recentArtists.addLast(ordered.map { artistOf(it) }.distinct())
        while (s.recentArtists.size > 3) s.recentArtists.removeFirst()
        s.lastKey = ordered.last().key
        val songs = ordered.map { facts(it) }
        val set = DjScript.Set(kind, label, subtitle, songs, vibe(ordered))
        val m = moment(s)
        val plain = intro(set, m, previous)
        // Preparing ahead (nothing is waiting): the AI's version is fetched right here.
        val line = if (aiSync && plain.isNotBlank()) aiNow(plain, facts(if (kind == "request") "set" else "opening", set, 0, m, previous), DjScript.OPEN_CHARS) else plain
        val live = introsOut === intros
        if (line.isNotBlank()) {
            introsOut[ordered[0].key] = line
            DjVoice.prepare(line)
            // The AI's version takes over once it's written and spoken (never for requests and switches: those
            // can't wait, so they keep the DJ's own line).
            if (live && !urgent) aiLater(ordered[0].key, line, facts(kind, set, 0, m, previous), DjScript.SET_CHARS)
        }
        if (ordered.size >= 4 && r.nextInt(100) < 50) {
            val i = 2 + r.nextInt(ordered.size - 2)
            s.script.between(songs[i - 1], songs[i], m)?.let { mid ->
                introsOut[ordered[i].key] = mid
                // After the intro: the PC says one line at a time, and the intro is the one the music waits for.
                main.postDelayed({ DjVoice.prepare(mid) }, 8_000)
                if (live) aiLater(ordered[i].key, mid, facts("between", set, i, m, set.songs[i - 1]), DjScript.MID_CHARS)
            }
        }
        s.setsMade++
        learnAbout(ordered)
        return ordered
    }

    /** The next set for session [s]. Off the main thread. */
    private fun nextSetIn(
        s: Session, labelsOut: MutableMap<String, String>, introsOut: MutableMap<String, String>,
        opening: Boolean = false, avoidKind: String? = null, switching: Boolean = false, aiSync: Boolean = false,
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
        // Something different each time: a switch stays away from every artist in the last three sets (and from
        // the last two kinds it switched to); a normal set from the artists of the set before it.
        val avoidArtists = (if (switching) s.recentArtists.flatten() else s.recentArtists.lastOrNull().orEmpty()).toHashSet()
        repeat(plan.size) {
            val kind = plan[s.step % plan.size]
            s.step++
            if (kind == avoidKind || (switching && kind in s.switchKinds)) return@repeat
            for (mix in mixes.filter { it.kind == kind }.shuffled(r)) {
                val usable = mix.tracks.filter { it.key !in s.used && djOk(it) }
                val candidates = usable.filter { artistOf(it) !in avoidArtists }.takeIf { it.size >= 3 } ?: if (switching) continue else usable
                if (candidates.size < 3) continue
                val picked = choose(candidates)
                if (picked.size < 3) continue
                if (switching) { s.switchKinds.addLast(kind); while (s.switchKinds.size > 2) s.switchKinds.removeFirst() }
                return commit(s, flow(s, picked), mix.title, mix.kind, mix.subtitle, labelsOut, introsOut, urgent = switching, aiSync = aiSync) { set, m, prev ->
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
        commit(s, picked, "Shuffle", "shuffle", "", labelsOut, introsOut, urgent = switching, aiSync = aiSync) { set, m, prev -> if (opening) s.script.opening(set, m) else s.script.setIntro(set, m, prev) }
    }

    /** A request as a set for [s]; the rest of its playlist keeps the DJ going in that direction. */
    private fun requestIn(s: Session, text: String, labelsOut: MutableMap<String, String>, introsOut: MutableMap<String, String>, opening: Boolean): List<Track> {
        val (q, list) = SmartMixes.prompt(text, r.nextInt())
        val pool = list.filter { it.key !in s.used && djOk(it) }
        if (pool.size < 3) return emptyList()
        return synchronized(s) {
            // From the best 30 matches, leaning toward your taste: a different start each time you ask.
            val picked = choose(pool.take(30), min = 5, spread = 2)
            s.requestPool = ArrayDeque(pool.filter { it !in picked }.take(40))
            s.requestSummary = q.summary
            val label = text.trim().replaceFirstChar { it.uppercase() }.take(40)
            commit(s, flow(s, picked), label, "request", q.summary, labelsOut, introsOut, urgent = true) { set, m, _ ->
                val l = s.script.request(text, q.summary, set, q.closest, acknowledged = !opening)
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
            val p = (prepared ?: loadSaved()?.also { prepared = it })?.takeIf { it.who == who() }
            val fresh = p != null && System.currentTimeMillis() - p.at < READY_KEEP_MS && p.tracks.all { Library.get(it.key) != null }
            if (fresh && !force) {
                // Still make sure the line is on the phone (the PC may have been off when it was prepared).
                p!!.intros[p.tracks[0].key]?.let { voiceAhead(it) }
                acks.forEach { if (!PcVoice.ready(it)) DjVoice.prepare(it) }
                main.post { ready = true }
                return@runCatching
            }
            if (Library.visible().isEmpty()) return@runCatching
            refreshStats()
            val s = Session()
            s.used += recentlyHeard()
            val labelsOut = HashMap<String, String>()
            val introsOut = HashMap<String, String>()
            val set = nextSetIn(s, labelsOut, introsOut, opening = true, aiSync = true)
            if (set.isEmpty()) return@runCatching
            val made = Prepared(s, set, labelsOut, introsOut, System.currentTimeMillis())
            prepared = made
            save(made)
            Preload.standby()
            introsOut[set[0].key]?.let { voiceAhead(it) }
            acks.forEach { if (!PcVoice.ready(it)) DjVoice.prepare(it) }
            main.post { ready = true }
            android.util.Log.i("JW-DJ", "prepared ${set.size} songs, opening line ${introsOut[set[0].key]?.length ?: 0} chars")
        }
    }

    /**
     * Gets a line made by the PC and saved on the phone ahead of time. Right after the app opens it isn't
     * connected to the server yet, and asking then did nothing (the line was only made when the DJ started,
     * so the voice came in late): wait for the connection first, up to a minute.
     */
    private fun voiceAhead(line: String) {
        // The web version has no PC voice: waiting for it (by sleeping, which a browser can't do) stopped the DJ
        // from ever being ready there.
        if (WebHost.isWeb) return
        val until = System.currentTimeMillis() + 60_000
        while (!PcVoice.usable() && System.currentTimeMillis() < until) Thread.sleep(500)
        if (!PcVoice.ready(line)) {
            DjVoice.prepare(line)
            android.util.Log.i("JW-DJ", "asked the PC for the opening line (${line.length} chars)")
        }
    }

    private fun save(p: Prepared) {
        val o = JSONObject().put("at", p.at).put("who", p.who).put("keys", JSONArray(p.tracks.map { it.key }))
            .put("labels", JSONObject(p.labels as Map<*, *>)).put("intros", JSONObject(p.intros as Map<*, *>))
        Settings.prefs.edit().putString("dj_ready", o.toString()).apply()
    }

    /** The session prepared before the app was closed, if its songs are still here. */
    private fun loadSaved(): Prepared? = runCatching {
        val o = JSONObject(Settings.prefs.getString("dj_ready", null) ?: return null)
        if (o.optString("who") != who()) return null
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
        // Songs heard in the last few hours (in this DJ session or any other) don't come back, even in a set that
        // was made ahead of time before they played.
        val heard = recentlyHeard()
        val p = if (ask == null) (prepared ?: loadSaved())?.takeIf {
            it.who == who() &&
            it.tracks.all { t -> Library.get(t.key) != null } && it.tracks.first().key !in heard && it.tracks.count { t -> t.key !in heard } >= 3
        } else null
        if (ask == null && p == null && prepared != null) android.util.Log.i("JW-DJ", "made-ahead set had songs you just heard: making a new one")
        val first: List<Track>
        if (p != null) {
            prepared = null
            Settings.prefs.edit().remove("dj_ready").apply()
            main.post { ready = false }
            session = p.session
            p.session.used += heard
            labels.putAll(p.labels)
            intros.putAll(p.intros)
            first = p.tracks.filter { it.key !in heard }
            learnAbout(first)
        } else {
            prepared = null
            refreshStats()
            val s = Session()
            s.used += heard
            session = s
            first = ask?.let { requestIn(s, it, labels, intros, opening = true) }?.takeIf { it.isNotEmpty() }
                ?: nextSetIn(s, labels, intros, opening = true)
        }
        active = first.isNotEmpty()
        android.util.Log.i("JW-DJ", "begin: ${if (p != null) "prepared" else "made now"}, ${first.size} songs, line ready=${intros[first.firstOrNull()?.key]?.let { PcVoice.ready(it) }}")
        // Get the next session ready in a while (not now: the first songs and lines come first).
        if (active) {
            main.postDelayed({ prepareSpare(first.firstOrNull()?.key) }, 20_000)
            main.postDelayed({ prepare(force = prepared == null) }, 90_000)
        }
        return first
    }

    fun stop() {
        if (!active) return
        active = false
        spare = null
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

    /** A set kept ready for "Switch it up", its line already made by the PC, so switching is instant. */
    private class Spare(val session: Session, val tracks: List<Track>, val labels: Map<String, String>, val intros: Map<String, String>, val kind: String)
    @Volatile private var spare: Spare? = null

    /** Makes a spare set in the background (a different kind from what's playing now). */
    fun prepareSpare(currentKey: String? = null) = worker.execute {
        val s = session
        if (!active || spare?.session === s) return@execute
        runCatching {
            val kind = labels[currentKey]?.let { label -> s.mixes.firstOrNull { it.title == label }?.kind }
            val l = HashMap<String, String>()
            val i = HashMap<String, String>()
            val set = nextSetIn(s, l, i, avoidKind = kind, switching = true)
            if (set.isNotEmpty()) spare = Spare(s, set, l, i, kind.orEmpty())
        }
    }

    /** "Switch it up": a different kind of set right away (and the end of any request). Off the main thread. */
    fun switchUp(currentKey: String?): List<Track> {
        val s = session
        synchronized(s) { s.requestPool = null }
        val ready = spare?.takeIf { it.session === s && it.tracks.none { t -> Library.get(t.key) == null } }
        spare = null
        val set = if (ready != null) {
            labels.putAll(ready.labels)
            intros.putAll(ready.intros)
            ready.tracks
        } else {
            val kind = labels[currentKey]?.let { label -> s.mixes.firstOrNull { it.title == label }?.kind }
            nextSetIn(s, labels, intros, avoidKind = kind, switching = true)
        }
        // And the next one, for the next tap.
        main.postDelayed({ prepareSpare(set.firstOrNull()?.key) }, 15_000)
        return set
    }

    /** A request like "something chill from the 90s": a set now, and more like it for the next few sets. */
    fun request(text: String): List<Track> = requestIn(session, text, labels, intros, opening = false)
}
