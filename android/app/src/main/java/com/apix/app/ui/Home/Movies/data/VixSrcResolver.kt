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
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

/**
 * VixSrc resolver.
 *
 * IMPORTANT:
 * VixSrc exposes a master playlist through window.masterPlaylist (url/token/expires).
 * Keep that master playlist as ONE adaptive HLS source. ExoPlayer then discovers all video
 * qualities and the alternate audio renditions itself. Returning the individual video/audio
 * child playlists as independent ExtractorLinks breaks the HLS audio/video pairing.
 */
object VixSrcResolver {
    private const val TAG = "VixSrc"
    private const val BASE = "https://vixsrc.to"
    private const val SOURCE_NAME = "VixSrc"
    private const val TIMEOUT_MS = 35_000L
    private const val UA =
        "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/120.0.0.0 Mobile Safari/537.36"

    private val manifestClient by lazy {
        com.apix.app.security.SecureNetwork.builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(18, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private data class ManifestProbe(
        val url: String,
        val isMaster: Boolean,
        val videoHeights: List<Int>,
        val audioRenditionCount: Int,
        val subtitles: List<Pair<String, String>> = emptyList(),
    )

    private data class StreamVariant(val url: String, val height: Int)

    private val MASTER_PLAYLIST_SCRIPT = """
        (function () {
          try {
            var p = window.masterPlaylist;
            var html = document.documentElement ? document.documentElement.innerHTML : "";
            var url = "", token = "", expires = "";
            if (typeof p === "string") url = p;
            else if (p) {
              url = p.url || p.src || p.playlistUrl || p.playlist || "";
              token = p.token || "";
              expires = p.expires == null ? "" : String(p.expires);
            }
            if (!url) {
              var um = html.match(/(?:url|src)\s*[:=]\s*['\"]([^'\"]*(?:playlist|m3u8)[^'\"]*)['\"]/i);
              if (um) url = um[1];
            }
            if (!token) {
              var tm = html.match(/['\"]?token['\"]?\s*[:=]\s*['\"]([^'\"]+)['\"]/i);
              if (tm) token = tm[1];
            }
            if (!expires) {
              var em = html.match(/['\"]?expires['\"]?\s*[:=]\s*['\"]([^'\"]+)['\"]/i);
              if (em) expires = em[1];
            }
            if (!url) return "";
            return JSON.stringify({url: url, token: token, expires: expires});
          } catch (e) { return ""; }
        })();
    """.trimIndent()

    private val MUTE_MEDIA_SCRIPT = """
        (function() {
            function muteMedia() {
                var elements = document.querySelectorAll('video, audio');
                for (var i = 0; i < elements.length; i++) {
                    elements[i].muted = true; elements[i].volume = 0; elements[i].pause();
                }
            }
            muteMedia();
            if (!window.__apixMuteMedia) {
                window.__apixMuteMedia = true;
                window.addEventListener('DOMContentLoaded', muteMedia);
                window.addEventListener('load', muteMedia);
                setInterval(muteMedia, 300);
            }
        })();
    """.trimIndent()

    private val PAGE_SUBTITLE_TRACKS_SCRIPT = """
        (function() {
          var out = [];
          try {
            var tracks = document.querySelectorAll('track');
            for (var i = 0; i < tracks.length; i++) {
              var t = tracks[i];
              var u = t.src || t.getAttribute('src') || '';
              var l = t.srclang || t.getAttribute('label') || '';
              if (u) out.push({ url: u, language: l });
            }
          } catch(e) {}
          try {
            if (window.masterPlaylist && typeof window.masterPlaylist === 'object') {
              var mp = window.masterPlaylist;
              var subs = mp.subtitles || mp.tracks || [];
              for (var s = 0; s < subs.length; s++) {
                var sub = subs[s];
                if (sub && (sub.file || sub.url || sub.src)) {
                  out.push({ url: sub.file || sub.url || sub.src, language: sub.label || sub.language || sub.lang || '' });
                }
              }
            }
          } catch(e) {}
          try {
            var p = window.player || (window.jwplayer && typeof window.jwplayer === 'function' ? window.jwplayer() : null);
            if (p && typeof p.getTracks === 'function') {
              var pt = p.getTracks() || [];
              for (var j = 0; j < pt.length; j++) {
                var tr = pt[j];
                if (tr && (tr.file || tr.src)) {
                  out.push({ url: tr.file || tr.src, language: tr.label || tr.language || '' });
                }
              }
            }
          } catch(e) {}
          try {
            var scripts = document.querySelectorAll('script');
            for (var k = 0; k < scripts.length; k++) {
              var txt = scripts[k].textContent || '';
              var matches = txt.match(/https?:\/\/[^\s"'<>]+\.(?:vtt|srt)[^\s"'<>]*/gi);
              if (matches) {
                for (var m = 0; m < matches.length; m++) {
                  out.push({ url: matches[m], language: '' });
                }
              }
            }
          } catch(e) {}
          return JSON.stringify(out);
        })();
    """.trimIndent()

    fun pageUrl(tmdbId: Int, isMovie: Boolean, season: Int?, episode: Int?): String? {
        if (tmdbId <= 0) return null
        return if (isMovie) "$BASE/movie/$tmdbId" else {
            val s = season ?: return null
            val e = episode ?: return null
            "$BASE/tv/$tmdbId/$s/$e"
        }
    }

    fun detectLanguage(rawLanguage: String?, url: String): String {
        val text = "${rawLanguage.orEmpty()} $url".lowercase(Locale.ROOT)
        val clean = rawLanguage.orEmpty().trim().lowercase(Locale.ROOT).substringBefore('-').substringBefore('_')
        return when {
            clean in setOf("ar", "ara", "arb") || text.contains("arabic") || text.contains("عرب") ||
                Regex("""(?:^|[/_.-])(?:ar|ara)(?:[/_.-]|$)""", RegexOption.IGNORE_CASE).containsMatchIn(url) ||
                Regex("""[?&](?:lang|srclang|language)=ar""", RegexOption.IGNORE_CASE).containsMatchIn(url) -> "ar"
            clean in setOf("en", "eng") || text.contains("english") || text.contains("إنجليز") || text.contains("انكليز") ||
                Regex("""(?:^|[/_.-])(?:en|eng)(?:[/_.-]|$)""", RegexOption.IGNORE_CASE).containsMatchIn(url) ||
                Regex("""[?&](?:lang|srclang|language)=en""", RegexOption.IGNORE_CASE).containsMatchIn(url) -> "en"
            else -> "und"
        }
    }

    private fun looksLikePlaylist(url: String): Boolean {
        val normalized = url.substringBefore('#').lowercase(Locale.ROOT)
        val path = normalized.substringBefore('?')
        return path.endsWith(".m3u8") || path.contains("/playlist/") ||
            normalized.contains("type=master") || normalized.contains("type=video") ||
            normalized.contains("rendition=")
    }

    private fun looksLikeSubtitle(url: String): Boolean {
        val path = url.substringBefore('?').substringBefore('#').lowercase(Locale.ROOT)
        return path.endsWith(".vtt") || path.endsWith(".srt") || path.endsWith(".ass") ||
            path.endsWith(".ssa")
    }

    private fun looksLikeAudioPlaylist(url: String): Boolean {
        val lower = url.lowercase(Locale.ROOT)
        return lower.contains("type=audio") ||
            Regex("""(?:^|[/_.?&=-])(?:audio|audioonly|audio-only|sound|aac)(?:[/_.?&=-]|$)""")
                .containsMatchIn(lower)
    }

    private fun qualityHeight(value: String): Int {
        val normalized = value.lowercase(Locale.ROOT)
        val resolution = Regex("""(?:^|[^0-9])(\d{3,4})x(\d{3,4})(?:[^0-9]|$)""").find(normalized)
        resolution?.groupValues?.getOrNull(2)?.toIntOrNull()?.let { return it }
        if (normalized.contains("4k") || normalized.contains("2160") || normalized.contains("uhd")) return 2160
        return Regex("""(4320|2160|1440|1080|720|576|540|480|360)""")
            .find(normalized)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
    }

    /**
     * The inline player object is the authoritative master URL. VixSrc signs it with token and
     * expires, then expects h=1 and lang=en. Existing query parameters (including b=1) are kept.
     */
    private fun buildMasterPlaylistUrl(jsValue: String): String? = runCatching {
        val jsonText = JSONTokener(jsValue).nextValue() as? String ?: return null
        if (jsonText.isBlank()) return null
        val data = JSONObject(jsonText)
        val rawUrl = data.optString("url").trim()
        if (!rawUrl.startsWith("https://")) return null

        val builder = rawUrl.toHttpUrl().newBuilder()
        data.optString("token").takeIf { it.isNotBlank() && it != "null" }?.let {
            builder.setQueryParameter("token", it)
        }
        data.optString("expires").takeIf { it.isNotBlank() && it != "null" }?.let {
            builder.setQueryParameter("expires", it)
        }
        builder.setQueryParameter("h", "1")
        builder.setQueryParameter("lang", "en")
        builder.build().toString()
    }.onFailure {
        Log.d(TAG, "Could not parse window.masterPlaylist: ${it.message}")
    }.getOrNull()

    private fun inspectManifest(url: String, cookie: String?): ManifestProbe? {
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

        val body = manifestClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("Manifest HTTP ${response.code}")
            }
            response.body?.string().orEmpty()
        }
        if (!body.trimStart('\uFEFF', ' ', '\n', '\r', '\t').startsWith("#EXTM3U")) return null

        val lines = body.lineSequence().map(String::trim).filter { it.isNotEmpty() }.toList()
        val isMaster = lines.any { it.startsWith("#EXT-X-STREAM-INF", ignoreCase = true) }
        val videoHeights = lines
            .filter { it.startsWith("#EXT-X-STREAM-INF", ignoreCase = true) }
            .map { qualityHeight(it) }
            .filter { it > 0 }
            .distinct()
            .sortedDescending()
        var audioCount = 0

        val extractedSubs = mutableListOf<Pair<String, String>>()
        lines.filter { it.startsWith("#EXT-X-MEDIA:", ignoreCase = true) }.forEach { line ->
            val type = Regex("(?i)(?:^|,)TYPE=([^,]+)").find(line)?.groupValues?.getOrNull(1)
                ?.trim('"', '\'')
            if (type.equals("AUDIO", ignoreCase = true)) {
                audioCount++
            } else if (type.equals("SUBTITLES", ignoreCase = true)) {
                val uriMatch = Regex("(?i)(?:^|,)URI=\"([^\"]+)\"").find(line)
                    ?: Regex("(?i)(?:^|,)URI=([^,]+)").find(line)
                val uri = uriMatch?.groupValues?.getOrNull(1)?.trim('"', '\'')
                val langMatch = Regex("(?i)(?:^|,)LANGUAGE=\"([^\"]+)\"").find(line)
                    ?: Regex("(?i)(?:^|,)NAME=\"([^\"]+)\"").find(line)
                    ?: Regex("(?i)(?:^|,)LANGUAGE=([^,]+)").find(line)
                    ?: Regex("(?i)(?:^|,)NAME=([^,]+)").find(line)
                val lang = langMatch?.groupValues?.getOrNull(1)?.trim('"', '\'')
                if (!uri.isNullOrBlank()) {
                    val resolved = runCatching { url.toHttpUrl().resolve(uri)?.toString() }.getOrNull() ?: uri
                    val detected = detectLanguage(lang, resolved)
                    if (detected in setOf("ar", "en")) {
                        extractedSubs.add(resolved to detected)
                    }
                }
            }
        }

        return ManifestProbe(
            url = url,
            isMaster = isMaster,
            videoHeights = videoHeights,
            audioRenditionCount = audioCount,
            subtitles = extractedSubs,
        )
    }

