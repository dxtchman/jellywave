package com.andy.jellywave.core

import kotlinx.serialization.Serializable

enum class ServerKind(val label: String, val keyPrefix: String) {
    JELLYFIN("Jellyfin", "jf"),
    EMBY("Emby", "emby"),
    PLEX("Plex", "plex"),
    /** Navidrome, or any other Subsonic-compatible server. */
    SUBSONIC("Subsonic", "sub");

    companion object {
        fun of(name: String?): ServerKind = entries.firstOrNull { it.name == name } ?: JELLYFIN
    }
}

/**
 * One saved sign-in. [ns] keeps song ids of different servers apart: empty for Jellyfin (its ids are unique
 * everywhere), a short id of the server for Emby and Plex. Same fields as the Android app's accounts.
 */
@Serializable
data class ServerAccount(
    val id: String,
    val kind: ServerKind,
    val url: String,
    val userId: String,
    val userName: String,
    val token: String,
    val serverName: String,
    val ns: String = "",
    val machineId: String = "",
    /** Plex: every address the server answers at, newline-separated, best first. */
    val alt: String = "",
) {
    val title: String get() = serverName.ifBlank { url.substringAfter("://").substringBefore('/') }
}

/** What this device can play directly; anything else the server converts. */
data class StreamProfile(
    /** File formats played as they are, or null for "anything" (desktop: FFmpeg plays everything). */
    val direct: Set<String>?,
    /** Whether converted streams can be Ogg Opus (smaller, gapless); otherwise MP3. */
    val opus: Boolean,
)

/** This app on this device, as servers see it. */
data class Client(val deviceId: String, val deviceName: String, val platform: String, val version: String = "0.2")

/** Everything the shared app needs from a media server. Ids are [Track.id]s of this server's songs. */
interface MediaServer {
    val account: ServerAccount
    val kind: ServerKind get() = account.kind

    /** Every song; fills [favorites] with the ids of hearted songs. */
    suspend fun fetchTracks(favorites: MutableSet<String>): List<Track>
    suspend fun playlists(): List<RemotePlaylist>
    suspend fun playlistTracks(id: String): List<Track>
    suspend fun setFavorite(id: String, favorite: Boolean)
    /** Makes a playlist on the server with these songs. */
    suspend fun createPlaylist(name: String, ids: List<String>)
    /** Adds songs to the end of one of the server's playlists. */
    suspend fun addToPlaylist(playlistId: String, ids: List<String>)
    /** How the song's file is stored, for the tag at the top of the player ("FLAC • 1,008 kbps"), or null. */
    suspend fun quality(id: String): String? = null
    /** The server's bio of an artist (may contain HTML), or null. */
    suspend fun artistBio(name: String): String? = null
    /** LRC (or plain) lyrics text, or null. */
    suspend fun lyrics(id: String): String?
    /** Songs like this one (or this album), best first. [library] helps servers without their own mixes. */
    suspend fun instantMix(id: String, library: List<Track>): List<Track>

    fun imageUrl(art: String, size: Int = 600): String?
    /**
     * Where to stream a song from. [kbps] 0 means the original file. [startMs] starts a converted stream part way
     * in (a live conversion can't be seeked, so seeking asks the server for a new one).
     */
    fun streamUrl(t: Track, kbps: Int, profile: StreamProfile, startMs: Long = 0): String

    /** False for live conversions, which can only be started at a point ([streamUrl] with startMs), not seeked. */
    fun seekable(url: String): Boolean = !url.contains("/universal") && !url.contains("/transcode/")
    /** Called (off the main thread) right before [url] is fetched; Plex needs to be asked first. */
    suspend fun prepareStream(url: String) {}

    suspend fun reportStart(id: String, durationMs: Long)
    suspend fun reportProgress(id: String, posMs: Long, paused: Boolean, durationMs: Long)
    suspend fun reportStop(id: String, posMs: Long, durationMs: Long)

    suspend fun logout()

    /** The song's MusicBrainz recording id, if the server knows it (for credits). */
    suspend fun musicBrainzId(id: String): String? = null

    /** Your plays on the server, for Stats and Wrapped: every play (Plex) or play counts (Jellyfin, Emby). */
    suspend fun playHistory(): List<com.andy.jellywave.mix.Listen> = emptyList()

    /** When the server can't be reached: tries its other addresses. Returns the account with the one that works. */
    suspend fun reconnect(): ServerAccount? = null
}

fun serverFor(a: ServerAccount, client: Client): MediaServer = when (a.kind) {
    ServerKind.JELLYFIN, ServerKind.EMBY -> JellyfinClient(a, client)
    ServerKind.PLEX -> PlexClient(a, client)
    ServerKind.SUBSONIC -> SubsonicClient(a, client)
}

/** "FLAC • 1,008 kbps" from a codec or file type and a bitrate (kbps, 0 when unknown). */
fun qualityLabel(codec: String, kbps: Long): String {
    val name = when (val c = codec.lowercase()) {
        "flac" -> "FLAC"; "alac" -> "ALAC"; "mp3" -> "MP3"; "aac", "m4a" -> "AAC"; "opus" -> "Opus"; "vorbis", "ogg" -> "Ogg Vorbis"
        "wav", "pcm_s16le", "pcm_s24le" -> "WAV"; "dsd", "dsf" -> "DSD"; "ape" -> "APE"; "wavpack", "wv" -> "WavPack"
        else -> c.uppercase()
    }
    val rate = if (kbps > 0) kbps.toString().reversed().chunked(3).joinToString(",").reversed() + " kbps" else ""
    return listOf(name, rate).filter { it.isNotBlank() }.joinToString(" • ")
}

/** "http(s)://..." from what was typed: https for domain names, http for home addresses (like the Android app). */
object ServerAddress {
    private val localSuffixes = listOf(".local", ".lan", ".home", ".internal", ".home.arpa", ".localdomain")
    private val ipv4 = Regex("""\d{1,3}(\.\d{1,3}){3}""")

    fun normalize(input: String): String {
        val s = input.trim().trimEnd('/')
        if (s.startsWith("http://", ignoreCase = true) || s.startsWith("https://", ignoreCase = true)) return s
        return (if (isLocal(s)) "http://" else "https://") + s
    }

    fun isLocal(address: String): Boolean {
        val hostPort = address.substringBefore('/')
        if (hostPort.startsWith("[") || hostPort.count { it == ':' } > 1) return true
        val host = hostPort.substringBefore(':').lowercase()
        val port = hostPort.substringAfter(':', "")
        if (port.isNotEmpty()) return port != "443" && port != "8920"
        return host == "localhost" || !host.contains('.') || ipv4.matches(host) || localSuffixes.any { host.endsWith(it) }
    }
}

internal fun wrapId(ns: String, raw: String) = if (ns.isEmpty() || raw.isEmpty()) raw else "$ns~$raw"
internal fun rawId(id: String) = id.substringAfter('~')

internal fun newAccountId(): String = "s" + (1..8).map { "abcdefghijklmnopqrstuvwxyz0123456789".random() }.joinToString("")
