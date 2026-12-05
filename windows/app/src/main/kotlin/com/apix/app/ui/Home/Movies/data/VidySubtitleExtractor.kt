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
        com.apix.app.security.SecureNetwork.builder()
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
        if (!normalizedId.matches(Regex("^(?:tt\\d{5,12}|\\d{1,10})$"))) return null

        val builder = SEARCH_ENDPOINT.toHttpUrl().newBuilder()
            .addQueryParameter("id", normalizedId)

        if (season != null && episode != null) {
            builder.addQueryParameter("season", season.coerceAtLeast(0).toString())
            builder.addQueryParameter("episode", episode.coerceAtLeast(1).toString())
        }
        language?.takeIf { it.isNotBlank() }?.let { builder.addQueryParameter("language", it) }
        return builder.build().toString()
    }

    private fun normalizeLanguage(rawLanguage: String, display: String): String {
        val raw = rawLanguage.trim().lowercase(Locale.ROOT)
            .replace('_', '-').substringBefore('-').trim()
        // Do not inspect release/file names here: they often contain words such as
        // "Hindi-English" even when the subtitle's actual language code is Portuguese.
        // The API language code is authoritative; its display label is only a fallback.
        val visible = display.lowercase(Locale.ROOT)
        return when {
            raw in setOf("ar", "ara", "arab", "arabic") || raw.contains("arabic") || raw.contains("العربية") -> "ar"
            raw in setOf("en", "eng", "english") || raw.contains("english") -> "en"
            // When Vidy supplies an actual ISO language code, never infer a different language
            // from a release/display string such as "Chinese + English". Only fall back to the
            // display field when the code itself is absent.
            raw.isNotBlank() -> ""
            visible.contains("arabic") || visible.contains("العربية") || visible.contains("عربي") -> "ar"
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
            .ifBlank { languageObject?.optString("iso_639_1").orEmpty() }
            .ifBlank { languageObject?.optString("iso6392").orEmpty() }
            .ifBlank { languageObject?.optString("iso_639_2").orEmpty() }
            .ifBlank { languageObject?.optString("alpha2").orEmpty() }
            .ifBlank { languageObject?.optString("value").orEmpty() }
            .ifBlank { languageObject?.optString("label").orEmpty() }
            .ifBlank { languageObject?.optString("name").orEmpty() }
            .ifBlank { languageText.orEmpty() }
            .ifBlank { json.optString("languageCode") }
            .ifBlank { json.optString("lang") }
            .ifBlank { json.optString("languageName") }
            .ifBlank { json.optString("formattedLanguageName") }
            .ifBlank { json.optString("localizedLanguageName") }
        val language = normalizeLanguage(rawLanguage, display)
        val id = json.optString("id")
            .ifBlank { json.optString("subtitleId") }
            .ifBlank { json.optString("_id") }
            .trim()
        // Vidy's catalogue can contain inconsistent metadata (for example format="ssa"
        // while fileName ends with ".srt"). Prefer an explicit filename extension because
        // that is the extension the download endpoint advertises to Media3. Fall back to the
        // API format and then MIME only when the filename has no supported extension.
        fun normalizeFormat(value: String): String? {
            val v = value.trim().lowercase(Locale.ROOT).removePrefix(".")
            return when (v) {
                "subrip", "srt", "application/x-subrip", "text/srt" -> "srt"
                "webvtt", "vtt", "text/vtt" -> "vtt"
                "ass", "ssa", "text/x-ssa" -> if (v == "ass") "ass" else "ssa"
                "ttml", "dfxp", "application/ttml+xml" -> "ttml"
                "smi", "sami", "application/smil+xml" -> "smi"
                "sub" -> "sub"
                else -> null
            }
        }
        val fileExtension = Regex("(?i)\\.([a-z0-9]{2,5})\\s*$")
            .find(fileName)?.groupValues?.getOrNull(1).orEmpty()
        val mimeHint = json.optString("mimeType").trim().lowercase(Locale.ROOT)
        val format = normalizeFormat(fileExtension)
            ?: normalizeFormat(json.optString("format"))
            ?: normalizeFormat(mimeHint)
            ?: "srt"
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
        val result = mutableListOf<JSONObject>()
        val seen = HashSet<String>()

        fun collect(value: Any?, depth: Int) {
            if (value == null || depth > 5 || result.size >= 2_000) return
            when (value) {
                is JSONArray -> {
                    for (i in 0 until value.length()) collect(value.opt(i), depth + 1)
                }
                is JSONObject -> {
                    val hasSubtitleMetadata = value.has("language") || value.has("languageCode") ||
                        value.has("lang") || value.has("display") || value.has("fileName") || value.has("format")
                    val looksLikeSubtitle = value.has("downloadUrl") || value.has("download_url") ||
                        value.has("url") || ((value.has("id") || value.has("subtitleId")) && hasSubtitleMetadata)
                    if (looksLikeSubtitle) {
                        val identity = value.optString("id")
                            .ifBlank { value.optString("subtitleId") }
                            .ifBlank { value.optString("url") }
                            .ifBlank { value.toString().hashCode().toString() }
                        if (seen.add(identity)) result.add(value)
                        return
                    }
                    // Support the top-level array and the common API wrappers without assuming
                    // that every API response has exactly the same nesting shape.
                    for (key in listOf("results", "subtitles", "data", "items", "tracks", "result", "response")) {
                        if (value.has(key)) collect(value.opt(key), depth + 1)
                    }
                }
            }
        }

        collect(root, 0)
        return result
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

    private fun displayName(candidate: SubtitleCandidate, indexForLanguage: Int): String = when (candidate.language) {
        "ar" -> if (indexForLanguage <= 1) "عربي (Vidy)" else "عربي $indexForLanguage (Vidy)"
        "en" -> if (indexForLanguage <= 1) "انكليزي (Vidy)" else "انكليزي $indexForLanguage (Vidy)"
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
        maxPerLanguage: Int = 2000,
    ): List<SubtitleData> = withContext(Dispatchers.IO) {
        val url = searchUrl(imdbId, season, episode)
            ?: throw IllegalArgumentException("Invalid IMDb/TMDB id: $imdbId")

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

        // A page can contain many versions of the same language. Preserve every result returned
        // by this API response (up to a defensive ceiling) instead of silently truncating at one.
        val limit = maxPerLanguage.coerceIn(1, 2_000)
        val ordered = listOf("ar", "en").flatMap { language ->
            candidates.asSequence()
                .filter { it.language == language }
                .distinctBy { it.url }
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

        val languageIndexes = mutableMapOf<String, Int>()
        val subtitles = ordered.map { candidate ->
            val languageIndex = (languageIndexes[candidate.language] ?: 0) + 1
            languageIndexes[candidate.language] = languageIndex
            SubtitleData(
                originalName = displayName(candidate, languageIndex),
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
