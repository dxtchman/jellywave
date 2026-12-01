package java.text

import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.millisOf
import java.util.parts

object Normalizer {
    enum class Form { NFC, NFD, NFKC, NFKD }
    fun normalize(s: CharSequence, form: Form): String = jsNormalize(s.toString(), form.name)
    fun isNormalized(s: CharSequence, form: Form) = normalize(s, form) == s.toString()
}

private fun jsNormalize(s: String, form: String): String = js("s.normalize(form)")
private fun jsParseDate(s: String): Double = js("Date.parse(s)")

open class ParseException(message: String?, val errorOffset: Int) : Exception(message)

private val monthsLong = listOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")
private val daysLong = listOf("Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday")

/** Formats [ms] with a Java date pattern (y M d E H h m s S a Z z and 'quoted' text). */
internal fun formatPattern(pattern: String, ms: Long, tz: TimeZone): String {
    val utc = tz.getID() == "UTC"
    val p = parts(ms, utc)
    val out = StringBuilder()
    var i = 0
    while (i < pattern.length) {
        val c = pattern[i]
        if (c == '\'') {
            val end = pattern.indexOf('\'', i + 1).let { if (it < 0) pattern.length else it }
            if (end == i + 1) out.append('\'') else out.append(pattern, i + 1, end)
            i = end + 1
            continue
        }
        if (!c.isLetter()) { out.append(c); i++; continue }
        var n = 1
        while (i + n < pattern.length && pattern[i + n] == c) n++
        i += n
        fun num(v: Int) = v.toString().padStart(n, '0')
        out.append(
            when (c) {
                'y', 'u' -> if (n == 2) (p[0] % 100).toString().padStart(2, '0') else num(p[0])
                'M', 'L' -> when { n >= 4 -> monthsLong[p[1]]; n == 3 -> monthsLong[p[1]].take(3); else -> num(p[1] + 1) }
                'd' -> num(p[2])
                'E' -> if (n >= 4) daysLong[p[7]] else daysLong[p[7]].take(3)
                'H' -> num(p[3])
                'k' -> num(if (p[3] == 0) 24 else p[3])
                'h' -> num(if (p[3] % 12 == 0) 12 else p[3] % 12)
                'K' -> num(p[3] % 12)
                'm' -> num(p[4])
                's' -> num(p[5])
                'S' -> p[6].toString().padStart(3, '0').take(n.coerceAtLeast(1)).padEnd(n, '0')
                'a' -> if (p[3] < 12) "AM" else "PM"
                'Z', 'X', 'x' -> {
                    val off = if (utc) 0 else tz.getOffset(ms) / 60_000
                    if (off == 0 && c == 'X') "Z"
                    else (if (off < 0) "-" else "+") + (kotlin.math.abs(off) / 60).toString().padStart(2, '0') + (if (n >= 3 && c != 'Z') ":" else "") + (kotlin.math.abs(off) % 60).toString().padStart(2, '0')
                }
                'z' -> if (utc) "UTC" else tz.getID()
                else -> c.toString().repeat(n)
            }
        )
    }
    return out.toString()
}

abstract class DateFormat {
    var timeZone: TimeZone = TimeZone.getDefault()
    abstract fun format(d: Date): String
    abstract fun parse(s: String): Date?
    fun format(o: Any): String = when (o) { is Date -> format(o); is Number -> format(Date(o.toLong())); else -> o.toString() }

