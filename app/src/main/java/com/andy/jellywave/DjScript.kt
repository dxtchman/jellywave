package com.andy.jellywave

import kotlin.random.Random

/**
 * What the DJ says, written the way Spotify's DJ talks: it tells you why it picked a set ("you had this on repeat
 * back in 2019"), drops a fact about the song or the artist, names who's coming up, and sometimes says what just
 * played. Plain Kotlin with no Android parts, so it's unit tested; [Dj] gathers the facts.
 */
class DjScript(seed: Long = System.currentTimeMillis()) {
    /** Everything the DJ might say about one song. Unknown numbers are 0 (or -1 for "days since"). */
    data class Song(
        val title: String,
        val artist: String,
        val album: String = "",
        val year: Int = 0,
        val genre: String = "",
        /** Times you've played it (here and imported from other apps). */
        val plays: Int = 0,
        /** The year you played it most, and how often that year. */
        val topYear: Int = 0,
        val topYearPlays: Int = 0,
        val firstYear: Int = 0,
        /** Days since you last played it; -1 = never. */
        val lastPlayedDays: Int = -1,
        val liked: Boolean = false,
        /** Days since it was added to your library; -1 = unknown. */
        val addedDays: Int = -1,
        /** Fans on Deezer; 0 = unknown. */
        val fans: Int = 0,
        /** One sentence about the artist (from Wikipedia or Jellyfin), or empty. */
        val bio: String = "",
        /** Times you've played anything by this artist. */
        val artistPlays: Int = 0,
    )

    /** A set: what kind of mix it came from, and its songs in playing order. */
    data class Set(
        val kind: String,
        val title: String,
        val subtitle: String,
        val songs: List<Song>,
        /** How the set sounds ("chill", "dreamy"...), from the sound map; empty when unknown. */
        val vibe: String = "",
    )

    /** When and for whom. [weekday] is 1 = Monday .. 7 = Sunday. */
    data class Moment(val hour: Int, val weekday: Int, val name: String, val year: Int, val setsSoFar: Int)

    private val r = Random(seed)
    /** Recently used phrasings, so the DJ doesn't say the same thing twice in a row. */
    private val recent = ArrayDeque<String>()
    /** Facts already said this session (a song's play count shouldn't come up twice). */
    private val saidFacts = HashSet<String>()
    private val saidBios = HashSet<String>()

    // ------------------------------------------------------------------ public lines

    /**
     * The first thing the DJ says. Few fixed variants (time of day + name), so the PC's copy is reused and it
     * plays the moment the DJ starts.
     */
    fun greeting(m: Moment): String {
        val n = if (m.name.isNotBlank()) " ${m.name}" else ""
        return pick(
            "greet",
            listOf(
                "Good ${partOfDay(m.hour)}$n, it's your DJ.",
                "Hey$n, DJ here. Let's get into it.",
                "What's up$n, welcome back. I've got your music queued up.",
            ),
        )
    }

    /**
     * Introduces a set, Spotify-length (about 10 seconds said): why these songs, then one fact or who's coming,
     * then the first song. Optional parts are dropped when the line would run long.
     */
    fun setIntro(s: Set, m: Moment, previous: Song? = null): String {
        val first = s.songs.firstOrNull() ?: return ""
        val why = why(s, m)
        val extra = if (r.nextInt(100) < 70) fact(first, m, allowBio = true) else lineup(s)
        val back = if (previous != null && m.setsSoFar > 0 && r.nextInt(100) < 25) backAnnounce(previous) else null
        return fit(listOfNotNull(back, why, extra), firstUp(first), SET_CHARS)
    }

    /**
     * The very first line of a session: hello, why this set, the first song. Written ahead of time (see
     * Dj.prepare), so it can be long-ish and still play the moment the DJ starts.
     */
    fun opening(s: Set, m: Moment): String {
        val first = s.songs.firstOrNull() ?: return greeting(m)
        val extra = fact(first, m, allowBio = false)?.takeIf { r.nextInt(100) < 50 }
        return fit(listOfNotNull(greeting(m), why(s, m), extra), firstUp(first), OPEN_CHARS)
    }

