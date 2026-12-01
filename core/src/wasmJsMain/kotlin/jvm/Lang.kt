package jvmcompat

import kotlin.math.pow
import kotlin.math.roundToLong

/*
 * The browser's stand-ins for the bits of Java the PC app's code uses (System, Math, Thread, String.format...), so
 * that code compiles for the web unchanged. Each package of the PC code gets the names it expects from
 * Packages.kt. The browser has one thread: "threads" here are tasks run soon on it.
 */

internal fun jsNow(): Double = js("Date.now()")
internal fun jsPerfNow(): Double = js("(typeof performance !== 'undefined' ? performance.now() : Date.now())")
internal fun jsLater(ms: Int, f: () -> Unit): Int = js("setTimeout(f, ms)")
internal fun jsEvery(ms: Int, f: () -> Unit): Int = js("setInterval(f, ms)")
internal fun jsCancel(id: Int): Unit = js("{ clearTimeout(id); clearInterval(id); }")
internal fun jsLog(s: String): Unit = js("console.log(s)")
internal fun jsWarn(s: String): Unit = js("console.warn(s)")

/** Runs [f] soon, on the browser's one thread (what starting a thread or posting to the main thread becomes). */
fun runSoon(f: () -> Unit) {
    jsLater(0) { runCatching(f).onFailure { jsWarn("Sonicwave: ${it.stackTraceToString()}") } }
}

object JSystem {
    fun currentTimeMillis(): Long = jsNow().toLong()
    fun nanoTime(): Long = (jsPerfNow() * 1_000_000.0).toLong()
    fun getProperty(key: String): String? = when (key) {
        "os.name" -> "Web"
        "os.arch" -> "wasm"
        "user.home" -> "/home"
        "user.name" -> "web"
        "java.io.tmpdir" -> "/tmp"
        "line.separator" -> "\n"
        "file.separator" -> "/"
        else -> null
    }
    fun getProperty(key: String, def: String): String = getProperty(key) ?: def
    fun getenv(key: String): String? = null
    fun getenv(): Map<String, String> = emptyMap()
    val out = PrintStream(false)
    val err = PrintStream(true)
    fun gc() {}
    fun exit(code: Int) {}
    fun lineSeparator() = "\n"
    fun identityHashCode(o: Any?): Int = o.hashCode()
    fun arraycopy(src: Any, srcPos: Int, dest: Any, destPos: Int, length: Int) {
        when (src) {
            is ByteArray -> src.copyInto(dest as ByteArray, destPos, srcPos, srcPos + length)
            is ShortArray -> src.copyInto(dest as ShortArray, destPos, srcPos, srcPos + length)
            is IntArray -> src.copyInto(dest as IntArray, destPos, srcPos, srcPos + length)
            is LongArray -> src.copyInto(dest as LongArray, destPos, srcPos, srcPos + length)
            is FloatArray -> src.copyInto(dest as FloatArray, destPos, srcPos, srcPos + length)
            is DoubleArray -> src.copyInto(dest as DoubleArray, destPos, srcPos, srcPos + length)
            is CharArray -> src.copyInto(dest as CharArray, destPos, srcPos, srcPos + length)
            is BooleanArray -> src.copyInto(dest as BooleanArray, destPos, srcPos, srcPos + length)
            is Array<*> -> {
                @Suppress("UNCHECKED_CAST")
                (src as Array<Any?>).copyInto(dest as Array<Any?>, destPos, srcPos, srcPos + length)
            }
            else -> throw IllegalArgumentException("arraycopy: not an array")
        }
    }
}

class PrintStream(private val err: Boolean) {
    fun println(x: Any?) { if (err) jsWarn(x.toString()) else jsLog(x.toString()) }
    fun println() = println("")
    fun print(x: Any?) = println(x)
    fun flush() {}
}

object JRuntime {
    private val rt = JRuntimeInstance()
    fun getRuntime() = rt
}

class JRuntimeInstance {
    /** Nothing runs when a browser tab closes. */
    fun addShutdownHook(t: JThread) {}
    fun availableProcessors() = 1
    fun maxMemory(): Long = 2L * 1024 * 1024 * 1024
    fun totalMemory(): Long = maxMemory()
    fun freeMemory(): Long = maxMemory() / 2
}

