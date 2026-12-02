package com.andy.jellywave

import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * Jellyfin's REST API, and Emby's, which Jellyfin grew out of and still mostly matches. The differences: Emby
 * lives under /emby, signs in with the X-Emby-Authorization header and api_key in URLs, has no Quick Connect, and
 * its item ids are small numbers (so they're kept apart from other servers' with [ns]).
 */
class JellyfinApi(override val kind: ServerKind, private val ns: String = "") : MediaServer {
    private val emby = kind == ServerKind.EMBY
    private val prefix = kind.keyPrefix

    /**
     * Lower-quality Jellyfin streams and downloads are converted to Opus (gapless, better than MP3 at the same
     * bitrate). Emby's converter is surer with MP3.
     */
    override val transcodeExt: String = if (emby) "mp3" else "opus"
    override val hasRemoteDevices: Boolean get() = true

    /** Emby leaves out the file format and year unless asked. */
    private val fields = if (emby) "$TRACK_FIELDS,Container,ProductionYear" else TRACK_FIELDS

    private fun base() = apiBase(kind, Settings.server)
    private fun uid() = Settings.userId
    private fun key() = keyParam(kind)

    /** The id Sonicwave uses for a server id, and back. */
    private fun wrap(raw: String) = if (ns.isEmpty() || raw.isEmpty()) raw else "$ns~$raw"
    private fun raw(id: String) = id.substringAfter('~')
    private fun raws(ids: List<String>) = ids.joinToString(",") { raw(it) }

    override fun authHeaders(): Map<String, String> = headers(kind, Settings.token)

    private fun request(url: String) = Request.Builder().url(url).apply { authHeaders().forEach { (k, v) -> header(k, v) } }

    private suspend fun getJson(path: String): String {
        Server.http.newCall(request(base() + path).build()).await().use { r ->
            if (r.code == 401) throw IOException("${kind.label} sign-in expired. Sign in again in Settings.")
            if (!r.isSuccessful) throw IOException("${kind.label} returned HTTP ${r.code}")
            return r.body?.string() ?: ""
        }
    }

    private suspend fun getObj(path: String) = JSONObject(getJson(path))

    // The same, waiting in place, for the few calls that can't suspend (small ones: playback reports, an artist).
    private fun getJsonNow(path: String): String {
        Server.http.newCall(request(base() + path).build()).execute().use { r ->
            if (r.code == 401) throw IOException("${kind.label} sign-in expired. Sign in again in Settings.")
            if (!r.isSuccessful) throw IOException("${kind.label} returned HTTP ${r.code}")
            return r.body?.string() ?: ""
        }
    }

    private fun getObjNow(path: String) = JSONObject(getJsonNow(path))