    companion object {
        const val SHORT = 3; const val MEDIUM = 2; const val LONG = 1; const val FULL = 0
        fun getDateInstance(): DateFormat = SimpleDateFormat("MMM d, yyyy")
        fun getDateInstance(style: Int): DateFormat = SimpleDateFormat(if (style == SHORT) "M/d/yy" else if (style >= MEDIUM) "MMM d, yyyy" else "MMMM d, yyyy")
        fun getDateInstance(style: Int, @Suppress("UNUSED_PARAMETER") l: Locale): DateFormat = getDateInstance(style)
        fun getTimeInstance(): DateFormat = SimpleDateFormat("h:mm a")
        fun getTimeInstance(style: Int): DateFormat = SimpleDateFormat(if (style == SHORT) "h:mm a" else "h:mm:ss a")
        fun getTimeInstance(style: Int, @Suppress("UNUSED_PARAMETER") l: Locale): DateFormat = getTimeInstance(style)
        fun getDateTimeInstance(): DateFormat = SimpleDateFormat("MMM d, yyyy h:mm a")
        fun getDateTimeInstance(d: Int, t: Int): DateFormat = SimpleDateFormat("MMM d, yyyy h:mm a")
        fun getDateTimeInstance(d: Int, t: Int, @Suppress("UNUSED_PARAMETER") l: Locale): DateFormat = getDateTimeInstance(d, t)
    }
}

class SimpleDateFormat(private val pattern: String, @Suppress("UNUSED_PARAMETER") locale: Locale? = null) : DateFormat() {
    constructor(pattern: String) : this(pattern, null)
    override fun format(d: Date): String = formatPattern(pattern, d.time, timeZone)
    fun toPattern() = pattern

    /** Parses what the browser understands (RFC 822 dates, ISO), falling back to the numeric fields of [pattern]. */
    override fun parse(s: String): Date? {
        val t = jsParseDate(s.trim())
        if (!t.isNaN()) return Date(t.toLong())
        val nums = Regex("\\d+").findAll(s).map { it.value.toInt() }.toList()
        val order = pattern.filter { it in "yMdHms" }.fold("") { acc, c -> if (acc.lastOrNull() == c) acc else acc + c }
        if (nums.size < order.length.coerceAtMost(3)) throw ParseException("Unparseable date: \"$s\"", 0)
        var y = 1970; var mo = 0; var d = 1; var h = 0; var mi = 0; var sec = 0
        order.forEachIndexed { i, c ->
            val v = nums.getOrNull(i) ?: return@forEachIndexed
            when (c) { 'y' -> y = if (v < 100) 2000 + v else v; 'M' -> mo = v - 1; 'd' -> d = v; 'H' -> h = v; 'm' -> mi = v; 's' -> sec = v }
        }
        return Date(millisOf(y, mo, d, h, mi, sec, 0, timeZone.getID() == "UTC"))
    }
}

class DecimalFormat(private val pattern: String) {
    fun format(v: Double): String {
        val decimals = pattern.substringAfter('.', "").count { it == '0' || it == '#' }
        val minDecimals = pattern.substringAfter('.', "").count { it == '0' }
        var s = jvmcompat.javaFormat("%.${decimals}f", arrayOf(v))
        if (decimals > minDecimals && '.' in s) {
            while (s.endsWith('0') && s.substringAfter('.').length > minDecimals) s = s.dropLast(1)
            if (s.endsWith('.')) s = s.dropLast(1)
        }
        return if (',' in pattern) {
            val (int, frac) = s.split('.').let { it[0] to it.getOrNull(1) }
            jvmcompat.javaFormat("%,d", arrayOf(int.toLong())) + (frac?.let { ".$it" } ?: "")
        } else s
    }
    fun format(v: Long) = format(v.toDouble())
    fun format(v: Int) = format(v.toDouble())
    fun format(v: Float) = format(v.toDouble())
}

object NumberFormat {
    fun getInstance(): DecimalFormat = DecimalFormat("#,##0.###")
    fun getInstance(@Suppress("UNUSED_PARAMETER") l: Locale): DecimalFormat = getInstance()
    fun getNumberInstance(): DecimalFormat = getInstance()
    fun getNumberInstance(@Suppress("UNUSED_PARAMETER") l: Locale): DecimalFormat = getInstance()
    fun getIntegerInstance(): DecimalFormat = DecimalFormat("#,##0")
    fun getPercentInstance(): DecimalFormat = DecimalFormat("#,##0")
}
