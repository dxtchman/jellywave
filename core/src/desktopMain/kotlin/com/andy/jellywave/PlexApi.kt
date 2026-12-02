package com.andy.jellywave

import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * A Plex Media Server. Sign-in goes through plex.tv (a 4-letter code typed at plex.tv/link), which also lists the
 * user's servers and how to reach them. Songs are "tracks" (type 10) in the server's music libraries; the file to
 * stream is the track's first media part, kept in [Track.uri]. Plex has no favorites, so a song, album or artist
 * rated 4 stars or more counts as one, and hearting rates it 5 stars.
 */
class PlexApi(private val ns: String) : MediaServer {
    override val kind = ServerKind.PLEX
    override val transcodeExt = "mp3"

    private fun base() = Settings.server.trimEnd('/')
    private fun token() = Settings.token
    private fun wrap(raw: String) = if (ns.isEmpty() || raw.isEmpty()) raw else "$ns~$raw"
    private fun raw(id: String) = id.substringAfter('~')

    override fun authHeaders(): Map<String, String> = headers(Settings.token)

    private fun get(path: String): JSONObject {
        val req = Request.Builder().url(base() + path).apply { authHeaders().forEach { (k, v) -> header(k, v) } }.build()
        Server.http.newCall(req).execute().use { r ->
            if (r.code == 401) throw IOException("Plex sign-in expired. Sign in again in Settings.")
            if (!r.isSuccessful) throw IOException("Plex returned HTTP ${r.code}")
            val body = r.body?.string().orEmpty()
            return JSONObject(body.ifBlank { "{}" }).optJSONObject("MediaContainer") ?: JSONObject()
        }
    }

    private fun send(method: String, path: String) {
        val req = Request.Builder().url(base() + path).apply { authHeaders().forEach { (k, v) -> header(k, v) } }
            .method(method, if (method == "GET" || method == "DELETE") null else "".toRequestBody(null)).build()
        Server.http.newCall(req).execute().use { r -> if (!r.isSuccessful) throw IOException("Plex returned HTTP ${r.code}") }
    }

    private fun metadata(c: JSONObject): List<JSONObject> {
        val a = c.optJSONArray("Metadata") ?: return emptyList()
        return (0 until a.length()).map { a.getJSONObject(it) }
    }

    /** The keys of the server's music libraries. */
    private fun musicSections(): List<String> {
        val a = get("/library/sections").optJSONArray("Directory") ?: return emptyList()
        return (0 until a.length()).map { a.getJSONObject(it) }.filter { it.str("type") == "artist" }.map { it.str("key") }
    }

    /** Every item of one type (10 track, 9 album, 8 artist) in every music library, a page at a time. */
    private fun all(type: Int, extra: String = ""): List<JSONObject> {
        val out = ArrayList<JSONObject>()
        for (sec in musicSections()) {
            var start = 0
            while (true) {
                val c = get("/library/sections/$sec/all?type=$type$extra&X-Plex-Container-Start=$start&X-Plex-Container-Size=$PAGE")
                val items = metadata(c)
                out += items
                start += items.size
                val total = c.optInt("totalSize", c.optInt("size", 0))
                if (items.isEmpty() || start >= total) break
            }
        }
        return out
    }

    override suspend fun logout() {}

    // ---------- Library ----------

    override suspend fun fetchTracks(favorites: MutableSet<String>, progress: (List<Track>, Int) -> Unit): List<Track> = withContext(Dispatchers.IO) {
        // Tracks rarely carry genres; their albums do.
        val albums = runCatching { all(9) }.getOrDefault(emptyList()).associateBy { it.str("ratingKey") }
        val genres = albums.mapValues { (_, a) -> tags(a, "Genre") }
        all(10).map { j ->
            if (j.optDouble("userRating", 0.0) >= FAV_RATING) favorites += wrap(j.str("ratingKey"))
            parseTrack(j, ns, genres[j.str("parentRatingKey")].orEmpty(), albums[j.str("parentRatingKey")]?.optInt("year", 0) ?: 0)
        }
    }

