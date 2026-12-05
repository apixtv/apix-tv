package com.apix.pc.player

import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Windows port of Android `OkRuExtractor`: ok.ru live links (no `.mp4`) are opened through the
 * public embed player and turned into the HLS playlist that player itself requests.
 * Android uses a WebView; desktop reads the same data from the embed page's `data-options`
 * (flashvars.metadata) and, if that is empty, from the `videoPlayerMetadata` call with the
 * embed cookies — exactly the Android fallback. Results are cached for 15 minutes.
 */
object OkRuResolver {
    private const val TTL_MS = 15 * 60 * 1000L
    const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

    private val cache = ConcurrentHashMap<String, Pair<String, Long>>()

    private val cookieStore = ConcurrentHashMap<String, MutableList<Cookie>>()
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .cookieJar(object : CookieJar {
            override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
                val list = cookieStore.getOrPut(url.host) { mutableListOf() }
                synchronized(list) { list.removeAll { c -> cookies.any { it.name == c.name } }; list.addAll(cookies) }
            }
            override fun loadForRequest(url: HttpUrl): List<Cookie> =
                cookieStore.entries.filter { url.host.endsWith(it.key.removePrefix("www.")) || it.key.endsWith(url.host) }
                    .flatMap { e -> synchronized(e.value) { e.value.toList() } }
        })
        .build()

    fun isLiveUrl(url: String): Boolean {
        val u = url.lowercase().trim()
        return (u.contains("ok.ru/video/") || u.contains("ok.ru/videoembed/") ||
            u.contains("odnoklassniki.ru/video")) && !u.substringBefore('?').endsWith(".mp4")
    }

    fun extractVideoId(url: String): String? = runCatching {
        val parts = url.replace("https://", "").replace("http://", "").removeSuffix(".mp4").split("/")
        val idx = parts.indexOfFirst { it == "video" || it == "videoembed" }
        if (idx >= 0 && idx + 1 < parts.size) parts[idx + 1].substringBefore('?').trim().takeIf { it.isNotEmpty() } else null
    }.getOrNull()

    fun clearCache(url: String) { extractVideoId(url)?.let { cache.remove(it) } }

    /** Blocking; call off the UI thread. Returns an https HLS URL or null. */
    fun resolve(rawUrl: String): String? {
        val id = extractVideoId(rawUrl) ?: return null
        cache[id]?.let { (u, ts) -> if (System.currentTimeMillis() - ts < TTL_MS) return u }
        val hls = fromEmbedPage(id) ?: fromMetadataApi(id)
        if (hls != null) cache[id] = hls to System.currentTimeMillis()
        return hls
    }

    private fun fromEmbedPage(id: String): String? = runCatching {
        val req = Request.Builder().url("https://ok.ru/videoembed/$id?nochat=1&autoplay=1")
            .header("User-Agent", UA).header("Accept-Language", "en-US,en;q=0.9").build()
        val html = client.newCall(req).execute().use { if (it.isSuccessful) it.body?.string() else null } ?: return null
        val raw = Regex("data-options=\"([^\"]+)\"").find(html)?.groupValues?.get(1) ?: return null
        val options = JSONObject(unescapeHtml(raw))
        val metaRaw = options.optJSONObject("flashvars")?.optString("metadata").orEmpty()
        if (metaRaw.isBlank()) return null
        pickHls(JSONObject(metaRaw))
    }.getOrNull()

    private fun fromMetadataApi(id: String): String? = runCatching {
        val body = FormBody.Builder().add("gwt.requested", "1").build()
        val req = Request.Builder().url("https://ok.ru/dk?cmd=videoPlayerMetadata&mid=$id")
            .post(body)
            .header("User-Agent", UA)
            .header("Referer", "https://ok.ru/video/$id")
            .header("Origin", "https://ok.ru")
            .header("Accept", "application/json, */*")
            .header("X-Requested-With", "XMLHttpRequest")
            .build()
        val text = client.newCall(req).execute().use { if (it.code == 200) it.body?.string() else null } ?: return null
        pickHls(JSONObject(text))
    }.getOrNull()

    private fun pickHls(root: JSONObject): String? {
        val hls = root.optString("hlsMasterPlaylistUrl").ifBlank { root.optString("hlsManifestUrl") }
            .replace("\\u0026", "&")
        return hls.takeIf { it.startsWith("https://") }
    }

    private fun unescapeHtml(s: String) = s
        .replace("&quot;", "\"").replace("&#34;", "\"").replace("&#39;", "'")
        .replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
}
