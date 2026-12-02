package com.andy.jellywave

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import com.andy.jellywave.ui.UiState
import kotlinx.coroutines.launch

// The same file is in the Android app (app/.../InternetRadio.kt) and the desktop app (core/src/desktopMain/.../InternetRadio.kt).

/**
 * Internet radio: stations from Radio Browser (radio-browser.info), the free, community-run directory of radio
 * streams that many players use (no key; it asks apps to name themselves and to tell it when a station is played,
 * which ranks the popular ones). A station plays like a podcast episode: a live stream, no seeking or blends.
 */
object RadioBrowser {
    data class Station(
        val id: String,
        val name: String,
        val url: String,
        val favicon: String,
        val tags: String,
        val country: String,
        val countryCode: String,
        val codec: String,
        val bitrate: Int,
        val homepage: String,
    ) {
        fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).put("url", url).put("favicon", favicon).put("tags", tags)
            .put("country", country).put("cc", countryCode).put("codec", codec).put("bitrate", bitrate).put("homepage", homepage)

        /** "house, techno • Germany • MP3 128 kbps". */
        val about: String get() = listOf(
            tags.split(',').map { it.trim() }.filter { it.isNotBlank() }.take(3).joinToString(", "),
            country,
            listOf(codec.uppercase(), if (bitrate > 0) "$bitrate kbps" else "").filter { it.isNotBlank() }.joinToString(" "),
        ).filter { it.isNotBlank() }.joinToString(" • ")

        companion object {
            fun fromJson(o: JSONObject) = Station(
                o.str("id"), o.str("name"), o.str("url"), o.str("favicon"), o.str("tags"), o.str("country"), o.str("cc"),
                o.str("codec"), o.optInt("bitrate"), o.str("homepage"),
            )
        }
    }

    private const val AGENT = "Sonicwave/1.0"
    private val fallback = listOf("de1.api.radio-browser.info", "fi1.api.radio-browser.info", "de2.api.radio-browser.info")
    @Volatile private var host: String? = null

    /** The directory's servers (it asks apps to pick one of them, not a fixed one). */
    private suspend fun hosts(): List<String> = runCatching {
        val req = Request.Builder().url("https://all.api.radio-browser.info/json/servers").header("User-Agent", AGENT).build()
        Server.http.newCall(req).await().use { r ->
            val a = JSONArray(r.body?.string() ?: "[]")
            (0 until a.length()).map { a.getJSONObject(it).str("name") }.filter { it.isNotBlank() }.distinct().shuffled()
        }
    }.getOrDefault(emptyList()).ifEmpty { fallback.shuffled() }

    // await(): the web version doesn't make the page wait for the directory. The server that worked last time is
    // asked first, and the list of servers only fetched when it doesn't answer.
    private suspend fun get(path: String): String {
        val tried = ArrayList<String>()
        var last: Exception? = null
        suspend fun attempt(h: String): String? {
            if (h in tried || tried.size >= 3) return null
            tried += h
            return try {
                val req = Request.Builder().url("https://$h$path").header("User-Agent", AGENT).build()
                Server.http.newCall(req).await().use { r ->
                    if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                    host = h
                    r.body?.string().orEmpty()
                }
            } catch (e: Exception) {
                last = e
                null
            }
        }
        host?.let { h -> attempt(h)?.let { return it } }
        for (h in hosts()) attempt(h)?.let { return it }
        throw IOException("Couldn't reach the radio directory", last)
    }

    private suspend fun stations(path: String): List<Station> = parse(get(path))

    /** Stations from the directory's JSON: only ones that worked when last checked. Plain JVM, so it's unit tested. */
    fun parse(json: String): List<Station> {
        val a = runCatching { JSONArray(json) }.getOrDefault(JSONArray())
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }
            .filter { it.optInt("lastcheckok", 1) == 1 }
            .mapNotNull { o ->
                val url = o.str("url_resolved").ifBlank { o.str("url") }
                if (url.isBlank() || o.str("name").isBlank()) null
                else Station(
                    id = o.str("stationuuid"), name = o.str("name").trim(), url = url, favicon = o.str("favicon"),
                    tags = o.str("tags"), country = o.str("country"), countryCode = o.str("countrycode"),
                    codec = o.str("codec"), bitrate = o.optInt("bitrate"), homepage = o.str("homepage"),
                )
            }
            .distinctBy { it.name.lowercase() + "|" + it.url }
    }

    private fun enc(s: String) = urlEnc(s)
    private const val LIST = "order=clickcount&reverse=true&hidebroken=true&limit=60"

    suspend fun popular(): List<Station> = withContext(Dispatchers.IO) { stations("/json/stations/topclick/60") }
    suspend fun mostLiked(): List<Station> = withContext(Dispatchers.IO) { stations("/json/stations/topvote/60") }
    suspend fun byTag(tag: String): List<Station> = withContext(Dispatchers.IO) { stations("/json/stations/bytagexact/${enc(tag)}?$LIST") }
    suspend fun byCountry(code: String): List<Station> = withContext(Dispatchers.IO) { stations("/json/stations/bycountrycodeexact/${enc(code)}?$LIST") }
    suspend fun search(q: String): List<Station> = withContext(Dispatchers.IO) { stations("/json/stations/search?name=${enc(q)}&$LIST") }

    /** Tells the directory a station was played (it asks for this; it's how it knows what's popular). */
    suspend fun clicked(id: String) = withContext(Dispatchers.IO) { runCatching { get("/json/url/${enc(id)}") }; Unit }

    /** A station as something the player can play. */
    fun track(s: Station): Track = Track(
        key = "radio:${s.id}",
        source = Source.PODCAST,
        title = s.name,
        artist = "Internet radio",
        album = s.country.ifBlank { "Radio" },
        albumKey = "radio:album:${s.id}",
        albumArtist = "",
        durationMs = 0,
        trackNo = 0,
        discNo = 1,
        year = 0,
        uri = s.url,
        art = s.favicon.ifBlank { null },
        notifArt = s.favicon.ifBlank { null },
        folder = "",
        path = "",
        gainDb = null,
        addedAt = 0,
        container = s.codec.lowercase(),
        genre = s.tags.substringBefore(',').trim(),
        genres = "",
    )

    fun isRadio(t: Track?) = t?.key?.startsWith("radio:") == true
}