    override suspend fun fetchAlbums(gains: MutableMap<String, Float>, favorites: MutableSet<String>) = withContext(Dispatchers.IO) {
        all(9).filter { it.optDouble("userRating", 0.0) >= FAV_RATING }.forEach { favorites += wrap(it.str("ratingKey")) }
    }

    override suspend fun playlists(): List<RemotePlaylist> = withContext(Dispatchers.IO) {
        metadata(get("/playlists?playlistType=audio")).map { j ->
            val img = j.str("composite").ifEmpty { j.str("thumb") }
            RemotePlaylist(wrap(j.str("ratingKey")), j.str("title"), j.optInt("leafCount", 0), if (img.isNotEmpty()) "plximg:$img" else null)
        }
    }

    override suspend fun playlistTracks(id: String): List<Track> = playlistEntries(id).map { it.first }

    override suspend fun playlistEntries(id: String): List<Pair<Track, String>> = withContext(Dispatchers.IO) {
        metadata(get("/playlists/${raw(id)}/items")).filter { it.str("type", "track") == "track" }
            .map { parseTrack(it, ns) to it.str("playlistItemID") }
    }

    private fun itemsUri(itemIds: List<String>) =
        urlEnc("server://${Settings.plexMachine}/com.plexapp.plugins.library/library/metadata/${itemIds.joinToString(",") { raw(it) }}")

    override suspend fun addToPlaylist(playlistId: String, itemIds: List<String>) = withContext(Dispatchers.IO) {
        itemIds.chunked(50).forEach { send("PUT", "/playlists/${raw(playlistId)}/items?uri=${itemsUri(it)}") }
    }

    override suspend fun removeFromPlaylist(playlistId: String, entryIds: List<String>) = withContext(Dispatchers.IO) {
        entryIds.forEach { send("DELETE", "/playlists/${raw(playlistId)}/items/$it") }
    }

    override suspend fun createPlaylist(name: String, itemIds: List<String>) = withContext(Dispatchers.IO) {
        if (itemIds.isEmpty()) throw IOException("Plex playlists need at least one song")
        send("POST", "/playlists?type=audio&smart=0&title=${urlEnc(name)}&uri=${itemsUri(itemIds)}")
    }

    private fun rate(ratingKey: String, favorite: Boolean) =
        send("PUT", "/:/rate?key=$ratingKey&identifier=com.plexapp.plugins.library&rating=${if (favorite) 10 else -1}")

    override suspend fun setFavorite(itemId: String, favorite: Boolean) = withContext(Dispatchers.IO) { rate(raw(itemId), favorite) }

    override suspend fun favoriteArtists(): List<String> = withContext(Dispatchers.IO) {
        all(8).filter { it.optDouble("userRating", 0.0) >= FAV_RATING }.map { it.str("title") }.filter { it.isNotBlank() }
    }

    private fun findArtist(name: String): JSONObject? {
        val want = Taste.normName(name)
        for (sec in musicSections()) {
            metadata(get("/library/sections/$sec/all?type=8&title=${urlEnc(name)}")).firstOrNull { Taste.normName(it.str("title")) == want }?.let { return it }
        }
        return null
    }

    override suspend fun setFavoriteArtist(name: String, favorite: Boolean) = withContext(Dispatchers.IO) {
        val a = findArtist(name) ?: throw IOException("Artist not found on Plex")
        rate(a.str("ratingKey"), favorite)
    }

    override suspend fun artistImages(): Map<String, String> = withContext(Dispatchers.IO) {
        all(8).filter { it.str("thumb").isNotEmpty() && it.str("title").isNotBlank() }
            .associate { it.str("title").lowercase() to "plximg:${it.str("thumb")}" }
    }

