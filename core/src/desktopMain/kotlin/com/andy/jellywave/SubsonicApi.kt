package com.andy.jellywave

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.security.MessageDigest
import java.time.Instant

// The same file is in the Android app (app/.../SubsonicApi.kt) and the desktop app (core/src/desktopMain/.../SubsonicApi.kt).

/**
 * A Navidrome server, or any other Subsonic-compatible one (Airsonic, Gonic, LMS, Ampache…), through the Subsonic
 * API with OpenSubsonic's additions where the server has them (synced lyrics, several genres, ReplayGain, play
 * counts). Signing in keeps a salted token, never the password: every request carries the user name, the salt and
 * md5(password + salt), as the API asks. Hearts are Subsonic's "stars".
 */
class SubsonicApi(private val ns: String) : MediaServer {
    override val kind = ServerKind.SUBSONIC
    override val transcodeExt = "mp3"

    private fun base() = Settings.server.trimEnd('/')
    private fun wrap(raw: String) = if (ns.isEmpty() || raw.isEmpty()) raw else "$ns~$raw"
    private fun raw(id: String) = id.substringAfter('~')

    private fun url(method: String, params: String = "") =
        "${base()}/rest/$method.view?${authQuery(Settings.userId, Settings.token)}${if (params.isEmpty()) "" else "&$params"}"

    private fun call(method: String, params: String = ""): JSONObject = request(url(method, params))

