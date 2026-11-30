package com.andy.jellywave.core

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlin.random.Random
import com.andy.jellywave.core.ui.PlayHistory
import kotlinx.coroutines.launch

// The iPhone app's internet radio and smart playlists (the Android and desktop apps have their own, with more).

/**
 * Internet radio: stations from Radio Browser (radio-browser.info), the free, community-run directory of radio
 * streams (no key; it asks apps to name themselves and to tell it when a station is played).
 */
object RadioBrowser {
    @Serializable
    data class Station(
        val id: String,
        val name: String,
        val url: String,
        val favicon: String = "",
        val tags: String = "",
        val country: String = "",
        val codec: String = "",
        val bitrate: Int = 0,
    ) {
        val about: String get() = listOf(
            tags.split(',').map { it.trim() }.filter { it.isNotBlank() }.take(3).joinToString(", "),
            country,
            listOf(codec.uppercase(), if (bitrate > 0) "$bitrate kbps" else "").filter { it.isNotBlank() }.joinToString(" "),
        ).filter { it.isNotBlank() }.joinToString(" • ")

        /** As something the player can play: a live stream (key "radio:…", the address in [Track.uri]). */
        fun track() = Track(key = "radio:$id", title = name, artist = "Internet radio", album = country.ifBlank { "Radio" },
            albumKey = "radio:album:$id", uri = url, art = favicon.ifBlank { null }, container = codec.lowercase(), genre = tags.substringBefore(',').trim())
    }

    private const val AGENT = "Sonicwave/1.0"
    private val hosts = listOf("de1.api.radio-browser.info", "fi1.api.radio-browser.info", "de2.api.radio-browser.info")
    private var host: String? = null

    private suspend fun get(path: String): String {
        var last: Exception? = null
        for (h in listOfNotNull(host) + hosts.shuffled()) {
            try {
                val r = Http.get("https://$h$path", mapOf("User-Agent" to AGENT))
                if (r.ok) { host = h; return r.body }
            } catch (e: Exception) { last = e }
        }
        throw ServerError("Couldn't reach the radio directory" + (last?.message?.let { ": $it" } ?: ""))
    }

    fun parse(text: String): List<Station> = runCatching { parseArr(text) }.getOrNull()?.objs().orEmpty()
        .filter { it.int("lastcheckok", 1) == 1 }
        .mapNotNull { o ->
            val url = o.str("url_resolved").ifBlank { o.str("url") }
            if (url.isBlank() || o.str("name").isBlank()) null
            else Station(o.str("stationuuid"), o.str("name").trim(), url, o.str("favicon"), o.str("tags"), o.str("country"), o.str("codec"), o.int("bitrate"))
        }
        .distinctBy { it.name.lowercase() + "|" + it.url }

    private const val LIST = "order=clickcount&reverse=true&hidebroken=true&limit=60"
    suspend fun popular() = parse(get("/json/stations/topclick/60"))
    suspend fun mostLiked() = parse(get("/json/stations/topvote/60"))
    suspend fun byTag(tag: String) = parse(get("/json/stations/bytagexact/${urlEnc(tag)}?$LIST"))
    suspend fun search(q: String) = parse(get("/json/stations/search?name=${urlEnc(q)}&$LIST"))
    suspend fun clicked(id: String) { runCatching { get("/json/url/${urlEnc(id)}") } }

    fun isRadio(t: Track?) = t?.key?.startsWith("radio:") == true
}

/** Your stations: hearted and recently played (each sign-in its own). */
object RadioMine {
    var version by mutableIntStateOf(0)
        private set

    private fun key(app: AppState, name: String) = name + "_" + (app.active?.id ?: "local")
    private val ser = ListSerializer(RadioBrowser.Station.serializer())

    private fun read(app: AppState, name: String): List<RadioBrowser.Station> =
        runCatching { json.decodeFromString(ser, app.platform.settings.getString(key(app, name), "[]")) }.getOrDefault(emptyList())

    private fun write(app: AppState, name: String, list: List<RadioBrowser.Station>) {
        app.platform.settings.putString(key(app, name), json.encodeToString(ser, list))
        version++
    }

    fun favorites(app: AppState) = read(app, "radio_favorites")
    fun recent(app: AppState) = read(app, "radio_recent")
    fun isFavorite(app: AppState, id: String) = favorites(app).any { it.id == id }

    fun toggleFavorite(app: AppState, s: RadioBrowser.Station) {
        val f = favorites(app)
        write(app, "radio_favorites", if (f.any { it.id == s.id }) f.filter { it.id != s.id } else listOf(s) + f)
    }

    fun play(app: AppState, s: RadioBrowser.Station) {
        app.player.play(listOf(s.track()))
        write(app, "radio_recent", (listOf(s) + recent(app).filter { it.id != s.id }).take(20))
        app.scope.launch { RadioBrowser.clicked(s.id) }
    }
}

