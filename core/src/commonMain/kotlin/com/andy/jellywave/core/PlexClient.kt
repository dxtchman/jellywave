package com.andy.jellywave.core

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonObject

/**
 * A Plex Media Server. Sign-in goes through plex.tv (a code typed at plex.tv/link), which also lists the user's
 * servers and their addresses. Songs are type-10 items; favorites are songs rated 4 stars or more (hearting rates
 * 5). Converted streams need a "decision" request first. Ported from the Android app and checked against a real
 * Plex 1.43 server.
 */
class PlexClient(override val account: ServerAccount, private val client: Client) : MediaServer {
    private val base = account.url.trimEnd('/')
    private val token = account.token
    private val ns = account.ns

    private fun raw(id: String) = rawId(id)
    private fun wrap(id: String) = wrapId(ns, id)
    private fun headers() = headers(client, token)

    private suspend fun get(path: String): JsonObject {
        val r = Http.get(base + path, headers())
        if (r.code == 401) throw ServerError("Plex sign-in expired. Sign in again in Settings.", 401)
        if (!r.ok) throw ServerError("Plex returned HTTP ${r.code}", r.code)
        return parseObj(r.body).obj("MediaContainer") ?: JsonObject(emptyMap())
    }

    private suspend fun send(method: String, path: String) {
        val r = Http.call(method, base + path, headers())
        if (!r.ok) throw ServerError("Plex returned HTTP ${r.code}", r.code)
    }

    private fun meta(c: JsonObject) = c.arr("Metadata").objs()

    private suspend fun sections(): List<String> =
        get("/library/sections").arr("Directory").objs().filter { it.str("type") == "artist" }.map { it.str("key") }

    private suspend fun all(type: Int): List<JsonObject> {
        val out = ArrayList<JsonObject>()
        for (sec in sections()) {
            var start = 0
            while (true) {
                val c = get("/library/sections/$sec/all?type=$type&X-Plex-Container-Start=$start&X-Plex-Container-Size=1000")
                val items = meta(c)
                out += items
                start += items.size
                if (items.isEmpty() || start >= c.int("totalSize", c.int("size"))) break
            }
        }
        return out
    }

    override suspend fun fetchTracks(favorites: MutableSet<String>): List<Track> {
        val albums = runCatching { all(9) }.getOrDefault(emptyList()).associateBy { it.str("ratingKey") }
        return all(10).map { j ->
            if (j.double("userRating") >= FAV_RATING) favorites += wrap(j.str("ratingKey"))
            val a = albums[j.str("parentRatingKey")]
            parseTrack(j, ns, a?.let { tags(it, "Genre") }.orEmpty(), a?.int("year") ?: 0)
        }
    }

    override suspend fun playlists(): List<RemotePlaylist> = meta(get("/playlists?playlistType=audio")).map { j ->
        val img = j.str("composite").ifEmpty { j.str("thumb") }
        RemotePlaylist(wrap(j.str("ratingKey")), j.str("title"), j.int("leafCount"), if (img.isNotEmpty()) "plximg:$img" else null)
    }

    override suspend fun playlistTracks(id: String): List<Track> =
        meta(get("/playlists/${raw(id)}/items")).filter { it.str("type", "track") == "track" }.map { parseTrack(it, ns) }

    override suspend fun createPlaylist(name: String, ids: List<String>) {
        if (ids.isEmpty()) throw ServerError("Plex playlists need at least one song")
        val uri = urlEnc("server://${account.machineId}/com.plexapp.plugins.library/library/metadata/${ids.joinToString(",") { raw(it) }}")
        send("POST", "/playlists?type=audio&smart=0&title=${urlEnc(name)}&uri=$uri")
    }

    override suspend fun addToPlaylist(playlistId: String, ids: List<String>) {
        ids.chunked(50).forEach { chunk ->
            val uri = urlEnc("server://${account.machineId}/com.plexapp.plugins.library/library/metadata/${chunk.joinToString(",") { raw(it) }}")
            send("PUT", "/playlists/${raw(playlistId)}/items?uri=$uri")
        }
    }