    private fun list(o: JSONObject?, name: String): List<JSONObject> {
        val a = o?.optJSONArray(name) ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }
    }

    override fun authHeaders(): Map<String, String> = emptyMap()

    override suspend fun logout() {}

    // ---------- Library ----------

    /** ReplayGain album levels seen while reading the songs (album id -> dB), for [fetchAlbums]. */
    private val albumGains = HashMap<String, Float>()

    override suspend fun fetchTracks(favorites: MutableSet<String>, progress: (List<Track>, Int) -> Unit): List<Track> = withContext(Dispatchers.IO) {
        val songs = allBySearch("").ifEmpty { allBySearch("\"\"") }.ifEmpty { allByAlbums() }
        albumGains.clear()
        songs.map { j ->
            if (j.has("starred")) favorites += wrap(j.str("id"))
            j.optJSONObject("replayGain")?.takeIf { it.has("albumGain") }?.let { albumGains[wrap(j.str("albumId"))] = it.optDouble("albumGain").toFloat() }
            parseSong(j, ns)
        }
    }

    /** Every song, a page at a time: Navidrome and most servers list everything for an empty search. */
    private fun allBySearch(query: String): List<JSONObject> {
        val out = ArrayList<JSONObject>()
        var offset = 0
        while (true) {
            val r = runCatching { call("search3", "query=${urlEnc(query)}&songCount=$PAGE&songOffset=$offset&artistCount=0&albumCount=0") }.getOrNull() ?: break
            val page = list(r.optJSONObject("searchResult3"), "song")
            out += page
            offset += page.size
            if (page.size < PAGE) break
        }
        return out
    }

    /** Every song album by album, for servers that don't list everything for an empty search. */
    private suspend fun allByAlbums(): List<JSONObject> = coroutineScope {
        val ids = ArrayList<String>()
        var offset = 0
        while (true) {
            val page = list(call("getAlbumList2", "type=alphabeticalByName&size=500&offset=$offset").optJSONObject("albumList2"), "album")
            ids += page.map { it.str("id") }
            offset += page.size
            if (page.size < 500) break
        }
        ids.chunked(8).flatMap { chunk ->
            chunk.map { id -> async(Dispatchers.IO) { runCatching { list(call("getAlbum", "id=${urlEnc(id)}").optJSONObject("album"), "song") }.getOrDefault(emptyList()) } }.awaitAll().flatten()
        }
    }

    override suspend fun fetchAlbums(gains: MutableMap<String, Float>, favorites: MutableSet<String>) = withContext(Dispatchers.IO) {
        gains.putAll(albumGains)
        runCatching { list(call("getStarred2").optJSONObject("starred2"), "album").forEach { favorites += wrap(it.str("id")) } }
        Unit
    }

    override suspend fun playlists(): List<RemotePlaylist> = withContext(Dispatchers.IO) {
        list(call("getPlaylists").optJSONObject("playlists"), "playlist").map { j ->
            val cover = j.str("coverArt")
            RemotePlaylist(wrap(j.str("id")), j.str("name"), j.optInt("songCount", 0), if (cover.isNotEmpty()) "subimg:$cover" else null)
        }
    }

    override suspend fun playlistTracks(id: String): List<Track> = playlistEntries(id).map { it.first }

    /** The entry ids are the songs' places in the playlist (Subsonic removes songs by place). */
    override suspend fun playlistEntries(id: String): List<Pair<Track, String>> = withContext(Dispatchers.IO) {
        list(call("getPlaylist", "id=${urlEnc(raw(id))}").optJSONObject("playlist"), "entry")
            .mapIndexed { i, j -> parseSong(j, ns) to i.toString() }
    }

    override suspend fun addToPlaylist(playlistId: String, itemIds: List<String>) = withContext(Dispatchers.IO) {
        itemIds.chunked(50).forEach { chunk ->
            call("updatePlaylist", "playlistId=${urlEnc(raw(playlistId))}&" + chunk.joinToString("&") { "songIdToAdd=${urlEnc(raw(it))}" })
        }
    }

    override suspend fun removeFromPlaylist(playlistId: String, entryIds: List<String>) = withContext(Dispatchers.IO) {
        if (entryIds.isEmpty()) return@withContext
        // All in one go: removing one at a time would shift the places of the rest.
        call("updatePlaylist", "playlistId=${urlEnc(raw(playlistId))}&" + entryIds.joinToString("&") { "songIndexToRemove=$it" })
        Unit
    }

    override suspend fun createPlaylist(name: String, itemIds: List<String>) = withContext(Dispatchers.IO) {
        call("createPlaylist", "name=${urlEnc(name)}" + itemIds.joinToString("") { "&songId=${urlEnc(raw(it))}" })
        Unit
    }

    override suspend fun setFavorite(itemId: String, favorite: Boolean) = withContext(Dispatchers.IO) {
        // Songs and albums are hearted the same way here; Subsonic tells them apart by the parameter's name.
        val isSong = Library.remote.any { it.id == itemId }
        call(if (favorite) "star" else "unstar", (if (isSong) "id=" else "albumId=") + urlEnc(raw(itemId)))
        Unit
    }

    override suspend fun favoriteArtists(): List<String> = withContext(Dispatchers.IO) {
        list(call("getStarred2").optJSONObject("starred2"), "artist").map { it.str("name") }.filter { it.isNotBlank() }
    }

    private fun findArtist(name: String): JSONObject? {
        val want = Taste.normName(name)
        return list(call("search3", "query=${urlEnc(name)}&artistCount=20&albumCount=0&songCount=0").optJSONObject("searchResult3"), "artist")
            .firstOrNull { Taste.normName(it.str("name")) == want }
    }

    override suspend fun setFavoriteArtist(name: String, favorite: Boolean) = withContext(Dispatchers.IO) {
        val a = findArtist(name) ?: throw IOException("Artist not found on ${Server.label}")
        call(if (favorite) "star" else "unstar", "artistId=${urlEnc(a.str("id"))}")
        Unit
    }

    override suspend fun artistImages(): Map<String, String> = withContext(Dispatchers.IO) {
        val out = HashMap<String, String>()
        for (index in list(call("getArtists").optJSONObject("artists"), "index")) {
            for (a in list(index, "artist")) {
                val name = a.str("name").lowercase()
                val img = a.str("artistImageUrl").takeIf { it.startsWith("http") } ?: a.str("coverArt").takeIf { it.isNotEmpty() }?.let { "subimg:$it" }
                if (name.isNotBlank() && img != null) out[name] = img
            }
        }
        out
    }

    override suspend fun artistItem(name: String): ServerArtist? {
        val a = findArtist(name) ?: return null
        val info = runCatching { call("getArtistInfo2", "id=${urlEnc(a.str("id"))}").optJSONObject("artistInfo2") }.getOrNull()
        val bio = info?.str("biography").orEmpty().replace(Regex("<[^>]+>"), "").trim()
        return ServerArtist(a.str("id"), a.str("name"), bio, info?.str("musicBrainzId")?.ifBlank { null })
    }

    override suspend fun similarArtists(artistId: String): List<String> =
        runCatching { list(call("getArtistInfo2", "id=${urlEnc(artistId)}&count=20").optJSONObject("artistInfo2"), "similarArtist").map { it.str("name") } }
            .getOrDefault(emptyList()).filter { it.isNotBlank() }

    override suspend fun audiobooks(): List<Track> = emptyList()

    override suspend fun instantMix(itemId: String): List<Track> = withContext(Dispatchers.IO) {
        // The server's similar songs (from Last.fm, when the server has it set up). Without them: the same genres.
        val similar = runCatching { list(call("getSimilarSongs", "id=${urlEnc(raw(itemId))}&count=60").optJSONObject("similarSongs"), "song").map { parseSong(it, ns) } }
            .getOrDefault(emptyList())
        if (similar.size >= 10) return@withContext similar
        val seed = Library.remote.filter { it.id == itemId || it.albumKey == Server.albumKey(itemId) }
        val genres = seed.flatMap { (it.genres.ifEmpty { it.genre }).split('|') }.filter { it.isNotBlank() }.toSet()
        val artists = seed.map { it.artistOrAlbumArtist }.toSet()
        val pool = Library.remote.filter { t -> t.artistOrAlbumArtist in artists || (t.genres.ifEmpty { t.genre }).split('|').any { it in genres } }
        (seed.take(1) + (similar + pool.shuffled()).distinctBy { it.key }.filter { it.key != seed.firstOrNull()?.key }).take(100)
    }

    override suspend fun lyrics(itemId: String): String? = withContext(Dispatchers.IO) {
        // OpenSubsonic: lyrics kept with the song, timed when they are.
        runCatching {
            val all = list(call("getLyricsBySongId", "id=${urlEnc(raw(itemId))}").optJSONObject("lyricsList"), "structuredLyrics")
            val pick = all.firstOrNull { it.optBoolean("synced") } ?: all.firstOrNull() ?: return@runCatching null
            structuredToLrc(pick)
        }.getOrNull()?.ifBlank { null } ?: runCatching {
            // Plain Subsonic: words only, found by artist and title.
            val t = Library.remote.firstOrNull { it.id == itemId } ?: return@runCatching null
            call("getLyrics", "artist=${urlEnc(t.artist)}&title=${urlEnc(t.title)}").optJSONObject("lyrics")?.str("value")
        }.getOrNull()?.ifBlank { null }
    }

    // ---------- Plays ----------

    override suspend fun markPlayed(itemId: String, epochSec: Long) = withContext(Dispatchers.IO) {
        call("scrobble", "id=${urlEnc(raw(itemId))}&time=${epochSec * 1000}&submission=true")
        Unit
    }

    /** "Now playing" on the server (others signed in to it can see it). */
    override fun reportStart(itemId: String) {
        if (!Server.signedIn || Settings.offline || privateSession()) return
        runCatching { call("scrobble", "id=${urlEnc(raw(itemId))}&submission=false") }
    }

    override fun reportProgress(itemId: String, posMs: Long, paused: Boolean) {}

    /** A play counts on the server once half of the song (or four minutes) was heard. */
    override fun reportStop(itemId: String, posMs: Long) {
        if (!Server.signedIn || Settings.offline || privateSession()) return
        val dur = Library.get("sub:$itemId")?.durationMs ?: return
        if (posMs < minOf(dur / 2, 240_000L)) return
        runCatching { call("scrobble", "id=${urlEnc(raw(itemId))}&time=${System.currentTimeMillis()}&submission=true") }
    }

    // Subsonic has nowhere to keep an app's own settings, so they stay on this device (per server).
    override suspend fun getServerPref(key: String): String? = Settings.prefs.getString(Servers.pk("srvpref_$key"), null)

    override suspend fun setServerPref(key: String, value: String) {
        Settings.prefs.edit().putString(Servers.pk("srvpref_$key"), value).apply()
    }

    /** Play counts for Stats and Wrapped: the server keeps how many times and when last (Navidrome does). */
    override suspend fun playHistory(): List<com.andy.jellywave.mix.Listen> = withContext(Dispatchers.IO) {
        val out = ArrayList<com.andy.jellywave.mix.Listen>()
        for (j in allBySearch("").ifEmpty { allBySearch("\"\"") }) {
            val count = j.optInt("playCount", 0).coerceIn(0, 500)
            if (count == 0) continue
            val at = parseTime(j.str("played")) ?: continue
            val t = parseSong(j, ns)
            repeat(count) { k -> out += com.andy.jellywave.mix.Listen(at - k * 60L, t.durationMs, t.artistOrAlbumArtist, t.title, t.album, t.genre, t.key, "subsonic") }
        }
        out
    }

    // ---------- URLs ----------

    override fun imageUrl(art: String, size: Int): String? {
        val id = art.removePrefix("subimg:").ifEmpty { return null }
        return url("getCoverArt", "id=${urlEnc(id)}&size=$size")
    }

    private fun stream(t: Track, kbps: Int) =
        if (kbps <= 0) url("stream", "id=${urlEnc(raw(t.id))}&format=raw")
        else url("stream", "id=${urlEnc(raw(t.id))}&format=mp3&maxBitRate=$kbps")

    override fun streamUrl(t: Track): String = stream(t, Server.streamQuality())
    override fun castUrl(t: Track) = stream(t, 320)
    override fun originalUrl(t: Track) = stream(t, 0)
    override fun downloadUrl(t: Track) = stream(t, 0)
    override fun transcodeDownloadUrl(t: Track, kbps: Int) = stream(t, kbps)

    companion object {
        private const val PAGE = 500
        private const val API_VERSION = "1.16.1"
        private const val CLIENT = "Sonicwave"

        /** The sign-in part of every request, from the user name and the saved "salt:token". */
        fun authQuery(user: String, saved: String): String {
            val salt = saved.substringBefore(':')
            val token = saved.substringAfter(':', "")
            return "u=${urlEnc(user)}&t=$token&s=$salt&v=$API_VERSION&c=$CLIENT&f=json"
        }

        /** What's saved instead of the password: a random salt and md5(password + salt). */
        fun savedToken(password: String, salt: String = randomSalt()): String = "$salt:${md5(password + salt)}"

        private fun randomSalt(): String {
            val r = java.security.SecureRandom()
            return (1..12).map { "abcdefghijklmnopqrstuvwxyz0123456789"[r.nextInt(36)] }.joinToString("")
        }

        fun md5(s: String): String = MessageDigest.getInstance("MD5").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

        /** One API call's answer, or an error with the server's own message. Blocking. */
        fun request(url: String): JSONObject {
            val body = Server.http.newCall(Request.Builder().url(url).build()).execute().use { r ->
                if (r.code == 401) throw IOException("The server didn't accept the sign-in. Sign in again in Settings.")
                if (!r.isSuccessful) throw IOException("The server returned HTTP ${r.code}")
                r.body?.string().orEmpty()
            }
            return parseResponse(body)
        }

        /** The "subsonic-response" of an answer, or an error with the server's own message. Plain JVM, so it's unit tested. */
        fun parseResponse(body: String): JSONObject {
            val o = runCatching { JSONObject(body).getJSONObject("subsonic-response") }.getOrElse {
                throw IOException("That doesn't look like a Navidrome or Subsonic server")
            }
            if (o.str("status") != "ok") {
                val e = o.optJSONObject("error")
                throw IOException(
                    when (e?.optInt("code")) {
                        40 -> "Wrong user name or password"
                        41 -> "This server doesn't allow token sign-in; turn it on in the server's settings"
                        50 -> "That user isn't allowed to do that on the server"
                        else -> e?.str("message")?.ifBlank { null } ?: "The server said no"
                    },
                )
            }
            return o
        }

        /** Signs in. Returns the new account (not saved yet). */
        suspend fun login(server: String, user: String, password: String): ServerAccount = withContext(Dispatchers.IO) {
            val url = ServerAddress.normalize(server)
            val token = savedToken(password)
            val ping = request("$url/rest/ping.view?${authQuery(user, token)}")
            // OpenSubsonic servers say what they are ("navidrome", "gonic"…).
            val type = ping.str("type").ifBlank { "Subsonic" }.replaceFirstChar { it.uppercase() }
            ServerAccount(
                id = Servers.newId(),
                kind = ServerKind.SUBSONIC,
                url = url,
                userId = user,
                userName = user,
                token = token,
                serverName = type,
                ns = "s" + md5("$url|$user").take(8),
            )
        }

        fun parseTime(s: String): Long? = if (s.isBlank()) null else runCatching { Instant.parse(s).epochSecond }
            .recoverCatching { Instant.parse(s.take(19) + "Z").epochSecond }.getOrNull()

        /** OpenSubsonic's timed lyrics as LRC text. */
        fun structuredToLrc(o: JSONObject): String {
            val lines = o.optJSONArray("line") ?: JSONArray()
            val synced = o.optBoolean("synced")
            val offset = o.optLong("offset", 0)
            return (0 until lines.length()).mapNotNull { lines.optJSONObject(it) }.joinToString("\n") { l ->
                val text = l.str("value")
                if (!synced) text else {
                    val ms = (l.optLong("start", 0) + offset).coerceAtLeast(0)
                    "[%02d:%02d.%02d]%s".format(ms / 60_000, (ms / 1000) % 60, (ms % 1000) / 10, text)
                }
            }
        }

        /** A song from the server's JSON. Plain JVM code, so it's unit tested. */
        fun parseSong(j: JSONObject, ns: String = ""): Track {
            fun wrap(raw: String) = if (ns.isEmpty() || raw.isEmpty()) raw else "$ns~$raw"
            val id = j.str("id")
            val artist = j.str("displayArtist").ifBlank { j.str("artist") }.ifBlank { "Unknown artist" }
            val albumArtist = j.str("displayAlbumArtist")
                .ifBlank { j.optJSONArray("albumArtists")?.optJSONObject(0)?.str("name").orEmpty() }
                .ifBlank { j.str("artist") }
            val album = j.str("album").ifBlank { "Unknown album" }
            val albumId = j.str("albumId")
            val cover = j.str("coverArt")
            val genres = j.optJSONArray("genres")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.str("name")?.ifBlank { null } } }
                .orEmpty().ifEmpty { listOfNotNull(j.str("genre").ifBlank { null }) }
            val gain = j.optJSONObject("replayGain")?.takeIf { it.has("trackGain") }?.optDouble("trackGain")?.toFloat()
            return Track(
                key = "sub:${wrap(id)}",
                source = Source.JELLYFIN,
                title = j.str("title", "Unknown"),
                artist = artist,
                album = album,
                albumKey = if (albumId.isNotEmpty()) "sub:album:${wrap(albumId)}" else "sub:album:${album.lowercase()}|${albumArtist.lowercase()}",
                albumArtist = albumArtist,
                durationMs = j.optLong("duration", 0) * 1000,
                trackNo = j.optInt("track", 0),
                discNo = j.optInt("discNumber", 1).coerceAtLeast(1),
                year = j.optInt("year", 0),
                uri = "",
                art = if (cover.isNotEmpty()) "subimg:$cover" else null,
                notifArt = null,
                folder = "",
                path = "",
                gainDb = gain,
                addedAt = parseTime(j.str("created")) ?: 0L,
                container = j.str("suffix").lowercase(),
                genre = genres.firstOrNull().orEmpty(),
                genres = if (genres.size > 1) genres.joinToString("|") else "",
            )
        }
    }
}
