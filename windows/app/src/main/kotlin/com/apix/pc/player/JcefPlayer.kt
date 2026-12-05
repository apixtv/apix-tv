package com.apix.pc.player

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.SwingPanel
import com.apix.pc.data.StreamConfig
import me.friwi.jcefmaven.CefAppBuilder
import org.cef.CefApp
import org.cef.CefClient
import org.cef.browser.CefBrowser
import org.cef.browser.CefMessageRouter
import org.cef.callback.CefQueryCallback
import org.cef.handler.CefMessageRouterHandlerAdapter
import org.cef.handler.CefRequestHandlerAdapter
import org.cef.network.CefRequest
import java.awt.BorderLayout
import java.net.URLEncoder
import javax.swing.JPanel

/**
 * JCEF-backed player. Loads the SAME `shaka_player.html` shipped with the
 * Android app (copied into Windows resources at build time) capable of:
 * - DASH (.mpd) with ClearKey / Widevine
 * - HLS (.m3u8) via Shaka HLS support
 * - Custom request headers (User-Agent, Referer, X-Token, …)
 *
 * The HTML exposes a `window.AndroidHybrid` JS object which we wire to a CEF
 * message router so the same overlay-controls API used on Android works here.
 */
object JcefRuntime {
    @Volatile private var cefApp: CefApp? = null

    fun ensure(): CefApp = cefApp ?: synchronized(this) {
        cefApp ?: CefAppBuilder().apply {
            cefSettings.windowless_rendering_enabled = false
            cefSettings.cache_path = System.getenv("APPDATA")?.let { "$it/APiXTV/jcef-cache" }
            // Add Widevine CDM auto-install args
            addJcefArgs(
                "--enable-features=WidevineL1",
                "--autoplay-policy=no-user-gesture-required",
                // The player page is a local file that streams from any CDN: without these the
                // stream/licence requests fail CORS exactly where Android's ExoPlayer has no CORS.
                "--disable-web-security",
                "--allow-file-access-from-files",
                "--allow-running-insecure-content",
            )
        }.build().also { cefApp = it }
    }
}

/** Shared bus the Compose overlay reads from / writes commands to. */
class ShakaBridge {
    var state by mutableStateOf(PlaybackState(isLive = true))
    var qualities by mutableStateOf<List<Int>>(emptyList())
    var audioLanguages by mutableStateOf<List<String>>(emptyList())
    var lastError by mutableStateOf<String?>(null)

    /** Filled in by JcefPlayer once a browser is attached. */
    var execute: (String) -> Unit = {}

