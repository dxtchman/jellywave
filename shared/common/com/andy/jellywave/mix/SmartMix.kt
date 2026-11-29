package com.andy.jellywave.mix

import kotlin.math.abs
import kotlin.math.ln
import kotlin.random.Random

/*
 * Daylist and "playlist from a sentence", in plain Kotlin with nothing platform-specific, so the Android app and
 * the desktop/iPhone apps (core/) build the same playlists from the same code. Each app turns its songs into
 * [MixSong]s and gets song keys back.
 */

/** What the playlist makers need to know about a song. */
data class MixSong(
    val key: String,
    val title: String,
    val artist: String,
    val albumArtist: String,
    val album: String,
    val genres: List<String>,
    val year: Int = 0,
    val durationMs: Long = 0,
    /** When it was added to the library, in seconds since 1970 (0 if unknown). */
    val addedAt: Long = 0,
    /** Measured tempo, or 0 if not measured. */
    val bpm: Int = 0,
    /** Measured energy 0..1, or -1 if not measured. */
    val energy: Float = -1f,
    val plays: Int = 0,
    val favorite: Boolean = false,
    /** When it was last played, in seconds since 1970 (0 if never). */
    val lastPlayedAt: Long = 0,
) {
    val mainArtist: String get() = albumArtist.ifBlank { artist }
    val genreText: String get() = genres.joinToString("|") { norm(it) }
}

/** One play from the listening history. [at] is in seconds since 1970. */
data class MixPlay(val key: String, val at: Long)

/**
 * Lowercase, with punctuation as spaces and single spaces: letters, digits, "&" and "'" stay. A plain loop
 * rather than a regex, because Kotlin/Native (iPhone) doesn't accept Unicode classes like \p{L}.
 */
fun norm(s: String): String {
    val sb = StringBuilder(s.length)
    var space = true
    for (ch in s.lowercase()) {
        val c = if (ch == '’') '\'' else ch
        if (c.isLetterOrDigit() || c == '&' || c == '\'') {
            sb.append(c)
            space = false
        } else if (!space) {
            sb.append(' ')
            space = true
        }
    }
    return sb.toString().trimEnd()
}

private fun containsWords(text: String, phrase: String): Boolean {
    if (phrase.isEmpty()) return false
    var i = text.indexOf(phrase)
    while (i >= 0) {
        val before = i == 0 || text[i - 1] == ' '
        val end = i + phrase.length
        val after = end == text.length || text[end] == ' '
        if (before && after) return true
        i = text.indexOf(phrase, i + 1)
    }
    return false
}

/**
 * Keeps any one artist from taking over: at most [perArtist] songs each ([caps] can allow some artists more).
 * If that leaves fewer than [limit] songs (a small library), the rest are filled in, in order.
 */
fun spreadArtists(list: List<MixSong>, perArtist: Int, limit: Int, caps: Map<String, Int> = emptyMap()): List<MixSong> {
    val seen = HashMap<String, Int>()
    val out = ArrayList<MixSong>()
    val skipped = ArrayList<MixSong>()
    for (s in list) {
        if (out.size >= limit) break
        val a = norm(s.mainArtist)
        val n = seen[a] ?: 0
        if (n >= (caps[a] ?: perArtist)) { skipped += s; continue }
        seen[a] = n + 1
        out += s
    }
    for (s in skipped) {
        if (out.size >= limit) break
        out += s
    }
    return out
}

/** Moods: genre words, plus what the measurements say for songs with no genre tag. */
object Moods {
    class Mood(val id: String, val label: String, val words: List<String>, val energy: ClosedFloatingPointRange<Float>? = null, val bpm: IntRange? = null)

