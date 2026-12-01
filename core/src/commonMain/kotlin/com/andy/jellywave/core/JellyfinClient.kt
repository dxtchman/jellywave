package com.andy.jellywave.core

import kotlinx.datetime.Instant
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Jellyfin's API, and Emby's (which Jellyfin grew out of). Emby lives under /emby, signs in with
 * X-Emby-Authorization and api_key, has no Quick Connect, and needs a play session id on play reports.
 * Ported from the Android app and checked against real Jellyfin 12.4 and Emby 4.10 servers.
 */
class JellyfinClient(override val account: ServerAccount, private val client: Client) : MediaServer {
    private val emby = account.kind == ServerKind.EMBY
    private val prefix = account.kind.keyPrefix
    private val ns = account.ns
    private val base = apiBase(account.kind, account.url)
    private val keyParam = keyParam(account.kind)
    private val fields = if (emby) "$TRACK_FIELDS,Container,ProductionYear" else TRACK_FIELDS
    private val uid = account.userId
    private val token = account.token

    private fun raw(id: String) = rawId(id)
    private fun wrap(id: String) = wrapId(ns, id)

    private fun headers() = headers(account.kind, client, token)

    private suspend fun get(path: String): JsonObject {
        val r = Http.get(base + path, headers())
        if (r.code == 401) throw ServerError("${account.kind.label} sign-in expired. Sign in again in Settings.", 401)
        if (!r.ok) throw ServerError("${account.kind.label} returned HTTP ${r.code}", r.code)
        return parseObj(r.body)
    }

    private suspend fun send(method: String, path: String, body: JsonObject? = null) {
        val r = Http.call(method, base + path, headers(), body?.toString() ?: if (method == "DELETE") null else "")
        if (!r.ok) throw ServerError("${account.kind.label} returned HTTP ${r.code}", r.code)
    }

    private fun tracks(o: JsonObject) = o.arr("Items").objs().map { parseTrack(it, account.kind, ns) }

    override suspend fun fetchTracks(favorites: MutableSet<String>): List<Track> {
        val out = ArrayList<Track>()
        var start = 0
        while (true) {
            val o = get(
                "/Users/$uid/Items?IncludeItemTypes=Audio&Recursive=true&Fields=$fields" +
                    "&EnableUserData=true&SortBy=SortName&SortOrder=Ascending&StartIndex=$start&Limit=1000",
            )
            val items = o.arr("Items").objs()
            for (j in items) {
                out += parseTrack(j, account.kind, ns)
                if (j.obj("UserData")?.bool("IsFavorite") == true) favorites += wrap(j.str("Id"))
            }
            start += items.size
            if (items.isEmpty() || start >= o.int("TotalRecordCount")) break
        }
        return out
    }

    override suspend fun playlists(): List<RemotePlaylist> =
        get("/Users/$uid/Items?IncludeItemTypes=Playlist&Recursive=true&Fields=ChildCount&SortBy=SortName").arr("Items").objs()
            .filter { it.str("MediaType", "Audio").let { m -> m == "Audio" || m.isEmpty() } }
            .map { j ->
                val tag = j.obj("ImageTags")?.str("Primary").orEmpty()
                val id = j.str("Id")
                RemotePlaylist(wrap(id), j.str("Name"), j.int("ChildCount"), if (tag.isNotEmpty()) "jfimg:$id:$tag" else null)
            }

    override suspend fun playlistTracks(id: String) = tracks(get("/Playlists/${raw(id)}/Items?UserId=$uid&Fields=$fields"))

    override suspend fun addToPlaylist(playlistId: String, ids: List<String>) {
        ids.chunked(50).forEach { chunk -> send("POST", "/Playlists/${raw(playlistId)}/Items?Ids=${chunk.joinToString(",") { raw(it) }}&UserId=$uid") }
    }