    /**
     * Return exactly one verified HLS master playlist. Individual child playlists are never
     * exposed as sources: VixSrc's video renditions can be video-only, while its audio renditions
     * are separate audio-only playlists. Media3 must receive the master to keep them paired.
     */
    private fun resolveVttFromPlaylist(subPlaylistUrl: String, cookie: String?): String {
        if (!subPlaylistUrl.contains(".m3u8", ignoreCase = true)) return subPlaylistUrl
        return runCatching {
            val req = Request.Builder()
                .url(subPlaylistUrl)
                .header("User-Agent", UA)
                .header("Referer", "$BASE/")
                .header("Origin", BASE)
                .apply { if (!cookie.isNullOrBlank()) header("Cookie", cookie) }
                .get()
                .build()
            val resp = manifestClient.newCall(req).execute().use { it.body?.string().orEmpty() }
            val vttLine = resp.lineSequence()
                .map(String::trim)
                .filter { it.isNotEmpty() && !it.startsWith("#") }
                .firstOrNull { it.contains(".vtt", ignoreCase = true) || it.contains(".srt", ignoreCase = true) }
            if (vttLine != null) {
                subPlaylistUrl.toHttpUrl().resolve(vttLine)?.toString() ?: subPlaylistUrl
            } else {
                subPlaylistUrl
            }
        }.getOrDefault(subPlaylistUrl)
    }

