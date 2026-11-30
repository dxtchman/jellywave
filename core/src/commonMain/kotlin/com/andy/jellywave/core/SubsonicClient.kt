package com.andy.jellywave.core

import kotlinx.serialization.json.JsonObject

/**
 * A Navidrome server, or any other Subsonic-compatible one (the iPhone app's side; the Android and desktop apps
 * have their own SubsonicApi), through the Subsonic API with OpenSubsonic's additions where the server has them.
 * Signing in keeps a salted token, never the password: every request carries the user name, the salt and
 * md5(password + salt).
 */
class SubsonicClient(override val account: ServerAccount, private val client: Client) : MediaServer {
    private val ns get() = account.ns
    private fun base() = account.url.trimEnd('/')
    private fun url(method: String, params: String = "") =
        "${base()}/rest/$method.view?${authQuery(account.userId, account.token)}${if (params.isEmpty()) "" else "&$params"}"

    private suspend fun call(method: String, params: String = ""): JsonObject {
        val r = Http.get(url(method, params))
        if (r.code == 401) throw ServerError("The server didn't accept the sign-in. Sign in again in Settings.", 401)
        if (!r.ok) throw ServerError("The server returned HTTP ${r.code}", r.code)
        return parseResponse(r.body)
    }

    override suspend fun fetchTracks(favorites: MutableSet<String>): List<Track> {
        val songs = allBySearch("").ifEmpty { allBySearch("\"\"") }.ifEmpty { allByAlbums() }
        return songs.map { j ->
            if (j.has("starred")) favorites += wrapId(ns, j.str("id"))
            parseSong(j, ns)
        }
    }

    private suspend fun allBySearch(query: String): List<JsonObject> {
        val out = ArrayList<JsonObject>()
        var offset = 0
        while (true) {
            val r = runCatching { call("search3", "query=${urlEnc(query)}&songCount=$PAGE&songOffset=$offset&artistCount=0&albumCount=0") }.getOrNull() ?: break
            val page = r.obj("searchResult3")?.arr("song")?.objs().orEmpty()
            out += page
            offset += page.size
            if (page.size < PAGE) break
        }
        return out
    }

    private suspend fun allByAlbums(): List<JsonObject> {
        val ids = ArrayList<String>()
        var offset = 0
        while (true) {
            val page = call("getAlbumList2", "type=alphabeticalByName&size=500&offset=$offset").obj("albumList2")?.arr("album")?.objs().orEmpty()
            ids += page.map { it.str("id") }
            offset += page.size
            if (page.size < 500) break
        }
        return ids.flatMap { id -> runCatching { call("getAlbum", "id=${urlEnc(id)}").obj("album")?.arr("song")?.objs().orEmpty() }.getOrDefault(emptyList()) }
    }

    override suspend fun playlists(): List<RemotePlaylist> =
        call("getPlaylists").obj("playlists")?.arr("playlist")?.objs().orEmpty().map { j ->
            val cover = j.str("coverArt")
            RemotePlaylist(wrapId(ns, j.str("id")), j.str("name"), j.int("songCount"), if (cover.isNotEmpty()) "subimg:$cover" else null)
        }

    override suspend fun playlistTracks(id: String): List<Track> =
        call("getPlaylist", "id=${urlEnc(rawId(id))}").obj("playlist")?.arr("entry")?.objs().orEmpty().map { parseSong(it, ns) }

    override suspend fun setFavorite(id: String, favorite: Boolean) {
        call(if (favorite) "star" else "unstar", "id=${urlEnc(rawId(id))}")
    }

    override suspend fun addToPlaylist(playlistId: String, ids: List<String>) {
        ids.chunked(50).forEach { chunk ->
            call("updatePlaylist", "playlistId=${urlEnc(rawId(playlistId))}&" + chunk.joinToString("&") { "songIdToAdd=${urlEnc(rawId(it))}" })
        }
    }

    override suspend fun createPlaylist(name: String, ids: List<String>) {
        call("createPlaylist", "name=${urlEnc(name)}" + ids.joinToString("") { "&songId=${urlEnc(rawId(it))}" })
    }

