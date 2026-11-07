package com.apix.app.ui.Home.Movies.data

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.apix.app.ui.Home.Movies.data.ApixItem
import com.apix.app.ui.Home.Movies.data.ApixKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

/**
 * Video-only extractor for Vidy.
 *
 * It opens the appropriate Vidy movie/TV/anime page in a hidden WebView, lets Vidy's own
 * player/proxy perform its normal requests, and captures the resulting HLS playlists. Each
 * captured playlist is inspected so a master playlist can be expanded into its quality variants.
 *
 * This file intentionally does NOT search for or return subtitles. Use VidySubtitleExtractor
 * separately for Arabic/English subtitle lookup.
 */
object VidyStreamExtractor {
    private const val TAG = "VidyStream"
    private const val BASE = "https://www.vidy.st"
    private const val REFERER = "$BASE/"
    private const val ORIGIN = BASE
    private const val SOURCE_NAME = "سيرفر الأساسي"
    private const val TIMEOUT_MS = 30_000L
    private const val FINISH_GRACE_MS = 4_500L
    private const val MAX_MANIFEST_CHARS = 2_000_000
    private const val MAX_LINKS = 16

    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/145.0.0.0 Mobile Safari/537.36"

    private data class CapturedPlaylist(
        val url: String,
        val requestHeaders: Map<String, String>,
    )

    private data class StreamVariant(
        val url: String,
        val quality: Int,
    )

    private val manifestClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .callTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private fun resolveAniListId(item: ApixItem): Int? {
        item.aniListId.takeIf { it > 0 }?.let { return it }
        return Regex("(?i)^anilist[:_-](\\d+)$")
            .find(item.id)
            ?.groupValues
            ?.getOrNull(1)
            ?.toIntOrNull()
            ?.takeIf { it > 0 }
    }

    /**
     * Vidy identifiers are different by content type:
     * movie/TV use TMDB id; anime uses AniList id.
     */
    fun pageUrl(item: ApixItem, season: Int? = null, episode: Int? = null): String? {
        val ep = (episode ?: 1).coerceAtLeast(1)
        return when (item.kind) {
            ApixKind.MOVIE -> {
                val id = item.tmdbId.takeIf { it > 0 } ?: return null
                "$BASE/movie/$id?color=DC2626"
            }
            ApixKind.SERIES -> {
                val id = item.tmdbId.takeIf { it > 0 } ?: return null
                val s = (season ?: 1).coerceAtLeast(1)
                "$BASE/tv/$id/$s/$ep?color=DC2626&nextEpisode=true&episodeSelector=true"
            }
            ApixKind.ANIME -> {
                val id = resolveAniListId(item) ?: return null
                "$BASE/anime/$id/$ep?color=DC2626&nextEpisode=true&episodeSelector=true"
            }
        }
    }

    private fun isHlsPlaylist(url: String): Boolean {
        val path = url.substringBefore('?').substringBefore('#').lowercase()
        return path.endsWith(".m3u8") || path.endsWith(".m3u") ||
            url.contains("m3u8", ignoreCase = true)
    }

    private fun qualityFromText(value: String): Int {
        val text = value.lowercase()
        if (Regex("(?i)(?:\\b4k\\b|2160p?|uhd)").containsMatchIn(text)) return 2160
        return Regex("(?i)(4320|2160|1440|1080|720|576|540|480|360)\\s*p?")
            .find(text)
            ?.groupValues
            ?.getOrNull(1)
            ?.toIntOrNull()
            ?: 0
    }

    private fun absoluteUrl(baseUrl: String, candidate: String): String? =
        runCatching { URI(baseUrl).resolve(candidate.trim()).toString() }
            .getOrNull()
            ?.takeIf { it.startsWith("https://") || it.startsWith("http://") }

    private fun buildPlaybackHeaders(
        url: String,
        capturedHeaders: Map<String, String>,
    ): Map<String, String> {
        val headers = linkedMapOf(
            "User-Agent" to USER_AGENT,
            "Origin" to ORIGIN,
            "Referer" to REFERER,
        )

        capturedHeaders.forEach { (key, value) ->
            val normalized = key.lowercase()
            if (key.isNotBlank() && value.isNotBlank() && normalized in setOf(
                    "accept",
                    "accept-language",
                    "authorization",
                    "cookie",
                    "origin",
                    "referer",
                )
            ) {
                headers[key] = value
            }
        }

        val cookie = runCatching {
            CookieManager.getInstance().getCookie(url)
                ?: CookieManager.getInstance().getCookie(BASE)
        }.getOrNull().orEmpty()
        if (cookie.isNotBlank()) headers["Cookie"] = cookie

        return headers
    }