    fun playPause() { execute(if (state.isPlaying) "window.pauseVid()" else "window.playVid()") }
    fun seekBy(ms: Long) { execute("window.seekVid(${ms / 1000})") }
    fun seekTo(ms: Long) { execute("window.seekTo(${ms / 1000})") }
    fun setQuality(h: Int) { execute("window.setQ($h)") }
    fun setAudio(lang: String) { execute("window.setA('${lang.replace("'", "")}')") }
    fun setFit(mode: Int) { execute("window.setFit($mode)") }
}

@Composable
fun JcefPlayer(stream: StreamConfig, bridge: ShakaBridge, modifier: Modifier = Modifier) {
    val cefApp = remember { JcefRuntime.ensure() }
    val client: CefClient = remember { cefApp.createClient() }

    // Resolve the bundled HTML (Android-equivalent shaka_player.html) and pass url, every
    // ClearKey pair and the licence server via query params. A jar: URL cannot be opened by
    // Chromium, so the page is copied to a real file first.
    val pageUrl = remember(stream) {
        val page = ShakaPage.file()
        val ck = DrmKeys.clearKeyParam(stream)
        val q = buildString {
            append("?url=").append(URLEncoder.encode(stream.url, "UTF-8"))
            if (ck.isNotEmpty()) append("&ck=").append(URLEncoder.encode(ck, "UTF-8"))
            stream.drmLicenseUrl?.takeIf { it.isNotBlank() && !it.startsWith("data:") }?.let {
                append("&lic=").append(URLEncoder.encode(it, "UTF-8"))
                append("&scheme=").append(URLEncoder.encode(stream.drmScheme?.lowercase().orEmpty().ifBlank {
                    if (ck.isEmpty()) "widevine" else "clearkey" }, "UTF-8"))
            }
        }
        page.toURI().toString() + q
    }
    val browser: CefBrowser = remember(pageUrl) { client.createBrowser(pageUrl, false, false) }

    // JS bridge: window.AndroidHybrid.{updateState,updateTracks,error}
    DisposableEffect(client) {
        val routerCfg = CefMessageRouter.CefMessageRouterConfig("AndroidHybridQuery", "AndroidHybridCancel")
        val router = CefMessageRouter.create(routerCfg)
        val handler = object : CefMessageRouterHandlerAdapter() {
            override fun onQuery(
                browser: CefBrowser?, frame: org.cef.browser.CefFrame?, queryId: Long,
                request: String?, persistent: Boolean, callback: CefQueryCallback?
            ): Boolean {
                request ?: return false
                runCatching {
                    val o = org.json.JSONObject(request)
                    when (o.optString("type")) {
                        "state" -> {
                            val pos = (o.optDouble("position", 0.0) * 1000).toLong()
                            val dur = (o.optDouble("duration", 0.0) * 1000).toLong()
                            bridge.state = bridge.state.copy(
                                isPlaying = !o.optBoolean("paused"),
                                isBuffering = o.optBoolean("buffering"),
                                position = pos, duration = dur,
                                isLive = dur <= 0L || dur > 8 * 60 * 60 * 1000L,
                            )
                        }
                        "tracks" -> {
                            bridge.qualities = o.optString("heights")
                                .split(",").mapNotNull { it.toIntOrNull() }
                            bridge.audioLanguages = o.optString("audios")
                                .split(",").filter { it.isNotBlank() }
                        }
                        "error" -> bridge.lastError = o.optString("message")
                    }
                }
                callback?.success("ok")
                return true
            }
        }
        router.addHandler(handler, true)
        client.addMessageRouter(router)
        // The HTML uses `window.AndroidHybrid.updateState(...)`. Inject a tiny
        // shim in the page that forwards to CEF's queryable endpoint.
        bridge.execute = { js -> browser.executeJavaScript(js, browser.url, 0) }
        onDispose { client.removeMessageRouter(router) }
    }

    // After load, install the AndroidHybrid shim so the Android-shipped HTML
    // works unchanged.
    LaunchedEffect(browser) {
        kotlinx.coroutines.delay(400)
        val shim = """
            (function(){
              if (window.AndroidHybrid) return;
              function send(o){ try { window.cefQuery({request: JSON.stringify(o), onSuccess:function(){}, onFailure:function(){}}); } catch(e){} }
              window.AndroidHybrid = {
                updateState: function(p,d,paused,buffering){ send({type:'state',position:p,duration:d,paused:paused,buffering:buffering}); },
                updateTracks: function(heights,audios){ send({type:'tracks',heights:heights,audios:audios}); },
                error: function(m){ send({type:'error',message:String(m)}); }
              };
            })();
        """.trimIndent()
        browser.executeJavaScript(shim, browser.url, 0)
    }

    // Inject the stream's headers (User-Agent, Referer, Origin, Cookie, custom) on EVERY request
    // the page makes — manifest, segments, keys and licence — like Android's DataSource does.
    DisposableEffect(stream) {
        val resourceHandler = object : org.cef.handler.CefResourceRequestHandlerAdapter() {
            override fun onBeforeResourceLoad(
                browser: CefBrowser?, frame: org.cef.browser.CefFrame?, request: CefRequest?
            ): Boolean {
                val u = request?.url.orEmpty()
                if (u.startsWith("http://") || u.startsWith("https://")) applyHeaders(request, stream)
                return false
            }
        }
        val handler = object : CefRequestHandlerAdapter() {
            override fun getResourceRequestHandler(
                browser: CefBrowser?, frame: org.cef.browser.CefFrame?, request: CefRequest?,
                isNavigation: Boolean, isDownload: Boolean, requestInitiator: String?,
                disableDefaultHandling: org.cef.misc.BoolRef?
            ): org.cef.handler.CefResourceRequestHandler = resourceHandler
        }
        client.addRequestHandler(handler)
        onDispose { client.removeRequestHandler() }
    }

    SwingPanel(
        modifier = modifier.fillMaxSize(),
        factory = {
            JPanel(BorderLayout()).apply { add(browser.uiComponent, BorderLayout.CENTER) }
        }
    )
}

private fun applyHeaders(req: CefRequest?, s: StreamConfig) {
    req ?: return
    val extra = s.allHeaders()
    if (extra.isEmpty()) return
    val map = HashMap<String, String>()
    req.getHeaderMap(map)
    extra.forEach { (k, v) ->
        map.keys.firstOrNull { it.equals(k, true) }?.let { map.remove(it) }
        map[k] = v
    }
    req.setHeaderMap(map)
}

/** Copies the bundled player page out of the jar once per run (Chromium cannot open jar: URLs). */
internal object ShakaPage {
    @Volatile private var cached: java.io.File? = null
    fun file(): java.io.File = cached ?: synchronized(this) {
        cached ?: run {
            val dir = java.io.File(System.getProperty("java.io.tmpdir"), "apix-web").apply { mkdirs() }
            val out = java.io.File(dir, "shaka_player.html")
            val stream = ShakaPage::class.java.getResourceAsStream("/web/shaka_player.html")
                ?: error("shaka_player.html missing from resources")
            stream.use { input -> out.outputStream().use { input.copyTo(it) } }
            out.also { cached = it }
        }
    }
}

/**
 * Same key formats the Android player accepts: separate KID + KEY, `kid:key` in either field,
 * several pairs separated by commas/new lines, a ClearKey JSON `{keys:[{kid,k}]}` (base64url)
 * or a `data:` licence URI holding that JSON. Output: `kid:key,kid:key` in hex.
 */
internal object DrmKeys {
    private fun hex(raw: String): String = raw.replace(Regex("[^a-fA-F0-9]"), "").lowercase()
    private fun b64urlToHex(raw: String): String = runCatching {
        val pad = raw.replace('-', '+').replace('_', '/').let { it + "=".repeat((4 - it.length % 4) % 4) }
        java.util.Base64.getDecoder().decode(pad).joinToString("") { "%02x".format(it) }
    }.getOrDefault("")

