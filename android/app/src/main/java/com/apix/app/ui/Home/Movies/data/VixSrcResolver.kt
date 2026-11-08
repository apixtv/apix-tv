package com.apix.app.ui.Home.Movies.data

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONTokener
import java.net.URL
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

/** VixSrc resolver. Captures the page's HLS entry points and expands master playlists into variants. */
object VixSrcResolver {
    private const val TAG = "VixSrc"
    private const val BASE = "https://vixsrc.to"
    private const val SOURCE_NAME = "VixSrc"
    private const val TIMEOUT_MS = 30_000L
    private const val UA =
        "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/120.0.0.0 Mobile Safari/537.36"

    private val manifestClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(18, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private data class StreamVariant(val url: String, val height: Int)

    fun pageUrl(tmdbId: Int, isMovie: Boolean, season: Int?, episode: Int?): String? {
        if (tmdbId <= 0) return null
        return if (isMovie) "$BASE/movie/$tmdbId" else {
            val s = season ?: return null
            val e = episode ?: return null
            "$BASE/tv/$tmdbId/$s/$e"
        }
    }

    private fun looksLikePlaylist(url: String): Boolean {
        val path = url.substringBefore('?').substringBefore('#').lowercase()
        return path.endsWith(".m3u8") || path.contains("/playlist/")
    }

    private fun looksLikeSubtitle(url: String): Boolean {
        val path = url.substringBefore('?').substringBefore('#').lowercase()
        return path.endsWith(".vtt") || path.endsWith(".srt")
    }

    private fun qualityHeight(value: String): Int {
        val normalized = value.lowercase()
        val resolution = Regex("(?:^|[^0-9])(\\d{3,4})x(\\d{3,4})(?:[^0-9]|$)").find(normalized)
        resolution?.groupValues?.getOrNull(2)?.toIntOrNull()?.let { return it }
        if (normalized.contains("4k") || normalized.contains("2160") || normalized.contains("uhd")) return 2160
        return Regex("(4320|2160|1440|1080|720|576|540|480|360)")
            .find(normalized)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
    }

    private fun parseMasterPlaylist(url: String, cookie: String?): List<StreamVariant> {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .header("Referer", "$BASE/")
            .header("Origin", BASE)
            .header("Accept", "*/*")
            .header("Accept-Encoding", "identity")
            .apply { if (!cookie.isNullOrBlank()) header("Cookie", cookie) }
            .get()
            .build()

        var resolvedManifestUrl = url
        val body = manifestClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IllegalStateException("Manifest HTTP ${response.code}")
            resolvedManifestUrl = response.request.url.toString()
            response.body?.string().orEmpty()
        }
        if (!body.trimStart('\uFEFF', ' ', '\n', '\r', '\t').startsWith("#EXTM3U")) return emptyList()

        val lines = body.lineSequence().map(String::trim).toList()
        val variants = mutableListOf<StreamVariant>()
        var pendingHeight = 0
        var pendingVariant = false
        for (line in lines) {
            if (line.startsWith("#EXT-X-STREAM-INF", ignoreCase = true)) {
                pendingHeight = qualityHeight(line)
                pendingVariant = true
                continue
            }
            if (pendingVariant && line.isNotBlank() && !line.startsWith("#")) {
                val child = runCatching { URL(URL(resolvedManifestUrl), line).toString() }.getOrNull()
                if (child != null && child.startsWith("https://")) {
                    variants.add(StreamVariant(child, pendingHeight.takeIf { it > 0 } ?: qualityHeight(line)))
                }
                pendingHeight = 0
                pendingVariant = false
            }
        }
        return variants
    }

    private fun expandPlaylists(urls: List<String>, cookie: String?): List<StreamVariant> {
        val result = LinkedHashMap<String, StreamVariant>()
        urls.forEach { url ->
            runCatching {
                val variants = parseMasterPlaylist(url, cookie)
                if (variants.isNotEmpty()) {
                    variants.forEach { variant -> result.putIfAbsent(variant.url, variant) }
                } else {
                    result.putIfAbsent(url, StreamVariant(url, qualityHeight(url)))
                }
            }.onFailure { error ->
                Log.w(TAG, "Could not expand playlist ${url.take(120)}: ${error.message}")
                result.putIfAbsent(url, StreamVariant(url, qualityHeight(url)))
            }
        }
        return result.values.sortedByDescending { it.height }
    }

