package com.andy.jellywave

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.k2fsa.sherpa.onnx.GeneratedAudio
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
import java.util.Locale
import java.util.concurrent.Executors

/** The DJ's voice: an on-device AI voice (Kokoro) or one of the phone's own text-to-speech voices. */
object DjVoice {
    data class AiVoice(val sid: Int, val name: String, val gender: String, val accent: String)
    data class PhoneVoice(val id: String, val accent: String, val gender: String?, val hd: Boolean, val online: Boolean)

    val aiVoices = listOf(
        AiVoice(0, "Aria", "Female", "American"),
        AiVoice(1, "Bella", "Female", "American"),
        AiVoice(2, "Nicole", "Female", "American"),
        AiVoice(3, "Sarah", "Female", "American"),
        AiVoice(4, "Sky", "Female", "American"),
        AiVoice(5, "Adam", "Male", "American"),
        AiVoice(6, "Michael", "Male", "American"),
        AiVoice(7, "Emma", "Female", "British"),
        AiVoice(8, "Isabella", "Female", "British"),
        AiVoice(9, "George", "Male", "British"),
        AiVoice(10, "Lewis", "Male", "British"),
    )

    private val main = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private val waiting = ArrayList<() -> Unit>()

    private fun withPhoneTts(ctx: Context, block: (TextToSpeech?) -> Unit) {
        val t = tts
        if (t != null && ttsReady) return block(t)
        waiting += { block(if (ttsReady) tts else null) }
        if (t != null) return
        tts = TextToSpeech(ctx.applicationContext) { status ->
            main.post {
                ttsReady = status == TextToSpeech.SUCCESS
                val w = waiting.toList()
                waiting.clear()
                w.forEach { it() }
            }
        }
    }

    private fun accentName(l: Locale): String = when (l.country.uppercase()) {
        "US" -> "American"
        "GB" -> "British"
        "AU" -> "Australian"
        "IN" -> "Indian"
        "IE" -> "Irish"
        "ZA" -> "South African"
        "NG" -> "Nigerian"
        "CA" -> "Canadian"
        "NZ" -> "New Zealand"
        "SG" -> "Singaporean"
        "PH" -> "Filipino"
        "KE" -> "Kenyan"
        "" -> "Other"
        else -> l.getDisplayCountry(Locale.ENGLISH)
    }

    private val samsungGender = Regex("""SMT([fm])\d""", RegexOption.IGNORE_CASE)

    private fun gender(v: Voice): String? {
        val n = v.name.lowercase()
        samsungGender.find(v.name)?.let { return if (it.groupValues[1].equals("f", true)) "Female" else "Male" }
        if (n.contains("female")) return "Female"
        if (n.contains("male")) return "Male"
        return null
    }

    /** English voices installed on the phone. */
    fun phoneVoices(ctx: Context, done: (List<PhoneVoice>) -> Unit) = withPhoneTts(ctx) { t ->
        val voices = try { t?.voices } catch (e: Exception) { null } ?: emptySet()
        done(
            voices.filter { it.locale.language == "en" && !it.features.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) }
                .map { PhoneVoice(it.name, accentName(it.locale), gender(it), it.quality >= Voice.QUALITY_HIGH, it.isNetworkConnectionRequired) }
                .sortedWith(compareBy({ it.accent != "American" }, { it.accent }, { it.online }, { it.id })),
        )
    }

    /** Pre-renders a line so it plays instantly when its song starts. */
    fun prepare(text: String) {
        if (Settings.djEngine == "ai" && Kokoro.installed) Kokoro.prepare(text, Settings.djAiVoice)
    }

    /** Speaks a line with the chosen voice and calls done() when finished (always, even on failure). */
    fun speak(ctx: Context, text: String, done: () -> Unit) {
        if (Settings.djEngine == "ai" && Kokoro.installed) {
            Kokoro.speak(text, Settings.djAiVoice) { ok -> if (ok) done() else speakPhone(ctx, text, done) }
        } else {
            speakPhone(ctx, text, done)
        }
    }

    fun previewAi(sid: Int, done: () -> Unit = {}) {
        val v = aiVoices.firstOrNull { it.sid == sid }
        Kokoro.speak("Hey, I'm ${v?.name ?: "your DJ"}. Let's get this mix started with a few songs you've had on repeat.", sid) { done() }
    }

    fun previewPhone(ctx: Context, voiceId: String) =
        speakPhone(ctx, "Hey, it's your DJ. Let's get this mix started with a few songs you've had on repeat.", {}, voiceId)

    private fun speakPhone(ctx: Context, text: String, done: () -> Unit, voiceId: String = Settings.djPhoneVoice) = withPhoneTts(ctx) { t ->
        if (t == null) return@withPhoneTts done()
        try {
            if (voiceId.isNotEmpty()) t.voices?.firstOrNull { it.name == voiceId }?.let { t.voice = it }
            t.setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
            )
            t.setSpeechRate(Settings.djRate)
            t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) { main.post(done) }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) { main.post(done) }
            })
            if (t.speak(text, TextToSpeech.QUEUE_FLUSH, null, "dj") != TextToSpeech.SUCCESS) done()
        } catch (e: Exception) {
            done()
        }
    }
}

/** Kokoro: a small neural voice model that runs entirely on the phone (via sherpa-onnx). */
object Kokoro {
    private const val URL = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/kokoro-en-v0_19.tar.bz2"
    private const val FOLDER = "kokoro-en-v0_19"

