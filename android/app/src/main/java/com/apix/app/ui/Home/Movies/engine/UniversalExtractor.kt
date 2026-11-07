package com.apix.app.ui.Home.Movies.engine

import android.content.Context
import com.apix.app.ui.Home.Movies.data.ApixItem
import com.apix.app.ui.Home.Movies.data.ExtractorLink
import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import org.jsoup.Jsoup
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** A bounded pipeline of declarative transformations; no downloaded executable plugins. */
class UniversalExtractor(private val context: Context) {
    private val client = OkHttpClient.Builder().connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(18, TimeUnit.SECONDS).callTimeout(20, TimeUnit.SECONDS).build()
    private data class Value(val body: String, val url: String, val headers: Map<String, String>)

    suspend fun resolve(providers: List<ProviderRule>, item: ApixItem, season: Int?, episode: Int?,
        emit: (ExtractorLink) -> Unit, progress: (String) -> Unit) = coroutineScope {
        val enabled = providers.filter { it.enabled }.take(50)
        val next = AtomicInteger(0)
        val done = AtomicInteger(0)
        List(minOf(3, enabled.size)) {
            launch(Dispatchers.IO) {
                while (true) {
                    ensureActive()
                    val index = next.getAndIncrement(); if (index >= enabled.size) break
                    val provider = enabled[index]
                    try {
                        withTimeout(60_000) { extract(provider, item, season, episode, emit) }
                    } catch (e: CancellationException) {
                        if (e !is TimeoutCancellationException) throw e
                    } catch (e: Exception) { android.util.Log.w("MovieRules", "Provider ${provider.id} failed", e) }
                    progress("${done.incrementAndGet()}/${enabled.size} مصدر")
                }
            }
        }.joinAll()
    }

    private suspend fun extract(provider: ProviderRule, item: ApixItem, season: Int?, episode: Int?, emit: (ExtractorLink) -> Unit) {
        fun expand(template: String): String = template.replace("{id}", item.tmdbId.toString())
            .replace("{title}", URLEncoder.encode(item.title, "UTF-8"))
            .replace("{season}", (season ?: 1).toString()).replace("{episode}", (episode ?: 1).toString())
        val first = expand(provider.url)
        require(RuleTransforms.httpUrl(first, first) != null)
        var values = listOf(Value("", first, provider.headers))
        if (provider.steps.firstOrNull()?.type?.lowercase() !in listOf("rest", "webview", "cloudflare")) {
            values = if (isVideo(first)) values else listOf(fetch(first, provider.headers, "GET", ""))
        }
        for (step in provider.steps.take(12)) {
            currentCoroutineContext().ensureActive()
            val result = mutableListOf<Value>()
            for (value in values.take(20)) {
                val address = if (step.url.isBlank()) value.url else RuleTransforms.httpUrl(value.url, expand(step.url)) ?: continue
                val headers = value.headers + step.headers.mapValues { expand(it.value) }
                when (step.type.lowercase()) {
                    "html" -> {
                        require(step.selector.isNotBlank())
                        Jsoup.parse(value.body, value.url).select(step.selector).take(20).forEach {
                            val raw = if (step.attribute == "text") it.text() else it.attr(step.attribute)
                            result.add(value.copy(body = raw, headers = headers))
                        }
                    }
                    "regex" -> {
                        require(step.pattern.isNotBlank() && step.pattern.length <= 2000)
                        // Limit input before matching; rules come exclusively from trusted administrators.
                        Regex(step.pattern).findAll(value.body.take(512_000)).take(20).forEach {
                            result.add(value.copy(body = it.groupValues.getOrNull(step.group).orEmpty(), headers = headers))
                        }
                    }
                    "rest", "json" -> {
                        val response = if (step.type == "rest" || step.url.isNotBlank())
                            fetch(address, headers, step.method, expand(step.body)) else value
                        jsonValues(JSONTokener(response.body).nextValue(), step.path.split('.').filter(String::isNotBlank))
                            .take(20).forEach { result.add(response.copy(body = it, headers = headers)) }
                    }
                    "decode" -> result.add(value.copy(body = RuleTransforms.decode(value.body, step.decoder), headers = headers))
                    "unpack" -> result.add(value.copy(body = RuleTransforms.unpack(value.body), headers = headers))
                    "cloudflare", "webview" -> BrowserSession.load(context, address, headers)?.let { browser ->
                        result.add(Value(browser.html, address, browser.headers))
                        browser.videos.forEach { emit(link(provider, it, browser.headers, step.quality)) }
                    }
                    "direct" -> {
                        val input = if (step.url.isNotBlank()) fetch(address, headers, step.method, expand(step.body)) else value
                        direct(input, provider, step.quality, emit, 0)
                    }
                    else -> error("Unsupported rule: ${step.type}")
                }
            }
            values = if (step.follow) result.mapNotNull { v ->
                RuleTransforms.httpUrl(v.url, v.body)?.let { fetch(it, v.headers + ("Referer" to v.url), "GET", "") }
            } else result
        }
        if (provider.steps.isEmpty()) values.forEach { direct(it, provider, 0, emit, 0) }
        else values.forEach { value ->
            val url = RuleTransforms.httpUrl(value.url, value.body)
            if (url != null && isVideo(url)) emit(link(provider, url, value.headers, provider.steps.lastOrNull()?.quality ?: 0))
        }
    }

