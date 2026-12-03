package com.apix.app.ui.Home.Movies.data.anime

import android.annotation.SuppressLint
import android.content.Context
import android.util.Log
import android.webkit.JavascriptInterface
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
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.net.URI
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Resolver for Anime Source 2 (AnimeEmbed).
 * Loads `https://animeembed.com/embed/ani/{ANILIST_ID}/{EPISODE}` in a silent WebView,
 * triggers a targeted play click on the verified start button, monitors `/internal/session`,
 * `/internal/source` and `/media/{token}`, extracting HLS streams, subtitles, and audio.
 */
object AnimeEmbedResolver {
    private const val TAG = "AnimeEmbedResolver"
    private const val BASE_ORIGIN = "https://animeembed.com"
    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

    const val SOURCE_ID = "anime_animeembed"
    const val SOURCE_NAME = "مصدر رئيسي 2"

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
        val embedUrl = "$BASE_ORIGIN/embed/ani/$aniListId/$episode?autoplay=1"
        val foundStreams = ConcurrentHashMap<String, AnimeStream>()
        val foundSubs = ConcurrentHashMap<String, AnimeSubtitle>()
        val foundAudios = ConcurrentHashMap<String, AnimeAudio>()
        val playClicked = AtomicBoolean(false)

        // ── Fast HTTP Extraction Path: every server, probed and classified ──
        val sniffed = ConcurrentHashMap<String, AnimeStreamClassifier.Candidate>()
        withContext(Dispatchers.IO) {
            try {
                val conn = (URL(embedUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5000
                    readTimeout = 5000
                    setRequestProperty("User-Agent", USER_AGENT)
                    setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                }
                if (conn.responseCode in 200..299) {
                    val html = conn.inputStream.bufferedReader().use { it.readText() }
                    val cfgMatch = Regex("<script type=\"application/json\" id=\"config\">(.*?)</script>").find(html)
                    val session = cfgMatch?.let { JSONObject(it.groupValues[1]).optString("session") }.orEmpty()
                    if (session.isNotBlank()) {
                        val serverCount = Regex(""">\s*Server\s+(\d+)\s*<""").findAll(html)
                            .mapNotNull { it.groupValues[1].toIntOrNull() }.maxOrNull()?.coerceIn(2, 6) ?: 3
                        kotlinx.coroutines.coroutineScope {
                            (1..serverCount).map { serverNum ->
                                async(Dispatchers.IO) {
                                    try {
                                        val sConn = (URL("$BASE_ORIGIN/internal/source?session=$session&server=$serverNum").openConnection() as HttpURLConnection).apply {
                                            connectTimeout = 5000
                                            readTimeout = 5000
                                            setRequestProperty("User-Agent", USER_AGENT)
                                            setRequestProperty("Referer", embedUrl)
                                            setRequestProperty("Accept", "application/json")
                                        }
                                        if (sConn.responseCode in 200..299) {
                                            val sourceJson = JSONObject(sConn.inputStream.bufferedReader().use { it.readText() })
                                            val rawSource = sourceJson.optString("source")
                                            if (rawSource.isNotBlank()) {
                                                val streamUrl = resolveAbsoluteUrl(BASE_ORIGIN, rawSource)
                                                sniffed.putIfAbsent(streamUrl, AnimeStreamClassifier.Candidate(
                                                    url = streamUrl,
                                                    headers = mapOf("Referer" to embedUrl, "User-Agent" to USER_AGENT),
                                                    referer = embedUrl,
                                                    tag = "server$serverNum",
                                                ))
                                            }
                                            val tracks = sourceJson.optJSONArray("tracks")
                                            if (tracks != null) {
                                                for (i in 0 until tracks.length()) {
                                                    val t = tracks.optJSONObject(i) ?: continue
                                                    val file = t.optString("file")
                                                    if (file.isBlank() || isThumbnailOrStoryboard(file) || t.optString("kind").equals("thumbnails", true)) continue
                                                    val subUrl = resolveAbsoluteUrl(BASE_ORIGIN, file)
                                                    val rawLabel = t.optString("label")
                                                    val lang = AnimeSubtitleLanguage.detect(t.optString("srclang").ifBlank { t.optString("lang") }, rawLabel, file)
                                                    if (lang == "other") continue
                                                    val label = AnimeSubtitleLanguage.label(lang, rawLabel)
                                                    val sub = AnimeSubtitle(
                                                        label = label,
                                                        url = subUrl,
                                                        language = lang,
                                                        headers = mapOf("Referer" to embedUrl, "User-Agent" to USER_AGENT),
                                                        mimeType = "text/vtt",
                                                        source = SOURCE_NAME
                                                    )
                                                    if (foundSubs.putIfAbsent(subUrl, sub) == null) {
                                                        onSubFound?.invoke(sub)
                                                    }
                                                }
                                            }
                                        }
                                    } catch (ignored: Throwable) {}
                                }
                            }.forEach { it.await() }
                        }
                    }
                }
            } catch (e: Throwable) {
                Log.d(TAG, "Fast HTTP extraction skipped or failed: ${e.message}")
            }
        }

        if (sniffed.isNotEmpty()) {
            val streams = withContext(Dispatchers.IO) { probeAndClassify(sniffed.values.toList()) }
            streams.forEach { st -> if (foundStreams.putIfAbsent(st.url, st) == null) onStreamFound?.invoke(st) }
            if (foundStreams.isNotEmpty()) {
                return@withContext AnimeResolveResult(
                    streams = foundStreams.values.toList(),
                    subtitles = foundSubs.values.toList(),
                    audios = foundAudios.values.toList()
                )
            }
        }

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

            // JavaScript Bridge to receive captured source payload and tracks
            class AnimeEmbedBridge {
                @JavascriptInterface
                fun onSourceData(jsonStr: String) {
                    try {
                        val obj = JSONObject(jsonStr)
                        val rawSource = obj.optString("source")
                        if (rawSource.isNotBlank()) {
                            val streamUrl = resolveAbsoluteUrl(BASE_ORIGIN, rawSource)
                            sniffed.putIfAbsent(streamUrl, AnimeStreamClassifier.Candidate(
                                url = streamUrl,
                                headers = mapOf("Referer" to embedUrl, "User-Agent" to USER_AGENT),
                                referer = embedUrl,
                                tag = "bridge",
                            ))
                        }

                        val tracks = obj.optJSONArray("tracks")
                        if (tracks != null) {
                            for (i in 0 until tracks.length()) {
                                val t = tracks.optJSONObject(i) ?: continue
                                val file = t.optString("file")
                                if (file.isBlank() || isThumbnailOrStoryboard(file)) continue
                                val subUrl = resolveAbsoluteUrl(BASE_ORIGIN, file)
                                val rawLabel = t.optString("label")
                                val lang = AnimeSubtitleLanguage.detect(t.optString("srclang").ifBlank { t.optString("lang") }, rawLabel, file)
                                if (lang == "other") continue
                                val label = AnimeSubtitleLanguage.label(lang, rawLabel)
                                val sub = AnimeSubtitle(
                                    label = label,
                                    url = subUrl,
                                    language = lang,
                                    headers = mapOf("Referer" to embedUrl, "User-Agent" to USER_AGENT),
                                    mimeType = "text/vtt",
                                    source = SOURCE_NAME
                                )
                                if (foundSubs.putIfAbsent(subUrl, sub) == null) {
                                    Log.d(TAG, "AnimeEmbed track received: $label ($lang)")
                                    onSubFound?.invoke(sub)
                                }
                            }
                        }
                    } catch (e: Throwable) {
                        Log.w(TAG, "Failed to parse bridge source data: ${e.message}")
                    }
                }
            }

            webView.addJavascriptInterface(AnimeEmbedBridge(), "ApixAnimeEmbedBridge")

            webView.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    // Mute first, then install the source hooks, then click the real Play control once.
                    view?.evaluateJavascript(AnimeWebViewScripts.MUTE_MEDIA, null)
                    val jsCaptureAndClick = """
                        (function() {
                            function capture(data) {
                                try {
                                    if (data && window.ApixAnimeEmbedBridge) {
                                        window.ApixAnimeEmbedBridge.onSourceData(JSON.stringify(data));
                                    }
                                } catch (e) {}
                            }

                            if (!window.__apixAnimeEmbedFetchHooked) {
                                window.__apixAnimeEmbedFetchHooked = true;
                                var originalFetch = window.fetch;
                                window.fetch = function(input) {
                                    var requestUrl = typeof input === 'string' ? input : (input && input.url) || '';
                                    var promise = originalFetch.apply(this, arguments);
                                    if (String(requestUrl).indexOf('/internal/source') !== -1) {
                                        promise.then(function(response) {
                                            return response.clone().json();
                                        }).then(capture).catch(function(){});
                                    }
                                    return promise;
                                };

                                var originalOpen = XMLHttpRequest.prototype.open;
                                var originalSend = XMLHttpRequest.prototype.send;
                                XMLHttpRequest.prototype.open = function(method, requestUrl) {
                                    this.__apixRequestUrl = requestUrl;
                                    return originalOpen.apply(this, arguments);
                                };
                                XMLHttpRequest.prototype.send = function() {
                                    if (String(this.__apixRequestUrl || '').indexOf('/internal/source') !== -1) {
                                        this.addEventListener('load', function() {
                                            try { capture(JSON.parse(this.responseText)); } catch (e) {}
                                        });
                                    }
                                    return originalSend.apply(this, arguments);
                                };
                            }

                            if (!window.__apixAnimeEmbedPlayObserver) {
                                window.__apixAnimeEmbedPlayObserver = true;
                                function tryClick() {
                                    if (window.__apixAnimeEmbedClicked) return true;
                                    var btn = document.getElementById('start') ||
                                              document.querySelector('button[aria-label*="Play"]') ||
                                              document.querySelector('.play-btn') ||
                                              document.querySelector('#intro button');
                                    if (btn) {
                                        try {
                                            btn.removeAttribute('disabled');
                                            btn.disabled = false;
                                            btn.click();
                                            window.__apixAnimeEmbedClicked = true;
                                            return true;
                                        } catch (e) {}
                                    }
                                    if (window.Hls && window.hls) {
                                        try { window.hls.startLoad(-1); window.__apixAnimeEmbedClicked = true; return true; } catch (e) {}
                                    }
                                    var v = document.querySelector('video');
                                    if (v) {
                                        try { v.muted = true; v.play(); window.__apixAnimeEmbedClicked = true; return true; } catch (e) {}
                                    }
                                    return false;
                                }
                                if (!tryClick()) {
                                    var observer = new MutationObserver(function() {
                                        if (tryClick()) observer.disconnect();
                                    });
                                    observer.observe(document.documentElement || document, {
                                        childList: true, subtree: true, attributes: true
                                    });
                                }
                            }
                        })();
                    """.trimIndent()
                    view?.evaluateJavascript(jsCaptureAndClick, null)
                }