    override suspend fun artistBio(name: String): String? = runCatching {
        val found = call("search3", "query=${urlEnc(name)}&artistCount=10&albumCount=0&songCount=0").obj("searchResult3")?.arr("artist")?.objs().orEmpty()
        val a = found.firstOrNull { it.str("name").equals(name, ignoreCase = true) } ?: return null
        call("getArtistInfo2", "id=${urlEnc(a.str("id"))}").obj("artistInfo2")?.str("biography")?.ifBlank { null }
    }.getOrNull()

    override suspend fun quality(id: String): String? = runCatching {
        val s = call("getSong", "id=${urlEnc(rawId(id))}").obj("song") ?: return null
        qualityLabel(s.str("suffix").ifBlank { s.str("contentType").substringAfter('/') }, s.long("bitRate")).ifBlank { null }
    }.getOrNull()

    override suspend fun lyrics(id: String): String? = runCatching {
        val all = call("getLyricsBySongId", "id=${urlEnc(rawId(id))}").obj("lyricsList")?.arr("structuredLyrics")?.objs().orEmpty()
        val pick = all.firstOrNull { it.bool("synced") } ?: all.firstOrNull() ?: return@runCatching null
        structuredToLrc(pick).ifBlank { null }
    }.getOrNull()

    override suspend fun instantMix(id: String, library: List<Track>): List<Track> {
        val similar = runCatching { call("getSimilarSongs", "id=${urlEnc(rawId(id))}&count=60").obj("similarSongs")?.arr("song")?.objs().orEmpty().map { parseSong(it, ns) } }
            .getOrDefault(emptyList())
        if (similar.size >= 10) return similar
        val seed = library.filter { it.id == id || it.albumKey.endsWith(id) }
        val genres = seed.flatMap { it.genreList }.toSet()
        val artists = seed.map { it.artistOrAlbumArtist }.toSet()
        val pool = library.filter { t -> t.artistOrAlbumArtist in artists || t.genreList.any { it in genres } }
        return (seed.take(1) + (similar + pool.shuffled()).distinctBy { it.key }.filter { it.key != seed.firstOrNull()?.key }).take(100)
    }

    override fun imageUrl(art: String, size: Int): String? {
        val cover = art.removePrefix("subimg:").ifEmpty { return null }
        return url("getCoverArt", "id=${urlEnc(cover)}&size=$size")
    }

    override fun streamUrl(t: Track, kbps: Int, profile: StreamProfile, startMs: Long): String {
        val id = urlEnc(rawId(t.id))
        val direct = profile.direct == null || t.container.lowercase() in profile.direct
        return if (kbps <= 0 && direct) url("stream", "id=$id&format=raw")
        else url("stream", "id=$id&format=${if (profile.opus) "opus" else "mp3"}&maxBitRate=${if (kbps > 0) kbps else 320}" +
            if (startMs > 0) "&timeOffset=${startMs / 1000}" else "")
    }

    override fun seekable(url: String): Boolean = url.contains("format=raw")

    override suspend fun reportStart(id: String, durationMs: Long) {
        runCatching { call("scrobble", "id=${urlEnc(rawId(id))}&submission=false") }
    }

    override suspend fun reportProgress(id: String, posMs: Long, paused: Boolean, durationMs: Long) {}

    override suspend fun reportStop(id: String, posMs: Long, durationMs: Long) {
        if (durationMs <= 0 || posMs < minOf(durationMs / 2, 240_000L)) return
        runCatching { call("scrobble", "id=${urlEnc(rawId(id))}&submission=true") }
    }

    override suspend fun logout() {}

    override suspend fun playHistory(): List<com.andy.jellywave.mix.Listen> {
        val out = ArrayList<com.andy.jellywave.mix.Listen>()
        for (j in allBySearch("").ifEmpty { allBySearch("\"\"") }) {
            val count = j.int("playCount").coerceIn(0, 500)
            if (count == 0) continue
            val at = parseTime(j.str("played")) ?: continue
            val t = parseSong(j, ns)
            repeat(count) { k -> out += com.andy.jellywave.mix.Listen(at - k * 60L, t.durationMs, t.artistOrAlbumArtist, t.title, t.album, t.genre, t.key, "subsonic") }
        }
        return out
    }

