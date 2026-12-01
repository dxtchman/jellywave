package java.util.concurrent

import jvmcompat.JThread
import jvmcompat.Runnable
import jvmcompat.jsCancel
import jvmcompat.jsEvery
import jvmcompat.jsLater
import jvmcompat.jsWarn

/*
 * java.util.concurrent for the browser: there's one thread, so executors run their tasks soon (in order) on it,
 * timers are setTimeout/setInterval, and "concurrent" collections are plain ones.
 */

enum class TimeUnit(private val ms: Double) {
    NANOSECONDS(1e-6), MICROSECONDS(1e-3), MILLISECONDS(1.0), SECONDS(1000.0), MINUTES(60_000.0), HOURS(3_600_000.0), DAYS(86_400_000.0);

    fun toMillis(d: Long): Long = (d * ms).toLong()
    fun toSeconds(d: Long): Long = (d * ms / 1000.0).toLong()
    fun toMinutes(d: Long): Long = (d * ms / 60_000.0).toLong()
    fun toHours(d: Long): Long = (d * ms / 3_600_000.0).toLong()
    fun toDays(d: Long): Long = (d * ms / 86_400_000.0).toLong()
    fun toNanos(d: Long): Long = (d * ms * 1e6).toLong()
    fun toMicros(d: Long): Long = (d * ms * 1e3).toLong()
    fun sleep(@Suppress("UNUSED_PARAMETER") d: Long) {}
}

fun interface Callable<V> {
    fun call(): V
}

fun interface ThreadFactory {
    fun newThread(r: Runnable): JThread
}

open class ExecutionException(message: String? = null, cause: Throwable? = null) : Exception(message, cause)
class TimeoutException(message: String? = null) : Exception(message)
class RejectedExecutionException(message: String? = null) : RuntimeException(message)
class CancellationException(message: String? = null) : IllegalStateException(message)

interface Future<V> {
    fun cancel(mayInterruptIfRunning: Boolean): Boolean
    val isCancelled: Boolean
    val isDone: Boolean
    fun get(): V
    fun get(timeout: Long, unit: TimeUnit): V
}

interface ScheduledFuture<V> : Future<V>, Delayed

interface Delayed {
    fun getDelay(unit: TimeUnit): Long
}

/** A task's result. [get] can't wait in the browser: it has the result once the task has run, or throws. */
open class SimpleFuture<V> : ScheduledFuture<V> {
    internal var timer = -1
    private var done = false
    private var cancelled = false
    private var value: V? = null
    private var error: Throwable? = null

    internal fun complete(v: V) { value = v; done = true }
    internal fun fail(t: Throwable) { error = t; done = true }

    override fun cancel(mayInterruptIfRunning: Boolean): Boolean {
        if (done) return false
        cancelled = true
        done = true
        if (timer >= 0) jsCancel(timer)
        return true
    }
    override val isCancelled get() = cancelled
    override val isDone get() = done
    @Suppress("UNCHECKED_CAST")
    override fun get(): V {
        if (cancelled) throw CancellationException()
        error?.let { throw ExecutionException(it.message, it) }
        if (!done) throw TimeoutException("Not done yet (the browser can't wait for it)")
        return value as V
    }
    override fun get(timeout: Long, unit: TimeUnit): V = get()
    override fun getDelay(unit: TimeUnit): Long = 0
}

interface Executor {
    fun execute(command: Runnable)
}

interface ExecutorService : Executor {
    fun shutdown()
    fun shutdownNow(): List<Runnable>
    fun isShutdown(): Boolean
    fun isTerminated(): Boolean
    fun awaitTermination(timeout: Long, unit: TimeUnit): Boolean
    fun <T> submit(task: Callable<T>): Future<T>
    fun submit(task: Runnable): Future<*>
}

interface ScheduledExecutorService : ExecutorService {
    fun schedule(command: Runnable, delay: Long, unit: TimeUnit): ScheduledFuture<*>
    fun <V> schedule(callable: Callable<V>, delay: Long, unit: TimeUnit): ScheduledFuture<V>
    fun scheduleAtFixedRate(command: Runnable, initialDelay: Long, period: Long, unit: TimeUnit): ScheduledFuture<*>
    fun scheduleWithFixedDelay(command: Runnable, initialDelay: Long, delay: Long, unit: TimeUnit): ScheduledFuture<*>
}

/** Every executor: tasks run soon, one after another, on the page's thread. */
class BrowserExecutor : ScheduledExecutorService {
    private var shut = false

    private fun run(f: () -> Unit) {
        try { f() } catch (t: Throwable) { jsWarn("Sonicwave task failed: ${t.stackTraceToString()}") }
    }

    override fun execute(command: Runnable) {
        if (shut) throw RejectedExecutionException("shut down")
        jsLater(0) { run { command.run() } }
    }

    override fun shutdown() { shut = true }
    override fun shutdownNow(): List<Runnable> { shut = true; return emptyList() }
    override fun isShutdown() = shut
    override fun isTerminated() = shut
    override fun awaitTermination(timeout: Long, unit: TimeUnit) = true

