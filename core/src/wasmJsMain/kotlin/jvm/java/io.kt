package java.io

/*
 * Files in the browser: kept in IndexedDB by index.html, which reads them all in before the app starts so they can
 * be read right away like files on a disk. Text is kept as it is; bytes as base64. Folders are the paths files are
 * in (plus folders made empty with mkdirs).
 */

private fun jsHas(k: String): Boolean = js("!!(globalThis.swFiles && globalThis.swFiles.has(k))")
private fun jsGet(k: String): String? = js("(globalThis.swFiles && globalThis.swFiles.has(k)) ? globalThis.swFiles.get(k) : null")
private fun jsPut(k: String, v: String): Unit = js("{ if (globalThis.swPut) globalThis.swPut(k, v); }")
private fun jsDel(k: String): Unit = js("{ if (globalThis.swDelete) globalThis.swDelete(k); }")
/** Every stored key starting with [prefix], one per line. */
private fun jsKeys(prefix: String): String = js(
    "(function(){ var out = []; if (globalThis.swFiles) globalThis.swFiles.forEach(function(v, k){ if (k.indexOf(prefix) === 0) out.push(k); }); return out.join('\\n'); })()"
)

@OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
internal object Fs {
    private const val TEXT = "f:"
    private const val BYTES = "b:"
    private const val DIR = "d:"
    private const val TIME = "t:"

    fun norm(p: String): String {
        val parts = ArrayList<String>()
        for (s in p.replace('\\', '/').split('/')) when (s) {
            "", "." -> {}
            ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.size - 1)
            else -> parts.add(s)
        }
        return "/" + parts.joinToString("/")
    }

    fun isFile(p: String) = jsHas(TEXT + p) || jsHas(BYTES + p)
    /** The key a text file at [p] (an absolute path) is kept under, for readers that take it straight from storage. */
    fun textKey(p: String) = TEXT + p
    fun isDir(p: String) = p == "/" || jsHas(DIR + p) || jsKeys(TEXT + "$p/").isNotEmpty() || jsKeys(BYTES + "$p/").isNotEmpty()

    fun readText(p: String): String? = jsGet(TEXT + p) ?: jsGet(BYTES + p)?.let { kotlin.io.encoding.Base64.decode(it).decodeToString() }
    fun readBytes(p: String): ByteArray? = jsGet(BYTES + p)?.let { kotlin.io.encoding.Base64.decode(it) } ?: jsGet(TEXT + p)?.encodeToByteArray()

    private fun touch(p: String) = jsPut(TIME + p, jvmcompat.JSystem.currentTimeMillis().toString())

    fun writeText(p: String, s: String) { jsDel(BYTES + p); jsPut(TEXT + p, s); touch(p) }
    fun writeBytes(p: String, b: ByteArray) { jsDel(TEXT + p); jsPut(BYTES + p, kotlin.io.encoding.Base64.encode(b)); touch(p) }

    fun length(p: String): Long = jsGet(TEXT + p)?.encodeToByteArray()?.size?.toLong()
        ?: jsGet(BYTES + p)?.let { (it.length / 4L) * 3 - it.takeLast(2).count { c -> c == '=' } } ?: 0L
    fun lastModified(p: String): Long = jsGet(TIME + p)?.toLongOrNull() ?: 0L
    fun setLastModified(p: String, t: Long) { if (isFile(p)) jsPut(TIME + p, t.toString()) }

    fun delete(p: String): Boolean {
        if (isFile(p)) { jsDel(TEXT + p); jsDel(BYTES + p); jsDel(TIME + p); return true }
        if (jsHas(DIR + p) && children(p).isEmpty()) { jsDel(DIR + p); return true }
        return false
    }

    fun mkdirs(p: String): Boolean {
        if (isDir(p)) return false
        var cur = ""
        for (s in p.trim('/').split('/')) { cur += "/$s"; jsPut(DIR + cur, "") }
        return true
    }

    /** The names directly inside folder [p]. */
    fun children(p: String): List<String> {
        val base = if (p == "/") "/" else "$p/"
        val names = LinkedHashSet<String>()
        for (kind in listOf(TEXT, BYTES, DIR)) {
            val keys = jsKeys(kind + base)
            if (keys.isEmpty()) continue
            for (k in keys.split('\n')) {
                val rest = k.substring(kind.length + base.length)
                if (rest.isNotEmpty()) names.add(rest.substringBefore('/'))
            }
        }
        return names.toList()
    }

    fun rename(from: String, to: String): Boolean {
        if (isFile(from)) {
            jsGet(TEXT + from)?.let { jsPut(TEXT + to, it); jsDel(BYTES + to) }
            jsGet(BYTES + from)?.let { jsPut(BYTES + to, it); jsDel(TEXT + to) }
            jsGet(TIME + from)?.let { jsPut(TIME + to, it) }
            jsDel(TEXT + from); jsDel(BYTES + from); jsDel(TIME + from)
            return true
        }
        if (isDir(from)) {
            for (c in children(from)) rename("$from/$c", "$to/$c")
            jsDel(DIR + from)
            jsPut(DIR + to, "")
            return true
        }
        return false
    }
}