/**
 * Smart playlists: playlists made from rules ("genre contains dubstep", "plays less than 3", "added in the last 30
 * days"…), matching all or any, sorted and limited. They update themselves. Each sign-in its own.
 */
object SmartPlaylists {
    enum class Kind { TEXT, NUMBER, DAYS, BOOL }

    enum class Field(val label: String, val kind: Kind) {
        TITLE("Title", Kind.TEXT), ARTIST("Artist", Kind.TEXT), ALBUM("Album", Kind.TEXT), GENRE("Genre", Kind.TEXT),
        YEAR("Year", Kind.NUMBER), LENGTH("Length (minutes)", Kind.NUMBER), PLAYS("Plays", Kind.NUMBER),
        ADDED("Added", Kind.DAYS), PLAYED("Last played", Kind.DAYS), FAVORITE("Hearted", Kind.BOOL), FORMAT("Format", Kind.TEXT),
    }

    enum class Op(val label: String, val kind: Kind, val values: Int) {
        CONTAINS("contains", Kind.TEXT, 1), NOT_CONTAINS("doesn't contain", Kind.TEXT, 1), IS("is", Kind.TEXT, 1),
        IS_NOT("is not", Kind.TEXT, 1), STARTS("starts with", Kind.TEXT, 1),
        EQ("is", Kind.NUMBER, 1), NE("isn't", Kind.NUMBER, 1), GT("more than", Kind.NUMBER, 1), LT("less than", Kind.NUMBER, 1),
        BETWEEN("between", Kind.NUMBER, 2),
        WITHIN("in the last (days)", Kind.DAYS, 1), NOT_WITHIN("not in the last (days)", Kind.DAYS, 1), NEVER("never", Kind.DAYS, 0),
        YES("yes", Kind.BOOL, 0), NO("no", Kind.BOOL, 0);

        companion object { fun forKind(k: Kind) = entries.filter { it.kind == k } }
    }

    @Serializable
    data class Rule(val field: Field, val op: Op, val a: String = "", val b: String = "") {
        val text: String get() = listOf(this.field.label, op.label, if (op.values >= 1) a else "", if (op.values == 2) "and $b" else "")
            .filter { it.isNotBlank() }.joinToString(" ")
    }

    enum class Sort(val label: String) {
        RANDOM("Shuffled (new order each day)"), MOST_PLAYED("Most played"), LEAST_PLAYED("Least played"), NEWEST("Recently added"),
        RECENT("Recently played"), FORGOTTEN("Longest since played"), TITLE("Title A–Z"), ARTIST("Artist A–Z"),
        YEAR_NEW("Newest first"), YEAR_OLD("Oldest first"),
    }

    @Serializable
    data class Smart(
        val id: String,
        val name: String,
        val matchAll: Boolean = true,
        val rules: List<Rule> = emptyList(),
        val sort: Sort = Sort.RANDOM,
        val maxSongs: Int = 0,
        val maxMinutes: Int = 0,
    )

    class Facts(val plays: Map<String, Int>, val lastPlayed: Map<String, Long>, val favorite: (Track) -> Boolean, val nowSec: Long, val day: Int)

    private fun num(s: String) = s.trim().replace(',', '.').toDoubleOrNull()

    fun matches(r: Rule, t: Track, f: Facts): Boolean = when (r.field.kind) {
        Kind.TEXT -> {
            val vals = when (r.field) {
                Field.TITLE -> listOf(t.title)
                Field.ARTIST -> listOf(t.artist, t.albumArtist)
                Field.ALBUM -> listOf(t.album)
                Field.GENRE -> t.genreList
                else -> listOf(t.container)
            }.map { it.trim().lowercase() }.filter { it.isNotEmpty() }
            val want = r.a.trim().lowercase()
            if (want.isEmpty()) true else when (r.op) {
                Op.CONTAINS -> vals.any { it.contains(want) }
                Op.NOT_CONTAINS -> vals.none { it.contains(want) }
                Op.IS -> vals.any { it == want }
                Op.IS_NOT -> vals.none { it == want }
                else -> vals.any { it.startsWith(want) }
            }
        }
        Kind.NUMBER -> {
            val v: Double? = when (r.field) {
                Field.YEAR -> t.year.toDouble().takeIf { it > 0 }
                Field.LENGTH -> t.durationMs / 60_000.0
                else -> (f.plays[t.key] ?: 0).toDouble()
            }
            val a = num(r.a)
            if (v == null) false else if (a == null) true else when (r.op) {
                Op.EQ -> kotlin.math.abs(v - a) < (if (r.field == Field.LENGTH) 0.5 else 1e-6)
                Op.NE -> kotlin.math.abs(v - a) >= (if (r.field == Field.LENGTH) 0.5 else 1e-6)
                Op.GT -> v > a
                Op.LT -> v < a
                else -> { val b = num(r.b); if (b == null) v >= a else v >= minOf(a, b) && v <= maxOf(a, b) }
            }
        }
        Kind.DAYS -> {
            val at = if (r.field == Field.ADDED) t.addedAt.takeIf { it > 0 } else f.lastPlayed[t.key]
            if (r.op == Op.NEVER) at == null else {
                val days = num(r.a)
                if (days == null) true else {
                    val recent = at != null && f.nowSec - at <= days * 86_400
                    if (r.op == Op.WITHIN) recent else !recent
                }
            }
        }
        Kind.BOOL -> if (r.op == Op.YES) f.favorite(t) else !f.favorite(t)
    }

