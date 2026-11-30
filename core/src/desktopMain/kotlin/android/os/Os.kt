package android.os

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import javax.swing.SwingUtilities

/** Desktop stand-in: the main thread is the window's (Swing) thread, where Compose runs. */
class Looper private constructor() {
    companion object {
        private val main = Looper()
        fun getMainLooper(): Looper = main
        fun myLooper(): Looper? = if (SwingUtilities.isEventDispatchThread()) main else null
    }
}

class Handler(@Suppress("UNUSED_PARAMETER") looper: Looper = Looper.getMainLooper()) {
    private val timers = ConcurrentHashMap<Runnable, MutableList<ScheduledFuture<*>>>()

    fun post(r: Runnable): Boolean { SwingUtilities.invokeLater(r); return true }
    fun post(r: () -> Unit): Boolean = post(Runnable(r))

    fun postDelayed(r: Runnable, ms: Long): Boolean {
        val holder = arrayOfNulls<ScheduledFuture<*>>(1)
        val f: ScheduledFuture<*> = timer.schedule(Runnable {
            holder[0]?.let { timers[r]?.remove(it) }
            SwingUtilities.invokeLater(r)
        }, ms.coerceAtLeast(0), TimeUnit.MILLISECONDS)
        holder[0] = f
        timers.getOrPut(r) { java.util.Collections.synchronizedList(ArrayList<ScheduledFuture<*>>()) }.add(f)
        return true
    }
    fun postDelayed(r: () -> Unit, ms: Long): Boolean = postDelayed(Runnable(r), ms)

    fun removeCallbacks(r: Runnable) { timers.remove(r)?.forEach { it.cancel(false) } }
    fun removeCallbacksAndMessages(token: Any?) { timers.values.forEach { l -> l.forEach { it.cancel(false) } }; timers.clear() }

    private companion object {
        val timer = Executors.newSingleThreadScheduledExecutor { Thread(it, "jw-handler").apply { isDaemon = true } }
    }
}

object SystemClock {
    private val start = System.nanoTime()
    fun elapsedRealtime(): Long = (System.nanoTime() - start) / 1_000_000
    fun uptimeMillis(): Long = elapsedRealtime()
}

object Build {
    object VERSION { const val SDK_INT = 35 }
    object VERSION_CODES { const val TIRAMISU = 33; const val UPSIDE_DOWN_CAKE = 34; const val S = 31; const val O = 26 }
    val MODEL: String = System.getProperty("os.name") ?: "Computer"
    const val MANUFACTURER = ""
}

class Bundle(from: Bundle? = null) {
    private val m: HashMap<String, Any?> = HashMap<String, Any?>().also { if (from != null) it.putAll(from.m) }
    fun putBoolean(k: String, v: Boolean) { m[k] = v }
    fun getBoolean(k: String, d: Boolean = false): Boolean = m[k] as? Boolean ?: d
    fun putString(k: String, v: String?) { m[k] = v }
    fun getString(k: String): String? = m[k] as? String
    fun putLong(k: String, v: Long) { m[k] = v }
    fun getLong(k: String, d: Long = 0L): Long = m[k] as? Long ?: d
    fun putInt(k: String, v: Int) { m[k] = v }
    fun getInt(k: String, d: Int = 0): Int = m[k] as? Int ?: d
    fun containsKey(k: String) = m.containsKey(k)
    companion object { val EMPTY = Bundle() }
}

object Environment {
    fun isExternalStorageManager() = false
    const val MEDIA_MOUNTED = "mounted"
}
