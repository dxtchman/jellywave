package java.util.zip

/** Zip files: not read in the browser yet (imports that come as a .zip ask for the files inside instead). */
class ZipEntry(val name: String) {
    val isDirectory get() = name.endsWith("/")
    var size: Long = -1
    fun getName() = name
}

class ZipInputStream(@Suppress("UNUSED_PARAMETER") input: java.io.InputStream) : java.io.InputStream() {
    val nextEntry: ZipEntry? get() = null
    fun getNextEntry(): ZipEntry? = null
    fun closeEntry() {}
    override fun read(): Int = -1
}

class ZipException(message: String? = null) : java.io.IOException(message)