    /** A short line between two songs in the middle of a set: something about what's next (about 6 seconds). */
    fun between(previous: Song, next: Song, m: Moment): String? {
        val f = fact(next, m, allowBio = true) ?: return null
        val back = if (r.nextInt(100) < 35) backAnnounce(previous) else null
        val up = pick("mid-next", listOf("Here's ${artist(next)}.", "This is ${title(next)}.", "Up next, ${artist(next)}.", "Here we go."))
        return fit(listOfNotNull(back, f), up, MID_CHARS)
    }

    /** Keeps the parts in order while they fit in [max] characters (the last part always stays). */
    private fun fit(optional: List<String>, last: String, max: Int): String {
        val kept = optional.toMutableList()
        while (kept.isNotEmpty() && join(kept + last).length > max) {
            // Drop the least important first: a back-announce, then the fact, then the reason.
            kept.removeAt(if (kept.size >= 3) 0 else kept.size - 1)
        }
        return join(kept + last)
    }

    /** When you tap "Switch it up". */
    fun switchUp(s: Set, m: Moment): String {
        val opener = pick("switch", listOf("Alright, switching it up.", "Not feeling it? [chuckle] Okay, let's try something else.", "Okay, new direction.", "Say less. Changing lanes."))
        return fit(listOf(opener, why(s, m)), firstUp(s.songs.first()), SET_CHARS)
    }

    /** When you ask the DJ for something. [understood] is what the request was taken to mean ("chill • 1990s"). */
    fun request(asked: String, understood: String, s: Set, closest: Boolean, acknowledged: Boolean = false): String {
        val opener = if (acknowledged && !closest) "" else if (closest) {
            pick("req-closest", listOf("I don't have exactly that, but here's the closest I've got in your library.", "Nothing fits that perfectly, so here's what comes closest."))
        } else {
            pick("req", listOf("Oh, you got it.", "Coming right up.", "Ooh, good call.", "Okay, on it."))
        }
        val phrase = describeAsk(understood)
        val middle = when {
            phrase.isNotEmpty() -> "Here's some $phrase."
            else -> "Here's what I picked for \"${asked.take(60)}\"."
        }
        return fit(listOf(opener, middle), firstUp(s.songs.first()), SET_CHARS)
    }

    /** The next set of a request that's still going ("more melodic EDM"). */
    fun requestMore(understood: String, s: Set, m: Moment): String {
        val phrase = describeAsk(understood)
        val more = if (phrase.isEmpty()) pick("req-more0", listOf("Keeping that going.", "More of what you asked for.", "Staying in that lane."))
        else pick("req-more", listOf("More $phrase coming up.", "Keeping the $phrase going.", "Staying with the $phrase."))
        val extra = fact(s.songs.first(), m, allowBio = true)?.takeIf { r.nextInt(100) < 50 }
        return fit(listOfNotNull(more, extra), firstUp(s.songs.first()), SET_CHARS)
    }

    // ------------------------------------------------------------------ pieces

