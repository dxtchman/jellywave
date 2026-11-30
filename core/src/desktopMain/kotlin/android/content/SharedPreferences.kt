package android.content

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Desktop stand-in for Android's settings store. */
interface SharedPreferences {
    val all: Map<String, *>
    fun getString(key: String?, defValue: String?): String?
    fun getStringSet(key: String?, defValues: Set<String>?): Set<String>?
    fun getInt(key: String?, defValue: Int): Int
    fun getLong(key: String?, defValue: Long): Long
    fun getFloat(key: String?, defValue: Float): Float
    fun getBoolean(key: String?, defValue: Boolean): Boolean
    fun contains(key: String?): Boolean
    fun edit(): Editor
    fun registerOnSharedPreferenceChangeListener(listener: OnSharedPreferenceChangeListener?) {}
    fun unregisterOnSharedPreferenceChangeListener(listener: OnSharedPreferenceChangeListener?) {}

    interface Editor {
        fun putString(key: String?, value: String?): Editor
        fun putStringSet(key: String?, values: Set<String>?): Editor
        fun putInt(key: String?, value: Int): Editor
        fun putLong(key: String?, value: Long): Editor
        fun putFloat(key: String?, value: Float): Editor
        fun putBoolean(key: String?, value: Boolean): Editor
        fun remove(key: String?): Editor
        fun clear(): Editor
        fun commit(): Boolean
        fun apply()
    }

    fun interface OnSharedPreferenceChangeListener {
        fun onSharedPreferenceChanged(prefs: SharedPreferences?, key: String?)
    }
}

/**
 * Settings kept in one JSON file (written a moment after a change, atomically, so a crash never leaves it half
 * written). Values keep their type: {"key": ["i", 5]}.
 */
class FilePrefs(private val file: File) : SharedPreferences {
    private val map = HashMap<String, Any?>()
    private val saver = Executors.newSingleThreadScheduledExecutor { Thread(it, "jw-prefs").apply { isDaemon = true } }
    @Volatile private var pending = false

    init {
        runCatching {
            val o = JSONObject(file.readText())
            for (k in o.keys()) {
                val a = o.getJSONArray(k)
                map[k] = when (a.getString(0)) {
                    "s" -> a.getString(1)
                    "i" -> a.getInt(1)
                    "l" -> a.getLong(1)
                    "f" -> a.getDouble(1).toFloat()
                    "b" -> a.getBoolean(1)
                    "S" -> a.getJSONArray(1).let { arr -> (0 until arr.length()).map { arr.getString(it) }.toSet() }
                    else -> null
                }
            }
        }
        Runtime.getRuntime().addShutdownHook(Thread { if (pending) save() })
    }

    @Synchronized private fun snapshot(): JSONObject {
        val o = JSONObject()
        for ((k, v) in map) {
            val a = JSONArray()
            when (v) {
                is String -> a.put("s").put(v)
                is Int -> a.put("i").put(v)
                is Long -> a.put("l").put(v)
                is Float -> a.put("f").put(v.toDouble())
                is Boolean -> a.put("b").put(v)
                is Set<*> -> a.put("S").put(JSONArray(v.map { it.toString() }))
                else -> continue
            }
            o.put(k, a)
        }
        return o
    }

    private fun save() {
        pending = false
        runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.path + ".tmp")
            tmp.writeText(snapshot().toString())
            if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
        }
    }

    private fun schedule() {
        if (pending) return
        pending = true
        saver.schedule({ save() }, 400, TimeUnit.MILLISECONDS)
    }

    override val all: Map<String, *> get() = synchronized(this) { HashMap(map) }
    @Synchronized override fun getString(key: String?, defValue: String?) = map[key] as? String ?: defValue
    @Suppress("UNCHECKED_CAST")
    @Synchronized override fun getStringSet(key: String?, defValues: Set<String>?) = map[key] as? Set<String> ?: defValues
    @Synchronized override fun getInt(key: String?, defValue: Int) = (map[key] as? Number)?.toInt() ?: defValue
    @Synchronized override fun getLong(key: String?, defValue: Long) = (map[key] as? Number)?.toLong() ?: defValue
    @Synchronized override fun getFloat(key: String?, defValue: Float) = (map[key] as? Number)?.toFloat() ?: defValue
    @Synchronized override fun getBoolean(key: String?, defValue: Boolean) = map[key] as? Boolean ?: defValue
    @Synchronized override fun contains(key: String?) = map.containsKey(key)

    override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
        private val changes = LinkedHashMap<String, Any?>()
        private var clear = false
        private val removed = Any()
        override fun putString(key: String?, value: String?) = apply { changes[key!!] = value }
        override fun putStringSet(key: String?, values: Set<String>?) = apply { changes[key!!] = values?.toSet() }
        override fun putInt(key: String?, value: Int) = apply { changes[key!!] = value }
        override fun putLong(key: String?, value: Long) = apply { changes[key!!] = value }
        override fun putFloat(key: String?, value: Float) = apply { changes[key!!] = value }
        override fun putBoolean(key: String?, value: Boolean) = apply { changes[key!!] = value }
        override fun remove(key: String?) = apply { changes[key!!] = removed }
        override fun clear() = apply { clear = true }
        private fun write() {
            synchronized(this@FilePrefs) {
                if (clear) map.clear()
                for ((k, v) in changes) if (v === removed || v == null) map.remove(k) else map[k] = v
            }
        }
        override fun commit(): Boolean { write(); save(); return true }
        override fun apply() { write(); schedule() }
    }
}
