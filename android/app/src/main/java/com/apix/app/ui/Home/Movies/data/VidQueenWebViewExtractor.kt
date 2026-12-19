package com.apix.app.ui.Home.Movies.data

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Color
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicLong

/**
 * VidQueen (https://vidqueen.st) — main movie/series source 3.
 *
 * Opens the real embed page in a hidden, extraction-only WebView and lets the site perform its
 * own requests (its session, its checks). Nothing about the site's API is guessed:
 *  - A document-start script observes the page's own fetch/XHR responses from
 *    q.vidgold.vip `/movie?…&mode=json` and `/tv?…&mode=json` (shouldInterceptRequest only sees
 *    URLs, never response bodies). The original request is untouched: only a clone is read.
 *  - shouldInterceptRequest additionally records manifests the page's player requests.
 *  - Playable links (HLS/DASH manifests) go to the APiX player; init/media segments, `/api`
 *    resource URLs, thumbnail VTTs and inline `manifest` text are never offered as servers.
 *  - Every subtitle in `subtitles[]` is passed on (all Arabic copies kept, deduped by file URL).
 *
 * Separate from CinemaOS, VixSrc and the MovieEngine3 Worker path. Not used for anime.
 */
object VidQueenWebViewExtractor {
    private const val TAG = "VidQueen"
    const val ORIGIN = "https://vidqueen.st"
    const val SOURCE_NAME = "سيرفر الأساسي 3"
    const val SOURCE_ID = "vidqueen_server3"
    private const val BRIDGE = "APiXVidQueen"

    private const val PAGE_TIMEOUT_MS = 20_000L
    private const val QUIET_AFTER_SOURCE_MS = 1_500L
    private const val NO_API_FALLBACK_MS = 9_000L
    private const val POLL_MS = 250L

    /** One capture at a time: never stack hidden WebViews. */
    private val captureLock = Mutex()

    suspend fun resolve(
        context: Context,
        tmdbId: Int,
        season: Int?,
        episode: Int?,
        onLink: (ExtractorLink) -> Unit,
        onSubtitle: (SubtitleData) -> Unit,
        onProgress: (String) -> Unit = {},
    ) {
        val embedUrl = VidQueenParser.embedUrl(tmdbId, season, episode)
            ?: run { Log.i(TAG, "[Embed] invalid ids tmdb=$tmdbId s=$season e=$episode"); return }
        val activity = context.findActivity()
            ?: throw IllegalStateException("VidQueen يحتاج Activity فعّالة")
        if (activity.isFinishing || activity.isDestroyed) return

        captureLock.withLock {
            withTimeout(PAGE_TIMEOUT_MS + 8_000L) {
                withContext(Dispatchers.Main.immediate) {
                    capture(activity, embedUrl, tmdbId, season, episode, onLink, onSubtitle, onProgress)
                }
            }
        }
    }

    private class State {
        val apiBodies = ConcurrentLinkedQueue<Pair<String, String>>()
        // Insertion-ordered: "first observed" must really be the first request.
        val apiUrls: MutableSet<String> = Collections.synchronizedSet(LinkedHashSet())
        val manifestUrls: MutableSet<String> = Collections.synchronizedSet(LinkedHashSet())
        val lastApiAt = AtomicLong(0L)
        val firstSourceAt = AtomicLong(0L)
    }

    private class Bridge(private val state: State) {
        @JavascriptInterface
        fun onApi(url: String?, body: String?) {
            if (url.isNullOrBlank() || body.isNullOrBlank() || body.length > 3_000_000) return
            if (!VidQueenParser.isApiResponseUrl(url)) return
            state.apiBodies.add(url to body)
            state.lastApiAt.set(SystemClock.elapsedRealtime())
        }
    }