    private fun fromJson(raw: String): List<Pair<String, String>> = runCatching {
        val o = org.json.JSONObject(raw)
        val arr = o.optJSONArray("keys") ?: return@runCatching emptyList()
        (0 until arr.length()).mapNotNull { i ->
            val k = arr.optJSONObject(i) ?: return@mapNotNull null
            val kid = k.optString("kid"); val key = k.optString("k")
            if (kid.isBlank() || key.isBlank()) null
            else (if (kid.length == 32 && hex(kid).length == 32) hex(kid) else b64urlToHex(kid)) to
                 (if (key.length == 32 && hex(key).length == 32) hex(key) else b64urlToHex(key))
        }
    }.getOrDefault(emptyList())

    fun pairs(s: StreamConfig): List<Pair<String, String>> {
        val out = LinkedHashSet<Pair<String, String>>()
        val kid = s.drmKeyId?.trim().orEmpty()
        val key = s.drmKey?.trim().orEmpty()
        fun parseList(text: String) {
            if (text.trimStart().startsWith("{")) { out += fromJson(text); return }
            text.split(',', '\n', ';', ' ').map { it.trim() }.filter { it.contains(':') }.forEach { pair ->
                val (a, b) = pair.split(':', limit = 2)
                if (hex(a).length == 32 && hex(b).length == 32) out += hex(a) to hex(b)
            }
        }
        if (kid.isNotEmpty() && key.isNotEmpty() && !kid.contains(':') && !key.contains(':') && !key.startsWith("{")) {
            if (hex(kid).length == 32 && hex(key).length == 32) out += hex(kid) to hex(key)
        }
        parseList(key); parseList(kid)
        s.drmLicenseUrl?.takeIf { it.startsWith("data:") }?.let { uri ->
            val body = uri.substringAfter(",")
            val json = if (uri.substringBefore(",").contains("base64"))
                runCatching { String(java.util.Base64.getDecoder().decode(body)) }.getOrDefault("")
            else java.net.URLDecoder.decode(body, "UTF-8")
            out += fromJson(json)
        }
        return out.toList()
    }

    fun clearKeyParam(s: StreamConfig): String = pairs(s).joinToString(",") { "${it.first}:${it.second}" }
}
