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
import org.json.JSONObject
import org.json.JSONTokener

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
    fun searchUrl(imdbId: String, season: Int? = null, episode: Int? = null, language: String? = null): String? {
        val normalizedId = imdbId.trim().lowercase(Locale.ROOT)
        if (!normalizedId.matches(Regex("(?i)^tt\\d{5,12}$"))) return null

        val builder = SEARCH_ENDPOINT.toHttpUrl().newBuilder()
            .addQueryParameter("id", normalizedId)

        if (season != null && episode != null) {
            builder.addQueryParameter("season", season.coerceAtLeast(0).toString())
            builder.addQueryParameter("episode", episode.coerceAtLeast(1).toString())
        }
        language?.takeIf { it.isNotBlank() }?.let { builder.addQueryParameter("language", it) }
        return builder.build().toString()
    }

    private fun normalizeLanguage(rawLanguage: String, display: String, fileName: String): String {
        val raw = rawLanguage.trim().lowercase(Locale.ROOT)
            .replace('_', '-').substringBefore('-')
        val visible = (display + " " + fileName).lowercase(Locale.ROOT)
        return when {
            raw in setOf("ar", "ara", "arab", "arabic") || raw.contains("arabic") || raw.contains("العربية") ||
                visible.contains("arabic") || visible.contains("العربية") || visible.contains("عربي") -> "ar"
            raw in setOf("en", "eng", "english") || raw.contains("english") ||
                visible.contains("english") || visible.contains("انكليزي") || visible.contains("إنجليزي") -> "en"
            else -> ""
        }
    }

    private fun parseCandidate(json: JSONObject): SubtitleCandidate? {
        val display = json.optString("display").trim()
        val fileName = json.optString("fileName").ifBlank { json.optString("filename") }.trim()
        val languageValue = json.opt("language")
        val languageObject = languageValue as? JSONObject
        val languageText = languageValue as? String
        val rawLanguage = languageObject?.optString("code").orEmpty()
            .ifBlank { languageObject?.optString("iso").orEmpty() }
            .ifBlank { languageObject?.optString("iso6391").orEmpty() }
            .ifBlank { languageObject?.optString("name").orEmpty() }
            .ifBlank { languageText.orEmpty() }
            .ifBlank { json.optString("languageCode") }
            .ifBlank { json.optString("lang") }
            .ifBlank { json.optString("languageName") }
            .ifBlank { json.optString("formattedLanguageName") }
            .ifBlank { json.optString("localizedLanguageName") }
        val language = normalizeLanguage(rawLanguage, display, fileName)
        val id = json.optString("id")
            .ifBlank { json.optString("subtitleId") }
            .ifBlank { json.optString("_id") }
            .trim()
        val rawFormat = json.optString("format").ifBlank {
            fileName.substringAfterLast('.', "srt")
        }.ifBlank {
            json.optString("mimeType").substringAfterLast('/').ifBlank { "srt" }
        }.trim().removePrefix(".").lowercase(Locale.ROOT)
        val format = when (rawFormat) {
            "subrip", "srt" -> "srt"
            "webvtt", "vtt" -> "vtt"
            "ass", "ssa", "ttml", "dfxp", "smi", "sami", "sub" -> rawFormat
            else -> "srt"
        }
        val directUrl = json.optString("url").ifBlank { json.optString("downloadUrl") }
            .ifBlank { json.optString("download_url") }
            .ifBlank { json.optString("srtUrl") }
            .ifBlank { json.optString("srt_url") }
            .ifBlank { json.optString("vttUrl") }
            .ifBlank { json.optString("vtt_url") }
            .trim().ifBlank {
                id.takeIf { it.isNotBlank() }?.let(::downloadUrl).orEmpty()
            }
        val normalizedUrl = when {
            directUrl.startsWith("https://subtitles.vidy.st/download") -> directUrl
            directUrl.startsWith("http://subtitles.vidy.st/download") -> directUrl.replaceFirst("http://", "https://")
            directUrl.startsWith("//subtitles.vidy.st/download") -> "https:$directUrl"
            directUrl.startsWith("/download") -> "https://subtitles.vidy.st$directUrl"
            else -> ""
        }
        if (language !in setOf("ar", "en") || normalizedUrl.isBlank()) return null

        return SubtitleCandidate(
            id = id,
            url = normalizedUrl,
            language = language,
            format = format,
            display = display,
            fileName = fileName,
            release = json.optString("release").trim(),
            downloadCount = json.optLong("downloadCount", json.optLong("downloads", 0L)).coerceAtLeast(0L),
            trusted = json.optBoolean("isTrusted", json.optBoolean("trusted", false)),
            hearingImpaired = json.optBoolean("isHearingImpaired", false),
        )
    }

    private fun extractSubtitleRows(responseText: String): List<JSONObject> {
        val root = JSONTokener(responseText).nextValue()
        if (root is JSONArray) {
            return (0 until root.length()).mapNotNull { root.optJSONObject(it) }
        }
        if (root is JSONObject) {
            val arrays = listOf("results", "subtitles", "data", "items", "tracks")
            for (key in arrays) {
                val array = root.optJSONArray(key)
                if (array != null) return (0 until array.length()).mapNotNull { array.optJSONObject(it) }
            }
            for (key in listOf("data", "result", "response")) {
                val nested = root.optJSONObject(key) ?: continue
                for (arrayKey in arrays) {
                    val array = nested.optJSONArray(arrayKey)
                    if (array != null) return (0 until array.length()).mapNotNull { array.optJSONObject(it) }
                }
            }
            if (root.has("url") || root.has("id") || root.has("subtitleId")) return listOf(root)
        }
        return emptyList()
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

    private fun displayName(candidate: SubtitleCandidate): String = when (candidate.language) {
        "ar" -> "عربي"
        "en" -> "انكليزي"
        else -> "ترجمة إضافية"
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
        maxPerLanguage: Int = 1,
    ): List<SubtitleData> = withContext(Dispatchers.IO) {
        val url = searchUrl(imdbId, season, episode)
            ?: throw IllegalArgumentException("Invalid IMDb id: $imdbId")

        fun fetchRows(searchUrl: String): List<JSONObject> {
            val request = Request.Builder()
                .url(searchUrl)
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json,text/plain,*/*")
                .header("Accept-Language", "ar,en;q=0.9")
                // Avoid Zstandard-compressed response bodies so the JSON parser receives plain text.
                .header("Accept-Encoding", "identity")
                .header("Origin", ORIGIN)
                .header("Referer", REFERER)
                .get()
                .build()
            val responseText = httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException("Vidy subtitle search failed: HTTP ${response.code}")
                response.body?.string().orEmpty().also {
                    if (it.length > 5_000_000) throw IOException("Vidy subtitle response is too large")
                }
            }
            return try { extractSubtitleRows(responseText) }
            catch (error: Exception) {
                Log.e(TAG, "Subtitle API returned invalid JSON", error)
                throw IOException("Invalid Vidy subtitle response", error)
            }
        }

        var rows = fetchRows(url)
        var candidates = rows.mapNotNull(::parseCandidate)
        // Some catalogue responses are locale-filtered upstream. If the ordinary result omits
        // Arabic entirely, retry once with the API's language filter instead of silently showing
        // English as the only external option.
        if (candidates.none { it.language == "ar" }) {
            val arabicUrl = searchUrl(imdbId, season, episode, language = "ar")
            if (!arabicUrl.isNullOrBlank() && arabicUrl != url) {
                runCatching { fetchRows(arabicUrl) }
                    .onSuccess { fallbackRows ->
                        if (fallbackRows.isNotEmpty()) {
                            rows = (rows + fallbackRows).distinctBy { it.optString("id").ifBlank { it.optString("url") } }
                            candidates = rows.mapNotNull(::parseCandidate)
                            Log.i(TAG, "Arabic-filtered retry returned ${fallbackRows.size} row(s)")
                        }
                    }
                    .onFailure { Log.w(TAG, "Arabic subtitle retry failed: ${it.message}") }
            }
        }

        val rawLanguages = rows.groupingBy {
            it.optString("language").ifBlank { it.optString("languageCode") }.ifBlank { it.optString("lang") }
                .ifBlank { it.optString("display") }
        }.eachCount()
        Log.i(TAG, "Subtitle API rows=${rows.size}, rawLanguages=$rawLanguages, parsedArabic=${candidates.count { it.language == "ar" }}, parsedEnglish=${candidates.count { it.language == "en" }}")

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
            "Accept-Encoding" to "identity",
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
            "Returned ${subtitles.count { it.languageCode == "ar" }} Arabic and " +
                "${subtitles.count { it.languageCode == "en" }} English subtitle(s) for $imdbId"
        )
        subtitles
    }
}
