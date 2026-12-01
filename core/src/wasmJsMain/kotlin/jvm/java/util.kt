package java.util

import jvmcompat.jsNow

/* java.util for the browser: dates come from the browser's clock and time zone. */

private fun jsLocalParts(ms: Double): JsArray<JsNumber> = js(
    "(function(d){ return [d.getFullYear(), d.getMonth(), d.getDate(), d.getHours(), d.getMinutes(), d.getSeconds(), d.getMilliseconds(), d.getDay(), d.getTimezoneOffset()]; })(new Date(ms))"
)
private fun jsUtcParts(ms: Double): JsArray<JsNumber> = js(
    "(function(d){ return [d.getUTCFullYear(), d.getUTCMonth(), d.getUTCDate(), d.getUTCHours(), d.getUTCMinutes(), d.getUTCSeconds(), d.getUTCMilliseconds(), d.getUTCDay(), 0]; })(new Date(ms))"
)
private fun jsLocalMs(y: Int, mo: Int, d: Int, h: Int, mi: Int, s: Int, ms: Int): Double = js("new Date(y, mo, d, h, mi, s, ms).getTime()")
private fun jsUtcMs(y: Int, mo: Int, d: Int, h: Int, mi: Int, s: Int, ms: Int): Double = js("Date.UTC(y, mo, d, h, mi, s, ms)")
private fun jsLang(): String = js("(navigator.language || 'en-US')")
private fun jsTzName(): String = js("(function(){ try { return Intl.DateTimeFormat().resolvedOptions().timeZone || 'UTC'; } catch (e) { return 'UTC'; } })()")
private fun jsOffsetMin(ms: Double): Int = js("new Date(ms).getTimezoneOffset()")
private fun jsRandomUuid(): String = js(
    "(typeof crypto !== 'undefined' && crypto.randomUUID) ? crypto.randomUUID() : 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, function(c){ var r = Math.random()*16|0; return (c==='x'?r:(r&3|8)).toString(16); })"
)

/** Year, month (0-11), day, hour, minute, second, ms, weekday (0 = Sunday) of [ms], local or UTC. */
internal fun parts(ms: Long, utc: Boolean): IntArray {
    val a = if (utc) jsUtcParts(ms.toDouble()) else jsLocalParts(ms.toDouble())
    return IntArray(9) { a[it]!!.toDouble().toInt() }
}

internal fun millisOf(y: Int, mo: Int, d: Int, h: Int, mi: Int, s: Int, ms: Int, utc: Boolean): Long =
    (if (utc) jsUtcMs(y, mo, d, h, mi, s, ms) else jsLocalMs(y, mo, d, h, mi, s, ms)).toLong()

class Locale(val language: String, val country: String = "", val variant: String = "") {
    fun getLanguage() = language
    fun getCountry() = country
    fun toLanguageTag() = if (country.isEmpty()) language else "$language-$country"
    fun getDisplayLanguage() = language
    fun getDisplayCountry() = country
    override fun toString() = if (country.isEmpty()) language else "${language}_$country"
    override fun equals(other: Any?) = other is Locale && other.language == language && other.country == country
    override fun hashCode() = toString().hashCode()

    companion object {
        val US = Locale("en", "US")
        val UK = Locale("en", "GB")
        val ENGLISH = Locale("en")
        val ROOT = Locale("")
        val GERMAN = Locale("de")
        val FRENCH = Locale("fr")
        private val default by lazy {
            val tag = jsLang()
            Locale(tag.substringBefore('-').lowercase(), tag.substringAfter('-', "").uppercase())
        }
        fun getDefault(): Locale = default
        fun forLanguageTag(tag: String) = Locale(tag.substringBefore('-'), tag.substringAfter('-', ""))
        fun getAvailableLocales(): Array<Locale> = arrayOf(US, UK, ENGLISH)
    }
}

