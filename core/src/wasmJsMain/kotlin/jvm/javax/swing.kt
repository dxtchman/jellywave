package javax.swing

import jvmcompat.Runnable

/** The "event thread" is the page's one thread. */
object SwingUtilities {
    fun invokeLater(r: Runnable) = jvmcompat.runSoon { r.run() }
    fun invokeLater(r: () -> Unit) = jvmcompat.runSoon(r)
    fun invokeAndWait(r: Runnable) = r.run()
    fun isEventDispatchThread() = true
}

/** No folder picker that gives a path in a browser: it's always cancelled. */
class JFileChooser(@Suppress("UNUSED_PARAMETER") start: String? = null) {
    var fileSelectionMode = FILES_ONLY
    var dialogTitle = ""
    var currentDirectory: java.io.File? = null
    var selectedFile: java.io.File? = null
    var isMultiSelectionEnabled = false
    fun showOpenDialog(@Suppress("UNUSED_PARAMETER") parent: Any?): Int = CANCEL_OPTION
    fun showSaveDialog(@Suppress("UNUSED_PARAMETER") parent: Any?): Int = CANCEL_OPTION
    companion object {
        const val FILES_ONLY = 0
        const val DIRECTORIES_ONLY = 1
        const val FILES_AND_DIRECTORIES = 2
        const val APPROVE_OPTION = 0
        const val CANCEL_OPTION = 1
        const val ERROR_OPTION = -1
    }
}
