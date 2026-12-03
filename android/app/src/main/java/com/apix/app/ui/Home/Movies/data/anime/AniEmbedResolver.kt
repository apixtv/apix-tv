package com.apix.app.ui.Home.Movies.data.anime

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.apix.app.ui.Home.Movies.data.ExtractorLinkType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Resolver for Anime Source 1 (AniEmbed).
 * Loads `https://aniembed.se/e/{ANILIST_ID}/{EPISODE}?autoplay=1` in a silent WebView,
 * monitors network requests, sniffs master manifests (including `master.txt` and `.m3u8`),
 * extracts actual playback headers and subtitle tracks (Arabic and English).
 */
object AniEmbedResolver {
    private const val TAG = "AniEmbedResolver"
    private const val BASE_URL = "https://aniembed.se/e"
    private const val ORIGIN = "https://aniembed.se"
    private const val API_BASE = "https://pp.animex.one"
    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

    const val SOURCE_ID = "anime_aniembed"
    const val SOURCE_NAME = "مصدر رئيسي 1"

    private val AD_DOMAINS = listOf(
        "doubleclick.net", "googlesyndication.com", "adnxs.com", "popads.net",
        "adservice.google", "analytics", "track", "beacon"
    )

    private fun isAdOrTracker(url: String): Boolean {
        val lower = url.lowercase(Locale.ROOT)
        return AD_DOMAINS.any { lower.contains(it) }
    }

    private fun isThumbnailOrStoryboard(url: String): Boolean {
        val lower = url.lowercase(Locale.ROOT)
        return lower.contains("thumb") || lower.contains("storyboard") ||
            lower.contains("sprite") || lower.contains(".jpg") ||
            lower.contains(".png") || lower.contains(".webp")
    }

    /**
     * Resolves streams and subtitles for the specified AniList ID and episode.
     */
    suspend fun resolve(
        context: Context,
        aniListId: Int,
        episode: Int,
        timeoutMs: Long = 18_000L,
        onStreamFound: ((AnimeStream) -> Unit)? = null,
        onSubFound: ((AnimeSubtitle) -> Unit)? = null,
    ): AnimeResolveResult = withContext(Dispatchers.Main) {
        val embedUrl = "$BASE_URL/$aniListId/$episode?autoplay=1"
        val foundStreams = ConcurrentHashMap<String, AnimeStream>()
        val foundSubs = ConcurrentHashMap<String, AnimeSubtitle>()
        val completed = AtomicBoolean(false)

        // ── Fast API path: query every provider (sub + dub) the embed page lists ──
        val api = withContext(Dispatchers.IO) {
            runCatching { fetchApiCandidates(aniListId, episode) }.getOrNull()
        }
        if (api != null && api.first.isNotEmpty()) {
            api.second.forEach { sub -> if (foundSubs.putIfAbsent(sub.url, sub) == null) onSubFound?.invoke(sub) }
            val streams = withContext(Dispatchers.IO) { probeAndClassify(api.first) }
            if (streams.isNotEmpty()) {
                streams.forEach { st -> if (foundStreams.putIfAbsent(st.url, st) == null) onStreamFound?.invoke(st) }
                return@withContext AnimeResolveResult(foundStreams.values.toList(), foundSubs.values.toList())
            }
        }
        val sniffed = ConcurrentHashMap<String, AnimeStreamClassifier.Candidate>()

        var webView: WebView? = null
        try {
            webView = WebView(context.applicationContext).apply {
                @SuppressLint("SetJavaScriptEnabled")
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.databaseEnabled = true
                settings.mediaPlaybackRequiresUserGesture = false
                settings.userAgentString = USER_AGENT
                settings.cacheMode = WebSettings.LOAD_NO_CACHE
            }

            webView.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    view?.evaluateJavascript(AnimeWebViewScripts.MUTE_MEDIA, null)
                }

                override fun shouldInterceptRequest(
                    view: WebView?,
                    request: WebResourceRequest?
                ): WebResourceResponse? {
                    val uri = request?.url ?: return null
                    val urlStr = uri.toString()
                    val lower = urlStr.lowercase(Locale.ROOT)

                    if (isAdOrTracker(urlStr)) {
                        return WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))
                    }

                    val headers = request.requestHeaders ?: emptyMap()
                    val referer = headers["Referer"] ?: headers["referer"] ?: embedUrl