class UUID(private val s: String) {
    override fun toString() = s
    override fun equals(other: Any?) = other is UUID && other.s == s
    override fun hashCode() = s.hashCode()
    companion object {
        fun randomUUID() = UUID(jsRandomUuid())
        fun fromString(s: String) = UUID(s.lowercase())
        fun nameUUIDFromBytes(b: ByteArray): UUID {
            val h = okio.ByteString.of(*b).md5().hex()
            return UUID("${h.substring(0, 8)}-${h.substring(8, 12)}-3${h.substring(13, 16)}-${h.substring(16, 20)}-${h.substring(20, 32)}")
        }
    }
}

open class TimeZone private constructor(private val tzId: String, private val utc: Boolean) {
    var id: String = tzId
    fun getID() = id
    /** Milliseconds ahead of UTC at [ms]. */
    fun getOffset(ms: Long): Int = if (utc) 0 else -jsOffsetMin(ms.toDouble()) * 60_000
    val rawOffset: Int get() = getOffset(jsNow().toLong())
    fun getRawOffset() = rawOffset
    fun inDaylightTime(@Suppress("UNUSED_PARAMETER") d: Date) = false
    internal val isUtc get() = utc
    fun getDisplayName() = id

    companion object {
        private val local by lazy { TimeZone(jsTzName(), false) }
        val UTC = TimeZone("UTC", true)
        fun getDefault(): TimeZone = local
        fun getTimeZone(id: String): TimeZone = if (id.equals("UTC", true) || id.equals("GMT", true) || id == "Z") UTC else local
        fun setDefault(@Suppress("UNUSED_PARAMETER") tz: TimeZone?) {}
    }
}

open class Date(var time: Long = jsNow().toLong()) : Comparable<Date> {
    fun getTime() = time
    fun before(o: Date) = time < o.time
    fun after(o: Date) = time > o.time
    override fun compareTo(other: Date) = time.compareTo(other.time)
    override fun equals(other: Any?) = other is Date && other.time == time
    override fun hashCode() = time.hashCode()
    override fun toString(): String = java.text.SimpleDateFormat("EEE MMM dd HH:mm:ss yyyy").format(this)
}

open class Calendar private constructor(private var tz: TimeZone) {
    private var ms: Long = jsNow().toLong()
    var timeInMillis: Long
        get() = ms
        set(v) { ms = v }
    var time: Date
        get() = Date(ms)
        set(d) { ms = d.time }
    var timeZone: TimeZone
        get() = tz
        set(v) { tz = v }
    var firstDayOfWeek = SUNDAY

    fun getTimeInMillis() = ms
    fun setTimeInMillis(v: Long) { ms = v }
    fun getTime() = Date(ms)
    fun setTime(d: Date) { ms = d.time }

    private fun p() = parts(ms, tz.isUtc)

    fun get(field: Int): Int {
        val p = p()
        return when (field) {
            ERA -> 1
            YEAR -> p[0]
            MONTH -> p[1]
            DAY_OF_MONTH -> p[2]
            HOUR_OF_DAY -> p[3]
            HOUR -> p[3] % 12
            AM_PM -> if (p[3] < 12) AM else PM
            MINUTE -> p[4]
            SECOND -> p[5]
            MILLISECOND -> p[6]
            DAY_OF_WEEK -> p[7] + 1
            DAY_OF_YEAR -> ((ms - millisOf(p[0], 0, 1, 0, 0, 0, 0, tz.isUtc) + offsetFix(p[0])) / 86_400_000L).toInt() + 1
            WEEK_OF_YEAR -> (get(DAY_OF_YEAR) - 1) / 7 + 1
            ZONE_OFFSET -> tz.getOffset(ms)
            DST_OFFSET -> 0
            else -> 0
        }
    }

    // Days between local midnights across a DST change: count from local-midnight to local-midnight.
    private fun offsetFix(year: Int): Long {
        if (tz.isUtc) return 0
        return (tz.getOffset(ms) - tz.getOffset(millisOf(year, 0, 1, 0, 0, 0, 0, false))).toLong()
    }

