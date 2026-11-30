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
    /** How much this listener likes it (TasteModel.score): about -5..+8, 0 = unknown, -100 = "don't play this". */
    val taste: Float = 0f,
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
 * One name for every copy of a song: the artist and the title without brackets, " - ..." parts, "Part II" vs
 * "Pt. 2" differences or feature credits, so the album version, the live version and the compilation copy count as
 * one song ("Another Brick in the Wall, Pt. 2" = "Another Brick in the Wall (Part II)").
 */
fun songIdentity(artist: String, title: String): String {
    var t = title
    while (true) {
        val s = t.indexOfAny(charArrayOf('(', '['))
        if (s < 0) break
        val e = t.indexOfAny(charArrayOf(')', ']'), s)
        // "(Part II)" is part of the name; "(live)", "(2011 remaster)", "(feat. ...)" aren't.
        val inside = if (e < 0) "" else norm(t.substring(s + 1, e))
        val keep = if (inside.startsWith("part ") || inside.startsWith("pt ")) " $inside " else " "
        t = if (e < 0) t.substring(0, s) else t.substring(0, s) + keep + t.substring(e + 1)
    }
    t = t.substringBefore(" - ").substringBefore(" feat").substringBefore(" ft.")
    var n = " " + norm(t) + " "
    n = n.replace(" part ", " pt ").replace(" pt ii ", " pt 2 ").replace(" pt iii ", " pt 3 ").replace(" pt i ", " pt 1 ")
        .replace(" ii ", " 2 ").replace(" iii ", " 3 ")
    return norm(artist.split(", ", " & ", " feat").first()) + "|" + n.trim()
}

val MixSong.identity: String get() = songIdentity(mainArtist, title)

private val talkWords = listOf("skit", "track by track", "commentary", "voice memo", "interview", "acappella", "a cappella", "acapella", "spoken word", "speech")

/** Tracks that are talking, not music (skits, "track by track" commentary, interviews, a cappellas). */
val MixSong.isTalk: Boolean get() = norm(title).let { t -> talkWords.any { containsWords(t, it) } }