    private suspend fun capture(
        activity: Activity,
        embedUrl: String,
        tmdbId: Int,
        season: Int?,
        episode: Int?,
        onLink: (ExtractorLink) -> Unit,
        onSubtitle: (SubtitleData) -> Unit,
        onProgress: (String) -> Unit,
    ) {
        val contentRoot = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        val state = State()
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
        val webView = WebView(activity).apply { isFocusable = false; isFocusableInTouchMode = false }
        webView.addJavascriptInterface(Bridge(state), BRIDGE)
        holder.addView(webView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        contentRoot.addView(holder, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val documentStart = runCatching {
            WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
        }.getOrDefault(false)
        configure(webView, state, injectOnPageStart = !documentStart)
        if (documentStart) {
            runCatching { WebViewCompat.addDocumentStartJavaScript(webView, HOOK_SCRIPT, setOf("*")) }
        }

        val emittedUrls = HashSet<String>()
        val emittedSubs = HashSet<String>()
        var parsedBodies = 0
        var subtitleFallbackTried = false
        var apiFallbackTried = false
        val userAgent = webView.settings.userAgentString.orEmpty()
        val headers = playbackHeaders(userAgent)

        fun emitSource(url: String, name: String, quality: Int, dash: Boolean) {
            if (!emittedUrls.add(url)) return
            state.firstSourceAt.compareAndSet(0L, SystemClock.elapsedRealtime())
            onLink(newExtractorLink(
                source = SOURCE_NAME,
                name = name,
                url = url,
                type = if (dash) ExtractorLinkType.DASH else ExtractorLinkType.M3U8,
            ) {
                sourceId = SOURCE_ID
                this.quality = quality
                referer = "$ORIGIN/"
                this.headers = headers
            })
        }

        fun drain() {
            while (true) {
                val (url, body) = state.apiBodies.poll() ?: break
                val json = runCatching { JSONObject(body) }.getOrNull() ?: continue
                val parsed = VidQueenParser.parseResponse(json, tmdbId) ?: run {
                    Log.i(TAG, "[JSON] ignored response for another title"); continue
                }
                parsedBodies++
                Log.i(TAG, "[JSON] code=${VidQueenParser.sourceCode(url) ?: "-"} sources=${parsed.sources.size} " +
                    "inlineManifests=${parsed.inlineManifestCount} subtitles=${parsed.subtitles.size} " +
                    "arabic=${parsed.subtitles.count { it.languageCode == "ar" }}")
                parsed.sources.forEach { source ->
                    emitSource(
                        url = source.url,
                        name = if (source.quality > 0) "${source.quality}p" else "Auto",
                        quality = source.quality,
                        dash = source.kind == VidQueenParser.UrlKind.DASH,
                    )
                }
                parsed.subtitles.forEach { sub ->
                    if (!emittedSubs.add(sub.url)) return@forEach
                    onSubtitle(SubtitleData(
                        originalName = "VidQueen - ${sub.label}",
                        // The player labels every Arabic/English track "عربي"/"انكليزي"; the
                        // suffix keeps Arabic, Arabic2, Arabic3… distinguishable.
                        nameSuffix = if (sub.languageCode == "ar" || sub.languageCode == "en") "(${sub.label})" else "",
                        url = sub.url,
                        mimeType = sub.mimeType,
                        headers = headers,
                        languageCode = sub.languageCode,
                        source = "internal",
                    ))
                }
            }
        }

        try {
            onProgress("VidQueen: فتح الصفحة…")
            Log.i(TAG, "[Embed] ${if (season != null) "tv" else "movie"} tmdb=$tmdbId s=${season ?: "-"} e=${episode ?: "-"} documentStart=$documentStart")
            webView.loadUrl(embedUrl)
            val started = SystemClock.elapsedRealtime()
            while (true) {
                delay(POLL_MS)
                drain()
                val now = SystemClock.elapsedRealtime()
                val elapsed = now - started
                // A manifest seen in the page's own player traffic, if no JSON body was captured.
                // Only the first one: later ones are usually its child renditions.
                if (emittedUrls.isEmpty() && elapsed > NO_API_FALLBACK_MS) {
                    synchronized(state.manifestUrls) { state.manifestUrls.firstOrNull() }?.let { url ->
                        emitSource(url, "Auto", 0, VidQueenParser.classify(url) == VidQueenParser.UrlKind.DASH)
                    }
                }
                // API URLs observed but bodies not captured (hook unavailable): repeat the same
                // requests from inside the page, exactly as its own code issued them.
                if (!apiFallbackTried && parsedBodies == 0 && elapsed > NO_API_FALLBACK_MS) {
                    val observed = synchronized(state.apiUrls) { state.apiUrls.take(8) }
                    if (observed.isNotEmpty()) {
                        apiFallbackTried = true
                        Log.i(TAG, "[Hook] no body captured; refetching ${observed.size} observed API request(s) in page")
                        observed.forEach { webView.evaluateJavascript(refetchScript(it), null) }
                    }
                }
                // A playable source but no subtitles yet: the site's other source codes carry the
                // subtitle list. Request one once from inside the page.
                val firstSource = state.firstSourceAt.get()
                if (!subtitleFallbackTried && firstSource > 0 && emittedSubs.isEmpty() &&
                    now - firstSource > QUIET_AFTER_SOURCE_MS) {
                    subtitleFallbackTried = true
                    synchronized(state.apiUrls) { state.apiUrls.firstOrNull() }
                        ?.let { VidQueenParser.withSourceCode(it, "s2") }
                        ?.let { webView.evaluateJavascript(refetchScript(it), null) }
                }
                val quietSince = maxOf(state.lastApiAt.get(), firstSource)
                if (firstSource > 0 && (emittedSubs.isNotEmpty() || subtitleFallbackTried) &&
                    now - quietSince >= QUIET_AFTER_SOURCE_MS) break
                if (elapsed >= PAGE_TIMEOUT_MS) break
            }
            drain()
            Log.i(TAG, "[Result] links=${emittedUrls.size} subtitles=${emittedSubs.size} apiResponses=$parsedBodies")
            onProgress(if (emittedUrls.isEmpty()) "VidQueen: لم يتم العثور على مصدر" else "VidQueen: ${emittedUrls.size} مصدر، ${emittedSubs.size} ترجمة")
        } finally {
            runCatching { webView.stopLoading() }
            runCatching { webView.loadUrl("about:blank") }
            runCatching { webView.removeJavascriptInterface(BRIDGE) }
            runCatching { holder.removeView(webView) }
            runCatching { contentRoot.removeView(holder) }
            runCatching { webView.removeAllViews() }
            runCatching { webView.destroy() }
        }
    }

    private fun configure(webView: WebView, state: State, injectOnPageStart: Boolean) {
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(webView, true)
        }
        webView.setBackgroundColor(Color.BLACK)
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            mediaPlaybackRequiresUserGesture = true
            cacheMode = WebSettings.LOAD_DEFAULT
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        }
        webView.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest) = request.deny()
        }
        webView.webViewClient = object : WebViewClient() {
            // The embed page loads ad scripts that redirect the top document (observed live).
            // The top document may only stay on vidqueen.st.
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest): Boolean {
                if (!request.isForMainFrame) return false
                return !isVidQueenHost(request.url?.host)
            }

            @Deprecated("Deprecated in Android API")
            override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean {
                val host = runCatching { URI(url.orEmpty()).host }.getOrNull()
                return !isVidQueenHost(host)
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                if (injectOnPageStart) view?.evaluateJavascript(HOOK_SCRIPT, null)
                super.onPageStarted(view, url, favicon)
            }

            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest): WebResourceResponse? {
                val url = request.url?.toString().orEmpty()
                when {
                    VidQueenParser.isApiResponseUrl(url) -> state.apiUrls.add(url)
                    VidQueenParser.isPlayableManifest(url) -> state.manifestUrls.add(url)
                }
                return null // Chromium performs the original request unchanged.
            }
        }
    }

    private fun isVidQueenHost(host: String?): Boolean {
        val h = host?.lowercase(Locale.ROOT).orEmpty()
        return h == "vidqueen.st" || h.endsWith(".vidqueen.st")
    }

    private fun playbackHeaders(userAgent: String): Map<String, String> = buildMap {
        if (userAgent.isNotBlank()) put("User-Agent", userAgent)
        put("Referer", "$ORIGIN/")
        put("Origin", ORIGIN)
    }

    private fun refetchScript(url: String): String {
        val quoted = JSONObject.quote(url)
        return """(function(){try{fetch($quoted,{credentials:'omit'}).then(function(r){return r.text()})
            .then(function(t){try{window.$BRIDGE.onApi($quoted,t)}catch(e){}}).catch(function(){});}catch(e){}})();"""
    }

    /**
     * Observes response bodies of the page's own source-API calls (clone only) and keeps media
     * silent. window.open is disabled so ad pop-ups cannot open new windows.
     */
    private val HOOK_SCRIPT = """
        (function(){
          if (window.__apixVq) return; window.__apixVq = true;
          var api = /^https:\/\/([^\/]+\.)?vidgold\.(vip|net)\/(movie|tv)\?/i;
          function post(u, t){ try { if (api.test(u) && /[?&]mode=json/.test(u)) window.$BRIDGE.onApi(u, t); } catch(e){} }
          try { window.open = function(){ return null; }; } catch(e){}
          try {
            var of = window.fetch;
            if (of) window.fetch = function(input, init){
              var p = of.apply(this, arguments);
              try {
                var u = (typeof input === 'string') ? input : (input && input.url) || '';
                u = new URL(u, location.href).href;
                if (api.test(u)) p.then(function(r){ try { r.clone().text().then(function(t){ post(u, t); }); } catch(e){} }).catch(function(){});
              } catch(e){}
              return p;
            };
          } catch(e){}
          try {
            var oo = XMLHttpRequest.prototype.open;
            XMLHttpRequest.prototype.open = function(m, u){
              try { this.__apixU = new URL(u, location.href).href; } catch(e){}
              return oo.apply(this, arguments);
            };
            var os = XMLHttpRequest.prototype.send;
            XMLHttpRequest.prototype.send = function(){
              var x = this;
              try { if (x.__apixU && api.test(x.__apixU)) x.addEventListener('load', function(){
                try { if (!x.responseType || x.responseType === 'text') post(x.__apixU, x.responseText); } catch(e){}
              }); } catch(e){}
              return os.apply(this, arguments);
            };
          } catch(e){}
          try {
            var op = HTMLMediaElement.prototype.play;
            HTMLMediaElement.prototype.play = function(){
              try { this.muted = true; this.volume = 0; } catch(e){}
              return op.apply(this, arguments);
            };
          } catch(e){}
        })();
    """.trimIndent()

    private fun Context.findActivity(): Activity? {
        var current: Context? = this
        while (current is ContextWrapper) {
            if (current is Activity) return current
            current = current.baseContext
        }
        return null
    }
}