    /** idle, downloading, installing, error */
    var state by mutableStateOf("idle")
        private set
    var progress by mutableFloatStateOf(0f)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var installedState by mutableStateOf(false)
        private set
    var totalMb by mutableFloatStateOf(0f)
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var engine: OfflineTts? = null
    private val cache = object : LinkedHashMap<String, GeneratedAudio>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, GeneratedAudio>?) = size > 8
    }

    private fun root() = File(Library.app.filesDir, "kokoro")
    private fun modelDir() = File(root(), FOLDER)

    val installed: Boolean
        get() {
            val d = modelDir()
            val ok = File(d, "model.onnx").exists() && File(d, "voices.bin").exists() && File(d, "tokens.txt").exists() && File(d, "espeak-ng-data").isDirectory
            if (ok != installedState) main.post { installedState = ok }
            return ok
        }

    fun download() {
        if (state == "downloading" || state == "installing") return
        state = "downloading"
        progress = 0f
        error = null
        scope.launch {
            try {
                val tmp = File(root(), "tmp").apply { deleteRecursively(); mkdirs() }
                val req = Request.Builder().url(URL).build()
                Jellyfin.http.newCall(req).execute().use { r ->
                    if (!r.isSuccessful) throw Exception("HTTP ${r.code}")
                    val body = r.body ?: throw Exception("empty download")
                    val total = body.contentLength()
                    withContext(Dispatchers.Main) { totalMb = total / 1_048_576f }
                    var read = 0L
                    var shown = 0f
                    val counting = object : FilterInputStream(body.byteStream()) {
                        override fun read(b: ByteArray, off: Int, len: Int): Int {
                            val n = super.read(b, off, len)
                            if (n > 0) {
                                read += n
                                val p = if (total > 0) read.toFloat() / total else 0f
                                if (p - shown > 0.01f) { shown = p; main.post { progress = p } }
                            }
                            return n
                        }
                    }
                    TarArchiveInputStream(BZip2CompressorInputStream(BufferedInputStream(counting, 1 shl 16))).use { tar ->
                        while (true) {
                            val e = tar.nextEntry ?: break
                            val out = File(tmp, e.name).canonicalFile
                            if (!out.path.startsWith(tmp.canonicalPath)) continue
                            if (e.isDirectory) { out.mkdirs(); continue }
                            out.parentFile?.mkdirs()
                            out.outputStream().use { o -> copy(tar, o) }
                        }
                    }
                }
                withContext(Dispatchers.Main) { state = "installing" }
                val extracted = File(tmp, FOLDER)
                if (!File(extracted, "model.onnx").exists()) throw Exception("download was incomplete")
                modelDir().deleteRecursively()
                extracted.renameTo(modelDir())
                tmp.deleteRecursively()
                installed
                withContext(Dispatchers.Main) { state = "idle"; installedState = true; Settings.djEngine = "ai" }
            } catch (e: Exception) {
                File(root(), "tmp").deleteRecursively()
                withContext(Dispatchers.Main) { state = "error"; error = e.message ?: e.toString() }
            }
        }
    }

    private fun copy(input: InputStream, out: java.io.OutputStream) {
        val buf = ByteArray(1 shl 16)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
        }
    }

    fun delete() {
        worker.execute {
            engine?.release()
            engine = null
            synchronized(cache) { cache.clear() }
            root().deleteRecursively()
            main.post { installedState = false }
        }
    }

    private fun engine(): OfflineTts {
        engine?.let { return it }
        val d = modelDir()
        val cfg = OfflineTtsConfig(
            model = OfflineTtsModelConfig(
                kokoro = OfflineTtsKokoroModelConfig(
                    model = File(d, "model.onnx").path,
                    voices = File(d, "voices.bin").path,
                    tokens = File(d, "tokens.txt").path,
                    dataDir = File(d, "espeak-ng-data").path,
                ),
                numThreads = 4,
                debug = false,
                provider = "cpu",
            ),
        )
        return OfflineTts(config = cfg).also { engine = it }
    }

    private fun key(text: String, sid: Int) = "$sid|${Settings.djRate}|$text"

    private fun render(text: String, sid: Int): GeneratedAudio {
        val k = key(text, sid)
        synchronized(cache) { cache[k] }?.let { return it }
        val audio = engine().generate(text, sid, Settings.djRate)
        synchronized(cache) { cache[k] = audio }
        return audio
    }

    fun prepare(text: String, sid: Int) {
        if (!installed) return
        worker.execute { runCatching { render(text, sid) } }
    }

    /** done(true) after playing, done(false) if the AI voice couldn't be used. */
    fun speak(text: String, sid: Int, done: (Boolean) -> Unit) {
        if (!installed) return done(false)
        worker.execute {
            val audio = try {
                render(text, sid)
            } catch (e: Throwable) {
                main.post { done(false) }
                return@execute
            }
            main.post { play(audio, done) }
        }
    }

    private fun play(audio: GeneratedAudio, done: (Boolean) -> Unit) {
        val samples = audio.samples
        if (samples.isEmpty()) return done(true)
        try {
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                        .setSampleRate(audio.sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build(),
                )
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(samples.size * 4)
                .build()
            track.write(samples, 0, samples.size, AudioTrack.WRITE_BLOCKING)
            track.play()
            val ms = samples.size * 1000L / audio.sampleRate
            main.postDelayed({
                runCatching { track.stop(); track.release() }
                done(true)
            }, ms + 120)
        } catch (e: Exception) {
            done(false)
        }
    }
}
