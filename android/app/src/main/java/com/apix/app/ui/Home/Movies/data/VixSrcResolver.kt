package com.apix.app.ui.Home.Movies.data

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
import com.apix.app.ui.Home.Movies.data.SubtitleData
import com.apix.app.ui.Home.Movies.data.SubtitleOrigin
import com.apix.app.ui.Home.Movies.data.ExtractorLink
import com.apix.app.ui.Home.Movies.data.ExtractorLinkType
import com.apix.app.ui.Home.Movies.data.newExtractorLink
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean
import org.json.JSONObject
import kotlin.coroutines.resume

/**
 * Built-in VixSrc source. It needs only the TMDB id:
 *   movie   -> https://vixsrc.to/movie/{id}
 *   episode -> https://vixsrc.to/tv/{id}/{season}/{episode}
 *
 * The embed page is loaded in a hidden WebView that never joins the view hierarchy. Network
 * requests are observed and the first playlist (.m3u8) plus any subtitle files are captured and
 * returned as ordinary links, so Media3 plays them like every other source.
 */
object VixSrcResolver {
    private const val TAG = "VixSrc"
    private const val BASE = "https://vixsrc.to"
    private const val SOURCE_NAME = "VixSrc"
    private const val TIMEOUT_MS = 25_000L
    private const val UA =
        "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/120.0.0.0 Mobile Safari/537.36"

    fun pageUrl(tmdbId: Int, isMovie: Boolean, season: Int?, episode: Int?): String? {
        if (tmdbId <= 0) return null
        return if (isMovie) {
            "$BASE/movie/$tmdbId"
        } else {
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

    /** Returns the discovered links/subtitles; empty when nothing was captured in time. */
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

        var playlist: String? = null
        val subtitles = LinkedHashSet<String>()
        val languages = java.util.concurrent.ConcurrentHashMap<String, String>()

        withTimeoutOrNull(TIMEOUT_MS) {
            suspendCancellableCoroutine<Unit> { cont ->
                val finished = AtomicBoolean(false)
                var web: WebView? = null

                fun finish() {
                    if (!finished.compareAndSet(false, true)) return
                    main.post {
                        runCatching {
                            web?.stopLoading()
                            web?.destroy()
                        }
                        web = null
                    }
                    if (cont.isActive) cont.resume(Unit)
                }

                cont.invokeOnCancellation {
                    if (finished.compareAndSet(false, true)) {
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
                                // Read the provider's declared HTML track language instead of inventing VixSrc 1/2.
                                view?.evaluateJavascript("""JSON.stringify(Array.from(document.querySelectorAll('track')).map(t => ({url:t.src,language:t.srclang})))""") { value ->
                                    runCatching {
                                        val text = org.json.JSONTokener(value).nextValue() as? String ?: return@runCatching
                                        val rows = org.json.JSONArray(text)
                                        for (i in 0 until rows.length()) {
                                            val row = rows.optJSONObject(i) ?: continue
                                            val trackUrl = row.optString("url")
                                            val lang = row.optString("language")
                                            if (trackUrl.isNotBlank() && lang.isNotBlank()) {
                                                languages[trackUrl] = lang
                                                synchronized(subtitles) { subtitles.add(trackUrl) }
                                            }
                                        }
                                    }
                                }
                            }
                            override fun shouldInterceptRequest(
                                v: WebView?,
                                request: WebResourceRequest?,
                            ): WebResourceResponse? {
                                val url = request?.url?.toString() ?: return null
                                if (looksLikeSubtitle(url)) synchronized(subtitles) { subtitles.add(url) }
                                if (playlist == null && looksLikePlaylist(url)) {
                                    playlist = url
                                    // let the player's own request fetch the stream; give the page a
                                    // moment to publish subtitle URLs first.
                                    main.postDelayed({ finish() }, 1_500)
                                }
                                return null
                            }
                        }
                        view.loadUrl(page, mapOf("Referer" to "$BASE/"))
                    } catch (t: Throwable) {
                        Log.d(TAG, "WebView failed: ${t.message}")
                        finish()
                    }
                }
            }
        }

        val stream = playlist ?: return
        val link = newExtractorLink(SOURCE_NAME, SOURCE_NAME, stream, ExtractorLinkType.M3U8) {
            this.referer = "$BASE/"
            this.quality = 1080
            this.headers = mapOf("User-Agent" to UA, "Referer" to "$BASE/", "Origin" to BASE)
        }
        onLink(link)
        synchronized(subtitles) { subtitles.toList() }.forEach { url ->
            val language = languages[url]?.lowercase(java.util.Locale.ROOT)
                ?: Regex("(?i)(?:[/_.-])(ar|ara|en|eng)(?:[/_.-])").find(url.substringBefore('?'))?.groupValues?.getOrNull(1)
            val normalized = when (language?.substringBefore('-')) { "ar", "ara" -> "ar"; "en", "eng" -> "en"; else -> language ?: "und" }
            onSub(
                SubtitleData(
                    originalName = when (normalized) { "ar" -> "العربية (VixSrc)"; "en" -> "English (VixSrc)"; "und" -> "ترجمة إضافية (لغة غير محددة)"; else -> java.util.Locale.forLanguageTag(normalized).displayLanguage },
                    nameSuffix = "",
                    url = url,
                    origin = SubtitleOrigin.URL,
                    mimeType = if (url.substringBefore('?').lowercase().endsWith(".srt")) {
                        "application/x-subrip"
                    } else {
                        "text/vtt"
                    },
                    headers = mapOf("Referer" to "$BASE/"),
                    languageCode = normalized,
                )
            )
        }
    }
}
