package com.andy.jellywave

import android.content.res.AssetManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.k2fsa.sherpa.onnx.GeneratedAudio
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import java.io.File
import java.util.concurrent.Executors

/** The DJ's voice: Kokoro neural voices, bundled in the app and run entirely on the phone. */
object DjVoice {
    data class AiVoice(val sid: Int, val name: String, val gender: String, val accent: String)

    private fun v(sid: Int, name: String, g: String, accent: String) = AiVoice(sid, name, g, accent)

    /** Kokoro v1.0 voices. The non-English ones speak English with their accent. */
    val voices = listOf(
        v(3, "Heart", "Female", "American"), v(2, "Bella", "Female", "American"), v(7, "Nova", "Female", "American"),
        v(9, "Sarah", "Female", "American"), v(6, "Nicole", "Female", "American"), v(10, "Sky", "Female", "American"),
        v(0, "Alloy", "Female", "American"), v(1, "Aoede", "Female", "American"), v(4, "Jessica", "Female", "American"),
        v(5, "Kore", "Female", "American"), v(8, "River", "Female", "American"),
        v(16, "Michael", "Male", "American"), v(11, "Adam", "Male", "American"), v(15, "Liam", "Male", "American"),
        v(17, "Onyx", "Male", "American"), v(12, "Echo", "Male", "American"), v(13, "Eric", "Male", "American"),
        v(14, "Fenrir", "Male", "American"), v(18, "Puck", "Male", "American"), v(19, "Santa", "Male", "American"),
        v(21, "Emma", "Female", "British"), v(22, "Isabella", "Female", "British"), v(20, "Alice", "Female", "British"),
        v(23, "Lily", "Female", "British"), v(26, "George", "Male", "British"), v(25, "Fable", "Male", "British"),
        v(24, "Daniel", "Male", "British"), v(27, "Lewis", "Male", "British"),
        v(31, "Priya", "Female", "Indian"), v(32, "Asha", "Female", "Indian"), v(33, "Omar", "Male", "Indian"), v(34, "Ravi", "Male", "Indian"),
        v(30, "Siwis", "Female", "French"),
        v(35, "Sara", "Female", "Italian"), v(36, "Nicola", "Male", "Italian"),
        v(28, "Dora", "Female", "Spanish"), v(29, "Alex", "Male", "Spanish"),
        v(42, "Dora", "Female", "Brazilian"), v(43, "Alex", "Male", "Brazilian"),
        v(37, "Alpha", "Female", "Japanese"), v(41, "Kumo", "Male", "Japanese"),
    )

    val accents = listOf("American", "British", "Indian", "French", "Italian", "Spanish", "Brazilian", "Japanese")

    fun current(): AiVoice = voices.firstOrNull { it.sid == Settings.djAiVoice } ?: voices[0]

    /** Pre-renders a line so it plays instantly when its song starts. */
    fun prepare(text: String) = Kokoro.prepare(text, Settings.djAiVoice)

    /** Speaks a line and calls done() when finished (always, even if something fails). */
    fun speak(text: String, done: () -> Unit) = Kokoro.speak(text, Settings.djAiVoice) { done() }

    fun preview(sid: Int) {
        val v = voices.firstOrNull { it.sid == sid }
        Kokoro.preview("Hey, I'm ${v?.name ?: "your DJ"}. I'll be your DJ.", sid)
    }
}

/** Kokoro (int8) via sherpa-onnx. The model ships inside the APK under assets/kokoro. */
object Kokoro {
    private const val ASSETS = "kokoro"
    private const val DATA_VERSION = 2