    private fun why(s: Set, m: Moment): String {
        val vibe = vibeWord(s.vibe)
        val v = if (vibe.isNotEmpty()) "$vibe " else ""
        val time = timeWord(m)
        val title = s.title
        val noMix = title.removeSuffix(" Mix").removeSuffix(" mix")
        val topYear = s.songs.mapNotNull { it.topYear.takeIf { y -> y in 1990 until m.year } }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
        return when (s.kind) {
            "onrepeat" -> pick("why-onrepeat", listOf(
                "Okay, so, these are the ones you've had on repeat lately.",
                "You've been playing these a lot, so... let's run 'em back.",
                "Alright, the songs you just can't stop playing right now.",
            ))
            "picks" -> pick("why-picks", listOf(
                "Let's go back to some of your top artists.",
                "A few from the artists you told me you love.",
                "Okay, your favorite artists, coming right up.",
            ))
            "daily" -> pick("why-daily", listOf(
                "Switching to your $title. ${s.subtitle.substringBefore(',').ifBlank { "A bit of everything" }} and more.",
                "Let's dip into your $title for a bit.",
                "Some ${v}picks from your $title now.",
            ))
            "mood" -> pick("why-mood", listOf(
                "Time for a ${title.lowercase()} moment${if (time.isNotEmpty()) " $time" else ""}.",
                "Let's change the vibe a little.",
                "I'm feeling something ${title.lowercase().removeSuffix(" mix")} right now.",
            ))
            "genre" -> pick("why-genre", listOf(
                "Let's get into some $noMix for a bit.",
                "Alright, $noMix for a few.",
                "Some ${v}$noMix, because you've been playing a lot of it.",
            ))
            "rediscover" -> if (topYear != null) pick("why-rediscover-y", listOf(
                "Okay, let's go back to $topYear. You had these on heavy rotation back then.",
                "Throwback to $topYear, when these were all over your listening. [chuckle] Remember?",
                "I'm taking you back to $topYear for a few. You might remember these.",
            )) else pick("why-rediscover", listOf(
                "Here's some stuff you haven't heard in a while.",
                "Digging into the archives now... you used to play these a lot.",
                "A few songs you loved and then kind of forgot about.",
            ))
            "fresh" -> pick("why-fresh", listOf(
                "Some fresh finds now, stuff in your library you haven't played yet.",
                "Okay, new stuff. Give these a shot.",
                "Let's try a few songs you haven't gotten to yet.",
            ))
            "favorites" -> pick("why-favorites", listOf(
                "Straight from your liked songs.",
                "A few of your favorites, because... why not.",
                "Your liked songs, back to back.",
            ))
            "decade" -> pick("why-decade", listOf(
                "Throwback time. $noMix, here we go.",
                "Let's go back to the $noMix for a bit.",
                "Taking it back to the $noMix.",
            ))
            "shuffle" -> "Here's a little bit of everything, honestly."
            else -> if (title.isNotBlank()) "Next up, some $title." else "Here's what's next."
        } + if (vibe.isNotEmpty() && s.kind in setOf("onrepeat", "picks", "rediscover", "fresh", "favorites") && r.nextInt(100) < 40) {
            " " + pick("vibe", listOf("Keeping it $vibe.", "Something a little $vibe.", "These ones are on the $vibe side."))
        } else ""
    }

    /** One fact about a song or its artist, or null when there's nothing worth saying (or it was said already). */
    private fun fact(f: Song, m: Moment, allowBio: Boolean): String? {
        val options = ArrayList<Pair<String, String>>() // id to line
        val t = title(f)
        val a = artist(f)
        if (f.topYear in 1990 until m.year && f.topYearPlays >= 8) {
            options += "top:${f.title}" to pick("f-top", listOf(
                "Back in ${f.topYear} you played this ${f.topYearPlays} times. [chuckle] So yeah, I think you like it.",
                "In ${f.topYear} this was one of your most played... ${f.topYearPlays} plays, just that year.",
            ))
        }
        if (f.plays >= 20) {
            options += "plays:${f.title}" to pick("f-plays", listOf(
                "You've played this one ${f.plays} times, so I know you're into it.",
                "${f.plays} plays and counting on this one. [chuckle]",
            ))
        }
        if (f.lastPlayedDays >= 180 && f.plays >= 3) {
            val span = if (f.lastPlayedDays >= 730) "${f.lastPlayedDays / 365} years" else if (f.lastPlayedDays >= 365) "over a year" else "about ${f.lastPlayedDays / 30} months"
            options += "gone:${f.title}" to pick("f-gone", listOf(
                "You haven't played this one in $span, so... let's fix that.",
                "It's been $span since you last heard this one.",
            ))
        }
        if (f.plays == 0 && f.addedDays in 0..45) {
            options += "new:${f.title}" to pick("f-new", listOf(
                "This one just landed in your library, and you haven't played it yet.",
                "Brand new to your library. First listen, let's see what you think.",
            ))
        } else if (f.plays == 0 && f.artistPlays >= 25) {
            options += "unplayed:${f.title}" to "You play a lot of $a, but you've never played this one."
        }
        if (f.year in 1950 until m.year - 9) {
            options += "year:${f.title}" to pick("f-year", listOf(
                "This came out in ${f.year}${if (f.album.isNotBlank() && !sameName(f.album, f.title)) ", off ${album(f)}" else ""}.",
                "A ${f.year} track${if (f.album.isNotBlank() && !sameName(f.album, f.title)) " from ${album(f)}" else ""}.",
            ))
        } else if (f.year == m.year) {
            options += "fresh:${f.title}" to "This one's from this year."
        }
        if (f.fans in 1..25_000) {
            options += "small:${f.artist}" to pick("f-small", listOf(
                "$a is still pretty underground, so you're kind of ahead of the curve here.",
                "Not a lot of people know $a yet. You're early on this one.",
            ))
        } else if (f.fans >= 8_000_000) {
            options += "big:${f.artist}" to pick("f-big", listOf("$a, honestly, needs no introduction.", "One of the biggest artists out there right now."))
        }
        if (f.liked && f.plays < 20) options += "liked:${f.title}" to "It's one of your liked songs."
        if (allowBio && f.bio.isNotBlank() && f.artist !in saidBios) {
            options += "bio:${f.artist}" to pick("f-bio", listOf("Quick bit of background... ${f.bio}", "Little bit about them: ${f.bio}", "Fun fact, ${f.bio}"))
        }
        val fresh = options.filter { it.first !in saidFacts }
        if (fresh.isEmpty()) return null
        // Personal facts are what make it feel like your DJ; prefer them over trivia.
        val personal = fresh.filter { it.first.substringBefore(':') in setOf("top", "plays", "gone", "new", "unplayed", "liked") }
        val chosen = if (personal.isNotEmpty() && r.nextInt(100) < 65) personal.random(r) else fresh.random(r)
        saidFacts += chosen.first
        if (chosen.first.startsWith("bio:")) saidBios += f.artist
        return chosen.second
    }