open class IOException(message: String? = null, cause: Throwable? = null) : Exception(message, cause) {
    constructor(cause: Throwable?) : this(cause?.toString(), cause)
}
class FileNotFoundException(message: String? = null) : IOException(message)
class EOFException(message: String? = null) : IOException(message)
class UncheckedIOException(message: String?, cause: IOException?) : RuntimeException(message, cause)
class InterruptedIOException(message: String? = null) : IOException(message)

interface Closeable : AutoCloseable {
    override fun close()
}

interface Flushable {
    fun flush()
}

fun interface FileFilter { fun accept(f: File): Boolean }
fun interface FilenameFilter { fun accept(dir: File, name: String): Boolean }

class File(path: String) : Comparable<File> {
    constructor(parent: File?, child: String) : this(if (parent == null) child else parent.path.trimEnd('/') + "/" + child)
    constructor(parent: String?, child: String) : this(if (parent == null) child else parent.trimEnd('/') + "/" + child)
    constructor(uri: java.net.URI) : this(uri.path ?: "/")

    val path: String = path.replace('\\', '/').let { if (it.length > 1) it.trimEnd('/') else it }
    private val abs: String get() = Fs.norm(if (path.startsWith("/")) path else "/$path")

    val name: String get() = path.substringAfterLast('/')
    val parent: String? get() = path.substringBeforeLast('/', "").ifEmpty { if (path.startsWith("/") && path != "/") "/" else null }
    val parentFile: File? get() = parent?.let { File(it) }
    val absolutePath: String get() = abs
    val absoluteFile: File get() = File(abs)
    val canonicalPath: String get() = abs
    val canonicalFile: File get() = File(abs)
    val isFile: Boolean get() = Fs.isFile(abs)
    val isDirectory: Boolean get() = !Fs.isFile(abs) && Fs.isDir(abs)
    val isHidden: Boolean get() = name.startsWith(".")
    val isAbsolute: Boolean get() = path.startsWith("/")
    val nameWithoutExtension: String get() = name.substringBeforeLast('.')
    val extension: String get() = name.substringAfterLast('.', "")
    val freeSpace: Long get() = 2L * 1024 * 1024 * 1024
    val usableSpace: Long get() = freeSpace
    val totalSpace: Long get() = 8L * 1024 * 1024 * 1024

    fun getName() = name
    fun getPath() = path
    fun getParent() = parent
    fun getParentFile() = parentFile
    fun getAbsolutePath() = absolutePath