    /** Returns every discovered video variant and any VixSrc-declared external subtitles. */
    @SuppressLint("SetJavaScriptEnabled")
    suspend fun resolve(
        context: Context,
        tmdbId: Int,
        isMovie: Boolean,
        season: Int?,
        episode: Int?,
        onLink: (ExtractorLink) -> Unit,
        onSub: (SubtitleData) -> Unit,
    ) {
        val page = pageUrl(tmdbId, isMovie, season, episode) ?: return
        val appContext = context.applicationContext
        val main = Handler(Looper.getMainLooper())
        val playlistUrls = Collections.synchronizedSet(LinkedHashSet<String>())
        val subtitles = Collections.synchronizedSet(LinkedHashSet<String>())
        val languages = ConcurrentHashMap<String, String>()
        val pageCookies = java.util.concurrent.atomic.AtomicReference<String?>(null)

        withTimeoutOrNull(TIMEOUT_MS) {
            suspendCancellableCoroutine<Unit> { cont ->
                val finished = AtomicBoolean(false)
                var web: WebView? = null
                var finishTask: Runnable? = null

                fun finish() {
                    if (!finished.compareAndSet(false, true)) return
                    finishTask?.let { task -> main.removeCallbacks(task) }
                    main.post {
                        runCatching { web?.stopLoading(); web?.destroy() }
                        web = null
                    }
                    if (cont.isActive) cont.resume(Unit)
                }
                finishTask = Runnable { finish() }

                cont.invokeOnCancellation {
                    if (finished.compareAndSet(false, true)) {
                        finishTask?.let { task -> main.removeCallbacks(task) }
                        main.post { runCatching { web?.stopLoading(); web?.destroy() } }
                    }
                }

                main.post {
                    try {
                        val view = WebView(appContext)
                        web = view
                        view.settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            mediaPlaybackRequiresUserGesture = false
                            userAgentString = UA
                            cacheMode = WebSettings.LOAD_DEFAULT
                            blockNetworkImage = true
                        }
                        view.webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView?, url: String?) {
                                pageCookies.set(runCatching { CookieManager.getInstance().getCookie(page) }.getOrNull())
                                view?.evaluateJavascript(
                                    """JSON.stringify(Array.from(document.querySelectorAll('track')).map(t => ({url:t.src,language:t.srclang})))"""
                                ) { value ->
                                    runCatching {
                                        val jsonText = JSONTokener(value).nextValue() as? String ?: return@runCatching
                                        val rows = JSONArray(jsonText)
                                        for (i in 0 until rows.length()) {
                                            val row = rows.optJSONObject(i) ?: continue
                                            val trackUrl = row.optString("url")
                                            val language = row.optString("language")
                                            if (trackUrl.startsWith("http") && language.isNotBlank()) {
                                                languages[trackUrl] = language
                                                subtitles.add(trackUrl)
                                            }
                                        }
                                    }.onFailure { Log.d(TAG, "Could not read HTML subtitle tracks", it) }
                                }
                            }

                            override fun shouldInterceptRequest(
                                v: WebView?,
                                request: WebResourceRequest?,
                            ): WebResourceResponse? {
                                val url = request?.url?.toString() ?: return null
                                request.requestHeaders.entries.firstOrNull { it.key.equals("Cookie", true) }
                                    ?.value?.takeIf { it.isNotBlank() }?.let(pageCookies::set)
                                if (looksLikeSubtitle(url)) subtitles.add(url)
                                if (looksLikePlaylist(url)) {
                                    playlistUrls.add(url)
                                    // Wait after the last manifest request so all page-selected variants are seen.
                                    main.post {
                                        finishTask?.let { task ->
                                            main.removeCallbacks(task)
                                            main.postDelayed(task, 2_000)
                                        }
                                    }
                                }
                                return null
                            }
                        }
                        view.loadUrl(page, mapOf("Referer" to "$BASE/"))
                    } catch (t: Throwable) {
                        Log.w(TAG, "WebView failed: ${t.message}", t)
                        finish()
                    }
                }
            }
        }

        val captured = synchronized(playlistUrls) { playlistUrls.toList() }
        if (captured.isEmpty()) {
            Log.w(TAG, "No HLS playlist captured for $page")
            return
        }

        val cookies = pageCookies.get()
        val variants = withContext(Dispatchers.IO) { expandPlaylists(captured, cookies) }
        if (variants.isEmpty()) return
        val commonHeaders = buildMap {
            put("User-Agent", UA)
            put("Referer", "$BASE/")
            put("Origin", BASE)
            cookies?.takeIf { it.isNotBlank() }?.let { put("Cookie", it) }
        }
        variants.forEach { variant ->
            val qualityName = when {
                variant.height >= 2160 -> "4K"
                variant.height > 0 -> "${variant.height}p"
                else -> "Auto"
            }
            onLink(newExtractorLink(SOURCE_NAME, "$SOURCE_NAME $qualityName", variant.url, ExtractorLinkType.M3U8) {
                quality = variant.height
                referer = "$BASE/"
                headers = commonHeaders
            })
        }

        synchronized(subtitles) { subtitles.toList() }.forEach { url ->
            val path = url.substringBefore('?').lowercase(java.util.Locale.ROOT)
            val rawLanguage = languages[url]?.lowercase(java.util.Locale.ROOT)
                ?: Regex("(?i)(?:[/_.-])(ar|ara|arabic|en|eng|english)(?:[/_.-])")
                    .find(path)?.groupValues?.getOrNull(1)
                ?: Regex("(?i)(?:lang(?:uage)?=)(ar|ara|arabic|en|eng|english)(?:&|$)")
                    .find(url)?.groupValues?.getOrNull(1)
            val language = when {
                rawLanguage == null -> "und"
                rawLanguage.substringBefore('-') in setOf("ar", "ara") || rawLanguage.contains("arabic") -> "ar"
                rawLanguage.substringBefore('-') in setOf("en", "eng") || rawLanguage.contains("english") -> "en"
                else -> "und"
            }
            // Do not pollute the subtitle picker with an unidentified-language row.
            if (language == "und") return@forEach
            onSub(SubtitleData(
                originalName = when (language) {
                    "ar" -> "عربي"
                    "en" -> "انكليزي"
                    else -> "ترجمة إضافية"
                },
                nameSuffix = "",
                url = url,
                origin = SubtitleOrigin.URL,
                mimeType = if (url.substringBefore('?').lowercase().endsWith(".srt")) "application/x-subrip" else "text/vtt",
                headers = commonHeaders,
                languageCode = language,
            ))
        }
        Log.i(TAG, "Captured ${captured.size} playlist(s); qualities=${variants.map { it.height }.distinct().sortedDescending()}")
    }
}