    private fun lineup(s: Set): String? {
        val artists = s.songs.drop(1).map { artist(it) }.distinct().filter { it != artist(s.songs[0]) }.take(3)
        if (artists.size < 2) return null
        return pick("lineup", listOf(
            "Coming up, we've got ${listJoin(artists)}.",
            "Stick around, ${listJoin(artists)} are coming up too.",
            "And later on, ${listJoin(artists)}.",
        ))
    }

    private fun backAnnounce(p: Song): String =
        pick("back", listOf("That was ${artist(p)}, ${title(p)}.", "${title(p)}... love that one.", "Mm, that was ${artist(p)}.", "${artist(p)} there, still hits."))

    private fun firstUp(f: Song): String =
        pick("first", listOf("Here's ${artist(f)} with ${title(f)}.", "Starting you off with ${title(f)}, from ${artist(f)}.", "Up first, ${song(f)}.", "Let's go. This is ${title(f)}.", "Kicking it off with ${artist(f)}."))

    // ------------------------------------------------------------------ helpers

    private fun pick(slot: String, options: List<String>): String {
        val unused = options.indices.filter { "$slot#$it" !in recent }
        val i = (unused.ifEmpty { options.indices.toList() }).random(r)
        recent.addLast("$slot#$i")
        while (recent.size > 40) recent.removeFirst()
        return options[i]
    }

    private fun join(parts: List<String>) = parts.filter { it.isNotBlank() }.joinToString(" ") { it.trim() }.replace(Regex("\\s+"), " ").trim()