object JMath {
    const val PI = kotlin.math.PI
    const val E = kotlin.math.E
    fun abs(x: Int) = kotlin.math.abs(x)
    fun abs(x: Long) = kotlin.math.abs(x)
    fun abs(x: Float) = kotlin.math.abs(x)
    fun abs(x: Double) = kotlin.math.abs(x)
    fun max(a: Int, b: Int) = kotlin.math.max(a, b)
    fun max(a: Long, b: Long) = kotlin.math.max(a, b)
    fun max(a: Float, b: Float) = kotlin.math.max(a, b)
    fun max(a: Double, b: Double) = kotlin.math.max(a, b)
    fun min(a: Int, b: Int) = kotlin.math.min(a, b)
    fun min(a: Long, b: Long) = kotlin.math.min(a, b)
    fun min(a: Float, b: Float) = kotlin.math.min(a, b)
    fun min(a: Double, b: Double) = kotlin.math.min(a, b)
    fun pow(a: Double, b: Double) = a.pow(b)
    fun sqrt(x: Double) = kotlin.math.sqrt(x)
    fun cbrt(x: Double) = kotlin.math.cbrt(x)
    fun exp(x: Double) = kotlin.math.exp(x)
    fun log(x: Double) = kotlin.math.ln(x)
    fun log10(x: Double) = kotlin.math.log10(x)
    fun log1p(x: Double) = kotlin.math.ln1p(x)
    fun floor(x: Double) = kotlin.math.floor(x)
    fun ceil(x: Double) = kotlin.math.ceil(x)
    fun rint(x: Double) = kotlin.math.round(x)
    fun round(x: Float): Int = if (x.isNaN()) 0 else kotlin.math.floor(x + 0.5f).toInt()
    fun round(x: Double): Long = if (x.isNaN()) 0 else kotlin.math.floor(x + 0.5).roundToLong()
    fun sin(x: Double) = kotlin.math.sin(x)
    fun cos(x: Double) = kotlin.math.cos(x)
    fun tan(x: Double) = kotlin.math.tan(x)
    fun asin(x: Double) = kotlin.math.asin(x)
    fun acos(x: Double) = kotlin.math.acos(x)
    fun atan(x: Double) = kotlin.math.atan(x)
    fun atan2(y: Double, x: Double) = kotlin.math.atan2(y, x)
    fun sinh(x: Double) = kotlin.math.sinh(x)
    fun cosh(x: Double) = kotlin.math.cosh(x)
    fun tanh(x: Double) = kotlin.math.tanh(x)
    fun hypot(a: Double, b: Double) = kotlin.math.hypot(a, b)
    fun signum(x: Double) = kotlin.math.sign(x)
    fun signum(x: Float) = kotlin.math.sign(x)
    fun toRadians(x: Double) = x * PI / 180.0
    fun toDegrees(x: Double) = x * 180.0 / PI
    fun random() = kotlin.random.Random.nextDouble()
    fun floorMod(a: Int, b: Int) = a.mod(b)
    fun floorMod(a: Long, b: Long) = a.mod(b)
    fun floorDiv(a: Int, b: Int) = kotlin.math.floor(a.toDouble() / b).toInt()
    fun floorDiv(a: Long, b: Long) = kotlin.math.floor(a.toDouble() / b).toLong()
    fun clamp(v: Double, lo: Double, hi: Double) = v.coerceIn(lo, hi)
    fun clamp(v: Float, lo: Float, hi: Float) = v.coerceIn(lo, hi)
    fun clamp(v: Long, lo: Int, hi: Int): Int = v.coerceIn(lo.toLong(), hi.toLong()).toInt()
}

/** java.lang.Runnable. */
fun interface Runnable {
    fun run()
}

/**
 * A "thread" in the browser: started, its work runs soon on the page's one thread. Code that waits in a loop
 * ([sleep]) can't wait here; sleep returns at once.
 */
open class JThread(private val target: Runnable? = null, var name: String = "thread") {
    constructor(name: String) : this(null, name)
    constructor(block: () -> Unit) : this(Runnable { block() }, "thread")
    constructor(block: () -> Unit, name: String) : this(Runnable { block() }, name)
    constructor(target: Runnable?, name: String, @Suppress("UNUSED_PARAMETER") stackSize: Long) : this(target, name)

    var isDaemon = false
    var priority = NORM_PRIORITY
    var isInterrupted = false
        private set
    var isAlive = false
        private set
    var uncaughtExceptionHandler: ((JThread, Throwable) -> Unit)? = null

    open fun run() { target?.run() }

    fun start() {
        isAlive = true
        runSoon {
            try { run() } finally { isAlive = false }
        }
    }