/** Pure, JVM-testable parsing for VidQueen (no android.* types). */
internal object VidQueenParser {
    enum class UrlKind { HLS, DASH, INIT_SEGMENT, MEDIA_SEGMENT, THUMBNAIL_VTT, SUBTITLE, OTHER }

    data class Source(val label: String, val url: String, val quality: Int, val kind: UrlKind)
    data class Subtitle(val label: String, val url: String, val mimeType: String, val languageCode: String?)
    data class Parsed(val sources: List<Source>, val subtitles: List<Subtitle>, val inlineManifestCount: Int)

    fun embedUrl(tmdbId: Int, season: Int?, episode: Int?): String? {
        if (tmdbId <= 0) return null
        if (season == null && episode == null) return "${VidQueenWebViewExtractor.ORIGIN}/embed/movie/$tmdbId"
        if (season == null || episode == null || season <= 0 || episode <= 0) return null
        return "${VidQueenWebViewExtractor.ORIGIN}/embed/tv/$tmdbId/$season/$episode"
    }

    private fun uri(url: String): URI? = runCatching { URI(url.replace(" ", "%20")) }.getOrNull()

    fun isApiResponseUrl(url: String): Boolean {
        val u = uri(url) ?: return false
        val host = u.host?.lowercase(Locale.ROOT) ?: return false
        if (!(host.endsWith("vidgold.vip") || host.endsWith("vidgold.net"))) return false
        val path = u.rawPath.orEmpty().lowercase(Locale.ROOT)
        return (path == "/movie" || path == "/tv") && u.rawQuery.orEmpty().split('&').any { it == "mode=json" }
    }

