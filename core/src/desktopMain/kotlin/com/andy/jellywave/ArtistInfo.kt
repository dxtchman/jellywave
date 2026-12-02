package com.andy.jellywave

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/** Another artist fans of this one listen to. [picture] is a photo URL, if there is one. */
data class SimilarArtist(val name: String, val fans: Int, val picture: String?)

/** What the artist page shows about an artist beyond your own songs. */
data class ArtistAbout(
    val bio: String,
    /** Where the bio came from, e.g. "Wikipedia". */
    val source: String,
    /** A page to read more, if there is one. */
    val link: String?,
    /** Fans on Deezer (0 = not known). */
    val fans: Int,
    val picture: String?,
    val similar: List<SimilarArtist>,
)

/**
 * Artist bios and similar artists.
 *
 * Bio: Jellyfin's own (which it gets from MusicBrainz and friends); if it has none, the artist's Wikipedia
 * summary, found exactly through their MusicBrainz id (via Wikidata) when Jellyfin knows it, otherwise by name
 * (checking the page really is about a musician). Similar artists come from Deezer's "related artists" (free, no
 * account), falling back to Jellyfin's genre-based guess. Everything is kept on the phone for a month.
 */
object ArtistInfo {
    private const val KEEP_MS = 30L * 24 * 3600 * 1000
    private const val RETRY_MS = 3L * 24 * 3600 * 1000
    private const val UA = "Sonicwave (https://github.com/dxtchman/jellywave)"
    private val memory = HashMap<String, ArtistAbout?>()
    private val musicWords = Regex(
        """\b(band|musician|singer|rapper|dj|disc jockey|producer|group|duo|trio|songwriter|composer|vocalist|guitarist|drummer|pianist|record|music|hip hop|rock|pop|electronic)\b""",
        RegexOption.IGNORE_CASE,
    )

    private fun dir(): File = File(Library.app.filesDir, "artist_info").apply { mkdirs() }

    private fun file(name: String): File {
        val h = MessageDigest.getInstance("SHA-1").digest(Taste.normName(name).toByteArray()).joinToString("") { "%02x".format(it) }.take(20)
        return File(dir(), "$h.json")
    }

    /** What's already saved for this artist, without going online. Fast enough to call on the main thread once. */
    fun cached(name: String): ArtistAbout? {
        memory[Taste.normName(name)]?.let { return it }
        return runCatching { file(name).takeIf { it.exists() }?.readText()?.let { fromJson(JSONObject(it)) } }.getOrNull()
    }

    /** Looks the artist up (or returns the saved copy while it's fresh). Null when nothing could be found. */
    suspend fun load(name: String): ArtistAbout? = withContext(Dispatchers.IO) {
        val key = Taste.normName(name)
        if (key.isEmpty()) return@withContext null
        if (memory.containsKey(key)) return@withContext memory[key]
        val f = file(name)
        val saved = runCatching { JSONObject(f.readText()) }.getOrNull()
        val age = System.currentTimeMillis() - (saved?.optLong("at") ?: 0L)
        val empty = saved != null && saved.optString("bio").isEmpty() && (saved.optJSONArray("similar")?.length() ?: 0) == 0
        if (saved != null && (age < KEEP_MS && !empty || empty && age < RETRY_MS)) {
            return@withContext fromJson(saved).also { memory[key] = it }
        }
        if (Settings.offline) return@withContext saved?.let { fromJson(it) }
        val fresh = try {
            fetch(name)
        } catch (e: Exception) {
            return@withContext saved?.let { fromJson(it) } // network trouble: use the old copy, try again next time
        }
        runCatching { f.writeText(toJson(fresh).put("at", System.currentTimeMillis()).toString()) }
        val result = fresh.takeIf { it.bio.isNotEmpty() || it.similar.isNotEmpty() }
        memory[key] = result
        result
    }

    private suspend fun fetch(name: String): ArtistAbout {
        var bio = ""
        var source = ""
        var link: String? = null
        var mbid: String? = null
        var jfId: String? = null

        if (Server.signedIn) {
            runCatching { Server.api.artistItem(name) }.getOrNull()?.let { a ->
                jfId = a.id.ifEmpty { null }
                mbid = a.musicBrainzId
                val overview = clean(a.overview)
                if (overview.length > 40) {
                    bio = overview
                    source = Server.label
                }
            }
        }
        if (bio.isEmpty()) {
            val title = mbid?.let { runCatching { wikiTitle(it) }.getOrNull() }
            val page = if (title != null) wikiSummary(title, check = false) else wikiByName(name)
            if (page != null) {
                bio = clean(page.str("extract"))
                source = "Wikipedia"
                link = page.optJSONObject("content_urls")?.optJSONObject("mobile")?.str("page")?.ifEmpty { null }
            }
        } else if (mbid != null) {
            link = "https://musicbrainz.org/artist/$mbid"
        }

        var fans = 0
        var picture: String? = null
        var similar = emptyList<SimilarArtist>()
        runCatching { deezerArtist(name) }.getOrNull()?.let { d ->
            fans = d.optInt("nb_fan")
            picture = photo(d, "picture_xl")
            similar = runCatching { deezerRelated(d.optLong("id")) }.getOrDefault(emptyList())
        }
        if (similar.isEmpty() && jfId != null) {
            similar = runCatching { Server.api.similarArtists(jfId!!).map { SimilarArtist(it, 0, null) } }.getOrDefault(emptyList())
        }
        return ArtistAbout(bio, source, link, fans, picture, similar)
    }