    fun interrupt() { isInterrupted = true }
    fun join() {}
    fun join(@Suppress("UNUSED_PARAMETER") ms: Long) {}
    fun setUncaughtExceptionHandler(h: (JThread, Throwable) -> Unit) { uncaughtExceptionHandler = h }

    companion object {
        const val MIN_PRIORITY = 1
        const val NORM_PRIORITY = 5
        const val MAX_PRIORITY = 10
        private val main = JThread(null, "main")
        /**
         * A browser can't pause: code that sleeps in a loop (waiting for something, polling) would spin and freeze
         * the page, since nothing else runs meanwhile. So sleeping ends the "thread" the way an interrupt does.
         */
        fun sleep(ms: Long) { if (ms > 0) throw InterruptedException("sleep isn't possible in a browser") }
        fun sleep(ms: Long, @Suppress("UNUSED_PARAMETER") nanos: Int) = sleep(ms)
        fun currentThread(): JThread = main
        fun interrupted(): Boolean = false
        fun yield() {}
        fun onSpinWait() {}
    }
}

class InterruptedException(message: String? = null) : Exception(message)

/** java.lang.Character's helpers the code uses. */
object JCharacter {
    fun isLetter(c: Char) = c.isLetter()
    fun isDigit(c: Char) = c.isDigit()
    fun isLetterOrDigit(c: Char) = c.isLetterOrDigit()
    fun isWhitespace(c: Char) = c.isWhitespace()
    fun isUpperCase(c: Char) = c.isUpperCase()
    fun isLowerCase(c: Char) = c.isLowerCase()
    fun toUpperCase(c: Char) = c.uppercaseChar()
    fun toLowerCase(c: Char) = c.lowercaseChar()
    fun getNumericValue(c: Char) = c.digitToIntOrNull() ?: -1
    fun isSurrogate(c: Char) = c.isSurrogate()
    fun isHighSurrogate(c: Char) = c.isHighSurrogate()
    fun toChars(cp: Int): CharArray = if (cp < 0x10000) charArrayOf(cp.toChar()) else {
        val v = cp - 0x10000
        charArrayOf((0xD800 + (v shr 10)).toChar(), (0xDC00 + (v and 0x3FF)).toChar())
    }
    fun isSupplementaryCodePoint(cp: Int) = cp >= 0x10000
    fun charCount(cp: Int) = if (cp >= 0x10000) 2 else 1
}

/** What `x.javaClass` and `X::class.java` give: the class's name. */
class JClass(private val k: kotlin.reflect.KClass<*>) {
    val simpleName: String get() = k.simpleName ?: "Object"
    val name: String get() = k.qualifiedName ?: simpleName
    val `package`: JPackage? get() = null
    fun getSimpleName() = simpleName
    fun getName() = name
    fun getResourceAsStream(@Suppress("UNUSED_PARAMETER") path: String): java.io.InputStream? = null
    fun isInstance(o: Any?) = k.isInstance(o)
    override fun equals(other: Any?) = other is JClass && other.k == k
    override fun hashCode() = k.hashCode()
    override fun toString() = "class $name"
}

class JPackage {
    val implementationVersion: String? get() = null
    val name: String get() = ""
}

object JInteger {
    const val MAX_VALUE = Int.MAX_VALUE
    const val MIN_VALUE = Int.MIN_VALUE
    fun parseInt(s: String) = s.trim().toInt()
    fun parseInt(s: String, radix: Int) = s.trim().toInt(radix)
    fun valueOf(s: String) = s.trim().toInt()
    fun toHexString(i: Int) = i.toUInt().toString(16)
    fun toString(i: Int) = i.toString()
    fun toString(i: Int, radix: Int) = i.toString(radix)
    fun compare(a: Int, b: Int) = a.compareTo(b)
    fun bitCount(i: Int) = i.countOneBits()
    fun signum(i: Int) = when { i > 0 -> 1; i < 0 -> -1; else -> 0 }
    fun max(a: Int, b: Int) = kotlin.math.max(a, b)
    fun min(a: Int, b: Int) = kotlin.math.min(a, b)
}

object JLong {
    const val MAX_VALUE = Long.MAX_VALUE
    const val MIN_VALUE = Long.MIN_VALUE
    fun parseLong(s: String) = s.trim().toLong()
    fun parseLong(s: String, radix: Int) = s.trim().toLong(radix)
    fun valueOf(s: String) = s.trim().toLong()
    fun toHexString(i: Long) = i.toULong().toString(16)
    fun toString(i: Long) = i.toString()
    fun compare(a: Long, b: Long) = a.compareTo(b)
}