/** Your radio stations: hearted and recently played (yours, each person their own). */
object RadioMine {
    /** Goes up when they change, so screens show the change. */
    var version by mutableIntStateOf(0)
        private set

    private fun read(name: String): List<RadioBrowser.Station> = runCatching {
        val a = JSONArray(Settings.prefs.getString(Servers.pk(name), "[]"))
        (0 until a.length()).map { RadioBrowser.Station.fromJson(a.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    private fun write(name: String, list: List<RadioBrowser.Station>) {
        Settings.prefs.edit().putString(Servers.pk(name), JSONArray().apply { list.forEach { put(it.toJson()) } }.toString()).apply()
        version++
    }

    fun favorites(): List<RadioBrowser.Station> = read("radio_favorites")
    fun recent(): List<RadioBrowser.Station> = read("radio_recent")
    fun isFavorite(id: String) = favorites().any { it.id == id }

    fun toggleFavorite(s: RadioBrowser.Station) {
        val f = favorites()
        write("radio_favorites", if (f.any { it.id == s.id }) f.filter { it.id != s.id } else listOf(s) + f)
    }

    /** Plays a station (and remembers it among the recent ones). */
    fun play(s: RadioBrowser.Station) {
        val t = RadioBrowser.track(s)
        Library.remember(listOf(t))
        PlayerUi.play(listOf(t))
        write("radio_recent", (listOf(s) + recent().filter { it.id != s.id }).take(20))
        UiState.scope.launch { RadioBrowser.clicked(s.id) }
    }
}
