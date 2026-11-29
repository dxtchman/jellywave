package com.andy.jellywave

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Calendar
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

/**
 * Jellywave's DJ, like Spotify's: an endless queue built in short sets from your mixes, with a voice that talks
 * the way Spotify's does. It talks over the end of one song into the start of the next when a set changes
 * (see PlaybackService's talk-over), now and then drops a line in the middle of a set, and what it says comes from
 * your own listening: what you had on repeat and when, what you haven't played in ages, how big an artist is, a
 * line of their bio, how the set sounds ([DjScript] writes the words). "Switch it up" and requests ("something
 * chill from the 90s") build a new set on the spot.
 */
object Dj {
    var active by mutableStateOf(false)
        private set
    var setLabel by mutableStateOf("")
        private set
    /** True while a switch or a request is being put together (the buttons show it). */
    var working by mutableStateOf(false)

    /** Track key -> what the DJ says just before that song (set intros and the odd mid-set line). */
    val intros = ConcurrentHashMap<String, String>()
    /** What the DJ says first, before the first set's line (few variants, so the PC's copy is reused). */
    @Volatile var opener: String? = null
    /** Track key -> set name, for the "now playing" label. */
    val labels = ConcurrentHashMap<String, String>()

    private val used = HashSet<String>()
    private var step = 0
    private var setsMade = 0
    /**
     * The mixes for this DJ session, made once when it starts (and refreshed now and then in the background).
     * Mixes.build() for a big library takes seconds and its cache changes with every song played, so asking it
     * for every set made sets late and the app stutter.
     */
    @Volatile private var sessionMixes: List<Mix> = emptyList()
    @Volatile private var mixesAt = 0L
    /** The last song of the last set, so the next set can start close to how it sounds (and be back-announced). */
    @Volatile private var lastKey: String? = null
    private val plan = listOf("onrepeat", "picks", "daily", "mood", "genre", "rediscover", "fresh", "favorites", "picks", "daily", "decade", "mood", "genre", "rediscover")
    private val r = Random(System.currentTimeMillis())
    private var script = DjScript()

    /** Your listening, summed per song once per session (history can be 100k+ listens). */
    private class Stat(var plays: Int = 0, var first: Long = Long.MAX_VALUE, var last: Long = 0, val years: HashMap<Int, Int> = HashMap())
    @Volatile private var stats: Map<String, Stat> = emptyMap()
    @Volatile private var artistPlays: Map<String, Int> = emptyMap()

    private fun name(): String = Settings.djName.ifBlank { Settings.userName }.trim()

    private fun moment(): DjScript.Moment {
        val c = Calendar.getInstance()
        val wd = (c.get(Calendar.DAY_OF_WEEK) + 5) % 7 + 1 // Calendar: Sunday = 1 -> 7, Monday = 2 -> 1
        return DjScript.Moment(c.get(Calendar.HOUR_OF_DAY), wd, name(), c.get(Calendar.YEAR), setsMade)
    }

    private fun loadStats() {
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
    }

