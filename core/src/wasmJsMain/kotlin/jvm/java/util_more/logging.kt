package java.util.logging

class Level private constructor(val name: String) {
    companion object {
        val OFF = Level("OFF"); val SEVERE = Level("SEVERE"); val WARNING = Level("WARNING"); val INFO = Level("INFO")
        val FINE = Level("FINE"); val ALL = Level("ALL")
    }
}

class Logger private constructor(val name: String) {
    var level: Level? = null
    fun info(msg: String) {}
    fun warning(msg: String) {}
    fun severe(msg: String) {}
    fun fine(msg: String) {}
    fun log(level: Level, msg: String) {}
    fun log(level: Level, msg: String, t: Throwable?) {}
    companion object {
        fun getLogger(name: String) = Logger(name)
        fun getGlobal() = Logger("global")
    }
}