    fun sourceCode(apiUrl: String): String? =
        uri(apiUrl)?.rawQuery?.split('&')?.firstOrNull { it.startsWith("sources=") }?.substringAfter('=')

    /** Same API request with a different `sources=` code (codes come from the site's own list). */
    fun withSourceCode(apiUrl: String, code: String): String? {
        if (!isApiResponseUrl(apiUrl)) return null
        val base = apiUrl.substringBefore('?')
        val params = apiUrl.substringAfter('?').split('&').filter { it.isNotBlank() && !it.startsWith("sources=") }
        return "$base?" + (params + "sources=$code").joinToString("&")
    }

    fun classify(url: String, contentType: String? = null): UrlKind {
        val u = uri(url) ?: return UrlKind.OTHER
        val path = u.rawPath.orEmpty().lowercase(Locale.ROOT)
        val ct = contentType.orEmpty().lowercase(Locale.ROOT)
        return when {
            path.contains("thumbnail") && path.endsWith(".vtt") -> UrlKind.THUMBNAIL_VTT
            path.endsWith(".vtt") || path.endsWith(".srt") || ct.startsWith("text/vtt") -> UrlKind.SUBTITLE
            path.endsWith(".m3u8") || ct.contains("mpegurl") -> UrlKind.HLS
            path.endsWith(".mpd") || ct.contains("dash+xml") -> UrlKind.DASH
            path.endsWith("init.mp4") || path.contains("/init") || path.endsWith(".m4i") -> UrlKind.INIT_SEGMENT
            path.endsWith(".m4s") || path.endsWith(".ts") || path.endsWith(".m4v") || path.endsWith(".m4a") ||
                path.endsWith(".mp4") || path.endsWith("/api") || path.contains("/seg") -> UrlKind.MEDIA_SEGMENT
            else -> UrlKind.OTHER
        }
    }