    fun set(field: Int, value: Int) {
        val p = p()
        when (field) {
            YEAR -> p[0] = value
            MONTH -> p[1] = value
            DAY_OF_MONTH -> p[2] = value
            HOUR_OF_DAY, HOUR -> p[3] = value
            MINUTE -> p[4] = value
            SECOND -> p[5] = value
            MILLISECOND -> p[6] = value
            DAY_OF_YEAR -> { p[1] = 0; p[2] = value }
            DAY_OF_WEEK -> p[2] += value - (p[7] + 1)
            else -> return
        }
        ms = millisOf(p[0], p[1], p[2], p[3], p[4], p[5], p[6], tz.isUtc)
    }

    fun set(year: Int, month: Int, day: Int) { set(year, month, day, get(HOUR_OF_DAY), get(MINUTE), get(SECOND)) }
    fun set(year: Int, month: Int, day: Int, hour: Int, minute: Int) { set(year, month, day, hour, minute, get(SECOND)) }
    fun set(year: Int, month: Int, day: Int, hour: Int, minute: Int, second: Int) {
        ms = millisOf(year, month, day, hour, minute, second, get(MILLISECOND), tz.isUtc)
    }

    fun add(field: Int, amount: Int) {
        val p = p()
        when (field) {
            YEAR -> p[0] += amount
            MONTH -> p[1] += amount
            DAY_OF_MONTH, DAY_OF_YEAR, DAY_OF_WEEK -> p[2] += amount
            WEEK_OF_YEAR -> p[2] += amount * 7
            HOUR_OF_DAY, HOUR -> { ms += amount * 3_600_000L; return }
            MINUTE -> { ms += amount * 60_000L; return }
            SECOND -> { ms += amount * 1000L; return }
            MILLISECOND -> { ms += amount; return }
            else -> return
        }
        ms = millisOf(p[0], p[1], p[2], p[3], p[4], p[5], p[6], tz.isUtc)
    }

    fun clear() { ms = 0 }
    fun getActualMaximum(field: Int): Int = when (field) {
        DAY_OF_MONTH -> { val p = p(); parts(millisOf(p[0], p[1] + 1, 0, 12, 0, 0, 0, tz.isUtc), tz.isUtc)[2] }
        DAY_OF_YEAR -> { val y = get(YEAR); if ((y % 4 == 0 && y % 100 != 0) || y % 400 == 0) 366 else 365 }
        else -> 0
    }
    fun clone(): Any = Calendar(tz).also { it.ms = ms }
    override fun equals(other: Any?) = other is Calendar && other.ms == ms
    override fun hashCode() = ms.hashCode()

    companion object {
        const val ERA = 0; const val YEAR = 1; const val MONTH = 2; const val WEEK_OF_YEAR = 3; const val WEEK_OF_MONTH = 4
        const val DATE = 5; const val DAY_OF_MONTH = 5; const val DAY_OF_YEAR = 6; const val DAY_OF_WEEK = 7
        const val DAY_OF_WEEK_IN_MONTH = 8; const val AM_PM = 9; const val HOUR = 10; const val HOUR_OF_DAY = 11
        const val MINUTE = 12; const val SECOND = 13; const val MILLISECOND = 14; const val ZONE_OFFSET = 15; const val DST_OFFSET = 16
        const val SUNDAY = 1; const val MONDAY = 2; const val TUESDAY = 3; const val WEDNESDAY = 4; const val THURSDAY = 5
        const val FRIDAY = 6; const val SATURDAY = 7
        const val JANUARY = 0; const val FEBRUARY = 1; const val MARCH = 2; const val APRIL = 3; const val MAY = 4; const val JUNE = 5
        const val JULY = 6; const val AUGUST = 7; const val SEPTEMBER = 8; const val OCTOBER = 9; const val NOVEMBER = 10; const val DECEMBER = 11
        const val AM = 0; const val PM = 1
        fun getInstance(): Calendar = Calendar(TimeZone.getDefault())
        fun getInstance(tz: TimeZone): Calendar = Calendar(tz)
        fun getInstance(@Suppress("UNUSED_PARAMETER") locale: Locale): Calendar = Calendar(TimeZone.getDefault())
        fun getInstance(tz: TimeZone, @Suppress("UNUSED_PARAMETER") locale: Locale): Calendar = Calendar(tz)
    }
}



