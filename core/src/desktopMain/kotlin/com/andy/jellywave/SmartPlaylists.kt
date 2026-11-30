package com.andy.jellywave

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import kotlin.random.Random

// The same file is in the Android app (app/.../SmartPlaylists.kt) and the desktop app (core/src/desktopMain/.../SmartPlaylists.kt).

/**
 * Smart playlists: playlists made from rules instead of picked songs ("genre contains dubstep", "plays less than
 * 3", "added in the last 30 days"…), matching all or any of them, sorted and limited as you like. They update
 * themselves as your library and listening change. Each person's own (kept per account).
 */
object SmartPlaylists {
    enum class Kind { TEXT, NUMBER, DAYS, BOOL }

    enum class Field(val label: String, val kind: Kind) {
        TITLE("Title", Kind.TEXT),
        ARTIST("Artist", Kind.TEXT),
        ALBUM("Album", Kind.TEXT),
        GENRE("Genre", Kind.TEXT),
        YEAR("Year", Kind.NUMBER),
        LENGTH("Length (minutes)", Kind.NUMBER),
        PLAYS("Plays", Kind.NUMBER),
        ADDED("Added", Kind.DAYS),
        PLAYED("Last played", Kind.DAYS),
        FAVORITE("Hearted", Kind.BOOL),
        DISLIKED("Thumbs down", Kind.BOOL),
        DOWNLOADED("On this device", Kind.BOOL),
        TEMPO("Tempo (BPM)", Kind.NUMBER),
        ENERGY("Energy (0–100)", Kind.NUMBER),
        FORMAT("Format", Kind.TEXT),
    }

    enum class Op(val label: String, val kind: Kind, val values: Int) {
        CONTAINS("contains", Kind.TEXT, 1),
        NOT_CONTAINS("doesn't contain", Kind.TEXT, 1),
        IS("is", Kind.TEXT, 1),
        IS_NOT("is not", Kind.TEXT, 1),
        STARTS("starts with", Kind.TEXT, 1),
        EQ("is", Kind.NUMBER, 1),
        NE("isn't", Kind.NUMBER, 1),
        GT("more than", Kind.NUMBER, 1),
        LT("less than", Kind.NUMBER, 1),
        BETWEEN("between", Kind.NUMBER, 2),
        WITHIN("in the last (days)", Kind.DAYS, 1),
        NOT_WITHIN("not in the last (days)", Kind.DAYS, 1),
        NEVER("never", Kind.DAYS, 0),
        YES("yes", Kind.BOOL, 0),
        NO("no", Kind.BOOL, 0);

        companion object {
            fun forKind(k: Kind) = entries.filter { it.kind == k }
        }
    }

    data class Rule(val field: Field, val op: Op, val a: String = "", val b: String = "") {
        val text: String get() = listOf(this.field.label, op.label, if (op.values >= 1) a else "", if (op.values == 2) "and $b" else "")
            .filter { it.isNotBlank() }.joinToString(" ")
    }

    enum class Sort(val label: String) {
        RANDOM("Shuffled (new order each day)"),
        MOST_PLAYED("Most played"),
        LEAST_PLAYED("Least played"),
        NEWEST("Recently added"),
        RECENT("Recently played"),
        FORGOTTEN("Longest since played"),
        TITLE("Title A–Z"),
        ARTIST("Artist A–Z"),
        YEAR_NEW("Newest first"),
        YEAR_OLD("Oldest first"),
        TEMPO("Tempo, slow to fast"),
        ENERGY("Energy, calm to loud"),
    }

    data class Smart(
        val id: String,
        val name: String,
        val matchAll: Boolean = true,
        val rules: List<Rule> = emptyList(),
        val sort: Sort = Sort.RANDOM,
        /** 0: no limit. */
        val maxSongs: Int = 0,
        /** 0: no limit. */
        val maxMinutes: Int = 0,
    ) {
        fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).put("all", matchAll).put("sort", sort.name)
            .put("songs", maxSongs).put("minutes", maxMinutes)
            .put("rules", JSONArray().apply { rules.forEach { put(JSONObject().put("f", it.field.name).put("o", it.op.name).put("a", it.a).put("b", it.b)) } })

