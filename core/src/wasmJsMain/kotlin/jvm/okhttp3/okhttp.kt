package okhttp3

import java.io.ByteArrayInputStream
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream

/*
 * OkHttp for the browser. The PC app's code waits for each answer (execute()), which in a browser takes a
 * synchronous XMLHttpRequest: it works everywhere, but the page waits too while it runs. Answers come back as bytes
 * (x-user-defined), so both string() and bytes() work. Servers other than your own need to allow browsers (CORS).
 */

/** Sends one request and waits. Returns "status\nstatusText\nheaders\u0000body as Latin-1", or "0\n<error>". */
private fun jsSyncRequest(method: String, url: String, headers: String, bodyLatin1: String?, hasBody: Boolean): String = js(
    """(function () {
    try {
        var x = new XMLHttpRequest();
        x.open(method, url, false);
        x.overrideMimeType('text/plain; charset=x-user-defined');
        var lines = headers ? headers.split('\n') : [];
        for (var i = 0; i < lines.length; i++) {
            var at = lines[i].indexOf(':');
            if (at > 0) { try { x.setRequestHeader(lines[i].substring(0, at), lines[i].substring(at + 1)); } catch (e) {} }
        }
        if (hasBody) {
            var b = new Uint8Array(bodyLatin1.length);
            for (var j = 0; j < bodyLatin1.length; j++) b[j] = bodyLatin1.charCodeAt(j) & 255;
            x.send(b);
        } else x.send();
        return x.status + '\n' + (x.statusText || '') + '\n' + x.getAllResponseHeaders().replace(/\r\n/g, '\n') + '\u0000' + x.responseText;
    } catch (e) {
        return '0\n' + (e && e.message ? e.message : String(e));
    }
})()"""
)

/** Sends one request in the background; [done] gets the same text as jsSyncRequest returns. */
private fun jsAsyncRequest(method: String, url: String, headers: String, bodyLatin1: String?, hasBody: Boolean, done: (String) -> Unit): Unit = js(
    """{
    try {
        var x = new XMLHttpRequest();
        x.open(method, url, true);
        x.overrideMimeType('text/plain; charset=x-user-defined');
        var lines = headers ? headers.split('\n') : [];
        for (var i = 0; i < lines.length; i++) {
            var at = lines[i].indexOf(':');
            if (at > 0) { try { x.setRequestHeader(lines[i].substring(0, at), lines[i].substring(at + 1)); } catch (e) {} }
        }
        x.onload = function () { done(x.status + '\n' + (x.statusText || '') + '\n' + x.getAllResponseHeaders().replace(/\r\n/g, '\n') + '\u0000' + x.responseText); };
        x.onerror = function () { done('0\nnetwork error'); };
        x.ontimeout = function () { done('0\ntimed out'); };
        x.timeout = 120000;
        if (hasBody) {
            var b = new Uint8Array(bodyLatin1.length);
            for (var j = 0; j < bodyLatin1.length; j++) b[j] = bodyLatin1.charCodeAt(j) & 255;
            x.send(b);
        } else x.send();
    } catch (e) {
        done('0\n' + (e && e.message ? e.message : String(e)));
    }
}"""
)

/** Headers a browser won't let a page set (it sets them itself). */
private val forbidden = setOf("accept-charset", "accept-encoding", "connection", "content-length", "cookie", "cookie2", "date", "dnt",
    "expect", "host", "keep-alive", "origin", "referer", "te", "trailer", "transfer-encoding", "upgrade", "via", "user-agent")

class OkHttpClient internal constructor(internal val b: Builder) {
    constructor() : this(Builder())

    fun newCall(request: Request): Call = Call(this, request)
    fun newBuilder(): Builder = b.copy()
    val dispatcher = Dispatcher()
    val connectionPool = ConnectionPool()
    fun dispatcher() = dispatcher
    fun connectionPool() = connectionPool

    class Builder {
        internal var callMs = 0L
        internal var connectMs = 10_000L
        internal var readMs = 10_000L
        internal var writeMs = 10_000L
        internal var follow = true
        internal val interceptors = ArrayList<Interceptor>()