    companion object {
        /** About 14 characters a second as the PC says them: ~11 s for a set, ~13 s to open, ~6 s mid-set. */
        const val SET_CHARS = 160
        const val OPEN_CHARS = 185
        const val MID_CHARS = 95

        fun partOfDay(hour: Int) = when (hour) { in 5..11 -> "morning"; in 12..16 -> "afternoon"; in 17..21 -> "evening"; else -> "night" }

        private val days = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")

        fun timeWord(m: Moment): String = when {
            m.hour >= 22 || m.hour < 4 -> "for the late night"
            m.weekday == 5 && m.hour >= 16 -> "for your Friday night"
            m.weekday in 6..7 -> "for this ${days[m.weekday - 1]} ${partOfDay(m.hour)}"
            else -> "for this ${partOfDay(m.hour)}"
        }

        /** Sound-map tag -> how a DJ would say it. Genre and voice tags aren't vibes, so they stay quiet. */
        fun vibeWord(tag: String): String = when (tag) {
            "chill" -> "laid-back"; "sad" -> "moody"; "happy" -> "feel-good"; "energetic" -> "high-energy"
            "aggressive" -> "heavy"; "party" -> "party-ready"; "romantic" -> "romantic"; "dark" -> "dark"
            "dreamy" -> "dreamy"; "focus" -> "focused"; "sleep" -> "soft"; "workout" -> "high-tempo"
            "acoustic" -> "acoustic"; "lofi" -> "lo-fi"; "slow" -> "slow-burning"; "fast" -> "fast-paced"
            else -> ""
        }

        /** Song titles as you'd say them: no "(Remastered 2011)", "[Explicit]", "feat. ..." or " - Radio Edit". */
        fun speakTitle(s: String): String = s
            .replace(Regex("\\s*[\\(\\[][^\\)\\]]*(remaster|explicit|edit|version|mix|mono|stereo|deluxe|live|bonus|feat|ft\\.|with |demo|instrumental|from )[^\\)\\]]*[\\)\\]]", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s+-\\s+.*(remaster|edit|version|mix|live|mono|stereo).*$", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s+(feat\\.?|ft\\.?|featuring)\\s.*$", RegexOption.IGNORE_CASE), "")
            .trim().ifEmpty { s }

        private val sayGenre = mapOf("edm" to "EDM", "rnb" to "R&B", "r&b" to "R&B", "hip hop" to "hip-hop", "dnb" to "drum and bass", "lo fi" to "lo-fi", "lofi" to "lo-fi", "k pop" to "K-pop")

        /**
         * What a request was understood as, said the way a person would: describing words first, then the genre,
         * then the rest ("edm • “melodic” • 1990s" -> "melodic EDM from the 1990s").
         */
        fun describeAsk(understood: String): String {
            val parts = understood.split(" • ").map { it.trim() }.filter { it.isNotBlank() && !it.startsWith("nothing fit") && it != "matched by sound" && !it.startsWith("about ") }
            val words = parts.filter { it.startsWith("“") || it.startsWith("\"") }.map { it.trim('“', '”', '"') }
            val decades = parts.filter { Regex("^\\d{4}s?$|^\\d{4}–\\d{4}$").matches(it) }
            val others = parts.filter { it !in decades && !(it.startsWith("“") || it.startsWith("\"")) }
            val genre = others.map { sayGenre[it.lowercase()] ?: it }
            val core = (words + genre).take(4).joinToString(" ")
            return (core + if (decades.isNotEmpty()) " from the ${decades.first()}" else "").trim()
        }

        /** "A, B, C" artists as you'd say them: the first two, joined with "and". */
        fun speakArtist(s: String): String {
            val names = s.split(Regex(",\\s*|;\\s*| feat\\.? | ft\\.? | & ")).map { it.trim() }.filter { it.isNotEmpty() }
            return when {
                names.isEmpty() -> s
                names.size == 1 -> names[0]
                else -> names[0] + " and " + names[1]
            }
        }

        /** The first sentence of a bio, without pronunciations and dates in brackets, if it's short enough to say. */
        fun bioSentence(bio: String): String {
            val clean = bio.replace(Regex("\\s*\\([^)]*\\)"), "").replace(Regex("\\s*\\[[^]]*]"), "").replace(Regex("\\s+"), " ").trim()
            val first = Regex("^(.{25,220}?[a-z0-9)\"'][.!?])(\\s|$)").find(clean)?.groupValues?.get(1) ?: return ""
            return if (first.length in 25..200) first else ""
        }

        fun listJoin(items: List<String>): String = when (items.size) {
            0 -> ""; 1 -> items[0]; 2 -> "${items[0]} and ${items[1]}"
            else -> items.dropLast(1).joinToString(", ") + ", and " + items.last()
        }

        private fun norm(s: String) = s.lowercase().replace(Regex("[^a-z0-9]"), "")
        private fun sameName(a: String, b: String) = norm(speakTitle(a)) == norm(speakTitle(b))
    }

    private fun title(f: Song) = speakTitle(f.title)
    private fun artist(f: Song) = speakArtist(f.artist)
    private fun album(f: Song) = speakTitle(f.album)
    private fun song(f: Song) = "${title(f)} by ${artist(f)}"
}
