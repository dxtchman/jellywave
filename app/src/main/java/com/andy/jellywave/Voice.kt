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

    val voices = listOf(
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

    fun current(): AiVoice = voices.firstOrNull { it.sid == Settings.djAiVoice } ?: voices[1]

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
    private const val DATA_VERSION = 1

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

    private fun engine(): OfflineTts {
        engine?.let { return it }
        val cfg = OfflineTtsConfig(
            model = OfflineTtsModelConfig(
                kokoro = OfflineTtsKokoroModelConfig(
                    model = "$ASSETS/model.int8.onnx",
                    voices = "$ASSETS/voices.bin",
                    tokens = "$ASSETS/tokens.txt",
                    dataDir = espeakDir().path,
                ),
                numThreads = 4,
                debug = false,
                provider = "cpu",
            ),
        )
        return OfflineTts(Library.app.assets, cfg).also { engine = it }
    }

    private fun key(text: String, sid: Int) = "$sid|${Settings.djRate}|$text"

    private fun render(text: String, sid: Int): GeneratedAudio {
        val k = key(text, sid)
        synchronized(cache) { cache[k] }?.let { return it }
        val audio = engine().generate(text, sid, Settings.djRate)
        synchronized(cache) { cache[k] = audio }
        return audio
    }

    /** Loads the model in the background so the first line isn't slow. */
    fun warmUp() {
        worker.execute { runCatching { engine() }.onFailure { e -> failed = true; main.post { error = describe(e) } } }
    }

    private fun describe(e: Throwable) = "Voice failed: ${e.javaClass.simpleName}" + (e.message?.let { ": $it" } ?: "")

    fun prepare(text: String, sid: Int) {
        if (failed) return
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