        internal fun copy() = Builder().also { it.callMs = callMs; it.connectMs = connectMs; it.readMs = readMs; it.writeMs = writeMs; it.follow = follow; it.interceptors += interceptors }
        fun callTimeout(t: Long, u: java.util.concurrent.TimeUnit) = apply { callMs = u.toMillis(t) }
        fun connectTimeout(t: Long, u: java.util.concurrent.TimeUnit) = apply { connectMs = u.toMillis(t) }
        fun readTimeout(t: Long, u: java.util.concurrent.TimeUnit) = apply { readMs = u.toMillis(t) }
        fun writeTimeout(t: Long, u: java.util.concurrent.TimeUnit) = apply { writeMs = u.toMillis(t) }
        fun callTimeout(d: java.time.Duration) = apply { callMs = d.toMillis() }
        fun connectTimeout(d: java.time.Duration) = apply { connectMs = d.toMillis() }
        fun readTimeout(d: java.time.Duration) = apply { readMs = d.toMillis() }
        fun followRedirects(f: Boolean) = apply { follow = f }
        fun followSslRedirects(@Suppress("UNUSED_PARAMETER") f: Boolean) = this
        fun retryOnConnectionFailure(@Suppress("UNUSED_PARAMETER") r: Boolean) = this
        fun addInterceptor(i: Interceptor) = apply { interceptors += i }
        fun addNetworkInterceptor(i: Interceptor) = apply { interceptors += i }
        fun cache(@Suppress("UNUSED_PARAMETER") c: Any?) = this
        fun dispatcher(@Suppress("UNUSED_PARAMETER") d: Dispatcher) = this
        fun connectionPool(@Suppress("UNUSED_PARAMETER") p: ConnectionPool) = this
        fun build() = OkHttpClient(copy())
    }
}

class Dispatcher {
    fun cancelAll() {}
    var maxRequests = 64
    var maxRequestsPerHost = 5
}

class ConnectionPool {
    fun evictAll() {}
}

fun interface Interceptor {
    fun intercept(chain: Chain): Response
    interface Chain {
        fun request(): Request
        fun proceed(request: Request): Response
    }
}

interface Callback {
    fun onFailure(call: Call, e: IOException)
    fun onResponse(call: Call, response: Response)
}

class Call internal constructor(private val client: OkHttpClient, private val req: Request) {
    private var canceled = false
    private var executed = false

    fun request() = req
    fun cancel() { canceled = true }
    fun isCanceled() = canceled
    fun isExecuted() = executed
    fun clone() = Call(client, req)

    fun execute(): Response {
        executed = true
        if (canceled) throw IOException("Canceled")
        return run(req, 0)
    }

    private fun run(r: Request, i: Int): Response {
        val ints = client.b.interceptors
        if (i < ints.size) return ints[i].intercept(object : Interceptor.Chain {
            override fun request() = r
            override fun proceed(request: Request) = run(request, i + 1)
        })
        return send(r)
    }

    private fun send(r: Request): Response {
        val headerText = r.headers.pairs.filter { it.first.lowercase() !in forbidden }
            .let { hs -> if (r.body?.contentType != null && hs.none { it.first.equals("Content-Type", true) }) hs + ("Content-Type" to r.body.contentType.toString()) else hs }
            .joinToString("\n") { "${it.first}:${it.second}" }
        val body = r.body?.bytes()
        val latin1 = body?.let { b -> val sb = StringBuilder(b.size); for (x in b) sb.append((x.toInt() and 0xFF).toChar()); sb.toString() }
        val out = jsSyncRequest(r.method, r.url.toString(), headerText, latin1, body != null)
        val code = out.substringBefore('\n').toIntOrNull() ?: 0
        if (code == 0) throw IOException("Couldn't reach ${r.url.host}: ${out.substringAfter('\n')}")
        val rest = out.substringAfter('\n')
        val statusText = rest.substringBefore('\n')
        val headBlock = rest.substringAfter('\n').substringBefore('\u0000')
        val bodyText = out.substringAfter('\u0000', "")
        val bytes = ByteArray(bodyText.length) { (bodyText[it].code and 0xFF).toByte() }
        val hs = headBlock.split('\n').filter { ':' in it }.map { it.substringBefore(':').trim() to it.substringAfter(':').trim() }
        val headers = Headers(hs)
        val type = headers["Content-Type"]?.let { MediaType.parse(it) }
        return Response(r, code, statusText, headers, ResponseBody(bytes, type))
    }

