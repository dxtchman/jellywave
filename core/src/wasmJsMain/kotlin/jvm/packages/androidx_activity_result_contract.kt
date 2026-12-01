package androidx.activity.result.contract

/*
 * The names a JVM gives this package without imports (java.lang, kotlin.jvm, kotlin.io and kotlin.text's JVM-only
 * parts), so the PC app's code compiles in the browser unchanged. Generated for each package: see Lang.kt.
 */

typealias System = jvmcompat.JSystem
typealias Math = jvmcompat.JMath
typealias StrictMath = jvmcompat.JMath
typealias Thread = jvmcompat.JThread
typealias Runnable = jvmcompat.Runnable
typealias Runtime = jvmcompat.JRuntime
typealias Character = jvmcompat.JCharacter
typealias Integer = jvmcompat.JInteger
typealias Charsets = jvmcompat.JCharsets
typealias InterruptedException = jvmcompat.InterruptedException
typealias Volatile = jvmcompat.JVolatile
typealias Synchronized = jvmcompat.JSynchronized
typealias JvmStatic = jvmcompat.JJvmStatic
typealias JvmOverloads = jvmcompat.JJvmOverloads
typealias JvmField = jvmcompat.JJvmField
typealias JvmName = jvmcompat.JJvmName
typealias Transient = jvmcompat.JTransient
typealias Throws = jvmcompat.JThrows

/** No IO threads in a browser: work runs on the page's one thread. */
val kotlinx.coroutines.Dispatchers.IO: kotlinx.coroutines.CoroutineDispatcher get() = kotlinx.coroutines.Dispatchers.Default

/** One thread: nothing to lock. */
inline fun <R> synchronized(@Suppress("UNUSED_PARAMETER") lock: Any, block: () -> R): R = block()

fun String.format(vararg args: Any?): String = jvmcompat.javaFormat(this, args)
fun String.format(@Suppress("UNUSED_PARAMETER") locale: java.util.Locale?, vararg args: Any?): String = jvmcompat.javaFormat(this, args)
fun String.Companion.format(format: String, vararg args: Any?): String = jvmcompat.javaFormat(format, args)
fun String.Companion.format(@Suppress("UNUSED_PARAMETER") locale: java.util.Locale?, format: String, vararg args: Any?): String = jvmcompat.javaFormat(format, args)
fun String.toByteArray(charset: jvmcompat.Charset = jvmcompat.JCharsets.UTF_8): ByteArray = jvmcompat.encode(this, charset)
fun String(bytes: ByteArray, charset: jvmcompat.Charset = jvmcompat.JCharsets.UTF_8): String = jvmcompat.decode(bytes, 0, bytes.size, charset)
fun String(bytes: ByteArray, offset: Int, length: Int, charset: jvmcompat.Charset = jvmcompat.JCharsets.UTF_8): String = jvmcompat.decode(bytes, offset, length, charset)
fun String(chars: CharArray): String = chars.concatToString()
fun String(chars: CharArray, offset: Int, length: Int): String = chars.concatToString(offset, offset + length)
fun ByteArray.toString(charset: jvmcompat.Charset): String = jvmcompat.decode(this, 0, size, charset)
fun ByteArray.inputStream(): java.io.InputStream = java.io.ByteArrayInputStream(this)
fun ByteArray.inputStream(offset: Int, length: Int): java.io.InputStream = java.io.ByteArrayInputStream(this, offset, length)
fun String.byteInputStream(): java.io.InputStream = java.io.ByteArrayInputStream(encodeToByteArray())
fun String.reader(): java.io.Reader = java.io.StringReader(this)
fun String.lowercase(@Suppress("UNUSED_PARAMETER") locale: java.util.Locale): String = lowercase()
fun String.uppercase(@Suppress("UNUSED_PARAMETER") locale: java.util.Locale): String = uppercase()
fun Char.lowercase(@Suppress("UNUSED_PARAMETER") locale: java.util.Locale): String = lowercase()
fun Char.uppercase(@Suppress("UNUSED_PARAMETER") locale: java.util.Locale): String = uppercase()
fun Char.titlecase(@Suppress("UNUSED_PARAMETER") locale: java.util.Locale): String = titlecase()
fun String.intern(): String = this
fun <T : Comparable<T>> Iterable<T>.toSortedSet(): MutableSet<T> = sorted().toCollection(LinkedHashSet())
fun <T> Iterable<T>.toSortedSet(comparator: Comparator<in T>): MutableSet<T> = sortedWith(comparator).toCollection(LinkedHashSet())
inline fun measureTimeMillis(block: () -> Unit): Long { val t = jvmcompat.JSystem.currentTimeMillis(); block(); return jvmcompat.JSystem.currentTimeMillis() - t }
inline fun measureNanoTime(block: () -> Unit): Long { val t = jvmcompat.JSystem.nanoTime(); block(); return jvmcompat.JSystem.nanoTime() - t }

typealias Object = Any
val Any.javaClass: jvmcompat.JClass get() = jvmcompat.JClass(this::class)
val <T : Any> kotlin.reflect.KClass<T>.java: jvmcompat.JClass get() = jvmcompat.JClass(this)

// Java 8's default methods on maps.
fun <K, V> MutableMap<K, V>.putIfAbsent(key: K, value: V): V? { val old = get(key); if (old == null) put(key, value); return old }
fun <K, V> MutableMap<K, V>.computeIfAbsent(key: K, f: (K) -> V): V = get(key) ?: f(key).also { put(key, it) }
fun <K, V> MutableMap<K, V>.computeIfPresent(key: K, f: (K, V) -> V?): V? { val old = get(key) ?: return null; val v = f(key, old); if (v == null) remove(key) else put(key, v); return v }
fun <K, V> MutableMap<K, V>.compute(key: K, f: (K, V?) -> V?): V? { val v = f(key, get(key)); if (v == null) remove(key) else put(key, v); return v }
fun <K, V> MutableMap<K, V>.merge(key: K, value: V, f: (V, V) -> V?): V? { val old = get(key); val v = if (old == null) value else f(old, value); if (v == null) remove(key) else put(key, v); return v }
fun <K, V> Map<K, V>.getOrDefault(key: K, defaultValue: V): V = get(key) ?: defaultValue
fun <K, V> MutableMap<K, V>.replace(key: K, oldValue: V, newValue: V): Boolean = if (containsKey(key) && get(key) == oldValue) { put(key, newValue); true } else false
fun <K, V> MutableMap<K, V>.replaceAll(f: (K, V) -> V) { for (e in entries.toList()) put(e.key, f(e.key, e.value)) }
fun <K : Comparable<K>, V> Map<K, V>.toSortedMap(): MutableMap<K, V> = entries.sortedBy { it.key }.associateTo(LinkedHashMap()) { it.key to it.value }
fun <K, V> Map<K, V>.toSortedMap(comparator: Comparator<in K>): MutableMap<K, V> = entries.sortedWith(compareBy(comparator) { it.key }).associateTo(LinkedHashMap()) { it.key to it.value }
fun <T> MutableCollection<T>.removeIf(f: (T) -> Boolean): Boolean = removeAll(f)
fun <T> MutableList<T>.replaceAll(f: (T) -> T) { for (i in indices) this[i] = f(this[i]) }
fun <T> Iterable<T>.forEachJ(f: (T) -> Unit) = forEach(f)

/** The lines of a throwable's stack trace (the JVM gives StackTraceElements; their text is the same). */
val Throwable.stackTrace: Array<String> get() = stackTraceToString().lines().drop(1).map { it.trim().removePrefix("at ") }.filter { it.isNotEmpty() }.toTypedArray()