    fun exists(): Boolean = Fs.isFile(abs) || Fs.isDir(abs)
    fun canRead() = exists()
    fun canWrite() = true
    fun length(): Long = Fs.length(abs)
    fun lastModified(): Long = Fs.lastModified(abs)
    fun setLastModified(t: Long): Boolean { Fs.setLastModified(abs, t); return true }
    fun delete(): Boolean = Fs.delete(abs)
    fun deleteOnExit() {}
    fun deleteRecursively(): Boolean {
        if (isDirectory) listFiles()?.forEach { it.deleteRecursively() }
        Fs.delete(abs)
        return true
    }
    fun mkdirs(): Boolean = Fs.mkdirs(abs)
    fun mkdir(): Boolean = Fs.mkdirs(abs)
    fun createNewFile(): Boolean { if (exists()) return false; Fs.writeText(abs, ""); return true }
    fun renameTo(dest: File): Boolean = Fs.rename(abs, dest.abs)
    fun list(): Array<String>? = if (isDirectory) Fs.children(abs).toTypedArray() else null
    fun listFiles(): Array<File>? = if (isDirectory) Fs.children(abs).map { File(this, it) }.toTypedArray() else null
    fun listFiles(filter: FileFilter): Array<File>? = listFiles()?.filter { filter.accept(it) }?.toTypedArray()
    fun listFiles(filter: FilenameFilter): Array<File>? = listFiles()?.filter { filter.accept(this, it.name) }?.toTypedArray()
    fun toURI(): java.net.URI = java.net.URI("file://$abs")
    fun resolve(child: String): File = if (child.startsWith("/")) File(child) else File(this, child)
    fun resolve(child: File): File = resolve(child.path)
    fun relativeTo(base: File): File = File(abs.removePrefix(base.abs).trimStart('/'))
    fun startsWith(other: File) = abs == other.abs || abs.startsWith(other.abs.trimEnd('/') + "/")

    // kotlin.io's extensions on File, as members (they resolve without an import).
    fun readText(@Suppress("UNUSED_PARAMETER") charset: jvmcompat.Charset? = null): String = Fs.readText(abs) ?: throw FileNotFoundException("$path (No such file or directory)")
    fun writeText(text: String, @Suppress("UNUSED_PARAMETER") charset: jvmcompat.Charset? = null) { Fs.writeText(abs, text) }
    fun appendText(text: String, @Suppress("UNUSED_PARAMETER") charset: jvmcompat.Charset? = null) { Fs.writeText(abs, (Fs.readText(abs) ?: "") + text) }
    fun readBytes(): ByteArray = Fs.readBytes(abs) ?: throw FileNotFoundException("$path (No such file or directory)")
    fun writeBytes(b: ByteArray) { Fs.writeBytes(abs, b) }
    fun appendBytes(b: ByteArray) { Fs.writeBytes(abs, (Fs.readBytes(abs) ?: ByteArray(0)) + b) }
    fun readLines(@Suppress("UNUSED_PARAMETER") charset: jvmcompat.Charset? = null): List<String> = readText().lines().let { if (it.lastOrNull() == "") it.dropLast(1) else it }
    fun forEachLine(@Suppress("UNUSED_PARAMETER") charset: jvmcompat.Charset? = null, action: (String) -> Unit) = readLines().forEach(action)
    fun <T> useLines(@Suppress("UNUSED_PARAMETER") charset: jvmcompat.Charset? = null, block: (Sequence<String>) -> T): T = block(readLines().asSequence())
    fun inputStream(): InputStream = ByteArrayInputStream(readBytes())
    fun outputStream(): OutputStream = FileOutputStream(this)
    fun bufferedReader(@Suppress("UNUSED_PARAMETER") charset: jvmcompat.Charset? = null): BufferedReader = BufferedReader(StringReader(readText()))
    fun bufferedWriter(@Suppress("UNUSED_PARAMETER") charset: jvmcompat.Charset? = null): BufferedWriter = BufferedWriter(FileWriter(this))
    fun reader(): Reader = StringReader(readText())
    fun writer(): Writer = FileWriter(this)
    fun copyTo(target: File, overwrite: Boolean = false, @Suppress("UNUSED_PARAMETER") bufferSize: Int = 8192): File {
        if (target.exists() && !overwrite) throw IOException("The destination file already exists")
        target.writeBytes(readBytes())
        return target
    }
    fun walk(): FileTreeWalk = FileTreeWalk(this)
    fun walkTopDown(): FileTreeWalk = FileTreeWalk(this)
    fun walkBottomUp(): Sequence<File> = FileTreeWalk(this).toList().asReversed().asSequence()
    fun toPath(): File = this