object JDouble {
    const val MAX_VALUE = Double.MAX_VALUE
    const val MIN_VALUE = Double.MIN_VALUE
    const val NaN = Double.NaN
    const val POSITIVE_INFINITY = Double.POSITIVE_INFINITY
    const val NEGATIVE_INFINITY = Double.NEGATIVE_INFINITY
    fun parseDouble(s: String) = s.trim().toDouble()
    fun valueOf(s: String) = s.trim().toDouble()
    fun isNaN(d: Double) = d.isNaN()
    fun isInfinite(d: Double) = d.isInfinite()
    fun compare(a: Double, b: Double) = a.compareTo(b)
    fun toString(d: Double) = d.toString()
}

object JFloat {
    const val MAX_VALUE = Float.MAX_VALUE
    const val MIN_VALUE = Float.MIN_VALUE
    const val NaN = Float.NaN
    fun parseFloat(s: String) = s.trim().toFloat()
    fun isNaN(f: Float) = f.isNaN()
    fun compare(a: Float, b: Float) = a.compareTo(b)
    fun floatToIntBits(f: Float) = f.toBits()
    fun intBitsToFloat(i: Int) = Float.fromBits(i)
}

object JBoolean {
    fun parseBoolean(s: String?) = s?.equals("true", ignoreCase = true) == true
}

// ------------------------------------------------------------------ annotations the JVM imports by default

@Target(AnnotationTarget.FIELD, AnnotationTarget.PROPERTY)
@Retention(AnnotationRetention.SOURCE)
annotation class JVolatile

@Target(AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY_GETTER, AnnotationTarget.PROPERTY_SETTER)
@Retention(AnnotationRetention.SOURCE)
annotation class JSynchronized

@Retention(AnnotationRetention.SOURCE)
annotation class JJvmStatic

@Retention(AnnotationRetention.SOURCE)
annotation class JJvmOverloads

@Retention(AnnotationRetention.SOURCE)
annotation class JJvmField

@Retention(AnnotationRetention.SOURCE)
annotation class JJvmName(val name: String)

@Retention(AnnotationRetention.SOURCE)
annotation class JTransient

@Retention(AnnotationRetention.SOURCE)
annotation class JThrows(vararg val exceptionClasses: kotlin.reflect.KClass<out Throwable>)

// ------------------------------------------------------------------ text

class Charset(val name: String) {
    fun name() = name
    fun displayName() = name
    override fun toString() = name
    companion object {
        fun forName(name: String) = Charset(name.uppercase())
        fun defaultCharset() = JCharsets.UTF_8
    }
}

object JCharsets {
    val UTF_8 = Charset("UTF-8")
    val US_ASCII = Charset("US-ASCII")
    val ISO_8859_1 = Charset("ISO-8859-1")
    val UTF_16 = Charset("UTF-16")
}

/** Bytes as text in [charset] (UTF-8, or one byte per character for Latin-1 and ASCII). */
fun decode(bytes: ByteArray, offset: Int, length: Int, charset: Charset?): String {
    val n = charset?.name?.uppercase() ?: "UTF-8"
    return if (n == "ISO-8859-1" || n == "US-ASCII" || n == "LATIN1") {
        val sb = StringBuilder(length)
        for (i in offset until offset + length) sb.append((bytes[i].toInt() and 0xFF).toChar())
        sb.toString()
    } else bytes.decodeToString(offset, offset + length)
}

fun encode(s: String, charset: Charset?): ByteArray {
    val n = charset?.name?.uppercase() ?: "UTF-8"
    return if (n == "ISO-8859-1" || n == "US-ASCII" || n == "LATIN1") ByteArray(s.length) { s[it].code.toByte() }
    else s.encodeToByteArray()
}

/**
 * Java's String.format for what the app uses: %s %d %f %e %x %c %b %% %n, with flags (- 0 + , space), width and
 * precision ("%02d", "%.1f", "%5.1f", "%,d", "%-10s", "%08X").
 */
