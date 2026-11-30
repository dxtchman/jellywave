package com.andy.jellywave.core

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.timeout
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import io.ktor.http.encodeURLParameter

/** Thrown for answers the app can explain ("Wrong username or password"). */
class ServerError(message: String, val code: Int = 0) : Exception(message)

/** The one HTTP client (its engine comes from the platform: OkHttp on desktop, NSURLSession on iPhone). */
object Http {
    val client: HttpClient by lazy {
        HttpClient {
            expectSuccess = false
            install(HttpTimeout) {
                connectTimeoutMillis = 15_000
                requestTimeoutMillis = 120_000
                socketTimeoutMillis = 90_000
            }
        }
    }

    data class Reply(val code: Int, val body: String) {
        val ok: Boolean get() = code in 200..299
    }

    suspend fun call(
        method: String,
        url: String,
        headers: Map<String, String> = emptyMap(),
        body: String? = null,
        timeoutMs: Long? = null,
        /** The body's type when it isn't JSON (e.g. "application/x-www-form-urlencoded"). */
        type: String? = null,
    ): Reply {
        val r = client.request(url) {
            this.method = HttpMethod.parse(method)
            headers.forEach { (k, v) -> header(k, v) }
            if (timeoutMs != null) timeout {
                requestTimeoutMillis = timeoutMs
                connectTimeoutMillis = timeoutMs
                socketTimeoutMillis = timeoutMs
            }
            if (body != null) {
                contentType(if (type != null) ContentType.parse(type) else ContentType.Application.Json)
                setBody(body)
            } else if (method == "POST" || method == "PUT") {
                setBody("")
            }
        }
        return Reply(r.status.value, r.bodyAsText())
    }

    suspend fun get(url: String, headers: Map<String, String> = emptyMap()) = call("GET", url, headers)

    /** A binary download: (status, bytes, response headers we care about). */
    suspend fun bytes(url: String, headers: Map<String, String> = emptyMap()): Triple<Int, ByteArray, String?> {
        val r = client.request(url) {
            method = HttpMethod.Get
            headers.forEach { (k, v) -> header(k, v) }
        }
        val b: ByteArray = if (r.status.value in 200..299) r.body() else ByteArray(0)
        return Triple(r.status.value, b, r.headers["ETag"])
    }
}

/** Percent-encodes a URL part (spaces as %20, so it works in paths too). */
fun urlEnc(s: String): String = s.encodeURLParameter()