    override fun compareTo(other: File) = abs.compareTo(other.abs)
    override fun equals(other: Any?) = other is File && other.abs == abs
    override fun hashCode() = abs.hashCode()
    override fun toString() = path

    companion object {
        const val separator = "/"
        const val separatorChar = '/'
        const val pathSeparator = ":"
        fun createTempFile(prefix: String, suffix: String?): File = File("/tmp/$prefix${jvmcompat.JSystem.nanoTime()}${suffix ?: ".tmp"}")
        fun createTempFile(prefix: String, suffix: String?, dir: File?): File = File(dir ?: File("/tmp"), "$prefix${jvmcompat.JSystem.nanoTime()}${suffix ?: ".tmp"}")
    }
}

abstract class InputStream : Closeable {
    abstract fun read(): Int
    open fun read(b: ByteArray): Int = read(b, 0, b.size)
    open fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        var n = 0
        while (n < len) {
            val c = read()
            if (c < 0) break
            b[off + n] = c.toByte()
            n++
        }
        return if (n == 0) -1 else n
    }
    open fun available(): Int = 0
    open fun skip(n: Long): Long { var k = 0L; while (k < n && read() >= 0) k++; return k }
    override fun close() {}
    open fun mark(limit: Int) {}
    open fun reset() { throw IOException("mark/reset not supported") }
    open fun markSupported() = false

    // kotlin.io's extensions on InputStream, as members.
    open fun readBytes(): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) { val n = read(buf); if (n < 0) break; out.write(buf, 0, n) }
        return out.toByteArray()
    }
    fun readAllBytes(): ByteArray = readBytes()
    fun readNBytes(n: Int): ByteArray { val b = ByteArray(n); val got = read(b, 0, n).coerceAtLeast(0); return b.copyOf(got) }
    fun copyTo(out: OutputStream, bufferSize: Int = 8192): Long {
        var total = 0L
        val buf = ByteArray(bufferSize)
        while (true) { val n = read(buf); if (n < 0) break; out.write(buf, 0, n); total += n }
        return total
    }
    fun transferTo(out: OutputStream): Long = copyTo(out)
    fun bufferedReader(@Suppress("UNUSED_PARAMETER") charset: jvmcompat.Charset? = null): BufferedReader = BufferedReader(StringReader(readBytes().decodeToString()))
    fun reader(@Suppress("UNUSED_PARAMETER") charset: jvmcompat.Charset? = null): Reader = StringReader(readBytes().decodeToString())
    fun buffered(): InputStream = this
}

open class ByteArrayInputStream(private val buf: ByteArray, offset: Int = 0, length: Int = buf.size - offset) : InputStream() {
    private var pos = offset
    private val end = (offset + length).coerceAtMost(buf.size)
    private var markPos = offset
    override fun read(): Int = if (pos < end) buf[pos++].toInt() and 0xFF else -1
    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        if (pos >= end) return -1
        val n = minOf(len, end - pos)
        buf.copyInto(b, off, pos, pos + n)
        pos += n
        return n
    }
    override fun available() = end - pos
    override fun skip(n: Long): Long { val k = minOf(n, (end - pos).toLong()); pos += k.toInt(); return k }
    override fun readBytes(): ByteArray { val r = buf.copyOfRange(pos, end); pos = end; return r }
    override fun mark(limit: Int) { markPos = pos }
    override fun reset() { pos = markPos }
    override fun markSupported() = true
}

