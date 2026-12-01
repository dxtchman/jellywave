package com.andy.jellywave

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** Reads 16-bit PCM WAV files (what the PC voice sends). Plain Kotlin, so it's unit tested. */
object Wav {
    class Pcm(val samples: FloatArray, val sampleRate: Int)

    fun parse(bytes: ByteArray): Pcm {
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        fun tag(at: Int) = String(bytes, at, 4, Charsets.US_ASCII)
        require(bytes.size >= 12 && tag(0) == "RIFF" && tag(8) == "WAVE") { "not a WAV file" }
        var pos = 12
        var rate = 0
        var channels = 0
        var bits = 0
        while (pos + 8 <= bytes.size) {
            val id = tag(pos)
            val len = b.getInt(pos + 4)
            val body = pos + 8
            if (id == "fmt ") {
                require(b.getShort(body).toInt() == 1) { "WAV isn't plain PCM" }
                channels = b.getShort(body + 2).toInt()
                rate = b.getInt(body + 4)
                bits = b.getShort(body + 14).toInt()
            } else if (id == "data") {
                require(bits == 16 && channels >= 1 && rate > 0) { "unsupported WAV ($bits-bit, $channels channels)" }
                val end = minOf(bytes.size, body + if (len < 0) Int.MAX_VALUE else len)
                val frames = (end - body) / (2 * channels)
                val out = FloatArray(frames)
                for (i in 0 until frames) {
                    // Mixes stereo down to mono.
                    var sum = 0f
                    for (c in 0 until channels) sum += b.getShort(body + (i * channels + c) * 2) / 32768f
                    out[i] = sum / channels
                }
                return Pcm(out, rate)
            }
            pos = body + len + (len and 1)
        }
        throw IllegalArgumentException("WAV has no audio")
    }
}

/**
 * Natural DJ voices from your PC: Chatterbox runs on its graphics card, and the phone asks for each line at
 * <your Jellyfin address>/jellywave/voice/ (signed in, through the same tunnel as Jellyfin). If the PC is off
 * or slow, the DJ skips that line and says so (at most every 10 minutes).
 */
object PcVoice {
    data class Voice(val id: String, val name: String)

    var voices by mutableStateOf<List<Voice>>(emptyList())
        private set
    var status by mutableStateOf("")
        private set
    var busyId by mutableStateOf<String?>(null)
        private set

    private val main = Handler(Looper.getMainLooper())
    private val net = Executors.newFixedThreadPool(2)
    private val waiter = Executors.newSingleThreadExecutor()
    @Volatile private var downUntil = 0L
    @Volatile private var toldAt = 0L
    @Volatile private var lastError = ""
    @Volatile private var previewToken = 0
    // (A named class: an anonymous LinkedHashMap subclass trips the multiplatform compiler.)
    private val cache: MutableMap<String, Future<Wav.Pcm>> = LruCache(12)
    private val http by lazy { Server.http.newBuilder().readTimeout(120, TimeUnit.SECONDS).build() }
    private val json = "application/json".toMediaType()

    /**
     * Each voice's version on the PC (changes when its clip is replaced). Part of the key lines are saved under,
     * so a remade voice isn't heard in lines saved from before.
     */
    @Volatile private var versions: Map<String, Long> = runCatching {
        JSONObject(Settings.prefs.getString("pc_voice_versions", "{}")!!).let { o -> o.keys().asSequence().associateWith { o.getLong(it) } }
    }.getOrDefault(emptyMap())

    private fun vk(voice: String) = "$voice@${versions[voice] ?: 0}"

    private fun learnVersions(arr: org.json.JSONArray) {
        val m = (0 until arr.length()).map { arr.getJSONObject(it) }.associate { it.getString("id") to it.optLong("v", 0) }
        if (m != versions) {
            versions = m
            Settings.prefs.edit().putString("pc_voice_versions", JSONObject(m as Map<*, *>).toString()).apply()
            synchronized(cache) { cache.clear() }
            readyKeys.clear()
        }
    }

    /** On, signed in, online, and the PC answered recently. */
    // Not in the web version: a browser waits for each of its answers on the page's only thread, so waking the voice
    // (about 9 s after the PC has been quiet) froze the whole page, at every start and before every line.
    fun usable() = !WebHost.isWeb && Server.signedIn && Server.hasCompanion && !Settings.offline && System.currentTimeMillis() > downUntil

