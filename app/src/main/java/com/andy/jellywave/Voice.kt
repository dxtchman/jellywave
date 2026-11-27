package com.andy.jellywave

import android.content.res.AssetManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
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
        Kokoro.speak("Hey, I'm ${v?.name ?: "your DJ"}. Let's get this mix started with a few songs you've had on repeat.", sid) {}
    }
}

/** Kokoro (int8) via sherpa-onnx. The model ships inside the APK under assets/kokoro. */
object Kokoro {
    private const val ASSETS = "kokoro"
    private const val DATA_VERSION = 1

    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var engine: OfflineTts? = null
    private var failed = false
    private var current: AudioTrack? = null
    private val cache = object : LinkedHashMap<String, GeneratedAudio>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, GeneratedAudio>?) = size > 10
    }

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
        worker.execute { runCatching { engine() }.onFailure { failed = true } }
    }

    fun prepare(text: String, sid: Int) {
        if (failed) return
        worker.execute { runCatching { render(text, sid) } }
    }

    /** done(true) after playing, done(false) if the voice couldn't be produced. */
    fun speak(text: String, sid: Int, done: (Boolean) -> Unit) {
        worker.execute {
            val audio = try {
                render(text, sid)
            } catch (e: Throwable) {
                failed = true
                main.post {
                    Library.toast("DJ voice failed: ${e.message ?: e.javaClass.simpleName}")
                    done(false)
                }
                return@execute
            }
            main.post { play(audio, done) }
        }
    }

    private fun play(audio: GeneratedAudio, done: (Boolean) -> Unit) {
        val samples = audio.samples
        if (samples.isEmpty()) return done(true)
        try {
            current?.let { runCatching { it.stop(); it.release() } }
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
            current = track
            val ms = samples.size * 1000L / audio.sampleRate
            main.postDelayed({
                runCatching { track.stop(); track.release() }
                if (current === track) current = null
                done(true)
            }, ms + 120)
        } catch (e: Exception) {
            done(false)
        }
    }
}
