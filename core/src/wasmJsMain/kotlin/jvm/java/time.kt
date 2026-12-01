package java.time

import java.util.TimeZone

private fun jsParseIso(s: String): Double = js("Date.parse(s)")
private fun jsIso(ms: Double): String = js("new Date(ms).toISOString()")

class Instant private constructor(private val ms: Long, private val nanoAdj: Int = 0) : Comparable<Instant> {
    val epochSecond: Long get() = kotlin.math.floor(ms / 1000.0).toLong()
    val nano: Int get() = ((ms - epochSecond * 1000) * 1_000_000 + nanoAdj).toInt()
    fun getEpochSecond() = epochSecond
    fun getNano() = nano
    fun toEpochMilli() = ms
    fun plusSeconds(s: Long) = Instant(ms + s * 1000)
    fun minusSeconds(s: Long) = Instant(ms - s * 1000)
    fun plusMillis(m: Long) = Instant(ms + m)
    fun minusMillis(m: Long) = Instant(ms - m)
    fun isBefore(o: Instant) = ms < o.ms
    fun isAfter(o: Instant) = ms > o.ms
    override fun compareTo(other: Instant) = ms.compareTo(other.ms)
    override fun equals(other: Any?) = other is Instant && other.ms == ms
    override fun hashCode() = ms.hashCode()
    /** Like Java: 2024-05-01T12:34:56Z, with the fraction only when there is one. */
    override fun toString(): String {
        val s = jsIso(ms.toDouble())
        return if (s.endsWith(".000Z")) s.dropLast(5) + "Z" else s
    }

    companion object {
        val EPOCH = Instant(0)
        fun now() = Instant(jvmcompat.JSystem.currentTimeMillis())
        fun ofEpochMilli(ms: Long) = Instant(ms)
        fun ofEpochSecond(s: Long) = Instant(s * 1000)
        fun ofEpochSecond(s: Long, nanos: Long) = Instant(s * 1000 + nanos / 1_000_000)
        /** ISO-8601, with any number of fraction digits (Jellyfin sends seven). */
        fun parse(text: CharSequence): Instant {
            var s = text.toString().trim()
            val m = Regex("""^(.*T\d{2}:\d{2}:\d{2})\.(\d+)(.*)$""").find(s)
            if (m != null) s = m.groupValues[1] + "." + m.groupValues[2].padEnd(3, '0').take(3) + m.groupValues[3]
            val t = jsParseIso(s)
            if (t.isNaN()) throw java.time.format.DateTimeParseException("Text '$text' could not be parsed", text, 0)
            return Instant(t.toLong())
        }
    }
}

open class ZoneId protected constructor(val id: String) {
    fun getId() = id
    internal open val tz: TimeZone get() = if (id == "Z" || id == "UTC") TimeZone.UTC else TimeZone.getDefault()
    override fun toString() = id
    companion object {
        fun systemDefault(): ZoneId = ZoneId(TimeZone.getDefault().getID())
        fun of(id: String): ZoneId = if (id == "UTC" || id == "Z") ZoneOffset.UTC else ZoneId(id)
    }
}

class ZoneOffset private constructor(id: String) : ZoneId(id) {
    override val tz: TimeZone get() = TimeZone.UTC
    companion object { val UTC = ZoneOffset("Z") }
}

class Duration private constructor(private val ms: Long) {
    fun toMillis() = ms
    val seconds: Long get() = ms / 1000
    fun getSeconds() = seconds
    fun toMinutes() = ms / 60_000
    fun toHours() = ms / 3_600_000
    fun toDays() = ms / 86_400_000
    companion object {
        fun ofMillis(ms: Long) = Duration(ms)
        fun ofSeconds(s: Long) = Duration(s * 1000)
        fun ofMinutes(m: Long) = Duration(m * 60_000)
        fun ofHours(h: Long) = Duration(h * 3_600_000)
        fun ofDays(d: Long) = Duration(d * 86_400_000)
        fun between(a: Instant, b: Instant) = Duration(b.toEpochMilli() - a.toEpochMilli())
    }
}