    /** A short note that the DJ is quiet and why, at most every 10 minutes. */
    fun tellUnavailable() {
        val now = System.currentTimeMillis()
        if (now - toldAt < 10 * 60_000) return
        toldAt = now
        val why = when {
            WebHost.isWeb -> "it isn't in the web version yet"
            !Server.signedIn -> "sign in to Jellyfin"
            Settings.offline -> "you're in offline mode"
            lastError.isNotEmpty() -> lastError
            else -> "your PC didn't answer in time"
        }
        main.post { Library.toast("DJ voice is quiet: $why") }
    }

    private fun url(path: String) = Settings.server.trimEnd('/') + "/jellywave/voice/" + path

    private fun call(path: String, body: JSONObject? = null): ByteArray {
        val req = Request.Builder().url(url(path)).header("Authorization", Server.authHeader())
            .apply { if (body != null) post(body.toString().toRequestBody(json)) }
            .build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IllegalStateException(
                when (r.code) {
                    502, 503, 504 -> "your PC isn't answering (is it on?)"
                    404 -> "your server doesn't have the PC voice set up"
                    401 -> "not signed in"
                    else -> "HTTP ${r.code}"
                },
            )
            return r.body?.bytes() ?: ByteArray(0)
        }
    }

    private val slow by lazy { Server.http.newBuilder().readTimeout(75, TimeUnit.SECONDS).callTimeout(80, TimeUnit.SECONDS).build() }

    /** Asks the PC's AI to rewrite a DJ line (djwriter.py). The line to use, or null when the PC can't be asked. Blocking. */
    fun writeLine(body: JSONObject): String? {
        if (!usable()) return null
        return runCatching {
            val req = Request.Builder().url(url("dj/write")).header("Authorization", Server.authHeader())
                .post(body.toString().toRequestBody(json)).build()
            slow.newCall(req).execute().use { r -> if (r.isSuccessful) JSONObject(r.body!!.string()).optString("line").ifBlank { null } else null }
        }.getOrNull()
    }

    /** Loads the list of voices on the PC, for the voice screen. */
    fun refresh() {
        status = "Checking your PC…"
        net.execute {
            try {
                val arr = JSONObject(String(call("voices"))).getJSONArray("voices")
                learnVersions(arr)
                val list = (0 until arr.length()).map { arr.getJSONObject(it).let { o -> Voice(o.getString("id"), o.getString("name")) } }
                downUntil = 0
                main.post { voices = list; status = "" }
            } catch (e: Exception) {
                main.post { status = "Can't reach your PC's voice: ${e.message}. The DJ stays quiet until it's back." }
            }
        }
    }

    /** Wakes the voice up on the PC, so the first line doesn't wait for it to load. */
    fun warm() {
        if (!usable()) return
        net.execute { runCatching { call("warm", JSONObject()) } }
        net.execute { runCatching { learnVersions(JSONObject(String(call("voices"))).getJSONArray("voices")) } }
        // And the PC's sentence listener (requests, "make a playlist"): it takes ~9 s to wake after 10 quiet minutes.
        net.execute { runCatching { call("sound/text", JSONObject().put("texts", org.json.JSONArray(listOf("warm up")))) } }
    }

    /** Lines already made, kept on the phone (the DJ's openers come back often). */
    private val diskDir by lazy { java.io.File(Library.app.cacheDir, "djvoice").apply { mkdirs() } }
    private fun diskFile(key: String) = java.io.File(diskDir,
        java.security.MessageDigest.getInstance("SHA-1").digest(key.toByteArray()).joinToString("") { "%02x".format(it) } + ".wav")
    /** Lines known to be ready (the player asks several times a second near the end of a song). */
    private val readyKeys = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    private fun request(text: String, voice: String): Future<Wav.Pcm> = synchronized(cache) {
        val key = "${vk(voice)}|$text"
        cache[key]?.takeUnless { it.isDone && runCatching { it.get() }.isFailure }
            ?: net.submit(Callable {
                val f = diskFile(key)
                if (f.exists()) runCatching { return@Callable Wav.parse(f.readBytes()) }
                val bytes = call("speak", JSONObject().put("text", text).put("voice", voice))
                runCatching { f.writeBytes(bytes); pruneDisk(f.parentFile!!) }
                Wav.parse(bytes)
            }).also { cache[key] = it }
    }

    private fun pruneDisk(dir: java.io.File) {
        val files = dir.listFiles()?.sortedByDescending { it.lastModified() } ?: return
        var total = 0L
        for (f in files) { total += f.length(); if (total > 40L * 1024 * 1024) f.delete() }
    }

    /** True when this line is already on the phone or made, so it can be said right away. */
    fun ready(text: String): Boolean {
        val key = "${vk(Settings.djPcVoice)}|$text"
        if (key in readyKeys) return true
        val ok = synchronized(cache) { cache[key]?.let { it.isDone && runCatching { it.get() }.isSuccess } == true } || diskFile(key).exists()
        if (ok) readyKeys += key
        return ok
    }

    /** How long a line that's ready lasts, in milliseconds (0 when it isn't ready yet). */
    fun lengthMs(text: String): Long {
        val f = synchronized(cache) { cache["${vk(Settings.djPcVoice)}|$text"] } ?: return 0
        if (!f.isDone) return 0
        val pcm = runCatching { f.get() }.getOrNull() ?: return 0
        return pcm.samples.size * 1000L / pcm.sampleRate.coerceAtLeast(1)
    }

    /** Starts making a line ahead of time. */
    fun prepare(text: String) {
        if (usable()) request(text, Settings.djPcVoice)
    }

    /**
     * Speaks a line in the PC voice. If it isn't ready within [waitMs] (or the PC is off) the line is skipped;
     * a PC that fails is left alone for a few minutes.
     */
    fun speak(text: String, waitMs: Long, done: (Boolean) -> Unit) = speak(text, waitMs, { true }, {}, done)

    /**
     * Speaks a line when it's ready, waiting up to [waitMs]. When it's ready, [stillWanted] (main thread) decides
     * whether it still fits (the song it introduces may be long gone); [onStart] runs just before it's heard, so
     * the music is turned down only while the DJ really talks.
     */
    fun speak(text: String, waitMs: Long, stillWanted: () -> Boolean, onStart: () -> Unit, done: (Boolean) -> Unit) {
        val f = request(text, Settings.djPcVoice)
        waiter.execute {
            val pcm = try {
                f.get(waitMs, TimeUnit.MILLISECONDS)
            } catch (e: TimeoutException) {
                null
            } catch (e: ExecutionException) {
                downUntil = System.currentTimeMillis() + 3 * 60_000
                lastError = e.cause?.message ?: "the PC voice failed"
                null
            } catch (e: Exception) {
                null
            }
            if (pcm == null) {
                android.util.Log.i("JW-DJ", "no line from the PC in time: $lastError")
                tellUnavailable()
                main.post { done(false) }
            } else {
                main.post {
                    if (!stillWanted()) {
                        android.util.Log.i("JW-DJ", "dropped a line: it was ready too late for its song (${text.length} chars)")
                        return@post done(false)
                    }
                    onStart()
                    Speaker.play(pcm.samples, pcm.sampleRate, done)
                }
            }
        }
    }

    /** Plays a sample of a PC voice on the voice screen. */
    fun preview(v: Voice) {
        val my = ++previewToken
        busyId = v.id
        status = if (voices.isEmpty()) "Waking up your PC's voice…" else "Making a sample on your PC (the first one can take up to a minute)…"
        val f = request("Hey, I'm ${v.name}. I'll be your DJ. Let's get into it.", v.id)
        waiter.execute {
            val r = runCatching { f.get(150, TimeUnit.SECONDS) }
            main.post {
                if (my != previewToken) return@post
                busyId = null
                r.onSuccess { pcm -> status = ""; Speaker.play(pcm.samples, pcm.sampleRate) {} }
                    .onFailure { e -> status = "Couldn't make the sample: ${(e.cause ?: e).message}" }
            }
        }
    }
}

/** The newest few entries (least recently used dropped first). */
private class LruCache<K, V>(private val max: Int) : java.util.LinkedHashMap<K, V>(16, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?): Boolean = size > max
}