    val all = listOf(
        Mood("chill", "chill", listOf("chill", "lo fi", "lofi", "ambient", "downtempo", "trip hop", "acoustic", "jazz", "bossa", "chillhop", "chillwave", "soul"), 0f..0.38f),
        Mood("hype", "high-energy", listOf("dubstep", "riddim", "drum and bass", "drum & bass", "dnb", "hardstyle", "trap", "bass music", "metal", "hardcore", "punk", "neurofunk", "jungle"), 0.72f..1f),
        Mood("party", "party", listOf("house", "dance", "edm", "electro", "disco", "techno", "club", "future bass", "reggaeton", "trance", "electronic"), 0.55f..1f, 114..136),
        Mood("focus", "focus", listOf("classical", "instrumental", "ambient", "soundtrack", "score", "piano", "post rock", "minimal", "lo fi", "lofi", "new age"), 0f..0.32f),
        Mood("night", "late-night", listOf("r&b", "rnb", "synthwave", "darkwave", "deep house", "neo soul", "phonk", "vaporwave", "lo fi"), 0.3f..0.55f, 60..112),
        Mood("feelgood", "feel-good", listOf("funk", "pop", "reggae", "motown", "ska", "country", "afrobeat", "k pop", "kpop", "disco", "soul"), 0.5f..0.75f, 95..128),
        Mood("sad", "sad", listOf("sad", "emo", "blues", "singer songwriter", "slowcore", "indie folk", "ballad", "acoustic"), 0f..0.4f),
        Mood("romantic", "romantic", listOf("r&b", "rnb", "soul", "neo soul", "ballad", "love"), 0.2f..0.55f),
        Mood("workout", "workout", emptyList(), 0.66f..1f, 120..180),
        Mood("sleep", "sleepy", listOf("ambient", "new age", "classical", "piano", "drone"), 0f..0.22f),
        Mood("rock", "rock", listOf("rock", "alternative", "grunge", "indie rock", "metalcore", "pop punk")),
        Mood("rap", "hip hop", listOf("hip hop", "rap", "drill", "grime", "trap")),
    ).associateBy { it.id }

    /** How well a song fits a mood: 2 by its genre, 1.8 by its measured energy and tempo, 0 not at all. */
    fun fit(s: MixSong, m: Mood): Double {
        val g = s.genreText
        if (g.isNotEmpty() && m.words.any { containsWords(g.replace('|', ' '), it) || g.split('|').any { t -> t == it } }) return 2.0
        if (s.energy < 0) return 0.0
        val e = m.energy ?: return 0.0
        val okE = s.energy in e
        val okB = m.bpm == null || s.bpm == 0 || s.bpm in m.bpm
        return if (okE && okB) 1.8 else 0.0
    }
}

// ---------------------------------------------------------------- Daylist

/**
 * A playlist that changes through the day, like Spotify's daylist: what you tend to play at this time of day
 * (from your history), nudged toward the feel of the hour (gentle mornings, livelier afternoons, quiet nights),
 * with a name to match, like "mellow indie tuesday morning". It changes when the part of the day changes.
 */
object Daylist {
    enum class Part(val label: String, val from: Int, val to: Int, val energy: Float, val words: List<String>) {
        LATE_NIGHT("late night", 0, 5, 0.3f, listOf("ambient", "lo fi", "lofi", "chill", "jazz", "downtempo", "synthwave")),
        EARLY_MORNING("early morning", 5, 8, 0.32f, listOf("acoustic", "folk", "classical", "ambient", "piano", "jazz", "indie folk")),
        MORNING("morning", 8, 12, 0.5f, listOf("indie", "pop", "soul", "acoustic", "funk", "jazz", "folk")),
        AFTERNOON("afternoon", 12, 17, 0.62f, listOf("pop", "rock", "indie", "hip hop", "dance", "funk", "alternative")),
        EVENING("evening", 17, 21, 0.58f, listOf("r&b", "house", "hip hop", "pop", "electronic", "soul", "rock")),
        NIGHT("night", 21, 24, 0.45f, listOf("deep house", "synthwave", "r&b", "lo fi", "electronic", "trip hop", "chill"));

        companion object {
            fun of(hour: Int): Part = entries.first { hour in it.from until it.to }
        }
    }

    data class Result(val title: String, val subtitle: String, val keys: List<String>, val part: Part)

    private val days = listOf("monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday")

    private fun mood(e: Float) = when {
        e < 0.3f -> "calm"
        e < 0.45f -> "mellow"
        e < 0.58f -> "easygoing"
        e < 0.72f -> "upbeat"
        else -> "high-energy"
    }

