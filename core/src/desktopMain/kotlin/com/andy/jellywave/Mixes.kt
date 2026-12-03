package com.andy.jellywave

import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import kotlin.random.Random

/** A generated playlist, like Spotify's Daily Mixes and mood playlists. */
data class Mix(
    val id: String,
    val kind: String,
    val title: String,
    val subtitle: String,
    val c1: Long,
    val c2: Long,
    val tracks: List<Track>,
)

/**
 * Builds mixes from your own library and listening history. Mood mixes use genre tags
 * (from Jellyfin or your files), so better-tagged music gives better moods.
 * Mixes reshuffle every 4 hours, on the clock: midnight, 4 am, 8 am, noon, 4 pm and 8 pm.
 */
object Mixes {
    /**
     * A mood is matched by genre tag when a song has one. Songs with no genre are matched by their
     * measured energy and tempo instead. Moods marked featOnly always use the measurements.
     */
    private class Mood(
        val id: String, val title: String, val sub: String, val c1: Long, val c2: Long,
        val words: List<String>,
        val featOnly: Boolean = false,
        val feat: ((Feat) -> Boolean)? = null,
    )

    private val moods = listOf(
        Mood("chill", "Chill", "Laid-back and easy", 0xFF3A7BD5, 0xFF00D2FF,
            listOf("chill", "lo-fi", "lofi", "ambient", "downtempo", "trip hop", "trip-hop", "acoustic", "jazz", "bossa", "chillhop", "chillwave", "soul", "chillstep"),
            feat = { it.energy < 0.36f }),
        Mood("hype", "Hype", "Heavy drops, high energy", 0xFFFF416C, 0xFFFF4B2B,
            listOf("dubstep", "riddim", "drum and bass", "drum & bass", "drum n bass", "dnb", "hardstyle", "trap", "bass music", "metal", "hardcore", "brostep", "punk", "tearout", "neurofunk", "jungle"),
            feat = { it.energy > 0.74f }),
        Mood("party", "Party", "Dance floor ready", 0xFF8E2DE2, 0xFFFF00CC,
            listOf("house", "dance", "edm", "electro", "disco", "techno", "club", "future bass", "reggaeton", "big room", "trance", "electronic"),
            feat = { it.energy > 0.56f && it.bpm in 114..136 }),
        Mood("focus", "Focus", "Fewer words, more flow", 0xFF11998E, 0xFF38EF7D,
            listOf("classical", "instrumental", "ambient", "soundtrack", "score", "piano", "post-rock", "minimal", "lo-fi", "lofi", "new age"),
            feat = { it.energy < 0.28f }),
        Mood("night", "Late Night", "After-hours vibes", 0xFF141E30, 0xFF6A3093,
            listOf("r&b", "rnb", "synthwave", "darkwave", "deep house", "neo soul", "neo-soul", "slowed", "witch house", "phonk", "vaporwave"),
            feat = { it.energy in 0.3f..0.55f && it.bpm < 112 }),
        Mood("feelgood", "Feel Good", "Instant mood boost", 0xFFF7971E, 0xFFFFD200,
            listOf("funk", "pop", "reggae", "motown", "ska", "country", "afrobeat", "k-pop", "kpop", "j-pop", "disco"),
            feat = { it.energy in 0.5f..0.74f && it.bpm in 95..126 }),
        Mood("rap", "Rap Caviar", "Bars on bars", 0xFF232526, 0xFFE52D27,
            listOf("hip hop", "hip-hop", "rap", "drill", "grime", "trap")),
        Mood("rock", "Rock Out", "Guitars up", 0xFF603813, 0xFFB29F94,
            listOf("rock", "alternative", "grunge", "emo", "indie", "metalcore", "pop punk")),
        Mood("workout", "Workout", "Fast and loud, by the numbers", 0xFFCB2D3E, 0xFFEF473A,
            emptyList(), featOnly = true, feat = { it.energy > 0.66f && it.bpm in 120..180 }),
        Mood("winddown", "Wind Down", "The quietest songs you own", 0xFF2C3E50, 0xFF4CA1AF,
            emptyList(), featOnly = true, feat = { it.energy < 0.24f }),
    )

