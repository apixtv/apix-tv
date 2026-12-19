package com.apix.app.ui.Home.Movies.data

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * CinemaOS network-capture resolver for the APiX Android app.
 *
 * Flow:
 *  1) Load only https://cinemaos.tech/player/{TMDB_ID} in an attached WebView.
 *  2) Allow CinemaOS to run its own /api/relay/scrape server scan.
 *  3) Capture HLS/DASH manifests and subtitle URLs from WebView requests.
 *  4) Observe scrape responses and resource requests without clicking or starting playback.
 *  5) Wait for the scrape and media/subtitle activity to become quiet.
 *  6) Emit each unique source and subtitle URL with its playback headers.
 *
 * This file does not call CinemaOS private APIs directly, reconstruct signatures,
 * or bypass login / anti-bot checks. It observes the requests made by the page itself.
 */
object CinemaOsWebViewExtractor {
    private const val TAG = "CinemaOsWebView"
    private const val ORIGIN = "https://cinemaos.tech"
    private const val PLAYER_PATH = "/player/"
    private const val CINEMAOS_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/145.0.0.0 Mobile Safari/537.36"

    // Passive capture: allow CinemaOS to finish its automatic server scan, then require
    // a quiet window for both scrape responses and media/subtitle resources.
    private const val MIN_SCAN_MS = 12_000L
    private const val SCAN_QUIET_MS = 8_000L
    private const val MANIFEST_QUIET_MS = 6_000L
    private const val FALLBACK_SCAN_MS = 30_000L
    private const val MAX_SCAN_MS = 120_000L
    /** A manifest is offered live once it has been seen this long without failing. */
    private const val LIVE_EMIT_AFTER_MS = 1_500L
    private const val POLL_MS = 500L
    private val HTTP_URL_PATTERN = Regex("""https?://[^\s"'<>]+""", RegexOption.IGNORE_CASE)

    data class Subtitle(
        val name: String,
        val language: String,
        val url: String,
        val headers: Map<String, String>,
    )

    private enum class MediaKind { HLS, DASH }

    private data class MediaCandidate(
        val url: String,
        val kind: MediaKind,
        val headers: Map<String, String>,
        val firstSeenAt: Long,
    )

    private data class SubtitleCandidate(
        val url: String,
        val language: String,
        val label: String,
        val headers: Map<String, String>,
    )