/** java.util.Base64, from Kotlin's. */
@OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
object Base64 {
    class Encoder internal constructor(private val url: Boolean, private val pad: Boolean, private val mime: Boolean = false) {
        private val b = if (url) kotlin.io.encoding.Base64.UrlSafe else if (mime) kotlin.io.encoding.Base64.Mime else kotlin.io.encoding.Base64.Default
        fun encodeToString(src: ByteArray): String { val s = b.encode(src); return if (pad) s else s.trimEnd('=') }
        fun encode(src: ByteArray): ByteArray = encodeToString(src).encodeToByteArray()
        fun withoutPadding() = Encoder(url, false, mime)
    }
    class Decoder internal constructor(private val url: Boolean, private val mime: Boolean) {
        fun decode(src: String): ByteArray {
            var s = if (mime) src.filter { !it.isWhitespace() } else src
            if (url) s = s.replace('-', '+').replace('_', '/')
            while (s.length % 4 != 0) s += "="
            return kotlin.io.encoding.Base64.Default.decode(s)
        }
        fun decode(src: ByteArray): ByteArray = decode(src.decodeToString())
    }
    fun getEncoder() = Encoder(false, true)
    fun getUrlEncoder() = Encoder(true, true)
    fun getMimeEncoder() = Encoder(false, true, true)
    fun getDecoder() = Decoder(false, false)
    fun getUrlDecoder() = Decoder(true, false)
    fun getMimeDecoder() = Decoder(false, true)
}

object Collections {
    fun <T> synchronizedList(l: MutableList<T>): MutableList<T> = l
    fun <K, V> synchronizedMap(m: MutableMap<K, V>): MutableMap<K, V> = m
    fun <T> synchronizedSet(s: MutableSet<T>): MutableSet<T> = s
    fun <T> unmodifiableList(l: List<T>): List<T> = l
    fun <K, V> unmodifiableMap(m: Map<K, V>): Map<K, V> = m
    fun <T> unmodifiableSet(s: Set<T>): Set<T> = s
    fun <T> emptyList(): List<T> = kotlin.collections.emptyList()
    fun <K, V> emptyMap(): Map<K, V> = kotlin.collections.emptyMap()
    fun <T> emptySet(): Set<T> = kotlin.collections.emptySet()
    fun <T> singletonList(t: T): List<T> = listOf(t)
    fun <T> shuffle(l: MutableList<T>) = l.shuffle()
    fun <T> shuffle(l: MutableList<T>, r: kotlin.random.Random) = l.shuffle(r)
    fun <T> reverse(l: MutableList<T>) = l.reverse()
    fun <T> swap(l: MutableList<T>, i: Int, j: Int) { val t = l[i]; l[i] = l[j]; l[j] = t }
    fun <T : Comparable<T>> sort(l: MutableList<T>) = l.sort()
    fun <T> sort(l: MutableList<T>, c: Comparator<in T>) = l.sortWith(c)
    fun <T> nCopies(n: Int, t: T): List<T> = List(n) { t }
    fun <T : Comparable<T>> max(c: Collection<T>): T = c.max()
    fun <T : Comparable<T>> min(c: Collection<T>): T = c.min()
    fun <E> newSetFromMap(@Suppress("UNUSED_PARAMETER") m: MutableMap<E, Boolean>): MutableSet<E> = LinkedHashSet()
}