    @Volatile private var cacheKey = ""
    @Volatile private var cache: List<Mix> = emptyList()

    private fun day(): Int {
        val c = Calendar.getInstance()
        return c.get(Calendar.YEAR) * 1000 + c.get(Calendar.DAY_OF_YEAR)
    }

    /** Which 4-hour block of the day it is (changes at midnight, 4, 8, 12, 16 and 20 o'clock): mixes are made fresh for each. */
    fun slot(): Int = day() * 10 + Calendar.getInstance().get(Calendar.HOUR_OF_DAY) / 4

    /** What was built last (instant; may be a little out of date), only ever the signed-in person's own. */
    fun cached(): List<Mix> = if (mine()) cache else emptyList()

    /** Whether what's in memory was made for the account and person signed in now (keys start with them). */
    private fun mine() = cacheKey.startsWith("${Settings.serverAccount}|${Settings.userId}|")

    // The last mixes are kept on disk (each account and person their own), so they're there the moment the app
    // opens: building them takes seconds for a big library, and the copy in memory is gone whenever the app restarts.
    private fun diskFile() = java.io.File(java.io.File(Library.app.filesDir, "mixes").apply { mkdirs() }, Servers.pk("mixes_" + Settings.userId.ifEmpty { "local" }) + ".json")

    /**
     * The mixes saved last time, when nothing's in memory yet (quick, and doesn't wait for a build that's running).
     * Off the main thread: it reads and looks up a few thousand songs.
     */
    fun restore(): List<Mix> {
        // Test builds kept them inside the settings, which made every settings save bigger: gone from there.
        val old = Servers.pk("mix_cache_" + Settings.userId)
        if (Settings.prefs.getString(old, null) != null) Settings.prefs.edit().remove(old).apply()
        if (cache.isNotEmpty() && mine()) return cache
        if (Library.visible().isEmpty()) return emptyList() // the library isn't loaded yet
        val saved = runCatching {
            val f = diskFile()
            if (!f.exists()) return emptyList()
            val o = JSONObject(f.readText())
            val arr = o.getJSONArray("mixes")
            val list = (0 until arr.length()).mapNotNull { i ->
                val m = arr.getJSONObject(i)
                val keys = m.getJSONArray("tracks")
                val tracks = (0 until keys.length()).mapNotNull { Library.get(keys.getString(it)) }
                if (tracks.isEmpty()) null
                else Mix(m.getString("id"), m.getString("kind"), m.getString("title"), m.getString("subtitle"), m.getLong("c1"), m.getLong("c2"), tracks)
            }
            o.getString("key") to list
        }.getOrNull() ?: return emptyList()
        if (saved.second.isEmpty()) return emptyList()
        if (cache.isNotEmpty() && mine()) return cache
        cacheKey = saved.first
        cache = saved.second
        return cache
    }

    private fun save(key: String, mixes: List<Mix>) {
        runCatching {
            val arr = JSONArray()
            for (m in mixes) {
                arr.put(
                    JSONObject().put("id", m.id).put("kind", m.kind).put("title", m.title).put("subtitle", m.subtitle)
                        .put("c1", m.c1).put("c2", m.c2).put("tracks", JSONArray(m.tracks.map { it.key })),
                )
            }
            val f = diskFile()
            val tmp = java.io.File(f.path + ".tmp")
            tmp.writeText(JSONObject().put("key", key).put("mixes", arr).toString())
            tmp.renameTo(f)
        }
    }

    /**
     * Builds the mixes. Seconds for a big library: call it off the main thread. On the web (one thread for the page
     * and everything else) it never makes them: it gives what's there and has fresh ones made in pieces ([buildSoft]).
     */
    @Synchronized
    fun build(): List<Mix> {
        if (WebHost.isWeb) {
            if (cache.isEmpty() || !mine()) restore()
            if (!softQueued) {
                softQueued = true
                softScope.launch { try { buildSoft() } finally { softQueued = false } }
            }
            return cached()
        }
        return kotlinx.coroutines.runBlocking { make() }
    }

    /**
     * [build], made in pieces on the web so the page keeps drawing meanwhile: building them in one go froze it for
     * seconds on a phone (when the app opened, and again after every song, as play counts are part of them).
     */
    suspend fun buildSoft(): List<Mix> = if (!WebHost.isWeb) build() else softLock.withLock { make() }