class FileInputStream(file: File) : ByteArrayInputStream(file.readBytes()) {
    constructor(path: String) : this(File(path))
}

open class FilterInputStream(protected val input: InputStream) : InputStream() {
    override fun read() = input.read()
    override fun read(b: ByteArray, off: Int, len: Int) = input.read(b, off, len)
    override fun available() = input.available()
    override fun close() = input.close()
}

class BufferedInputStream(input: InputStream, @Suppress("UNUSED_PARAMETER") size: Int = 8192) : FilterInputStream(input)

class DataInputStream(input: InputStream) : FilterInputStream(input) {
    fun readFully(b: ByteArray) { var n = 0; while (n < b.size) { val k = read(b, n, b.size - n); if (k < 0) throw EOFException(); n += k } }
    fun readInt(): Int { val b = ByteArray(4); readFully(b); return (b[0].toInt() and 0xFF shl 24) or (b[1].toInt() and 0xFF shl 16) or (b[2].toInt() and 0xFF shl 8) or (b[3].toInt() and 0xFF) }
    fun readShort(): Short { val b = ByteArray(2); readFully(b); return ((b[0].toInt() and 0xFF shl 8) or (b[1].toInt() and 0xFF)).toShort() }
}

abstract class OutputStream : Closeable, Flushable {
    abstract fun write(b: Int)
    open fun write(b: ByteArray) = write(b, 0, b.size)
    open fun write(b: ByteArray, off: Int, len: Int) { for (i in off until off + len) write(b[i].toInt()) }
    override fun flush() {}
    override fun close() {}
    fun buffered(): OutputStream = this
    fun bufferedWriter(@Suppress("UNUSED_PARAMETER") charset: jvmcompat.Charset? = null): BufferedWriter = BufferedWriter(OutputStreamWriter(this))
    fun writer(@Suppress("UNUSED_PARAMETER") charset: jvmcompat.Charset? = null): Writer = OutputStreamWriter(this)
}

open class ByteArrayOutputStream(size: Int = 32) : OutputStream() {
    private var buf = ByteArray(size.coerceAtLeast(1))
    private var count = 0
    private fun grow(n: Int) { if (count + n > buf.size) buf = buf.copyOf(maxOf(buf.size * 2, count + n)) }
    override fun write(b: Int) { grow(1); buf[count++] = b.toByte() }
    override fun write(b: ByteArray, off: Int, len: Int) { grow(len); b.copyInto(buf, count, off, off + len); count += len }
    fun toByteArray(): ByteArray = buf.copyOf(count)
    fun size() = count
    fun reset() { count = 0 }
    fun writeTo(out: OutputStream) = out.write(buf, 0, count)
    override fun toString() = buf.decodeToString(0, count)
    fun toString(@Suppress("UNUSED_PARAMETER") charset: String) = toString()
}

/** Written to the file when flushed or closed. */
class FileOutputStream(private val file: File, private val append: Boolean = false) : ByteArrayOutputStream() {
    constructor(path: String) : this(File(path))
    constructor(path: String, append: Boolean) : this(File(path), append)
    private var start: ByteArray? = if (append && file.exists()) file.readBytes() else null
    override fun flush() {
        val body = toByteArray()
        file.writeBytes(start?.let { it + body } ?: body)
    }
    override fun close() = flush()
}

open class FilterOutputStream(protected val out: OutputStream) : OutputStream() {
    override fun write(b: Int) = out.write(b)
    override fun write(b: ByteArray, off: Int, len: Int) = out.write(b, off, len)
    override fun flush() = out.flush()
    override fun close() = out.close()
}

class BufferedOutputStream(out: OutputStream, @Suppress("UNUSED_PARAMETER") size: Int = 8192) : FilterOutputStream(out)

