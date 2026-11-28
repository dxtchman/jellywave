package com.andy.jellywave

import android.content.Context
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.time.Instant
import java.util.concurrent.TimeUnit

/** Talks to the Jellyfin server's REST API. */
object Jellyfin {
    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .build()

    private val jsonType = "application/json".toMediaType()
    private const val VERSION = "0.1"
    private const val TRACK_FIELDS = "DateCreated,Genres,ParentId"

    /**
     * Lower-quality streams and downloads are converted to Opus (an Ogg Opus file, which Jellyfin calls the
     * "opus" container, as its web player does): it sounds better than MP3 at the same bitrate, and the file
     * records the encoder delay, so albums stay gapless (MP3 streams add gaps).
     */
    const val TRANSCODE_EXT = "opus"
    private const val OPUS = "TranscodingContainer=opus&TranscodingProtocol=http&AudioCodec=opus"
    /** Files already small enough are played as they are when they're in one of these formats. */
    private const val DIRECT_CONTAINERS = "opus,ogg,mp3,aac"

    val signedIn: Boolean get() = Settings.token.isNotEmpty() && Settings.server.isNotEmpty() && Settings.userId.isNotEmpty()

    private fun base() = Settings.server.trimEnd('/')
    private fun uid() = Settings.userId
    private fun enc(s: String) = Uri.encode(s)

    /**
     * The query parameter that carries the sign-in token in stream, image and download URLs.
     * Jellyfin 10.11+ ignores the old `api_key` unless EnableLegacyAuthorization is on (it's off by default).
     */
    private const val KEY = "ApiKey"

    /** The Authorization header value for this device, with the sign-in token. */
    fun authHeader(): String = auth()

    private fun auth(token: String? = Settings.token): String {
        val device = (Build.MODEL ?: "Android").replace("\"", "")
        var h = "MediaBrowser Client=\"Jellywave\", Device=\"$device\", DeviceId=\"${Settings.deviceId}\", Version=\"$VERSION\""
        if (!token.isNullOrEmpty()) h += ", Token=\"$token\""
        return h
    }

    private fun request(url: String, token: String? = Settings.token): Request.Builder {
        val a = auth(token)
        return Request.Builder().url(url).header("Authorization", a)
    }

    private fun getJson(path: String): String {
        http.newCall(request(base() + path).build()).execute().use { r ->
            if (r.code == 401) throw IOException("Jellyfin sign-in expired. Sign in again in Settings.")
            if (!r.isSuccessful) throw IOException("Jellyfin returned HTTP ${r.code}")
            return r.body?.string() ?: ""
        }
    }

    private fun getObj(path: String) = JSONObject(getJson(path))

