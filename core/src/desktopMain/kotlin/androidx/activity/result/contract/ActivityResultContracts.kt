package androidx.activity.result.contract

import android.net.Uri
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import javax.swing.SwingUtilities

/** Desktop stand-in: what a launcher does when launched. */
abstract class ActivityResultContract<I, O> {
    internal abstract fun run(input: I, done: (O) -> Unit)
}

private fun dialog(title: String, mode: Int, multiple: Boolean = false, name: String? = null): List<File> {
    val d = FileDialog(null as Frame?, title, mode).apply {
        isMultipleMode = multiple
        if (name != null) file = name
    }
    d.isVisible = true
    return if (mode == FileDialog.SAVE) listOfNotNull(d.file?.let { File(d.directory, it) }) else d.files.orEmpty().filter { it.isFile }
}

private fun <O> later(done: (O) -> Unit, v: O) = SwingUtilities.invokeLater { done(v) }

object ActivityResultContracts {
    class OpenDocument : ActivityResultContract<Array<String>, Uri?>() {
        override fun run(input: Array<String>, done: (Uri?) -> Unit) =
            later(done, dialog("Choose a file", FileDialog.LOAD).firstOrNull()?.let { Uri.fromFile(it) })
    }

    class OpenMultipleDocuments : ActivityResultContract<Array<String>, List<Uri>>() {
        override fun run(input: Array<String>, done: (List<Uri>) -> Unit) =
            later(done, dialog("Choose files", FileDialog.LOAD, multiple = true).map { Uri.fromFile(it) })
    }

    class CreateDocument(private val mime: String = "*/*") : ActivityResultContract<String, Uri?>() {
        override fun run(input: String, done: (Uri?) -> Unit) =
            later(done, dialog("Save as", FileDialog.SAVE, name = input).firstOrNull()?.let { Uri.fromFile(it) })
    }

    class GetContent : ActivityResultContract<String, Uri?>() {
        override fun run(input: String, done: (Uri?) -> Unit) =
            later(done, dialog("Choose a file", FileDialog.LOAD).firstOrNull()?.let { Uri.fromFile(it) })
    }

    class RequestPermission : ActivityResultContract<String, Boolean>() {
        override fun run(input: String, done: (Boolean) -> Unit) = later(done, true)
    }

    class RequestMultiplePermissions : ActivityResultContract<Array<String>, Map<String, Boolean>>() {
        override fun run(input: Array<String>, done: (Map<String, Boolean>) -> Unit) = later(done, input.associateWith { true })
    }
}
