package com.apix.app.ui.Home.Movies.data

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.json.JSONTokener
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Subtitle extractor using Stremio's OpenSubtitles v3 addon API.
 *
 * Endpoints:
 *   Movies: https://opensubtitles-v3.strem.io/subtitles/movie/{IMDB_ID}.json
 *   Series/Anime: https://opensubtitles-v3.strem.io/subtitles/series/{IMDB_ID}:{SEASON}:{EPISODE}.json
 *
 * Subtitles are streamed directly via direct HTTP URLs without downloading local files.
 */
object StremioSubtitleExtractor {
    private const val TAG = "StremioSubtitles"
    private const val BASE_URL = "https://opensubtitles-v3.strem.io/subtitles"

    private val httpClient: OkHttpClient by lazy {
        com.apix.app.security.SecureNetwork.builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .callTimeout(25, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private data class Candidate(
        val url: String,
        val language: String,
        val format: String,
        val label: String,
    )

    fun buildUrl(imdbId: String, season: Int? = null, episode: Int? = null): String? {
        val normalizedId = imdbId.trim().lowercase(Locale.ROOT)
        if (!normalizedId.matches(Regex("(?i)^tt\\d{5,12}$"))) return null
        return if (season != null && episode != null) {
            val s = season.coerceAtLeast(0)
            val e = episode.coerceAtLeast(1)
            "$BASE_URL/series/$normalizedId:$s:$e.json"
        } else {
            "$BASE_URL/movie/$normalizedId.json"
        }
    }

    suspend fun resolve(
        imdbId: String,
        season: Int? = null,
        episode: Int? = null,
        maxPerLanguage: Int = 10,
    ): List<SubtitleData> = withContext(Dispatchers.IO) {
        val url = buildUrl(imdbId, season, episode) ?: return@withContext emptyList()
        Log.i(TAG, "Requesting Stremio subtitles from: $url")

        val candidates = mutableListOf<Candidate>()
        try {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
                .header("Accept", "application/json")
                .get()
                .build()

            val responseText = httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                response.body?.string().orEmpty()
            }

            val root = JSONTokener(responseText).nextValue() as? JSONObject ?: return@withContext emptyList()
            val subsArr = root.optJSONArray("subtitles") ?: return@withContext emptyList()

            for (i in 0 until subsArr.length()) {
                val item = subsArr.optJSONObject(i) ?: continue
                val rawUrl = item.optString("url").trim()
                if (rawUrl.isBlank() || (!rawUrl.startsWith("http://") && !rawUrl.startsWith("https://"))) continue

                val langCode = item.optString("lang").trim().lowercase(Locale.ROOT)
                val isArabic = langCode in setOf("ar", "ara", "arabic")
                val isEnglish = langCode in setOf("en", "eng", "english")
                if (!isArabic && !isEnglish) continue

                val normalizedLang = if (isArabic) "ar" else "en"
                val format = if (rawUrl.contains(".vtt", ignoreCase = true)) "vtt" else "srt"
                val subName = item.optString("subtitleFileName")
                    .ifBlank { item.optString("movieReleaseName") }
                    .trim()

                candidates.add(
                    Candidate(
                        url = rawUrl,
                        language = normalizedLang,
                        format = format,
                        label = subName,
                    )
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to resolve Stremio subtitles for $imdbId: ${e.message}")
            return@withContext emptyList()
        }

        val limit = maxPerLanguage.coerceIn(1, 50)
        val ordered = listOf("ar", "en").flatMap { lang ->
            candidates.filter { it.language == lang }
                .distinctBy { it.url }
                .take(limit)
        }

        var arIndex = 0
        var enIndex = 0
        ordered.map { cand ->
            val label = if (cand.language == "ar") {
                arIndex++
                if (arIndex == 1) "عربي (OpenSubtitles)" else "عربي $arIndex (OpenSubtitles)"
            } else {
                enIndex++
                if (enIndex == 1) "انكليزي (OpenSubtitles)" else "انكليزي $enIndex (OpenSubtitles)"
            }
            val mime = if (cand.format == "vtt") "text/vtt" else "application/x-subrip"
            SubtitleData(
                originalName = label,
                nameSuffix = "",
                url = cand.url,
                origin = SubtitleOrigin.URL,
                mimeType = mime,
                headers = mapOf("User-Agent" to "Mozilla/5.0"),
                languageCode = cand.language,
            )
        }
    }
}
