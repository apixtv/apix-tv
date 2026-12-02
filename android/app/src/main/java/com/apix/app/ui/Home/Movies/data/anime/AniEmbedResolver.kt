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
                        val quality = parseQuality(urlStr)
                        val isMaster = isTxtPlaylist || lower.contains("master") || lower.contains("playlist.txt") || (quality == 0 && isPlaylist)
                        val effQuality = if (isMaster) 0 else quality

                        // Avoid duplicating internal child renditions of the same master
                        val baseUrl = urlStr.substringBeforeLast("/")
                        val isChildRendition = effQuality == 0 && foundStreams.keys.any { existing ->
                            existing != urlStr && existing.substringBeforeLast("/") == baseUrl && (existing.contains("master") || existing.contains("playlist.txt"))
                        }

                        if (!isChildRendition) {
                            val linkType = ExtractorLinkType.M3U8
                            val streamName = if (effQuality == 0) {
                                "$SOURCE_NAME (متعدد الدقة)"
                            } else {
                                "$SOURCE_NAME - سيرفر إضافي ${effQuality}p"
                            }
                            val streamId = if (effQuality == 0) SOURCE_ID else "${SOURCE_ID}_extra_${effQuality}"
                            val stream = AnimeStream(
                                sourceId = streamId,
                                sourceName = streamName,
                                url = urlStr,
                                quality = effQuality,
                                format = linkType,
                                headers = headers,
                                referer = referer
                            )
                            if (foundStreams.putIfAbsent(urlStr, stream) == null) {
                                Log.d(TAG, "AniEmbed stream found: $streamName -> $urlStr")
                                onStreamFound?.invoke(stream)
                            }
                        }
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
                    if (foundStreams.isNotEmpty() && waitElapsed >= 3_000L) {
                        // Allow short extra window for subtitles
                        delay(1_200L)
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

        AnimeResolveResult(
            streams = foundStreams.values.toList(),
            subtitles = foundSubs.values.toList()
        )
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