    override suspend fun artistItem(name: String): ServerArtist? {
        val a = findArtist(name) ?: return null
        val mbid = a.optJSONArray("Guid")?.let { g ->
            (0 until g.length()).map { g.getJSONObject(it).str("id") }.firstOrNull { it.startsWith("mbid://") }?.removePrefix("mbid://")
        }
        return ServerArtist(a.str("ratingKey"), a.str("title"), a.str("summary"), mbid)
    }

    override suspend fun similarArtists(artistId: String): List<String> =
        metadata(get("/library/metadata/$artistId")).firstOrNull()?.let { tags(it, "Similar") }.orEmpty()

    override suspend fun audiobooks(): List<Track> = emptyList()

    /** Every play the server remembers (Plex keeps a full history for the server's owner). */
    override suspend fun playHistory(): List<com.andy.jellywave.mix.Listen> = withContext(Dispatchers.IO) {
        val out = ArrayList<com.andy.jellywave.mix.Listen>()
        var start = 0
        while (true) {
            val req = Request.Builder().url(base() + "/status/sessions/history/all?sort=viewedAt:desc&X-Plex-Container-Start=$start&X-Plex-Container-Size=1000")
                .apply { authHeaders().forEach { (k, v) -> header(k, v) } }.build()
            val text = Server.http.newCall(req).execute().use { r -> if (!r.isSuccessful) throw IOException("Plex returned HTTP ${r.code}"); r.body?.string().orEmpty() }
            val page = com.andy.jellywave.mix.Importers.plexHistory(text)
            val size = JSONObject(text).optJSONObject("MediaContainer")?.optJSONArray("Metadata")?.length() ?: 0
            out += page
            start += size
            if (size < 1000) break
        }
        out
    }

    override suspend fun instantMix(itemId: String): List<Track> = withContext(Dispatchers.IO) {
        // Plex's sonically similar songs (needs Plex Pass sonic analysis). Without it: songs of the same genres.
        val sonic = runCatching {
            metadata(get("/library/metadata/${raw(itemId)}/nearest?limit=60&maxDistance=0.3")).filter { it.str("type") == "track" }.map { parseTrack(it, ns) }
        }.getOrDefault(emptyList())
        if (sonic.size >= 10) return@withContext sonic
        val seed = Library.remote.filter { it.id == itemId || it.albumKey == Server.albumKey(itemId) }
        val genres = seed.flatMap { (it.genres.ifEmpty { it.genre }).split('|') }.filter { it.isNotBlank() }.toSet()
        val artists = seed.map { it.artistOrAlbumArtist }.toSet()
        val pool = Library.remote.filter { t -> t.artistOrAlbumArtist in artists || (t.genres.ifEmpty { t.genre }).split('|').any { it in genres } }
        (seed.take(1) + (sonic + pool.shuffled()).distinctBy { it.key }.filter { it.key != seed.firstOrNull()?.key }).take(100)
    }

