package java.util.prefs

/** Java's per-user settings store: the browser has none (the PC app only reads it to carry over old settings). */
class Preferences private constructor() {
    fun node(@Suppress("UNUSED_PARAMETER") path: String) = this
    fun get(@Suppress("UNUSED_PARAMETER") key: String, def: String?): String? = def
    fun put(@Suppress("UNUSED_PARAMETER") key: String, @Suppress("UNUSED_PARAMETER") value: String) {}
    fun remove(@Suppress("UNUSED_PARAMETER") key: String) {}
    fun getInt(@Suppress("UNUSED_PARAMETER") key: String, def: Int) = def
    fun getBoolean(@Suppress("UNUSED_PARAMETER") key: String, def: Boolean) = def
    fun keys(): Array<String> = emptyArray()
    fun flush() {}
    companion object {
        private val root = Preferences()
        fun userRoot() = root
        fun systemRoot() = root
    }
}
