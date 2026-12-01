package com.andy.jellywave

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.andy.jellywave.mix.SoundMap
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * The sound map from your PC (see shared Sonic.kt and the PC's sound.py): what every song sounds like, for sonic
 * radio, Sonic Adventure and sentence playlists. Downloaded from <Jellyfin address>/jellywave/voice/sound/ (about
 * 5 MB, only when it changed) and kept on the phone, so it works offline too. Only Andyfin has it.
 */
object Sound {
    @Volatile var map: SoundMap? = null
        private set
    /** Songs on the map, for the UI (0 = no map yet). */
    var songs by mutableStateOf(0)
        private set

    private val io = Executors.newSingleThreadExecutor()
    private val file get() = File(Library.app.filesDir, "sound.bin")
    private val http by lazy { Server.http.newBuilder().readTimeout(40, TimeUnit.SECONDS).build() }
    private fun url(path: String) = Settings.server.trimEnd('/') + "/jellywave/voice/sound/" + path

    /** Reads the saved map (off the main thread). */
    fun init() = io.execute {
        runCatching { if (file.exists()) use(SoundMap.parse(file.readBytes())) }
    }

    private fun use(m: SoundMap?) {
        map = m
        val n = m?.size ?: 0
        android.os.Handler(android.os.Looper.getMainLooper()).post { songs = n }
    }

    /** Downloads a newer map if the PC made one. Safe to call often (asks at most every few hours). */
    fun refresh(force: Boolean = false) {
        // The web version doesn't make the page wait for the download.
        if (WebHost.isWeb) webScope.launch { refreshNow(force) } else io.execute { kotlinx.coroutines.runBlocking { refreshNow(force) } }
    }
    private val webScope by lazy { kotlinx.coroutines.MainScope() }

    private suspend fun refreshNow(force: Boolean) {
        if (!Server.hasCompanion || !Server.online()) return
        val p = Settings.prefs
        if (!force && System.currentTimeMillis() - p.getLong("sound_checked", 0) < 3 * 3600_000L && map != null) return
        runCatching {
            val etag = if (file.exists()) p.getString("sound_etag", "").orEmpty() else ""
            val req = Request.Builder().url(url("vectors")).header("Authorization", Server.authHeader())
                .apply { if (etag.isNotEmpty()) header("If-None-Match", etag) }.build()
            http.newCall(req).await().use { r ->
                p.edit().putLong("sound_checked", System.currentTimeMillis()).apply()
                if (r.code == 304 || !r.isSuccessful) return@use
                val bytes = r.body?.bytes() ?: return@use
                val m = SoundMap.parse(bytes) ?: return@use
                val tmp = File(file.parentFile, "sound.bin.tmp")
                tmp.writeBytes(bytes)
                tmp.renameTo(file)
                p.edit().putString("sound_etag", r.header("ETag").orEmpty()).apply()
                use(m)
            }
        }
    }

    /** Sentences as points on the map, heard by the PC; null when it can't be asked. Blocking. */
    fun textVectors(texts: List<String>): List<FloatArray>? {
        if (texts.isEmpty() || !Server.hasCompanion || !Server.online()) return null
        return runCatching {
            val body = JSONObject().put("texts", JSONArray(texts)).toString().toRequestBody("application/json".toMediaType())
            val req = Request.Builder().url(url("text")).header("Authorization", Server.authHeader()).post(body).build()
            http.newCall(req).execute().use { r ->
                if (!r.isSuccessful) return null
                val arr = JSONObject(r.body?.string() ?: "{}").getJSONArray("vectors")
                (0 until arr.length()).map { i -> val a = arr.getJSONArray(i); FloatArray(a.length()) { a.getDouble(it).toFloat() } }
            }
        }.getOrNull()
    }

    /** True when this song is on the map. */
    fun has(t: Track): Boolean = (map?.rowOfKey(t.key) ?: -1) >= 0
}