class DataOutputStream(out: OutputStream) : FilterOutputStream(out) {
    fun writeInt(v: Int) { write(v ushr 24); write(v ushr 16); write(v ushr 8); write(v) }
    fun writeShort(v: Int) { write(v ushr 8); write(v) }
}

// ------------------------------------------------------------------ readers and writers

abstract class Reader : Closeable {
    abstract fun read(): Int
    open fun mark(readAheadLimit: Int) {}
    open fun reset() { throw IOException("mark/reset not supported") }
    open fun markSupported() = false
    open fun read(cbuf: CharArray, off: Int, len: Int): Int {
        var n = 0
        while (n < len) { val c = read(); if (c < 0) break; cbuf[off + n] = c.toChar(); n++ }
        return if (n == 0 && len > 0) -1 else n
    }
    fun read(cbuf: CharArray) = read(cbuf, 0, cbuf.size)
    override fun close() {}
    open fun readText(): String { val sb = StringBuilder(); while (true) { val c = read(); if (c < 0) break; sb.append(c.toChar()) }; return sb.toString() }
    fun readLines(): List<String> = readText().lines().let { if (it.lastOrNull() == "") it.dropLast(1) else it }
    fun buffered(): BufferedReader = BufferedReader(this)
    fun <T> useLines(block: (Sequence<String>) -> T): T = block(readLines().asSequence())
    fun forEachLine(action: (String) -> Unit) = readLines().forEach(action)
}

class StringReader(private val s: String) : Reader() {
    private var pos = 0
    private var markAt = 0
    override fun mark(readAheadLimit: Int) { markAt = pos }
    override fun reset() { pos = markAt }
    override fun markSupported() = true
    override fun read(): Int = if (pos < s.length) s[pos++].code else -1
    override fun readText(): String { val r = s.substring(pos); pos = s.length; return r }
}

class InputStreamReader(input: InputStream, @Suppress("UNUSED_PARAMETER") charset: Any? = null) : Reader() {
    private val r = StringReader(input.readBytes().decodeToString())
    override fun read() = r.read()
    override fun readText() = r.readText()
}

class FileReader(file: File) : Reader() {
    constructor(path: String) : this(File(path))
    private val r = StringReader(file.readText())
    override fun read() = r.read()
    override fun readText() = r.readText()
}

open class BufferedReader(private val r: Reader, @Suppress("UNUSED_PARAMETER") size: Int = 8192) : Reader() {
    private var peeked = -2
    override fun mark(readAheadLimit: Int) { peeked = -2; r.mark(readAheadLimit) }
    override fun reset() { peeked = -2; r.reset() }
    override fun markSupported() = r.markSupported()
    override fun readText(): String = (if (peeked >= 0) peeked.toChar().toString() else "").also { peeked = -2 } + r.readText()
    override fun read(): Int { if (peeked != -2) { val p = peeked; peeked = -2; return p }; return r.read() }
    fun readLine(): String? {
        val sb = StringBuilder()
        var c = read()
        if (c < 0) return null
        while (c >= 0 && c != '\n'.code) {
            if (c == '\r'.code) { val n = read(); if (n != '\n'.code) peeked = n; break }
            sb.append(c.toChar())
            c = read()
        }
        return sb.toString()
    }
    fun lineSequence(): Sequence<String> = generateSequence { readLine() }
    fun lines(): Sequence<String> = lineSequence()
    fun ready() = true
    override fun close() = r.close()
}

abstract class Writer : Closeable, Flushable {
    abstract fun write(s: String)
    open fun write(c: Int) = write(c.toChar().toString())
    open fun write(cbuf: CharArray, off: Int, len: Int) = write(cbuf.concatToString(off, off + len))
    fun append(s: CharSequence?): Writer { write(s.toString()); return this }
    fun append(c: Char): Writer { write(c.toString()); return this }
    override fun flush() {}
    override fun close() { flush() }
    fun buffered(): BufferedWriter = BufferedWriter(this)
}