    /** Sends the request without making the page wait (the PC's await() is execute(): see jvmonly/Await.kt). */
    suspend fun await(): Response {
        executed = true
        if (canceled) throw IOException("Canceled")
        val r = req
        val headerText = r.headers.pairs.filter { it.first.lowercase() !in forbidden }
            .let { hs -> if (r.body?.contentType != null && hs.none { it.first.equals("Content-Type", true) }) hs + ("Content-Type" to r.body.contentType.toString()) else hs }
            .joinToString("\n") { "${it.first}:${it.second}" }
        val body = r.body?.bytes()
        val latin1 = body?.let { b -> val sb = StringBuilder(b.size); for (x in b) sb.append((x.toInt() and 0xFF).toChar()); sb.toString() }
        val out = kotlinx.coroutines.suspendCancellableCoroutine<String> { cont ->
            jsAsyncRequest(r.method, r.url.toString(), headerText, latin1, body != null) { s -> if (cont.isActive) cont.resumeWith(Result.success(s)) }
        }
        return parse(r, out)
    }

    private fun parse(r: Request, out: String): Response {
        val code = out.substringBefore('\n').toIntOrNull() ?: 0
        if (code == 0) throw IOException("Couldn't reach ${r.url.host}: ${out.substringAfter('\n')}")
        val rest = out.substringAfter('\n')
        val statusText = rest.substringBefore('\n')
        val headBlock = rest.substringAfter('\n').substringBefore('\u0000')
        val bodyText = out.substringAfter('\u0000', "")
        val bytes = ByteArray(bodyText.length) { (bodyText[it].code and 0xFF).toByte() }
        val hs = headBlock.split('\n').filter { ':' in it }.map { it.substringBefore(':').trim() to it.substringAfter(':').trim() }
        val headers = Headers(hs)
        return Response(r, code, statusText, headers, ResponseBody(bytes, headers["Content-Type"]?.let { MediaType.parse(it) }))
    }

    fun enqueue(callback: Callback) {
        executed = true
        jvmcompat.runSoon {
            try { callback.onResponse(this, execute()) } catch (e: IOException) { callback.onFailure(this, e) }
        }
    }
}

class Headers internal constructor(internal val pairs: List<Pair<String, String>>) : Iterable<Pair<String, String>> {
    operator fun get(name: String): String? = pairs.lastOrNull { it.first.equals(name, true) }?.second
    fun values(name: String): List<String> = pairs.filter { it.first.equals(name, true) }.map { it.second }
    fun names(): Set<String> = pairs.map { it.first }.toCollection(LinkedHashSet())
    val size: Int get() = pairs.size
    fun name(i: Int) = pairs[i].first
    fun value(i: Int) = pairs[i].second
    fun toMultimap(): Map<String, List<String>> = pairs.groupBy({ it.first.lowercase() }, { it.second })
    fun newBuilder() = Builder().also { it.list += pairs }
    override fun iterator() = pairs.iterator()
    override fun toString() = pairs.joinToString("\n") { "${it.first}: ${it.second}" }

    class Builder {
        internal val list = ArrayList<Pair<String, String>>()
        fun add(name: String, value: String) = apply { list += name to value }
        fun add(line: String) = apply { list += line.substringBefore(':').trim() to line.substringAfter(':').trim() }
        fun set(name: String, value: String) = apply { list.removeAll { it.first.equals(name, true) }; list += name to value }
        fun removeAll(name: String) = apply { list.removeAll { it.first.equals(name, true) } }
        operator fun get(name: String) = list.lastOrNull { it.first.equals(name, true) }?.second
        fun build() = Headers(list.toList())
    }

    companion object {
        fun headersOf(vararg namesAndValues: String) = Headers(namesAndValues.toList().chunked(2).map { it[0] to it[1] })
    }
}

class HttpUrl private constructor(private val s: String) {
    private val u = java.net.URI(s)
    val scheme: String get() = u.scheme ?: "http"
    val host: String get() = u.host ?: ""
    val port: Int get() = if (u.port >= 0) u.port else if (scheme == "https") 443 else 80
    val encodedPath: String get() = u.rawPath ?: "/"
    val query: String? get() = u.query
    val encodedQuery: String? get() = u.rawQuery
    val isHttps get() = scheme == "https"
    fun queryParameter(name: String): String? = encodedQuery?.split('&')?.firstNotNullOfOrNull { kv ->
        if (java.net.URLDecoder.decode(kv.substringBefore('=')) == name) java.net.URLDecoder.decode(kv.substringAfter('=', "")) else null
    }
    fun pathSegments(): List<String> = encodedPath.split('/').filter { it.isNotEmpty() }.map { java.net.URLDecoder.decode(it) }
    fun resolve(link: String): HttpUrl? = runCatching { HttpUrl(java.net.URI(s).resolve(link).toString()) }.getOrNull()
    fun newBuilder() = Builder(s)
    fun toUrl() = java.net.URL(s)
    fun toUri() = u
    override fun toString() = s
    override fun equals(other: Any?) = other is HttpUrl && other.s == s
    override fun hashCode() = s.hashCode()

