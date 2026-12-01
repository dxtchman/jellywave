package javax.sound.sampled

/* Sound devices: a browser page doesn't get Java-style lines (the web player uses the browser's audio instead). */

class LineUnavailableException(message: String? = null) : Exception(message)

class AudioFormat(val sampleRate: Float, val sampleSizeInBits: Int, val channels: Int, val signed: Boolean, val bigEndian: Boolean) {
    val frameSize: Int get() = sampleSizeInBits / 8 * channels
    val frameRate: Float get() = sampleRate
    val isBigEndian: Boolean get() = bigEndian
    val encoding: Encoding get() = if (signed) Encoding.PCM_SIGNED else Encoding.PCM_UNSIGNED
    class Encoding private constructor(val name: String) {
        companion object { val PCM_SIGNED = Encoding("PCM_SIGNED"); val PCM_UNSIGNED = Encoding("PCM_UNSIGNED"); val PCM_FLOAT = Encoding("PCM_FLOAT") }
    }
}

interface Line : java.io.Closeable {
    fun open()
    fun isOpen(): Boolean
    open class Info(val lineClass: Any?)
}

interface DataLine : Line {
    fun start()
    fun stop()
    fun drain()
    fun flush()
    fun available(): Int
    fun isRunning(): Boolean
    val framePosition: Long
    val microsecondPosition: Long
    class Info(lineClass: Any?, val format: AudioFormat?) : Line.Info(lineClass)
}

interface SourceDataLine : DataLine {
    fun open(format: AudioFormat)
    fun open(format: AudioFormat, bufferSize: Int)
    fun write(b: ByteArray, off: Int, len: Int): Int
}

interface TargetDataLine : DataLine {
    fun open(format: AudioFormat)
    fun open(format: AudioFormat, bufferSize: Int)
    fun read(b: ByteArray, off: Int, len: Int): Int
}

interface Mixer {
    class Info(val name: String, val vendor: String, val description: String, val version: String)
    val sourceLineInfo: Array<Line.Info>
    val targetLineInfo: Array<Line.Info>
    fun getLine(info: Line.Info): Line
}

object AudioSystem {
    const val NOT_SPECIFIED = -1
    fun getTargetDataLine(@Suppress("UNUSED_PARAMETER") f: AudioFormat): TargetDataLine = throw LineUnavailableException("No microphone line in a browser")
    fun getSourceDataLine(@Suppress("UNUSED_PARAMETER") f: AudioFormat): SourceDataLine = throw LineUnavailableException("No sound line in a browser")
    fun getSourceDataLine(@Suppress("UNUSED_PARAMETER") f: AudioFormat, @Suppress("UNUSED_PARAMETER") m: Mixer.Info?): SourceDataLine = throw LineUnavailableException("No sound line in a browser")
    fun getMixerInfo(): Array<Mixer.Info> = emptyArray()
    fun getMixer(@Suppress("UNUSED_PARAMETER") info: Mixer.Info?): Mixer = throw LineUnavailableException("No mixers in a browser")
    fun getLine(@Suppress("UNUSED_PARAMETER") info: DataLine.Info): Line = throw LineUnavailableException("No sound line in a browser")
    fun isLineSupported(@Suppress("UNUSED_PARAMETER") info: DataLine.Info) = false
}
