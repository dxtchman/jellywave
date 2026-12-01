package java.net

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** Form encoding (spaces as +), like Java's. */
object URLEncoder {
    private const val keep = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789.-*_"
    fun encode(s: String, @Suppress("UNUSED_PARAMETER") enc: String): String = encode(s)
    fun encode(s: String, @Suppress("UNUSED_PARAMETER") cs: jvmcompat.Charset): String = encode(s)
    fun encode(s: String): String {
        val out = StringBuilder()
        for (b in s.encodeToByteArray()) {
            val c = (b.toInt() and 0xFF).toChar()
            when {
                c in keep -> out.append(c)
                c == ' ' -> out.append('+')
                else -> out.append('%').append(((b.toInt() and 0xFF) or 0x100).toString(16).substring(1).uppercase())
            }
        }
        return out.toString()
    }
}

object URLDecoder {
    fun decode(s: String, @Suppress("UNUSED_PARAMETER") enc: String): String = decode(s)
    fun decode(s: String, @Suppress("UNUSED_PARAMETER") cs: jvmcompat.Charset): String = decode(s)
    fun decode(s: String): String {
        val bytes = ArrayList<Byte>()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            when {
                c == '+' -> { bytes.add(' '.code.toByte()); i++ }
                c == '%' && i + 2 < s.length -> {
                    val h = s.substring(i + 1, i + 3).toIntOrNull(16) ?: throw IllegalArgumentException("URLDecoder: bad escape")
                    bytes.add(h.toByte()); i += 3
                }
                else -> { c.toString().encodeToByteArray().forEach { bytes.add(it) }; i++ }
            }
        }
        return bytes.toByteArray().decodeToString()
    }
}

class URISyntaxException(input: String, reason: String) : Exception("$reason: $input")

/** Web and file addresses, split into their parts. */
class URI(private val s: String) {
    private val m = Regex("""^(?:([a-zA-Z][a-zA-Z0-9+.-]*):)?(?://([^/?#]*))?([^?#]*)(?:\?([^#]*))?(?:#(.*))?$""").find(s)
        ?: throw URISyntaxException(s, "Malformed URI")
    val scheme: String? = m.groupValues[1].ifEmpty { null }
    val rawAuthority: String? = m.groupValues[2].ifEmpty { null }
    val rawPath: String? = m.groupValues[3]
    val rawQuery: String? = m.groupValues[4].ifEmpty { null }
    val rawFragment: String? = m.groupValues[5].ifEmpty { null }
    val host: String? = rawAuthority?.substringAfter('@')?.let { if (it.startsWith("[")) it.substringBefore(']') + "]" else it.substringBefore(':') }?.ifEmpty { null }
    val port: Int = rawAuthority?.substringAfter('@')?.substringAfterLast(':', "")?.toIntOrNull() ?: -1
    val path: String? get() = rawPath?.let { pct(it) }
    val query: String? get() = rawQuery?.let { pct(it) }
    val fragment: String? get() = rawFragment?.let { pct(it) }
    val authority: String? get() = rawAuthority
    val userInfo: String? get() = rawAuthority?.substringBefore('@', "")?.ifEmpty { null }
    fun getScheme() = scheme
    fun getHost() = host
    fun getPort() = port
    fun getPath() = path
    fun getRawQuery() = rawQuery
    fun getQuery() = query
    fun getFragment() = fragment
    fun isAbsolute() = scheme != null
    fun resolve(other: String): URI = URI(resolveUrl(s, other))
    fun toURL() = URL(s)
    fun toASCIIString() = s
    override fun toString() = s
    override fun equals(other: Any?) = other is URI && other.s == s
    override fun hashCode() = s.hashCode()
    companion object {
        fun create(s: String) = URI(s)
        private fun pct(x: String): String = runCatching { URLDecoder.decode(x.replace("+", "%2B")) }.getOrDefault(x)
    }
}

private fun jsResolve(base: String, rel: String): String = js("new URL(rel, base).href")
internal fun resolveUrl(base: String, rel: String): String = runCatching { jsResolve(base, rel) }.getOrDefault(rel)

class URL(private val s: String) {
    constructor(base: URL, rel: String) : this(resolveUrl(base.toString(), rel))
    private val u = URI(s)
    val protocol: String get() = u.scheme ?: ""
    val host: String get() = u.host ?: ""
    val port: Int get() = u.port
    val path: String get() = u.rawPath ?: ""
    val query: String? get() = u.rawQuery
    val file: String get() = path + (query?.let { "?$it" } ?: "")
    fun toURI() = u
    fun toExternalForm() = s
    fun openStream(): InputStream = throw IOException("Use the HTTP client in the browser")
    override fun toString() = s
}

class MalformedURLException(message: String? = null) : IOException(message)
class UnknownHostException(message: String? = null) : IOException(message)
open class SocketException(message: String? = null) : IOException(message)
class SocketTimeoutException(message: String? = null) : IOException(message)
class ConnectException(message: String? = null) : SocketException(message)

class InetAddress private constructor(val hostAddress: String) {
    fun getHostAddress() = hostAddress
    val isLoopbackAddress get() = hostAddress.startsWith("127.") || hostAddress == "::1"
    companion object {
        fun getByName(host: String) = InetAddress(if (host == "localhost") "127.0.0.1" else host)
        fun getLocalHost() = InetAddress("127.0.0.1")
        fun getLoopbackAddress() = InetAddress("127.0.0.1")
    }
}

class InetSocketAddress(val hostString: String, val port: Int)

/** A browser page can't listen or open raw sockets. */
class ServerSocket(@Suppress("UNUSED_PARAMETER") port: Int, @Suppress("UNUSED_PARAMETER") backlog: Int = 0, @Suppress("UNUSED_PARAMETER") addr: InetAddress? = null) : java.io.Closeable {
    init { throw IOException("A web page can't receive connections") }
    var soTimeout = 0
    val isClosed get() = true
    val localPort get() = -1
    fun accept(): Socket = throw IOException("A web page can't receive connections")
    override fun close() {}
}

class Socket(@Suppress("UNUSED_PARAMETER") host: String? = null, @Suppress("UNUSED_PARAMETER") port: Int = 0) : java.io.Closeable {
    init { if (host != null) throw IOException("A web page can't open sockets") }
    var soTimeout = 0
    val inputStream: InputStream get() = throw IOException("No sockets in a web page")
    val outputStream: OutputStream get() = throw IOException("No sockets in a web page")
    fun getInputStream(): InputStream = inputStream
    fun getOutputStream(): OutputStream = outputStream
    fun connect(@Suppress("UNUSED_PARAMETER") a: InetSocketAddress, @Suppress("UNUSED_PARAMETER") t: Int) { throw IOException("No sockets in a web page") }
    override fun close() {}
}