    class Builder(private var base: String = "") {
        private val params = ArrayList<Pair<String, String?>>()
        private val segs = ArrayList<String>()
        fun scheme(s: String) = apply { base = "$s://" + base.substringAfter("://", base) }
        fun host(h: String) = apply { base = base.substringBefore("://", "http") + "://" + h }
        fun addPathSegment(seg: String) = apply { segs += seg }
        fun addPathSegments(segments: String) = apply { segs += segments.split('/').filter { it.isNotEmpty() } }
        fun addQueryParameter(name: String, value: String?) = apply { params += name to value }
        fun addEncodedQueryParameter(name: String, value: String?) = apply { params += name to value }
        fun setQueryParameter(name: String, value: String?) = apply { params.removeAll { it.first == name }; params += name to value }
        fun build(): HttpUrl {
            var url = base.trimEnd('/')
            for (sg in segs) url += "/" + java.net.URLEncoder.encode(sg).replace("+", "%20")
            if (params.isNotEmpty()) url += (if ('?' in url) "&" else "?") + params.joinToString("&") { (k, v) ->
                java.net.URLEncoder.encode(k) + (if (v != null) "=" + java.net.URLEncoder.encode(v) else "")
            }
            return HttpUrl(url)
        }
    }

    companion object {
        fun String.toHttpUrl(): HttpUrl = parse(this) ?: throw IllegalArgumentException("Expected URL scheme 'http' or 'https' but no scheme was found for $this")
        fun String.toHttpUrlOrNull(): HttpUrl? = parse(this)
        fun parse(s: String): HttpUrl? = if (s.startsWith("http://", true) || s.startsWith("https://", true)) runCatching { HttpUrl(s) }.getOrNull() else null
        fun get(s: String): HttpUrl = s.toHttpUrl()
    }
}

class MediaType private constructor(private val s: String) {
    val type: String get() = s.substringBefore('/').trim().lowercase()
    val subtype: String get() = s.substringAfter('/').substringBefore(';').trim().lowercase()
    fun charset(): jvmcompat.Charset? = s.substringAfter("charset=", "").substringBefore(';').trim().ifEmpty { null }?.let { jvmcompat.Charset(it) }
    override fun toString() = s
    override fun equals(other: Any?) = other is MediaType && other.s == s
    override fun hashCode() = s.hashCode()
    companion object {
        fun String.toMediaType(): MediaType = MediaType(this)
        fun String.toMediaTypeOrNull(): MediaType? = if ('/' in this) MediaType(this) else null
        fun parse(s: String): MediaType? = if ('/' in s) MediaType(s) else null
        fun get(s: String): MediaType = MediaType(s)
    }
}

open class RequestBody internal constructor(private val data: ByteArray, val contentType: MediaType?) {
    open fun contentType() = contentType
    open fun contentLength(): Long = data.size.toLong()
    open fun bytes(): ByteArray = data

    companion object {
        fun String.toRequestBody(contentType: MediaType? = null): RequestBody = RequestBody(encodeToByteArray(), contentType)
        fun ByteArray.toRequestBody(contentType: MediaType? = null, offset: Int = 0, byteCount: Int = size): RequestBody =
            RequestBody(copyOfRange(offset, offset + byteCount), contentType)
        fun File.asRequestBody(contentType: MediaType? = null): RequestBody = RequestBody(readBytes(), contentType)
        fun create(contentType: MediaType?, content: String): RequestBody = RequestBody(content.encodeToByteArray(), contentType)
        fun create(contentType: MediaType?, content: ByteArray): RequestBody = RequestBody(content, contentType)
        fun create(content: String, contentType: MediaType?): RequestBody = RequestBody(content.encodeToByteArray(), contentType)
    }
}