    /**
     * [dayOfWeek] 1 = Monday .. 7 = Sunday, [hour] 0..23 (local time), [utcOffsetSec] the local time zone (to put
     * past plays at the right hour), [daySeed] different every day (e.g. year * 1000 + day of year).
     */
    fun build(songs: List<MixSong>, history: List<MixPlay>, dayOfWeek: Int, hour: Int, utcOffsetSec: Int, daySeed: Int, size: Int = 50): Result? {
        if (songs.size < 3) return null
        val part = Part.of(hour)
        val byKey = songs.associateBy { it.key }
        // What you've played at this time of day before.
        val genreW = HashMap<String, Double>()
        val artistW = HashMap<String, Double>()
        var eSum = 0.0
        var eN = 0
        val songW = HashMap<String, Double>()
        for (p in history) {
            val h = (((p.at + utcOffsetSec) % 86400 + 86400) % 86400 / 3600).toInt()
            if (h !in part.from until part.to) continue
            val s = byKey[p.key] ?: continue
            songW[s.key] = (songW[s.key] ?: 0.0) + 1
            artistW[norm(s.mainArtist)] = (artistW[norm(s.mainArtist)] ?: 0.0) + 1
            s.genres.forEach { g -> val n = norm(g); if (n.isNotEmpty()) genreW[n] = (genreW[n] ?: 0.0) + 1 }
            if (s.energy >= 0) { eSum += s.energy; eN++ }
        }
        val weekendNight = (dayOfWeek == 5 || dayOfWeek == 6) && (part == Part.EVENING || part == Part.NIGHT)
        var target = part.energy + (if (weekendNight) 0.12f else 0f) + (if (dayOfWeek == 7 && part.from < 17) -0.08f else 0f)
        if (eN >= 5) target = (target + (eSum / eN).toFloat()) / 2
        val gTotal = genreW.values.sum().coerceAtLeast(1.0)
        val aTotal = artistW.values.sum().coerceAtLeast(1.0)
        val r = Random(daySeed * 31 + part.ordinal)

        val scored = songs.map { s ->
            var score = r.nextDouble() * 1.2
            val g = s.genres.map { norm(it) }
            score += g.sumOf { (genreW[it] ?: 0.0) / gTotal } * 6
            score += (artistW[norm(s.mainArtist)] ?: 0.0) / aTotal * 4
            if (g.any { tag -> part.words.any { w -> tag == w || containsWords(tag, w) } }) score += 1.5
            if (s.energy >= 0) score += 2.0 - abs(s.energy - target) * 6
            if (s.favorite) score += 0.8
            if (s.plays > 0) score += 0.4
            score += (songW[s.key] ?: 0.0).coerceAtMost(3.0) * 0.5
            s to score
        }.sortedByDescending { it.second }
        // The artists you play most at this hour may have a few more songs than the usual three.
        val caps = artistW.entries.sortedByDescending { it.value }.take(3).associate { it.key to 6 }
        val list = spreadArtists(scored.map { it.first }, 3, size, caps)
        if (list.size < 3) return null

        val topGenre = list.flatMap { it.genres.map { g -> norm(g) } }.filter { it.isNotEmpty() }
            .groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
        val measured = list.filter { it.energy >= 0 }
        val feel = mood(if (measured.size >= 5) measured.map { it.energy }.average().toFloat() else target)
        val day = days[(dayOfWeek - 1).coerceIn(0, 6)]
        val title = listOfNotNull(feel, topGenre, day, part.label).joinToString(" ")
        val next = if (part.to == 24) 0 else part.to
        val subtitle = "Changes through the day • next at ${next.toString().padStart(2, '0')}:00"
        return Result(title, subtitle, list.map { it.key }, part)
    }
}

// ---------------------------------------------------------------- Playlist from a sentence

/**
 * Makes a playlist from a sentence like "chill 90s hip hop for studying", "an hour of upbeat songs like Daft
 * Punk, no metal" or "sad songs I haven't heard in a while". It runs on the device (no AI service, nothing sent
 * anywhere): it picks out moods, genres from your library, artists, decades and years, tempo, length, favorites
 * and history, and things to leave out; any other words are looked for in titles, albums and genres.
 */