    private fun sendNow(method: String, path: String, body: JSONObject? = null) {
        val rb = (body?.toString() ?: "").toRequestBody(JSON)
        val req = request(base() + path).method(method, if (method == "DELETE" && body == null) null else rb).build()
        Server.http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IOException("${kind.label} returned HTTP ${r.code}")
        }
    }

    private suspend fun send(method: String, path: String, body: JSONObject? = null) {
        val rb = (body?.toString() ?: "").toRequestBody(JSON)
        val req = request(base() + path).method(method, if (method == "DELETE" && body == null) null else rb).build()
        Server.http.newCall(req).await().use { r ->
            if (!r.isSuccessful) throw IOException("${kind.label} returned HTTP ${r.code}")
        }
    }

    override suspend fun logout() {
        if (Server.signedIn) withContext(Dispatchers.IO) { runCatching { send("POST", "/Sessions/Logout") } }
    }

    // ---------- Library ----------

    override suspend fun fetchTracks(favorites: MutableSet<String>, progress: (List<Track>, Int) -> Unit): List<Track> = withContext(Dispatchers.IO) {
        val out = ArrayList<Track>()
        // The server counts the whole library for the first page only (counting it again for every page doubled the time).
        fun page(start: Int, limit: Int = 1000) = "/Users/${uid()}/Items?IncludeItemTypes=Audio&Recursive=true&Fields=$fields" +
            "&EnableUserData=true&SortBy=SortName&SortOrder=Ascending&StartIndex=$start&Limit=$limit" + if (start > 0) "&EnableTotalRecordCount=false" else ""
        suspend fun take(o: JSONObject): Int {
            val items = o.optJSONArray("Items") ?: JSONArray()
            for (i in 0 until items.length()) {
                val j = items.getJSONObject(i)
                out += parseTrack(j, kind, ns)
                if (j.optJSONObject("UserData")?.optBoolean("IsFavorite") == true) favorites += wrap(j.str("Id"))
                // The web version reads them on the page's only thread: a breath every couple of hundred songs keeps
                // the screen moving and taps answered while a big library comes in.
                if (WebHost.isWeb && i % 200 == 199) kotlinx.coroutines.yield()
            }
            return items.length()
        }
        // A small first page: the first songs (and how many there are) are in within a moment, where a full one took
        // the server a couple of seconds.
        val first = getObj(page(0, 200))
        var start = take(first)
        val total = first.optInt("TotalRecordCount", 0)
        progress(out, total)
        // The rest four pages at a time: the server takes about a second for each, so asking one by one took ~30 s
        // for 30,000 songs. Each page is read as soon as it's in (while the ones after it still download), in order.
        while (start in 1 until total) {
            val starts = (0 until 4).map { start + it * 1000 }.filter { it < total }
            val got = kotlinx.coroutines.coroutineScope {
                val pages = starts.map { s -> async { getObj(page(s)) } }
                var n = 0
                for (p in pages) {
                    n += take(p.await())
                    progress(out, total)
                }
                n
            }
            if (got == 0) break
            start += got
        }
        out
    }

    private fun tracks(o: JSONObject): List<Track> {
        val items = o.optJSONArray("Items") ?: JSONArray()
        return (0 until items.length()).map { parseTrack(items.getJSONObject(it), kind, ns) }
    }

    override suspend fun playlists(): List<RemotePlaylist> = withContext(Dispatchers.IO) {
        val o = getObj("/Users/${uid()}/Items?IncludeItemTypes=Playlist&Recursive=true&Fields=ChildCount&SortBy=SortName")
        val items = o.optJSONArray("Items") ?: JSONArray()
        (0 until items.length()).map { items.getJSONObject(it) }
            .filter { it.str("MediaType", "Audio").let { m -> m == "Audio" || m.isEmpty() } }
            .map { j ->
                val tag = j.optJSONObject("ImageTags")?.str("Primary") ?: ""
                val id = j.str("Id")
                RemotePlaylist(wrap(id), j.str("Name"), j.optInt("ChildCount", 0), if (tag.isNotEmpty()) "jfimg:$id:$tag" else null)
            }
    }

    override suspend fun playlistTracks(id: String): List<Track> = withContext(Dispatchers.IO) {
        tracks(getObj("/Playlists/${raw(id)}/Items?UserId=${uid()}&Fields=$fields"))
    }

    override suspend fun playlistEntries(id: String): List<Pair<Track, String>> = withContext(Dispatchers.IO) {
        val o = getObj("/Playlists/${raw(id)}/Items?UserId=${uid()}&Fields=$fields")
        val items = o.optJSONArray("Items") ?: JSONArray()
        (0 until items.length()).map { items.getJSONObject(it) }.map { parseTrack(it, kind, ns) to it.str("PlaylistItemId") }
    }

    override suspend fun addToPlaylist(playlistId: String, itemIds: List<String>) = withContext(Dispatchers.IO) {
        itemIds.chunked(50).forEach { send("POST", "/Playlists/${raw(playlistId)}/Items?Ids=${raws(it)}&UserId=${uid()}") }
    }

    override suspend fun removeFromPlaylist(playlistId: String, entryIds: List<String>) = withContext(Dispatchers.IO) {
        send("DELETE", "/Playlists/${raw(playlistId)}/Items?EntryIds=${entryIds.joinToString(",")}")
    }

    override suspend fun createPlaylist(name: String, itemIds: List<String>) = withContext(Dispatchers.IO) {
        if (emby) {
            // Emby takes these as URL parameters, not a JSON body.
            send("POST", "/Playlists?Name=${urlEnc(name)}&Ids=${raws(itemIds)}&MediaType=Audio&UserId=${uid()}")
        } else {
            send("POST", "/Playlists", JSONObject().put("Name", name).put("Ids", JSONArray(itemIds.map { raw(it) })).put("UserId", uid()).put("MediaType", "Audio"))
        }
    }

    override suspend fun fetchAlbums(gains: MutableMap<String, Float>, favorites: MutableSet<String>) = withContext(Dispatchers.IO) {
        var start = 0
        while (true) {
            val o = getObj("/Users/${uid()}/Items?IncludeItemTypes=MusicAlbum&Recursive=true&EnableUserData=true&StartIndex=$start&Limit=1000")
            val items = o.optJSONArray("Items") ?: JSONArray()
            for (i in 0 until items.length()) {
                val j = items.getJSONObject(i)
                val id = wrap(j.str("Id"))
                if (j.has("NormalizationGain") && !j.isNull("NormalizationGain")) gains[id] = j.getDouble("NormalizationGain").toFloat()
                if (j.optJSONObject("UserData")?.optBoolean("IsFavorite") == true) favorites += id
            }
            start += items.length()
            if (items.length() == 0 || start >= o.optInt("TotalRecordCount", 0)) break
        }
    }

    override suspend fun markPlayed(itemId: String, epochSec: Long) = withContext(Dispatchers.IO) {
        val at = Instant.ofEpochSecond(epochSec)
        // Emby wants yyyyMMddHHmmss (UTC); Jellyfin an ISO date.
        val date = if (emby) DateTimeFormatter.ofPattern("yyyyMMddHHmmss").withZone(ZoneOffset.UTC).format(at) else at.toString()
        send("POST", "/Users/${uid()}/PlayedItems/${raw(itemId)}?DatePlayed=${urlEnc(date)}")
    }

    override suspend fun favoriteArtists(): List<String> = withContext(Dispatchers.IO) {
        val o = getObj("/Artists?UserId=${uid()}&IsFavorite=true&Limit=2000")
        val items = o.optJSONArray("Items") ?: JSONArray()
        (0 until items.length()).map { items.getJSONObject(it).str("Name") }.filter { it.isNotBlank() }
    }

    override suspend fun setFavoriteArtist(name: String, favorite: Boolean) = withContext(Dispatchers.IO) {
        val id = getObj("/Artists/${urlEnc(name)}?UserId=${uid()}").str("Id")
        if (id.isEmpty()) throw IOException("Artist not found on ${kind.label}")
        send(if (favorite) "POST" else "DELETE", "/Users/${uid()}/FavoriteItems/$id")
    }

    override suspend fun artistImages(): Map<String, String> = withContext(Dispatchers.IO) {
        val o = getObj("/Artists?UserId=${uid()}&EnableImageTypes=Primary&ImageTypeLimit=1&EnableUserData=false&Limit=5000")
        val items = o.optJSONArray("Items") ?: JSONArray()
        val out = HashMap<String, String>()
        for (i in 0 until items.length()) {
            val j = items.getJSONObject(i)
            val tag = j.optJSONObject("ImageTags")?.str("Primary").orEmpty()
            val name = j.str("Name")
            if (tag.isNotEmpty() && name.isNotBlank()) out[name.lowercase()] = "jfimg:${j.str("Id")}:$tag"
        }
        out
    }

    override suspend fun artistItem(name: String): ServerArtist? {
        val o = getObj("/Artists?UserId=${uid()}&SearchTerm=${urlEnc(name)}&Fields=Overview,ProviderIds&Limit=20&EnableImages=false")
        val items = o.optJSONArray("Items") ?: return null
        val want = Taste.normName(name)
        val a = (0 until items.length()).map { items.getJSONObject(it) }.firstOrNull { Taste.normName(it.str("Name")) == want } ?: return null
        return ServerArtist(
            a.str("Id"), a.str("Name"), a.str("Overview"),
            a.optJSONObject("ProviderIds")?.str("MusicBrainzArtist")?.ifEmpty { null },
        )
    }

    override suspend fun similarArtists(artistId: String): List<String> {
        // /Items/{id}/Similar works on both; Jellyfin's /Artists/{id}/Similar isn't in Emby.
        val o = getObj("/Items/$artistId/Similar?UserId=${uid()}&Limit=20")
        val items = o.optJSONArray("Items") ?: return emptyList()
        return (0 until items.length()).map { items.getJSONObject(it).str("Name") }.filter { it.isNotBlank() }
    }

    // Sonicwave's own per-user settings live in the user's display preferences on the server, so they follow the
    // user to other phones.
    private fun prefsPath() = "/DisplayPreferences/jellywave?userId=${uid()}&client=jellywave"

    override suspend fun getServerPref(key: String): String? = withContext(Dispatchers.IO) {
        val o = getObj(prefsPath())
        o.optJSONObject("CustomPrefs")?.takeIf { it.has(key) && !it.isNull(key) }?.optString(key)
    }

    override suspend fun setServerPref(key: String, value: String) = withContext(Dispatchers.IO) {
        val o = getObj(prefsPath())
        val custom = o.optJSONObject("CustomPrefs") ?: JSONObject()
        custom.put(key, value)
        o.put("CustomPrefs", custom)
        if (o.str("Client").isEmpty()) o.put("Client", "jellywave")
        if (emby && o.str("Id").isEmpty()) o.put("Id", "jellywave")
        send("POST", prefsPath(), o)
    }

    /**
     * Jellyfin and Emby keep how often and when you last played each song, not every play: each play is counted
     * at the last-played date.
     */
    override suspend fun playHistory(): List<com.andy.jellywave.mix.Listen> = withContext(Dispatchers.IO) {
        val out = ArrayList<com.andy.jellywave.mix.Listen>()
        var start = 0
        while (true) {
            val o = getObj("/Users/${uid()}/Items?IncludeItemTypes=Audio&Recursive=true&Filters=IsPlayed&EnableUserData=true&Fields=$fields&StartIndex=$start&Limit=1000")
            val items = o.optJSONArray("Items") ?: JSONArray()
            for (i in 0 until items.length()) {
                val j = items.getJSONObject(i)
                val ud = j.optJSONObject("UserData") ?: continue
                val count = ud.optInt("PlayCount", 0).coerceIn(0, 500)
                val at = runCatching { Instant.parse(ud.str("LastPlayedDate")).epochSecond }.recoverCatching { Instant.parse(ud.str("LastPlayedDate").take(19) + "Z").epochSecond }.getOrNull() ?: continue
                val t = parseTrack(j, kind, ns)
                repeat(count) { k ->
                    out += com.andy.jellywave.mix.Listen(at - k * 60L, t.durationMs, t.artistOrAlbumArtist, t.title, t.album, t.genre, t.key, kind.keyPrefix.let { if (it == "jf") "jellyfin" else it })
                }
            }
            start += items.length()
            if (items.length() == 0 || start >= o.optInt("TotalRecordCount", 0)) break
        }
        out
    }

    override suspend fun audiobooks(): List<Track> = withContext(Dispatchers.IO) {
        tracks(getObj("/Users/${uid()}/Items?IncludeItemTypes=AudioBook&Recursive=true&Fields=$fields&SortBy=SortName&Limit=3000"))
            .map { it.copy(genre = "Audiobook") }
    }

    override suspend fun instantMix(itemId: String): List<Track> = withContext(Dispatchers.IO) {
        tracks(getObj("/Items/${raw(itemId)}/InstantMix?UserId=${uid()}&Limit=100&Fields=$fields"))
    }

    override suspend fun setFavorite(itemId: String, favorite: Boolean) = withContext(Dispatchers.IO) {
        send(if (favorite) "POST" else "DELETE", "/Users/${uid()}/FavoriteItems/${raw(itemId)}")
    }

    override suspend fun lyrics(itemId: String): String? = withContext(Dispatchers.IO) {
        if (emby) return@withContext embyLyrics(raw(itemId))
        val text = try {
            getJson("/Audio/$itemId/Lyrics")
        } catch (e: IOException) {
            return@withContext null
        }
        lyricsToLrc(JSONObject(text))
    }

    /**
     * Emby keeps lyrics files as subtitle streams of the song. Asked for as JSON (it can't send .lrc back), they
     * come with each line's start time.
     */
    private fun embyLyrics(id: String): String? = runCatching {
        val o = getObjNow("/Users/${uid()}/Items/$id")
        val src = o.optJSONArray("MediaSources")?.optJSONObject(0) ?: return null
        val streams = src.optJSONArray("MediaStreams") ?: return null
        val sub = (0 until streams.length()).map { streams.getJSONObject(it) }.firstOrNull { it.str("Type") == "Subtitle" } ?: return null
        embyEventsToLrc(JSONObject(getJsonNow("/Videos/$id/${src.str("Id")}/Subtitles/${sub.optInt("Index")}/Stream.js").trimStart('\uFEFF')))
    }.getOrNull()

    // ---------- URLs ----------

    override fun imageUrl(art: String, size: Int): String? {
        val parts = art.removePrefix("jfimg:").split(':')
        val id = parts.getOrNull(0) ?: return null
        val tag = parts.getOrNull(1).orEmpty()
        return "${base()}/Items/$id/Images/Primary?maxHeight=$size&maxWidth=$size&quality=90" +
            (if (tag.isNotEmpty()) "&tag=$tag" else "") + "&${key()}=${Settings.token}"
    }

    private fun common() = "UserId=${uid()}&DeviceId=${urlEnc(Settings.deviceId)}&${key()}=${Settings.token}"

    override fun streamUrl(t: Track): String {
        val id = raw(t.id)
        val q = Server.streamQuality()
        return if (q <= 0) {
            "${base()}/Audio/$id/stream?static=true&${common()}"
        } else if (emby) {
            "${base()}/Audio/$id/universal?${common()}&MaxStreamingBitrate=${q * 1000}" +
                "&Container=$DIRECT_CONTAINERS&TranscodingContainer=mp3&TranscodingProtocol=http&AudioCodec=mp3&AudioBitRate=${q * 1000}"
        } else {
            "${base()}/Audio/$id/universal?${common()}&MaxStreamingBitrate=${q * 1000}" +
                "&Container=$DIRECT_CONTAINERS&$OPUS&AudioBitRate=${q * 1000}"
        }
    }

    override fun castUrl(t: Track) =
        "${base()}/Audio/${raw(t.id)}/universal?${common()}" +
            "&MaxStreamingBitrate=320000&Container=mp3&TranscodingContainer=mp3&TranscodingProtocol=http&AudioCodec=mp3"

    override fun originalUrl(t: Track) = "${base()}/Audio/${raw(t.id)}/stream?static=true&${key()}=${Settings.token}"

    override fun transcodeDownloadUrl(t: Track, kbps: Int) =
        if (emby) {
            // Emby refuses a converted file stream that names a DeviceId without a play session.
            "${base()}/Audio/${raw(t.id)}/stream.mp3?AudioCodec=mp3&AudioBitRate=${kbps * 1000}&api_key=${Settings.token}"
        } else {
            "${base()}/Audio/${raw(t.id)}/stream.$transcodeExt?static=false&audioCodec=$transcodeExt&audioBitRate=${kbps * 1000}&maxStreamingBitrate=${kbps * 1000}&${common()}"
        }

    override fun downloadUrl(t: Track) = "${base()}/Items/${raw(t.id)}/Download?${key()}=${Settings.token}"

    // ---------- Playback reporting (so plays show up on the server) ----------

    private fun playBody(itemId: String, posMs: Long, paused: Boolean) = JSONObject()
        .put("ItemId", raw(itemId))
        .put("PositionTicks", posMs * 10_000)
        .put("IsPaused", paused)
        .put("CanSeek", true)
        .put("PlayMethod", if (Server.streamQuality() > 0) "Transcode" else "DirectStream")
        .apply { if (emby) put("PlaySessionId", session(itemId)) }

    /** Emby turns play reports down without a play session id. */
    private fun session(itemId: String) = "jw-${Settings.deviceId.take(8)}-${raw(itemId)}"

    private fun reporting() = Server.signedIn && !Settings.offline && !privateSession()

    /** Sends a playback report. The web version doesn't wait for the answer (it froze the page for each round trip). */
    private fun report(path: String, body: JSONObject) {
        if (WebHost.isWeb) reports.launch { runCatching { send("POST", path, body) } }
        else runCatching { sendNow("POST", path, body) }
    }
    private val reports by lazy { kotlinx.coroutines.MainScope() }

    override fun reportStart(itemId: String) {
        if (reporting()) report("/Sessions/Playing", playBody(itemId, 0, false))
    }

    override fun reportProgress(itemId: String, posMs: Long, paused: Boolean) {
        if (reporting()) report("/Sessions/Playing/Progress", playBody(itemId, posMs, paused).put("EventName", "timeupdate"))
    }

    override fun reportStop(itemId: String, posMs: Long) {
        if (reporting()) report("/Sessions/Playing/Stopped", JSONObject().put("ItemId", raw(itemId)).put("PositionTicks", posMs * 10_000).apply { if (emby) put("PlaySessionId", session(itemId)) })
    }

    companion object {
        private val JSON = "application/json".toMediaType()
        private const val VERSION = "0.1"
        private const val TRACK_FIELDS = "DateCreated,Genres,ParentId"
        private const val OPUS = "TranscodingContainer=opus&TranscodingProtocol=http&AudioCodec=opus"
        /** Files already small enough are played as they are when they're in one of these formats. */
        private const val DIRECT_CONTAINERS = "opus,ogg,mp3,aac"

        /** Where the API lives: Emby serves it under /emby (unless the address already says so). */
        fun apiBase(kind: ServerKind, server: String): String {
            val b = server.trimEnd('/')
            return if (kind == ServerKind.EMBY && !b.endsWith("/emby", ignoreCase = true)) "$b/emby" else b
        }

        /**
         * The query parameter that carries the sign-in token in stream, image and download URLs. Jellyfin 10.11+
         * ignores the old `api_key` unless EnableLegacyAuthorization is on; Emby only knows `api_key`.
         */
        fun keyParam(kind: ServerKind) = if (kind == ServerKind.EMBY) "api_key" else "ApiKey"

        fun authValue(token: String?): String {
            val device = (Build.MODEL ?: "Android").replace("\"", "")
            var h = "MediaBrowser Client=\"Sonicwave\", Device=\"$device\", DeviceId=\"${Settings.deviceId}\", Version=\"$VERSION\""
            if (!token.isNullOrEmpty()) h += ", Token=\"$token\""
            return h
        }

        fun headers(kind: ServerKind, token: String?): Map<String, String> =
            if (kind == ServerKind.EMBY) {
                buildMap {
                    put("X-Emby-Authorization", authValue(token))
                    if (!token.isNullOrEmpty()) put("X-Emby-Token", token)
                }
            } else {
                mapOf("Authorization" to authValue(token))
            }

        private fun post(kind: ServerKind, url: String, body: JSONObject?, token: String? = null): JSONObject {
            val b = Request.Builder().url(url).apply { headers(kind, token).forEach { (k, v) -> header(k, v) } }
            if (body != null) b.post(body.toString().toRequestBody(JSON))
            return Server.http.newCall(b.build()).execute().use { r ->
                if (r.code == 401) throw IOException("Wrong username or password")
                if (!r.isSuccessful) throw IOException("Server returned HTTP ${r.code}")
                JSONObject(r.body?.string()?.ifBlank { null } ?: "{}")
            }
        }

        /** Signs in with a password. Returns the new account (not saved yet). */
        suspend fun login(kind: ServerKind, server: String, user: String, pass: String): ServerAccount = withContext(Dispatchers.IO) {
            val url = ServerAddress.normalize(server)
            val json = post(kind, "${apiBase(kind, url)}/Users/AuthenticateByName", JSONObject().put("Username", user).put("Pw", pass).put("Password", pass))
            account(kind, url, json, user)
        }

        private fun account(kind: ServerKind, url: String, json: JSONObject, fallbackName: String): ServerAccount {
            val token = json.str("AccessToken")
            val u = json.getJSONObject("User")
            val info = runCatching {
                Server.http.newCall(Request.Builder().url("${apiBase(kind, url)}/System/Info/Public").build()).execute().use { r -> JSONObject(r.body?.string() ?: "{}") }
            }.getOrDefault(JSONObject())
            val serverId = info.str("Id").ifEmpty { json.str("ServerId") }
            return ServerAccount(
                id = Servers.newId(),
                kind = kind,
                url = url,
                userId = u.str("Id"),
                userName = u.str("Name", fallbackName),
                token = token,
                serverName = info.str("ServerName"),
                ns = if (kind == ServerKind.EMBY) "e" + serverId.filter { it.isLetterOrDigit() }.take(8).ifEmpty { url.hashCode().toUInt().toString(36) } else "",
            )
        }

        // ---------- Jellyfin Quick Connect: sign in with a 6-digit code instead of a password ----------

        /** Returns (secret, code). The code is typed into Jellyfin on a device that's already signed in. */
        suspend fun quickConnectStart(server: String): Pair<String, String> = withContext(Dispatchers.IO) {
            val url = ServerAddress.normalize(server)
            fun req(post: Boolean) = Request.Builder().url("$url/QuickConnect/Initiate").header("Authorization", authValue(null))
                .apply { if (post) post("".toRequestBody(JSON)) }.build()
            var r = Server.http.newCall(req(true)).execute()
            if (r.code == 405 || r.code == 404) {
                r.close()
                r = Server.http.newCall(req(false)).execute()
            }
            r.use {
                if (it.code == 401) throw IOException("Quick Connect is turned off on this server")
                if (!it.isSuccessful) throw IOException("Server returned HTTP ${it.code}")
                val o = JSONObject(it.body?.string() ?: "{}")
                o.str("Secret") to o.str("Code")
            }
        }

        suspend fun quickConnectPoll(server: String, secret: String): Boolean = withContext(Dispatchers.IO) {
            val req = Request.Builder().url("${ServerAddress.normalize(server)}/QuickConnect/Connect?secret=${urlEnc(secret)}").header("Authorization", authValue(null)).build()
            Server.http.newCall(req).execute().use { r ->
                if (!r.isSuccessful) throw IOException("Server returned HTTP ${r.code}")
                JSONObject(r.body?.string() ?: "{}").optBoolean("Authenticated")
            }
        }

        /**
         * Web version inside Jellyfin: signs in as whoever is signed in to Jellyfin's own page in this browser, with
         * [token] (that page's): a Quick Connect code approved with it, so this app gets a sign-in of its own.
         */
        suspend fun fromHostLogin(server: String, token: String): ServerAccount {
            val (secret, code) = quickConnectStart(server)
            withContext(Dispatchers.IO) {
                val req = Request.Builder().url("${ServerAddress.normalize(server)}/QuickConnect/Authorize?code=${urlEnc(code)}")
                    .header("Authorization", "MediaBrowser Token=\"$token\"").post("".toRequestBody(JSON)).build()
                Server.http.newCall(req).execute().use { r -> if (!r.isSuccessful) throw IOException("Server returned HTTP ${r.code}") }
            }
            return quickConnectFinish(server, secret)
        }

        suspend fun quickConnectFinish(server: String, secret: String): ServerAccount = withContext(Dispatchers.IO) {
            val url = ServerAddress.normalize(server)
            val json = post(ServerKind.JELLYFIN, "$url/Users/AuthenticateWithQuickConnect", JSONObject().put("Secret", secret))
            account(ServerKind.JELLYFIN, url, json, "")
        }

        /** A song from the server's JSON. Plain JVM code, so it's unit tested. */
        fun parseTrack(j: JSONObject, kind: ServerKind = ServerKind.JELLYFIN, ns: String = ""): Track {
            fun wrap(raw: String) = if (ns.isEmpty() || raw.isEmpty()) raw else "$ns~$raw"
            val p = kind.keyPrefix
            val id = j.str("Id")
            val artistsArr = j.optJSONArray("Artists")
            val artists = if (artistsArr != null) (0 until artistsArr.length()).map { artistsArr.optString(it) }.filter { it.isNotBlank() } else emptyList()
            val albumArtist = j.str("AlbumArtist")
            val artist = artists.joinToString(", ").ifBlank { albumArtist.ifBlank { "Unknown artist" } }
            val album = j.str("Album").ifBlank { "Unknown album" }
            val albumId = j.str("AlbumId")
            val albumTag = j.str("AlbumPrimaryImageTag")
            val ownTag = j.optJSONObject("ImageTags")?.str("Primary") ?: ""
            val art = when {
                albumId.isNotEmpty() && albumTag.isNotEmpty() -> "jfimg:$albumId:$albumTag"
                ownTag.isNotEmpty() -> "jfimg:$id:$ownTag"
                albumId.isNotEmpty() -> "jfimg:$albumId:"
                else -> null
            }
            val gain = if (j.has("NormalizationGain") && !j.isNull("NormalizationGain")) j.getDouble("NormalizationGain").toFloat() else null
            val genres = j.optJSONArray("Genres")
            return Track(
                key = "$p:${wrap(id)}",
                source = Source.JELLYFIN,
                title = j.str("Name", "Unknown"),
                artist = artist,
                album = album,
                albumKey = if (albumId.isNotEmpty()) "$p:album:${wrap(albumId)}" else "$p:album:${album.lowercase()}|${albumArtist.lowercase()}",
                albumArtist = albumArtist,
                durationMs = j.optLong("RunTimeTicks", 0) / 10_000,
                trackNo = j.optInt("IndexNumber", 0),
                discNo = j.optInt("ParentIndexNumber", 1).coerceAtLeast(1),
                year = j.optInt("ProductionYear", 0),
                uri = id,
                art = art,
                notifArt = null,
                folder = "",
                path = "",
                gainDb = gain,
                addedAt = parseDate(j.str("DateCreated")),
                container = j.str("Container").substringBefore(',').lowercase(),
                genre = if (genres != null && genres.length() > 0) genres.optString(0) else "",
                genres = if (genres != null && genres.length() > 1) (0 until genres.length()).joinToString("|") { genres.optString(it) } else "",
            )
        }

        private fun parseDate(s: String): Long = try {
            if (s.isEmpty()) 0 else Instant.parse(s).epochSecond
        } catch (e: Exception) {
            // Emby sends 7 fraction digits with no Z sometimes; fall back to the date and time part.
            runCatching { Instant.parse(s.take(19) + "Z").epochSecond }.getOrDefault(0)
        }

        /** Emby's subtitle JSON ({"TrackEvents":[{"Text","StartPositionTicks"}]}) as LRC text, or null. */
        fun embyEventsToLrc(o: JSONObject): String? {
            val ev = o.optJSONArray("TrackEvents") ?: return null
            val lines = JSONArray()
            for (i in 0 until ev.length()) {
                val e = ev.getJSONObject(i)
                lines.put(JSONObject().put("Text", e.str("Text")).apply { if (e.has("StartPositionTicks")) put("Start", e.getLong("StartPositionTicks")) })
            }
            return lyricsToLrc(JSONObject().put("Lyrics", lines))
        }

        /** Jellyfin's lyrics JSON as LRC text (word cues written as <mm:ss.xx> before each word), or null. */
        fun lyricsToLrc(o: JSONObject): String? {
            val lines = o.optJSONArray("Lyrics") ?: return null
            val sb = StringBuilder()
            fun stamp(ticks: Long): String { val ms = ticks / 10_000; return "%02d:%02d.%02d".format(ms / 60000, (ms / 1000) % 60, (ms % 1000) / 10) }
            for (i in 0 until lines.length()) {
                val l = lines.getJSONObject(i)
                var t = l.str("Text")
                if (l.has("Start") && !l.isNull("Start")) sb.append("[").append(stamp(l.getLong("Start"))).append("]")
                val cues = l.optJSONArray("Cues")
                if (cues != null && cues.length() > 0) {
                    val marks = (0 until cues.length()).map { cues.getJSONObject(it) }
                        .filter { it.has("Start") && !it.isNull("Start") }
                        .map { it.optInt("Position").coerceIn(0, t.length) to it.getLong("Start") }
                        .distinctBy { it.first }.sortedByDescending { it.first }
                    val b = StringBuilder(t)
                    marks.forEach { (pos, start) -> b.insert(pos, "<${stamp(start)}>") }
                    t = b.toString()
                }
                sb.append(t).append('\n')
            }
            return sb.toString().ifBlank { null }
        }
    }
}