    override suspend fun createPlaylist(name: String, ids: List<String>) {
        if (emby) {
            // Emby takes these as URL parameters, not a JSON body.
            send("POST", "/Playlists?Name=${urlEnc(name)}&Ids=${ids.joinToString(",") { raw(it) }}&MediaType=Audio&UserId=$uid")
        } else {
            send("POST", "/Playlists", buildJsonObject {
                put("Name", name)
                put("Ids", JsonArray(ids.map { JsonPrimitive(raw(it)) }))
                put("UserId", uid)
                put("MediaType", "Audio")
            })
        }
    }

    override suspend fun setFavorite(id: String, favorite: Boolean) =
        send(if (favorite) "POST" else "DELETE", "/Users/$uid/FavoriteItems/${raw(id)}")

    override suspend fun artistBio(name: String): String? = runCatching {
        get("/Artists/${urlEnc(name)}?userId=$uid").str("Overview").ifBlank { null }
    }.getOrNull()

    override suspend fun quality(id: String): String? = runCatching {
        val src = get("/Users/$uid/Items/${raw(id)}?Fields=MediaSources").arr("MediaSources").objs().firstOrNull() ?: return null
        val audio = src.arr("MediaStreams").objs().firstOrNull { it.str("Type") == "Audio" }
        val codec = audio?.str("Codec").orEmpty().ifBlank { src.str("Container") }
        val bps = audio?.long("BitRate")?.takeIf { it > 0 } ?: src.long("Bitrate")
        qualityLabel(codec, bps / 1000).ifBlank { null }
    }.getOrNull()

    override suspend fun lyrics(id: String): String? = runCatching {
        if (emby) {
            val o = get("/Users/$uid/Items/${raw(id)}")
            val src = o.arr("MediaSources").objs().firstOrNull() ?: return null
            val sub = src.arr("MediaStreams").objs().firstOrNull { it.str("Type") == "Subtitle" } ?: return null
            val r = Http.get("$base/Videos/${raw(id)}/${src.str("Id")}/Subtitles/${sub.int("Index")}/Stream.js", headers())
            if (r.ok) embyEventsToLrc(parseObj(r.body)) else null
        } else {
            val r = Http.get("$base/Audio/$id/Lyrics", headers())
            if (r.ok) lyricsToLrc(parseObj(r.body)) else null
        }
    }.getOrNull()

    override suspend fun instantMix(id: String, library: List<Track>) =
        tracks(get("/Items/${raw(id)}/InstantMix?UserId=$uid&Limit=100&Fields=$fields"))

    override fun imageUrl(art: String, size: Int): String? {
        val parts = art.removePrefix("jfimg:").split(':')
        val id = parts.getOrNull(0)?.ifEmpty { null } ?: return null
        val tag = parts.getOrNull(1).orEmpty()
        return "$base/Items/$id/Images/Primary?maxHeight=$size&maxWidth=$size&quality=90" +
            (if (tag.isNotEmpty()) "&tag=$tag" else "") + "&$keyParam=$token"
    }

    private fun common() = "UserId=$uid&DeviceId=${urlEnc(client.deviceId)}&$keyParam=$token"

    override fun streamUrl(t: Track, kbps: Int, profile: StreamProfile, startMs: Long): String {
        val id = raw(t.id)
        val direct = profile.direct
        if (kbps <= 0 && (direct == null || t.container in direct)) return "$base/Audio/$id/stream?static=true&${common()}"
        // Converted: Opus where it plays (smaller, gapless), MP3 otherwise. Emby's converter is surer with MP3.
        val opus = profile.opus && !emby
        val codec = if (opus) "opus" else "mp3"
        val max = if (kbps <= 0) 320 else kbps
        val containers = (direct ?: setOf("opus", "ogg", "mp3", "aac")).joinToString(",")
        return "$base/Audio/$id/universal?${common()}&MaxStreamingBitrate=${max * 1000}&Container=$containers" +
            "&TranscodingContainer=$codec&TranscodingProtocol=http&AudioCodec=$codec&AudioBitRate=${max * 1000}" +
            (if (startMs > 0) "&StartTimeTicks=${startMs * 10_000}" else "")
    }

    private fun session(id: String) = "jw-${client.deviceId.take(8)}-${raw(id)}"