    private class CaptureState(
        private val playerReferer: String,
        private val onLiveSubtitle: ((SubtitleCandidate) -> Unit)? = null,
    ) {
        val media = ConcurrentHashMap<String, MediaCandidate>()
        val subtitles = ConcurrentHashMap<String, SubtitleCandidate>()
        val emittedSubtitles = ConcurrentHashMap.newKeySet<String>()
        val failedUrls = ConcurrentHashMap.newKeySet<String>()
        val lastScanRequestAt = AtomicLong(0L)
        val lastManifestAt = AtomicLong(0L)
        val scanRequestCount = AtomicInteger(0)
        val requestCount = AtomicInteger(0)
        val defaultUserAgent = AtomicReferenceString("")

        fun observeRequest(url: String, rawHeaders: Map<String, String>?) {
            val now = SystemClock.elapsedRealtime()
            requestCount.incrementAndGet()

            val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return
            val path = uri.path.orEmpty().lowercase(Locale.ROOT)

            if (path == "/api/relay/scrape" || path.endsWith("/api/relay/scrape")) {
                scanRequestCount.incrementAndGet()
                lastScanRequestAt.set(now)
            }

            if (isSegmentUrl(uri)) return

            val headers = LinkedHashMap(normalizeHeaders(rawHeaders.orEmpty()))
            headers.putIfAbsent("Referer", playerReferer)
            when {
                isSubtitleUrl(uri, path) -> {
                    addSubtitle(url, headers, "", "")
                }
                isDashManifest(uri, path) -> {
                    val previous = media.putIfAbsent(
                        url,
                        MediaCandidate(url, MediaKind.DASH, headers, now),
                    )
                    if (previous == null) lastManifestAt.set(now)
                }
                isHlsManifest(uri, path) -> {
                    val previous = media.putIfAbsent(
                        url,
                        MediaCandidate(url, MediaKind.HLS, headers, now),
                    )
                    if (previous == null) lastManifestAt.set(now)
                }
            }
        }

        fun observeScrapeResponse(requestUrl: String, responseBody: String) {
            val requestUri = runCatching { Uri.parse(requestUrl) }.getOrNull() ?: return
            val host = requestUri.host.orEmpty().lowercase(Locale.ROOT)
            if (host != "cinemaos.tech" && host != "www.cinemaos.tech") return
            if (!requestUri.path.orEmpty().endsWith("/api/relay/scrape", ignoreCase = true)) return
            // Mark completion too: a scrape request can remain open while CinemaOS scans.
            lastScanRequestAt.set(SystemClock.elapsedRealtime())
            if (responseBody.isBlank() || responseBody.length > 2_000_000) return

            // The page's scrape endpoint can return source URLs as JSON data without
            // requesting each manifest yet. Normalize JSON-escaped slashes and inspect
            // only URLs that the existing HLS/DASH/subtitle classifiers recognize.
            val normalized = responseBody
                .replace("\\/", "/")
                .replace("&amp;", "&", ignoreCase = true)
            val urls = HTTP_URL_PATTERN.findAll(normalized)
                .map { it.value.trimEnd(',', ';', ')', ']', '}', '.') }
                .filter { it.isNotBlank() }
                .toSet()

            urls.forEach {
                observeRequest(it, mapOf("Referer" to playerReferer, "Origin" to ORIGIN))
            }
            Log.i(TAG, "CinemaOS scrape response parsed: urls=${urls.size}, media=${media.size}, subtitles=${subtitles.size}")
        }

        fun addSubtitle(url: String, rawHeaders: Map<String, String>, lang: String, label: String) {
            if (!isHttpUrl(url)) return
            val old = subtitles[url]
            if (old == null) lastManifestAt.set(SystemClock.elapsedRealtime())
            val detectedLanguage = normalizeLanguage(lang, label, url)
            val chosenLanguage = if (detectedLanguage != "غير محددة") {
                detectedLanguage
            } else {
                old?.language ?: "غير محددة"
            }
            val chosenLabel = label.ifBlank {
                when (chosenLanguage) {
                    "العربية" -> "Arabic"
                    "English" -> "English"
                    else -> "Subtitle"
                }
            }
            if (chosenLanguage != "العربية" && chosenLanguage != "English") return
            val candidate = SubtitleCandidate(
                url = url,
                language = chosenLanguage,
                label = chosenLabel,
                headers = normalizeHeaders(rawHeaders).ifEmpty { old?.headers.orEmpty() },
            )
            subtitles[url] = candidate
            if (emittedSubtitles.add(url)) {
                onLiveSubtitle?.invoke(candidate)
            }
        }

        fun addPerformanceSnapshot(json: JSONObject) {
            val urls = json.optJSONArray("urls") ?: JSONArray()
            for (i in 0 until urls.length()) {
                val url = urls.optString(i).takeIf { it.isNotBlank() } ?: continue
                observeRequest(url, emptyMap())
            }

            val tracks = json.optJSONArray("tracks") ?: JSONArray()
            for (i in 0 until tracks.length()) {
                val item = tracks.optJSONObject(i) ?: continue
                val url = item.optString("src").takeIf { it.isNotBlank() } ?: continue
                addSubtitle(
                    url = url,
                    rawHeaders = emptyMap(),
                    lang = item.optString("lang"),
                    label = item.optString("label"),
                )
            }

            val performanceScrapeCount = json.optInt("scrapeCount", 0)
            if (performanceScrapeCount > scanRequestCount.get()) {
                scanRequestCount.set(performanceScrapeCount)
            }
            // Same-origin Resource Timing exposes responseEnd for /api/relay/scrape.
            // Use the completed response time when it is newer than the observed request start.
            val scrapeEndAge = json.optLong("scrapeEndAgeMs", -1L)
            if (performanceScrapeCount > 0 && scrapeEndAge >= 0L) {
                val completedAt = SystemClock.elapsedRealtime() - scrapeEndAge
                if (completedAt > lastScanRequestAt.get()) lastScanRequestAt.set(completedAt)
            }

            // Resource Timing detects when the latest media/subtitle response ended.
            val mediaEndAge = json.optLong("mediaEndAgeMs", -1L)
            if (mediaEndAge >= 0L) {
                val completedAt = SystemClock.elapsedRealtime() - mediaEndAge
                if (completedAt > lastManifestAt.get()) lastManifestAt.set(completedAt)
            }
        }

        fun markFailed(url: String) {
            failedUrls.add(url)
            media.remove(url)
            subtitles.remove(url)
        }
    }

    private class ScrapeResponseBridge(private val state: CaptureState) {
        @JavascriptInterface
        fun onResponse(url: String?, body: String?) {
            if (url.isNullOrBlank() || body.isNullOrBlank()) return
            state.observeScrapeResponse(url, body)
        }
    }

