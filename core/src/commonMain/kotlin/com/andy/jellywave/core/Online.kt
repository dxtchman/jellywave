package com.andy.jellywave.core

import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer

/**
 * Covers for albums the server has none for, found with Apple's iTunes search (artist and album, or artist and song
 * title for loose songs), like the Android app. Looked up once per album and remembered on the phone (also when
 * nothing was found). Can be turned off in Settings.
 */
object ArtLookup {
    private const val FILE = "art_lookup.json"
    private val urls = mutableStateMapOf<String, String>() // album key -> cover URL ("" = looked, nothing found)
    private val asked = HashSet<String>()
    private var loaded = false

    private fun load(app: AppState) {
        if (loaded) return
        loaded = true
        app.files.read(FILE)?.let { runCatching { json.decodeFromString(MapSerializer(String.serializer(), String.serializer()), it) }.getOrNull() }
            ?.let { urls.putAll(it) }
    }

    private fun save(app: AppState) {
        val text = json.encodeToString(MapSerializer(String.serializer(), String.serializer()), urls.toMap())
        app.files.write(FILE, text)
    }

    /** The cover found for this song's album, if one was. */
    fun urlFor(app: AppState, t: Track): String? {
        load(app)
        return urls[t.albumKey]?.takeIf { it.isNotEmpty() }
    }

    /** Looks for a cover for this song's album (once per album). */
    fun request(app: AppState, t: Track) {
        load(app)
        if (!app.artLookup || RadioBrowser.isRadio(t)) return
        val key = t.albumKey
        if (urls.containsKey(key) || !asked.add(key)) return
        val album = t.album.takeUnless { it.isBlank() || it.startsWith("Unknown") }
        val artist = t.artistOrAlbumArtist.split(", ").first().takeUnless { it.startsWith("Unknown") } ?: ""
        app.scope.launch {
            val url = try {
                if (album != null) search("$artist $album", "album", album) else search("$artist ${t.title}", "song", null)
            } catch (e: Exception) {
                asked.remove(key)
                return@launch
            }
            urls[key] = url ?: ""
            save(app)
        }
    }

    private fun clean(s: String) = s.lowercase().replace(Regex("""\(.*?\)|\[.*?]"""), "").replace(Regex("[^a-z0-9]"), "")

    private suspend fun search(term: String, entity: String, album: String?): String? {
        val r = Http.get("https://itunes.apple.com/search?term=${urlEnc(term.trim())}&entity=$entity&limit=8")
        if (!r.ok) throw ServerError("HTTP ${r.code}")
        val list = parseObj(r.body).arr("results").objs()
        val best = if (album != null) list.firstOrNull { clean(it.str("collectionName")).let { n -> n.isNotEmpty() && (n.contains(clean(album)) || clean(album).contains(n)) } } else list.firstOrNull()
        return best?.str("artworkUrl100")?.takeIf { it.isNotEmpty() }?.replace("100x100bb", "600x600bb")
    }
}

/**
 * What the artist page says about an artist: the server's own bio (Jellyfin and Emby get theirs from MusicBrainz and
 * friends, Navidrome from Last.fm, Plex from its agents), or, when it has none, the artist's English Wikipedia summary
 * (checked to really be about a musician). Remembered for the session.
 */
object ArtistBios {
    private val bios = mutableStateMapOf<String, String>() // name -> bio ("" = none)

    fun cached(name: String): String? = bios[name]

    suspend fun load(app: AppState, name: String): String {
        bios[name]?.let { return it }
        val fromServer = runCatching { app.server?.artistBio(name) }.getOrNull()?.let { plain(it) }?.takeIf { it.length > 40 }
        val bio = fromServer ?: runCatching { wikipedia(name) }.getOrNull().orEmpty()
        bios[name] = bio
        return bio
    }

    private val musicWords = Regex(
        """\b(band|musician|singer|rapper|dj|disc jockey|producer|group|duo|trio|songwriter|composer|vocalist|guitarist|drummer|pianist|record|music|hip hop|rock|pop|electronic)\b""",
        RegexOption.IGNORE_CASE,
    )

    private suspend fun wikipedia(name: String): String? {
        for (t in listOf(name, "$name (band)", "$name (musician)", "$name (rapper)", "$name (singer)", "$name (DJ)", "$name (producer)", "$name (group)")) {
            val r = Http.get("https://en.wikipedia.org/api/rest_v1/page/summary/" + urlEnc(t.replace(' ', '_')), mapOf("User-Agent" to "Sonicwave/1.0"))
            if (!r.ok) continue
            val o = parseObj(r.body)
            val extract = o.str("extract")
            if (o.str("type") == "disambiguation" || extract.isBlank()) continue
            if (!musicWords.containsMatchIn(o.str("description") + " " + extract.take(300))) continue
            return extract
        }
        return null
    }

    /** Text from a bio that may have HTML in it (links, line breaks, "Read more on Last.fm"). */
    internal fun plain(s: String): String = s.substringBefore("<a href=\"https://www.last.fm")
        .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
        .replace(Regex("<[^>]+>"), "")
        .replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'").replace("&nbsp;", " ")
        .replace("&lt;", "<").replace("&gt;", ">")
        .lines().joinToString("\n") { it.trim() }.replace(Regex("\n{3,}"), "\n\n").trim()
}
