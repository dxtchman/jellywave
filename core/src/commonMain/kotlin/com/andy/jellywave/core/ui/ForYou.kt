package com.andy.jellywave.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.andy.jellywave.core.Album
import com.andy.jellywave.core.AppState
import com.andy.jellywave.core.Artist
import com.andy.jellywave.core.Track
import com.andy.jellywave.core.albumsOf
import com.andy.jellywave.mix.MixPlay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.Clock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.random.Random

/** A playlist made for you from your own library and listening (like the Android app's Daily Mixes and moods). */
data class Mix(val id: String, val title: String, val subtitle: String, val c1: Long, val c2: Long, val tracks: List<Track>)

/** Everything on the For You part of the home screen. */
class ForYou(
    val made: List<Mix>,
    val moods: List<Mix>,
    val decades: List<Mix>,
    val recentAlbums: List<Album>,
    val topArtists: List<Artist>,
) {
    val all: List<Mix> get() = made + moods + decades
}

/**
 * Builds the For You page: Daily Mixes from the genres you play most, On Repeat, Rediscover, Fresh Finds, your
 * hearted songs, moods and decades, plus what you played lately and your top artists. They're made fresh every four
 * hours (midnight, 4, 8, noon, 4 and 8), the same all through each block, and never include songs given a thumbs
 * down. Built in the background; the last build is kept for the session.
 */
object ForYouMixes {
    private var key = ""
    private var last: ForYou? = null

    fun byId(id: String): Mix? = last?.all?.firstOrNull { it.id == id }

    fun cached(app: AppState): ForYou? = last?.takeIf { key.startsWith((app.active?.id ?: "") + "|") }

