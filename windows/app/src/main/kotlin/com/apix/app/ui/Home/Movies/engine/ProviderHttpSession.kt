package com.apix.app.ui.Home.Movies.engine

import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import okhttp3.Call
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.charset.Charset
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal data class ProviderHttpResult(
    val body: String,
    val finalUrl: String,
    val statusCode: Int,
    val headers: Map<String, String>,
    val contentType: String,
)

/** In-memory, per-provider cookie jar. Cookies never leak between unrelated providers. */
private class ProviderCookieJar : CookieJar {
    private val cookies = mutableListOf<Cookie>()

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        synchronized(this.cookies) {
            val now = System.currentTimeMillis()
            this.cookies.removeAll { old ->
                old.expiresAt < now || cookies.any { fresh ->
                    fresh.name == old.name && fresh.domain == old.domain && fresh.path == old.path
                }
            }
            this.cookies.addAll(cookies.filter { it.expiresAt >= now })
        }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> = synchronized(cookies) {
        val now = System.currentTimeMillis()
        cookies.removeAll { it.expiresAt < now }
        cookies.filter { it.matches(url) }
    }
}

/**
 * One isolated HTTP session per provider run. Uses normal TLS validation and bounded response
 * reads. OkHttp's built-in transparent gzip support is retained; no extra decompression library
 * is added to the APK.
 */
internal class ProviderHttpSession(private val budget: ProviderBudget = ProviderBudget()) {
    private val cookieJar = ProviderCookieJar()
    private val client = com.apix.app.security.SecureNetwork.builder()
        .cookieJar(cookieJar)
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .callTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .retryOnConnectionFailure(true)
        .build()

    fun cookieHeader(url: String): String {
        val parsed = url.toHttpUrlOrNullSafe() ?: return ""
        return cookieJar.loadForRequest(parsed).joinToString("; ") { "${it.name}=${it.value}" }
    }

    fun importCookieHeader(url: String, header: String) {
        val parsed = url.toHttpUrlOrNullSafe() ?: return
        val values = header.split(';').map(String::trim).filter { it.contains('=') }
        val imported = values.mapNotNull { Cookie.parse(parsed, "$it; path=/") }
        if (imported.isNotEmpty()) cookieJar.saveFromResponse(parsed, imported)
    }

    suspend fun request(
        url: String,
        method: String,
        headers: Map<String, String>,
        body: String = "",
        bodyType: String = "raw",
        contentType: String = "",
        query: Map<String, String> = emptyMap(),
        form: Map<String, String> = emptyMap(),
        timeoutMs: Long = 20_000L,
    ): ProviderHttpResult = withTimeout(timeoutMs.coerceIn(1_000L, 60_000L)) {
        budget.consumeRequest()
        val parsedUrl = url.toHttpUrlOrNullSafe() ?: throw IOException("Invalid HTTP URL")
        val urlBuilder = parsedUrl.newBuilder()
        query.forEach { (key, value) -> urlBuilder.addQueryParameter(key, value) }
        val requestUrl = urlBuilder.build()
        val normalizedMethod = method.uppercase()
        val requestBody = when (bodyType.lowercase()) {
            "form", "form_urlencoded", "form-urlencoded" -> {
                val builder = FormBody.Builder(Charsets.UTF_8)
                if (form.isNotEmpty()) form.forEach { (key, value) -> builder.add(key, value) }
                else parseFormBody(body).forEach { (key, value) -> builder.add(key, value) }
                builder.build()
            }
            "json" -> (body.ifBlank { "{}" }).toRequestBodySafe(
                (contentType.ifBlank { "application/json; charset=utf-8" }).toMediaTypeOrNull()
            )
            "none", "empty" -> null
            else -> if (normalizedMethod in setOf("POST", "PUT", "PATCH", "DELETE")) {
                body.toRequestBodySafe((contentType.ifBlank { "application/x-www-form-urlencoded; charset=utf-8" }).toMediaTypeOrNull())
            } else null
        }
        val builder = Request.Builder().url(requestUrl)
        headers.forEach { (key, value) ->
            require(key.isNotBlank() && !key.contains('\r') && !key.contains('\n')) { "Invalid HTTP header name" }
            require(!value.contains('\r') && !value.contains('\n')) { "Invalid HTTP header value" }
            builder.header(key, value)
        }
        if (headers.keys.none { it.equals("User-Agent", true) }) {
            builder.header("User-Agent", DEFAULT_USER_AGENT)
        }
        builder.header("Accept", headers.entries.firstOrNull { it.key.equals("Accept", true) }?.value
            ?: "text/html,application/xhtml+xml,application/json,application/vnd.apple.mpegurl,*/*;q=0.8")
        if (headers.keys.none { it.equals("Accept-Language", true) }) {
            builder.header("Accept-Language", "en-US,en;q=0.9")
        }
        when (normalizedMethod) {
            "GET" -> builder.get()
            "HEAD" -> builder.head()
            "POST", "PUT", "PATCH", "DELETE" -> builder.method(normalizedMethod, requestBody ?: ByteArray(0).toRequestBodySafe(null))
            else -> throw IOException("HTTP method not allowed: $normalizedMethod")
        }
        val call = client.newCall(builder.build())
        execute(call)
    }