                    // Check for HLS manifest or master.txt / playlist.txt
                    val isM3u8Ext = lower.contains(".m3u8")
                    val isTxtPlaylist = lower.contains("master.txt") || lower.contains("playlist.txt") || lower.endsWith(".txt") || lower.contains(".txt?")
                    val isPlaylist = lower.contains("playlist") || lower.contains("manifest")
                    val isHlsPotential = isM3u8Ext || isTxtPlaylist || isPlaylist

                    if (isHlsPotential && !lower.contains(".ts") && !isThumbnailOrStoryboard(urlStr)) {
                        sniffed.putIfAbsent(urlStr, AnimeStreamClassifier.Candidate(
                            url = urlStr, headers = headers, referer = referer, tag = "webview",
                            hintHeight = parseQuality(urlStr),
                        ))
                    }

                    // Check for subtitle tracks (VTT / SRT)
                    if ((lower.contains(".vtt") || lower.contains(".srt")) && !isThumbnailOrStoryboard(urlStr)) {
                        val lang = detectSubtitleLanguage(urlStr)
                        val label = when (lang) {
                            "ar" -> "عربي"
                            "en" -> "English"
                            else -> lang.uppercase(Locale.ROOT)
                        }
                        val sub = AnimeSubtitle(
                            label = label,
                            url = urlStr,
                            language = lang,
                            headers = headers,
                            mimeType = if (lower.contains(".vtt")) "text/vtt" else "application/x-subrip",
                            source = SOURCE_NAME
                        )
                        if (foundSubs.putIfAbsent(urlStr, sub) == null) {
                            Log.d(TAG, "AniEmbed subtitle found: $label -> $urlStr")
                            onSubFound?.invoke(sub)
                        }
                    }