    override suspend fun setFavorite(id: String, favorite: Boolean) =
        send("PUT", "/:/rate?key=${raw(id)}&identifier=com.plexapp.plugins.library&rating=${if (favorite) 10 else -1}")

    override suspend fun artistBio(name: String): String? = runCatching {
        get("/hubs/search?query=${urlEnc(name)}&limit=10").arr("Hub").objs().filter { it.str("type") == "artist" }
            .flatMap { it.arr("Metadata").objs() }.firstOrNull { it.str("title").equals(name, ignoreCase = true) }?.str("summary")?.ifBlank { null }
    }.getOrNull()

    override suspend fun quality(id: String): String? = runCatching {
        val m = meta(get("/library/metadata/${raw(id)}")).firstOrNull() ?: return null
        val media = m.arr("Media").objs().firstOrNull() ?: return null
        qualityLabel(media.str("audioCodec").ifBlank { media.str("container") }, media.long("bitrate")).ifBlank { null }
    }.getOrNull()

    override suspend fun lyrics(id: String): String? = runCatching {
        val m = meta(get("/library/metadata/${raw(id)}")).firstOrNull() ?: return null
        val streams = m.arr("Media").objs().firstOrNull()?.arr("Part")?.objs()?.firstOrNull()?.arr("Stream")?.objs().orEmpty()
        val lyr = streams.filter { it.int("streamType") == 4 && it.str("key").isNotEmpty() }
        val pick = lyr.firstOrNull { it.str("codec").equals("lrc", true) || it.str("format").equals("lrc", true) } ?: lyr.firstOrNull() ?: return null
        val r = Http.get(base + pick.str("key"), headers() - "Accept")
        if (r.ok) r.body.ifBlank { null } else null
    }.getOrNull()

    override suspend fun instantMix(id: String, library: List<Track>): List<Track> {
        // Plex's sonically similar songs need Plex Pass; without it, songs by the same artists and genres.
        val sonic = runCatching {
            meta(get("/library/metadata/${raw(id)}/nearest?limit=60&maxDistance=0.3")).filter { it.str("type") == "track" }.map { parseTrack(it, ns) }
        }.getOrDefault(emptyList())
        if (sonic.size >= 10) return sonic
        val seed = library.filter { it.id == id || it.albumKey == "plex:album:$id" }
        val genres = seed.flatMap { it.genreList }.toSet()
        val artists = seed.map { it.artistOrAlbumArtist }.toSet()
        val pool = library.filter { t -> t.artistOrAlbumArtist in artists || t.genreList.any { it in genres } }
        return (seed.take(1) + (sonic + pool.shuffled()).distinctBy { it.key }.filter { it.key != seed.firstOrNull()?.key }).take(100)
    }

    override fun imageUrl(art: String, size: Int): String? {
        val path = art.removePrefix("plximg:").ifEmpty { return null }
        return "$base/photo/:/transcode?width=$size&height=$size&minSize=1&upscale=1&url=${urlEnc(path)}&X-Plex-Token=$token"
    }

    private fun transcode(t: Track, kbps: Int, startMs: Long = 0): String {
        val id = raw(t.id)
        val session = "jw-$id-$kbps"
        return "$base$TRANSCODE_START?path=${urlEnc("/library/metadata/$id")}" +
            "&mediaIndex=0&partIndex=0&protocol=http&directPlay=0&directStream=0&hasMDE=1" +
            "&musicBitrate=$kbps&maxAudioBitrate=$kbps&session=$session&X-Plex-Session-Identifier=$session" +
            (if (startMs > 0) "&offset=${startMs / 1000}" else "") +
            "&X-Plex-Product=Sonicwave&X-Plex-Platform=${urlEnc(client.platform)}&X-Plex-Client-Identifier=${urlEnc(client.deviceId)}&X-Plex-Token=$token"
    }

    override fun streamUrl(t: Track, kbps: Int, profile: StreamProfile, startMs: Long): String {
        val direct = profile.direct
        return if (kbps <= 0 && t.uri.startsWith("/") && (direct == null || t.container in direct)) "$base${t.uri}?X-Plex-Token=$token"
        else transcode(t, if (kbps <= 0) 320 else kbps, startMs)
    }

