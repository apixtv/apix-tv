package com.apix.app.ui.Home.Movies.data

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit
import org.json.JSONArray

/**
 * Subtitle-only extractor for Vidy's subtitle API.
 *
 * Search API observed in the supplied HAR:
 *   https://subtitles.vidy.st/search?id=<IMDB_ID>&season=<S>&episode=<E>
 *
 * Download URLs returned by the API:
 *   https://subtitles.vidy.st/download?id=<SUBTITLE_ID>
 *
 * Arabic is returned first, followed by English. The returned SubtitleData objects point directly
 * to Vidy's SRT/VTT download endpoint and carry the same Origin/Referer/User-Agent headers used by
 * Vidy's website. This object does not open WebView and does not extract video streams.
 */
object VidySubtitleExtractor {
    private const val TAG = "VidySubtitles"
    private const val SEARCH_ENDPOINT = "https://subtitles.vidy.st/search"
    private const val DOWNLOAD_ENDPOINT = "https://subtitles.vidy.st/download"
    private const val REFERER = "https://www.vidy.st/"
    private const val ORIGIN = "https://www.vidy.st"

    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/145.0.0.0 Mobile Safari/537.36"

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .callTimeout(25, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private data class SubtitleCandidate(
        val id: String,
        val url: String,
        val language: String,
        val format: String,
        val display: String,
        val fileName: String,
        val release: String,
        val downloadCount: Long,
        val trusted: Boolean,
        val hearingImpaired: Boolean,
    )

    /** Build the exact API search URL; season/episode are omitted for movies. */
    fun searchUrl(imdbId: String, season: Int? = null, episode: Int? = null): String? {
        val normalizedId = imdbId.trim().lowercase(Locale.ROOT)
        if (!normalizedId.matches(Regex("(?i)^tt\\d{5,12}$"))) return null

        val builder = SEARCH_ENDPOINT.toHttpUrl().newBuilder()
            .addQueryParameter("id", normalizedId)

        if (season != null && episode != null) {
            builder.addQueryParameter("season", season.coerceAtLeast(1).toString())
            builder.addQueryParameter("episode", episode.coerceAtLeast(1).toString())
        }
        return builder.build().toString()
    }

    private fun parseCandidate(json: org.json.JSONObject): SubtitleCandidate? {
        val id = json.optString("id").trim()
        val language = json.optString("language").trim().lowercase(Locale.ROOT)
        val format = json.optString("format").lowercase(Locale.ROOT)
        val directUrl = json.optString("url").trim()
        if (language !in setOf("ar", "en") || format != "srt" || !directUrl.startsWith("https://")) return null

        return SubtitleCandidate(
            id = id,
            url = directUrl,
            language = language,
            format = json.optString("format", "srt").ifBlank { "srt" }.lowercase(Locale.ROOT),
            display = json.optString("display").trim(),
            fileName = json.optString("fileName").trim(),
            release = json.optString("release").trim(),
            downloadCount = json.optLong("downloadCount", 0L).coerceAtLeast(0L),
            trusted = json.optBoolean("isTrusted", false),
            hearingImpaired = json.optBoolean("isHearingImpaired", false),
        )
    }

    private fun mimeType(format: String): String = when (format.lowercase(Locale.ROOT)) {
        "srt" -> "application/x-subrip"
        "vtt", "webvtt" -> "text/vtt"
        "ass", "ssa" -> "text/x-ssa"
        "ttml", "dfxp" -> "application/ttml+xml"
        "smi", "sami" -> "application/smil+xml"
        "sub" -> "text/plain"
        else -> "text/plain"
    }

    private fun languageLabel(language: String): String = when (language) {
        "ar" -> "العربية"
        "en" -> "English"
        else -> language
    }

    private fun displayName(candidate: SubtitleCandidate): String {
        val rawName = candidate.release.ifBlank { candidate.fileName }
        val cleanName = rawName
            .replace(Regex("[\\r\\n\\t]+"), " ")
            .replace(Regex("\\s{2,}"), " ")
            .trim()
        val suffix = if (candidate.hearingImpaired) " — SDH" else ""
        return buildString {
            append("Vidy — ")
            append(languageLabel(candidate.language))
            if (cleanName.isNotBlank()) {
                append(" — ")
                append(cleanName.take(110))
            }
            append(suffix)
            if (candidate.trusted) append(" ✓")
        }
    }

    private fun downloadUrl(id: String): String =
        DOWNLOAD_ENDPOINT.toHttpUrl()
            .newBuilder()
            .addQueryParameter("id", id)
            .build()
            .toString()

    /**
     * Search Vidy for Arabic and English subtitles.
     *
     * @param imdbId IMDb id such as "tt0903747". For TV episodes, use the series IMDb id, then
     * supply season and episode. For movies, leave season and episode null.
     * @param maxPerLanguage maximum number of results for each language. Arabic is always first.
     */
    suspend fun resolve(
        imdbId: String,
        season: Int? = null,
        episode: Int? = null,
        maxPerLanguage: Int = 3,
    ): List<SubtitleData> = withContext(Dispatchers.IO) {
        val url = searchUrl(imdbId, season, episode)
            ?: throw IllegalArgumentException("Invalid IMDb id: $imdbId")

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "*/*")
            .header("Origin", ORIGIN)
            .header("Referer", REFERER)
            .get()
            .build()

        val responseText = httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("Vidy subtitle search failed: HTTP ${response.code}")
            }
            val text = response.body?.string().orEmpty()
            if (text.length > 5_000_000) throw IOException("Vidy subtitle response is too large")
            text
        }

        val jsonArray = try {
            JSONArray(responseText)
        } catch (error: Exception) {
            Log.e(TAG, "Subtitle API returned invalid JSON", error)
            throw IOException("Invalid Vidy subtitle response", error)
        }

        val candidates = buildList {
            for (index in 0 until jsonArray.length()) {
                val item = jsonArray.optJSONObject(index) ?: continue
                parseCandidate(item)?.let(::add)
            }
        }

        val limit = maxPerLanguage.coerceIn(1, 10)
        val ordered = listOf("ar", "en").flatMap { language ->
            candidates.asSequence()
                .filter { it.language == language }
                .sortedWith(
                    compareByDescending<SubtitleCandidate> { it.downloadCount }
                        .thenByDescending { it.trusted }
                )
                .take(limit)
                .toList()
        }

        val headers = mapOf(
            "User-Agent" to USER_AGENT,
            "Origin" to ORIGIN,
            "Referer" to REFERER,
        )

        val subtitles = ordered.map { candidate ->
            SubtitleData(
                originalName = displayName(candidate),
                nameSuffix = "",
                url = candidate.url,
                origin = SubtitleOrigin.URL,
                mimeType = mimeType(candidate.format),
                headers = headers,
                languageCode = candidate.language,
            )
        }

        Log.i(
            TAG,
            "Found ${subtitles.count { it.languageCode == "ar" }} Arabic and " +
                "${subtitles.count { it.languageCode == "en" }} English subtitle(s) for $imdbId"
        )
        subtitles
    }
}
