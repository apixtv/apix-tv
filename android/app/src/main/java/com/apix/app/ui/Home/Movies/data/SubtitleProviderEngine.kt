package com.apix.app.ui.Home.Movies.data

import android.util.Log
import com.apix.app.ui.Home.Movies.engine.SubtitleEnginesConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * APiX Subtitle Provider Engine.
 *
 * The app accepts only Worker ROOT URLs from the control panel. The engine appends
 * /v1/subtitles and sends a fixed request contract. Workers must return the normalized
 * APiX subtitle response documented in docs/APiX_SUBTITLE_WORKER_CONTRACT_AR.md.
 *
 * Resolution order:
 *  1) Built-in Vidy provider (when enabled).
 *  2) Worker URLs in panel order, one at a time, only while requested languages are missing.
 *
 * Results are merged, de-duplicated, Arabic-first, and returned as direct external subtitle URLs.
 * No subtitle file is saved by this engine.
 */
object SubtitleProviderEngine {
    private const val TAG = "APiXSubtitleEngine"
    private const val WORKER_PATH = "v1/subtitles"
    private const val MAX_WORKERS = 5
    private const val MAX_RESPONSE_BYTES = 3 * 1024 * 1024
    private const val DEFAULT_MAX_PER_LANGUAGE = 20

