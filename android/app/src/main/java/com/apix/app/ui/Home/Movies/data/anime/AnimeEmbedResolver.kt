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
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.net.URI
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
        val embedUrl = "$BASE_ORIGIN/embed/ani/$aniListId/$episode"
        val foundStreams = ConcurrentHashMap<String, AnimeStream>()
        val foundSubs = ConcurrentHashMap<String, AnimeSubtitle>()
        val foundAudios = ConcurrentHashMap<String, AnimeAudio>()
        val playClicked = AtomicBoolean(false)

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
                            val stream = AnimeStream(
                                sourceId = SOURCE_ID,
                                sourceName = SOURCE_NAME,
                                url = streamUrl,
                                quality = 0,
                                format = ExtractorLinkType.M3U8,
                                headers = mapOf("Referer" to embedUrl, "User-Agent" to USER_AGENT),
                                referer = embedUrl
                            )
                            if (foundStreams.putIfAbsent(streamUrl, stream) == null) {
                                Log.d(TAG, "AnimeEmbed stream received via bridge: $streamUrl")
                                onStreamFound?.invoke(stream)
                            }
                        }

                        val tracks = obj.optJSONArray("tracks")
                        if (tracks != null) {
                            for (i in 0 until tracks.length()) {
                                val t = tracks.optJSONObject(i) ?: continue
                                val file = t.optString("file")
                                if (file.isBlank() || isThumbnailOrStoryboard(file)) continue
                                val subUrl = resolveAbsoluteUrl(BASE_ORIGIN, file)
                                val label = t.optString("label", "Arabic").ifBlank { "Arabic" }
                                val lang = detectSubtitleLanguage(label, file)
                                val sub = AnimeSubtitle(
                                    label = label,
                                    url = subUrl,
                                    language = lang,
                                    headers = mapOf("Referer" to embedUrl, "User-Agent" to USER_AGENT),
                                    mimeType = "text/vtt",
                                    source = SOURCE_NAME
                                )
                                if (foundSubs.putIfAbsent(subUrl, sub) == null) {
                                    Log.d(TAG, "AnimeEmbed track received: $label -> $subUrl")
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
                                              document.querySelector('#intro button');
                                    if (btn && !btn.hasAttribute('disabled')) {
                                        window.__apixAnimeEmbedClicked = true;
                                        btn.click();
                                        return true;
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
                    if (lower.contains("/media/") && !lower.contains(".ts") && !isThumbnailOrStoryboard(urlStr)) {
                        val quality = parseQuality(urlStr)
                        val isMulti = quality == 0 || lower.contains("master") || lower.contains("playlist")
                        val effQuality = if (isMulti) 0 else quality
                        val sName = if (effQuality == 0) "$SOURCE_NAME (متعدد الدقة)" else "$SOURCE_NAME - سيرفر إضافي ${effQuality}p"
                        val sId = if (effQuality == 0) SOURCE_ID else "${SOURCE_ID}_extra_${effQuality}"
                        val stream = AnimeStream(
                            sourceId = sId,
                            sourceName = sName,
                            url = urlStr,
                            quality = effQuality,
                            format = ExtractorLinkType.M3U8,
                            headers = headers,
                            referer = referer
                        )
                        if (foundStreams.putIfAbsent(urlStr, stream) == null) {
                            Log.d(TAG, "AnimeEmbed /media/ stream detected: $sName -> $urlStr")
                            onStreamFound?.invoke(stream)
                        }
                    }

                    // Check for subtitle requests
                    if ((lower.contains(".vtt") || lower.contains(".srt")) && !isThumbnailOrStoryboard(urlStr)) {
                        val lang = detectSubtitleLanguage(urlStr, urlStr)
                        val label = if (lang == "ar") "عربي" else "English"
                        val sub = AnimeSubtitle(
                            label = label,
                            url = urlStr,
                            language = lang,
                            headers = headers,
                            mimeType = "text/vtt",
                            source = SOURCE_NAME
                        )
                        if (foundSubs.putIfAbsent(urlStr, sub) == null) {
                            Log.d(TAG, "AnimeEmbed intercepted subtitle: $label -> $urlStr")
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
                    if (foundStreams.isNotEmpty() && waitElapsed >= 3_000L) {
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

        AnimeResolveResult(
            streams = foundStreams.values.toList(),
            subtitles = foundSubs.values.toList(),
            audios = foundAudios.values.toList()
        )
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

    private fun detectSubtitleLanguage(label: String, url: String): String {
        val combined = (label + " " + url).lowercase(Locale.ROOT)
        return when {
            combined.contains("ara") || combined.contains("arabic") || combined.contains("عرب") -> "ar"
            combined.contains("eng") || combined.contains("english") -> "en"
            else -> "other"
        }
    }
}
