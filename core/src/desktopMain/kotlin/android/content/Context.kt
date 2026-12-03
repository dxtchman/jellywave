package android.content

import android.database.Cursor
import android.net.Uri
import java.io.File
import java.io.InputStream
import java.io.OutputStream

/** Desktop stand-in: where the app keeps its files and settings. */
open class Context(val filesDir: File, val cacheDir: File) {
    open val applicationContext: Context get() = this
    open val packageName: String get() = "com.andy.sonica"
    val contentResolver = ContentResolver()
    private val prefs = HashMap<String, SharedPreferences>()

    @Synchronized
    fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
        prefs.getOrPut(name) {
            val f = File(filesDir, "$name.prefs.json")
            // The settings were jellywave.prefs.json until the app became Sonica: renamed once, so they carry over.
            if (name == "sonica" && !f.exists()) File(filesDir, "jellywave.prefs.json").takeIf { it.exists() }?.renameTo(f)
            FilePrefs(f)
        }

    open fun getSystemService(name: String): Any? = when (name) {
        CONNECTIVITY_SERVICE -> android.net.ConnectivityManager()
        else -> null
    }

    /** Opens links in the browser (the desktop's own way). */
    open fun startActivity(intent: Intent) { opener?.invoke(intent) }

    companion object {
        const val MODE_PRIVATE = 0
        const val CONNECTIVITY_SERVICE = "connectivity"
        const val AUDIO_SERVICE = "audio"
        /** Set by the app: how to open a link or share something on this computer. */
        var opener: ((Intent) -> Unit)? = null
    }
}

/** Files picked on the desktop come as file: Uris. */
class ContentResolver {
    private fun file(uri: Uri): File = File(uri.path ?: uri.toString().removePrefix("file://"))
    fun openInputStream(uri: Uri): InputStream? = runCatching { file(uri).inputStream() }.getOrNull()
    fun openOutputStream(uri: Uri): OutputStream? = runCatching { file(uri).also { it.parentFile?.mkdirs() }.outputStream() }.getOrNull()
    fun openOutputStream(uri: Uri, mode: String): OutputStream? = openOutputStream(uri)
    fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, sort: String?): Cursor? =
        Cursor.single(file(uri).name)
    fun takePersistableUriPermission(uri: Uri, flags: Int) {}
}

class Intent(var action: String? = null, var data: Uri? = null) {
    val extras = HashMap<String, Any?>()
    var type: String? = null
    fun addFlags(f: Int) = this
    fun setFlags(f: Int) = this
    fun putExtra(k: String, v: Any?) = apply { extras[k] = v }
    fun setType(t: String) = apply { type = t }
    fun setData(u: Uri) = apply { data = u }
    fun getStringExtra(k: String): String? = extras[k] as? String
    fun removeExtra(k: String) { extras.remove(k) }

    companion object {
        const val ACTION_VIEW = "android.intent.action.VIEW"
        const val ACTION_SEND = "android.intent.action.SEND"
        const val EXTRA_TEXT = "android.intent.extra.TEXT"
        const val EXTRA_STREAM = "android.intent.extra.STREAM"
        const val EXTRA_SUBJECT = "android.intent.extra.SUBJECT"
        const val FLAG_ACTIVITY_NEW_TASK = 0x10000000
        const val FLAG_GRANT_READ_URI_PERMISSION = 1
        fun createChooser(i: Intent, title: CharSequence?): Intent = i
    }
}