    private fun send(method: String, path: String, body: JSONObject? = null) {
        val rb = (body?.toString() ?: "").toRequestBody(jsonType)
        val req = request(base() + path).method(method, if (method == "DELETE" && body == null) null else rb).build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IOException("Jellyfin returned HTTP ${r.code}")
        }
    }

    fun normalize(server: String): String = ServerAddress.normalize(server)

    /** Signs in and saves the token. Returns the user's display name. */
    suspend fun login(server: String, user: String, pass: String): String = withContext(Dispatchers.IO) {
        val url = normalize(server)
        val body = JSONObject().put("Username", user).put("Pw", pass).toString().toRequestBody(jsonType)
        val req = request("$url/Users/AuthenticateByName", token = null).post(body).build()
        val json = http.newCall(req).execute().use { r ->
            if (r.code == 401) throw IOException("Wrong username or password")
            if (!r.isSuccessful) throw IOException("Server returned HTTP ${r.code}")
            JSONObject(r.body?.string() ?: "{}")
        }
        finishLogin(url, json, user)
    }

    private suspend fun finishLogin(url: String, json: JSONObject, fallbackName: String): String {
        val token = json.str("AccessToken")
        val u = json.getJSONObject("User")
        val name = u.str("Name", fallbackName)
        val id = u.str("Id")
        val serverName = runCatching {
            http.newCall(request("$url/System/Info/Public", null).build()).execute().use { r -> JSONObject(r.body?.string() ?: "{}").str("ServerName") }
        }.getOrDefault("")
        withContext(Dispatchers.Main) {
            Settings.server = url
            Settings.token = token
            Settings.userId = id
            Settings.userName = name
            Settings.serverName = serverName
        }
        return name
    }

    // ---------- Quick Connect: sign in with a 6-digit code instead of a password ----------

    /** Returns (secret, code). The code is typed into Jellyfin on a device that's already signed in. */
    suspend fun quickConnectStart(server: String): Pair<String, String> = withContext(Dispatchers.IO) {
        val url = normalize(server)
        var r = http.newCall(request("$url/QuickConnect/Initiate", null).post("".toRequestBody(jsonType)).build()).execute()
        if (r.code == 405 || r.code == 404) {
            r.close()
            r = http.newCall(request("$url/QuickConnect/Initiate", null).build()).execute()
        }
        r.use {
            if (it.code == 401) throw IOException("Quick Connect is turned off on this server")
            if (!it.isSuccessful) throw IOException("Server returned HTTP ${it.code}")
            val o = JSONObject(it.body?.string() ?: "{}")
            o.str("Secret") to o.str("Code")
        }
    }

    suspend fun quickConnectPoll(server: String, secret: String): Boolean = withContext(Dispatchers.IO) {
        http.newCall(request("${normalize(server)}/QuickConnect/Connect?secret=${enc(secret)}", null).build()).execute().use { r ->
            if (!r.isSuccessful) throw IOException("Server returned HTTP ${r.code}")
            JSONObject(r.body?.string() ?: "{}").optBoolean("Authenticated")
        }
    }

    suspend fun quickConnectFinish(server: String, secret: String): String = withContext(Dispatchers.IO) {
        val url = normalize(server)
        val body = JSONObject().put("Secret", secret).toString().toRequestBody(jsonType)
        val json = http.newCall(request("$url/Users/AuthenticateWithQuickConnect", null).post(body).build()).execute().use { r ->
            if (!r.isSuccessful) throw IOException("Server returned HTTP ${r.code}")
            JSONObject(r.body?.string() ?: "{}")
        }
        finishLogin(url, json, "")
    }

    suspend fun logout() {
        val wasSignedIn = signedIn
        if (wasSignedIn) withContext(Dispatchers.IO) { runCatching { send("POST", "/Sessions/Logout") } }
        withContext(Dispatchers.Main) {
            Settings.token = ""
            Settings.userId = ""
        }
    }

    // ---------- Library ----------

    /** Every song on the server. Fills favorites with the ids the user has hearted. */
    suspend fun fetchTracks(favorites: MutableSet<String>): List<Track> = withContext(Dispatchers.IO) {
        val out = ArrayList<Track>()
        var start = 0
        while (true) {
            val o = getObj(
                "/Users/${uid()}/Items?IncludeItemTypes=Audio&Recursive=true&Fields=$TRACK_FIELDS" +
                    "&EnableUserData=true&SortBy=SortName&SortOrder=Ascending&StartIndex=$start&Limit=1000"
            )
            val items = o.optJSONArray("Items") ?: JSONArray()
            for (i in 0 until items.length()) {
                val j = items.getJSONObject(i)
                out += parseTrack(j)
                if (j.optJSONObject("UserData")?.optBoolean("IsFavorite") == true) favorites += j.str("Id")
            }
            start += items.length()
            val total = o.optInt("TotalRecordCount", 0)
            if (items.length() == 0 || start >= total) break
        }
        out
    }

    fun parseTrack(j: JSONObject): Track {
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
            key = "jf:$id",
            source = Source.JELLYFIN,
            title = j.str("Name", "Unknown"),
            artist = artist,
            album = album,
            albumKey = if (albumId.isNotEmpty()) "jf:album:$albumId" else "jf:album:${album.lowercase()}|${albumArtist.lowercase()}",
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
        0
    }

    suspend fun playlists(): List<RemotePlaylist> = withContext(Dispatchers.IO) {
        val o = getObj("/Users/${uid()}/Items?IncludeItemTypes=Playlist&Recursive=true&Fields=ChildCount&SortBy=SortName")
        val items = o.optJSONArray("Items") ?: JSONArray()
        (0 until items.length()).map { items.getJSONObject(it) }
            .filter { it.str("MediaType", "Audio").let { m -> m == "Audio" || m.isEmpty() } }
            .map { j ->
                val tag = j.optJSONObject("ImageTags")?.str("Primary") ?: ""
                RemotePlaylist(j.str("Id"), j.str("Name"), j.optInt("ChildCount", 0), if (tag.isNotEmpty()) "jfimg:${j.str("Id")}:$tag" else null)
            }
    }

    suspend fun playlistTracks(id: String): List<Track> = withContext(Dispatchers.IO) {
        val o = getObj("/Playlists/$id/Items?UserId=${uid()}&Fields=$TRACK_FIELDS")
        val items = o.optJSONArray("Items") ?: JSONArray()
        (0 until items.length()).map { parseTrack(items.getJSONObject(it)) }
    }

    /** A playlist's songs paired with their playlist entry ids (needed to remove them). */
    suspend fun playlistEntries(id: String): List<Pair<Track, String>> = withContext(Dispatchers.IO) {
        val o = getObj("/Playlists/$id/Items?UserId=${uid()}&Fields=$TRACK_FIELDS")
        val items = o.optJSONArray("Items") ?: JSONArray()
        (0 until items.length()).map { items.getJSONObject(it) }.map { parseTrack(it) to it.str("PlaylistItemId") }
    }

    suspend fun addToPlaylist(playlistId: String, itemIds: List<String>) = withContext(Dispatchers.IO) {
        itemIds.chunked(50).forEach { send("POST", "/Playlists/$playlistId/Items?ids=${it.joinToString(",")}&userId=${uid()}") }
    }

    suspend fun removeFromPlaylist(playlistId: String, entryIds: List<String>) = withContext(Dispatchers.IO) {
        send("DELETE", "/Playlists/$playlistId/Items?entryIds=${entryIds.joinToString(",")}")
    }

    suspend fun createPlaylist(name: String, itemIds: List<String>) = withContext(Dispatchers.IO) {
        send("POST", "/Playlists", JSONObject().put("Name", name).put("Ids", JSONArray(itemIds)).put("UserId", uid()).put("MediaType", "Audio"))
    }

    /** Album-level volume leveling values and which albums are favorites. */
    suspend fun fetchAlbums(gains: MutableMap<String, Float>, favorites: MutableSet<String>) = withContext(Dispatchers.IO) {
        var start = 0
        while (true) {
            val o = getObj("/Users/${uid()}/Items?IncludeItemTypes=MusicAlbum&Recursive=true&EnableUserData=true&StartIndex=$start&Limit=1000")
            val items = o.optJSONArray("Items") ?: JSONArray()
            for (i in 0 until items.length()) {
                val j = items.getJSONObject(i)
                val id = j.str("Id")
                if (j.has("NormalizationGain") && !j.isNull("NormalizationGain")) gains[id] = j.getDouble("NormalizationGain").toFloat()
                if (j.optJSONObject("UserData")?.optBoolean("IsFavorite") == true) favorites += id
            }
            start += items.length()
            if (items.length() == 0 || start >= o.optInt("TotalRecordCount", 0)) break
        }
    }

    /** Tells Jellyfin about a play that happened while offline. */
    suspend fun markPlayed(itemId: String, epochSec: Long) = withContext(Dispatchers.IO) {
        send("POST", "/Users/${uid()}/PlayedItems/$itemId?datePlayed=${enc(Instant.ofEpochSecond(epochSec).toString())}")
    }

    /** True when Jellyfin can be reached right now (signed in, not in offline mode, and there's a network). */
    fun online(): Boolean {
        if (!signedIn || Settings.offline) return false
        return try {
            (Library.app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).activeNetwork != null
        } catch (e: Exception) {
            true
        }
    }

    suspend fun favoriteArtists(): List<String> = withContext(Dispatchers.IO) {
        val o = getObj("/Artists?UserId=${uid()}&IsFavorite=true&Limit=2000")
        val items = o.optJSONArray("Items") ?: JSONArray()
        (0 until items.length()).map { items.getJSONObject(it).str("Name") }.filter { it.isNotBlank() }
    }

    suspend fun setFavoriteArtist(name: String, favorite: Boolean) = withContext(Dispatchers.IO) {
        val id = getObj("/Artists/${enc(name)}?UserId=${uid()}").str("Id")
        if (id.isEmpty()) throw IOException("Artist not found on Jellyfin")
        send(if (favorite) "POST" else "DELETE", "/Users/${uid()}/FavoriteItems/$id")
    }

    /** Artist photos on the server, by lowercase name, as "jfimg:<id>:<tag>" art strings. */
    suspend fun artistImages(): Map<String, String> = withContext(Dispatchers.IO) {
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

    // Jellywave's own per-user settings live in the user's display preferences on the server, so they follow the
    // user to other phones.
    /** The server's entry for an artist (bio in "Overview", MusicBrainz id in "ProviderIds"), or null. Blocking. */
    fun artistItem(name: String): JSONObject? {
        val o = getObj("/Artists?UserId=${uid()}&SearchTerm=${enc(name)}&Fields=Overview,ProviderIds&Limit=20&EnableImages=false")
        val items = o.optJSONArray("Items") ?: return null
        val want = Taste.normName(name)
        return (0 until items.length()).map { items.getJSONObject(it) }.firstOrNull { Taste.normName(it.str("Name")) == want }
    }

    /** Artists the server thinks are similar (by shared genres), by name. Blocking. */
    fun similarArtists(artistId: String): List<String> {
        val o = getObj("/Artists/$artistId/Similar?UserId=${uid()}&Limit=20")
        val items = o.optJSONArray("Items") ?: return emptyList()
        return (0 until items.length()).map { items.getJSONObject(it).str("Name") }.filter { it.isNotBlank() }
    }

    private fun prefsPath() = "/DisplayPreferences/jellywave?userId=${uid()}&client=jellywave"

    /** One of Jellywave's saved values for this user on the server, or null if it was never set. */
    suspend fun getServerPref(key: String): String? = withContext(Dispatchers.IO) {
        val o = getObj(prefsPath())
        o.optJSONObject("CustomPrefs")?.takeIf { it.has(key) && !it.isNull(key) }?.optString(key)
    }

    suspend fun setServerPref(key: String, value: String) = withContext(Dispatchers.IO) {
        val o = getObj(prefsPath())
        val custom = o.optJSONObject("CustomPrefs") ?: JSONObject()
        custom.put(key, value)
        o.put("CustomPrefs", custom)
        if (o.str("Client").isEmpty()) o.put("Client", "jellywave")
        send("POST", prefsPath(), o)
    }

    suspend fun audiobooks(): List<Track> = withContext(Dispatchers.IO) {
        val o = getObj("/Users/${uid()}/Items?IncludeItemTypes=AudioBook&Recursive=true&Fields=$TRACK_FIELDS&SortBy=SortName&Limit=3000")
        val items = o.optJSONArray("Items") ?: JSONArray()
        (0 until items.length()).map { parseTrack(items.getJSONObject(it)).copy(genre = "Audiobook") }
    }

    /** An MP3 stream a Chromecast can always play. */
    fun castUrl(itemId: String) =
        "${base()}/Audio/$itemId/universal?UserId=${uid()}&DeviceId=${enc(Settings.deviceId)}&$KEY=${Settings.token}" +
            "&MaxStreamingBitrate=320000&Container=mp3&TranscodingContainer=mp3&TranscodingProtocol=http&AudioCodec=mp3"

    /** The original file as a stream, for measuring songs without downloading them. */
    fun originalUrl(itemId: String) = "${base()}/Audio/$itemId/stream?static=true&$KEY=${Settings.token}"

    suspend fun instantMix(itemId: String): List<Track> = withContext(Dispatchers.IO) {
        val o = getObj("/Items/$itemId/InstantMix?UserId=${uid()}&Limit=100&Fields=$TRACK_FIELDS")
        val items = o.optJSONArray("Items") ?: JSONArray()
        (0 until items.length()).map { parseTrack(items.getJSONObject(it)) }
    }

    suspend fun setFavorite(itemId: String, favorite: Boolean) = withContext(Dispatchers.IO) {
        send(if (favorite) "POST" else "DELETE", "/Users/${uid()}/FavoriteItems/$itemId")
    }

    /** Lyrics as LRC text, or null if the server has none. */
    suspend fun lyrics(itemId: String): String? = withContext(Dispatchers.IO) {
        val text = try {
            getJson("/Audio/$itemId/Lyrics")
        } catch (e: IOException) {
            return@withContext null
        }
        val o = JSONObject(text)
        val lines = o.optJSONArray("Lyrics") ?: return@withContext null
        val sb = StringBuilder()
        for (i in 0 until lines.length()) {
            val l = lines.getJSONObject(i)
            var t = l.str("Text")
            fun stamp(ticks: Long): String { val ms = ticks / 10_000; return "%02d:%02d.%02d".format(ms / 60000, (ms / 1000) % 60, (ms % 1000) / 10) }
            if (l.has("Start") && !l.isNull("Start")) sb.append("[").append(stamp(l.getLong("Start"))).append("]")
            // Newer servers can time each word ("cues"): written as <mm:ss.xx> before each word, for karaoke.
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
        sb.toString().ifBlank { null }
    }

    // ---------- URLs ----------

    fun imageUrl(art: String, size: Int = 600): String? {
        if (!signedIn && Settings.server.isEmpty()) return null
        val parts = art.removePrefix("jfimg:").split(':')
        val id = parts.getOrNull(0) ?: return null
        val tag = parts.getOrNull(1).orEmpty()
        return "${base()}/Items/$id/Images/Primary?maxHeight=$size&maxWidth=$size&quality=90" +
            (if (tag.isNotEmpty()) "&tag=$tag" else "") + "&$KEY=${Settings.token}"
    }

    fun onMeteredNetwork(): Boolean = try {
        val cm = Library.app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        cm.isActiveNetworkMetered
    } catch (e: Exception) {
        false
    }

    /** The streaming bitrate to use right now in kbps, or 0 for the original file. */
    fun streamQuality(): Int =
        if (Settings.dataSaver) 96 else if (Settings.mobileQuality != 0 && onMeteredNetwork()) Settings.mobileQuality else Settings.quality

    fun streamUrl(itemId: String): String {
        val q = streamQuality()
        val common = "UserId=${uid()}&DeviceId=${enc(Settings.deviceId)}&$KEY=${Settings.token}"
        return if (q <= 0) {
            "${base()}/Audio/$itemId/stream?static=true&$common"
        } else {
            "${base()}/Audio/$itemId/universal?$common&MaxStreamingBitrate=${q * 1000}" +
                "&Container=$DIRECT_CONTAINERS&$OPUS&AudioBitRate=${q * 1000}"
        }
    }

    /** A download that the server converts to a smaller Opus file first. */
    fun transcodeDownloadUrl(itemId: String, kbps: Int) =
        "${base()}/Audio/$itemId/stream.$TRANSCODE_EXT?static=false&audioCodec=opus&audioBitRate=${kbps * 1000}&maxStreamingBitrate=${kbps * 1000}" +
            "&UserId=${uid()}&DeviceId=${enc(Settings.deviceId)}&$KEY=${Settings.token}"

    fun downloadUrl(itemId: String) = "${base()}/Items/$itemId/Download?$KEY=${Settings.token}"

    // ---------- Playback reporting (so plays show up in Jellyfin) ----------

    private fun playBody(itemId: String, posMs: Long, paused: Boolean) = JSONObject()
        .put("ItemId", itemId)
        .put("PositionTicks", posMs * 10_000)
        .put("IsPaused", paused)
        .put("CanSeek", true)
        .put("PlayMethod", if (streamQuality() > 0) "Transcode" else "DirectStream")

    fun reportStart(itemId: String) {
        if (!signedIn || Settings.offline || privateSession()) return
        runCatching { send("POST", "/Sessions/Playing", playBody(itemId, 0, false)) }
    }

    fun reportProgress(itemId: String, posMs: Long, paused: Boolean) {
        if (!signedIn || Settings.offline || privateSession()) return
        runCatching { send("POST", "/Sessions/Playing/Progress", playBody(itemId, posMs, paused).put("EventName", "timeupdate")) }
    }

    fun reportStop(itemId: String, posMs: Long) {
        if (!signedIn || Settings.offline || privateSession()) return
        runCatching { send("POST", "/Sessions/Playing/Stopped", JSONObject().put("ItemId", itemId).put("PositionTicks", posMs * 10_000)) }
    }
}