    companion object {
        private const val PAGE = 500
        private const val API_VERSION = "1.16.1"

        /** The sign-in part of every request, from the user name and the saved "salt:token". */
        fun authQuery(user: String, saved: String): String {
            val salt = saved.substringBefore(':')
            val token = saved.substringAfter(':', "")
            return "u=${urlEnc(user)}&t=$token&s=$salt&v=$API_VERSION&c=Sonicwave&f=json"
        }

        /** What's saved instead of the password: a random salt and md5(password + salt). */
        fun savedToken(password: String, salt: String = (1..12).map { "abcdefghijklmnopqrstuvwxyz0123456789".random() }.joinToString("")): String =
            "$salt:${Md5.hex(password + salt)}"

        /** The "subsonic-response" of an answer, or an error with the server's own message. */
        fun parseResponse(body: String): JsonObject {
            val o = runCatching { parseObj(body).obj("subsonic-response") }.getOrNull()
                ?: throw ServerError("That doesn't look like a Navidrome or Subsonic server")
            if (o.str("status") != "ok") {
                val e = o.obj("error")
                throw ServerError(
                    when (e?.int("code")) {
                        40 -> "Wrong user name or password"
                        41 -> "This server doesn't allow token sign-in; turn it on in the server's settings"
                        50 -> "That user isn't allowed to do that on the server"
                        else -> e?.str("message")?.ifBlank { null } ?: "The server said no"
                    },
                    e?.int("code") ?: 0,
                )
            }
            return o
        }

        /** Signs in. Returns the new account (not saved yet). */
        suspend fun login(client: Client, server: String, user: String, password: String): ServerAccount {
            val url = ServerAddress.normalize(server)
            val token = savedToken(password)
            val r = Http.get("$url/rest/ping.view?${authQuery(user, token)}")
            if (!r.ok) throw ServerError("The server returned HTTP ${r.code}", r.code)
            val ping = parseResponse(r.body)
            val type = ping.str("type").ifBlank { "Subsonic" }.replaceFirstChar { it.uppercase() }
            return ServerAccount(
                id = newAccountId(), kind = ServerKind.SUBSONIC, url = url, userId = user, userName = user,
                token = token, serverName = type, ns = "s" + Md5.hex("$url|$user").take(8),
            )
        }

        fun parseTime(s: String): Long? = if (s.isBlank()) null else runCatching { kotlinx.datetime.Instant.parse(s).epochSeconds }
            .recoverCatching { kotlinx.datetime.Instant.parse(s.take(19) + "Z").epochSeconds }.getOrNull()

        /** OpenSubsonic's timed lyrics as LRC text. */
        fun structuredToLrc(o: JsonObject): String {
            val synced = o.bool("synced")
            val offset = o.long("offset")
            return o.arr("line").objs().joinToString("\n") { l ->
                val text = l.str("value")
                if (!synced) text else {
                    val ms = (l.long("start") + offset).coerceAtLeast(0)
                    fun two(n: Long) = n.toString().padStart(2, '0')
                    "[${two(ms / 60_000)}:${two((ms / 1000) % 60)}.${two((ms % 1000) / 10)}]$text"
                }
            }
        }

        /** A song from the server's JSON. */
        fun parseSong(j: JsonObject, ns: String = ""): Track {
            val id = j.str("id")
            val artist = j.str("displayArtist").ifBlank { j.str("artist") }.ifBlank { "Unknown artist" }
            val albumArtist = j.str("displayAlbumArtist")
                .ifBlank { j.arr("albumArtists").objs().firstOrNull()?.str("name").orEmpty() }
                .ifBlank { j.str("artist") }
            val album = j.str("album").ifBlank { "Unknown album" }
            val albumId = j.str("albumId")
            val cover = j.str("coverArt")
            val genres = j.arr("genres").objs().map { it.str("name") }.filter { it.isNotBlank() }.ifEmpty { listOfNotNull(j.str("genre").ifBlank { null }) }
            val gain = j.obj("replayGain")?.doubleOrNull("trackGain")?.toFloat()
            return Track(
                key = "sub:${wrapId(ns, id)}",
                title = j.str("title", "Unknown"),
                artist = artist,
                album = album,
                albumKey = if (albumId.isNotEmpty()) "sub:album:${wrapId(ns, albumId)}" else "sub:album:${album.lowercase()}|${albumArtist.lowercase()}",
                albumArtist = albumArtist,
                durationMs = j.long("duration") * 1000,
                trackNo = j.int("track"),
                discNo = j.int("discNumber", 1).coerceAtLeast(1),
                year = j.int("year"),
                uri = "",
                art = if (cover.isNotEmpty()) "subimg:$cover" else null,
                container = j.str("suffix").lowercase(),
                genre = genres.firstOrNull().orEmpty(),
                genres = if (genres.size > 1) genres.joinToString("|") else "",
                addedAt = parseTime(j.str("created")) ?: 0L,
                gainDb = gain,
            )
        }
    }
}