    // ---------- Wikipedia ----------

    /** The English Wikipedia page for a MusicBrainz artist id, through Wikidata (property P434). */
    private suspend fun wikiTitle(mbid: String): String? {
        val search = get("https://www.wikidata.org/w/api.php?action=query&list=search&srlimit=1&format=json&srsearch=" +
            Uri.encode("haswbstatement:P434=$mbid")) ?: return null
        val q = JSONObject(search).optJSONObject("query")?.optJSONArray("search")?.optJSONObject(0)?.str("title")
            ?.takeIf { it.startsWith("Q") } ?: return null
        val ent = get("https://www.wikidata.org/w/api.php?action=wbgetentities&props=sitelinks&sitefilter=enwiki&format=json&ids=$q") ?: return null
        return JSONObject(ent).optJSONObject("entities")?.optJSONObject(q)?.optJSONObject("sitelinks")
            ?.optJSONObject("enwiki")?.str("title")?.ifEmpty { null }
    }

    private suspend fun wikiByName(name: String): JSONObject? {
        for (t in listOf(name, "$name (band)", "$name (musician)", "$name (rapper)", "$name (singer)", "$name (DJ)", "$name (producer)", "$name (group)")) {
            wikiSummary(t, check = true)?.let { return it }
        }
        return null
    }

    private suspend fun wikiSummary(title: String, check: Boolean): JSONObject? {
        val body = get("https://en.wikipedia.org/api/rest_v1/page/summary/" + Uri.encode(title.replace(' ', '_'))) ?: return null
        val o = JSONObject(body)
        if (o.str("type") == "disambiguation" || o.str("extract").isBlank()) return null
        if (check && !musicWords.containsMatchIn(o.str("description") + " " + o.str("extract").take(300))) return null
        return o
    }

    // ---------- Deezer ----------

    private suspend fun deezerArtist(name: String): JSONObject? {
        val body = get("https://api.deezer.com/search/artist?limit=10&q=" + Uri.encode(name)) ?: return null
        val arr = JSONObject(body).optJSONArray("data") ?: return null
        val want = Taste.normName(name)
        return (0 until arr.length()).map { arr.getJSONObject(it) }
            .filter { Taste.normName(it.str("name")) == want }
            .maxByOrNull { it.optInt("nb_fan") }
    }

    private suspend fun deezerRelated(id: Long): List<SimilarArtist> {
        if (id <= 0) return emptyList()
        val body = get("https://api.deezer.com/artist/$id/related?limit=25") ?: return emptyList()
        val arr = JSONObject(body).optJSONArray("data") ?: return emptyList()
        return (0 until arr.length()).map { arr.getJSONObject(it) }
            .map { SimilarArtist(it.str("name"), it.optInt("nb_fan"), photo(it, "picture_medium")) }
            .filter { it.name.isNotBlank() }
    }

    /** Deezer's photo URL, or null when it's their blank placeholder. */
    private fun photo(o: JSONObject, key: String): String? =
        o.str(key).takeIf { it.startsWith("http") && !it.contains("/artist//") }

    // ---------- plumbing ----------

    // await() (and the lookups above it suspend): the web version doesn't make the page wait for Wikipedia or Deezer.
    private suspend fun get(url: String): String? {
        val req = Request.Builder().url(url).header("User-Agent", UA).build()
        Server.http.newCall(req).await().use { r ->
            if (r.code == 404) return null
            if (!r.isSuccessful) throw Exception("HTTP ${r.code}")
            return r.body?.string()
        }
    }

    /** Plain text: no HTML tags, no runs of blank lines. */
    fun clean(s: String): String = s
        .replace(Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE), "\n")
        .replace(Regex("""<[^>]+>"""), "")
        .replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").replace("&nbsp;", " ")
        .replace(Regex("""\n{3,}"""), "\n\n")
        .trim()

    private fun toJson(a: ArtistAbout) = JSONObject()
        .put("bio", a.bio).put("source", a.source).put("link", a.link ?: "").put("fans", a.fans).put("picture", a.picture ?: "")
        .put("similar", JSONArray().apply { a.similar.forEach { put(JSONObject().put("name", it.name).put("fans", it.fans).put("picture", it.picture ?: "")) } })

    private fun fromJson(o: JSONObject): ArtistAbout? {
        val sim = o.optJSONArray("similar")
        val a = ArtistAbout(
            bio = o.str("bio"),
            source = o.str("source"),
            link = o.str("link").ifEmpty { null },
            fans = o.optInt("fans"),
            picture = o.str("picture").ifEmpty { null },
            similar = if (sim == null) emptyList() else (0 until sim.length()).map { sim.getJSONObject(it) }
                .map { SimilarArtist(it.str("name"), it.optInt("fans"), it.str("picture").ifEmpty { null }) },
        )
        return a.takeIf { it.bio.isNotEmpty() || it.similar.isNotEmpty() }
    }

    /** "19.2M fans". */
    fun fansText(n: Int): String = when {
        n >= 1_000_000 -> "%.1fM fans".format(n / 1_000_000f).replace(".0M", "M")
        n >= 1_000 -> "%.0fK fans".format(n / 1_000f)
        else -> "$n fans"
    }
}