    /** Which four-hour block of which day it is. */
    private fun slot(): Int {
        val now = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())
        return now.date.toEpochDays() * 10 + now.hour / 4
    }

    suspend fun build(app: AppState): ForYou {
        val tracks = app.allowed(app.tracks)
        val favs = app.favorites
        val history = PlayHistory.all(app)
        val slot = slot()
        val k = "${app.active?.id}|$slot|${tracks.size}|${history.size}|${favs.size}|${app.disliked.size}"
        last?.let { if (k == key) return it }
        val out = withContext(Dispatchers.Default) { generate(tracks, favs, history, slot) }
        key = k
        last = out
        return out
    }

    private class Mood(val id: String, val title: String, val sub: String, val c1: Long, val c2: Long, val words: List<String>)

    private val moods = listOf(
        Mood("chill", "Chill", "Laid-back and easy", 0xFF3A7BD5, 0xFF00D2FF,
            listOf("chill", "lo-fi", "lofi", "ambient", "downtempo", "trip hop", "trip-hop", "acoustic", "jazz", "bossa", "chillhop", "chillwave", "soul", "chillstep")),
        Mood("hype", "Hype", "Heavy drops, high energy", 0xFFFF416C, 0xFFFF4B2B,
            listOf("dubstep", "riddim", "drum and bass", "drum & bass", "drum n bass", "dnb", "hardstyle", "trap", "bass music", "metal", "hardcore", "brostep", "punk", "tearout", "neurofunk", "jungle")),
        Mood("party", "Party", "Dance floor ready", 0xFF8E2DE2, 0xFFFF00CC,
            listOf("house", "dance", "edm", "electro", "disco", "techno", "club", "future bass", "reggaeton", "big room", "trance", "electronic")),
        Mood("focus", "Focus", "Fewer words, more flow", 0xFF11998E, 0xFF38EF7D,
            listOf("classical", "instrumental", "ambient", "soundtrack", "score", "piano", "post-rock", "minimal", "lo-fi", "lofi", "new age")),
        Mood("night", "Late Night", "After-hours vibes", 0xFF141E30, 0xFF6A3093,
            listOf("r&b", "rnb", "synthwave", "darkwave", "deep house", "neo soul", "neo-soul", "slowed", "witch house", "phonk", "vaporwave")),
        Mood("feelgood", "Feel Good", "Instant mood boost", 0xFFF7971E, 0xFFFFD200,
            listOf("funk", "pop", "reggae", "motown", "ska", "country", "afrobeat", "k-pop", "kpop", "j-pop", "disco")),
        Mood("rap", "Rap Caviar", "Bars on bars", 0xFF232526, 0xFFE52D27, listOf("hip hop", "hip-hop", "rap", "drill", "grime", "trap")),
        Mood("rock", "Rock Out", "Guitars up", 0xFF603813, 0xFFB29F94, listOf("rock", "alternative", "grunge", "emo", "indie", "metalcore", "pop punk")),
    )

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
    private fun knownFirst(pool: List<Track>, known: (Track) -> Boolean, r: Random): List<Track> {
        val k = pool.filter(known).shuffled(r)
        val u = pool.filterNot(known).shuffled(r)
        val out = ArrayList<Track>(pool.size)
        val ki = k.iterator()
        val ui = u.iterator()
        while (ki.hasNext() || ui.hasNext()) {
            if (ki.hasNext()) out += ki.next()
            if (ki.hasNext()) out += ki.next()
            if (ui.hasNext()) out += ui.next()
        }
        return out
    }

    internal fun generate(tracks: List<Track>, favs: Set<String>, history: List<MixPlay>, slot: Int): ForYou {
        if (tracks.isEmpty()) return ForYou(emptyList(), emptyList(), emptyList(), emptyList(), emptyList())
        fun rnd(id: String) = Random(slot * 31 + id.hashCode())
        val byKey = tracks.associateBy { it.key }
        val counts = HashMap<String, Int>()
        history.forEach { counts[it.key] = (counts[it.key] ?: 0) + 1 }
        val recent = history.sortedByDescending { it.at }.map { it.key }.distinct()
        fun fav(t: Track) = t.id in favs
        fun known(t: Track) = (counts[t.key] ?: 0) > 0 || fav(t)
        val made = ArrayList<Mix>()

        // Daily Mixes: one for each genre you play most (or the biggest genres while there's no history yet).
        val genreScore = HashMap<String, Int>()
        tracks.forEach { t ->
            val g = t.genre.trim().lowercase()
            if (g.isNotEmpty()) genreScore[g] = (genreScore[g] ?: 0) + 1 + (counts[t.key] ?: 0) * 5 + (if (fav(t)) 3 else 0)
        }
        val dailyColors = listOf(0xFF7F00FF to 0xFFE100FF, 0xFF00B09B to 0xFF96C93D, 0xFFFC466B to 0xFF3F5EFB, 0xFFF12711 to 0xFFF5AF19)
        val daily = ArrayList<Mix>()
        genreScore.entries.sortedByDescending { it.value }.map { it.key }.take(4).forEachIndexed { i, g ->
            val pool = tracks.filter { it.genre.trim().lowercase() == g }
            if (pool.size < 8) return@forEachIndexed
            val list = spread(knownFirst(pool, ::known, rnd("daily$i")), 3, 40)
            val artists = list.map { it.artistOrAlbumArtist }.distinct().take(3).joinToString(", ")
            val (a, b) = dailyColors[i % dailyColors.size]
            daily += Mix("daily$i", "Daily Mix ${daily.size + 1}", artists.ifBlank { g.replaceFirstChar { it.uppercase() } }, a, b, list)
        }
        made += daily

        // On Repeat: what you've played most lately.
        val onRepeat = recent.take(150).mapNotNull { byKey[it] }.sortedByDescending { counts[it.key] ?: 0 }.take(50)
        if (onRepeat.size >= 5) made += Mix("onrepeat", "On Repeat", "Songs you can't stop playing", 0xFFFF5F6D, 0xFFFFC371, onRepeat)

        // Liked Mix: your hearted songs, shuffled.
        val liked = tracks.filter(::fav).shuffled(rnd("favs")).take(60)
        if (liked.size >= 8) made += Mix("favorites", "Liked Mix", "Your hearted songs, shuffled", 0xFFED213A, 0xFF93291E, liked)

        // Rediscover: songs you played or hearted but haven't heard lately.
        val recentTop = recent.take(60).toSet()
        val rd = spread(tracks.filter { known(it) && it.key !in recentTop }.shuffled(rnd("rediscover")), 2, 40)
        if (rd.size >= 8) made += Mix("rediscover", "Rediscover", "Old favorites worth another spin", 0xFF4568DC, 0xFFB06AB3, rd)

        // Fresh Finds: added lately and never played.
        val fresh = spread(tracks.filter { (counts[it.key] ?: 0) == 0 }.sortedByDescending { it.addedAt }.take(150).shuffled(rnd("fresh")), 3, 40)
        if (fresh.size >= 8) made += Mix("fresh", "Fresh Finds", "New in your library", 0xFF56AB2F, 0xFFA8E063, fresh)

        // Moods, from genre tags.
        val moodMixes = moods.mapNotNull { m ->
            val pool = tracks.filter { t -> val g = t.genre.lowercase(); g.isNotBlank() && m.words.any { w -> g == w || g.contains(w) } }
            val list = spread(pool.shuffled(rnd(m.id)), 3, 50)
            if (list.size >= 8) Mix("mood_${m.id}", m.title, m.sub, m.c1, m.c2, list) else null
        }

        // Decades.
        val decades = tracks.filter { it.year in 1950..2100 }.groupBy { it.year / 10 * 10 }.entries.sortedByDescending { it.key }.mapNotNull { (decade, ts) ->
            if (ts.size < 20) return@mapNotNull null
            val title = if (decade >= 2000) "${decade}s Mix" else "${decade % 100}s Mix"
            Mix("decade_$decade", title, "Throwbacks from the ${decade}s", 0xFF16222A, 0xFF3A6073, spread(ts.shuffled(rnd("dec$decade")), 3, 50))
        }

        // What you played lately, as albums, newest first.
        val albumsByKey = albumsOf(tracks).associateBy { it.key }
        val recentAlbums = recent.mapNotNull { byKey[it]?.albumKey }.distinct().mapNotNull { albumsByKey[it] }.take(15)

        // Your top artists: the most played (hearts count too).
        val artistScore = HashMap<String, Int>()
        tracks.forEach { t ->
            val s = (counts[t.key] ?: 0) * 3 + (if (fav(t)) 2 else 0)
            if (s > 0) artistScore[t.artistOrAlbumArtist.trim()] = (artistScore[t.artistOrAlbumArtist.trim()] ?: 0) + s
        }
        val byArtist = tracks.groupBy { it.artistOrAlbumArtist.trim() }
        val topArtists = artistScore.entries.filter { it.key.isNotBlank() }.sortedByDescending { it.value }.take(12)
            .mapNotNull { (name, _) -> byArtist[name]?.let { Artist(name, it) } }

        return ForYou(made, moodMixes, decades, recentAlbums, topArtists)
    }
}