    override suspend fun prepareStream(url: String) {
        if (!url.contains(TRANSCODE_START)) return
        runCatching { Http.get(url.replace(TRANSCODE_START, "/music/:/transcode/universal/decision"), mapOf("Accept" to "application/json")) }
    }

    private suspend fun timeline(id: String, state: String, posMs: Long, durationMs: Long) {
        val r = raw(id)
        runCatching { send("GET", "/:/timeline?ratingKey=$r&key=${urlEnc("/library/metadata/$r")}&state=$state&time=$posMs&duration=$durationMs") }
    }

    override suspend fun reportStart(id: String, durationMs: Long) = timeline(id, "playing", 0, durationMs)
    override suspend fun reportProgress(id: String, posMs: Long, paused: Boolean, durationMs: Long) = timeline(id, if (paused) "paused" else "playing", posMs, durationMs)
    override suspend fun reportStop(id: String, posMs: Long, durationMs: Long) = timeline(id, "stopped", posMs, durationMs)

    override suspend fun logout() {}

    override suspend fun musicBrainzId(id: String): String? = runCatching {
        meta(get("/library/metadata/${raw(id)}")).firstOrNull()?.arr("Guid")?.objs()?.map { it.str("id") }
            ?.firstOrNull { it.startsWith("mbid://") }?.removePrefix("mbid://")
    }.getOrNull()

    /** Every play the server remembers (Plex keeps a full history for the server's owner, Plexamp's included). */
    override suspend fun playHistory(): List<com.andy.jellywave.mix.Listen> {
        val out = ArrayList<com.andy.jellywave.mix.Listen>()
        var start = 0
        while (true) {
            val r = Http.get("$base/status/sessions/history/all?sort=viewedAt:desc&X-Plex-Container-Start=$start&X-Plex-Container-Size=1000", headers())
            if (!r.ok) throw ServerError("Plex returned HTTP ${r.code}", r.code)
            val size = parseObj(r.body).obj("MediaContainer")?.arr("Metadata")?.size ?: 0
            // Matched to library songs later, by artist and title, like any other import.
            out += com.andy.jellywave.mix.Importers.plexHistory(r.body)
            start += size
            if (size < 1000) break
        }
        return out
    }

    override suspend fun reconnect(): ServerAccount? {
        val urls = account.alt.split('\n').filter { it.isNotBlank() && it != account.url }
        val ok = firstReachable(urls, token, client) ?: return null
        return account.copy(url = ok.trimEnd('/'))
    }

    /** A Plex server the user can sign in to, from plex.tv. */
    data class Choice(val name: String, val machineId: String, val token: String, val owned: Boolean, val connections: List<Conn>)
    data class Conn(val uri: String, val local: Boolean, val relay: Boolean)

