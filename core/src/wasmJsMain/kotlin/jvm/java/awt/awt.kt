package java.awt

import java.awt.datatransfer.Clipboard

class Toolkit private constructor() {
    val systemClipboard = Clipboard()
    fun getSystemClipboard() = systemClipboard
    val screenSize: Dimension get() = Dimension(1920, 1080)
    fun beep() {}
    companion object {
        private val t = Toolkit()
        fun getDefaultToolkit() = t
    }
}

class Dimension(val width: Int, val height: Int)

open class Frame(@Suppress("UNUSED_PARAMETER") title: String = "") {
    var isVisible = false
    fun dispose() {}
}

/** No file dialog with paths in a browser: it comes back with nothing picked. */
class FileDialog(@Suppress("UNUSED_PARAMETER") parent: Frame?, var title: String = "", var mode: Int = LOAD) {
    var file: String? = null
    var directory: String? = null
    var isMultipleMode = false
    val files: Array<java.io.File> get() = emptyArray()
    var isVisible: Boolean = false
        set(v) { field = false }
    fun setFilenameFilter(@Suppress("UNUSED_PARAMETER") f: java.io.FilenameFilter?) {}
    fun dispose() {}
    companion object { const val LOAD = 0; const val SAVE = 1 }
}

object Desktop {
    fun isDesktopSupported() = false
}