        companion object {
            fun fromJson(o: JSONObject): Smart {
                val rs = o.optJSONArray("rules") ?: JSONArray()
                return Smart(
                    id = o.str("id"), name = o.str("name"), matchAll = o.optBoolean("all", true),
                    rules = (0 until rs.length()).mapNotNull { i ->
                        val r = rs.getJSONObject(i)
                        val f = Field.entries.firstOrNull { it.name == r.str("f") } ?: return@mapNotNull null
                        val op = Op.entries.firstOrNull { it.name == r.str("o") && it.kind == f.kind } ?: Op.forKind(f.kind).first()
                        Rule(f, op, r.str("a"), r.str("b"))
                    },
                    sort = Sort.entries.firstOrNull { it.name == o.str("sort") } ?: Sort.RANDOM,
                    maxSongs = o.optInt("songs"), maxMinutes = o.optInt("minutes"),
                )
            }
        }
    }

    /** What the rules look at, beyond the songs themselves. */
    class Facts(
        val plays: Map<String, Int>,
        /** When each song was last played (seconds since 1970). */
        val lastPlayed: Map<String, Long>,
        val favorite: (Track) -> Boolean,
        val disliked: (Track) -> Boolean,
        val bpm: (Track) -> Double?,
        /** 0–1. */
        val energy: (Track) -> Float?,
        val onDevice: (Track) -> Boolean,
        val nowSec: Long,
        val day: Int,
    )

    private fun num(s: String) = s.trim().replace(',', '.').toDoubleOrNull()

    /** Whether [t] passes rule [r]. Plain code, so it's unit tested. */
    fun matches(r: Rule, t: Track, f: Facts): Boolean {
        return when (r.field.kind) {
            Kind.TEXT -> {
                val vals = when (r.field) {
                    Field.TITLE -> listOf(t.title)
                    Field.ARTIST -> listOf(t.artist, t.albumArtist)
                    Field.ALBUM -> listOf(t.album)
                    Field.GENRE -> t.genres.ifEmpty { t.genre }.split('|')
                    else -> listOf(t.container)
                }.map { it.trim().lowercase() }.filter { it.isNotEmpty() }
                val want = r.a.trim().lowercase()
                if (want.isEmpty()) return true
                when (r.op) {
                    Op.CONTAINS -> vals.any { it.contains(want) }
                    Op.NOT_CONTAINS -> vals.none { it.contains(want) }
                    Op.IS -> vals.any { it == want }
                    Op.IS_NOT -> vals.none { it == want }
                    else -> vals.any { it.startsWith(want) }
                }
            }
            Kind.NUMBER -> {
                val v: Double = when (r.field) {
                    Field.YEAR -> t.year.toDouble().takeIf { it > 0 } ?: return false
                    Field.LENGTH -> t.durationMs / 60_000.0
                    Field.PLAYS -> (f.plays[t.key] ?: 0).toDouble()
                    Field.TEMPO -> f.bpm(t) ?: return false
                    else -> (f.energy(t) ?: return false) * 100.0
                }
                val a = num(r.a) ?: return true
                when (r.op) {
                    Op.EQ -> if (r.field == Field.LENGTH) kotlin.math.abs(v - a) < 0.5 else kotlin.math.abs(v - a) < 1e-6
                    Op.NE -> kotlin.math.abs(v - a) >= (if (r.field == Field.LENGTH) 0.5 else 1e-6)
                    Op.GT -> v > a
                    Op.LT -> v < a
                    else -> { val b = num(r.b) ?: return v >= a; v >= minOf(a, b) && v <= maxOf(a, b) }
                }
            }
            Kind.DAYS -> {
                val at = if (r.field == Field.ADDED) t.addedAt.takeIf { it > 0 } else f.lastPlayed[t.key]
                when (r.op) {
                    Op.NEVER -> at == null
                    else -> {
                        val days = num(r.a) ?: return true
                        val recent = at != null && f.nowSec - at <= days * 86_400
                        if (r.op == Op.WITHIN) recent else !recent
                    }
                }
            }
            Kind.BOOL -> {
                val v = when (r.field) {
                    Field.FAVORITE -> f.favorite(t)
                    Field.DISLIKED -> f.disliked(t)
                    else -> f.onDevice(t)
                }
                if (r.op == Op.YES) v else !v
            }
        }
    }

    /** The songs of [s] from [tracks], sorted and limited. */
    fun evaluate(s: Smart, tracks: List<Track>, f: Facts): List<Track> {
        val hit = if (s.rules.isEmpty()) tracks
        else tracks.filter { t -> if (s.matchAll) s.rules.all { matches(it, t, f) } else s.rules.any { matches(it, t, f) } }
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
            Sort.TEMPO -> hit.sortedBy { f.bpm(it) ?: Double.MAX_VALUE }
            Sort.ENERGY -> hit.sortedBy { f.energy(it) ?: Float.MAX_VALUE }
        }
        var out = if (s.maxSongs > 0) sorted.take(s.maxSongs) else sorted
        if (s.maxMinutes > 0) {
            var ms = 0L
            out = out.takeWhile { t -> val fits = ms < s.maxMinutes * 60_000L; ms += t.durationMs; fits }
        }
        return out
    }

    fun summary(s: Smart): String = if (s.rules.isEmpty()) "Every song"
    else s.rules.joinToString(if (s.matchAll) " • " else " or ") { it.text }

    // ---------- yours (each person their own) ----------

    /** Goes up when they change, so screens show the change. */
    var version by mutableIntStateOf(0)
        private set

    private fun key() = Servers.pk("smart_playlists")

    fun all(): List<Smart> = runCatching {
        val a = JSONArray(Settings.prefs.getString(key(), "[]"))
        (0 until a.length()).map { Smart.fromJson(a.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    fun get(id: String): Smart? = all().firstOrNull { it.id == id }

    fun save(s: Smart) {
        val list = all()
        val out = if (list.any { it.id == s.id }) list.map { if (it.id == s.id) s else it } else list + s
        Settings.prefs.edit().putString(key(), JSONArray().apply { out.forEach { put(it.toJson()) } }.toString()).apply()
        version++
    }

    fun delete(id: String) {
        Settings.prefs.edit().putString(key(), JSONArray().apply { all().filter { it.id != id }.forEach { put(it.toJson()) } }.toString()).apply()
        version++
    }

    fun newId(): String = "sp" + java.util.UUID.randomUUID().toString().replace("-", "").take(10)

    /** What the rules look at, from this person's library and listening. Off the main thread (reads the play log). */
    fun facts(): Facts {
        val last = HashMap<String, Long>()
        runCatching { for (p in PlayLog.all()) if ((last[p.key] ?: 0L) < p.at) last[p.key] = p.at }
        return Facts(
            plays = Library.playCounts,
            lastPlayed = last,
            favorite = { Library.isFavorite(it) },
            disliked = { YourTaste.isDisliked(it) },
            bpm = { t -> Analysis.get(t.key)?.let { a -> if (a.period > 0) 60_000.0 / a.period else a.bpm.toDouble().takeIf { it > 0 } } },
            energy = { t -> Analysis.get(t.key)?.energy?.takeIf { it >= 0f } },
            onDevice = { it.source == Source.LOCAL || Downloads.done.contains(it.id) },
            nowSec = System.currentTimeMillis() / 1000,
            day = (System.currentTimeMillis() / 86_400_000L).toInt(),
        )
    }

    /** Ready-made ones to start from. */
    val starters: List<Smart> = listOf(
        Smart("", "Hearted, hardly played", rules = listOf(Rule(Field.FAVORITE, Op.YES), Rule(Field.PLAYS, Op.LT, "3"))),
        Smart("", "Forgotten gems", rules = listOf(Rule(Field.PLAYS, Op.GT, "4"), Rule(Field.PLAYED, Op.NOT_WITHIN, "90")), sort = Sort.FORGOTTEN, maxSongs = 50),
        Smart("", "Workout", rules = listOf(Rule(Field.TEMPO, Op.BETWEEN, "120", "180"), Rule(Field.ENERGY, Op.GT, "65")), maxMinutes = 60),
        Smart("", "New this month", rules = listOf(Rule(Field.ADDED, Op.WITHIN, "30")), sort = Sort.NEWEST),
        Smart("", "Never played", rules = listOf(Rule(Field.PLAYED, Op.NEVER), Rule(Field.PLAYS, Op.LT, "1")), maxSongs = 100),
    )
}