    private val worker = Executors.newSingleThreadExecutor()
    private val playExec = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var engine: OfflineTts? = null
    private var failed = false
    @Volatile private var current: AudioTrack? = null
    @Volatile private var previewToken = 0
    @Volatile private var playToken = 0
    private val cache = object : LinkedHashMap<String, GeneratedAudio>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, GeneratedAudio>?) = size > 10
    }

    /** Which voice is being previewed right now (-1 = none), for the spinner on the voice screen. */
    var busySid by mutableIntStateOf(-1)
        private set
    var status by mutableStateOf("")
        private set
    var error by mutableStateOf<String?>(null)
        private set

    /** espeak-ng needs real files, so its pronunciation data is copied out of the APK once. */
    private fun espeakDir(): File {
        val dir = File(Library.app.filesDir, "espeak-ng-data")
        val marker = File(dir, ".v$DATA_VERSION")
        if (!marker.exists()) {
            dir.deleteRecursively()
            copyAssets(Library.app.assets, "$ASSETS/espeak-ng-data", dir)
            marker.writeText("")
        }
        return dir
    }

    private fun copyAssets(am: AssetManager, path: String, out: File) {
        val children = am.list(path) ?: emptyArray()
        if (children.isEmpty()) {
            out.parentFile?.mkdirs()
            am.open(path).use { input -> out.outputStream().use { input.copyTo(it) } }
        } else {
            out.mkdirs()
            children.forEach { copyAssets(am, "$path/$it", File(out, it)) }
        }
    }

    /** Steps taken the last time the voice was loaded or tested, shown on the voice screen. */
    @Volatile var log: String = ""
        private set

    /** British voices use the British pronunciation dictionary; all others use the American one. */
    private fun british(sid: Int) = sid in 20..27
    @Volatile private var engineBritish = false

    private fun config(prefix: String, gb: Boolean) = OfflineTtsConfig(
        model = OfflineTtsModelConfig(
            kokoro = OfflineTtsKokoroModelConfig(
                model = "$prefix/model.int8.onnx",
                voices = "$prefix/voices.bin",
                tokens = "$prefix/tokens.txt",
                dataDir = espeakDir().path,
                lexicon = "$prefix/" + if (gb) "lexicon-gb-en.txt" else "lexicon-us-en.txt",
                lang = if (gb) "en-gb" else "en-us",
            ),
            numThreads = 4,
            debug = false,
            provider = "cpu",
        ),
    )

    /** Copies the model files out of the APK, for the fallback way of loading. */
    private fun modelFiles(): File {
        val dir = File(Library.app.filesDir, "kokoro-model")
        val marker = File(dir, ".v$DATA_VERSION")
        if (!marker.exists()) {
            dir.deleteRecursively()
            dir.mkdirs()
            for (f in listOf("model.int8.onnx", "voices.bin", "tokens.txt", "lexicon-us-en.txt", "lexicon-gb-en.txt")) {
                Library.app.assets.open("$ASSETS/$f").use { input -> File(dir, f).outputStream().use { input.copyTo(it, 1 shl 16) } }
            }
            marker.writeText("")
        }
        return dir
    }

    private fun engine(sid: Int = Settings.djAiVoice): OfflineTts {
        val gb = british(sid)
        engine?.let { if (engineBritish == gb) return it }
        synchronized(this) {
            engine?.let { if (engineBritish == gb) return it else { it.release(); engine = null; synchronized(cache) { cache.clear() } } }
            val t0 = System.currentTimeMillis()
            val e = try {
                // Fast path: read the model straight from the APK.
                OfflineTts(Library.app.assets, config(ASSETS, gb)).also {
                    log += "Loaded voice model from app in ${System.currentTimeMillis() - t0} ms\n"
                }
            } catch (first: Throwable) {
                log += "Loading from app failed (${first.javaClass.simpleName}: ${first.message}); copying model to storage\n"
                OfflineTts(null, config(modelFiles().path, gb)).also {
                    log += "Loaded voice model from storage in ${System.currentTimeMillis() - t0} ms\n"
                }
            }
            if (e.numSpeakers() <= 0) throw IllegalStateException("voice model has no speakers")
            engine = e
            engineBritish = gb
            return e
        }
    }

    /**
     * Runs every step of the voice and reports what happened. Used by the "Test voice" button and by the
     * automated emulator test on GitHub. Ends with a line starting "RESULT".
     */
    fun diagnose(sid: Int, play: Boolean): String {
        val f = java.util.concurrent.FutureTask<String> {
            val sb = StringBuilder()
            fun line(x: String) { sb.append(x).append('\n') }
            try {
                val am = Library.app.assets
                line("Model files: " + (am.list(ASSETS)?.joinToString(", ") ?: "none"))
                for (name in listOf("model.int8.onnx", "voices.bin", "tokens.txt", "lexicon-us-en.txt", "lexicon-gb-en.txt")) {
                    val size = try { am.openFd("$ASSETS/$name").use { it.length } } catch (e: Exception) { -1L }
                    line("  $name: " + if (size >= 0) "%.1f MB".format(java.util.Locale.US, size / 1048576.0) else "compressed or missing")
                }
                val t0 = System.currentTimeMillis()
                val dir = espeakDir()
                line("Pronunciation data: ${dir.walk().count { it.isFile }} files (${System.currentTimeMillis() - t0} ms)")
                log = ""
                val e = engine(sid)
                sb.append(log)
                line("Sample rate ${e.sampleRate()} Hz, ${e.numSpeakers()} voices")
                val t1 = System.currentTimeMillis()
                val a = e.generate("Testing, testing. This is your DJ voice.", sid, 1f)
                var peak = 0f
                for (v in a.samples) { val x = kotlin.math.abs(v); if (x > peak) peak = x }
                line("Generated %.1f s of speech in %d ms (peak level %.2f)".format(java.util.Locale.US, a.samples.size.toFloat() / a.sampleRate, System.currentTimeMillis() - t1, peak))
                val audio = Library.app.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager
                val vol = audio.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
                line("Media volume: $vol of ${audio.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)}" + if (vol == 0) " (turned all the way down!)" else "")
                if (play) main.post { play(a) {} }
                line(if (a.samples.isNotEmpty() && peak > 0.01f) "RESULT OK" else "RESULT SILENT: the voice produced no sound")
            } catch (t: Throwable) {
                failed = true
                line("RESULT FAIL: ${t.javaClass.name}: ${t.message}")
                t.stackTrace.take(6).forEach { line("    at $it") }
            }
            sb.toString()
        }
        worker.execute(f)
        return try {
            f.get(180, java.util.concurrent.TimeUnit.SECONDS)
        } catch (e: Exception) {
            "RESULT FAIL: timed out after 3 minutes (${e.javaClass.simpleName})"
        }
    }

    private fun key(text: String, sid: Int) = "$sid|${Settings.djRate}|$text"

    private fun render(text: String, sid: Int): GeneratedAudio {
        val k = key(text, sid)
        synchronized(cache) { cache[k] }?.let { return it }
        val audio = engine(sid).generate(text, sid, Settings.djRate)
        if (audio.samples.isEmpty()) throw IllegalStateException("the voice produced no sound")
        synchronized(cache) { cache[k] = audio }
        return audio
    }

    /** Loads the model in the background so the first line isn't slow. */
    fun warmUp() {
        worker.execute { runCatching { engine() }.onFailure { e -> failed = true; main.post { error = describe(e) } } }
    }

    private fun describe(e: Throwable) = "Voice failed: ${e.javaClass.simpleName}" + (e.message?.let { ": $it" } ?: "")

    fun prepare(text: String, sid: Int) {
        if (failed && engine == null) return
        worker.execute { runCatching { render(text, sid) } }
    }

    /** Plays a short sample of a voice, showing progress on the voice screen. Only the latest tap plays. */
    fun preview(text: String, sid: Int) {
        val my = ++previewToken
        stopPlayback()
        busySid = sid
        error = null
        status = if (engine == null) "Loading the voice. The first time takes a few seconds…" else "Generating…"
        worker.execute {
            if (my != previewToken) return@execute
            try {
                if (engine == null) {
                    engine()
                    main.post { if (my == previewToken) status = "Generating…" }
                }
                val audio = render(text, sid)
                if (my != previewToken) return@execute
                main.post {
                    if (my != previewToken) return@post
                    status = "Playing…"
                    play(audio) { ok ->
                        if (my == previewToken) {
                            busySid = -1
                            status = ""
                            if (!ok && error == null) error = "Couldn't play the voice through the speaker"
                        }
                    }
                }
            } catch (e: Throwable) {
                main.post {
                    if (my == previewToken) {
                        busySid = -1
                        status = ""
                        error = describe(e)
                    }
                }
            }
        }
    }

    /** done(true) after playing, done(false) if the voice couldn't be produced. */
    fun speak(text: String, sid: Int, done: (Boolean) -> Unit) {
        worker.execute {
            val audio = try {
                render(text, sid)
            } catch (e: Throwable) {
                failed = true
                main.post {
                    error = describe(e)
                    Library.toast("DJ voice failed: ${e.message ?: e.javaClass.simpleName}")
                    done(false)
                }
                return@execute
            }
            main.post { play(audio, done) }
        }
    }

    private fun stopPlayback() {
        playToken++
        current?.let { t -> runCatching { t.pause(); t.flush() } }
    }

    /** Streams the generated speech to the speaker on a background thread. done() is called on the main thread. */
    private fun play(audio: GeneratedAudio, done: (Boolean) -> Unit) {
        val samples = audio.samples
        if (samples.isEmpty()) return done(true)
        val my = ++playToken
        playExec.execute {
            var ok = true
            var track: AudioTrack? = null
            try {
                val sr = audio.sampleRate
                val min = AudioTrack.getMinBufferSize(sr, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT)
                track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                            .setSampleRate(sr)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build(),
                    )
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .setBufferSizeInBytes(maxOf(min, sr * 2))
                    .build()
                current = track
                track.setVolume(1f)
                track.play()
                var off = 0
                while (off < samples.size && my == playToken) {
                    val n = track.write(samples, off, minOf(4096, samples.size - off), AudioTrack.WRITE_BLOCKING)
                    if (n <= 0) break
                    off += n
                }
                // Let the last bit of audio finish playing.
                val deadline = System.currentTimeMillis() + 2500
                while (my == playToken && off >= samples.size && track.playbackHeadPosition < samples.size && System.currentTimeMillis() < deadline) {
                    Thread.sleep(20)
                }
            } catch (e: Throwable) {
                ok = false
                main.post { error = describe(e) }
            } finally {
                runCatching { track?.stop() }
                runCatching { track?.release() }
                if (current === track) current = null
            }
            main.post { done(ok) }
        }
    }
}
