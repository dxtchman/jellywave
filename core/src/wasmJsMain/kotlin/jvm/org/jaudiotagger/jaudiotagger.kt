package org.jaudiotagger.audio

/** Music files on this device: a browser page can't open folders by path, so local files aren't read here. */
object AudioFileIO {
    fun read(f: java.io.File): AudioFile = throw java.io.IOException("Local music files can't be read in a browser: ${f.name}")
}

class AudioFile {
    val tag: org.jaudiotagger.tag.Tag? = null
    val audioHeader: AudioHeader = AudioHeader()
    fun getTag() = tag
    fun getAudioHeader() = audioHeader
}

class AudioHeader {
    val trackLength: Int = 0
    val preciseTrackLength: Double = 0.0
    val sampleRateAsNumber: Int = 0
    val bitRateAsNumber: Long = 0
    val bitsPerSample: Int = 0
    val format: String = ""
    val encodingType: String = ""
    val channels: String = ""
    val isLossless: Boolean = false
    fun getTrackLength() = trackLength
    fun getPreciseTrackLength() = preciseTrackLength
    fun getSampleRateAsNumber() = sampleRateAsNumber
    fun getBitRateAsNumber() = bitRateAsNumber
    fun getBitsPerSample() = bitsPerSample
    fun getFormat() = format
}
