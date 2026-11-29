package com.andy.jellywave.core

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.andy.jellywave.mix.SoundMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put

/**
 * The sound map from the user's PC (shared Sonic.kt; the PC's sound.py): what every song sounds like, for sonic
 * radio, Sonic Adventure and sentence playlists. Kept in the data folder so it works offline. Only a Jellyfin
 * server with the PC companion (Andyfin) has it.
 */
class SoundStore(private val app: AppState) {
    var map by mutableStateOf<SoundMap?>(null)
        private set

    private fun base(): String? = app.active?.takeIf { it.kind == ServerKind.JELLYFIN }?.url?.trimEnd('/')?.plus("/jellywave/voice/sound/")
    private fun headers(): Map<String, String> = app.active?.let { JellyfinClient.headers(it.kind, app.client, it.token) }.orEmpty()
    private val file = "sound.bin"

    suspend fun load() {
        if (map != null) return
        map = withContext(Dispatchers.Default) { app.files.readBytes(file)?.let { SoundMap.parse(it) } }
    }

    /** Downloads a newer map when the PC made one. */
    suspend fun refresh() {
        val b = base() ?: return
        load()
        val prefs = app.platform.settings
        val etag = if (map != null) prefs.getString("sound_etag", "") else ""
        val h = if (etag.isNotEmpty()) headers() + ("If-None-Match" to etag) else headers()
        val (code, bytes, tag) = runCatching { Http.bytes(b + "vectors", h) }.getOrNull() ?: return
        if (code != 200 || bytes.isEmpty()) return
        val m = withContext(Dispatchers.Default) { SoundMap.parse(bytes) } ?: return
        app.files.writeBytes(file, bytes)
        prefs.putString("sound_etag", tag.orEmpty())
        map = m
    }

    /** Sentences as points on the map, heard by the PC; null when it can't be asked. */
    suspend fun text(texts: List<String>): List<FloatArray>? {
        val b = base() ?: return null
        if (texts.isEmpty()) return null
        val body = buildJsonObject { put("texts", JsonArray(texts.map { JsonPrimitive(it) })) }
        val r = runCatching { Http.call("POST", b + "text", headers(), body.toString(), timeoutMs = 40_000) }.getOrNull() ?: return null
        if (!r.ok) return null
        return parseObj(r.body).arr("vectors").map { row ->
            val a = row as? JsonArray ?: return null
            FloatArray(a.size) { i -> ((a[i] as? JsonPrimitive)?.doubleOrNull ?: 0.0).toFloat() }
        }
    }

    fun has(t: Track): Boolean = (map?.rowOfKey(t.key) ?: -1) >= 0
}
