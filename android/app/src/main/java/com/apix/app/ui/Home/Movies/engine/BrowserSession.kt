package com.apix.app.ui.Home.Movies.engine

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONTokener
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

data class BrowserResult(val html: String, val headers: Map<String, String>, val videos: List<String>)

/** Standard browser session only; does not solve CAPTCHAs or override TLS verification. */
object BrowserSession {
    @SuppressLint("SetJavaScriptEnabled")
    suspend fun load(context: Context, url: String, headers: Map<String, String>): BrowserResult? {
        val safeUrl = RuleTransforms.httpUrl(url, url) ?: return null
        val safeHeaders = headers.filter { (name, value) ->
            name.isNotBlank() && name.length <= 128 && name.matches(Regex("[A-Za-z0-9!#$%&'*+.^_`|~-]+")) &&
                !value.contains('\r') && !value.contains('\n')
        }
        return withTimeoutOrNull(25_000) {
        suspendCancellableCoroutine { continuation ->
            val handler = Handler(Looper.getMainLooper())
            val done = AtomicBoolean(false)
            var view: WebView? = null
            val videos = java.util.Collections.synchronizedSet(mutableSetOf<String>())
            fun destroy() { handler.post { view?.stopLoading(); view?.destroy(); view = null } }
            continuation.invokeOnCancellation { done.set(true); destroy() }
            handler.post {
                if (!continuation.isActive) return@post
                try {
                    val web = WebView(context.applicationContext); view = web
                    web.settings.javaScriptEnabled = true
                    web.settings.domStorageEnabled = true
                    web.settings.allowFileAccess = false
                    web.settings.allowContentAccess = false
                    web.settings.blockNetworkImage = true
                    web.settings.mediaPlaybackRequiresUserGesture = false
                    safeHeaders.entries.firstOrNull { it.key.equals("User-Agent", true) }?.value
                        ?.takeIf { it.isNotBlank() }?.let { web.settings.userAgentString = it }
                    web.webViewClient = object : WebViewClient() {
                        override fun shouldInterceptRequest(v: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                            val address = request?.url?.toString().orEmpty()
                            if ((address.startsWith("http://", true) || address.startsWith("https://", true)) &&
                                Regex("(?i)\\.(m3u8|mpd|mp4)(?:[?#]|$)").containsMatchIn(address)) videos.add(address)
                            return null
                        }
                        override fun onPageFinished(v: WebView?, address: String?) {
                            handler.postDelayed({
                                if (!continuation.isActive || done.get()) return@postDelayed
                                web.evaluateJavascript("document.documentElement.outerHTML") { encoded ->
                                    val html = runCatching { JSONTokener(encoded).nextValue() as? String }.getOrNull().orEmpty()
                                    // Challenges must finish in the browser; do not pretend a challenge page is video.
                                    if (html.contains("cf-chl-") || html.contains("Just a moment", true)) return@evaluateJavascript
                                    if (done.compareAndSet(false, true)) {
                                        val cookie = CookieManager.getInstance().getCookie(safeUrl).orEmpty()
                                        val result = BrowserResult(html, safeHeaders + mapOf("User-Agent" to web.settings.userAgentString,
                                            "Referer" to safeUrl) + if (cookie.isNotBlank()) mapOf("Cookie" to cookie) else emptyMap(),
                                            synchronized(videos) { videos.toList() })
                                        if (continuation.isActive) continuation.resume(result)
                                        destroy()
                                    }
                                }
                            }, 1500)
                        }
                    }
                    web.loadUrl(safeUrl, safeHeaders)
                } catch (_: Exception) {
                    if (done.compareAndSet(false, true) && continuation.isActive) continuation.resume(null)
                    destroy()
                }
            }
        }
    }
}
}