object PromptMix {
    data class Query(
        val text: String,
        val moods: List<String> = emptyList(),
        val genres: List<String> = emptyList(),
        val likeArtists: List<String> = emptyList(),
        val onlyArtists: List<String> = emptyList(),
        val years: IntRange? = null,
        val bpm: IntRange? = null,
        val exclude: List<String> = emptyList(),
        val favorites: Boolean = false,
        val unplayed: Boolean = false,
        val forgotten: Boolean = false,
        val mostPlayed: Boolean = false,
        val recentlyAdded: Boolean = false,
        val songs: Int? = null,
        val minutes: Int? = null,
        val keywords: List<String> = emptyList(),
        /** Set after [make] found nothing that really fits and picked the closest songs. */
        val closest: Boolean = false,
    ) {
        /** What was understood, for showing under the playlist ("chill • 1990s • hip hop • about 60 min"). */
        val summary: String
            get() = buildList {
                if (closest) add("nothing fit exactly, so these are the closest")
                moods.forEach { add(Moods.all[it]?.label ?: it) }
                genres.forEach { add(it) }
                if (likeArtists.isNotEmpty()) add("like " + likeArtists.joinToString(", "))
                if (onlyArtists.isNotEmpty()) add("by " + onlyArtists.joinToString(", "))
                years?.let { add(if (it.last - it.first == 9 && it.first % 10 == 0) "${it.first}s" else if (it.first == it.last) "${it.first}" else "${it.first}–${it.last}") }
                bpm?.let { add(if (it.last >= 300) "fast" else if (it.first <= 0) "slow" else "${it.first}–${it.last} bpm") }
                if (favorites) add("your favorites")
                if (unplayed) add("never played")
                if (forgotten) add("not heard lately")
                if (mostPlayed) add("most played")
                if (recentlyAdded) add("recently added")
                exclude.forEach { add("no $it") }
                keywords.forEach { add("“$it”") }
                minutes?.let { add("about $it min") }
                songs?.let { add("$it songs") }
            }.joinToString(" • ")
    }

    private val moodWords: List<Pair<String, String>> = listOf(
        "late night" to "night", "night drive" to "night", "midnight" to "night", "after hours" to "night",
        "wind down" to "sleep", "bedtime" to "sleep", "sleep" to "sleep", "sleepy" to "sleep", "falling asleep" to "sleep",
        "chill" to "chill", "chilled" to "chill", "relax" to "chill", "relaxing" to "chill", "calm" to "chill", "mellow" to "chill",
        "laid back" to "chill", "lazy" to "chill", "cozy" to "chill", "easy" to "chill", "sunday morning" to "chill",
        "focus" to "focus", "study" to "focus", "studying" to "focus", "concentrate" to "focus", "reading" to "focus",
        "coding" to "focus", "working" to "focus", "deep work" to "focus",
        "hype" to "hype", "intense" to "hype", "heavy" to "hype", "aggressive" to "hype", "angry" to "hype", "rage" to "hype", "bangers" to "hype", "banger" to "hype",
        "party" to "party", "dance" to "party", "dancing" to "party", "club" to "party", "pregame" to "party",
        "workout" to "workout", "gym" to "workout", "run" to "workout", "running" to "workout", "training" to "workout", "cardio" to "workout", "lifting" to "workout",
        "happy" to "feelgood", "upbeat" to "feelgood", "feel good" to "feelgood", "good vibes" to "feelgood", "sunny" to "feelgood",
        "summer" to "feelgood", "cheerful" to "feelgood", "fun" to "feelgood", "road trip" to "feelgood",
        "sad" to "sad", "melancholy" to "sad", "melancholic" to "sad", "heartbreak" to "sad", "heartbroken" to "sad", "crying" to "sad", "breakup" to "sad", "emotional" to "sad",
        "romantic" to "romantic", "love songs" to "romantic", "date night" to "romantic",
    ).sortedByDescending { it.first.length }

