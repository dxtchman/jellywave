package javax.sound.midi

/* MIDI controllers: none through Java in a browser (Web MIDI could come later). */

class MidiUnavailableException(message: String? = null) : Exception(message)
class InvalidMidiDataException(message: String? = null) : Exception(message)

open class MidiMessage protected constructor(protected var data: ByteArray) {
    val message: ByteArray get() = data
    val length: Int get() = data.size
    open val status: Int get() = if (data.isEmpty()) 0 else data[0].toInt() and 0xFF
    fun getMessage() = data
    fun getLength() = length
    fun getStatus() = status
}

class ShortMessage() : MidiMessage(ByteArray(3)) {
    constructor(command: Int, channel: Int, d1: Int, d2: Int) : this() { setMessage(command, channel, d1, d2) }
    constructor(status: Int, d1: Int, d2: Int) : this() { data = byteArrayOf(status.toByte(), d1.toByte(), d2.toByte()) }
    fun setMessage(command: Int, channel: Int, d1: Int, d2: Int) { data = byteArrayOf(((command and 0xF0) or (channel and 0x0F)).toByte(), d1.toByte(), d2.toByte()) }
    val command: Int get() = status and 0xF0
    val channel: Int get() = status and 0x0F
    val data1: Int get() = data.getOrNull(1)?.toInt()?.and(0xFF) ?: 0
    val data2: Int get() = data.getOrNull(2)?.toInt()?.and(0xFF) ?: 0
    fun getCommand() = command
    fun getChannel() = channel
    fun getData1() = data1
    fun getData2() = data2
    companion object {
        const val NOTE_OFF = 0x80; const val NOTE_ON = 0x90; const val POLY_PRESSURE = 0xA0; const val CONTROL_CHANGE = 0xB0
        const val PROGRAM_CHANGE = 0xC0; const val CHANNEL_PRESSURE = 0xD0; const val PITCH_BEND = 0xE0
    }
}

interface Receiver : AutoCloseable {
    fun send(message: MidiMessage, timeStamp: Long)
    override fun close()
}

interface Transmitter : AutoCloseable {
    var receiver: Receiver?
    fun setReceiver(r: Receiver?) { receiver = r }
    override fun close()
}

interface MidiDevice : AutoCloseable {
    open class Info(val name: String, val vendor: String, val description: String, val version: String) {
        override fun toString() = name
    }
    val deviceInfo: Info
    fun open()
    override fun close()
    fun isOpen(): Boolean
    val maxReceivers: Int
    val maxTransmitters: Int
    val receiver: Receiver
    val transmitter: Transmitter
    fun getDeviceInfo() = deviceInfo
    fun getMaxReceivers() = maxReceivers
    fun getMaxTransmitters() = maxTransmitters
    fun getReceiver() = receiver
    fun getTransmitter() = transmitter
}

object MidiSystem {
    fun getMidiDeviceInfo(): Array<MidiDevice.Info> = emptyArray()
    fun getMidiDevice(info: MidiDevice.Info): MidiDevice = throw MidiUnavailableException("No MIDI device ${info.name}")
}