class FormBody private constructor(text: String) : RequestBody(text.encodeToByteArray(), MediaType.parse("application/x-www-form-urlencoded")) {
    class Builder {
        private val parts = ArrayList<Pair<String, String>>()
        fun add(name: String, value: String) = apply { parts += name to value }
        fun addEncoded(name: String, value: String) = apply { parts += java.net.URLDecoder.decode(name) to java.net.URLDecoder.decode(value) }
        fun build() = FormBody(parts.joinToString("&") { java.net.URLEncoder.encode(it.first) + "=" + java.net.URLEncoder.encode(it.second) })
    }
}

class Request internal constructor(val url: HttpUrl, val method: String, val headers: Headers, val body: RequestBody?, internal val tags: Map<Any, Any?>) {
    fun url() = url
    fun method() = method
    fun headers() = headers
    fun body() = body
    fun header(name: String): String? = headers[name]
    fun headers(name: String): List<String> = headers.values(name)
    fun tag(): Any? = tags[Any::class]
    fun newBuilder() = Builder().also { b -> b.url = url; b.method = method; b.body = body; headers.forEach { b.addHeader(it.first, it.second) } }
    override fun toString() = "Request{method=$method, url=$url}"

    class Builder {
        internal var url: HttpUrl? = null
        internal var method = "GET"
        internal var body: RequestBody? = null
        private val headers = Headers.Builder()
        private val tags = HashMap<Any, Any?>()

        fun url(u: String) = apply { url = HttpUrl.parse(u) ?: throw IllegalArgumentException("Expected URL scheme 'http' or 'https' but no scheme was found for ${u.take(40)}") }
        fun url(u: HttpUrl) = apply { url = u }
        fun url(u: java.net.URL) = url(u.toString())
        fun header(name: String, value: String) = apply { headers.set(name, value) }
        fun addHeader(name: String, value: String) = apply { headers.add(name, value) }
        fun removeHeader(name: String) = apply { headers.removeAll(name) }
        fun headers(h: Headers) = apply { headers.list.clear(); headers.list += h.pairs }
        fun get() = apply { method = "GET"; body = null }
        fun head() = apply { method = "HEAD"; body = null }
        fun post(b: RequestBody) = apply { method = "POST"; body = b }
        fun put(b: RequestBody) = apply { method = "PUT"; body = b }
        fun patch(b: RequestBody) = apply { method = "PATCH"; body = b }
        fun delete(b: RequestBody? = null) = apply { method = "DELETE"; body = b }
        fun method(m: String, b: RequestBody?) = apply { method = m; body = b }
        fun tag(t: Any?) = apply { tags[Any::class] = t }
        fun cacheControl(@Suppress("UNUSED_PARAMETER") c: Any?) = this
        fun build() = Request(url ?: throw IllegalStateException("url == null"), method, headers.build(), body, tags.toMap())
    }
}

class ResponseBody internal constructor(private val data: ByteArray, private val type: MediaType?) : Closeable {
    fun string(): String = data.decodeToString()
    fun bytes(): ByteArray = data
    fun byteStream(): InputStream = ByteArrayInputStream(data)
    fun charStream(): java.io.Reader = java.io.StringReader(string())
    fun contentLength(): Long = data.size.toLong()
    fun contentType(): MediaType? = type
    fun source(): InputStream = byteStream()
    override fun close() {}

    companion object {
        fun String.toResponseBody(contentType: MediaType? = null) = ResponseBody(encodeToByteArray(), contentType)
        fun ByteArray.toResponseBody(contentType: MediaType? = null) = ResponseBody(this, contentType)
    }
}

class Response internal constructor(val request: Request, val code: Int, val message: String, val headers: Headers, val body: ResponseBody?) : Closeable {
    val isSuccessful: Boolean get() = code in 200..299
    val isRedirect: Boolean get() = code in listOf(300, 301, 302, 303, 307, 308)
    val networkResponse: Response? get() = this
    val priorResponse: Response? get() = null
    val protocol: String get() = "http/1.1"
    fun code() = code
    fun message() = message
    fun body() = body
    fun headers() = headers
    fun request() = request
    fun header(name: String, defaultValue: String? = null): String? = headers[name] ?: defaultValue
    fun headers(name: String): List<String> = headers.values(name)
    fun peekBody(byteCount: Long): ResponseBody = ResponseBody((body?.bytes() ?: ByteArray(0)).let { it.copyOf(minOf(it.size.toLong(), byteCount).toInt()) }, body?.contentType())
    fun newBuilder() = this
    override fun close() {}
    override fun toString() = "Response{code=$code, message=$message, url=${request.url}}"
}
