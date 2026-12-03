package com.apix.app.ui.Home.Movies.data

import android.util.Log
import com.apix.app.ui.Home.Movies.engine.SubtitleEnginesConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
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
        absoluteEpisode: Int? = null,
        aniListId: Int = 0,
        aniListEpisode: Int? = null,
        /** Anime-series-only: continue to the next Worker when a response has no Arabic. */
        continueWorkersUntilArabic: Boolean = false,
    ): List<SubtitleData> = resolveDetailed(
        settings = animeSettings,
        imdbId = imdbId,
        isMovie = isMovie,
        season = season,
        episode = episode,
        absoluteEpisode = absoluteEpisode,
        aniListId = aniListId,
        aniListEpisode = aniListEpisode,
        continueWorkersUntilArabic = continueWorkersUntilArabic,
    ).subtitles

    suspend fun resolveDetailed(
        settings: SubtitleEnginesConfig,
        imdbId: String,
        isMovie: Boolean,
        season: Int? = null,
        episode: Int? = null,
        /**
         * Anime only: the absolute episode number. IMDb/OpenSubtitles often lists long anime
         * as S01E1100 while TMDB splits them into seasons, so both numberings are tried.
         */
        absoluteEpisode: Int? = null,
        aniListId: Int = 0,
        aniListEpisode: Int? = null,
        /** Anime-series-only: partial Worker results do not stop Worker failover until Arabic arrives. */
        continueWorkersUntilArabic: Boolean = false,
    ): ResolutionSummary = withContext(Dispatchers.IO) {
        val normalizedImdb = SubtitleLookupRules.contentId(imdbId)
            ?: if (aniListId > 0) "" else throw IllegalArgumentException("Invalid IMDb/TMDB/AniList id")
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

        // Anime: IMDb numbering of this episode when it differs from TMDB's (null otherwise).
        val imdbMapped: Pair<Int, Int>? = if (!isMovie && hasImdb && (absoluteEpisode ?: 0) > 0) {
            runCatching { imdbEpisodeForAbsolute(normalizedImdb, absoluteEpisode!!) }.getOrNull()
                ?.takeIf { it != (season to episode) && it != (1 to absoluteEpisode) }
        } else null
        if (imdbMapped != null) {
            Log.i(TAG, "IMDb numbering for S${season}E${episode} (absolute=$absoluteEpisode) is S${imdbMapped.first}E${imdbMapped.second}")
        }

        // Fetch Engine 1 (Internal Vidy) and Engine 2 (Cloudflare Worker) concurrently in parallel
        coroutineScope {
            val internalDeferred = if (settings.internalEngine.enabled && normalizedImdb.isNotBlank()) {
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

                    // 3. IMDb's own numbering. TMDB often merges anime seasons (Solo Leveling S1E25)
                    // while IMDb/OpenSubtitles/Vidy split them (S2E13); map the absolute index.
                    if (imdbMapped != null) {
                        val (ms, me) = imdbMapped
                        runCatching {
                            VidySubtitleExtractor.resolve(
                                imdbId = normalizedImdb, season = ms, episode = me,
                                maxPerLanguage = maxPerLanguage,
                            )
                        }.onSuccess { collectedInternal.addAll(it) }
                        runCatching {
                            StremioSubtitleExtractor.resolve(normalizedImdb, ms, me, maxPerLanguage = maxPerLanguage)
                        }.onSuccess { list -> collectedInternal.addAll(list.map { it.copy(source = "internal") }) }
                    }

                    // 4. Same free providers with the absolute anime numbering (S1E<absolute>).
                    val altEpisode = absoluteEpisode?.takeIf { !isMovie && it > 0 && (it != episode || season != 1) }
                    if (altEpisode != null) {
                        runCatching {
                            VidySubtitleExtractor.resolve(
                                imdbId = normalizedImdb, season = 1, episode = altEpisode,
                                maxPerLanguage = maxPerLanguage,
                            )
                        }.onSuccess { collectedInternal.addAll(it) }
                        if (hasImdb) {
                            runCatching {
                                StremioSubtitleExtractor.resolve(normalizedImdb, 1, altEpisode, maxPerLanguage = maxPerLanguage)
                            }.onSuccess { list -> collectedInternal.addAll(list.map { it.copy(source = "internal") }) }
                        }
                    }

                    collectedInternal
                }
            } else {
                Log.i(TAG, if (settings.internalEngine.enabled) "internal id-based subtitle engines skipped: no IMDb/TMDB id" else "internal subtitle engine disabled")
                null
            }

            val workerDeferred = if (settings.worker.enabled && (normalizedImdb.isNotBlank() || aniListId > 0)) {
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
                                absoluteEpisode = absoluteEpisode,
                                aniListId = aniListId,
                                aniListEpisode = aniListEpisode,
                                languages = required,
                                maxPerLanguage = maxPerLanguage,
                            )
                            val mappedItems = if (imdbMapped != null && workerItems.none { it.languageCode.orEmpty().lowercase(Locale.ROOT).startsWith("ar") }) {
                                runCatching {
                                    fetchWorker(
                                        rootUrl = rootUrl,
                                        imdbId = normalizedImdb,
                                        isMovie = false,
                                        season = imdbMapped.first,
                                        episode = imdbMapped.second,
                                        absoluteEpisode = null,
                                        aniListId = 0,
                                        aniListEpisode = null,
                                        languages = required,
                                        maxPerLanguage = maxPerLanguage,
                                    )
                                }.getOrDefault(emptyList())
                            } else emptyList()
                            if (workerItems.isNotEmpty() || mappedItems.isNotEmpty()) {
                                items.addAll(workerItems)
                                items.addAll(mappedItems)
                                Log.i(TAG, "$display returned ${workerItems.size + mappedItems.size} subtitles")
                                val arabicFound = items.any {
                                    normalizeLanguage(it.languageCode.orEmpty()) == "ar"
                                }
                                if (!continueWorkersUntilArabic || arabicFound) {
                                    break // Preserve legacy behavior outside anime series.
                                }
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

    data class AnimeSeriesResolution(
        val summary: ResolutionSummary,
        val imdbSeason: Int?,
        val imdbEpisode: Int?,
    )

    /**
     * Anime-series-only staged lookup. It reuses the existing internal providers and Worker
     * configuration while changing only the identity used by each lookup stage:
     * TMDB -> IMDb (Cinemeta episode numbering) -> AniList (entry-local episode).
     */
    suspend fun resolveAnimeSeries(
        settings: SubtitleEnginesConfig,
        tmdbId: Int,
        imdbId: String,
        season: Int,
        episode: Int,
        absoluteEpisode: Int?,
        aniListId: Int,
        aniListEpisode: Int,
    ): AnimeSeriesResolution = withContext(Dispatchers.IO) {
        require(season > 0 && episode > 0) { "Anime season and episode must be positive" }

        // Anime-series lookup always requests Arabic even if an older panel config omitted it.
        val animeSettings = settings.copy(
            requiredLanguages = (listOf("ar") + settings.requiredLanguages.orEmpty()
                .mapNotNull(::normalizeLanguage)).distinct(),
        )

        val validImdb = SubtitleLookupRules.contentId(imdbId)
            ?.takeIf { SubtitleLookupRules.isImdb(it) }
            .orEmpty()
        val mapped = if (validImdb.isNotBlank() && (absoluteEpisode ?: 0) > 0) {
            runCatching { imdbEpisodeForAbsolute(validImdb, absoluteEpisode!!) }.getOrNull()
        } else null
        val imdbS = mapped?.first ?: season
        val imdbE = mapped?.second ?: episode

        val collected = LinkedHashMap<String, SubtitleData>()
        val attemptedWorkers = mutableListOf<String>()

        fun merge(result: ResolutionSummary) {
            result.subtitles.forEach { sub ->
                val lang = normalizeLanguage(sub.languageCode.orEmpty()) ?: return@forEach
                if (!isSafeSubtitleUrl(sub.url)) return@forEach
                collected.putIfAbsent("$lang|${sub.url.trim()}", sub.copy(languageCode = lang))
            }
            attemptedWorkers += result.attemptedWorkers
        }
        fun hasArabic(): Boolean = collected.values.any {
            normalizeLanguage(it.languageCode.orEmpty()) == "ar"
        }

        // Stage 1: TMDB ID + the original TMDB season/episode only.
        if (tmdbId > 0) {
            val stage = withTimeoutOrNull(50_000L) { resolveDetailed(
                settings = animeSettings,
                imdbId = tmdbId.toString(),
                isMovie = false,
                season = season,
                episode = episode,
                absoluteEpisode = null,
                aniListId = 0,
                aniListEpisode = null,
                continueWorkersUntilArabic = true,
            ) }
            stage?.let(::merge)
            Log.i(TAG, "Anime subtitle TMDB stage: Arabic=${hasArabic()}, results=${stage?.subtitles?.size ?: 0}")
        }

        // Stage 2: IMDb ID + its own season/episode numbering.
        if (!hasArabic() && validImdb.isNotBlank()) {
            val stage = withTimeoutOrNull(50_000L) { resolveDetailed(
                settings = animeSettings,
                imdbId = validImdb,
                isMovie = false,
                season = imdbS,
                episode = imdbE,
                absoluteEpisode = if (mapped == null) absoluteEpisode else null,
                aniListId = 0,
                aniListEpisode = null,
                continueWorkersUntilArabic = true,
            ) }
            stage?.let(::merge)
            Log.i(TAG, "Anime subtitle IMDb stage S${imdbS}E${imdbE}: Arabic=${hasArabic()}, results=${stage?.subtitles?.size ?: 0}")
        }

        // Stage 3: AniList ID + the episode local to the selected season entry.
        if (!hasArabic() && aniListId > 0 && aniListEpisode > 0) {
            val stage = withTimeoutOrNull(50_000L) { resolveDetailed(
                settings = animeSettings,
                imdbId = "",
                isMovie = false,
                season = season,
                episode = episode,
                absoluteEpisode = null,
                aniListId = aniListId,
                aniListEpisode = aniListEpisode,
                continueWorkersUntilArabic = true,
            ) }
            stage?.let(::merge)
            Log.i(TAG, "Anime subtitle AniList stage id=$aniListId ep=$aniListEpisode: Arabic=${hasArabic()}, results=${stage?.subtitles?.size ?: 0}")
        }

        val required = animeSettings.requiredLanguages.orEmpty()
            .mapNotNull(::normalizeLanguage)
            .distinct()
            .ifEmpty { listOf("ar", "en") }
        val ordered = orderAndLabel(
            collected.values.toList(), required, animeSettings.maxPerLanguage.coerceIn(1, 40)
        )
        val found = languagesFound(ordered)
        AnimeSeriesResolution(
            summary = ResolutionSummary(
                subtitles = ordered,
                attemptedWorkers = attemptedWorkers.distinct(),
                complete = required.all { it in found },
                missingLanguages = required.filterNot { it in found },
            ),
            imdbSeason = if (validImdb.isNotBlank()) imdbS else null,
            imdbEpisode = if (validImdb.isNotBlank()) imdbE else null,
        )
    }

    private val imdbNumberingCache = java.util.concurrent.ConcurrentHashMap<String, List<Pair<Int, Int>>>()

    /**
     * Maps an absolute episode index (1-based, specials excluded) to IMDb's season/episode,
     * read from Stremio's public Cinemeta catalogue (IMDb numbering). Cached per title.
     */
    internal fun imdbEpisodeForAbsolute(imdbId: String, absolute: Int): Pair<Int, Int>? {
        if (!SubtitleLookupRules.isImdb(imdbId) || absolute <= 0) return null
        val episodes = imdbNumberingCache[imdbId] ?: run {
            val request = Request.Builder()
                .url("https://v3-cinemeta.strem.io/meta/series/$imdbId.json")
                .header("Accept", "application/json")
                .get()
                .build()
            val text = client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                response.body?.string()
            } ?: return null
            val videos = JSONObject(text).optJSONObject("meta")?.optJSONArray("videos") ?: return null
            val set = java.util.TreeSet<Pair<Int, Int>>(compareBy<Pair<Int, Int>>({ it.first }, { it.second }))
            for (i in 0 until videos.length()) {
                val v = videos.optJSONObject(i) ?: continue
                val s = v.optInt("season", 0)
                val e = v.optInt("episode", 0)
                if (s > 0 && e > 0) set.add(s to e)
            }
            set.toList().also { if (it.isNotEmpty()) imdbNumberingCache[imdbId] = it }
        }
        return episodes.getOrNull(absolute - 1)
    }

    private fun fetchWorker(
        rootUrl: String,
        imdbId: String,
        isMovie: Boolean,
        season: Int?,
        episode: Int?,
        absoluteEpisode: Int?,
        aniListId: Int,
        aniListEpisode: Int?,
        languages: List<String>,
        maxPerLanguage: Int,
    ): List<SubtitleData> {
        val endpoint = buildEndpoint(rootUrl, imdbId, isMovie, season, episode, absoluteEpisode, aniListId, aniListEpisode, languages, maxPerLanguage)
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
        absoluteEpisode: Int?,
        aniListId: Int,
        aniListEpisode: Int?,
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
        if (imdbId.isNotBlank()) {
            builder.addQueryParameter("imdbId", imdbId)
                .addQueryParameter("id", imdbId)
            if (imdbId.startsWith("tt")) {
                builder.addQueryParameter("imdb", imdbId)
            } else {
                builder.addQueryParameter("tmdbId", imdbId)
            }
        }
        builder.addQueryParameter("type", if (isMovie) "movie" else "series")
            .addQueryParameter("languages", languages.joinToString(","))
            .addQueryParameter("maxPerLanguage", maxPerLanguage.toString())
        if (!isMovie && season != null && episode != null) {
            builder.addQueryParameter("season", season.toString())
                .addQueryParameter("episode", episode.toString())
            absoluteEpisode?.takeIf { it > 0 }?.let {
                builder.addQueryParameter("absoluteEpisode", it.toString())
            }
            if (aniListId > 0) builder.addQueryParameter("aniListId", aniListId.toString())
            aniListEpisode?.takeIf { it > 0 }?.let {
                builder.addQueryParameter("aniListEpisode", it.toString())
            }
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
}