fun javaFormat(format: String, args: Array<out Any?>): String {
    val out = StringBuilder()
    var i = 0
    var argIndex = 0
    while (i < format.length) {
        val c = format[i]
        if (c != '%') { out.append(c); i++; continue }
        i++
        if (i >= format.length) break
        // %1$s: an argument by position
        var explicit = -1
        val dollar = format.indexOf('$', i)
        if (dollar > i && format.substring(i, dollar).all { it.isDigit() }) {
            explicit = format.substring(i, dollar).toInt() - 1
            i = dollar + 1
        }
        var flags = ""
        while (i < format.length && format[i] in "-0+, #(") { flags += format[i]; i++ }
        var width = 0
        while (i < format.length && format[i].isDigit()) { width = width * 10 + (format[i] - '0'); i++ }
        var precision = -1
        if (i < format.length && format[i] == '.') {
            i++
            precision = 0
            while (i < format.length && format[i].isDigit()) { precision = precision * 10 + (format[i] - '0'); i++ }
        }
        if (i >= format.length) break
        val conv = format[i]
        i++
        if (conv == '%') { out.append('%'); continue }
        if (conv == 'n') { out.append('\n'); continue }
        val arg = if (explicit >= 0) args.getOrNull(explicit) else args.getOrNull(argIndex++)
        var s = when (conv) {
            'd' -> {
                val v = (arg as? Number)?.toLong() ?: arg.toString().toLongOrNull() ?: 0L
                var t = kotlin.math.abs(v).toString()
                if (',' in flags) t = group(t)
                (if (v < 0) "-" else if ('+' in flags) "+" else if (' ' in flags) " " else "") + t
            }
            'x', 'X' -> {
                val t = when (arg) {
                    is Byte -> (arg.toInt() and 0xFF).toString(16)
                    is Short -> (arg.toInt() and 0xFFFF).toString(16)
                    is Int -> arg.toUInt().toString(16)
                    is Long -> arg.toULong().toString(16)
                    else -> arg.toString()
                }
                if (conv == 'X') t.uppercase() else t
            }
            'o' -> ((arg as? Number)?.toLong() ?: 0L).toString(8)
            'f', 'e', 'E', 'g' -> {
                val v = (arg as? Number)?.toDouble() ?: arg.toString().toDoubleOrNull() ?: 0.0
                var t = if (conv == 'f') fixed(kotlin.math.abs(v), if (precision < 0) 6 else precision)
                else sci(kotlin.math.abs(v), if (precision < 0) 6 else precision, conv == 'E')
                if (',' in flags && conv == 'f') {
                    val dot = t.indexOf('.')
                    t = if (dot < 0) group(t) else group(t.substring(0, dot)) + t.substring(dot)
                }
                (if (v < 0 || (v == 0.0 && 1.0 / v < 0)) "-" else if ('+' in flags) "+" else if (' ' in flags) " " else "") + t
            }
            'c' -> when (arg) { is Char -> arg.toString(); is Number -> arg.toInt().toChar().toString(); else -> arg.toString() }
            'b', 'B' -> (if (arg is Boolean) arg else arg != null).toString()
            's', 'S' -> {
                val t = arg.toString()
                val cut = if (precision >= 0 && t.length > precision) t.substring(0, precision) else t
                if (conv == 'S') cut.uppercase() else cut
            }
            else -> arg.toString()
        }
        if (s.length < width) {
            s = when {
                '-' in flags -> s.padEnd(width)
                '0' in flags && conv in "dxXfeEgo" -> {
                    val sign = if (s.startsWith("-") || s.startsWith("+") || s.startsWith(" ")) s.substring(0, 1) else ""
                    sign + s.substring(sign.length).padStart(width - sign.length, '0')
                }
                else -> s.padStart(width)
            }
        }
        out.append(s)
    }
    return out.toString()
}

private fun group(digits: String): String {
    val sb = StringBuilder()
    for ((n, ch) in digits.withIndex()) {
        if (n > 0 && (digits.length - n) % 3 == 0) sb.append(',')
        sb.append(ch)
    }
    return sb.toString()
}

/** [v] (not negative) with [digits] decimals, rounded half up like Java. */
private fun fixed(v: Double, digits: Int): String {
    if (v.isNaN()) return "NaN"
    if (v.isInfinite()) return "Infinity"
    if (digits == 0) return kotlin.math.floor(v + 0.5).toLong().toString()
    val s = jsToFixed(v, digits)
    return s
}

private fun jsToFixed(v: Double, digits: Int): String = js("v.toFixed(digits)")

private fun sci(v: Double, digits: Int, upper: Boolean): String {
    val s = jsToExponential(v, digits)
    // JS writes 1.5e+3; Java writes 1.500000e+03
    val mant = s.substringBefore('e')
    val exp = s.substringAfter('e')
    val sign = if (exp.startsWith("-")) "-" else "+"
    val e = exp.trimStart('+', '-').padStart(2, '0')
    val r = "${mant}e$sign$e"
    return if (upper) r.uppercase() else r
}

private fun jsToExponential(v: Double, digits: Int): String = js("v.toExponential(digits)")