/** The For You page, made in the background (null until it's ready). */
@Composable
fun rememberForYou(app: AppState): ForYou? {
    var data by remember { mutableStateOf(ForYouMixes.cached(app)) }
    LaunchedEffect(app.tracks, app.favorites, app.disliked, app.active) {
        if (app.tracks.isNotEmpty()) data = ForYouMixes.build(app)
    }
    return data
}

/** One For You section ("made", "recent", "artists", "moods" or "decades") for the home screen's list. */
fun LazyListScope.forYouSection(app: AppState, nav: Nav, wide: Boolean, f: ForYou, section: String, title: @Composable (String) -> Unit) {
    val cardW = if (wide) 170.dp else 140.dp
    fun mixRow(name: String, mixes: List<Mix>) {
        if (mixes.isEmpty()) return
        item(key = section + "_t") { title(name) }
        item(key = section) {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                items(mixes, key = { it.id }) { m -> MixCard(m, Modifier.width(cardW)) { nav.go(Screen.MixDetail(m.id)) } }
            }
        }
    }
    when (section) {
        "made" -> mixRow("Made for you", f.made)
        "moods" -> mixRow("Moods", f.moods)
        "decades" -> mixRow("Decades", f.decades)
        "recent" -> if (f.recentAlbums.isNotEmpty()) {
            item(key = "recent_t") { title("Recently played") }
            item(key = "recent") {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(f.recentAlbums, key = { "r" + it.key }) { a -> AlbumCard(app, a, Modifier.width(cardW)) { nav.go(Screen.AlbumDetail(a.key)) } }
                }
            }
        }
        "artists" -> if (f.topArtists.isNotEmpty()) {
            item(key = "artists_t") { title("Your top artists") }
            item(key = "artists") {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(f.topArtists, key = { "a" + it.name }) { a ->
                        Column(Modifier.width(if (wide) 130.dp else 108.dp).clickable { nav.go(Screen.ArtistDetail(a.name)) }, horizontalAlignment = Alignment.CenterHorizontally) {
                            BoxSquare { side -> Cover(app, a.art, side, corner = side / 2, px = 300) }
                            Spacer(Modifier.height(6.dp))
                            Text(a.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
        }
    }
}

/** A made-for-you playlist's card: its colors, with its name on it, and who's in it underneath. */
@Composable
fun MixCard(m: Mix, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(modifier.clickable(onClick = onClick)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(10.dp))
                .background(Brush.linearGradient(listOf(Color(m.c1), Color(m.c2)))),
        ) {
            Text(
                m.title, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold, lineHeight = 21.sp, maxLines = 2,
                modifier = Modifier.align(Alignment.BottomStart).padding(12.dp),
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(m.subtitle, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 12.sp, color = JW.dim, lineHeight = 15.sp)
    }
}

/** One made-for-you playlist: play it, shuffle it, or pick a song. */
@Composable
fun MixScreen(app: AppState, nav: Nav, id: String) {
    val m = ForYouMixes.byId(id)
    Column(Modifier.fillMaxSize()) {
        TopBar(m?.title ?: "Mix", nav)
        if (m == null) {
            Text("This mix has been remade. Go back to Home for the new ones.", color = JW.dim, modifier = Modifier.padding(24.dp))
            return
        }
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                Box(
                    Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(140.dp).clip(RoundedCornerShape(14.dp))
                        .background(Brush.linearGradient(listOf(Color(m.c1), Color(m.c2)))).padding(16.dp),
                ) {
                    Column(Modifier.align(Alignment.BottomStart)) {
                        Text(m.title, color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                        Text("${m.subtitle} • ${m.tracks.size} songs", color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            item {
                Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = { app.player.play(m.tracks) }) { Icon(Icons.Rounded.PlayArrow, null); Spacer(Modifier.width(6.dp)); Text("Play") }
                    OutlinedButton(onClick = { app.player.play(m.tracks, shuffled = true) }) { Icon(JwIcons.Shuffle, null); Spacer(Modifier.width(6.dp)); Text("Shuffle") }
                }
            }
            itemsIndexed(m.tracks, key = { i, t -> "$i" + t.key }) { i, t -> SongRow(app, nav, t, m.tracks, i) }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}