    private fun selectPlayableVariants(
        pageMasterUrl: String?,
        capturedUrls: List<String>,
        cookie: String?,
        onFoundSubtitle: (String, String) -> Unit = { _, _ -> },
    ): List<StreamVariant> {
        fun probe(url: String): ManifestProbe? = runCatching { inspectManifest(url, cookie) }
            .onFailure { Log.w(TAG, "Manifest inspect failed (${url.take(100)}): ${it.message}") }
            .getOrNull()

        if (!pageMasterUrl.isNullOrBlank()) {
            val pageProbe = probe(pageMasterUrl)
            pageProbe?.subtitles?.forEach { (subUrl, lang) ->
                val directSub = resolveVttFromPlaylist(subUrl, cookie)
                onFoundSubtitle(directSub, lang)
            }
            if (pageProbe?.isMaster == true) {
                Log.i(
                    TAG,
                    "Verified VixSrc page master: videoHeights=${pageProbe.videoHeights}, " +
                        "audioRenditions=${pageProbe.audioRenditionCount}, subs=${pageProbe.subtitles.size}; returning ONE adaptive URL"
                )
                return listOf(StreamVariant(pageMasterUrl, 0))
            }
            if (pageProbe == null) {
                Log.w(TAG, "Could not probe authoritative page master; passing it to Media3 as one adaptive HLS source")
                return listOf(StreamVariant(pageMasterUrl, 0))
            }
            Log.w(TAG, "window.masterPlaylist URL was not a master manifest; checking captured requests")
        }

        val capturedCandidates = capturedUrls.asSequence()
            .filter(::looksLikePlaylist)
            .filterNot(::looksLikeAudioPlaylist)
            .distinct()
            .take(32)
            .toList()
        val checked = capturedCandidates.mapNotNull { url -> probe(url)?.let { url to it } }
        checked.forEach { (_, probe) ->
            probe.subtitles.forEach { (subUrl, lang) ->
                val directSub = resolveVttFromPlaylist(subUrl, cookie)
                onFoundSubtitle(directSub, lang)
            }
        }
        val master = checked.firstOrNull { (_, manifest) -> manifest.isMaster }
        if (master != null) {
            val manifest = master.second
            Log.i(
                TAG,
                "Verified captured VixSrc master: videoHeights=${manifest.videoHeights}, " +
                    "audioRenditions=${manifest.audioRenditionCount}; returning ONE adaptive URL"
            )
            return listOf(StreamVariant(master.first, 0))
        }

        Log.e(
            TAG,
            "No HLS master playlist was found. Refusing child/audio-only renditions. " +
                "captured=${capturedUrls.size}, checked=${checked.size}"
        )
        return emptyList()
    }