    override fun <T> submit(task: Callable<T>): Future<T> {
        val f = SimpleFuture<T>()
        f.timer = jsLater(0) { if (!f.isCancelled) try { f.complete(task.call()) } catch (t: Throwable) { f.fail(t) } }
        return f
    }

    override fun submit(task: Runnable): Future<*> {
        val f = SimpleFuture<Unit>()
        f.timer = jsLater(0) { if (!f.isCancelled) try { task.run(); f.complete(Unit) } catch (t: Throwable) { f.fail(t) } }
        return f
    }

    override fun schedule(command: Runnable, delay: Long, unit: TimeUnit): ScheduledFuture<*> {
        val f = SimpleFuture<Unit>()
        f.timer = jsLater(unit.toMillis(delay).coerceIn(0, Int.MAX_VALUE.toLong()).toInt()) {
            if (!f.isCancelled) try { command.run(); f.complete(Unit) } catch (t: Throwable) { f.fail(t) }
        }
        return f
    }

    override fun <V> schedule(callable: Callable<V>, delay: Long, unit: TimeUnit): ScheduledFuture<V> {
        val f = SimpleFuture<V>()
        f.timer = jsLater(unit.toMillis(delay).coerceIn(0, Int.MAX_VALUE.toLong()).toInt()) {
            if (!f.isCancelled) try { f.complete(callable.call()) } catch (t: Throwable) { f.fail(t) }
        }
        return f
    }

    private fun repeat(command: Runnable, initialDelay: Long, period: Long, unit: TimeUnit): ScheduledFuture<*> {
        val f = object : SimpleFuture<Unit>() {}
        val first = unit.toMillis(initialDelay).coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
        val every = unit.toMillis(period).coerceIn(1, Int.MAX_VALUE.toLong()).toInt()
        f.timer = jsLater(first) {
            if (!f.isCancelled) {
                run { command.run() }
                f.timer = jsEvery(every) { if (!f.isCancelled) run { command.run() } }
            }
        }
        return f
    }

    override fun scheduleAtFixedRate(command: Runnable, initialDelay: Long, period: Long, unit: TimeUnit) = repeat(command, initialDelay, period, unit)
    override fun scheduleWithFixedDelay(command: Runnable, initialDelay: Long, delay: Long, unit: TimeUnit) = repeat(command, initialDelay, delay, unit)
}

object Executors {
    fun newSingleThreadExecutor(): ExecutorService = BrowserExecutor()
    fun newSingleThreadExecutor(@Suppress("UNUSED_PARAMETER") factory: ThreadFactory): ExecutorService = BrowserExecutor()
    fun newSingleThreadExecutor(@Suppress("UNUSED_PARAMETER") factory: (Runnable) -> JThread): ExecutorService = BrowserExecutor()
    fun newFixedThreadPool(@Suppress("UNUSED_PARAMETER") n: Int): ExecutorService = BrowserExecutor()
    fun newFixedThreadPool(@Suppress("UNUSED_PARAMETER") n: Int, @Suppress("UNUSED_PARAMETER") factory: ThreadFactory): ExecutorService = BrowserExecutor()
    fun newFixedThreadPool(@Suppress("UNUSED_PARAMETER") n: Int, @Suppress("UNUSED_PARAMETER") factory: (Runnable) -> JThread): ExecutorService = BrowserExecutor()
    fun newCachedThreadPool(): ExecutorService = BrowserExecutor()
    fun newCachedThreadPool(@Suppress("UNUSED_PARAMETER") factory: ThreadFactory): ExecutorService = BrowserExecutor()
    fun newSingleThreadScheduledExecutor(): ScheduledExecutorService = BrowserExecutor()
    fun newSingleThreadScheduledExecutor(@Suppress("UNUSED_PARAMETER") factory: ThreadFactory): ScheduledExecutorService = BrowserExecutor()
    fun newSingleThreadScheduledExecutor(@Suppress("UNUSED_PARAMETER") factory: (Runnable) -> JThread): ScheduledExecutorService = BrowserExecutor()
    fun newScheduledThreadPool(@Suppress("UNUSED_PARAMETER") n: Int): ScheduledExecutorService = BrowserExecutor()
    fun newScheduledThreadPool(@Suppress("UNUSED_PARAMETER") n: Int, @Suppress("UNUSED_PARAMETER") factory: ThreadFactory): ScheduledExecutorService = BrowserExecutor()
    fun newWorkStealingPool(): ExecutorService = BrowserExecutor()
    fun <T> callable(task: Runnable, result: T): Callable<T> = Callable { task.run(); result }
}

/** A map ([HashMap]) with the extra calls ConcurrentHashMap has. One thread: nothing to lock. */
class ConcurrentHashMap<K, V>(private val m: HashMap<K, V> = HashMap()) : MutableMap<K, V> by m {
    constructor(@Suppress("UNUSED_PARAMETER") initialCapacity: Int) : this(HashMap())
    constructor(@Suppress("UNUSED_PARAMETER") initialCapacity: Int, @Suppress("UNUSED_PARAMETER") loadFactor: Float) : this(HashMap())
    constructor(from: Map<out K, V>) : this(HashMap(from))