/** MD5 in plain Kotlin (the iPhone side has no java.security), for Subsonic's sign-in token. */
object Md5 {
    private val s = intArrayOf(
        7, 12, 17, 22, 7, 12, 17, 22, 7, 12, 17, 22, 7, 12, 17, 22,
        5, 9, 14, 20, 5, 9, 14, 20, 5, 9, 14, 20, 5, 9, 14, 20,
        4, 11, 16, 23, 4, 11, 16, 23, 4, 11, 16, 23, 4, 11, 16, 23,
        6, 10, 15, 21, 6, 10, 15, 21, 6, 10, 15, 21, 6, 10, 15, 21,
    )
    private val k = IntArray(64) { i -> (kotlin.math.abs(kotlin.math.sin((i + 1).toDouble())) * 4294967296.0).toLong().toInt() }

    fun hex(text: String): String = digest(text.encodeToByteArray()).joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }

    fun digest(input: ByteArray): ByteArray {
        val bitLen = input.size.toLong() * 8
        val padLen = ((56 - (input.size + 1) % 64) + 64) % 64
        val msg = ByteArray(input.size + 1 + padLen + 8)
        input.copyInto(msg)
        msg[input.size] = 0x80.toByte()
        for (i in 0 until 8) msg[msg.size - 8 + i] = (bitLen ushr (8 * i)).toByte()
        var a0 = 0x67452301
        var b0 = 0xefcdab89.toInt()
        var c0 = 0x98badcfe.toInt()
        var d0 = 0x10325476
        val m = IntArray(16)
        for (chunk in 0 until msg.size / 64) {
            for (i in 0 until 16) {
                val o = chunk * 64 + i * 4
                m[i] = (msg[o].toInt() and 0xFF) or ((msg[o + 1].toInt() and 0xFF) shl 8) or ((msg[o + 2].toInt() and 0xFF) shl 16) or ((msg[o + 3].toInt() and 0xFF) shl 24)
            }
            var a = a0; var b = b0; var c = c0; var d = d0
            for (i in 0 until 64) {
                val f: Int
                val g: Int
                when (i / 16) {
                    0 -> { f = (b and c) or (b.inv() and d); g = i }
                    1 -> { f = (d and b) or (d.inv() and c); g = (5 * i + 1) % 16 }
                    2 -> { f = b xor c xor d; g = (3 * i + 5) % 16 }
                    else -> { f = c xor (b or d.inv()); g = (7 * i) % 16 }
                }
                val t = d
                d = c
                c = b
                b += (a + f + k[i] + m[g]).rotateLeft(s[i])
                a = t
            }
            a0 += a; b0 += b; c0 += c; d0 += d
        }
        val out = ByteArray(16)
        for ((n, v) in listOf(a0, b0, c0, d0).withIndex()) for (i in 0 until 4) out[n * 4 + i] = (v ushr (8 * i)).toByte()
        return out
    }
}
