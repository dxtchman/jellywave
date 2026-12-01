package java.time.format

import java.time.Instant
import java.time.ZoneId

open class DateTimeParseException(message: String?, val parsedString: CharSequence?, val errorIndex: Int) : RuntimeException(message)

class DateTimeFormatter private constructor(private val pattern: String, private val zone: ZoneId?) {
    fun withZone(z: ZoneId) = DateTimeFormatter(pattern, z)
    fun format(t: Any): String = when (t) {
        is Instant -> if (pattern == "ISO") t.toString() else java.text.formatPattern(pattern, t.toEpochMilli(), (zone ?: ZoneId.systemDefault()).let { if (it.id == "Z" || it.id == "UTC") java.util.TimeZone.UTC else java.util.TimeZone.getDefault() })
        else -> t.toString()
    }
    companion object {
        fun ofPattern(p: String) = DateTimeFormatter(p, null)
        fun ofPattern(p: String, @Suppress("UNUSED_PARAMETER") l: java.util.Locale) = DateTimeFormatter(p, null)
        val ISO_INSTANT = DateTimeFormatter("ISO", null)
        val ISO_OFFSET_DATE_TIME = DateTimeFormatter("yyyy-MM-dd'T'HH:mm:ssXXX", null)
        val ISO_LOCAL_DATE = DateTimeFormatter("yyyy-MM-dd", null)
    }
}