                override fun shouldInterceptRequest(
                    view: WebView?,
                    request: WebResourceRequest?
                ): WebResourceResponse? {
                    val uri = request?.url ?: return null
                    val urlStr = uri.toString()
                    val lower = urlStr.lowercase(Locale.ROOT)

                    // Skip ads / trackers
                    if (lower.contains("ad") && (lower.contains("pop") || lower.contains("banner") || lower.contains("track"))) {
                        return WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))
                    }

                    val headers = request.requestHeaders ?: emptyMap()
                    val referer = headers["Referer"] ?: headers["referer"] ?: embedUrl

                    // Check for HLS media endpoint /media/{token} or playlist
                    val isHlsStream = (lower.contains("/media/") || lower.contains(".m3u8") || lower.contains("playlist.txt") || lower.contains("master.txt")) && !lower.contains(".ts") && !isThumbnailOrStoryboard(urlStr)
                    if (isHlsStream) {
                        // A /media/ child rendition requested by hls.js is filtered later by the classifier.
                        sniffed.putIfAbsent(urlStr, AnimeStreamClassifier.Candidate(
                            url = urlStr, headers = headers, referer = referer, tag = "webview",
                            hintHeight = parseQuality(urlStr),
                        ))
                    }

                    // Check for subtitle requests
                    if ((lower.contains(".vtt") || lower.contains(".srt")) && !isThumbnailOrStoryboard(urlStr)) {
                        val lang = AnimeSubtitleLanguage.detect(null, null, urlStr)
                        val label = AnimeSubtitleLanguage.label(lang, null)
                        val sub = AnimeSubtitle(
                            label = label,
                            url = urlStr,
                            language = lang,
                            headers = headers,
                            mimeType = "text/vtt",
                            source = SOURCE_NAME
                        )
                        if (foundSubs.putIfAbsent(urlStr, sub) == null) {
                            Log.d(TAG, "AnimeEmbed intercepted subtitle: $label ($lang)")
                            onSubFound?.invoke(sub)
                        }
                    }

                    return super.shouldInterceptRequest(view, request)
                }
            }

            webView.loadUrl(embedUrl)

            withTimeoutOrNull(timeoutMs) {
                var waitElapsed = 0L
                while (waitElapsed < timeoutMs) {
                    delay(300L)
                    waitElapsed += 300L
                    if (sniffed.isNotEmpty() && waitElapsed >= 3_000L) {
                        delay(1_000L)
                        break
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.w(TAG, "AnimeEmbed resolution error: ${e.message}")
        } finally {
            try {
                webView?.stopLoading()
                webView?.destroy()
            } catch (ignored: Throwable) {}
        }

        if (foundStreams.isEmpty() && sniffed.isNotEmpty()) {
            val streams = withContext(Dispatchers.IO) { probeAndClassify(sniffed.values.toList()) }
            streams.forEach { st -> if (foundStreams.putIfAbsent(st.url, st) == null) onStreamFound?.invoke(st) }
        }

        AnimeResolveResult(
            streams = foundStreams.values.toList(),
            subtitles = foundSubs.values.toList(),
            audios = foundAudios.values.toList()
        )
    }

    private suspend fun probeAndClassify(candidates: List<AnimeStreamClassifier.Candidate>): List<AnimeStream> =
        kotlinx.coroutines.coroutineScope {
            val probed = candidates.distinctBy { it.url }.take(16).map { c ->
                async(Dispatchers.IO) { AnimeStreamClassifier.probe(c) }
            }.map { it.await() }
            AnimeStreamClassifier.classify(2, SOURCE_ID, probed)
        }

    private fun parseQuality(url: String): Int {
        val regex = Regex("""(?i)\b(\d{3,4})p\b""")
        val match = regex.find(url)
        return match?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
    }

    private fun resolveAbsoluteUrl(base: String, path: String): String {
        return if (path.startsWith("http://") || path.startsWith("https://")) path
        else base.trimEnd('/') + "/" + path.trimStart('/')
    }

    private fun isThumbnailOrStoryboard(url: String): Boolean {
        val lower = url.lowercase(Locale.ROOT)
        return lower.contains("thumb") || lower.contains("storyboard") || lower.contains("sprite")
    }

}