class StringWriter : Writer() {
    private val sb = StringBuilder()
    override fun write(s: String) { sb.append(s) }
    fun getBuffer() = sb
    override fun toString() = sb.toString()
}

class OutputStreamWriter(private val out: OutputStream, @Suppress("UNUSED_PARAMETER") charset: Any? = null) : Writer() {
    override fun write(s: String) = out.write(s.encodeToByteArray())
    override fun flush() = out.flush()
    override fun close() = out.close()
}

class FileWriter(private val file: File, private val append: Boolean = false) : Writer() {
    constructor(path: String) : this(File(path))
    constructor(path: String, append: Boolean) : this(File(path), append)
    private val sb = StringBuilder(if (append && file.exists()) file.readText() else "")
    override fun write(s: String) { sb.append(s) }
    override fun flush() = file.writeText(sb.toString())
    override fun close() = flush()
}

open class BufferedWriter(private val w: Writer, @Suppress("UNUSED_PARAMETER") size: Int = 8192) : Writer() {
    override fun write(s: String) = w.write(s)
    fun newLine() = w.write("\n")
    override fun flush() = w.flush()
    override fun close() = w.close()
}

class PrintWriter(private val w: Writer) : Writer() {
    constructor(out: OutputStream) : this(OutputStreamWriter(out))
    constructor(file: File) : this(FileWriter(file))
    override fun write(s: String) = w.write(s)
    fun print(x: Any?) = w.write(x.toString())
    fun println(x: Any?) = w.write(x.toString() + "\n")
    fun println() = w.write("\n")
    fun printf(format: String, vararg args: Any?): PrintWriter { w.write(jvmcompat.javaFormat(format, args)); return this }
    override fun flush() = w.flush()
    override fun close() = w.close()
}

class RandomAccessFile(private val file: File, @Suppress("UNUSED_PARAMETER") mode: String) : Closeable {
    private var data = if (file.exists()) file.readBytes() else ByteArray(0)
    private var pos = 0L
    fun length() = data.size.toLong()
    fun seek(p: Long) { pos = p }
    fun getFilePointer() = pos
    fun read(b: ByteArray): Int = read(b, 0, b.size)
    fun read(b: ByteArray, off: Int, len: Int): Int {
        if (pos >= data.size) return -1
        val n = minOf(len.toLong(), data.size - pos).toInt()
        data.copyInto(b, off, pos.toInt(), pos.toInt() + n)
        pos += n
        return n
    }
    fun readFully(b: ByteArray) { read(b) }
    fun write(b: ByteArray) {
        val end = (pos + b.size).toInt()
        if (end > data.size) data = data.copyOf(end)
        b.copyInto(data, pos.toInt())
        pos += b.size
    }
    fun setLength(n: Long) { data = data.copyOf(n.toInt()) }
    override fun close() { file.writeBytes(data) }
}

/** kotlin.io's FileTreeWalk: the files under a folder, top down. */
class FileTreeWalk internal constructor(private val start: File, private val enter: (File) -> Boolean = { true }, private val depth: Int = Int.MAX_VALUE) : Sequence<File> {
    fun onEnter(f: (File) -> Boolean) = FileTreeWalk(start, f, depth)
    fun onLeave(@Suppress("UNUSED_PARAMETER") f: (File) -> Unit) = this
    fun onFail(@Suppress("UNUSED_PARAMETER") f: (File, IOException) -> Unit) = this
    fun maxDepth(d: Int) = FileTreeWalk(start, enter, d)
    override fun iterator(): Iterator<File> = sequence {
        suspend fun SequenceScope<File>.go(f: File, level: Int) {
            yield(f)
            if (f.isDirectory && level < depth && enter(f)) f.listFiles()?.forEach { go(it, level + 1) }
        }
        go(start, 0)
    }.iterator()
}
