package com.andy.jellywave

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * How a song is stored, for the tag at the top of the player: its format and bitrate ("FLAC • 1,008 kbps"). Asked of the server
 * for the playing song (its file's audio stream) and remembered.
 */
object Quality {
    private val memory = ConcurrentHashMap<String, String>()

    /** "FLAC • 1,008 kbps" style, or "" when unknown. */
    /** The label if it's known already. */
    fun cached(key: String): String? = memory[key]

    suspend fun of(t: Track): String = memory[t.key] ?: withContext(Dispatchers.IO) {
        val q = runCatching { fetch(t) }.getOrNull().orEmpty()
        if (q.isNotEmpty()) memory[t.key] = q
        q
    }

    private suspend fun fetch(t: Track): String {
        if (t.source != Source.JELLYFIN || !Server.owns(t) || !Server.signedIn || Settings.offline) return t.container.uppercase()
        val base = JellyfinApi.apiBase(Server.kind, Settings.server)
        val req = Request.Builder().url("$base/Users/${Settings.userId}/Items/${t.id.substringAfter('~')}?Fields=MediaSources")
            .apply { (Server.api.authHeaders() + ("Accept" to "application/json")).forEach { (k, v) -> header(k, v) } }.build()
        val o = Server.http.newCall(req).await().use { r -> if (r.isSuccessful) JSONObject(r.body!!.string()) else return "" }
        val src = o.optJSONArray("MediaSources")?.optJSONObject(0) ?: return ""
        val streams = src.optJSONArray("MediaStreams")
        val audio = (0 until (streams?.length() ?: 0)).map { streams!!.getJSONObject(it) }.firstOrNull { it.optString("Type") == "Audio" }
        val codec = (audio?.optString("Codec").orEmpty().ifBlank { src.optString("Container") }).lowercase()
        val name = when (codec) {
            "flac" -> "FLAC"; "alac" -> "ALAC"; "mp3" -> "MP3"; "aac" -> "AAC"; "opus" -> "Opus"; "vorbis" -> "Ogg Vorbis"
            "wav", "pcm_s16le", "pcm_s24le" -> "WAV"; "dsd", "dsf" -> "DSD"; "ape" -> "APE"; "wavpack", "wv" -> "WavPack"
            else -> codec.uppercase()
        }
        val kbps = ((audio?.optLong("BitRate", 0) ?: 0L).takeIf { it > 0 } ?: src.optLong("Bitrate", 0)) / 1000
        // The format and the bitrate, e.g. "FLAC • 1,008 kbps".
        return listOf(name, if (kbps > 0) "%,d kbps".format(kbps) else "").filter { it.isNotBlank() }.joinToString(" • ")
    }

    /** What actually reaches the phone, when the streaming setting converts it ("" = the original file). */
    fun streamedAs(t: Track): String {
        if (t.source != Source.JELLYFIN || Downloads.has(t.id)) return ""
        val q = Server.streamQuality()
        return if (q > 0) "streaming at $q kbps" else ""
    }
}
