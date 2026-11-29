package com.andy.jellywave

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

/**
 * Jellywave's DJ, like Spotify's: an endless queue built in short sets from your mixes,
 * with a voice that introduces each set. It keeps adding sets as you listen.
 */
object Dj {
    var active by mutableStateOf(false)
        private set
    var setLabel by mutableStateOf("")
        private set

    /** Track key -> what the DJ says when that song starts. */
    val intros = ConcurrentHashMap<String, String>()
    /** What the DJ says first, before the first set's line (kept short and the same, so the PC's copy is reused). */
    @Volatile var opener: String? = null
    /** Track key -> set name, for the "now playing" label. */
    val labels = ConcurrentHashMap<String, String>()

    private val used = HashSet<String>()
    private var step = 0
    /**
     * The mixes for this DJ session, made once when it starts (and refreshed now and then in the background).
     * Mixes.build() for a big library takes seconds and its cache changes with every song played, so asking it
     * for every set made sets late and the app stutter.
     */
    @Volatile private var sessionMixes: List<Mix> = emptyList()
    @Volatile private var mixesAt = 0L
    /** The last song of the last set, so the next set can start close to how it sounds. */
    @Volatile private var lastKey: String? = null
    private val plan = listOf("onrepeat", "picks", "daily", "mood", "genre", "rediscover", "fresh", "favorites", "picks", "daily", "decade", "mood", "genre", "rediscover")
    private val r = Random(System.currentTimeMillis())

    private fun name(): String = Settings.djName.ifBlank { Settings.userName }.trim()

    /** Starts a fresh DJ session and returns the first songs. Slow for a big library: call it off the main thread. */
    @Synchronized
    fun begin(): List<Track> {
        DjVoice.warmUp()
        used.clear()
        intros.clear()
        labels.clear()
        step = 0
        lastKey = null
        sessionMixes = Mixes.build()
        mixesAt = System.currentTimeMillis()
        opener = greeting(true).trim().ifEmpty { null }?.also { DjVoice.prepare(it) }
        val first = nextSet(first = true)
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

    /** The next short set of 4–6 songs, never repeating a song in this session. Call it off the main thread. */
    @Synchronized
    fun nextSet(first: Boolean = false): List<Track> {
        if (System.currentTimeMillis() - mixesAt > 30 * 60_000L || sessionMixes.isEmpty()) {
            sessionMixes = Mixes.build()
            mixesAt = System.currentTimeMillis()
        }
        val mixes = sessionMixes
        val all = Library.visible()
        if (all.isEmpty()) return emptyList()
        repeat(plan.size) {
            val kind = plan[step % plan.size]
            step++
            val candidates = mixes.filter { it.kind == kind }.shuffled(r)
            for (mix in candidates) {
                val pool = mix.tracks.filter { it.key !in used }
                if (pool.size < 3) continue
                val size = 4 + r.nextInt(3)
                val picked = ArrayList<Track>()
                val perArtist = HashMap<String, Int>()
                for (t in pool.shuffled(r)) {
                    val a = t.artistOrAlbumArtist.lowercase()
                    if ((perArtist[a] ?: 0) >= 2) continue
                    perArtist[a] = (perArtist[a] ?: 0) + 1
                    picked += t
                    if (picked.size >= size) break
                }
                if (picked.size < 3) continue
                // Order the set so songs flow into each other: by how they sound (starting close to the end of the last
                // set) when the PC's sound map has them, else from slowest to fastest when tempos are known.
                val m = Sound.map
                val ordered = when {
                    m != null && picked.count { m.rowOfKey(it.key) >= 0 } >= 3 -> {
                        val keys = com.andy.jellywave.mix.Sonic.flow(m, picked.map { it.key }, lastKey)
                        keys.mapNotNull { k -> picked.firstOrNull { it.key == k } }
                    }
                    picked.count { Analysis.get(it.key) != null } >= 3 -> picked.sortedBy { Analysis.get(it.key)?.bpm ?: 999 }
                    else -> picked
                }
                ordered.forEach { used += it.key; labels[it.key] = mix.title }
                lastKey = ordered.last().key
                // The greeting is said separately (see opener), so the first set's line doesn't repeat it.
                val l = line(mix, ordered[0], false)
                intros[ordered[0].key] = l
                DjVoice.prepare(l)
                return ordered
            }
        }
        // Nothing fit the plan (small or untagged library): play a random set.
        val pool = all.filter { it.key !in used }.ifEmpty { used.clear(); all }
        val picked = pool.shuffled(r).take(5)
        picked.forEach { used += it.key; labels[it.key] = "Shuffle" }
        if (picked.isNotEmpty()) {
            val l = "Here's a little bit of everything. Starting with ${picked[0].title} by ${picked[0].artist}."
            intros[picked[0].key] = l
            DjVoice.prepare(l)
        }
        return picked
    }

    private fun greeting(first: Boolean): String {
        if (!first) return ""
        val n = name()
        // A few fixed openers: each is made by the PC once and then kept on the phone, so the DJ starts talking
        // right away.
        return listOf(
            "Hey${if (n.isNotEmpty()) " $n" else ""}, it's your DJ. ",
            "What's up${if (n.isNotEmpty()) " $n" else ""}, DJ here. ",
            "Hey${if (n.isNotEmpty()) " $n" else ""}, welcome back. ",
        ).random(r)
    }

    private fun line(mix: Mix, t: Track, first: Boolean): String {
        val g = greeting(first)
        val song = "${t.title} by ${t.artist}"
        val options = when (mix.kind) {
            "onrepeat" -> listOf(
                "${g}Let's start with some songs you've had on repeat. Here's $song.",
                "${g}You've been playing these a lot lately, so let's run it back. $song.",
            )
            "daily" -> listOf(
                "${g}Now some ${mix.subtitle.substringBefore(',')} and more, straight from your ${mix.title}. This is $song.",
                "${g}Switching it up with a few from your ${mix.title}. Up first, $song.",
            )
            "mood" -> listOf(
                "${g}Time for a ${mix.title.lowercase()} moment. ${mix.subtitle}. Here's $song.",
                "${g}Let's change the vibe. ${mix.title} coming up, starting with $song.",
            )
            "picks" -> listOf(
                "${g}Here's one from an artist you told me you love. $song.",
                "${g}Going back to your top artists now. This is $song.",
            )
            "genre" -> listOf(
                "${g}Let's get into some ${mix.title.removeSuffix(" Mix")}. Here's $song.",
                "${g}More ${mix.title.removeSuffix(" Mix")} coming up, starting with $song.",
            )
            "rediscover" -> listOf(
                "${g}Here's something you haven't heard in a while. Remember $song?",
                "${g}Digging into the archives now. $song.",
            )
            "fresh" -> listOf(
                "${g}Some fresh finds you haven't played yet. Let's start with $song.",
                "${g}New stuff in your library. Give $song a shot.",
            )
            "favorites" -> listOf(
                "${g}A few of your liked songs now. $song.",
                "${g}Straight from your favorites, $song.",
            )
            "decade" -> listOf(
                "${g}Throwback time. ${mix.subtitle}, starting with $song.",
                "${g}Let's go back to the ${mix.title.removeSuffix(" Mix")}. $song.",
            )
            else -> listOf("${g}Up next, $song.")
        }
        return options.random(r)
    }
}