    fun isPlayableManifest(url: String): Boolean = classify(url).let { it == UrlKind.HLS || it == UrlKind.DASH }

    /** Inline HLS text (Bloodstone-style `manifest`), never turned into a fake URL. */
    fun isHlsText(value: String): Boolean = value.trimStart('\uFEFF', ' ', '\n', '\r').startsWith("#EXTM3U")

    /** Returns null when `meta.id` names a different title (stale/foreign response). */
    fun parseResponse(root: JSONObject, expectedTmdbId: Int): Parsed? {
        val metaId = root.optJSONObject("meta")?.optInt("id", 0) ?: 0
        if (metaId > 0 && expectedTmdbId > 0 && metaId != expectedTmdbId) return null
        val sources = ArrayList<Source>()
        var inline = 0
        val src = root.optJSONObject("source")
        if (src != null) {
            val label = src.optString("label").trim()
            val qualities = src.optJSONArray("qualities")
            if (qualities != null) for (i in 0 until qualities.length()) {
                val q = qualities.optJSONObject(i) ?: continue
                addSource(sources, label, q.optString("url"), q.optString("quality"))
            }
            addSource(sources, label, src.optString("url"), "Auto")
            if (isHlsText(src.optString("manifest"))) inline++
        }
        val subs = parseSubtitles(root.optJSONArray("subtitles"))
        return Parsed(sources.distinctBy { it.url }, subs, inline)
    }

    /** Only real manifest paths; a "/api", segment or init URL labelled "hls" is rejected. */
    private fun addSource(out: MutableList<Source>, label: String, rawUrl: String, quality: String) {
        val url = rawUrl.trim()
        if (!url.startsWith("https://")) return
        val kind = classify(url)
        if (kind != UrlKind.HLS && kind != UrlKind.DASH) return
        out += Source(label, url, qualityHeight(quality), kind)
    }

    fun qualityHeight(value: String): Int {
        val v = value.lowercase(Locale.ROOT)
        if (v.contains("4k") || v.contains("uhd")) return 2160
        return Regex("(4320|2160|1440|1080|720|576|540|480|360|240)").find(v)?.value?.toIntOrNull() ?: 0
    }

    fun parseSubtitles(array: JSONArray?): List<Subtitle> {
        if (array == null) return emptyList()
        val out = LinkedHashMap<String, Subtitle>()
        for (i in 0 until array.length()) {
            val o = array.optJSONObject(i) ?: continue
            val file = o.optString("file").ifBlank { o.optString("url") }.trim().replace(" ", "%20")
            if (!file.startsWith("https://")) continue
            if (classify(file) == UrlKind.THUMBNAIL_VTT) continue
            val label = o.optString("label").ifBlank { o.optString("display") }.trim().ifBlank { "Subtitle" }
            if (label.contains("thumbnail", true)) continue
            val type = o.optString("type").lowercase(Locale.ROOT)
            val path = file.lowercase(Locale.ROOT).substringBefore('?')
            val mime = when {
                type == "vtt" || path.endsWith(".vtt") -> "text/vtt"
                type == "srt" || path.endsWith(".srt") -> "application/x-subrip"
                else -> "text/vtt"
            }
            out.putIfAbsent(file, Subtitle(label, file, mime, languageCode(label, o.optString("language"))))
        }
        return out.values.toList()
    }

    private val englishNames: Map<String, String> by lazy {
        Locale.getAvailableLocales().asSequence()
            .filter { it.language.length == 2 }
            .associate { it.getDisplayLanguage(Locale.ENGLISH).lowercase(Locale.ROOT) to it.language }
    }

    /** "Arabic", "Arabic2", "Arabic - العربية" → "ar"; "Albanian Hi2" → "sq"; unknown → null. */
    fun languageCode(label: String, hint: String? = null): String? {
        val l = label.lowercase(Locale.ROOT)
        if (l.contains("arab") || label.contains("عرب")) return "ar"
        val word = l.substringBefore(" - ").replace(Regex("""[\d_()\[\]]+"""), " ").trim()
            .split(Regex("\\s+")).firstOrNull().orEmpty()
        if (word == "english") return "en"
        englishNames[word]?.let { return it }
        when (word) {
            "brazillian", "brazilian", "portuguese" -> return "pt"
            "chinese", "mandarin", "cantonese" -> return "zh"
            "farsi", "persian" -> return "fa"
        }
        // The site's own `language` field defaults to "en" for every track, so it is a hint only.
        val h = hint.orEmpty().lowercase(Locale.ROOT).trim()
        return if (h.length in 2..3 && h.all(Char::isLetter) && h != "en") h.take(2) else null
    }
}