    override suspend fun lyrics(itemId: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            val m = metadata(get("/library/metadata/${raw(itemId)}")).firstOrNull() ?: return@runCatching null
            val streams = m.optJSONArray("Media")?.optJSONObject(0)?.optJSONArray("Part")?.optJSONObject(0)?.optJSONArray("Stream") ?: return@runCatching null
            val lyr = (0 until streams.length()).map { streams.getJSONObject(it) }.filter { it.optInt("streamType") == 4 && it.str("key").isNotEmpty() }
            // Timed lyrics first.
            val pick = lyr.firstOrNull { it.str("codec").equals("lrc", true) || it.str("format").equals("lrc", true) } ?: lyr.firstOrNull() ?: return@runCatching null
            val req = Request.Builder().url(base() + pick.str("key")).apply { authHeaders().forEach { (k, v) -> if (k != "Accept") header(k, v) } }.build()
            Server.http.newCall(req).execute().use { r -> if (r.isSuccessful) r.body?.string()?.ifBlank { null } else null }
        }.getOrNull()
    }

    // ---------- Plays ----------

    override suspend fun markPlayed(itemId: String, epochSec: Long) = withContext(Dispatchers.IO) {
        send("GET", "/:/scrobble?key=${raw(itemId)}&identifier=com.plexapp.plugins.library")
    }

    private fun timeline(itemId: String, state: String, posMs: Long) {
        if (!Server.signedIn || Settings.offline || privateSession()) return
        val id = raw(itemId)
        val dur = Library.get("plex:$itemId")?.durationMs ?: 0L
        runCatching { send("GET", "/:/timeline?ratingKey=$id&key=${urlEnc("/library/metadata/$id")}&state=$state&time=$posMs&duration=$dur") }
    }

    override fun reportStart(itemId: String) = timeline(itemId, "playing", 0)
    override fun reportProgress(itemId: String, posMs: Long, paused: Boolean) = timeline(itemId, if (paused) "paused" else "playing", posMs)
    override fun reportStop(itemId: String, posMs: Long) = timeline(itemId, "stopped", posMs)

    // Plex has nowhere to keep an app's own settings, so they stay on this phone (per server).
    override suspend fun getServerPref(key: String): String? = Settings.prefs.getString(Servers.pk("srvpref_$key"), null)

    override suspend fun setServerPref(key: String, value: String) {
        Settings.prefs.edit().putString(Servers.pk("srvpref_$key"), value).apply()
    }

    // ---------- URLs ----------

    override fun imageUrl(art: String, size: Int): String? {
        val path = art.removePrefix("plximg:").ifEmpty { return null }
        return "${base()}/photo/:/transcode?width=$size&height=$size&minSize=1&upscale=1&url=${urlEnc(path)}&X-Plex-Token=${token()}"
    }

    private fun direct(t: Track, extra: String = "") =
        if (t.uri.startsWith("/")) "${base()}${t.uri}?${extra}X-Plex-Token=${token()}" else transcode(t, 320)

    private fun transcode(t: Track, kbps: Int): String {
        val id = raw(t.id)
        // Each song and quality gets its own session, so pre-loading the next song doesn't stop the one playing.
        val session = "jw-$id-$kbps"
        return "${base()}$TRANSCODE_START?path=${urlEnc("/library/metadata/$id")}" +
            "&mediaIndex=0&partIndex=0&protocol=http&directPlay=0&directStream=0&hasMDE=1" +
            "&musicBitrate=$kbps&maxAudioBitrate=$kbps&session=$session&X-Plex-Session-Identifier=$session" +
            "&X-Plex-Product=Sonicwave&X-Plex-Platform=Android&X-Plex-Client-Identifier=${urlEnc(Settings.deviceId)}&X-Plex-Token=${token()}"
    }

    override fun streamUrl(t: Track): String {
        val q = Server.streamQuality()
        return if (q <= 0) direct(t) else transcode(t, q)
    }

    override fun castUrl(t: Track) = transcode(t, 320)
    override fun originalUrl(t: Track) = direct(t)
    override fun downloadUrl(t: Track) = direct(t, "download=1&")
    override fun transcodeDownloadUrl(t: Track, kbps: Int) = transcode(t, kbps)

    /**
     * When the saved address stops working (left home, or the home address changed), tries the server's other
     * addresses from sign-in and switches to one that answers. Returns true if it switched.
     */
    override suspend fun reconnect(): Boolean = withContext(Dispatchers.IO) {
        val acct = Servers.active() ?: return@withContext false
        val urls = acct.alt.split('\n').filter { it.isNotBlank() && it != acct.url }
        val ok = firstReachable(urls, acct.token) ?: return@withContext false
        Servers.update(acct.copy(url = ok))
        true
    }

    /** A Plex server the user can sign in to, from plex.tv. */
    data class Choice(val name: String, val machineId: String, val token: String, val owned: Boolean, val connections: List<Conn>)
    data class Conn(val uri: String, val local: Boolean, val relay: Boolean)

    companion object {
        private const val PAGE = 1000
        private const val FAV_RATING = 8.0
        private const val PLEX_TV = "https://plex.tv/api/v2"
        private const val TRANSCODE_START = "/music/:/transcode/universal/start.mp3"

        fun isTranscode(url: String) = url.contains(TRANSCODE_START)

        /**
         * Plex only converts a song for a session it has first been asked to decide about (otherwise it answers
         * 400), so this asks, with the same parameters, before the converted stream is fetched. Blocking.
         */
        fun prepareTranscode(url: String) {
            if (!isTranscode(url)) return
            runCatching {
                val req = Request.Builder().url(url.replace(TRANSCODE_START, "/music/:/transcode/universal/decision"))
                    .header("Accept", "application/json").build()
                Server.http.newCall(req).execute().close()
            }
        }

        fun headers(token: String?): Map<String, String> = buildMap {
            put("Accept", "application/json")
            put("X-Plex-Product", "Sonicwave")
            put("X-Plex-Version", "0.1")
            put("X-Plex-Platform", "Android")
            put("X-Plex-Device", "Android")
            put("X-Plex-Device-Name", (Build.MODEL ?: "Android"))
            put("X-Plex-Client-Identifier", Settings.deviceId)
            if (!token.isNullOrEmpty()) put("X-Plex-Token", token)
        }

        private fun plexTv(method: String, path: String, token: String? = null): String {
            val req = Request.Builder().url(PLEX_TV + path).apply { headers(token).forEach { (k, v) -> header(k, v) } }
                .method(method, if (method == "POST") "".toRequestBody(null) else null).build()
            return Server.http.newCall(req).execute().use { r ->
                if (r.code == 401) throw IOException("Plex didn't accept the sign-in")
                if (!r.isSuccessful) throw IOException("plex.tv returned HTTP ${r.code}")
                r.body?.string().orEmpty()
            }
        }

        /** Starts a sign-in. Returns (pin id, code); the user types the code at plex.tv/link. */
        suspend fun pinStart(): Pair<Long, String> = withContext(Dispatchers.IO) {
            val o = JSONObject(plexTv("POST", "/pins?strong=false"))
            o.getLong("id") to o.str("code")
        }

        /** The user's plex.tv token once they've entered the code, else null. */
        suspend fun pinPoll(id: Long): String? = withContext(Dispatchers.IO) {
            JSONObject(plexTv("GET", "/pins/$id")).str("authToken").ifEmpty { null }
        }

        /** The Plex servers this plex.tv account can use. */
        suspend fun servers(userToken: String): List<Choice> = withContext(Dispatchers.IO) {
            parseResources(JSONArray(plexTv("GET", "/resources?includeHttps=1&includeRelay=1", userToken)))
        }

        fun parseResources(arr: JSONArray): List<Choice> =
            (0 until arr.length()).map { arr.getJSONObject(it) }
                .filter { it.str("provides").split(',').contains("server") }
                .map { r ->
                    val cs = r.optJSONArray("connections") ?: JSONArray()
                    Choice(
                        name = r.str("name"),
                        machineId = r.str("clientIdentifier"),
                        token = r.str("accessToken"),
                        owned = r.optBoolean("owned"),
                        connections = (0 until cs.length()).map { cs.getJSONObject(it) }
                            .map { Conn(it.str("uri"), it.optBoolean("local"), it.optBoolean("relay")) }
                            .sortedBy { connOrder(it) },
                    )
                }

        /**
         * Which address to try first: the server's own direct remote address works at home and away, then home
         * addresses, then Plex's slow relay.
         */
        fun connOrder(c: Conn) = when {
            c.relay -> 3
            !c.local && c.uri.startsWith("https") -> 0
            c.local -> 1
            else -> 2
        }

        private val quick by lazy { Server.http.newBuilder().connectTimeout(4, TimeUnit.SECONDS).readTimeout(6, TimeUnit.SECONDS).build() }

        /** The first of [urls] (in order of preference) whose server answers, trying them all at once. */
        suspend fun firstReachable(urls: List<String>, token: String): String? = coroutineScope {
            val ok = urls.map { u ->
                async(Dispatchers.IO) {
                    runCatching {
                        val req = Request.Builder().url(u.trimEnd('/') + "/identity").apply { headers(token).forEach { (k, v) -> header(k, v) } }.build()
                        quick.newCall(req).execute().use { it.isSuccessful }
                    }.getOrDefault(false)
                }
            }.awaitAll()
            urls.filterIndexed { i, _ -> ok[i] }.firstOrNull()
        }

        /** Signs in to one of the user's servers. Returns the new account (not saved yet). */
        suspend fun connect(choice: Choice, userToken: String): ServerAccount = withContext(Dispatchers.IO) {
            val token = choice.token.ifEmpty { userToken }
            val urls = choice.connections.map { it.uri }
            val url = firstReachable(urls, token) ?: throw IOException("Couldn't reach ${choice.name}. Is it on, with remote access turned on?")
            val user = runCatching { JSONObject(plexTv("GET", "/user", userToken)) }.getOrDefault(JSONObject())
            ServerAccount(
                id = Servers.newId(),
                kind = ServerKind.PLEX,
                url = url.trimEnd('/'),
                userId = user.str("uuid").ifEmpty { user.str("id") }.ifEmpty { "plex" },
                userName = user.str("username").ifEmpty { user.str("title") },
                token = token,
                serverName = choice.name,
                ns = "p" + choice.machineId.filter { it.isLetterOrDigit() }.take(8),
                machineId = choice.machineId,
                alt = urls.joinToString("\n"),
            )
        }

        private fun tags(o: JSONObject, name: String): List<String> {
            val a = o.optJSONArray(name) ?: return emptyList()
            return (0 until a.length()).map { a.getJSONObject(it).str("tag") }.filter { it.isNotBlank() }
        }

        /** A song from Plex's JSON. Plain JVM code, so it's unit tested. */
        fun parseTrack(j: JSONObject, ns: String = "", albumGenres: List<String> = emptyList(), albumYear: Int = 0): Track {
            fun wrap(raw: String) = if (ns.isEmpty() || raw.isEmpty()) raw else "$ns~$raw"
            val id = j.str("ratingKey")
            val albumArtist = j.str("grandparentTitle")
            val artist = j.str("originalTitle").ifBlank { albumArtist }.ifBlank { "Unknown artist" }
            val album = j.str("parentTitle").ifBlank { "Unknown album" }
            val albumId = j.str("parentRatingKey")
            val thumb = j.str("parentThumb").ifEmpty { j.str("thumb") }
            val media = j.optJSONArray("Media")?.optJSONObject(0)
            val part = media?.optJSONArray("Part")?.optJSONObject(0)
            val genres = tags(j, "Genre").ifEmpty { albumGenres }
            return Track(
                key = "plex:${wrap(id)}",
                source = Source.JELLYFIN,
                title = j.str("title", "Unknown"),
                artist = artist,
                album = album,
                albumKey = if (albumId.isNotEmpty()) "plex:album:${wrap(albumId)}" else "plex:album:${album.lowercase()}|${albumArtist.lowercase()}",
                albumArtist = albumArtist,
                durationMs = j.optLong("duration", media?.optLong("duration", 0) ?: 0),
                trackNo = j.optInt("index", 0),
                discNo = j.optInt("parentIndex", 1).coerceAtLeast(1),
                year = j.optInt("parentYear", j.optInt("year", albumYear)),
                uri = part?.str("key").orEmpty(),
                art = if (thumb.isNotEmpty()) "plximg:$thumb" else null,
                notifArt = null,
                folder = "",
                path = "",
                gainDb = null,
                addedAt = j.optLong("addedAt", 0),
                container = (part?.str("container")?.ifEmpty { null } ?: media?.str("container").orEmpty()).lowercase(),
                genre = genres.firstOrNull().orEmpty(),
                genres = if (genres.size > 1) genres.joinToString("|") else "",
            )
        }
    }
}