    private fun jsonValues(value: Any?, path: List<String>): List<String> {
        if (path.isEmpty()) return when (value) {
            is JSONArray -> (0 until value.length()).flatMap { jsonValues(value.opt(it), emptyList()) }
            null, JSONObject.NULL -> emptyList()
            else -> listOf(value.toString())
        }
        val key = path.first(); val rest = path.drop(1)
        return when (value) {
            is JSONObject -> if (key == "*") value.keys().asSequence().toList().flatMap { jsonValues(value.opt(it), rest) }
                else jsonValues(value.opt(key), rest)
            is JSONArray -> if (key == "*") (0 until value.length()).flatMap { jsonValues(value.opt(it), rest) }
                else key.toIntOrNull()?.let { jsonValues(value.opt(it), rest) }.orEmpty()
            else -> emptyList()
        }
    }

    private suspend fun fetch(url: String, headers: Map<String, String>, method: String, body: String): Value {
        require(RuleTransforms.httpUrl(url, url) != null)
        val builder = Request.Builder().url(url)
        headers.forEach { (k, v) -> builder.header(k, v) }
        when (method.uppercase()) {
            "GET" -> builder.get()
            "POST" -> builder.post(body.toRequestBody())
            else -> error("Only GET/POST extraction is supported")
        }
        val call = client.newCall(builder.build())
        return suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : okhttp3.Callback {
                override fun onFailure(call: okhttp3.Call, error: java.io.IOException) {
                    if (continuation.isActive) continuation.resumeWith(Result.failure(error))
                }
                override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                    try { response.use {
                        require(response.isSuccessful) { "HTTP ${response.code}" }
                        val body = response.body ?: error("Empty response")
                        require(body.contentLength() <= 2_000_000)
                        val output = java.io.ByteArrayOutputStream()
                        val buffer = ByteArray(8192)
                        body.byteStream().use { input ->
                            while (output.size() <= 2_000_000) {
                                val n = input.read(buffer); if (n < 0) break
                                output.write(buffer, 0, n)
                            }
                        }
                        val bytes = output.toByteArray()
                        require(bytes.size <= 2_000_000)
                        val result = Value(String(bytes, Charsets.UTF_8), response.request.url.toString(), headers)
                        if (continuation.isActive) continuation.resumeWith(Result.success(result))
                    } } catch (e: Exception) {
                        if (continuation.isActive) continuation.resumeWith(Result.failure(e))
                    }
                }
            })
        }
    }

    /** Vidmoly/StreamWish/FileMoon/Mp4upload use source/file tags or packed JS; Fembed uses JSON sources.
     * Dood's pass_md5 handshake is followed only when present in the inspected page. */
    private suspend fun direct(value: Value, provider: ProviderRule, quality: Int, emit: (ExtractorLink) -> Unit, depth: Int) {
        if (isVideo(value.url)) { emit(link(provider, value.url, value.headers, quality)); return }
        val effectiveValue = if (value.body.isBlank() && value.url.isNotBlank() && value.url.startsWith("http")) {
            runCatching { fetch(value.url, value.headers, "GET", "") }.getOrDefault(value)
        } else value
        val html = RuleTransforms.unpack(effectiveValue.body)
        val doc = Jsoup.parse(html, value.url)
        val candidates = doc.select("video[src],source[src]").map { it.attr("src") } +
            Regex("""(?i)(?:file|src|url)\s*[=:]\s*["']([^"']+)["']""").findAll(html).take(30).map { RuleTransforms.unescape(it.groupValues[1]) }.toList()
        candidates.forEach { candidate -> RuleTransforms.httpUrl(value.url, candidate)?.let {
            if (isVideo(it)) emit(link(provider, it, value.headers + ("Referer" to value.url), quality))
        } }
        if (depth >= 2) return
        doc.select("iframe[src]").take(4).forEach { iframe ->
            val next = RuleTransforms.httpUrl(value.url, iframe.attr("src")) ?: return@forEach
            direct(fetch(next, value.headers + ("Referer" to value.url), "GET", ""), provider, quality, emit, depth + 1)
        }
        val api = Regex("""["'](/api/source/[^"']+)["']""").find(html)?.groupValues?.get(1)
        if (api != null) RuleTransforms.httpUrl(value.url, api)?.let { endpoint ->
            val response = fetch(endpoint, value.headers + ("Referer" to value.url), "POST", "")
            jsonValues(JSONObject(response.body).opt("data"), listOf("*", "file")).forEach {
                RuleTransforms.httpUrl(value.url, it)?.let { url -> emit(link(provider, url, response.headers, quality)) }
            }
        }
        val pass = Regex("""["'](/pass_md5/[^"']+)["']""").find(html)?.groupValues?.get(1)
        val token = Regex("""token[=:]['"]([^'"]+)""").find(html)?.groupValues?.get(1)
        if (pass != null && token != null) RuleTransforms.httpUrl(value.url, pass)?.let { endpoint ->
            val prefix = fetch(endpoint, value.headers + ("Referer" to value.url), "GET", "").body.trim()
            val video = RuleTransforms.httpUrl(value.url, prefix + "apixstream?token=" + token + "&expiry=" + System.currentTimeMillis())
            if (video != null) emit(link(provider, video, value.headers + ("Referer" to value.url), quality))
        }
    }

    private fun isVideo(url: String) = Regex("(?i)(\\.(m3u8|mpd|mp4|mkv|webm)|/playlist|rendition=|manifest)(\\?|$)").containsMatchIn(url)
    private fun link(provider: ProviderRule, url: String, headers: Map<String, String>, quality: Int) =
        ExtractorLink(provider.name.ifBlank { provider.id }, provider.name.ifBlank { provider.id }, url).apply {
            this.headers = headers; this.referer = headers["Referer"].orEmpty(); this.quality = quality
        }
}