object Objects {
    fun equals(a: Any?, b: Any?) = a == b
    fun hash(vararg values: Any?) = values.contentHashCode()
    fun hashCode(o: Any?) = o?.hashCode() ?: 0
    fun <T> requireNonNull(o: T?): T = o ?: throw NullPointerException()
    fun <T> requireNonNull(o: T?, message: String): T = o ?: throw NullPointerException(message)
    fun isNull(o: Any?) = o == null
    fun nonNull(o: Any?) = o != null
    fun toString(o: Any?) = o.toString()
}

class Timer(@Suppress("UNUSED_PARAMETER") name: String = "", @Suppress("UNUSED_PARAMETER") daemon: Boolean = false) {
    constructor(daemon: Boolean) : this("", daemon)
    private val ex = java.util.concurrent.Executors.newSingleThreadScheduledExecutor()
    fun schedule(task: TimerTask, delay: Long) { task.f = ex.schedule(jvmcompat.Runnable { task.run() }, delay, java.util.concurrent.TimeUnit.MILLISECONDS) }
    fun schedule(task: TimerTask, delay: Long, period: Long) { task.f = ex.scheduleWithFixedDelay(jvmcompat.Runnable { task.run() }, delay, period, java.util.concurrent.TimeUnit.MILLISECONDS) }
    fun scheduleAtFixedRate(task: TimerTask, delay: Long, period: Long) { task.f = ex.scheduleAtFixedRate(jvmcompat.Runnable { task.run() }, delay, period, java.util.concurrent.TimeUnit.MILLISECONDS) }
    fun cancel() { ex.shutdown() }
    fun purge() = 0
}

abstract class TimerTask {
    internal var f: java.util.concurrent.Future<*>? = null
    abstract fun run()
    fun cancel(): Boolean = f?.cancel(false) ?: false
}

class StringTokenizer(s: String, delims: String = " \t\n\r") {
    private val parts = s.split(*delims.toCharArray()).filter { it.isNotEmpty() }
    private var i = 0
    fun hasMoreTokens() = i < parts.size
    fun nextToken() = parts[i++]
    fun countTokens() = parts.size - i
    fun hasMoreElements() = hasMoreTokens()
    fun nextElement(): Any = nextToken()
}

open class NoSuchElementException(message: String? = null) : kotlin.NoSuchElementException(message)

/** java.util.LinkedHashMap, with access order and removeEldestEntry (for small caches). */
open class LinkedHashMap<K, V>(@Suppress("UNUSED_PARAMETER") initialCapacity: Int = 16, @Suppress("UNUSED_PARAMETER") loadFactor: Float = 0.75f,
                               private val accessOrder: Boolean = false) : AbstractMutableMap<K, V>() {
    private val m = kotlin.collections.LinkedHashMap<K, V>()
    override val entries: MutableSet<MutableMap.MutableEntry<K, V>> get() = m.entries
    override fun put(key: K, value: V): V? {
        val old = if (accessOrder) m.remove(key) else null
        val r = m.put(key, value) ?: old
        m.entries.firstOrNull()?.let { if (removeEldestEntry(it)) m.remove(it.key) }
        return r
    }
    override fun get(key: K): V? {
        if (!accessOrder || !m.containsKey(key)) return m[key]
        val v = m.remove(key)
        @Suppress("UNCHECKED_CAST")
        m[key] = v as V
        return v
    }
    override fun containsKey(key: K) = m.containsKey(key)
    override fun remove(key: K): V? = m.remove(key)
    override fun clear() = m.clear()
    override val size: Int get() = m.size
    protected open fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?): Boolean = false
}

/** Keys compared by identity in Java; here by equality (the app only uses it to make a set of listeners). */
class IdentityHashMap<K, V> : AbstractMutableMap<K, V>() {
    private val m = HashMap<K, V>()
    override val entries: MutableSet<MutableMap.MutableEntry<K, V>> get() = m.entries
    override fun put(key: K, value: V): V? = m.put(key, value)
}