    /**
     * Entry point follows the resolve(..., onLink, onProgress) convention used by APiX.
     *
     * onSubtitle receives CinemaOS subtitle tracks separately. The caller should pass these
     * to the app's existing subtitle repository/player API during integration.
     */
    suspend fun resolve(
        context: Context,
        item: ApixItem,
        season: Int? = null,
        episode: Int? = null,
        onLink: (ExtractorLink) -> Unit,
        onProgress: (String) -> Unit = {},
        onSubtitle: (Subtitle) -> Unit = {},
        /** Public server label; the default keeps the existing (anime) naming unchanged. */
        serverLabel: (Int) -> String = { n -> "مصدر سيرفري $n" },
    ) {
        // CinemaOS uses /player/{id} for movies and /player/{id}/{season}/{episode} for episodes.
        val mediaId = resolveTmdbId(item)
        require(mediaId > 0) { "CinemaOS: TMDB ID غير متوفر" }

        val activity = context.findActivity()
            ?: throw IllegalStateException("CinemaOS يحتاج Activity فعّال لعرض WebView")
        check(!activity.isFinishing && !activity.isDestroyed) {
            "CinemaOS: Activity غير متاحة"
        }

        val playerUrl = if (season != null && episode != null) {
            "$ORIGIN$PLAYER_PATH$mediaId/$season/$episode"
        } else {
            "$ORIGIN$PLAYER_PATH$mediaId"
        }
        val emitLiveSubtitle: (SubtitleCandidate) -> Unit = { candidate ->
            val languageName = candidate.language
            val subtitleName = when (languageName) {
                "العربية" -> "CinemaOS - العربية"
                "English" -> "CinemaOS - English"
                else -> "CinemaOS - ${candidate.label.ifBlank { "ترجمة" }}"
            }
            onSubtitle(
                Subtitle(
                    name = subtitleName,
                    language = languageName,
                    url = candidate.url,
                    headers = playbackHeaders(candidate.headers, playerUrl, ""),
                )
            )
        }
        val state = CaptureState(playerUrl, emitLiveSubtitle)
        // Servers are offered to the player as soon as each manifest is seen (not only after the
        // whole scan), so CinemaOS shows up in the server list while the page keeps scanning.
        val emittedMedia = ConcurrentHashMap.newKeySet<String>()
        val serverCounter = AtomicInteger(0)
        fun emitMedia(candidate: MediaCandidate, userAgent: String) {
            if (!emittedMedia.add(canonicalManifestKey(candidate.url))) return
            val serverIndex = serverCounter.incrementAndGet()
            val headers = when (candidate.kind) {
                MediaKind.HLS -> hlsPlaybackHeaders(candidate.headers, playerUrl, userAgent)
                MediaKind.DASH -> emptyMap()
            }
            val linkType = when (candidate.kind) {
                MediaKind.HLS -> ExtractorLinkType.M3U8
                MediaKind.DASH -> ExtractorLinkType.DASH
            }
            onLink(
                newExtractorLink(
                    source = serverLabel(serverIndex),
                    name = "Auto",
                    url = candidate.url,
                    type = linkType,
                ) {
                    sourceId = "cinemaos_server_$serverIndex"
                    quality = candidateMaxQuality(candidate)
                    referer = headers["Referer"].orEmpty()
                    this.headers = headers
                }
            )
        }

        onProgress("CinemaOS: فتح المشغّل...")

        val captured = withTimeout(MAX_SCAN_MS + 15_000L) {
            withContext(Dispatchers.Main.immediate) {
                val contentRoot = activity.findViewById<ViewGroup>(android.R.id.content)
                    ?: throw IllegalStateException("CinemaOS: لم يتم العثور على واجهة Activity")

                // A full-size, almost transparent attached WebView keeps Chromium's real
                // viewport and media pipeline active without replacing the APiX screen.
                // Touches and remote focus pass straight through to the APiX screen below:
                // without this the invisible page swallowed every tap (download screen,
                // player controls) until the CinemaOS scan finished.
                val holder = object : FrameLayout(activity) {
                    override fun dispatchTouchEvent(ev: android.view.MotionEvent?): Boolean = false
                    override fun onInterceptTouchEvent(ev: android.view.MotionEvent?): Boolean = false
                    override fun dispatchGenericMotionEvent(event: android.view.MotionEvent?): Boolean = false
                }.apply {
                    setBackgroundColor(Color.BLACK)
                    alpha = 0.004f
                    isClickable = false
                    isFocusable = false
                    isFocusableInTouchMode = false
                    descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                }
                val webView = WebView(activity).apply {
                    isFocusable = false
                    isFocusableInTouchMode = false
                }
                webView.addJavascriptInterface(ScrapeResponseBridge(state), "APiXCinemaCapture")
                holder.addView(
                    webView,
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    ),
                )
                contentRoot.addView(
                    holder,
                    ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    ),
                )

                configureWebView(webView, state)

                try {
                    webView.loadUrl(playerUrl)
                    onProgress("CinemaOS: انتظار فحص السيرفرات الداخلي...")

                    val scanStart = SystemClock.elapsedRealtime()

                    while (true) {
                        delay(POLL_MS)
                        // Observe the page's own scrape responses; do not interact with its player.
                        webView.evaluateJavascript(CAPTURE_RESPONSE_SCRIPT, null)
                        evaluateSnapshot(webView)?.let(state::addPerformanceSnapshot)

                        val now = SystemClock.elapsedRealtime()
                        state.media.values
                            .filter { !state.failedUrls.contains(it.url) && now - it.firstSeenAt >= LIVE_EMIT_AFTER_MS }
                            .sortedBy { it.firstSeenAt }
                            .forEach { emitMedia(it, state.defaultUserAgent.get()) }
                        val elapsed = now - scanStart
                        val lastScan = state.lastScanRequestAt.get()
                        val lastManifest = state.lastManifestAt.get()
                        val scanObserved = state.scanRequestCount.get() > 0
                        val scanQuiet = scanObserved && lastScan > 0L &&
                            now - lastScan >= SCAN_QUIET_MS
                        val manifestQuiet = lastManifest == 0L ||
                            now - lastManifest >= MANIFEST_QUIET_MS
                        val fallbackReady = !scanObserved &&
                            elapsed >= FALLBACK_SCAN_MS && manifestQuiet

                        if (elapsed >= MIN_SCAN_MS && manifestQuiet &&
                            (scanQuiet || fallbackReady)
                        ) {
                            onProgress("CinemaOS: توقفت تدفقات المصادر، إنهاء الالتقاط...")
                            evaluateSnapshot(webView)?.let(state::addPerformanceSnapshot)
                            break
                        }

                        if (elapsed >= MAX_SCAN_MS) {
                            onProgress("CinemaOS: انتهت مهلة الالتقاط، إرسال الروابط التي تم رصدها...")
                            evaluateSnapshot(webView)?.let(state::addPerformanceSnapshot)
                            break
                        }
                    }
                } finally {
                    runCatching { webView.stopLoading() }
                    runCatching { (webView.parent as? ViewGroup)?.removeView(webView) }
                    runCatching { contentRoot.removeView(holder) }
                    runCatching { webView.removeAllViews() }
                    runCatching { webView.destroy() }
                }
            }
            state
        }

        val mediaCandidates = captured.media.values
            .filterNot { captured.failedUrls.contains(it.url) }
            // Rule A: MPD manifests first (Server 1)
            // Rule B: Multi-quality HLS sorted by highest quality (4K, 1080p, 720p)
            // Rule C: Single-quality mirrors placed at the end, sorted by quality
            .sortedWith(
                compareBy<MediaCandidate> { candidate ->
                    when {
                        isMpd(candidate) -> 0
                        !isSingleQuality(candidate) -> 1
                        else -> 2
                    }
                }.thenByDescending { candidate ->
                    candidateMaxQuality(candidate)
                }.thenBy { candidate ->
                    candidate.firstSeenAt
                }
            )
            .distinctBy { canonicalManifestKey(it.url) }

        val subtitleCandidates = captured.subtitles.values
            .filterNot { captured.failedUrls.contains(it.url) }
            .filter { it.language == "العربية" || it.language == "English" }
            .sortedBy { it.url }
            .distinctBy { it.url }

        if (mediaCandidates.isEmpty()) {
            onProgress(
                "CinemaOS: لم يتم التقاط روابط تشغيل. " +
                    "طلبات الشبكة=${captured.requestCount.get()}، " +
                    "طلبات الفحص=${captured.scanRequestCount.get()}"
            )
            return
        }

        mediaCandidates.forEach { candidate -> emitMedia(candidate, captured.defaultUserAgent.get()) }

        subtitleCandidates.forEach { candidate ->
            if (captured.emittedSubtitles.add(candidate.url)) {
                val languageName = candidate.language
                val subtitleName = when (languageName) {
                    "العربية" -> "CinemaOS - العربية"
                    "English" -> "CinemaOS - English"
                    else -> "CinemaOS - ${candidate.label.ifBlank { "ترجمة" }}"
                }
                onSubtitle(
                    Subtitle(
                        name = subtitleName,
                        language = languageName,
                        url = candidate.url,
                        headers = playbackHeaders(candidate.headers, playerUrl, captured.defaultUserAgent.get()),
                    )
                )
            }
        }

        val languageSummary = subtitleCandidates
            .map { it.language }
            .distinct()
            .joinToString("، ")
            .ifBlank { "لا توجد روابط ترجمة مرصودة" }

        onProgress(
            "CinemaOS: تم التقاط ${mediaCandidates.size} مصدر، " +
                "${subtitleCandidates.size} ترجمة ($languageSummary)"
        )
        Log.i(
            TAG,
            "Capture completed: sources=${mediaCandidates.size}, " +
                "subtitles=${subtitleCandidates.size}, requests=${captured.requestCount.get()}"
        )
    }

    private fun configureWebView(webView: WebView, state: CaptureState) {
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                setAcceptThirdPartyCookies(webView, true)
            }
        }

        webView.setBackgroundColor(Color.BLACK)
        webView.isVerticalScrollBarEnabled = false
        webView.isHorizontalScrollBarEnabled = false
        webView.overScrollMode = View.OVER_SCROLL_NEVER
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            loadsImagesAutomatically = true
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            mediaPlaybackRequiresUserGesture = true
            cacheMode = WebSettings.LOAD_DEFAULT
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            userAgentString = CINEMAOS_USER_AGENT
        }
        state.defaultUserAgent.set(webView.settings.userAgentString)
        webView.isClickable = false
        webView.isFocusable = false
        webView.isFocusableInTouchMode = false

        webView.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest) {
                request.deny()
            }

            override fun onGeolocationPermissionsShowPrompt(
                origin: String?,
                callback: android.webkit.GeolocationPermissions.Callback?,
            ) {
                callback?.invoke(origin, false, false)
            }
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest,
            ): Boolean {
                // External URLs may load as iframe/media resources, but never replace the
                // CinemaOS top-level player document with an ad or another page.
                if (!request.isForMainFrame) return false
                return !isAllowedPlayerNavigation(request.url)
            }

            @Deprecated("Deprecated in Android API")
            override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean {
                if (url.isNullOrBlank()) return true
                val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return true
                return !isAllowedPlayerNavigation(uri)
            }

            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest,
            ): WebResourceResponse? {
                state.observeRequest(
                    request.url.toString(),
                    request.requestHeaders.orEmpty(),
                )
                return null // Let Chromium perform the original request unchanged.
            }

            @Deprecated("Deprecated in Android API")
            override fun shouldInterceptRequest(
                view: WebView?,
                url: String?,
            ): WebResourceResponse? {
                if (!url.isNullOrBlank()) state.observeRequest(url, emptyMap())
                return null
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                // Install response capture early; the scrape response may contain URLs not requested as manifests.
                view?.evaluateJavascript(CAPTURE_RESPONSE_SCRIPT, null)
                super.onPageFinished(view, url)
            }

            override fun onReceivedHttpError(
                view: WebView?,
                request: WebResourceRequest,
                errorResponse: WebResourceResponse,
            ) {
                if (errorResponse.statusCode >= 400) {
                    state.markFailed(request.url.toString())
                }
                super.onReceivedHttpError(view, request, errorResponse)
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest,
                error: WebResourceError,
            ) {
                if (request.isForMainFrame) {
                    Log.w(TAG, "CinemaOS page load error: ${error.description}")
                }
                // ERR_ABORTED can be a normal player/server switch; keep observed URLs.
                super.onReceivedError(view, request, error)
            }
        }
    }

    private suspend fun evaluateSnapshot(webView: WebView): JSONObject? {
        return kotlinx.coroutines.suspendCancellableCoroutine { continuation ->
            runCatching {
                webView.evaluateJavascript(SNAPSHOT_SCRIPT) { value ->
                    if (!continuation.isActive) return@evaluateJavascript
                    val parsed = runCatching {
                        val token = JSONTokener(value ?: "null").nextValue()
                        when (token) {
                            is JSONObject -> token
                            is String -> JSONObject(token)
                            else -> null
                        }
                    }.getOrNull()
                    continuation.resume(parsed, onCancellation = null)
                }
            }.onFailure {
                if (continuation.isActive) continuation.resume(null, onCancellation = null)
            }
        }
    }

    private fun isAllowedPlayerNavigation(uri: Uri): Boolean {
        val host = uri.host.orEmpty().lowercase(Locale.ROOT)
        val path = uri.path.orEmpty()
        return uri.scheme.equals("https", true) &&
            host == "cinemaos.tech" &&
            path.startsWith(PLAYER_PATH)
    }

    private fun isImageOrStaticExtension(path: String): Boolean {
        val clean = path.substringBefore('?').substringBefore('#').lowercase(Locale.ROOT)
        return clean.endsWithAny(
            ".png", ".jpg", ".jpeg", ".webp", ".gif", ".svg", ".ico",
            ".bmp", ".tiff", ".css", ".js", ".map", ".woff", ".woff2", ".ttf"
        )
    }

    private fun isDashManifest(uri: Uri, path: String): Boolean {
        if (isImageOrStaticExtension(path)) return false
        val clean = path.substringBefore('?').substringBefore('#').lowercase(Locale.ROOT)
        val host = uri.host.orEmpty().lowercase(Locale.ROOT)
        return clean.endsWith(".mpd") ||
            clean.contains("/manifest.mpd") ||
            // CinemaOS's Holly DASH proxy can serve a DASH document from /p/{token}
            // without an .mpd suffix. The HAR showed this endpoint as application/dash+xml.
            (host.contains("mpddash") && clean.startsWith("/p/"))
    }

    private fun isHlsManifest(uri: Uri, path: String): Boolean {
        val clean = path.substringBefore('?').substringBefore('#').lowercase(Locale.ROOT)
        val host = uri.host.orEmpty().lowercase(Locale.ROOT)

        // Some CinemaOS HLS mirrors disguise a playlist URL with a .m3u8.png suffix.
        if (clean.endsWith(".m3u8.png")) return true
        if (isImageOrStaticExtension(clean)) return false

        return clean.endsWith(".m3u8") ||
            clean.contains("/m3u8-proxy") ||
            clean.contains("/playlist/") ||
            clean.endsWith("/api/hlsproxy") ||
            // Holly's HLS proxy uses /p/{encoded-referrer}/{base64-playlist} without an extension.
            (host == "holly.cinemaos.in" && clean.startsWith("/p/"))
    }

    private fun isSubtitleUrl(uri: Uri, path: String): Boolean {
        if (path.endsWithAny(".srt", ".vtt", ".ass", ".ssa", ".ttml", ".dfxp")) return true
        return path.contains("/subtitle/") || path.contains("/subtitles/") ||
            path.contains("/caption/") || path.contains("/captions/") ||
            uri.getQueryParameter("type").orEmpty().contains("subtitle", true)
    }

    private fun isHttpUrl(value: String): Boolean = runCatching {
        val uri = Uri.parse(value)
        (uri.scheme == "https" || uri.scheme == "http") && !uri.host.isNullOrBlank()
    }.getOrDefault(false)

    private fun isSegmentUrl(uri: Uri): Boolean {
        val path = uri.path.orEmpty().lowercase(Locale.ROOT)
        val proxied = uri.getQueryParameter("url")
        val innerPath = proxied?.let { runCatching { Uri.parse(it).path.orEmpty().lowercase(Locale.ROOT) }.getOrDefault("") }.orEmpty()
        fun segment(candidate: String): Boolean =
            candidate.endsWithAny(".ts", ".m4s", ".m4a", ".m4v", ".cmfv", ".cmfa") ||
                candidate.contains("chunk-stream") || candidate.contains("init-stream") ||
                candidate.contains("/segment/") || candidate.contains("/segments/") ||
                Regex("(?:^|[/_-])seg(?:ment)?[-_]?\\d+", RegexOption.IGNORE_CASE).containsMatchIn(candidate)
        return segment(path) || segment(innerPath)
    }

    private fun canonicalManifestKey(url: String): String {
        val uri = Uri.parse(url)
        var path = uri.path.orEmpty().lowercase(Locale.ROOT)
        // These CinemaOS HLS paths may represent different quality renditions of the same
        // underlying stream. Collapse only the quality folder; keep source IDs and tokens.
        path = path.replace(Regex("/(2160|1440|1080|720|576|540|480|360|240)p?/"), "/{quality}/")
        path = path.replace("/hls_mps/", "/hls/")
        val query = uri.encodedQuery.orEmpty()
        return buildString {
            append(uri.scheme.orEmpty()).append("://")
            append(uri.host.orEmpty()).append(path)
            if (query.isNotBlank()) append('?').append(query)
        }
    }

    private fun normalizeHeaders(headers: Map<String, String>): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        headers.forEach { (key, value) ->
            if (key.isNotBlank() && value.isNotBlank()) {
                val canonicalName = when (key.lowercase(Locale.ROOT)) {
                    "user-agent" -> "User-Agent"
                    "referer" -> "Referer"
                    "origin" -> "Origin"
                    "accept" -> "Accept"
                    "cookie" -> "Cookie"
                    else -> key
                }
                result[canonicalName] = value
            }
        }
        return result
    }

    private fun hlsPlaybackHeaders(
        source: Map<String, String>,
        playerReferer: String,
        userAgent: String = "",
    ): Map<String, String> {
        val headers = LinkedHashMap(normalizeHeaders(source))
        headers["Origin"] = ORIGIN
        headers["Referer"] = playerReferer
        headers.putIfAbsent("User-Agent", userAgent.ifBlank { defaultUserAgent() })
        return headers
    }

    private fun playbackHeaders(
        source: Map<String, String>,
        playerReferer: String,
        userAgent: String = "",
    ): Map<String, String> {
        val headers = LinkedHashMap(normalizeHeaders(source))
        headers.putIfAbsent("User-Agent", userAgent.ifBlank { defaultUserAgent() })
        headers.putIfAbsent("Origin", ORIGIN)
        headers["Referer"] = playerReferer
        return headers
    }

    private fun defaultUserAgent(): String =
        "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

    private fun normalizeLanguage(lang: String, label: String, url: String): String {
        val value = "$lang $label $url".lowercase(Locale.ROOT)
        return when {
            Regex("(^|[^a-z])(ar|ara|arabic)([^a-z]|$)").containsMatchIn(value) ||
                value.contains("العربية") -> "العربية"
            Regex("(^|[^a-z])(en|eng|english)([^a-z]|$)").containsMatchIn(value) -> "English"
            else -> "غير محددة"
        }
    }


    private fun isMpd(candidate: MediaCandidate): Boolean {
        if (candidate.kind == MediaKind.DASH) return true
        val clean = candidate.url.substringBefore('?').substringBefore('#').lowercase(Locale.ROOT)
        return clean.endsWith(".mpd") || clean.contains("/manifest.mpd") || clean.contains("mpddash")
    }

    private fun isSingleQuality(candidate: MediaCandidate): Boolean {
        if (isMpd(candidate)) return false
        val clean = candidate.url.substringBefore('?').substringBefore('#').lowercase(Locale.ROOT)
        if (clean.contains("master") || clean.contains("playlist.m3u8") || clean.contains("/manifest")) {
            return false
        }
        val singleResPattern = Regex("(?:^|[/_.-])(4320|2160|1440|1080|720|576|540|480|360)p?(?:[/_.-]|$)", RegexOption.IGNORE_CASE)
        return singleResPattern.containsMatchIn(clean)
    }

    private fun candidateMaxQuality(candidate: MediaCandidate): Int {
        val q = guessQuality(candidate.url)
        if (q > 0) return q
        val urlLower = candidate.url.lowercase(Locale.ROOT)
        return when {
            urlLower.contains("4k") || urlLower.contains("2160") -> 2160
            urlLower.contains("1440") || urlLower.contains("2k") -> 1440
            urlLower.contains("1080") || urlLower.contains("fhd") -> 1080
            urlLower.contains("720") || urlLower.contains("hd") -> 720
            isMpd(candidate) -> 2160
            else -> 1080
        }
    }

    private fun guessQuality(url: String): Int {
        val match = Regex(
            "(?:^|[/_\\-])(4320|2160|1440|1080|720|576|540|480|360)(?:p)?(?:[/_.?\\-&]|$)",
            RegexOption.IGNORE_CASE,
        ).find(url)
        return match?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
    }

    private fun resolveTmdbId(item: ApixItem): Int {
        if (item.tmdbId > 0) return item.tmdbId
        return item.id.substringAfterLast('_')
            .substringAfterLast(':')
            .filter(Char::isDigit)
            .toIntOrNull()
            ?.takeIf { it > 0 }
            ?: 0
    }

    private fun Context.findActivity(): Activity? {
        var current: Context = this
        while (current is ContextWrapper) {
            if (current is Activity) return current
            val base = current.baseContext
            if (base === current) break
            current = base
        }
        return current as? Activity
    }

    private fun String.endsWithAny(vararg suffixes: String): Boolean =
        suffixes.any { endsWith(it, ignoreCase = true) }

    private class AtomicReferenceString(initial: String) {
        @Volatile private var value: String = initial
        fun set(next: String) { value = next }
        fun get(): String = value
    }

    private const val CAPTURE_RESPONSE_SCRIPT = """
        (function () {
          try {
            function send(url, body) {
              try {
                if (!url || !body || String(url).indexOf('/api/relay/scrape') < 0) return;
                var bridge = window.APiXCinemaCapture;
                if (bridge && typeof bridge.onResponse === 'function') {
                  var absoluteUrl = String(url);
                  try { absoluteUrl = new URL(absoluteUrl, window.location.href).href; } catch (_) {}
                  bridge.onResponse(absoluteUrl, String(body).slice(0, 1800000));
                }
              } catch (_) {}
            }

            if (typeof window.fetch === 'function' && !window.__apixFetchCaptureInstalled) {
              var originalFetch = window.fetch;
              window.fetch = function (input, init) {
                var url = typeof input === 'string' ? input : (input && input.url) || '';
                var promise = originalFetch.apply(this, arguments);
                if (String(url).indexOf('/api/relay/scrape') >= 0) {
                  promise.then(function (response) {
                    try {
                      response.clone().text().then(function (body) { send(url, body); }).catch(function () {});
                    } catch (_) {}
                  }).catch(function () {});
                }
                return promise;
              };
              window.__apixFetchCaptureInstalled = true;
            }

            if (window.XMLHttpRequest && !XMLHttpRequest.prototype.__apixCaptureInstalled) {
              var originalOpen = XMLHttpRequest.prototype.open;
              var originalSend = XMLHttpRequest.prototype.send;
              XMLHttpRequest.prototype.open = function (method, url) {
                this.__apixCaptureUrl = String(url || '');
                return originalOpen.apply(this, arguments);
              };
              XMLHttpRequest.prototype.send = function () {
                var xhr = this;
                if (xhr.__apixCaptureUrl && xhr.__apixCaptureUrl.indexOf('/api/relay/scrape') >= 0) {
                  xhr.addEventListener('load', function () {
                    try {
                      var body = xhr.responseType === 'json'
                        ? JSON.stringify(xhr.response)
                        : xhr.responseText;
                      send(xhr.__apixCaptureUrl, body);
                    } catch (_) {}
                  });
                }
                return originalSend.apply(this, arguments);
              };
              XMLHttpRequest.prototype.__apixCaptureInstalled = true;
            }
            return true;
          } catch (_) {
            return false;
          }
        })();
    """

    private const val SNAPSHOT_SCRIPT = """
        (function () {
          try {
            var resources = performance.getEntriesByType('resource') || [];
            var urls = [];
            var scrapeCount = 0;
            var lastScrapeEnd = 0;
            var lastMediaEnd = 0;
            resources.forEach(function (r) {
              var u = r.name || '';
              var parsedUrl = null;
              try { parsedUrl = new URL(u); } catch (_) {}
              var host = parsedUrl ? parsedUrl.hostname.toLowerCase() : '';
              var path = parsedUrl ? parsedUrl.pathname.toLowerCase() : '';
              var hollyDashProxy = host.indexOf('mpddash') >= 0 && path.indexOf('/p/') === 0;
              var hollyHlsProxy = host === 'holly.cinemaos.in' && path.indexOf('/p/') === 0;
              var isMediaOrSubtitle =
                /\.m3u8(?:$|[?#.])/i.test(u) || /\.mpd(?:$|[?#])/i.test(u) ||
                /\.m3u8\.png(?:$|[?#])/i.test(u) ||
                /m3u8-proxy|\/api\/hlsproxy/i.test(u) ||
                hollyDashProxy || hollyHlsProxy ||
                /\.(srt|vtt|ass|ssa|ttml|dfxp)(?:$|[?#])/i.test(u) ||
                /\/subtitle\/|\/subtitles\/|\/caption\//i.test(u);
              if (isMediaOrSubtitle) {
                urls.push(u);
                if (r.responseEnd > lastMediaEnd) lastMediaEnd = r.responseEnd;
              }
              if (/\/api\/relay\/scrape(?:\?|$)/i.test(u)) {
                scrapeCount++;
                if (r.responseEnd > lastScrapeEnd) lastScrapeEnd = r.responseEnd;
              }
            });
            var tracks = [];
            document.querySelectorAll('video track, audio track').forEach(function (t) {
              tracks.push({
                src: t.src || t.getAttribute('src') || '',
                lang: t.srclang || (t.track && t.track.language) || '',
                label: t.label || ''
              });
            });
            var videos = [];
            document.querySelectorAll('video').forEach(function (v) {
              if (v.currentSrc) videos.push(v.currentSrc);
              else if (v.src) videos.push(v.src);
            });
            urls = urls.concat(videos);
            return JSON.stringify({
              urls: urls,
              tracks: tracks,
              scrapeCount: scrapeCount,
              scrapeEndAgeMs: lastScrapeEnd > 0 ? Math.max(0, performance.now() - lastScrapeEnd) : -1,
              mediaEndAgeMs: lastMediaEnd > 0 ? Math.max(0, performance.now() - lastMediaEnd) : -1,
              title: document.title || '',
              readyState: document.readyState
            });
          } catch (e) {
            return JSON.stringify({ urls: [], tracks: [], scrapeCount: 0, error: String(e) });
          }
        })();
    """
}