    /** Returns one adaptive master link (preferred), plus subtitle tracks declared by VixSrc. */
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
        val emittedSubtitles = Collections.synchronizedSet(LinkedHashSet<String>())
        val languages = ConcurrentHashMap<String, String>()
        val commonHeaders = buildMap {
            put("User-Agent", UA)
            put("Referer", "$BASE/")
            put("Origin", BASE)
        }

        fun emitSubtitle(url: String, langCode: String) {
            if (langCode != "ar" && langCode != "en") return
            if (!emittedSubtitles.add(url)) return
            val path = url.substringBefore('?').lowercase(Locale.ROOT)
            onSub(
                SubtitleData(
                    originalName = if (langCode == "ar") "عربي" else "انكليزي",
                    nameSuffix = "",
                    url = url,
                    origin = SubtitleOrigin.URL,
                    mimeType = when {
                        path.endsWith(".srt") -> "application/x-subrip"
                        path.endsWith(".ass") || path.endsWith(".ssa") -> "text/x-ssa"
                        else -> "text/vtt"
                    },
                    headers = commonHeaders,
                    languageCode = langCode,
                )
            )
        }
        val pageCookies = java.util.concurrent.atomic.AtomicReference<String?>(null)
        val pageMaster = java.util.concurrent.atomic.AtomicReference<String?>(null)
        val masterProbeStarted = AtomicBoolean(false)