    fun evaluate(s: Smart, tracks: List<Track>, f: Facts): List<Track> {
        val hit = if (s.rules.isEmpty()) tracks else tracks.filter { t -> if (s.matchAll) s.rules.all { matches(it, t, f) } else s.rules.any { matches(it, t, f) } }
        val sorted = when (s.sort) {
            Sort.RANDOM -> hit.shuffled(Random(f.day * 31L + s.id.hashCode()))
            Sort.MOST_PLAYED -> hit.sortedByDescending { f.plays[it.key] ?: 0 }
            Sort.LEAST_PLAYED -> hit.sortedBy { f.plays[it.key] ?: 0 }
            Sort.NEWEST -> hit.sortedByDescending { it.addedAt }
            Sort.RECENT -> hit.sortedByDescending { f.lastPlayed[it.key] ?: 0L }
            Sort.FORGOTTEN -> hit.sortedBy { f.lastPlayed[it.key] ?: 0L }
            Sort.TITLE -> hit.sortedBy { it.title.lowercase() }
            Sort.ARTIST -> hit.sortedWith(compareBy({ it.artistOrAlbumArtist.lowercase() }, { it.album.lowercase() }, { it.discNo }, { it.trackNo }))
            Sort.YEAR_NEW -> hit.sortedByDescending { it.year }
            Sort.YEAR_OLD -> hit.sortedBy { if (it.year > 0) it.year else Int.MAX_VALUE }
        }
        var out = if (s.maxSongs > 0) sorted.take(s.maxSongs) else sorted
        if (s.maxMinutes > 0) {
            var ms = 0L
            out = out.takeWhile { t -> val fits = ms < s.maxMinutes * 60_000L; ms += t.durationMs; fits }
        }
        return out
    }

    fun summary(s: Smart) = if (s.rules.isEmpty()) "Every song" else s.rules.joinToString(if (s.matchAll) " • " else " or ") { it.text }

    var version by mutableIntStateOf(0)
        private set
    private val ser = ListSerializer(Smart.serializer())
    private fun key(app: AppState) = "smart_playlists_" + (app.active?.id ?: "local")

    fun all(app: AppState): List<Smart> = runCatching { json.decodeFromString(ser, app.platform.settings.getString(key(app), "[]")) }.getOrDefault(emptyList())
    fun get(app: AppState, id: String) = all(app).firstOrNull { it.id == id }

    fun save(app: AppState, s: Smart) {
        val list = all(app)
        val out = if (list.any { it.id == s.id }) list.map { if (it.id == s.id) s else it } else list + s
        app.platform.settings.putString(key(app), json.encodeToString(ser, out))
        version++
    }

    fun delete(app: AppState, id: String) {
        app.platform.settings.putString(key(app), json.encodeToString(ser, all(app).filter { it.id != id }))
        version++
    }

    fun newId() = "sp" + (1..10).map { "abcdefghijklmnopqrstuvwxyz0123456789".random() }.joinToString("")

    fun facts(app: AppState): Facts {
        val plays = HashMap<String, Int>()
        val last = HashMap<String, Long>()
        for (p in PlayHistory.all(app)) {
            plays[p.key] = (plays[p.key] ?: 0) + 1
            if ((last[p.key] ?: 0L) < p.at) last[p.key] = p.at
        }
        val now = nowSec()
        return Facts(plays, last, { app.isFavorite(it) }, now, (now / 86_400).toInt())
    }

    val starters = listOf(
        Smart("", "Hearted, hardly played", rules = listOf(Rule(Field.FAVORITE, Op.YES), Rule(Field.PLAYS, Op.LT, "3"))),
        Smart("", "Forgotten gems", rules = listOf(Rule(Field.PLAYS, Op.GT, "4"), Rule(Field.PLAYED, Op.NOT_WITHIN, "90")), sort = Sort.FORGOTTEN, maxSongs = 50),
        Smart("", "New this month", rules = listOf(Rule(Field.ADDED, Op.WITHIN, "30")), sort = Sort.NEWEST),
        Smart("", "Never played", rules = listOf(Rule(Field.PLAYED, Op.NEVER)), maxSongs = 100),
    )
}