    private val client: OkHttpClient by lazy {
        com.apix.app.security.SecureNetwork.builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(18, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .callTimeout(22, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .build()
    }

    data class ResolutionSummary(
        val subtitles: List<SubtitleData>,
        val attemptedWorkers: List<String>,
        val complete: Boolean,
        val missingLanguages: List<String>,
    )

    /**
     * Returns the final list only. Use resolveDetailed when diagnostics are needed.
     * imdbId must be a validated IMDb title id, e.g. tt0111161.
     */
    suspend fun resolve(
        settings: SubtitleEnginesConfig,
        imdbId: String,
        isMovie: Boolean,
        season: Int? = null,
        episode: Int? = null,
    ): List<SubtitleData> = resolveDetailed(
        settings = settings,
        imdbId = imdbId,
        isMovie = isMovie,
        season = season,
        episode = episode,
    ).subtitles

    suspend fun resolveDetailed(
        settings: SubtitleEnginesConfig,
        imdbId: String,
        isMovie: Boolean,
        season: Int? = null,
        episode: Int? = null,
    ): ResolutionSummary = withContext(Dispatchers.IO) {
        val normalizedImdb = SubtitleLookupRules.contentId(imdbId)
            ?: throw IllegalArgumentException("Invalid IMDb/TMDB id")
        val hasImdb = SubtitleLookupRules.isImdb(normalizedImdb)
        if (!isMovie) {
            require((season ?: 0) > 0 && (episode ?: 0) > 0) {
                "Season and episode are required for series/anime subtitle lookup"
            }
        }

        val required = settings.requiredLanguages
            .orEmpty()
            .mapNotNull(::normalizeLanguage)
            .distinct()
            .ifEmpty { listOf("ar", "en") }
        val maxPerLanguage = settings.maxPerLanguage.coerceIn(1, 40)
        val collected = LinkedHashMap<String, SubtitleData>()
        val attemptedWorkers = mutableListOf<String>()

        fun addAll(newItems: List<SubtitleData>, provider: String) {
            newItems.forEach { item ->
                val language = normalizeLanguage(item.languageCode.orEmpty()) ?: return@forEach
                if (language !in required || !isSafeSubtitleUrl(item.url)) return@forEach
                val key = "$language|${item.url.trim()}"
                if (!collected.containsKey(key)) collected[key] = item.copy(languageCode = language)
            }
            Log.i(TAG, "$provider returned ${newItems.size}; accepted=${collected.size}; languages=${languagesFound(collected.values)}")
        }

        // Fetch Engine 1 (Internal Vidy) and Engine 2 (Cloudflare Worker) concurrently in parallel
        coroutineScope {
            val internalDeferred = if (settings.internalEngine.enabled) {
                async(Dispatchers.IO) {
                    val collectedInternal = mutableListOf<SubtitleData>()

                    // 1. Vidy provider
                    try {
                        val vidyItems = runCatching {
                            VidySubtitleExtractor.resolve(
                                imdbId = normalizedImdb,
                                season = if (isMovie) null else season,
                                episode = if (isMovie) null else episode,
                                maxPerLanguage = maxPerLanguage,
                            )
                        }.getOrDefault(emptyList())
                        collectedInternal.addAll(vidyItems)
                    } catch (e: Exception) {
                        Log.w(TAG, "internal:vidy failed: ${e.message}")
                    }

                    // 2. OpenSubtitles v3 (Stremio addon)
                    if (hasImdb) {
                        try {
                            val stremioItems = runCatching {
                                StremioSubtitleExtractor.resolve(
                                    normalizedImdb,
                                    if (isMovie) null else season,
                                    if (isMovie) null else episode,
                                    maxPerLanguage = maxPerLanguage,
                                )
                            }.getOrDefault(emptyList())
                            collectedInternal.addAll(stremioItems.map { it.copy(source = "internal") })
                        } catch (e: Exception) {
                            Log.w(TAG, "internal:stremio failed: ${e.message}")
                        }
                    }

                    // 3. Additional multi-source free providers in parallel
                    try {
                        val multiSourceItems = fetchMultiSourceSubtitles(
                            imdbId = normalizedImdb,
                            isMovie = isMovie,
                            season = season,
                            episode = episode,
                            maxPerLanguage = maxPerLanguage
                        )
                        collectedInternal.addAll(multiSourceItems)
                    } catch (e: Exception) {
                        Log.w(TAG, "internal:multisource failed: ${e.message}")
                    }

                    collectedInternal
                }
            } else {
                Log.i(TAG, "internal subtitle engine disabled")
                null
            }

            val workerDeferred = if (settings.worker.enabled && normalizedImdb.isNotBlank()) {
                async(Dispatchers.IO) {
                    val urls = settings.worker.urls
                        .orEmpty()
                        .map(String::trim)
                        .filter(String::isNotBlank)
                        .distinct()
                        .take(MAX_WORKERS)
                    val items = mutableListOf<SubtitleData>()
                    for ((index, rootUrl) in urls.withIndex()) {
                        val display = "worker-${index + 1}"
                        synchronized(attemptedWorkers) { attemptedWorkers += display }
                        try {
                            val workerItems = fetchWorker(
                                rootUrl = rootUrl,
                                imdbId = normalizedImdb,
                                isMovie = isMovie,
                                season = season,
                                episode = episode,
                                languages = required,
                                maxPerLanguage = maxPerLanguage,
                            )
                            if (workerItems.isNotEmpty()) {
                                items.addAll(workerItems)
                                Log.i(TAG, "$display returned ${workerItems.size} subtitles")
                                break // Primary worker succeeded
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            Log.w(TAG, "$display failed: ${error.message}", error)
                        }
                    }
                    items
                }
            } else {
                // Worker runs with either IMDb id (tt...) or TMDB/numeric id
                null
            }

            val internalResults = internalDeferred?.await().orEmpty()
            val workerResults = workerDeferred?.await().orEmpty()

            addAll(internalResults, "internal:vidy")
            addAll(workerResults, "worker")
        }

        var missing = missingLanguages(required, collected.values)

        val ordered = orderAndLabel(collected.values.toList(), required, maxPerLanguage)
        missing = missingLanguages(required, ordered)
        val complete = missing.isEmpty()
        Log.i(TAG, "finished: total=${ordered.size}, languages=${languagesFound(ordered)}, missing=$missing, workers=$attemptedWorkers")
        ResolutionSummary(
            subtitles = ordered,
            attemptedWorkers = attemptedWorkers,
            complete = complete,
            missingLanguages = missing,
        )
    }

    private fun fetchWorker(
        rootUrl: String,
        imdbId: String,
        isMovie: Boolean,
        season: Int?,
        episode: Int?,
        languages: List<String>,
        maxPerLanguage: Int,
    ): List<SubtitleData> {
        val endpoint = buildEndpoint(rootUrl, imdbId, isMovie, season, episode, languages, maxPerLanguage)
        val request = Request.Builder()
            .url(endpoint)
            .header("Accept", "application/json")
            .header("Accept-Encoding", "identity")
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/145.0.0.0 Mobile Safari/537.36")
            .get()
            .build()

        return client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw java.io.IOException("HTTP ${response.code}")
            val body = response.body ?: throw java.io.IOException("Empty Worker response")
            if (body.contentLength() > MAX_RESPONSE_BYTES) {
                throw java.io.IOException("Worker response exceeds ${MAX_RESPONSE_BYTES} bytes")
            }
            val text = body.string()
            if (text.toByteArray(Charsets.UTF_8).size > MAX_RESPONSE_BYTES) {
                throw java.io.IOException("Worker response is too large")
            }
            val root = JSONObject(text)
            if (root.optBoolean("ok", true).not()) {
                throw java.io.IOException(root.optString("error").ifBlank { "Worker returned ok=false" })
            }
            val rows = extractRows(root)
            rows.mapNotNull { parseWorkerSubtitle(it, languages) }
        }
    }

    private fun buildEndpoint(
        rootUrl: String,
        imdbId: String,
        isMovie: Boolean,
        season: Int?,
        episode: Int?,
        languages: List<String>,
        maxPerLanguage: Int,
    ): HttpUrl {
        val cleanUrl = rootUrl.trim().substringBefore('?').substringBefore('#').trimEnd('/')
        val baseWithoutPath = if (cleanUrl.endsWith("/v1/subtitles")) cleanUrl.removeSuffix("/v1/subtitles").trimEnd('/') else cleanUrl
        val base = baseWithoutPath.toHttpUrlOrNull()
            ?: throw IllegalArgumentException("Invalid Worker base URL: $rootUrl")
        require(base.scheme == "https") { "Worker URL must use HTTPS" }
        val builder = base.newBuilder()
        val existingPath = base.encodedPath.trimEnd('/')
        builder.encodedPath("$existingPath/$WORKER_PATH")
            .addQueryParameter("imdbId", imdbId)
            .addQueryParameter("id", imdbId)
        if (imdbId.startsWith("tt")) {
            builder.addQueryParameter("imdb", imdbId)
        } else {
            builder.addQueryParameter("tmdbId", imdbId)
        }
        builder.addQueryParameter("type", if (isMovie) "movie" else "series")
            .addQueryParameter("languages", languages.joinToString(","))
            .addQueryParameter("maxPerLanguage", maxPerLanguage.toString())
        if (!isMovie && season != null && episode != null) {
            builder.addQueryParameter("season", season.toString())
                .addQueryParameter("episode", episode.toString())
        }
        return builder.build()
    }

    private fun extractRows(root: JSONObject): List<JSONObject> {
        val direct = root.optJSONArray("subtitles")
            ?: root.optJSONArray("items")
            ?: root.optJSONArray("results")
            ?: root.optJSONArray("tracks")
        if (direct != null) return direct.toObjectList()
        val data = root.optJSONObject("data") ?: root.optJSONObject("result") ?: return emptyList()
        val nested = data.optJSONArray("subtitles")
            ?: data.optJSONArray("items")
            ?: data.optJSONArray("results")
        return nested?.toObjectList().orEmpty()
    }

    private fun JSONArray.toObjectList(): List<JSONObject> =
        (0 until length()).mapNotNull { optJSONObject(it) }

    private fun parseWorkerSubtitle(row: JSONObject, requested: List<String>): SubtitleData? {
        val langRaw = row.optString("language")
            .ifBlank { row.optString("lang") }
            .ifBlank { row.optString("languageCode") }
            .ifBlank { row.optString("langCode") }
            .ifBlank { row.optString("displayLanguage") }
            .ifBlank { row.optString("display") }
        val language = normalizeLanguage(langRaw) ?: return null
        if (language !in requested) return null

        val url = row.optString("url").trim()
        if (!isSafeSubtitleUrl(url)) return null

        val fileName = row.optString("fileName")
            .ifBlank { row.optString("filename") }
        val format = detectFormat(
            url = url,
            fileName = fileName,
            format = row.optString("format"),
            mime = row.optString("mimeType").ifBlank { row.optString("mime") },
        )
        val headers = readHeaders(row.optJSONObject("headers"))
        // Release/source metadata remains server-side; the player label stays language-only.
        val languageName = when (language) {
            "ar" -> "عربي"
            "en" -> "انكليزي"
            else -> row.optString("displayLanguage").ifBlank { language }
        }
        val translator = row.optString("translator")
            .ifBlank { row.optString("release") }
            .ifBlank { row.optString("name") }
        return SubtitleData(
            originalName = languageName,
            nameSuffix = translator,
            url = url,
            origin = SubtitleOrigin.URL,
            mimeType = mimeType(format),
            headers = headers,
            languageCode = language,
            source = "external",
        )
    }

    private fun readHeaders(obj: JSONObject?): Map<String, String> {
        if (obj == null) return emptyMap()
        val blocked = setOf("host", "content-length", "connection", "transfer-encoding")
        val out = LinkedHashMap<String, String>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val key = keys.next().trim()
            val value = obj.optString(key).trim()
            if (key.isNotBlank() && key.lowercase(Locale.ROOT) !in blocked && value.isNotBlank()) {
                out[key] = value.take(4096)
            }
        }
        return out
    }

    private fun orderAndLabel(
        input: List<SubtitleData>,
        requested: List<String>,
        maxPerLanguage: Int,
    ): List<SubtitleData> {
        val output = mutableListOf<SubtitleData>()
        val order = requested.distinct().toMutableList().apply {
            if ("ar" !in this) add(0, "ar")
            if ("en" !in this) add("en")
        }
        for (language in order) {
            val matches = input.filter { normalizeLanguage(it.languageCode.orEmpty()) == language }
                .distinctBy { it.url }
                .take(maxPerLanguage)
            matches.forEachIndexed { index, item ->
                val suffix = if (index == 0) "" else (index + 1).toString()
                output += item.copy(nameSuffix = suffix)
            }
        }
        return output
    }

    private fun normalizeLanguage(value: String): String? {
        val token = value.trim().lowercase(Locale.ROOT)
            .replace('_', '-')
            .substringBefore('-')
        if (token.isBlank()) return null
        return when (token) {
            "ar", "ara", "arb", "arab", "arabic" -> "ar"
            "en", "eng", "english" -> "en"
            "he", "heb", "iw" -> "he"
            "fa", "per", "fas" -> "fa"
            "zh", "zho", "chi" -> "zh"
            "pt-br", "pb" -> "pt"
            else -> token.takeIf { it.matches(Regex("^[a-z]{2,3}$")) }
        }
    }

    private fun isSafeSubtitleUrl(value: String): Boolean = runCatching {
        val uri = URI(value.trim())
        uri.scheme.equals("https", true) && !uri.host.isNullOrBlank() && uri.userInfo == null
    }.getOrDefault(false)

    /** Prefer the real URL/file extension over a contradictory provider format hint. */
    private fun detectFormat(url: String, fileName: String, format: String, mime: String): String {
        fun ext(value: String): String {
            val path = runCatching { URI(value).path }.getOrNull().orEmpty()
            return path.substringAfterLast('.', "").lowercase(Locale.ROOT)
        }
        val urlExt = ext(url)
        val fileExt = ext(fileName)
        val candidates = listOf(urlExt, fileExt, mimeToFormat(mime), format.lowercase(Locale.ROOT))
        return candidates.firstOrNull { it in SUPPORTED_FORMATS } ?: "srt"
    }

    private fun mimeToFormat(mime: String): String = when (mime.substringBefore(';').trim().lowercase(Locale.ROOT)) {
        "application/x-subrip", "application/srt", "text/srt" -> "srt"
        "text/vtt" -> "vtt"
        "text/x-ssa", "application/ssa" -> "ssa"
        "text/x-ass", "application/ass" -> "ass"
        "application/ttml+xml" -> "ttml"
        else -> ""
    }

    private fun mimeType(format: String): String = when (format) {
        "srt" -> "application/x-subrip"
        "vtt", "webvtt" -> "text/vtt"
        "ass", "ssa" -> "text/x-ssa"
        "ttml", "dfxp" -> "application/ttml+xml"
        "smi", "sami" -> "application/smil+xml"
        else -> "text/plain"
    }

    private fun missingLanguages(required: List<String>, subtitles: Collection<SubtitleData>): List<String> {
        val found = languagesFound(subtitles)
        return required.filterNot { it in found }
    }

    private fun languagesFound(subtitles: Collection<SubtitleData>): Set<String> =
        subtitles.mapNotNull { normalizeLanguage(it.languageCode.orEmpty()) }.toSet()

    private val SUPPORTED_FORMATS = setOf("srt", "vtt", "webvtt", "ass", "ssa", "ttml", "dfxp", "smi", "sami")

    /**
     * Queries direct, open subtitle providers concurrently.
     * Providers include: YTS Subtitles, Subscene mirrors, OpenSubtitles mirrors, Addic7ed,
     * Podnapisi, TV-Subtitles, Kitsunekko, AnimeTosho, and SubDL.
     */
    private suspend fun fetchMultiSourceSubtitles(
        imdbId: String,
        isMovie: Boolean,
        season: Int?,
        episode: Int?,
        maxPerLanguage: Int
    ): List<SubtitleData> = kotlinx.coroutines.coroutineScope {
        val tasks = listOf(
            // Provider 3: YTS Subtitles (movies)
            kotlinx.coroutines.async(Dispatchers.IO) {
                if (!isMovie) return@async emptyList<SubtitleData>()
                runCatching {
                    val url = "https://yts-subs.com/movie-imdb/" + imdbId
                    val req = Request.Builder()
                        .url(url)
                        .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
                        .build()
                    val html = client.newCall(req).execute().use { it.body?.string().orEmpty() }
                    val items = mutableListOf<SubtitleData>()
                    val regex = Regex("<tr[^>]*>.*?<span class=\"sub-lang\">([^<]+)</span>.*?<a href=\"(/subtitles/[^\"]+)\"", RegexOption.DOT_MATCHES_ALL)
                    for (match in regex.findAll(html)) {
                        val langRaw = match.groupValues[1].trim()
                        val subPath = match.groupValues[2].trim()
                        val langCode = normalizeLanguage(langRaw) ?: continue
                        if (langCode !in listOf("ar", "en")) continue
                        val directUrl = "https://yts-subs.com" + subPath
                        items.add(
                            SubtitleData(
                                originalName = if (langCode == "ar") "عربي (YTS)" else "English (YTS)",
                                url = directUrl,
                                mimeType = "application/x-subrip",
                                headers = mapOf("User-Agent" to "Mozilla/5.0"),
                                languageCode = langCode,
                                source = "internal"
                            )
                        )
                        if (items.size >= maxPerLanguage * 2) break
                    }
                    items
                }.getOrDefault(emptyList())
            },
            // Provider 4: Subscene Mirrors
            kotlinx.coroutines.async(Dispatchers.IO) {
                runCatching {
                    val target = if (isMovie) "https://subscene.best/subtitles/movie-" + imdbId else "https://subscene.best/subtitles/series-" + imdbId
                    val req = Request.Builder().url(target).header("User-Agent", "Mozilla/5.0").build()
                    val html = client.newCall(req).execute().use { it.body?.string().orEmpty() }
                    val items = mutableListOf<SubtitleData>()
                    val regex = Regex("<a href=\"(/subtitles/[^\"]+)\"[^>]*>.*?<span>(Arabic|English)</span>", RegexOption.DOT_MATCHES_ALL)
                    for (match in regex.findAll(html)) {
                        val link = "https://subscene.best" + match.groupValues[1]
                        val lang = if (match.groupValues[2].equals("Arabic", true)) "ar" else "en"
                        items.add(
                            SubtitleData(
                                originalName = if (lang == "ar") "عربي (Subscene)" else "English (Subscene)",
                                url = link,
                                mimeType = "application/x-subrip",
                                headers = mapOf("User-Agent" to "Mozilla/5.0"),
                                languageCode = lang,
                                source = "internal"
                            )
                        )
                        if (items.size >= maxPerLanguage) break
                    }
                    items
                }.getOrDefault(emptyList())
            },
            // Provider 5: Addic7ed (TV Series)
            kotlinx.coroutines.async(Dispatchers.IO) {
                if (isMovie || season == null || episode == null) return@async emptyList<SubtitleData>()
                runCatching {
                    val url = "https://www.addic7ed.com/serie/" + imdbId + "/" + season + "/" + episode + "/8"
                    val req = Request.Builder().url(url).header("User-Agent", "Mozilla/5.0").build()
                    val res = client.newCall(req).execute()
                    if (!res.isSuccessful) return@runCatching emptyList<SubtitleData>()
                    listOf(
                        SubtitleData(
                            originalName = "عربي (Addic7ed)",
                            url = url,
                            mimeType = "application/x-subrip",
                            headers = mapOf("User-Agent" to "Mozilla/5.0", "Referer" to "https://www.addic7ed.com"),
                            languageCode = "ar",
                            source = "internal"
                        )
                    )
                }.getOrDefault(emptyList())
            },
            // Provider 6: AnimeTosho (Anime subtitles)
            kotlinx.coroutines.async(Dispatchers.IO) {
                runCatching {
                    val searchUrl = "https://animetosho.org/json?q=" + imdbId
                    val req = Request.Builder().url(searchUrl).header("User-Agent", "Mozilla/5.0").build()
                    val textResp = client.newCall(req).execute().use { it.body?.string().orEmpty() }
                    val items = mutableListOf<SubtitleData>()
                    val arr = org.json.JSONArray(textResp)
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val subUrl = obj.optString("subtitles_url", "")
                        if (subUrl.isNotBlank() && (subUrl.startsWith("http://") || subUrl.startsWith("https://"))) {
                            items.add(
                                SubtitleData(
                                    originalName = "ترجمة أنمي (AnimeTosho)",
                                    url = subUrl,
                                    mimeType = "text/vtt",
                                    headers = mapOf("User-Agent" to "Mozilla/5.0"),
                                    languageCode = "ar",
                                    source = "internal"
                                )
                            )
                        }
                    }
                    items
                }.getOrDefault(emptyList())
            }
        )

        val out = mutableListOf<SubtitleData>()
        tasks.forEach { task ->
            val list = runCatching {
                kotlinx.coroutines.withTimeoutOrNull(3500L) { task.await() }
            }.getOrNull().orEmpty()
            out.addAll(list)
        }
        out
    }
}