    /** What the DJ knows about a song. [bio] fetches the artist's bio if it isn't on the phone yet (blocking, short). */
    private fun facts(t: Track, bio: Boolean): DjScript.Song {
        val s = stats[t.key]
        val now = System.currentTimeMillis()
        val top = s?.years?.maxByOrNull { it.value }
        val artistName = t.artistOrAlbumArtist.split(", ").first()
        val about = ArtistInfo.cached(artistName) ?: if (bio) runCatching {
            kotlinx.coroutines.runBlocking { kotlinx.coroutines.withTimeoutOrNull(2500) { ArtistInfo.load(artistName) } }
        }.getOrNull() else null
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

    /** Starts a fresh DJ session and returns the first songs. Slow for a big library: call it off the main thread. */
    @Synchronized
    fun begin(ask: String? = null): List<Track> {
        DjVoice.warmUp()
        used.clear()
        intros.clear()
        labels.clear()
        step = 0
        setsMade = 0
        lastKey = null
        script = DjScript()
        loadStats()
        sessionMixes = Mixes.build()
        mixesAt = System.currentTimeMillis()
        opener = script.greeting(moment()).also { DjVoice.prepare(it) }
        val first = ask?.let { runCatching { request(it) }.getOrNull() }?.takeIf { it.isNotEmpty() } ?: nextSet(first = true)
        val second = nextSet()
        // Set before returning, so the player knows it's the DJ from the first song (snapshot state may be
        // written from any thread).
        active = first.isNotEmpty()
        return first + second
    }

    fun stop() {
        if (!active) return
        active = false
        opener = null
        intros.clear()
        labels.clear()
        setLabel = ""
    }

    fun onTrackStarted(key: String?) {
        if (key != null) labels[key]?.let { setLabel = it }
    }

    /** Orders songs so they flow: by sound (starting near the last song) when the PC's map has them, else by tempo. */
    private fun flow(picked: List<Track>): List<Track> {
        val m = Sound.map
        return when {
            m != null && picked.count { m.rowOfKey(it.key) >= 0 } >= 3 -> {
                val keys = com.andy.jellywave.mix.Sonic.flow(m, picked.map { it.key }, lastKey)
                keys.mapNotNull { k -> picked.firstOrNull { it.key == k } }
            }
            picked.count { Analysis.get(it.key) != null } >= 3 -> picked.sortedBy { Analysis.get(it.key)?.bpm ?: 999 }
            else -> picked
        }
    }

    /** Picks [min] to [min] + [spread] - 1 songs from [pool], at most two per artist. */
    private fun choose(pool: List<Track>, min: Int = 4, spread: Int = 3): List<Track> {
        val size = min + r.nextInt(spread)
        val picked = ArrayList<Track>()
        val perArtist = HashMap<String, Int>()
        for (t in pool.shuffled(r)) {
            val a = t.artistOrAlbumArtist.lowercase()
            if ((perArtist[a] ?: 0) >= 2) continue
            perArtist[a] = (perArtist[a] ?: 0) + 1
            picked += t
            if (picked.size >= size) break
        }
        return picked
    }

    /**
     * Records a set and writes what the DJ says for it: the intro (made by [intro]) on the first song, and on
     * about half the sets a short line before a song in the middle.
     */
    private fun commit(
        ordered: List<Track>, label: String, kind: String, title: String, subtitle: String,
        intro: (DjScript.Set, DjScript.Moment, DjScript.Song?) -> String,
    ): List<Track> {
        val previous = lastKey?.let { Library.get(it) }?.let { facts(it, bio = false) }
        ordered.forEach { used += it.key; labels[it.key] = label }
        lastKey = ordered.last().key
        val songs = ordered.mapIndexed { i, t -> facts(t, bio = i == 0) }
        val set = DjScript.Set(kind, title, subtitle, songs, vibe(ordered))
        val m = moment()
        val line = intro(set, m, previous)
        if (line.isNotBlank()) {
            intros[ordered[0].key] = line
            DjVoice.prepare(line)
        }
        if (ordered.size >= 4 && r.nextInt(100) < 55) {
            val i = 2 + r.nextInt(ordered.size - 2)
            val next = songs[i].let { if (it.bio.isEmpty()) facts(ordered[i], bio = true) else it }
            script.between(songs[i - 1], next, m)?.let { mid ->
                intros[ordered[i].key] = mid
                DjVoice.prepare(mid)
            }
        }
        setsMade++
        return ordered
    }

    private fun freshMixes(): List<Mix> {
        if (System.currentTimeMillis() - mixesAt > 30 * 60_000L || sessionMixes.isEmpty()) {
            sessionMixes = Mixes.build()
            mixesAt = System.currentTimeMillis()
        }
        return sessionMixes
    }

    /** The next short set of 4–6 songs, never repeating a song in this session. Call it off the main thread. */
    @Synchronized
    fun nextSet(first: Boolean = false, avoidKind: String? = null, switching: Boolean = false): List<Track> {
        val mixes = freshMixes()
        val all = Library.visible()
        if (all.isEmpty()) return emptyList()
        repeat(plan.size) {
            val kind = plan[step % plan.size]
            step++
            if (kind == avoidKind) return@repeat
            for (mix in mixes.filter { it.kind == kind }.shuffled(r)) {
                val pool = mix.tracks.filter { it.key !in used }
                if (pool.size < 3) continue
                val picked = choose(pool)
                if (picked.size < 3) continue
                return commit(flow(picked), mix.title, mix.kind, mix.title, mix.subtitle) { s, m, prev ->
                    if (switching) script.switchUp(s, m) else script.setIntro(s, m, if (first) null else prev)
                }
            }
        }
        // Nothing fit the plan (small or untagged library): play a random set.
        val pool = all.filter { it.key !in used }.ifEmpty { used.clear(); all }
        val picked = pool.shuffled(r).take(5)
        if (picked.isEmpty()) return picked
        return commit(picked, "Shuffle", "shuffle", "Shuffle", "") { s, m, prev -> script.setIntro(s, m, prev) }
    }

    /** "Switch it up": a different kind of set right away. Off the main thread. */
    @Synchronized
    fun switchUp(currentKey: String?): List<Track> {
        val kind = labels[currentKey]?.let { label -> sessionMixes.firstOrNull { it.title == label }?.kind }
        return nextSet(avoidKind = kind, switching = true)
    }

    /** A request like "something chill from the 90s": a set from a sentence playlist. Off the main thread. */
    @Synchronized
    fun request(text: String): List<Track> {
        val (q, list) = SmartMixes.prompt(text, r.nextInt())
        val pool = list.filter { it.key !in used }
        if (pool.size < 3) return emptyList()
        // Requests keep the playlist's own picks, just fewer and flowing.
        val picked = choose(pool.take(30), min = 5, spread = 2)
        val label = text.trim().replaceFirstChar { it.uppercase() }.take(40)
        return commit(flow(picked), label, "request", label, q.summary) { s, _, _ -> script.request(text, q.summary, s, q.closest) }
    }
}