/** Drops later copies of the same song (see [songIdentity]). */
fun distinctSongs(list: List<MixSong>, also: Set<String> = emptySet()): List<MixSong> {
    val seen = HashSet<String>(also)
    return list.filter { seen.add(it.identity) }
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
        /** Set by [make] when it matched songs by how they sound (the PC heard the sentence). */
        val heard: Boolean = false,
    ) {
        /** What was understood, for showing under the playlist ("chill • 1990s • hip hop • about 60 min"). */
        val summary: String
            get() = buildList {
                if (closest) add("nothing fit exactly, so these are the closest")
                if (heard) add("matched by sound")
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
        "fall asleep" to "sleep", "asleep" to "sleep", "sleeping" to "sleep", "lullaby" to "sleep",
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
        // Lengths said, they aren't words to look for ("two hours" made "two" a keyword).
        t = t.replace(Regex(" (\\d+(?:\\.\\d+)?|an|a|one|two|three|four|five|six|couple|few|half an?)(?: of)? (hours?|hrs?|h|minutes?|mins?|m|songs?|tracks?) "), " ")
            .replace(Regex(" (hours?|minutes?|long|length) "), " ")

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

    /** The songs picked, whether they really match (false: nothing did, so these are the closest), and whether
     *  they were matched by how they sound. */
    data class Result(val keys: List<String>, val exact: Boolean, val heard: Boolean = false)

    /**
     * What the sound map adds (see [SoundMap]). [text] is the sentence as the PC heard it (from [captions]), or
     * null when the PC couldn't be asked; [excludes] are the "no ..." parts, heard the same way.
     */
    class SoundInput(val map: SoundMap, val text: FloatArray? = null, val excludes: List<FloatArray> = emptyList())

    private val historyWords = Regex(
        " (that )?(i )?(haven't|havent|have not|never) (heard|played|listened to)( in a while| lately| in ages)?|" +
            " (in a while|lately|recently added|newly added|just added|most played|on repeat|my favorites|my favourites|" +
            "favorites|favourites|liked songs|liked|hearted|loved songs|forgotten|rediscover|discover|unplayed|new to me) ",
    )
    private val filler = Regex(
        " (make|give|play|create|build|want|need|find|get|put|me|us|a|an|the|some|playlist|mix|songs?|tracks?|music|" +
            "please|of|with|that|which|i|i'm|im|for my|my|something|anything|stuff|to|but|kind of|sort of|vibes?|while) ",
    )

    /**
     * The describing part of a sentence, for the sound map: lengths, history ("haven't heard in a while"), "no
     * ..." parts and filler words taken out. "make me an hour of chill 90s hip hop for studying, no drake" ->
     * "chill 90s hip hop for studying". Empty when nothing describing is left ("my favorites").
     */
    fun describe(text: String): String {
        var t = " " + norm(text) + " "
        t = t.replace(Regex(" (?:no|without|except|minus|not|but no|nothing) .+?(?= and | or | but | with | from | for |$)"), " ")
        t = t.replace(Regex(" (\\d+(?:\\.\\d+)?|an|a|one|two|three|four|five|couple|few|half an?)(?: of)? (hours?|hrs?|h|minutes?|mins?|songs?|tracks?) "), " ")
        t = t.replace(Regex(" (\\d{2,3}) ?bpm "), " ")
        repeat(2) { t = historyWords.replace(t, " ") }
        repeat(3) { t = filler.replace(t, " ") }
        return t.replace(Regex(" +"), " ").trim()
    }

    /**
     * What to ask the PC to hear: the description in two full-sentence captions (CLAP2 understands captions
     * better than bare words), and one caption per "no ..." part. Empty when there's nothing to describe.
     */
    fun captions(text: String, q: Query): Pair<List<String>, List<String>> {
        // Artist names say nothing about the sound to the PC: "like Avicii" is handled from Avicii's own songs.
        var d = " " + describe(text) + " "
        for (a in q.likeArtists + q.onlyArtists) d = d.replace(" ${norm(a)} ", " ")
        d = d.replace(Regex(" (like|similar to|sounds like|in the style of|style of|by|from|only|just)(?= )"), "")
        d = d.replace(Regex(" +"), " ").trim()
        // Descriptions come as looks ("dark and dreamy": "music that is ...") or as uses ("fall asleep", "the gym":
        // "music for ..."); the second wording only reads right for uses.
        val use = activities.any { containsWords(d, it) }
        val main = if (d.isEmpty()) emptyList() else listOfNotNull("Music that is $d.", if (use) "Music for $d." else null, "A $d song.")
        return main to q.exclude.map { "A $it song." }
    }

    private val activities = listOf(
        "study", "studying", "sleep", "asleep", "sleeping", "drive", "driving", "road trip", "run", "running", "gym", "workout", "working out",
        "work", "working", "cry", "crying", "dance", "dancing", "party", "reading", "relax", "relaxing", "cooking", "cleaning", "gaming",
        "coding", "focus", "meditation", "yoga", "walk", "walking", "shower", "wake up", "waking up", "chilling", "hanging out",
    )

    /** Library genre words and moods that the sound map's descriptions cover. */
    private val tagOfWord = mapOf(
        "hip hop" to "rap", "rap" to "rap", "trap" to "rap", "rock" to "rock", "metal" to "metal", "jazz" to "jazz", "pop" to "pop",
        "house" to "house", "techno" to "house", "country" to "country", "classical" to "classical", "punk" to "punk",
        "edm" to "edm", "electronic" to "edm", "dance" to "party", "dubstep" to "dubstep", "trance" to "trance",
        "drum and bass" to "dnb", "dnb" to "dnb", "lo fi" to "lofi", "lofi" to "lofi", "r&b" to "rnb", "rnb" to "rnb",
        "emo" to "emo", "acoustic" to "acoustic", "instrumental" to "instrumental", "live" to "live",
    )
    private val modifiers = listOf(
        "heavier" to "aggressive", "harder" to "aggressive", "more intense" to "energetic", "louder" to "energetic", "darker" to "dark",
        "softer" to "chill", "lighter" to "chill", "calmer" to "chill", "chiller" to "chill", "mellower" to "chill",
        "faster" to "fast", "slower" to "slow", "happier" to "happy", "sadder" to "sad", "dreamier" to "dreamy", "more acoustic" to "acoustic",
    )
    private val tagsOfMood = mapOf(
        "chill" to listOf("chill"), "hype" to listOf("energetic", "aggressive"), "party" to listOf("party"),
        "focus" to listOf("focus", "instrumental"), "night" to listOf("dark", "dreamy"), "feelgood" to listOf("happy"),
        "sad" to listOf("sad"), "romantic" to listOf("romantic"), "workout" to listOf("workout", "energetic"),
        "sleep" to listOf("sleep"), "rock" to listOf("rock"), "rap" to listOf("rap"),
    )

    /**
     * Genre families (the app's Taste.GENRES ids, which it adds to each song's genres): which ones a genre word
     * asks for. "edm" is all of electronic dance music; "house" is just house.
     */
    private val familyOfWord = mapOf(
        "edm" to listOf("electronic", "house", "trance", "bass", "dnb", "techno", "hardstyle"),
        "electronic" to listOf("electronic", "house", "trance", "bass", "dnb", "techno", "hardstyle"),
        "dance" to listOf("electronic", "house", "trance"), "house" to listOf("house"), "trance" to listOf("trance"),
        "techno" to listOf("techno"), "dubstep" to listOf("bass"), "drum and bass" to listOf("dnb"), "dnb" to listOf("dnb"),
        "hip hop" to listOf("hiphop"), "rap" to listOf("hiphop"), "trap" to listOf("hiphop"),
        "rock" to listOf("rock", "alternative"), "metal" to listOf("metal"), "punk" to listOf("punk"), "emo" to listOf("punk"),
        "pop" to listOf("pop"), "indie" to listOf("indie"), "r&b" to listOf("rnb"), "rnb" to listOf("rnb"), "soul" to listOf("soul"),
        "funk" to listOf("soul"), "disco" to listOf("soul"), "country" to listOf("country"), "folk" to listOf("folk"), "jazz" to listOf("jazz"),
        "blues" to listOf("blues"), "classical" to listOf("classical"), "reggae" to listOf("reggae"), "latin" to listOf("latin"),
        "lo fi" to listOf("chill"), "lofi" to listOf("chill"), "ambient" to listOf("chill"), "gospel" to listOf("christian"),
    )
    private val familyIds = familyOfWord.values.flatten().toSet()

    fun familiesOf(word: String): List<String> = familyOfWord[word] ?: if (word in familyIds) listOf(word) else emptyList()

    /** The families a song's own tag belongs to (a family id itself, or a known genre word), for spotting clashes. */
    private fun familiesOfTag(tag: String): List<String> = if (tag in familyIds) listOf(tag) else familyOfWord[tag].orEmpty()

    /** The playlist for [q] from [songs], as song keys. [nowSec] is the current time; [seed] varies each make. */
    fun build(q: Query, songs: List<MixSong>, nowSec: Long, seed: Int): List<String> = make(q, songs, nowSec, seed).keys

    fun make(q: Query, songs: List<MixSong>, nowSec: Long, seed: Int, sound: SoundInput? = null): Result {
        val r = Random(seed)
        val map = sound?.map
        // How well each song fits, by sound, in standard deviations (see SoundMap.zScores).
        // The sentence, with the full descriptions of any moods it names blended in ("sad" alone is a vague caption;
        // "a sad, melancholic song with emotional vocals" is not).
        val moodTags = if (map == null) emptyList() else q.moods.flatMap { tagsOfMood[it].orEmpty() }.distinct().mapNotNull { map.tags[it] }
        val textZ = sound?.text?.let { t -> map!!.zScores(if (moodTags.isEmpty()) t else SoundMap.average(listOf(t) + moodTags, listOf(1f) + moodTags.map { 1f })!!) }
        val moodZ = if (map == null) emptyList() else q.moods.flatMap { tagsOfMood[it].orEmpty() }.distinct().mapNotNull { map.tagScores(it) }
        val genreZ = if (map == null) emptyList() else q.genres.mapNotNull { tagOfWord[it] }.distinct().mapNotNull { map.tagScores(it) }
        // "heavier", "softer", "faster"...: a nudge toward a description.
        val nudges = if (map == null) emptyList() else modifiers.filter { (w, _) -> containsWords(norm(q.text), w) }.map { it.second }.distinct()
            .mapNotNull { map.tagScores(it) }
        val excludeZ = if (map == null) emptyList() else
            sound!!.excludes.map { map.zScores(it) } + q.exclude.mapNotNull { tagOfWord[it] }.distinct().mapNotNull { map.tagScores(it) }
        val newest = if (q.recentlyAdded) songs.sortedByDescending { it.addedAt }.take(300).map { it.key }.toSet() else emptySet()
        val onlyN = q.onlyArtists.map { norm(it) }.toSet()
        val likeN = q.likeArtists.map { norm(it) }.toSet()
        val likeSongs = songs.filter { norm(it.mainArtist) in likeN || likeN.any { a -> containsWords(norm(it.artist), a) } }
        // "Like Daft Punk": what their songs sound like, on average.
        val likeZ = map?.let { m -> SoundMap.average(likeSongs.mapNotNull { s -> m.rowOfKey(s.key).takeIf { it >= 0 }?.let { m.vector(it) } })?.let { m.zScores(it) } }
        val likeGenres = likeSongs.flatMap { it.genres.map { g -> norm(g) } }.groupingBy { it }.eachCount()
        val likeEnergy = likeSongs.filter { it.energy >= 0 }.map { it.energy }.takeIf { it.size >= 3 }?.average()
        val likeBpm = likeSongs.filter { it.bpm > 0 }.map { it.bpm }.takeIf { it.size >= 3 }?.average()

        fun excluded(s: MixSong): Boolean {
            if (q.exclude.isEmpty()) return false
            val row = map?.rowOfKey(s.key) ?: -1
            if (row >= 0 && excludeZ.any { it[row] > 1.0f }) return true
            val hay = " " + norm(s.mainArtist) + " " + norm(s.artist) + " " + s.genreText.replace('|', ' ') + " " + norm(s.title) + " "
            return q.exclude.any { e -> hay.contains(" $e ") || (e.endsWith("s") && hay.contains(" ${e.dropLast(1)} ")) }
        }

        // Named genres are a requirement, not a hint: "melodic edm" is EDM that sounds melodic, never melodic rap.
        // A song is in the genre when one of its tags (or the family the app filed it under) is, or, for songs
        // without useful tags, when the sound map clearly hears it.
        val wantFamilies = q.genres.flatMap { familiesOf(it) }.toSet()
        fun inGenre(s: MixSong): Boolean {
            if (q.genres.isEmpty()) return true
            val tags = s.genres.map { norm(it) }
            if (tags.any { tag -> q.genres.any { w -> tag == w || containsWords(tag, w) } || tag in wantFamilies }) return true
            val row = map?.rowOfKey(s.key) ?: -1
            return row >= 0 && genreZ.any { it[row] > 1.6f } && tags.none { tag -> familiesOfTag(tag).isNotEmpty() && familiesOfTag(tag).none { it in wantFamilies } }
        }

        // Skits and commentary tracks aren't songs, unless they were asked for.
        val wantTalk = talkWords.any { containsWords(norm(q.text), it) }
        val pool = songs.filter { s ->
            !excluded(s) && (wantTalk || !s.isTalk) && s.taste > -50f &&
                (onlyN.isEmpty() || norm(s.mainArtist) in onlyN || onlyN.any { containsWords(norm(s.artist), it) }) &&
                (q.years == null || s.year in q.years) &&
                (!q.favorites || s.favorite) &&
                (!q.unplayed || s.plays == 0) &&
                (!q.forgotten || (s.plays > 0 || s.favorite) && nowSec - s.lastPlayedAt > 60L * 86400) &&
                (!q.recentlyAdded || s.key in newest) &&
                (q.bpm == null || s.bpm == 0 || s.bpm in q.bpm)
        }.let { all ->
            // Keep only the genre when the library has enough of it; otherwise fall back to scoring.
            val target = q.songs ?: q.minutes?.let { (it / 3.5).toInt() + 3 } ?: 50
            val strict = if (q.genres.isEmpty() || onlyN.isNotEmpty()) all else all.filter { inGenre(it) }
            if (strict.size >= minOf(12, all.size) || strict.size >= target / 2) strict else all
        }

        val soft = q.moods.isNotEmpty() || q.genres.isNotEmpty() || likeN.isNotEmpty() || q.keywords.isNotEmpty() || textZ != null
        val scored = pool.map { s ->
            var score = r.nextDouble()
            val g = s.genreText.replace('|', ' ')
            val row = map?.rowOfKey(s.key) ?: -1
            if (row >= 0) {
                // By sound. The sentence counts most; moods and genres the PC didn't hear still count from the map's
                // descriptions. Genre tags are often whole-album lists ("Techno" on Pink Floyd), so they count less
                // for songs on the map.
                textZ?.let { score += it[row].coerceIn(-3f, 4f) * 2.6 }
                val mw = if (textZ != null) 0.7 else 1.5
                for (z in moodZ) score += z[row].coerceIn(-3f, 3f) * mw
                for (z in genreZ) score += z[row].coerceIn(-3f, 3f) * mw
                likeZ?.let { score += it[row].coerceIn(-3f, 4f) * 2.2 }
                for (z in nudges) score += z[row].coerceIn(-3f, 3f) * 1.2
            }
            val tagWeight = if (row >= 0) 0.4 else 1.0
            for (m in q.moods) Moods.all[m]?.let { score += Moods.fit(s, it) * 1.6 * tagWeight }
            for (w in q.genres) if (containsWords(g, w) || s.genres.any { norm(it) == w }) score += 3.5 * tagWeight
            if (likeN.isNotEmpty()) {
                if (norm(s.mainArtist) in likeN) score += 4.0
                val shared = s.genres.sumOf { (likeGenres[norm(it)] ?: 0).toDouble() } / likeSongs.size.coerceAtLeast(1)
                score += (shared * 3).coerceAtMost(3.0) * tagWeight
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
            // What you like, learned from your listening, tips close calls (it never outweighs what was asked for).
            score += s.taste.coerceIn(-3f, 4f) * 0.35
            s to score
        }
        // By sound, the bar is "clearly fits" (about the top quarter of the library for the sentence).
        val bar = when {
            textZ != null -> 2.4
            moodZ.isNotEmpty() || genreZ.isNotEmpty() -> 1.6
            else -> 2.5
        }
        val matched = if (soft) scored.filter { it.second >= bar } else scored
        // Nothing (or almost nothing) fits the moods and words: offer the closest songs instead of an empty page.
        val exact = !soft || matched.size >= minOf(5, scored.size)
        val kept = if (exact) matched else scored
        val ordered = kept.sortedByDescending { it.second }
        val target = q.songs ?: q.minutes?.let { (it / 3.5).toInt() + 3 } ?: 50
        val top = ordered.take((target * 2.5).toInt().coerceAtLeast(target + 10)).map { it.first }
        val mixed = when {
            q.mostPlayed -> top
            // By sound: the best fits first, lightly shuffled so "make again" gives a different playlist.
            // (Each song's nudge is picked once: a random number inside a sort comparison breaks the sort.)
            textZ != null -> top.mapIndexed { i, s -> s to i + r.nextDouble() * top.size * 0.35 }.sortedBy { it.second }.map { it.first }
            else -> top.shuffled(r)
        }
        val spread = spreadArtists(distinctSongs(mixed), if (onlyN.isNotEmpty()) Int.MAX_VALUE else 3, Int.MAX_VALUE, likeN.associateWith { 8 })
        val out = ArrayList<MixSong>()
        var ms = 0L
        for (s in spread) {
            if (q.songs != null && out.size >= q.songs) break
            if (q.minutes != null && ms >= q.minutes * 60_000L) break
            if (q.songs == null && q.minutes == null && out.size >= 50) break
            out += s
            ms += s.durationMs
        }
        // Ordered so each song flows into the next (by sound), unless it's a "most played" list.
        val keys = out.map { it.key }
        val artistOf = out.associate { it.key to norm(it.mainArtist) }
        val ordered2 = if (map != null && !q.mostPlayed) Sonic.separate(Sonic.flow(map, keys)) { artistOf[it] ?: it } else keys
        return Result(ordered2, exact, heard = textZ != null)
    }

    /** A name for the playlist: the sentence, tidied. */
    fun title(text: String): String {
        val t = text.trim().trimEnd('.', '!', '?').replace(Regex("\\s+"), " ")
        val short = if (t.length > 48) t.take(46).trimEnd() + "…" else t
        return short.replaceFirstChar { it.uppercase() }.ifBlank { "My mix" }
    }
}