    private val numberWords = mapOf("a" to 1, "an" to 1, "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "couple" to 2, "few" to 3)
    private val decadeWords = mapOf("fifties" to 1950, "sixties" to 1960, "seventies" to 1970, "eighties" to 1980, "nineties" to 1990, "noughties" to 2000)
    private val stop = setOf(
        "a", "an", "the", "and", "or", "of", "for", "to", "with", "in", "on", "at", "me", "my", "i", "some", "songs", "song", "music",
        "tracks", "track", "playlist", "mix", "make", "give", "play", "want", "that", "this", "is", "are", "be", "while", "from", "by",
        "like", "about", "around", "please", "just", "only", "stuff", "vibes", "vibe", "mood", "feel", "kind", "type", "sound", "sounds",
        "good", "best", "great", "nice", "really", "very", "more", "less", "something", "anything", "time", "when", "im", "i'm", "it",
        "minutes", "minute", "mins", "min", "hours", "hour", "hrs", "hr", "bpm", "s", "new", "old", "all", "every", "any", "your", "you",
    )

    /** Reads a sentence. [genres] and [artists] are the names in the library, so they can be recognized. */
    fun parse(text: String, genres: Collection<String>, artists: Collection<String>): Query {
        var t = " " + norm(text) + " "

        // Things to leave out: "no metal", "without drake", "except country", "not too fast" is ignored.
        val exclude = ArrayList<String>()
        // (The text is already normalized, so ".+?" only ever sees letters, digits, "&", "'" and spaces.)
        Regex(" (?:no|without|except|minus|not|but no|nothing) (.+?)(?= and | or | but | with | from | for |$)").findAll(t).forEach { m ->
            val w = m.groupValues[1].trim().removeSuffix(" songs").removeSuffix(" music").trim()
            if (w.isNotEmpty() && w !in setOf("too fast", "too slow", "too loud", "too", "repeats", "repeat")) exclude += w
        }
        t = t.replace(Regex(" (?:no|without|except|minus|not|but no|nothing) .+?(?= and | or | but | with | from | for |$)"), " ")

        // Length.
        var minutes: Int? = null
        var songs: Int? = null
        Regex(" (\\d+(?:\\.\\d+)?|an|a|one|two|three|four|five|couple|few)(?: of)? (hours?|hrs?|h) ").find(t)?.let { m ->
            val n = m.groupValues[1].toDoubleOrNull() ?: numberWords[m.groupValues[1]]?.toDouble() ?: 1.0
            minutes = (n * 60).toInt()
        }
        if (Regex(" half an hour ").containsMatchIn(t)) minutes = 30
        Regex(" (\\d+) (minutes?|mins?|m) ").find(t)?.let { minutes = it.groupValues[1].toInt() }
        Regex(" (\\d+) (songs?|tracks?) ").find(t)?.let { songs = it.groupValues[1].toInt().coerceIn(1, 500) }

        // Tempo.
        var bpm: IntRange? = null
        Regex(" (\\d{2,3}) ?(?:to|-|–)? ?(\\d{2,3})? ?bpm ").find(t)?.let { m ->
            val a = m.groupValues[1].toInt()
            val b = m.groupValues[2].toIntOrNull()
            bpm = if (b != null) minOf(a, b)..maxOf(a, b) else (a - 6)..(a + 6)
        }
        if (bpm == null && Regex(" (fast|faster|uptempo|up tempo) ").containsMatchIn(t)) bpm = 125..300
        if (bpm == null && Regex(" (slow|slower) ").containsMatchIn(t)) bpm = 0..95

        // Years and decades.
        var years: IntRange? = null
        Regex(" ((?:19|20)\\d\\d) ?(?:to|-|–|and|through) ?((?:19|20)\\d\\d) ").find(t)?.let { m ->
            years = minOf(m.groupValues[1].toInt(), m.groupValues[2].toInt())..maxOf(m.groupValues[1].toInt(), m.groupValues[2].toInt())
        }
        if (years == null) Regex(" ((?:19|20)?\\d)0 ?'?s ").find(t)?.let { m ->
            val d = m.groupValues[1]
            val start = when (d.length) {
                1 -> (if (d.toInt() <= 3) 2000 else 1900) + d.toInt() * 10
                else -> d.toInt() * 10
            }
            years = start..(start + 9)
        }
        if (years == null) decadeWords.entries.firstOrNull { t.contains(" ${it.key} ") }?.let { years = it.value..(it.value + 9) }
        if (years == null) Regex(" ((?:19|20)\\d\\d) ").find(t)?.let { m -> val y = m.groupValues[1].toInt(); years = y..y }
        if (years == null && Regex(" (oldies|old school|classics) ").containsMatchIn(t)) years = 1950..1989

        // History and favorites.
        val favorites = Regex(" (my )?(favorites|favourites|favorite songs|liked|hearted|loved) ").containsMatchIn(t)
        val forgotten = Regex(" (haven't (heard|played|listened)|havent (heard|played|listened)|forgot|forgotten|rediscover|in a while|long time|haven't heard in) ").containsMatchIn(t)
        val unplayed = !forgotten && Regex(" (never played|unplayed|never heard|new to me|not played|discover|unheard) ").containsMatchIn(t)
        val mostPlayed = Regex(" (most played|top songs|on repeat|my top|played the most) ").containsMatchIn(t)
        val recentlyAdded = Regex(" (recently added|newly added|just added|new additions|fresh|new in my library|new stuff|latest) ").containsMatchIn(t)

        // Artists: names from the library, longest first. Short names need a cue ("like ABBA", "by Muse").
        val like = ArrayList<String>()
        val only = ArrayList<String>()
        val byNorm = artists.filter { it.isNotBlank() }.associateBy { norm(it) }.filterKeys { it.length >= 2 }
        for ((n, name) in byNorm.entries.sortedByDescending { it.key.length }) {
            if (!containsWords(t, n)) continue
            val cueOnly = Regex(" (by|from|only|just|all) $n ").containsMatchIn(t)
            val cueLike = Regex(" (like|similar to|sounds like|in the style of|style of|vibes of|fans of|inspired by) $n ").containsMatchIn(t)
            if (n.length < 5 && !n.contains(' ') && !cueOnly && !cueLike) continue
            if (exclude.any { it == n }) continue
            if (cueOnly) only += name else like += name
            t = t.replace(" $n ", "  ")
        }

        // Moods, then genres from the library.
        val moods = ArrayList<String>()
        for ((w, id) in moodWords) {
            if (t.contains(" $w ")) {
                if (id !in moods) moods += id
                t = t.replace(" $w ", "  ")
            }
        }
        val found = ArrayList<String>()
        val genreNames = genres.map { norm(it) }.filter { it.length >= 2 }.distinct().sortedByDescending { it.length }
        for (g in genreNames) {
            if (t.contains(" $g ") || (g.endsWith("s") && t.contains(" ${g.dropLast(1)} ")) || t.contains(" ${g}s ")) {
                found += g
                t = t.replace(" $g ", "  ").replace(" ${g}s ", "  ")
            }
        }
        // Well-known genre words even if spelled differently in the library ("hip hop" vs "Hip-Hop/Rap").
        for (w in listOf("hip hop", "rap", "rock", "metal", "jazz", "pop", "house", "techno", "country", "classical", "punk", "folk", "blues", "soul", "funk", "reggae", "edm", "indie", "r&b", "rnb", "dubstep", "trance", "ambient", "lo fi", "lofi", "drum and bass", "dnb", "trap", "disco", "electronic", "k pop", "latin", "gospel", "christmas")) {
            if (t.contains(" $w ")) { found += w; t = t.replace(" $w ", "  ") }
        }

        val years2 = years
        val keywords = t.split(' ').map { it.trim('\'') }.filter { it.length >= 3 && it !in stop && it.toIntOrNull() == null && !(years2 != null && it.endsWith("s") && it.dropLast(1).toIntOrNull() != null) }
        return Query(
            text = text.trim(), moods = moods, genres = found.distinct(), likeArtists = like, onlyArtists = only, years = years, bpm = bpm,
            exclude = exclude, favorites = favorites, unplayed = unplayed, forgotten = forgotten, mostPlayed = mostPlayed,
            recentlyAdded = recentlyAdded, songs = songs, minutes = minutes, keywords = keywords.distinct(),
        )
    }

    /** The songs picked, and whether they really match (false: nothing did, so these are the closest). */
    data class Result(val keys: List<String>, val exact: Boolean)

    /** The playlist for [q] from [songs], as song keys. [nowSec] is the current time; [seed] varies each make. */
    fun build(q: Query, songs: List<MixSong>, nowSec: Long, seed: Int): List<String> = make(q, songs, nowSec, seed).keys

    fun make(q: Query, songs: List<MixSong>, nowSec: Long, seed: Int): Result {
        val r = Random(seed)
        val newest = if (q.recentlyAdded) songs.sortedByDescending { it.addedAt }.take(300).map { it.key }.toSet() else emptySet()
        val onlyN = q.onlyArtists.map { norm(it) }.toSet()
        val likeN = q.likeArtists.map { norm(it) }.toSet()
        val likeSongs = songs.filter { norm(it.mainArtist) in likeN || likeN.any { a -> containsWords(norm(it.artist), a) } }
        val likeGenres = likeSongs.flatMap { it.genres.map { g -> norm(g) } }.groupingBy { it }.eachCount()
        val likeEnergy = likeSongs.filter { it.energy >= 0 }.map { it.energy }.takeIf { it.size >= 3 }?.average()
        val likeBpm = likeSongs.filter { it.bpm > 0 }.map { it.bpm }.takeIf { it.size >= 3 }?.average()

        fun excluded(s: MixSong): Boolean {
            if (q.exclude.isEmpty()) return false
            val hay = " " + norm(s.mainArtist) + " " + norm(s.artist) + " " + s.genreText.replace('|', ' ') + " " + norm(s.title) + " "
            return q.exclude.any { e -> hay.contains(" $e ") || (e.endsWith("s") && hay.contains(" ${e.dropLast(1)} ")) }
        }

        val pool = songs.filter { s ->
            !excluded(s) &&
                (onlyN.isEmpty() || norm(s.mainArtist) in onlyN || onlyN.any { containsWords(norm(s.artist), it) }) &&
                (q.years == null || s.year in q.years) &&
                (!q.favorites || s.favorite) &&
                (!q.unplayed || s.plays == 0) &&
                (!q.forgotten || (s.plays > 0 || s.favorite) && nowSec - s.lastPlayedAt > 60L * 86400) &&
                (!q.recentlyAdded || s.key in newest) &&
                (q.bpm == null || s.bpm == 0 || s.bpm in q.bpm)
        }

        val soft = q.moods.isNotEmpty() || q.genres.isNotEmpty() || likeN.isNotEmpty() || q.keywords.isNotEmpty()
        val scored = pool.map { s ->
            var score = r.nextDouble()
            val g = s.genreText.replace('|', ' ')
            for (m in q.moods) Moods.all[m]?.let { score += Moods.fit(s, it) * 1.6 }
            for (w in q.genres) if (containsWords(g, w) || s.genres.any { norm(it) == w }) score += 3.5
            if (likeN.isNotEmpty()) {
                if (norm(s.mainArtist) in likeN) score += 4.0
                val shared = s.genres.sumOf { (likeGenres[norm(it)] ?: 0).toDouble() } / likeSongs.size.coerceAtLeast(1)
                score += (shared * 3).coerceAtMost(3.0)
                if (likeEnergy != null && s.energy >= 0) score += 2.0 - abs(s.energy - likeEnergy) * 5
                if (likeBpm != null && s.bpm > 0 && abs(s.bpm - likeBpm) <= 8) score += 1.2
            }
            if (q.keywords.isNotEmpty()) {
                val hay = " " + norm(s.title) + " " + norm(s.album) + " " + g + " "
                score += q.keywords.count { hay.contains(it) } * 3.0
            }
            if (q.bpm != null && s.bpm != 0) score += 1.0
            if (q.mostPlayed) score += ln(1.0 + s.plays) * 2
            if (s.favorite) score += 0.6
            if (s.plays > 0) score += 0.3
            s to score
        }
        val matched = if (soft) scored.filter { it.second >= 2.5 } else scored
        // Nothing (or almost nothing) fits the moods and words: offer the closest songs instead of an empty page.
        val exact = !soft || matched.size >= minOf(5, scored.size)
        val kept = if (exact) matched else scored
        val ordered = kept.sortedByDescending { it.second }
        val target = q.songs ?: q.minutes?.let { (it / 3.5).toInt() + 3 } ?: 50
        val top = ordered.take((target * 2.5).toInt().coerceAtLeast(target + 10)).map { it.first }
        val mixed = if (q.mostPlayed) top else top.shuffled(r)
        val spread = spreadArtists(mixed, if (onlyN.isNotEmpty()) Int.MAX_VALUE else 3, Int.MAX_VALUE, likeN.associateWith { 8 })
        val out = ArrayList<MixSong>()
        var ms = 0L
        for (s in spread) {
            if (q.songs != null && out.size >= q.songs) break
            if (q.minutes != null && ms >= q.minutes * 60_000L) break
            if (q.songs == null && q.minutes == null && out.size >= 50) break
            out += s
            ms += s.durationMs
        }
        return Result(out.map { it.key }, exact)
    }

    /** A name for the playlist: the sentence, tidied. */
    fun title(text: String): String {
        val t = text.trim().trimEnd('.', '!', '?').replace(Regex("\\s+"), " ")
        val short = if (t.length > 48) t.take(46).trimEnd() + "…" else t
        return short.replaceFirstChar { it.uppercase() }.ifBlank { "My mix" }
    }
}