    private fun playBody(id: String, posMs: Long, paused: Boolean) = buildJsonObject {
        put("ItemId", raw(id))
        put("PositionTicks", posMs * 10_000)
        put("IsPaused", paused)
        put("CanSeek", true)
        put("PlayMethod", "DirectStream")
        if (emby) put("PlaySessionId", session(id))
    }

    override suspend fun reportStart(id: String, durationMs: Long) {
        runCatching { send("POST", "/Sessions/Playing", playBody(id, 0, false)) }
    }

    override suspend fun reportProgress(id: String, posMs: Long, paused: Boolean, durationMs: Long) {
        runCatching { send("POST", "/Sessions/Playing/Progress", JsonObject(playBody(id, posMs, paused) + ("EventName" to JsonPrimitive("timeupdate")))) }
    }

    override suspend fun reportStop(id: String, posMs: Long, durationMs: Long) {
        runCatching {
            send("POST", "/Sessions/Playing/Stopped", buildJsonObject {
                put("ItemId", raw(id))
                put("PositionTicks", posMs * 10_000)
                if (emby) put("PlaySessionId", session(id))
            })
        }
    }

    /** Jellyfin and Emby keep how often and when you last played each song: each play counts at that date. */
    override suspend fun playHistory(): List<com.andy.jellywave.mix.Listen> {
        val out = ArrayList<com.andy.jellywave.mix.Listen>()
        var start = 0
        while (true) {
            val o = get("/Users/$uid/Items?IncludeItemTypes=Audio&Recursive=true&Filters=IsPlayed&EnableUserData=true&Fields=$fields&StartIndex=$start&Limit=1000")
            val items = o.arr("Items").objs()
            for (j in items) {
                val ud = j.obj("UserData") ?: continue
                val at = parseDate(ud.str("LastPlayedDate")).takeIf { it > 0 } ?: continue
                val t = parseTrack(j, account.kind, ns)
                repeat(ud.int("PlayCount").coerceIn(0, 500)) { k ->
                    out += com.andy.jellywave.mix.Listen(at - k * 60L, t.durationMs, t.artistOrAlbumArtist, t.title, t.album, t.genre, t.key, if (emby) "emby" else "jellyfin")
                }
            }
            start += items.size
            if (items.isEmpty() || start >= o.int("TotalRecordCount")) break
        }
        return out
    }

    override suspend fun musicBrainzId(id: String): String? =
        runCatching { get("/Users/$uid/Items/${raw(id)}?Fields=ProviderIds").obj("ProviderIds")?.str("MusicBrainzRecording")?.ifEmpty { null } }.getOrNull()

    override suspend fun logout() {
        runCatching { send("POST", "/Sessions/Logout") }
    }