                    return super.shouldInterceptRequest(view, request)
                }
            }

            webView.loadUrl(embedUrl)

            // Wait until streams are discovered or timeout occurs
            withTimeoutOrNull(timeoutMs) {
                var waitElapsed = 0L
                while (waitElapsed < timeoutMs) {
                    delay(300L)
                    waitElapsed += 300L
                    if (sniffed.isNotEmpty() && waitElapsed >= 3_000L) {
                        // Allow short extra window for alternate renditions and subtitles
                        delay(1_500L)
                        break
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.w(TAG, "AniEmbed resolution encountered error: ${e.message}")
        } finally {
            try {
                webView?.stopLoading()
                webView?.destroy()
            } catch (ignored: Throwable) {}
        }

        if (sniffed.isNotEmpty()) {
            val streams = withContext(Dispatchers.IO) { probeAndClassify(sniffed.values.toList()) }
            streams.forEach { st -> if (foundStreams.putIfAbsent(st.url, st) == null) onStreamFound?.invoke(st) }
        }

        AnimeResolveResult(
            streams = foundStreams.values.toList(),
            subtitles = foundSubs.values.toList()
        )
    }

    private suspend fun probeAndClassify(candidates: List<AnimeStreamClassifier.Candidate>): List<AnimeStream> =
        kotlinx.coroutines.coroutineScope {
            val probed = candidates.distinctBy { it.url }.take(16).map { c ->
                async(Dispatchers.IO) { AnimeStreamClassifier.probe(c) }
            }.map { it.await() }
            AnimeStreamClassifier.classify(1, SOURCE_ID, probed)
        }

    private fun httpGet(url: String, headers: Map<String, String>, timeoutMs: Int = 7_000): String? = try {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            setRequestProperty("User-Agent", USER_AGENT)
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        try {
            if (conn.responseCode in 200..299) conn.inputStream.bufferedReader().use { it.readText() } else null
        } finally { runCatching { conn.disconnect() } }
    } catch (t: Throwable) { null }

    /**
     * Reads the embed page's provider list (e.g. nero / yuki / zuna, sub and dub) and asks the
     * player's own sources API for each one in parallel. Returns raw candidates + subtitles.
     */
    private suspend fun fetchApiCandidates(aniListId: Int, episode: Int):
        Pair<List<AnimeStreamClassifier.Candidate>, List<AnimeSubtitle>> = kotlinx.coroutines.coroutineScope {
        val html = httpGet("$BASE_URL/$aniListId/$episode", mapOf("Accept" to "text/html")) ?: return@coroutineScope emptyList<AnimeStreamClassifier.Candidate>() to emptyList<AnimeSubtitle>()
        val slug = Regex("""servers:\{.*?\},id:"([^"]+)"""").find(html)?.groupValues?.get(1)
            ?: Regex("""\bid:"([a-z0-9][a-z0-9-]*-[a-z0-9]+)"""").find(html)?.groupValues?.get(1)
            ?: return@coroutineScope emptyList<AnimeStreamClassifier.Candidate>() to emptyList<AnimeSubtitle>()
        val apiBase = Regex("""PUBLIC_API["']?\s*:\s*"(https://[^"]+)"""").find(html)?.groupValues?.get(1) ?: API_BASE
        fun providers(key: String): List<String> {
            val block = Regex("""$key:\[(.*?)\]""").find(html)?.groupValues?.get(1).orEmpty()
            return Regex("""id:"([A-Za-z0-9_-]+)"""").findAll(block).map { it.groupValues[1] }.toList()
        }
        val sub = providers("subProviders").ifEmpty { listOf("nero", "yuki", "zuna") }
        val dub = providers("dubProviders")
        val jobs = (sub.map { it to "sub" } + dub.map { it to "dub" }).map { (provider, type) ->
            async(Dispatchers.IO) {
                val url = "$apiBase/rest/api/sources?id=${java.net.URLEncoder.encode(slug, "UTF-8")}&epNum=$episode&type=$type&providerId=${java.net.URLEncoder.encode(provider, "UTF-8")}"
                val body = httpGet(url, mapOf("Origin" to ORIGIN, "Referer" to "$ORIGIN/", "Accept" to "application/json"))
                    ?: return@async emptyList<AnimeStreamClassifier.Candidate>() to emptyList<AnimeSubtitle>()
                runCatching {
                    val json = org.json.JSONObject(body)
                    val hdr = LinkedHashMap<String, String>()
                    json.optJSONObject("headers")?.let { h -> h.keys().forEach { k -> h.optString(k).takeIf { it.isNotBlank() }?.let { hdr[k] = it } } }
                    val ref = hdr.entries.firstOrNull { it.key.equals("Referer", true) }?.value.orEmpty()
                    val cands = buildList {
                        val arr = json.optJSONArray("sources")
                        if (arr != null) for (i in 0 until arr.length()) {
                            val o = arr.optJSONObject(i) ?: continue
                            val u = o.optString("url")
                            if (!u.startsWith("http")) continue
                            add(AnimeStreamClassifier.Candidate(
                                url = u, headers = hdr, referer = ref, tag = "$provider/$type",
                                dub = type == "dub",
                                hintHeight = o.optString("quality").filter { it.isDigit() }.toIntOrNull() ?: 0,
                            ))
                        }
                    }
                    val subs = buildList {
                        if (type == "sub") {
                            val tracks = json.optJSONArray("tracks")
                            if (tracks != null) for (i in 0 until tracks.length()) {
                                val t = tracks.optJSONObject(i) ?: continue
                                val u = t.optString("url").ifBlank { t.optString("file") }
                                val kind = t.optString("kind")
                                if (!u.startsWith("http") || kind.equals("thumbnails", true) || u.contains("thumb", true) || u.contains("sprite", true)) continue
                                val lang = apiTrackLanguage(t.optString("lang"), t.optString("label"))
                                if (lang == "other") continue
                                add(AnimeSubtitle(
                                    label = if (lang == "ar") "عربي" else "English",
                                    url = u, language = lang, headers = hdr,
                                    mimeType = if (u.contains(".srt", true)) "application/x-subrip" else "text/vtt",
                                    source = SOURCE_NAME,
                                ))
                            }
                        }
                    }
                    cands to subs
                }.getOrDefault(emptyList<AnimeStreamClassifier.Candidate>() to emptyList<AnimeSubtitle>())
            }
        }
        val results = jobs.map { it.await() }
        results.flatMap { it.first } to results.flatMap { it.second }.distinctBy { it.url }
    }

    private fun apiTrackLanguage(lang: String, label: String): String {
        val v = "$lang $label".lowercase(Locale.ROOT)
        return when {
            v.contains("arab") || v.trim() == "ar" || v.startsWith("ar ") || v.contains("عرب") -> "ar"
            v.contains("engl") || v.trim() == "en" || v.startsWith("en ") -> "en"
            else -> "other"
        }
    }

    private fun parseQuality(url: String): Int {
        val regex = Regex("""(?i)\b(\d{3,4})p\b""")
        val match = regex.find(url)
        return match?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
    }

    private fun detectSubtitleLanguage(url: String): String {
        val lower = url.lowercase(Locale.ROOT)
        return when {
            lower.contains("ara") || lower.contains("arabic") || lower.contains("/ar") || lower.contains("_ar") -> "ar"
            lower.contains("eng") || lower.contains("english") || lower.contains("/en") || lower.contains("_en") -> "en"
            else -> "other"
        }
    }
}