    @Volatile private var softQueued = false
    private val softLock = kotlinx.coroutines.sync.Mutex()
    private val softScope by lazy { kotlinx.coroutines.MainScope() }

    private suspend fun make(): List<Mix> {
        // Thumbs-down songs stay out of every mix (Made for you, moods, decades, the daylist).
        val nope = YourTaste.disliked
        val all = Library.visible()
        val tracks = if (nope.isEmpty()) all else all.filter { it.key !in nope }
        val counts = Library.playCounts
        val recent = Library.recentPlays
        // What they're made from. Stamps, not counters, so the same things give the same key each time the app opens
        // and last time's mixes are used instead of being made again (seconds for a big library in a browser).
        val base = "${Settings.serverAccount}|${Settings.userId}|${slot()}|p${com.andy.jellywave.mix.Daylist.Part.of(Calendar.getInstance().get(Calendar.HOUR_OF_DAY))}|${all.size}|${counts.size}|${recent.firstOrNull()}|${Library.localFavorites.size + Library.jfFavorites.size}|${Analysis.count / 25}|t${TasteProfile.stamp()}"
        val key = "$base|y${YourTaste.stamp}|d${nope.hashCode()}"
        // Saved last time with the same songs, plays, favorites and time of day: those are the mixes, no work needed.
        if (cache.isEmpty() || !mine()) restore()
        if (key == cacheKey) return cache
        // Just opened, and what's learned about your taste (the model, the songs turned down) isn't worked out again
        // yet: when nothing else changed, last time's mixes stand. Once it is, the key says whether they still do.
        if (YourTaste.stamp.isEmpty() && cache.isNotEmpty() && cacheKey.startsWith("$base|y")) return cache
        // A mistake in one mix must never take the app down: keep the last mixes instead.
        val out = try {
            WebHost.timed("making the mixes") { generate(tracks, counts, recent) }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            android.util.Log.e("JW-Mixes", "making mixes failed", e)
            return cached()
        }
        cacheKey = key
        cache = out
        save(key, out)
        return out
    }

    @Volatile private var breathAt = 0L

    /** On the web, lets the page draw a frame after every ~12 ms of work (a browser has one thread for both). */
    private suspend fun breathe() {
        if (!WebHost.isWeb) return
        val now = System.currentTimeMillis()
        if (now - breathAt < 12) return
        kotlinx.coroutines.delay(1)
        breathAt = System.currentTimeMillis()
    }

    /** filter, pausing on the web as it goes (see [breathe]). */
    private suspend fun List<Track>.keep(test: (Track) -> Boolean): List<Track> {
        val out = ArrayList<Track>()
        for (i in indices) {
            val t = this[i]
            if (test(t)) out += t
            if (i and 255 == 255) breathe()
        }
        return out
    }

    fun byId(id: String): Mix? = build().firstOrNull { it.id == id }

    private fun rnd(id: String) = Random(slot() * 31 + id.hashCode())

    /** Keeps any one artist from taking over a mix. */
    private fun spread(list: List<Track>, perArtist: Int, limit: Int): List<Track> {
        val seen = HashMap<String, Int>()
        val out = ArrayList<Track>()
        for (t in list) {
            val a = t.artistOrAlbumArtist.lowercase()
            val n = seen[a] ?: 0
            if (n >= perArtist) continue
            seen[a] = n + 1
            out += t
            if (out.size >= limit) break
        }
        return out
    }

    /** Songs you've played or hearted mixed in with ones you haven't (two to one). */
    private fun knownFirst(pool: List<Track>, counts: Map<String, Int>, r: Random): List<Track> {
        val known = pool.filter { (counts[it.key] ?: 0) > 0 || Library.isFavorite(it) }.shuffled(r)
        val unknown = pool.filter { (counts[it.key] ?: 0) == 0 && !Library.isFavorite(it) }.shuffled(r)
        val out = ArrayList<Track>(pool.size)
        val ki = known.iterator()
        val ui = unknown.iterator()
        while (ki.hasNext() || ui.hasNext()) {
            if (ki.hasNext()) out += ki.next()
            if (ki.hasNext()) out += ki.next()
            if (ui.hasNext()) out += ui.next()
        }
        return out
    }