    companion object {
        private const val TRACK_FIELDS = "DateCreated,Genres,ParentId"

        fun apiBase(kind: ServerKind, server: String): String {
            val b = server.trimEnd('/')
            return if (kind == ServerKind.EMBY && !b.endsWith("/emby", ignoreCase = true)) "$b/emby" else b
        }

        fun keyParam(kind: ServerKind) = if (kind == ServerKind.EMBY) "api_key" else "ApiKey"

        private fun authValue(client: Client, token: String?): String {
            val device = client.deviceName.replace("\"", "")
            var h = "MediaBrowser Client=\"Sonicwave\", Device=\"$device\", DeviceId=\"${client.deviceId}\", Version=\"${client.version}\""
            if (!token.isNullOrEmpty()) h += ", Token=\"$token\""
            return h
        }

        fun headers(kind: ServerKind, client: Client, token: String?): Map<String, String> =
            if (kind == ServerKind.EMBY) {
                buildMap {
                    put("X-Emby-Authorization", authValue(client, token))
                    if (!token.isNullOrEmpty()) put("X-Emby-Token", token)
                }
            } else {
                mapOf("Authorization" to authValue(client, token))
            }

        private suspend fun post(kind: ServerKind, client: Client, url: String, body: JsonObject): JsonObject {
            val r = Http.call("POST", url, headers(kind, client, null), body.toString())
            if (r.code == 401) throw ServerError("Wrong username or password", 401)
            if (!r.ok) throw ServerError("Server returned HTTP ${r.code}", r.code)
            return parseObj(r.body)
        }

        /** Signs in with a password. Returns the new account (not saved yet). */
        suspend fun login(kind: ServerKind, client: Client, server: String, user: String, pass: String): ServerAccount {
            val url = ServerAddress.normalize(server)
            val body = buildJsonObject { put("Username", user); put("Pw", pass); put("Password", pass) }
            return account(kind, url, post(kind, client, "${apiBase(kind, url)}/Users/AuthenticateByName", body), user)
        }

        private suspend fun account(kind: ServerKind, url: String, json: JsonObject, fallbackName: String): ServerAccount {
            val u = json.obj("User") ?: JsonObject(emptyMap())
            val info = runCatching { parseObj(Http.get("${apiBase(kind, url)}/System/Info/Public").body) }.getOrDefault(JsonObject(emptyMap()))
            val serverId = info.str("Id").ifEmpty { json.str("ServerId") }
            return ServerAccount(
                id = newAccountId(),
                kind = kind,
                url = url,
                userId = u.str("Id"),
                userName = u.str("Name", fallbackName),
                token = json.str("AccessToken"),
                serverName = info.str("ServerName"),
                ns = if (kind == ServerKind.EMBY) "e" + serverId.filter { it.isLetterOrDigit() }.take(8) else "",
            )
        }

        /** Jellyfin Quick Connect: returns (secret, code); the code is entered on a device that's signed in. */
        suspend fun quickConnectStart(client: Client, server: String): Pair<String, String> {
            val url = ServerAddress.normalize(server)
            var r = Http.call("POST", "$url/QuickConnect/Initiate", headers(ServerKind.JELLYFIN, client, null))
            if (r.code == 404 || r.code == 405) r = Http.get("$url/QuickConnect/Initiate", headers(ServerKind.JELLYFIN, client, null))
            if (r.code == 401) throw ServerError("Quick Connect is turned off on this server", 401)
            if (!r.ok) throw ServerError("Server returned HTTP ${r.code}", r.code)
            val o = parseObj(r.body)
            return o.str("Secret") to o.str("Code")
        }

        suspend fun quickConnectPoll(client: Client, server: String, secret: String): Boolean {
            val r = Http.get("${ServerAddress.normalize(server)}/QuickConnect/Connect?secret=${urlEnc(secret)}", headers(ServerKind.JELLYFIN, client, null))
            if (!r.ok) throw ServerError("Server returned HTTP ${r.code}", r.code)
            return parseObj(r.body).bool("Authenticated")
        }

        /**
         * Signs in as whoever is signed in to Jellyfin's own web page in this browser ([token] is that page's): a Quick
         * Connect code approved with it. This app gets a sign-in of its own, so it never shares the page's.
         */
        suspend fun fromHostLogin(client: Client, server: String, token: String): ServerAccount {
            val (secret, code) = quickConnectStart(client, server)
            // The token alone, with no device of ours: the page's sign-in stays the page's. (Newer servers only take
            // the Authorization header, not X-Emby-Token.)
            val r = Http.call("POST", "${ServerAddress.normalize(server)}/QuickConnect/Authorize?code=${urlEnc(code)}", mapOf("Authorization" to "MediaBrowser Token=\"$token\""))
            if (!r.ok) throw ServerError("Server returned HTTP ${r.code}", r.code)
            return quickConnectFinish(client, server, secret)
        }

        suspend fun quickConnectFinish(client: Client, server: String, secret: String): ServerAccount {
            val url = ServerAddress.normalize(server)
            return account(ServerKind.JELLYFIN, url, post(ServerKind.JELLYFIN, client, "$url/Users/AuthenticateWithQuickConnect", buildJsonObject { put("Secret", secret) }), "")
        }

        fun parseTrack(j: JsonObject, kind: ServerKind = ServerKind.JELLYFIN, ns: String = ""): Track {
            val p = kind.keyPrefix
            val id = j.str("Id")
            val artists = j.arr("Artists").strings()
            val albumArtist = j.str("AlbumArtist")
            val album = j.str("Album").ifBlank { "Unknown album" }
            val albumId = j.str("AlbumId")
            val albumTag = j.str("AlbumPrimaryImageTag")
            val ownTag = j.obj("ImageTags")?.str("Primary").orEmpty()
            val art = when {
                albumId.isNotEmpty() && albumTag.isNotEmpty() -> "jfimg:$albumId:$albumTag"
                ownTag.isNotEmpty() -> "jfimg:$id:$ownTag"
                albumId.isNotEmpty() -> "jfimg:$albumId:"
                else -> null
            }
            val genres = j.arr("Genres").strings()
            return Track(
                key = "$p:${wrapId(ns, id)}",
                title = j.str("Name", "Unknown"),
                artist = artists.joinToString(", ").ifBlank { albumArtist.ifBlank { "Unknown artist" } },
                album = album,
                albumKey = if (albumId.isNotEmpty()) "$p:album:${wrapId(ns, albumId)}" else "$p:album:${album.lowercase()}|${albumArtist.lowercase()}",
                albumArtist = albumArtist,
                durationMs = j.long("RunTimeTicks") / 10_000,
                trackNo = j.int("IndexNumber"),
                discNo = j.int("ParentIndexNumber", 1).coerceAtLeast(1),
                year = j.int("ProductionYear"),
                uri = id,
                art = art,
                container = j.str("Container").substringBefore(',').lowercase(),
                genre = genres.firstOrNull().orEmpty(),
                genres = if (genres.size > 1) genres.joinToString("|") else "",
                addedAt = parseDate(j.str("DateCreated")),
                gainDb = j.doubleOrNull("NormalizationGain")?.toFloat(),
            )
        }

        fun parseDate(s: String): Long {
            if (s.isEmpty()) return 0
            return runCatching { Instant.parse(s).epochSeconds }
                .recoverCatching { Instant.parse(s.take(19) + "Z").epochSeconds }
                .getOrDefault(0)
        }

        private fun stamp(ticks: Long): String {
            val ms = ticks / 10_000
            fun two(n: Long) = n.toString().padStart(2, '0')
            return "${two(ms / 60000)}:${two((ms / 1000) % 60)}.${two((ms % 1000) / 10)}"
        }

        /** Jellyfin's lyrics JSON as LRC text (word cues written as <mm:ss.xx> before each word), or null. */
        fun lyricsToLrc(o: JsonObject): String? {
            val lines = o["Lyrics"] as? JsonArray ?: return null
            val sb = StringBuilder()
            for (l in lines.objs()) {
                var t = l.str("Text")
                if (l.has("Start")) sb.append("[").append(stamp(l.long("Start"))).append("]")
                val cues = l.arr("Cues").objs().filter { it.has("Start") }
                if (cues.isNotEmpty()) {
                    val marks = cues.map { it.int("Position").coerceIn(0, t.length) to it.long("Start") }
                        .distinctBy { it.first }.sortedByDescending { it.first }
                    val b = StringBuilder(t)
                    marks.forEach { (pos, start) -> b.insert(pos, "<${stamp(start)}>") }
                    t = b.toString()
                }
                sb.append(t).append('\n')
            }
            return sb.toString().ifBlank { null }
        }

        /** Emby's subtitle JSON ({"TrackEvents":[{"Text","StartPositionTicks"}]}) as LRC text, or null. */
        fun embyEventsToLrc(o: JsonObject): String? {
            val ev = o["TrackEvents"] as? JsonArray ?: return null
            val sb = StringBuilder()
            for (e in ev.objs()) {
                if (e.has("StartPositionTicks")) sb.append("[").append(stamp(e.long("StartPositionTicks"))).append("]")
                sb.append(e.str("Text")).append('\n')
            }
            return sb.toString().ifBlank { null }
        }
    }
}
