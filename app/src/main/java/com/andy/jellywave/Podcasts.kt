package com.andy.jellywave

import android.net.Uri
import android.util.Xml
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Locale

data class Podcast(val feed: String, val title: String, val author: String, val art: String?)

/** Podcasts: search, subscribe, and episode lists from each show's RSS feed. Episodes stream. */
object Podcasts {
    var subs by mutableStateOf(listOf<Podcast>())
        private set
    /** feed -> episodes, newest first */
    var episodes by mutableStateOf(mapOf<String, List<Track>>())
        private set

    private fun file() = File(Library.app.filesDir, Servers.pk("podcasts.json"))

    fun init() {
        try {
            val o = JSONObject(file().readText())
            val s = o.getJSONArray("subs")
            subs = (0 until s.length()).map { s.getJSONObject(it) }.map { Podcast(it.str("feed"), it.str("title"), it.str("author"), it.str("art").ifEmpty { null }) }
            val eps = o.getJSONObject("episodes")
            episodes = eps.keys().asSequence().associateWith { k -> eps.getJSONArray(k).let { a -> (0 until a.length()).map { Track.fromJson(a.getJSONObject(it)) } } }
            Library.remember(episodes.values.flatten())
        } catch (e: Exception) {
        }
    }

    private fun save() {
        val s = JSONArray()
        subs.forEach { s.put(JSONObject().put("feed", it.feed).put("title", it.title).put("author", it.author).put("art", it.art ?: "")) }
        val eps = JSONObject()
        episodes.forEach { (k, v) -> eps.put(k, JSONArray().apply { v.take(300).forEach { put(it.toJson()) } }) }
        runCatching { file().writeText(JSONObject().put("subs", s).put("episodes", eps).toString()) }
    }

    suspend fun search(q: String): List<Podcast> = withContext(Dispatchers.IO) {
        val req = Request.Builder().url("https://itunes.apple.com/search?media=podcast&limit=30&term=${Uri.encode(q)}").build()
        val body = Server.http.newCall(req).execute().use { it.body?.string() } ?: "{}"
        val r = JSONObject(body).optJSONArray("results") ?: JSONArray()
        (0 until r.length()).map { r.getJSONObject(it) }.filter { it.str("feedUrl").isNotEmpty() }
            .map { Podcast(it.str("feedUrl"), it.str("collectionName"), it.str("artistName"), it.str("artworkUrl600").ifEmpty { it.str("artworkUrl100") }.ifEmpty { null }) }
    }

    fun isSubscribed(feed: String) = subs.any { it.feed == feed }

    suspend fun subscribe(p: Podcast) {
        if (!isSubscribed(p.feed)) subs = subs + p
        refresh(p.feed)
        save()
    }

    fun unsubscribe(feed: String) {
        subs = subs.filter { it.feed != feed }
        episodes = episodes - feed
        save()
    }

    suspend fun refreshAll() {
        subs.forEach { runCatching { refresh(it.feed) } }
        save()
    }

    suspend fun refresh(feed: String): List<Track> {
        val eps = fetch(feed)
        Library.remember(eps)
        withContext(Dispatchers.Main) { episodes = episodes + (feed to eps) }
        save()
        return eps
    }

    private fun sha1(s: String) = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }.take(24)

    private val dateFormats = listOf("EEE, dd MMM yyyy HH:mm:ss Z", "EEE, d MMM yyyy HH:mm:ss Z", "EEE, dd MMM yyyy HH:mm Z", "dd MMM yyyy HH:mm:ss Z")

    private fun parseDate(s: String): Long {
        for (f in dateFormats) runCatching { return SimpleDateFormat(f, Locale.US).parse(s.trim())!!.time / 1000 }
        return 0
    }

    private fun parseDuration(s: String): Long {
        val p = s.trim().split(':').mapNotNull { it.toDoubleOrNull() }
        return when (p.size) {
            3 -> ((p[0] * 3600 + p[1] * 60 + p[2]) * 1000).toLong()
            2 -> ((p[0] * 60 + p[1]) * 1000).toLong()
            1 -> (p[0] * 1000).toLong()
            else -> 0
        }
    }

    private suspend fun fetch(feed: String): List<Track> = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(feed).header("User-Agent", "Sonicwave").build()
        Server.http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw Exception("HTTP ${r.code}")
            val parser = Xml.newPullParser()
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            parser.setInput(r.body!!.byteStream(), null)
            var showTitle = ""
            var showArt: String? = null
            var showAuthor = ""
            val out = ArrayList<Track>()
            var inItem = false
            var title = ""; var url = ""; var date = 0L; var dur = 0L; var art: String? = null; var guid = ""
            var tag = ""
            while (parser.next() != XmlPullParser.END_DOCUMENT) {
                when (parser.eventType) {
                    XmlPullParser.START_TAG -> {
                        tag = parser.name
                        when (tag) {
                            "item" -> { inItem = true; title = ""; url = ""; date = 0; dur = 0; art = null; guid = "" }
                            "enclosure" -> if (inItem) url = parser.getAttributeValue(null, "url") ?: url
                            "itunes:image" -> parser.getAttributeValue(null, "href")?.let { if (inItem) art = it else if (showArt == null) showArt = it }
                        }
                    }
                    XmlPullParser.TEXT -> {
                        val t = parser.text ?: ""
                        if (t.isBlank()) continue
                        if (inItem) when (tag) {
                            "title" -> title += t
                            "pubDate" -> date = parseDate(t)
                            "itunes:duration" -> dur = parseDuration(t)
                            "guid" -> guid += t
                        } else when (tag) {
                            "title" -> if (showTitle.isEmpty()) showTitle = t.trim()
                            "itunes:author" -> if (showAuthor.isEmpty()) showAuthor = t.trim()
                            "url" -> if (showArt == null) showArt = t.trim()
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        if (parser.name == "item") {
                            inItem = false
                            if (url.isNotEmpty()) {
                                val key = "pod:" + sha1(guid.ifBlank { url })
                                out += Track(
                                    key = key, source = Source.PODCAST, title = title.trim().ifEmpty { "Episode" },
                                    artist = showTitle.ifEmpty { showAuthor }, album = showTitle, albumKey = "pod:show:" + sha1(feed),
                                    albumArtist = showAuthor, durationMs = dur, trackNo = 0, discNo = 1, year = 0, uri = url,
                                    art = art ?: showArt, notifArt = art ?: showArt, folder = feed, path = "", gainDb = null,
                                    addedAt = date, container = "mp3", genre = "Podcast",
                                )
                            }
                        }
                        tag = ""
                    }
                }
            }
            out.sortedByDescending { it.addedAt }
        }
    }
}