    private suspend fun execute(call: Call): ProviderHttpResult = suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : okhttp3.Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) runCatching { continuation.resumeWithException(e) }
            }

            override fun onResponse(call: Call, response: Response) {
                try {
                    response.use {
                        val code = response.code
                        val responseBody = response.body ?: throw IOException("Empty HTTP response")
                        val bytes = readBounded(responseBody.byteStream(), ProviderRuleValidator.MAX_RESPONSE_BYTES)
                        val contentType = responseBody.contentType()?.toString().orEmpty()
                        val charset = responseBody.contentType()?.charset(Charsets.UTF_8) ?: detectCharset(contentType)
                        val text = String(bytes, charset)
                        if (code !in 200..299) {
                            throw IOException("HTTP $code from ${ProviderDiagnostics.safeHost(response.request.url.toString())}")
                        }
                        val responseHeaders = response.headers.toMultimap().mapValues { it.value.joinToString(",") }
                        val result = ProviderHttpResult(
                            body = text,
                            finalUrl = response.request.url.toString(),
                            statusCode = code,
                            headers = responseHeaders,
                            contentType = contentType,
                        )
                        if (continuation.isActive) runCatching { continuation.resume(result) }
                    }
                } catch (error: Exception) {
                    if (continuation.isActive) runCatching { continuation.resumeWithException(error) }
                }
            }
        })
    }

    private fun readBounded(input: java.io.InputStream, maxBytes: Int): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        input.use {
            while (true) {
                val count = it.read(buffer)
                if (count < 0) break
                if (output.size() + count > maxBytes) throw IOException("Response exceeded ${maxBytes} bytes")
                output.write(buffer, 0, count)
            }
        }
        return output.toByteArray()
    }

    private fun parseFormBody(body: String): Map<String, String> {
        if (body.isBlank()) return emptyMap()
        return body.split('&').mapNotNull { pair ->
            val index = pair.indexOf('=')
            if (index < 0) null else runCatching {
                java.net.URLDecoder.decode(pair.substring(0, index), "UTF-8") to
                    java.net.URLDecoder.decode(pair.substring(index + 1), "UTF-8")
            }.getOrNull()
        }.toMap()
    }

    private fun detectCharset(contentType: String): Charset {
        val charset = Regex("(?i)charset=([^;\\s]+)").find(contentType)?.groupValues?.getOrNull(1)?.trim('"', '\'')
        return charset?.let { runCatching { Charset.forName(it) }.getOrNull() } ?: Charsets.UTF_8
    }

    private fun String.toHttpUrlOrNullSafe(): HttpUrl? = runCatching {
        val uri = java.net.URI(this)
        if (uri.scheme?.lowercase() !in setOf("http", "https") || uri.host.isNullOrBlank() || uri.userInfo != null) return null
        this.toHttpUrlOrNull()
    }.getOrNull()

    private fun String.toRequestBodySafe(type: okhttp3.MediaType?): RequestBody =
        okhttp3.RequestBody.create(type, toByteArray(Charsets.UTF_8))

    private fun ByteArray.toRequestBodySafe(type: okhttp3.MediaType?): RequestBody =
        okhttp3.RequestBody.create(type, this)

    private companion object {
        const val DEFAULT_USER_AGENT = "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
    }
}