    private fun matches(t: Track, m: Mood): Boolean {
        val g = t.genre.lowercase()
        if (!m.featOnly && g.isNotBlank()) return m.words.any { w -> g == w || g.contains(w) }
        val f = Analysis.get(t.key) ?: return false
        return m.feat?.invoke(f) ?: false
    }

    /** "Song radio": songs that go with this one (same artist or genre, similar tempo, energy and era). */
    fun radio(seed: Track): List<Track> {
        val r = Random(System.nanoTime())
        val sf = Analysis.get(seed.key)
        val sArtist = seed.artistOrAlbumArtist.lowercase()
        val sGenre = seed.genre.trim().lowercase()
        val picked = TasteProfile.artistKeys
        val scored = Library.visible().filter { it.key != seed.key && it.key !in YourTaste.disliked }.map { t ->
            var s = r.nextDouble() * 1.5
            if (t.artistOrAlbumArtist.lowercase() == sArtist) s += 3.0
            if (sGenre.isNotEmpty() && t.genre.trim().lowercase() == sGenre) s += 3.0
            if (t.albumKey == seed.albumKey) s += 0.5
            if (seed.year > 0 && t.year > 0 && kotlin.math.abs(t.year - seed.year) <= 5) s += 1.0
            val f = Analysis.get(t.key)
            if (sf != null && f != null) {
                if (kotlin.math.abs(f.bpm - sf.bpm) <= 8) s += 2.0
                if (kotlin.math.abs(f.energy - sf.energy) <= 0.15f) s += 2.0
            }
            if (Library.isFavorite(t)) s += 0.5
            if (picked.isNotEmpty() && Taste.artistOf(t)?.let { Taste.normName(it) in picked } == true) s += 1.0
            t to s
        }.filter { it.second >= 3.0 }.sortedByDescending { it.second }.map { it.first }
        val seen = HashMap<String, Int>()
        val out = ArrayList<Track>()
        out += seed
        for (t in scored) {
            val a = t.artistOrAlbumArtist.lowercase()
            val n = seen[a] ?: 0
            if (n >= (if (a == sArtist) 6 else 3)) continue
            seen[a] = n + 1
            out += t
            if (out.size >= 50) break
        }
        return out
    }