        withTimeoutOrNull(TIMEOUT_MS) {
            suspendCancellableCoroutine<Unit> { cont ->
                val finished = AtomicBoolean(false)
                var web: WebView? = null
                var finishTask: Runnable? = null

                fun finish() {
                    if (!finished.compareAndSet(false, true)) return
                    finishTask?.let(main::removeCallbacks)
                    main.post {
                        runCatching { web?.stopLoading(); web?.loadUrl("about:blank"); web?.destroy(); web = null }
                        web = null
                    }
                    if (cont.isActive) cont.resume(Unit)
                }

                fun scheduleFinish(delayMs: Long = 2_000L) {
                    finishTask?.let(main::removeCallbacks)
                    finishTask = Runnable { finish() }.also { main.postDelayed(it, delayMs) }
                }

                fun collectPageSubtitleTracks(view: WebView?) {
                    if (view == null || finished.get()) return
                    view.evaluateJavascript(PAGE_SUBTITLE_TRACKS_SCRIPT) { raw ->
                        runCatching {
                            val jsonText = JSONTokener(raw).nextValue() as? String ?: return@runCatching
                            val array = JSONArray(jsonText)
                            for (i in 0 until array.length()) {
                                val item = array.optJSONObject(i) ?: continue
                                val url = item.optString("url").trim()
                                val lang = item.optString("language").trim()
                                if (url.isBlank()) continue
                                subtitles.add(url)
                                if (lang.isNotBlank()) languages[url] = lang
                                val detected = detectLanguage(lang, url)
                                if (detected in setOf("ar", "en")) {
                                    emitSubtitle(url, detected)
                                }
                            }
                        }.onFailure { Log.d(TAG, "Could not read page subtitle tracks: ${it.message}") }
                    }
                }

                fun inspectPageMaster(view: WebView?, attemptsLeft: Int) {
                    if (view == null || finished.get()) return
                    view.evaluateJavascript(MASTER_PLAYLIST_SCRIPT) { value ->
                        val master = buildMasterPlaylistUrl(value)
                        if (!master.isNullOrBlank()) {
                            pageMaster.set(master)
                            playlistUrls.add(master)
                            collectPageSubtitleTracks(view)
                            Log.i(TAG, "Captured signed master playlist (window object or page script)")
                            scheduleFinish(1_200L)
                        } else if (attemptsLeft > 0 && !finished.get()) {
                            // The player creates window.masterPlaylist asynchronously after the
                            // document load. Poll briefly instead of stopping after first 2 sec.
                            main.postDelayed({ inspectPageMaster(view, attemptsLeft - 1) }, 500L)
                        } else {
                            collectPageSubtitleTracks(view)
                            scheduleFinish(1_500L)
                        }
                    }
                }

                cont.invokeOnCancellation {
                    if (finished.compareAndSet(false, true)) {
                        finishTask?.let(main::removeCallbacks)
                        main.post { runCatching { web?.stopLoading(); web?.loadUrl("about:blank"); web?.destroy(); web = null } }
                    }
                }

                main.post {
                    if (finished.get() || !cont.isActive) return@post
                    try {
                        val view = WebView(appContext)
                        web = view
                        view.settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            mediaPlaybackRequiresUserGesture = true
                            userAgentString = UA
                            cacheMode = WebSettings.LOAD_DEFAULT
                            blockNetworkImage = true
                        }
                        view.webViewClient = object : WebViewClient() {
                            override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                                if (!finished.get()) view?.evaluateJavascript(MUTE_MEDIA_SCRIPT, null)
                            }
                            override fun onPageFinished(view: WebView?, url: String?) {
                                if (finished.get()) return
                                view?.evaluateJavascript(MUTE_MEDIA_SCRIPT, null)
                                pageCookies.set(
                                    runCatching { CookieManager.getInstance().getCookie(page) }.getOrNull()
                                )
                                collectPageSubtitleTracks(view)
                                if (masterProbeStarted.compareAndSet(false, true)) {
                                    inspectPageMaster(view, attemptsLeft = 28)
                                }
                            }

                            override fun shouldInterceptRequest(
                                v: WebView?,
                                request: WebResourceRequest?,
                            ): WebResourceResponse? {
                                val requestUrl = request?.url?.toString() ?: return null
                                request.requestHeaders.entries.firstOrNull { it.key.equals("Cookie", true) }
                                    ?.value?.takeIf { it.isNotBlank() }?.let(pageCookies::set)

                                if (looksLikeSubtitle(requestUrl) || requestUrl.contains("subtitle", ignoreCase = true) || requestUrl.contains("/subs/", ignoreCase = true)) {
                                    subtitles.add(requestUrl)
                                    val detected = detectLanguage(null, requestUrl)
                                    if (detected in setOf("ar", "en")) {
                                        emitSubtitle(requestUrl, detected)
                                    }
                                }
                                if (looksLikePlaylist(requestUrl) && !looksLikeAudioPlaylist(requestUrl)) {
                                    playlistUrls.add(requestUrl)
                                }
                                return null
                            }
                        }
                        view.loadUrl(page, mapOf("Referer" to "$BASE/"))
                        // Hard ceiling for the WebView session. The master probe normally
                        // finishes sooner as soon as VixSrc publishes its signed URL.
                        scheduleFinish(22_000L)
                    } catch (t: Throwable) {
                        Log.w(TAG, "WebView failed: ${t.message}", t)
                        finish()
                    }
                }
            }
        }

        // Deliver captured Arabic/English subtitles immediately so the player
        // has access to them even if video manifest resolution takes longer or fails.
        synchronized(subtitles) { subtitles.toList() }.forEach { url ->
            val detected = detectLanguage(languages[url], url)
            if (detected in setOf("ar", "en")) {
                emitSubtitle(url, detected)
            }
        }

        val captured = synchronized(playlistUrls) { playlistUrls.toList() }
        val masterUrl = pageMaster.get()
        if (captured.isEmpty() && masterUrl.isNullOrBlank()) {
            Log.w(TAG, "No HLS playlist captured for $page")
            return
        }

        val cookies = pageCookies.get()
        val variants = withContext(Dispatchers.IO) {
            selectPlayableVariants(masterUrl, captured, cookies) { subUrl, lang ->
                emitSubtitle(subUrl, lang)
            }
        }
        if (variants.isEmpty()) {
            Log.w(TAG, "No playable video manifest found for $page")
            return
        }

        val requestHeaders = buildMap {
            put("User-Agent", UA)
            put("Referer", "$BASE/")
            put("Origin", BASE)
            cookies?.takeIf { it.isNotBlank() }?.let { put("Cookie", it) }
        }

        variants.forEach { variant ->
            val qualityName = "Auto"
            onLink(
                newExtractorLink(
                    SOURCE_NAME,
                    "$SOURCE_NAME $qualityName",
                    variant.url,
                    ExtractorLinkType.M3U8
                ) {
                    quality = variant.height
                    referer = "$BASE/"
                    headers = requestHeaders
                }
            )
        }

        synchronized(subtitles) { subtitles.toList() }.forEach { url ->
            val detected = detectLanguage(languages[url], url)
            if (detected in setOf("ar", "en")) {
                emitSubtitle(url, detected)
            }
        }
        Log.i(
            TAG,
            "VixSrc emitted ${variants.size} playable source link(s); " +
                "master=${!masterUrl.isNullOrBlank()}, candidates=${captured.size}"
        )
    }
}