    companion object {
        private const val FAV_RATING = 8.0
        private const val PLEX_TV = "https://plex.tv/api/v2"
        const val TRANSCODE_START = "/music/:/transcode/universal/start.mp3"

        fun headers(client: Client, token: String?): Map<String, String> = buildMap {
            put("Accept", "application/json")
            put("X-Plex-Product", "Sonicwave")
            put("X-Plex-Version", client.version)
            put("X-Plex-Platform", client.platform)
            put("X-Plex-Device", client.platform)
            put("X-Plex-Device-Name", client.deviceName)
            put("X-Plex-Client-Identifier", client.deviceId)
            if (!token.isNullOrEmpty()) put("X-Plex-Token", token)
        }

        private suspend fun plexTv(client: Client, method: String, path: String, token: String? = null): String {
            val r = Http.call(method, PLEX_TV + path, headers(client, token))
            if (r.code == 401) throw ServerError("Plex didn't accept the sign-in", 401)
            if (!r.ok) throw ServerError("plex.tv returned HTTP ${r.code}", r.code)
            return r.body
        }

        /** Starts a sign-in: (pin id, code). The user types the code at plex.tv/link. */
        suspend fun pinStart(client: Client): Pair<Long, String> {
            val o = parseObj(plexTv(client, "POST", "/pins?strong=false"))
            return o.long("id") to o.str("code")
        }

        /** The user's plex.tv token once they've entered the code, else null. */
        suspend fun pinPoll(client: Client, id: Long): String? = parseObj(plexTv(client, "GET", "/pins/$id")).str("authToken").ifEmpty { null }

        suspend fun servers(client: Client, userToken: String): List<Choice> =
            parseResources(plexTv(client, "GET", "/resources?includeHttps=1&includeRelay=1", userToken))

        fun parseResources(text: String): List<Choice> = parseArr(text).objs()
            .filter { it.str("provides").split(',').contains("server") }
            .map { r ->
                Choice(
                    name = r.str("name"),
                    machineId = r.str("clientIdentifier"),
                    token = r.str("accessToken"),
                    owned = r.bool("owned"),
                    connections = r.arr("connections").objs().map { Conn(it.str("uri"), it.bool("local"), it.bool("relay")) }.sortedBy { connOrder(it) },
                )
            }

        /** The server's own direct remote address works at home and away; then home addresses; the relay last. */
        fun connOrder(c: Conn) = when {
            c.relay -> 3
            !c.local && c.uri.startsWith("https") -> 0
            c.local -> 1
            else -> 2
        }

        suspend fun firstReachable(urls: List<String>, token: String, client: Client): String? = coroutineScope {
            val ok = urls.map { u ->
                async {
                    runCatching { Http.call("GET", u.trimEnd('/') + "/identity", headers(client, token), timeoutMs = 6000).ok }.getOrDefault(false)
                }
            }.awaitAll()
            urls.filterIndexed { i, _ -> ok[i] }.firstOrNull()
        }

        suspend fun connect(client: Client, choice: Choice, userToken: String): ServerAccount {
            val token = choice.token.ifEmpty { userToken }
            val urls = choice.connections.map { it.uri }
            val url = firstReachable(urls, token, client) ?: throw ServerError("Couldn't reach ${choice.name}. Is it on, with remote access turned on?")
            val user = runCatching { parseObj(plexTv(client, "GET", "/user", userToken)) }.getOrDefault(JsonObject(emptyMap()))
            return ServerAccount(
                id = newAccountId(),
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

        private fun tags(o: JsonObject, name: String): List<String> = o.arr(name).objs().map { it.str("tag") }.filter { it.isNotBlank() }

        fun parseTrack(j: JsonObject, ns: String = "", albumGenres: List<String> = emptyList(), albumYear: Int = 0): Track {
            val id = j.str("ratingKey")
            val albumArtist = j.str("grandparentTitle")
            val album = j.str("parentTitle").ifBlank { "Unknown album" }
            val albumId = j.str("parentRatingKey")
            val thumb = j.str("parentThumb").ifEmpty { j.str("thumb") }
            val media = j.arr("Media").objs().firstOrNull()
            val part = media?.arr("Part")?.objs()?.firstOrNull()
            val genres = tags(j, "Genre").ifEmpty { albumGenres }
            return Track(
                key = "plex:${wrapId(ns, id)}",
                title = j.str("title", "Unknown"),
                artist = j.str("originalTitle").ifBlank { albumArtist }.ifBlank { "Unknown artist" },
                album = album,
                albumKey = if (albumId.isNotEmpty()) "plex:album:${wrapId(ns, albumId)}" else "plex:album:${album.lowercase()}|${albumArtist.lowercase()}",
                albumArtist = albumArtist,
                durationMs = j.long("duration", media?.long("duration") ?: 0),
                trackNo = j.int("index"),
                discNo = j.int("parentIndex", 1).coerceAtLeast(1),
                year = j.int("parentYear", j.int("year", albumYear)),
                uri = part?.str("key").orEmpty(),
                art = if (thumb.isNotEmpty()) "plximg:$thumb" else null,
                container = (part?.str("container")?.ifEmpty { null } ?: media?.str("container").orEmpty()).lowercase(),
                genre = genres.firstOrNull().orEmpty(),
                genres = if (genres.size > 1) genres.joinToString("|") else "",
                addedAt = j.long("addedAt"),
            )
        }
    }
}