    fun putIfAbsent(key: K, value: V): V? { val old = m[key]; if (old == null) m[key] = value; return old }
    fun computeIfAbsent(key: K, f: (K) -> V): V = m[key] ?: f(key).also { m[key] = it }
    fun computeIfPresent(key: K, f: (K, V) -> V?): V? {
        val old = m[key] ?: return null
        val v = f(key, old)
        if (v == null) m.remove(key) else m[key] = v
        return v
    }
    fun compute(key: K, f: (K, V?) -> V?): V? {
        val v = f(key, m[key])
        if (v == null) m.remove(key) else m[key] = v
        return v
    }
    fun merge(key: K, value: V, f: (V, V) -> V?): V? {
        val old = m[key]
        val v = if (old == null) value else f(old, value)
        if (v == null) m.remove(key) else m[key] = v
        return v
    }
    fun getOrDefault(key: K, def: V): V = m[key] ?: def
    fun replace(key: K, value: V): V? = if (m.containsKey(key)) m.put(key, value) else null
    fun replace(key: K, oldValue: V, newValue: V): Boolean = if (m.containsKey(key) && m[key] == oldValue) { m[key] = newValue; true } else false
    fun remove(key: K, value: V): Boolean = if (m[key] == value) { m.remove(key); true } else false
    fun forEach(f: (K, V) -> Unit) { for ((k, v) in m.entries.toList()) f(k, v) }
    fun mappingCount(): Long = m.size.toLong()
    override fun toString() = m.toString()
    override fun equals(other: Any?) = m == other
    override fun hashCode() = m.hashCode()

    companion object {
        fun <K> newKeySet(): MutableSet<K> = LinkedHashSet()
        fun <K> newKeySet(@Suppress("UNUSED_PARAMETER") initialCapacity: Int): MutableSet<K> = LinkedHashSet()
    }
}

class CopyOnWriteArrayList<E>(private val l: ArrayList<E> = ArrayList()) : MutableList<E> by l {
    constructor(from: Collection<E>) : this(ArrayList(from))
    fun addIfAbsent(e: E): Boolean = if (e in l) false else l.add(e)
    override fun toString() = l.toString()
}

class CopyOnWriteArraySet<E>(private val s: LinkedHashSet<E> = LinkedHashSet()) : MutableSet<E> by s

class ConcurrentLinkedQueue<E>(private val l: ArrayDeque<E> = ArrayDeque()) : MutableCollection<E> by l {
    fun offer(e: E): Boolean = l.add(e)
    fun poll(): E? = l.removeFirstOrNull()
    fun peek(): E? = l.firstOrNull()
}

interface BlockingQueue<E> : MutableCollection<E> {
    fun offer(e: E): Boolean
    fun put(e: E)
    fun poll(): E?
    fun poll(t: Long, u: TimeUnit): E?
    fun take(): E
    fun peek(): E?
}

class LinkedBlockingQueue<E>(private val l: ArrayDeque<E> = ArrayDeque()) : BlockingQueue<E>, MutableCollection<E> by l {
    constructor(@Suppress("UNUSED_PARAMETER") capacity: Int) : this(ArrayDeque())
    override fun offer(e: E): Boolean = l.add(e)
    fun offer(e: E, @Suppress("UNUSED_PARAMETER") t: Long, @Suppress("UNUSED_PARAMETER") u: TimeUnit): Boolean = l.add(e)
    override fun put(e: E) { l.add(e) }
    override fun poll(): E? = l.removeFirstOrNull()
    override fun poll(t: Long, u: TimeUnit): E? = l.removeFirstOrNull()
    override fun take(): E = l.removeFirst()
    override fun peek(): E? = l.firstOrNull()
    fun drainTo(c: MutableCollection<in E>): Int { val n = l.size; c.addAll(l); l.clear(); return n }
}

class ArrayBlockingQueue<E>(val capacity: Int, private val l: ArrayDeque<E> = ArrayDeque()) : BlockingQueue<E>, MutableCollection<E> by l {
    override fun offer(e: E): Boolean = if (l.size >= capacity) false else l.add(e)
    fun offer(e: E, @Suppress("UNUSED_PARAMETER") t: Long, @Suppress("UNUSED_PARAMETER") u: TimeUnit): Boolean = offer(e)
    override fun put(e: E) { l.add(e) }
    override fun poll(): E? = l.removeFirstOrNull()
    override fun poll(t: Long, u: TimeUnit): E? = l.removeFirstOrNull()
    override fun take(): E = l.removeFirst()
    override fun peek(): E? = l.firstOrNull()
    fun remainingCapacity() = capacity - l.size
}

class CountDownLatch(count: Int) {
    var count = count.toLong()
        private set
    fun countDown() { if (count > 0) count-- }
    fun await() {}
    fun await(@Suppress("UNUSED_PARAMETER") t: Long, @Suppress("UNUSED_PARAMETER") u: TimeUnit): Boolean = count == 0L
}

class Semaphore(private var permits: Int) {
    fun acquire() { permits-- }
    fun tryAcquire(): Boolean = if (permits > 0) { permits--; true } else false
    fun release() { permits++ }
    fun availablePermits() = permits
}