    private suspend fun generate(tracks: List<Track>, counts: Map<String, Int>, recent: List<String>): List<Mix> {
        if (tracks.isEmpty()) return emptyList()
        val out = ArrayList<Mix>()
        val byKey = tracks.associateBy { it.key }

        // Daylist: changes with the time of day (see shared/common SmartMix.kt).
        val daylist = try { SmartMixes.daylist(tracks, ::breathe) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Throwable) { null }
        daylist?.let { out += it }
        breathe()
        val recentTop = recent.take(60).toSet()

        // On Repeat: what you've played most lately.
        val onRepeat = recent.take(150).mapNotNull { byKey[it] }.distinct()
            .sortedByDescending { counts[it.key] ?: 0 }.take(50)
        if (onRepeat.size >= 5) out += Mix("onrepeat", "onrepeat", "On Repeat", "Songs you can't stop playing", 0xFFFF5F6D, 0xFFFFC371, onRepeat)

        // Your Top Artists: the artists you picked when you signed in.
        val pickedArtists = TasteProfile.artistKeys
        val pickedGenres = TasteProfile.genres.toSet()
        fun isPicked(t: Track) = pickedArtists.isNotEmpty() && Taste.artistOf(t)?.let { Taste.normName(it) in pickedArtists } == true
        if (pickedArtists.isNotEmpty()) {
            val list = spread(knownFirst(tracks.keep { isPicked(it) }, counts, rnd("picks")), 4, 50)
            val names = list.map { it.artistOrAlbumArtist }.distinct().take(3).joinToString(", ")
            if (list.size >= 8) out += Mix("picks", "picks", "Your Top Artists", names, 0xFFB66CF0, 0xFF3B1E6E, list)
        }

        val taste = YourTaste.model
        val dailyColors = listOf(0xFF7F00FF to 0xFFE100FF, 0xFF00B09B to 0xFF96C93D, 0xFFFC466B to 0xFF3F5EFB, 0xFFF12711 to 0xFFF5AF19, 0xFF11998E to 0xFF38EF7D, 0xFFFF416C to 0xFFFF4B2B)
        if (taste.sounds.size >= 2) {
            // Daily Mixes, the way Spotify makes them: one per sound you listen to (learned from what you play
            // through and what you skip), mostly songs you love in that sound plus some you haven't found yet.
            for ((i, sound) in taste.sounds.take(6).withIndex()) {
                val r = rnd("daily$i")
                val near = tracks.keep { it.key !in taste.avoid && taste.fitTo(i, it.key) > 1.4f && taste.soundOf(it.key) == i }
                if (near.size < 10) continue
                val liked = near.filter { (taste.songs[it.key] ?: 0f) > 0.5f }.map { it to (taste.songs[it.key] ?: 0f) + r.nextFloat() * 2f }.sortedByDescending { it.second }.map { it.first }
                val unknown = near.filter { (taste.songs[it.key] ?: 0f) == 0f }.map { it to taste.fitTo(i, it.key) + r.nextFloat() }.sortedByDescending { it.second }.map { it.first }
                val mixed = ArrayList<Track>()
                val ki = liked.iterator()
                val ui = unknown.iterator()
                while (mixed.size < 80 && (ki.hasNext() || ui.hasNext())) {
                    if (ki.hasNext()) mixed += ki.next()
                    if (ki.hasNext()) mixed += ki.next()
                    if (ui.hasNext()) mixed += ui.next()
                }
                val list = spread(mixed, 3, 40)
                if (list.size < 10) continue
                val artists = (sound.topArtists + list.map { it.artistOrAlbumArtist }).distinct().take(3).joinToString(", ")
                val (a, b) = dailyColors[i % dailyColors.size]
                out += Mix("daily$i", "daily", "Daily Mix ${i + 1}", artists, a, b, list)
            }
            // Discover: songs in your library you've never played, picked by how well they fit your taste.
            val r = rnd("discover")
            val never = tracks.keep { (counts[it.key] ?: 0) == 0 && it.key !in taste.songs && it.key !in taste.avoid && it.durationMs >= 90_000 }
            val songs = SmartMixes.songs(never, emptyList(), breathe = ::breathe)
            breathe()
            val byKey2 = never.associateBy { it.key }
            val ranked = songs.map { it to it.taste + r.nextFloat() * 0.8f }.sortedByDescending { it.second }.mapNotNull { byKey2[it.first.key] }
            val disc = spread(ranked.take(120), 2, 30)
            if (disc.size >= 10) out += Mix("discover", "fresh", "Discover", "New to you, picked for your taste", 0xFF8E2DE2, 0xFF4A00E0, disc)
        } else {
            // Daily Mixes: built around your top genres (or biggest genres if there's no history yet).
            val genreScore = HashMap<String, Int>()
            tracks.keep { t ->
                val g = t.genre.trim().lowercase()
                if (g.isNotEmpty()) genreScore[g] = (genreScore[g] ?: 0) + 1 + (counts[t.key] ?: 0) * 5
                false
            }
            // Genres you picked come first.
            if (pickedGenres.isNotEmpty()) genreScore.keys.toList().forEach { g ->
                if (Taste.genresOfTag(g).any { it in pickedGenres }) genreScore[g] = genreScore.getValue(g) * 3 + 100
            }
            val topGenres = genreScore.entries.sortedByDescending { it.value }.map { it.key }.take(4)
            val dailyColors = listOf(0xFF7F00FF to 0xFFE100FF, 0xFF00B09B to 0xFF96C93D, 0xFFFC466B to 0xFF3F5EFB, 0xFFF12711 to 0xFFF5AF19)
            for ((i, g) in topGenres.withIndex()) {
                val r = rnd("daily$i")
                val pool = tracks.keep { it.genre.trim().lowercase() == g }
                if (pool.size < 8) continue
                val known = pool.filter { (counts[it.key] ?: 0) > 0 || Library.isFavorite(it) }.shuffled(r)
                val unknown = pool.filter { (counts[it.key] ?: 0) == 0 && !Library.isFavorite(it) }.shuffled(r)
                val mixed = ArrayList<Track>()
                val ki = known.iterator()
                val ui = unknown.iterator()
                while (mixed.size < 80 && (ki.hasNext() || ui.hasNext())) {
                    if (ki.hasNext()) mixed += ki.next()
                    if (ki.hasNext()) mixed += ki.next()
                    if (ui.hasNext()) mixed += ui.next()
                }
                val list = spread(mixed, 3, 40)
                val artists = list.map { it.artistOrAlbumArtist }.distinct().take(3).joinToString(", ")
                val (a, b) = dailyColors[i % dailyColors.size]
                out += Mix("daily$i", "daily", "Daily Mix ${i + 1}", artists.ifBlank { g.replaceFirstChar { it.uppercase() } }, a, b, list)
            }
        }

        // A mix for each genre you picked, leaning on the artists you picked.
        for (id in TasteProfile.genres.take(4)) {
            val g = Taste.genre(id) ?: continue
            val pool = tracks.keep { id in Taste.genresOf(it) }
            if (pool.size < 15) continue
            val r = rnd("genre_$id")
            val fav = pool.keep { isPicked(it) }.shuffled(r)
            val rest = knownFirst(pool.keep { !isPicked(it) }, counts, r)
            breathe()
            val mixed = ArrayList<Track>()
            val fi = fav.iterator()
            val ri = rest.iterator()
            while (mixed.size < 120 && (fi.hasNext() || ri.hasNext())) {
                if (fi.hasNext()) mixed += fi.next()
                if (ri.hasNext()) mixed += ri.next()
                if (ri.hasNext()) mixed += ri.next()
            }
            val list = spread(mixed, 3, 50)
            val names = list.map { it.artistOrAlbumArtist }.distinct().take(3).joinToString(", ")
            if (list.size >= 10) out += Mix("genre_$id", "genre", "${g.name} Mix", names, g.c1, g.c2, list)
        }

        // Rediscover: songs you used to play or hearted but haven't heard lately.
        val rediscover = tracks.keep { ((counts[it.key] ?: 0) >= 1 || Library.isFavorite(it)) && it.key !in recentTop }
            .shuffled(rnd("rediscover"))
        val rd = spread(rediscover, 2, 40)
        if (rd.size >= 8) out += Mix("rediscover", "rediscover", "Rediscover", "Old favorites worth another spin", 0xFF4568DC, 0xFFB06AB3, rd)

        // Fresh finds: recently added and never played.
        breathe()
        val newest = tracks.keep { (counts[it.key] ?: 0) == 0 }.sortedByDescending { it.addedAt }.take(150).shuffled(rnd("fresh"))
        val fresh = spread(newest, 3, 40)
        if (fresh.size >= 8) out += Mix("fresh", "fresh", "Fresh Finds", "New in your library", 0xFF56AB2F, 0xFFA8E063, fresh)

        // Favorites shuffled.
        breathe()
        val favs = tracks.keep { Library.isFavorite(it) }.shuffled(rnd("favs"))
        if (favs.size >= 8) out += Mix("favorites", "favorites", "Liked Mix", "Your hearted songs, shuffled", 0xFFED213A, 0xFF93291E, favs.take(60))

        // Moods
        for (m in moods) {
            val pool = tracks.keep { matches(it, m) }.shuffled(rnd(m.id))
            val list = spread(pool, 3, 50)
            if (list.size >= 8) out += Mix("mood_${m.id}", "mood", m.title, m.sub, m.c1, m.c2, list)
        }

        // Decades
        val byDecade = tracks.keep { it.year in 1950..2100 }.groupBy { it.year / 10 * 10 }
            .entries.sortedByDescending { it.key }
        for ((decade, ts) in byDecade) {
            breathe()
            if (ts.size < 20) continue
            val list = spread(ts.shuffled(rnd("dec$decade")), 3, 50)
            out += Mix("decade_$decade", "decade", "${decade % 100}s Mix".let { if (decade >= 2000) "${decade}s Mix" else it }, "Throwbacks from the ${decade}s", 0xFF16222A, 0xFF3A6073, list)
        }

        return out
    }
}