    /**
     * Reads a captured HLS playlist. Master playlists are expanded to their child playlists;
     * media playlists are returned unchanged. Quality is read from RESOLUTION/NAME or URL.
     */
    private suspend fun expandPlaylist(captured: CapturedPlaylist): List<StreamVariant> =
        withContext(Dispatchers.IO) {
            val headers = buildPlaybackHeaders(captured.url, captured.requestHeaders)
            val request = Request.Builder()
                .url(captured.url)
                .apply { headers.forEach { (name, value) -> header(name, value) } }
                .get()
                .build()

            runCatching {
                manifestClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) error("Playlist HTTP ${response.code}")
                    val body = response.body?.string().orEmpty()
                    require(body.length <= MAX_MANIFEST_CHARS) { "Playlist is too large" }

                    val finalUrl = response.request.url.toString()
                    val lines = body.lineSequence()
                        .map(String::trim)
                        .filter(String::isNotEmpty)
                        .toList()

                    val variants = mutableListOf<StreamVariant>()
                    var pendingQuality: Int? = null

                    for (line in lines) {
                        if (line.startsWith("#EXT-X-STREAM-INF", ignoreCase = true)) {
                            val height = Regex("(?i)RESOLUTION=\\d+x(\\d+)")
                                .find(line)
                                ?.groupValues
                                ?.getOrNull(1)
                                ?.toIntOrNull() ?: 0
                            val name = Regex("(?i)NAME=\"([^\"]+)\"")
                                .find(line)
                                ?.groupValues
                                ?.getOrNull(1)
                                .orEmpty()
                            pendingQuality = maxOf(height, qualityFromText(name), qualityFromText(line))
                        } else if (!line.startsWith("#") && pendingQuality != null) {
                            val childUrl = absoluteUrl(finalUrl, line)
                            if (childUrl != null && isHlsPlaylist(childUrl)) {
                                variants += StreamVariant(
                                    childUrl,
                                    maxOf(pendingQuality ?: 0, qualityFromText(childUrl)),
                                )
                            }
                            pendingQuality = null
                        }
                    }

                    if (variants.isNotEmpty()) {
                        variants.distinctBy { it.url }
                    } else {
                        listOf(StreamVariant(finalUrl, qualityFromText(finalUrl)))
                    }
                }
            }.getOrElse { error ->
                if (error is CancellationException) throw error
                Log.w(TAG, "Could not inspect playlist: ${error.message}")
                listOf(StreamVariant(captured.url, qualityFromText(captured.url)))
            }
        }

    /**
     * Extract available Vidy HLS qualities and emit them as ordinary APiX ExtractorLinks.
     * The source/name shown to the player is always the original name: "Vidy".
     */
    @SuppressLint("SetJavaScriptEnabled")
    suspend fun resolve(
        context: Context,
        item: ApixItem,
        season: Int? = null,
        episode: Int? = null,
        onLink: (ExtractorLink) -> Unit,
        onProgress: (String) -> Unit = {},
    ) {
        val page = pageUrl(item, season, episode) ?: run {
            Log.w(TAG, "Missing TMDB/AniList id for ${item.kind}")
            onProgress("Vidy: معرّف المحتوى غير متوفر")
            return
        }

        onProgress("Vidy: فتح صفحة المصدر…")

        val appContext = context.applicationContext
        val mainHandler = Handler(Looper.getMainLooper())
        val capturedPlaylists = ConcurrentHashMap<String, CapturedPlaylist>()

        withTimeoutOrNull(TIMEOUT_MS) {
            suspendCancellableCoroutine<Unit> { continuation ->
                val completed = AtomicBoolean(false)
                var webView: WebView? = null
                var finishRunnable: Runnable? = null

                fun finish() {
                    if (!completed.compareAndSet(false, true)) return
                    finishRunnable?.let { mainHandler.removeCallbacks(it) }
                    val current = webView
                    webView = null
                    mainHandler.post {
                        runCatching { current?.stopLoading() }
                        runCatching { current?.destroy() }
                    }
                    if (continuation.isActive) continuation.resume(Unit)
                }

                fun scheduleFinish() {
                    val runnable = finishRunnable ?: return
                    mainHandler.removeCallbacks(runnable)
                    mainHandler.postDelayed(runnable, FINISH_GRACE_MS)
                }

                finishRunnable = Runnable { finish() }

                continuation.invokeOnCancellation {
                    if (completed.compareAndSet(false, true)) {
                        finishRunnable?.let { mainHandler.removeCallbacks(it) }
                        val current = webView
                        webView = null
                        mainHandler.post {
                            runCatching { current?.stopLoading() }
                            runCatching { current?.destroy() }
                        }
                    }
                }

                mainHandler.post {
                    if (!continuation.isActive) return@post
                    try {
                        CookieManager.getInstance().setAcceptCookie(true)
                        val view = WebView(appContext)
                        webView = view
                        CookieManager.getInstance().setAcceptThirdPartyCookies(view, true)

                        view.settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            mediaPlaybackRequiresUserGesture = false
                            userAgentString = USER_AGENT
                            cacheMode = WebSettings.LOAD_DEFAULT
                            blockNetworkImage = true
                            allowFileAccess = false
                            allowContentAccess = false
                            javaScriptCanOpenWindowsAutomatically = false
                        }

                        view.webViewClient = object : WebViewClient() {
                            override fun shouldInterceptRequest(
                                v: WebView?,
                                request: WebResourceRequest?,
                            ): android.webkit.WebResourceResponse? {
                                val requestUrl = request?.url?.toString() ?: return null
                                if (request.method.equals("GET", ignoreCase = true) &&
                                    isHlsPlaylist(requestUrl)
                                ) {
                                    val headers = request.requestHeaders ?: emptyMap()
                                    capturedPlaylists.putIfAbsent(
                                        requestUrl,
                                        CapturedPlaylist(requestUrl, headers),
                                    )
                                    mainHandler.post { scheduleFinish() }
                                }
                                // Do not intercept/block. Vidy's page must load its own player requests.
                                return null
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                view?.evaluateJavascript(
                                    """(() => {
                                        const videos = Array.from(document.querySelectorAll('video'));
                                        videos.forEach(video => {
                                            video.muted = true;
                                            const result = video.play();
                                            if (result && result.catch) result.catch(() => {});
                                        });
                                        return videos.length;
                                    })();""",
                                    null,
                                )
                                if (capturedPlaylists.isNotEmpty()) scheduleFinish()
                            }
                        }

                        view.loadUrl(page, mapOf("Referer" to REFERER, "Origin" to ORIGIN))
                    } catch (error: Throwable) {
                        Log.e(TAG, "Could not create Vidy WebView", error)
                        finish()
                    }
                }
            }
        }

        if (capturedPlaylists.isEmpty()) {
            Log.w(TAG, "No HLS playlist captured for $page")
            onProgress("Vidy: لم يتم العثور على قائمة تشغيل")
            return
        }

        onProgress("Vidy: قراءة الجودات المتاحة…")

        val captured = capturedPlaylists.values
            .sortedByDescending { qualityFromText(it.url) }
            .take(MAX_LINKS)

        val variants = captured
            .flatMap { expandPlaylist(it) }
            .distinctBy { it.url }
            .sortedByDescending { it.quality }
            .take(MAX_LINKS)

        var emitted = 0
        val emittedUrls = HashSet<String>()
        variants.forEach { variant ->
            if (!isHlsPlaylist(variant.url) || !emittedUrls.add(variant.url)) return@forEach
            val originCapture = captured.firstOrNull { it.url == variant.url } ?: captured.first()
            val headers = buildPlaybackHeaders(variant.url, originCapture.requestHeaders)

            onLink(
                newExtractorLink(
                    source = SOURCE_NAME,
                    name = SOURCE_NAME,
                    url = variant.url,
                    type = ExtractorLinkType.M3U8,
                ) {
                    quality = variant.quality
                    referer = REFERER
                    this.headers = headers
                }
            )
            emitted++
        }

        Log.i(TAG, "Captured $emitted Vidy HLS link(s) for $page")
        onProgress("Vidy: تم استخراج $emitted جودة")
    }
}
