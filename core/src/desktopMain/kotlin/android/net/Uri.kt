package android.net

import java.io.File
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder

/** Desktop stand-in for Android's Uri: web addresses and picked files (file:). */
class Uri private constructor(private val s: String) {
    private val u: URI? = runCatching { URI(s) }.getOrNull()
    val scheme: String? get() = u?.scheme
    val host: String? get() = u?.host
    val path: String? get() = if (scheme == "file") runCatching { File(u!!).path }.getOrNull() ?: u?.path else u?.path
    val lastPathSegment: String? get() = path?.trimEnd('/')?.substringAfterLast('/')
    val query: String? get() = u?.rawQuery
    val fragment: String? get() = u?.fragment

    fun getQueryParameter(name: String): String? = query?.split('&')?.firstNotNullOfOrNull { kv ->
        val k = kv.substringBefore('=')
        if (URLDecoder.decode(k, "UTF-8") == name) URLDecoder.decode(kv.substringAfter('=', ""), "UTF-8") else null
    }

    fun buildUpon(): Builder = Builder(s)
    override fun toString() = s
    override fun equals(other: Any?) = other is Uri && other.s == s
    override fun hashCode() = s.hashCode()

    class Builder(private var base: String = "") {
        private val params = ArrayList<Pair<String, String>>()
        fun appendQueryParameter(k: String, v: String) = apply { params += k to v }
        fun build(): Uri {
            if (params.isEmpty()) return Uri(base)
            val sep = if (base.contains('?')) "&" else "?"
            return Uri(base + sep + params.joinToString("&") { encode(it.first) + "=" + encode(it.second) })
        }
    }

    companion object {
        val EMPTY = Uri("")
        fun parse(s: String): Uri = Uri(s)
        fun fromFile(f: File): Uri = Uri(f.toURI().toString())
        /** Like Android's: spaces as %20, and -_.!~*'() left alone. */
        fun encode(s: String?): String = if (s == null) "" else URLEncoder.encode(s, "UTF-8")
            .replace("+", "%20").replace("%21", "!").replace("%27", "'").replace("%28", "(").replace("%29", ")").replace("%7E", "~")
        fun decode(s: String?): String = if (s == null) "" else URLDecoder.decode(s.replace("+", "%2B"), "UTF-8")
    }
}

/** Desktop stand-in: the computer is assumed online and unmetered. */
class ConnectivityManager {
    val activeNetwork: Any? get() = Any()
    val isActiveNetworkMetered: Boolean get() = false
    fun getNetworkCapabilities(n: Any?): NetworkCapabilities? = NetworkCapabilities()
}

class NetworkCapabilities {
    fun hasTransport(t: Int) = t != TRANSPORT_CELLULAR
    fun hasCapability(c: Int) = true
    companion object {
        const val TRANSPORT_WIFI = 1
        const val TRANSPORT_CELLULAR = 0
        const val TRANSPORT_ETHERNET = 3
        const val NET_CAPABILITY_NOT_METERED = 11
        const val NET_CAPABILITY_INTERNET = 12
    }
}
