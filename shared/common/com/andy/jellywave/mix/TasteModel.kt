package com.andy.jellywave.mix

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sqrt

/**
 * What one listener likes, learned from what they do, the way Spotify learns: songs played through count for
 * them, songs skipped early count against them, likes count most, and old listening fades (half-life [HALF_LIFE_DAYS]).
 * Artists and genres add up from their songs. With the PC's sound map, the songs you love are grouped by how they
 * sound into a few "sounds" of yours (say, melodic EDM, emo, rap) and any song can be scored by how close it is
 * to one of them, even one you've never played.
 *
 * Plain Kotlin shared by every app (no platform code; Kotlin/Native-safe). Build it with [TasteModel.build] from
 * the user's events and library; ask it with [score], [avoid] and [sounds].
 */
class TasteModel private constructor(
    /** Song key -> affinity (positive = liked; about -3..+6). */
    val songs: Map<String, Float>,
    /** Normalized artist ([norm]) -> affinity. */
    val artists: Map<String, Float>,
    /** Genre family id (GenreFamilies) -> affinity. */
    val families: Map<String, Float>,
    /** Songs to leave out: "don't play this", or skipped again and again lately. */
    val avoid: Set<String>,
    /** Your sounds, biggest first. */
    val sounds: List<Sound>,
    /** Per sound, how close every song on the map is to it, in standard deviations (indexed by map row). */
    private val soundZ: List<FloatArray>,
    private val map: SoundMap?,
) {
    /** One of your sounds: its center on the sound map, how much of your listening it is, and who's in it. */
    class Sound(val center: FloatArray, val share: Float, val topArtists: List<String>, val topFamily: String?, val songs: List<String>)

    enum class Kind(val code: String) {
        /** Heard a good part of it. */
        PLAY("play"),
        /** Left early. */
        SKIP("skip"),
        /** "Don't play this". */
        DISLIKE("nope"),
        /** "Don't play this" taken back. */
        UNDISLIKE("undo");

        companion object {
            fun of(code: String) = values().firstOrNull { it.code == code }
        }
    }

    /** One thing the listener did. [at] in seconds since 1970. */
    data class Event(val key: String, val at: Long, val listenedMs: Long, val durationMs: Long, val kind: Kind) {
        fun line() = "$key|$at|$listenedMs|$durationMs|${kind.code}"

        companion object {
            fun parse(line: String): Event? {
                val p = line.trim().split('|')
                if (p.size != 5) return null
                return Event(p[0], p[1].toLongOrNull() ?: return null, p[2].toLongOrNull() ?: 0, p[3].toLongOrNull() ?: 0, Kind.of(p[4]) ?: return null)
            }

            /** What a finished listen was: a skip when left in the first 30 s and before 40% of the song. */
            fun classify(listenedMs: Long, durationMs: Long, userLeft: Boolean): Kind =
                if (userLeft && listenedMs < 30_000 && (durationMs <= 0 || listenedMs < durationMs * 0.4)) Kind.SKIP else Kind.PLAY
        }
    }

    fun isEmpty() = songs.isEmpty() && artists.isEmpty()

    /** How much this song should be liked, roughly -5..+8; 0 = nothing known. Avoided songs get -100. */
    fun score(s: MixSong, families: Set<String> = emptySet()): Float {
        if (s.key in avoid) return -100f
        var x = 0f
        songs[s.key]?.let { x += squash(it) * 1.2f }
        artists[norm(s.mainArtist)]?.let { x += squash(it) * 0.8f }
        val fams = families.ifEmpty { s.genres.filter { GenreFamilies.family(it) != null }.toSet() }
        if (fams.isNotEmpty()) x += fams.maxOf { this.families[it] ?: 0f }.let { squash(it) } * 0.5f
        x += soundFit(s.key) * 1.4f
        return x
    }

    /** How close a song sounds to your nearest sound, in standard deviations (0 without the sound map). */
    fun soundFit(key: String): Float {
        val m = map ?: return 0f
        val row = m.rowOfKey(key)
        if (row < 0 || soundZ.isEmpty()) return 0f
        var best = -9f
        for ((i, z) in soundZ.withIndex()) {
            // Big sounds count a bit more than small ones.
            val v = z[row] * (0.85f + 0.3f * sounds[i].share)
            if (v > best) best = v
        }
        return best.coerceIn(-3f, 4f)
    }

    /** Which of your sounds a song is closest to, or -1. */
    fun soundOf(key: String): Int {
        val m = map ?: return -1
        val row = m.rowOfKey(key)
        if (row < 0 || soundZ.isEmpty()) return -1
        return soundZ.indices.maxByOrNull { soundZ[it][row] } ?: -1
    }

    /** How close a song is to sound [i] (standard deviations). */
    fun fitTo(i: Int, key: String): Float {
        val m = map ?: return 0f
        val row = m.rowOfKey(key)
        return if (row < 0 || i !in soundZ.indices) 0f else soundZ[i][row]
    }

    companion object {
        const val HALF_LIFE_DAYS = 90.0

        private fun squash(x: Float): Float = if (x >= 0) ln(1f + x) else -ln(1f - x)

        val EMPTY = TasteModel(emptyMap(), emptyMap(), emptyMap(), emptySet(), emptyList(), emptyList(), null)

        /**
         * Learns from [events] (this listener's own log), [history] (older plays: imported from other apps or
         * counted by this app, which only knew "played"), and each song's server play count and like in
         * [library]. [families] = song key -> genre families. [nowSec] = now.
         */
        fun build(
            events: List<Event>,
            history: List<MixPlay>,
            library: List<MixSong>,
            families: Map<String, Set<String>> = emptyMap(),
            map: SoundMap? = null,
            nowSec: Long,
        ): TasteModel {
            val byKey = library.associateBy { it.key }
            fun decay(at: Long): Float = exp(-ln(2.0) * max(0L, nowSec - at) / 86400.0 / HALF_LIFE_DAYS).toFloat()

            val song = HashMap<String, Float>()
            fun add(key: String, v: Float) { song[key] = (song[key] ?: 0f) + v }
            val disliked = HashSet<String>()
            val recentSkips = HashMap<String, Int>()
            val lastPlay = HashMap<String, Long>()
            // Events in time order, so "don't play this" then "undo" ends up undone.
            for (e in events.sortedBy { it.at }) {
                when (e.kind) {
                    Kind.PLAY -> {
                        val ratio = if (e.durationMs > 0) e.listenedMs.toFloat() / e.durationMs else 1f
                        add(e.key, (if (ratio >= 0.8f) 1f else 0.4f) * decay(e.at))
                        lastPlay[e.key] = max(lastPlay[e.key] ?: 0L, e.at)
                        // Played through after skipping it: the skips are forgiven.
                        if (ratio >= 0.5f) recentSkips.remove(e.key)
                    }
                    Kind.SKIP -> {
                        add(e.key, -1f * decay(e.at))
                        if (nowSec - e.at < 30L * 86400) recentSkips[e.key] = (recentSkips[e.key] ?: 0) + 1
                    }
                    // Only the first "don't play this" counts against it, and taking it back only gives back
                    // what it took (a song left out for its skips isn't suddenly a favorite when let back in).
                    Kind.DISLIKE -> if (disliked.add(e.key)) add(e.key, -6f)
                    Kind.UNDISLIKE -> {
                        if (disliked.remove(e.key)) add(e.key, 6f)
                        // "Let it back in" also forgives the skips that left it out.
                        recentSkips.remove(e.key)
                    }
                }
            }
            // Older plays from history (imported, or counted before this log existed).
            for (p in history) add(p.key, 0.7f * decay(p.at))
            for (s in library) {
                if (s.favorite) add(s.key, 3f)
                // Plays the server counted that have no date here (other apps, other phones before syncing).
                if (s.plays > 0) add(s.key, 0.35f * ln(1f + s.plays))
            }
            val avoid = disliked + recentSkips.filter { it.value >= 2 }.keys

            // Artists and families add up from their songs (squashed, so one artist's 300 songs don't drown the rest).
            val artist = HashMap<String, Float>()
            val family = HashMap<String, Float>()
            for ((k, v) in song) {
                val s = byKey[k] ?: continue
                val a = norm(s.mainArtist)
                if (a.isNotEmpty()) artist[a] = (artist[a] ?: 0f) + v
                for (f in families[k].orEmpty()) family[f] = (family[f] ?: 0f) + v
            }
            val famTotal = family.values.filter { it > 0 }.sum().coerceAtLeast(1f)
            val familyShare = family.mapValues { (_, v) -> v / famTotal * 10f }

            // Your sounds: the songs you clearly like, grouped by how they sound.
            val sounds = ArrayList<Sound>()
            val soundZ = ArrayList<FloatArray>()
            if (map != null) {
                val liked = song.filter { it.value >= 0.8f && it.key !in avoid }.mapNotNull { (k, v) -> map.rowOfKey(k).takeIf { it >= 0 }?.let { Triple(k, it, v) } }
                if (liked.size >= 12) {
                    val k = (liked.size / 40).coerceIn(1, 6)
                    val groups = cluster(map, liked, k)
                    val total = groups.sumOf { g -> g.sumOf { it.third.toDouble() } }.toFloat().coerceAtLeast(1f)
                    for (g in groups.sortedByDescending { g -> g.sumOf { it.third.toDouble() } }) {
                        if (g.size < 5) continue
                        val center = SoundMap.average(g.map { map.vector(it.second) }, g.map { it.third }) ?: continue
                        val weight = g.sumOf { it.third.toDouble() }.toFloat() / total
                        val topArtists = g.mapNotNull { byKey[it.first]?.mainArtist }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(3).map { it.key }
                        val topFamily = g.flatMap { families[it.first].orEmpty() }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
                        sounds += Sound(center, weight, topArtists, topFamily, g.sortedByDescending { it.third }.map { it.first })
                        soundZ += map.zScores(center)
                    }
                }
            }
            return TasteModel(song, artist, familyShare, avoid, sounds, soundZ, map)
        }

        /** Weighted k-means on the sound map (cosine), started from far-apart songs so it's the same every time. */
        private fun cluster(map: SoundMap, items: List<Triple<String, Int, Float>>, k: Int): List<List<Triple<String, Int, Float>>> {
            if (k <= 1) return listOf(items)
            val vecs = items.map { map.vector(it.second) }
            fun cos(a: FloatArray, b: FloatArray): Float {
                var d = 0f; var na = 0f; var nb = 0f
                for (i in a.indices) { d += a[i] * b[i]; na += a[i] * a[i]; nb += b[i] * b[i] }
                return d / (sqrt(na) * sqrt(nb) + 1e-9f)
            }
            // Start: the most-liked song, then repeatedly the song farthest from every center so far.
            val centers = ArrayList<FloatArray>()
            centers += vecs[items.indices.maxByOrNull { items[it].third }!!]
            while (centers.size < k) {
                val far = vecs.indices.maxByOrNull { i -> -centers.maxOf { c -> cos(vecs[i], c) } }!!
                centers += vecs[far]
            }
            var assign = IntArray(items.size)
            repeat(12) {
                val next = IntArray(items.size) { i -> centers.indices.maxByOrNull { c -> cos(vecs[i], centers[c]) }!! }
                for (c in centers.indices) {
                    val members = items.indices.filter { next[it] == c }
                    if (members.isEmpty()) continue
                    SoundMap.average(members.map { vecs[it] }, members.map { items[it].third })?.let { centers[c] = it }
                }
                if (next.contentEquals(assign)) return groupsOf(items, next, k)
                assign = next
            }
            return groupsOf(items, assign, k)
        }

        private fun groupsOf(items: List<Triple<String, Int, Float>>, assign: IntArray, k: Int) =
            (0 until k).map { c -> items.indices.filter { assign[it] == c }.map { items[it] } }.filter { it.isNotEmpty() }

        /** Picks [n] songs from [pool] leaning toward high scores, still varied: a weighted draw without repeats. */
        fun <T> leaningDraw(pool: List<T>, n: Int, score: (T) -> Float, rnd: kotlin.random.Random, temperature: Float = 1.5f): List<T> {
            val left = pool.toMutableList()
            val out = ArrayList<T>()
            while (out.size < n && left.isNotEmpty()) {
                val w = left.map { exp((score(it).coerceIn(-10f, 10f) / temperature).toDouble()) }
                var x = rnd.nextDouble() * w.sum()
                var pick = left.lastIndex
                for (i in w.indices) { x -= w[i]; if (x <= 0) { pick = i; break } }
                out += left.removeAt(pick)
            }
            return out
        }
    }
}
