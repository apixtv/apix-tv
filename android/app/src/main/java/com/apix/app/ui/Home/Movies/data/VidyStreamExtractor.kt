package com.apix.app.ui.Home.Movies.data

import android.content.Context
import android.net.Uri
import android.util.Log
import com.apix.app.ui.Home.Movies.engine.MovieGateway
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Direct Vidy source resolver.
 *
 * IMPORTANT:
 * Vidy's player initially requests only its selected/default rendition (often 1080p).
 * The complete quality list is returned by Vidy's own source API:
 *   1) GET https://api.wecollege.net/seed?mediaId={tmdbId}
 *   2) GET https://api.wecollege.net/miami/sources?...&enc=2&seed={seed}
 *
 * The second response is a URL-safe Base64 payload encrypted with Vidy's client-side
 * stream transform. This class applies that same transform, parses `sources`, and emits
 * every advertised HLS rendition (for example 2160p, 1080p, 720p and 480p).
 *
 * Video extraction only. Subtitles stay in VidySubtitleExtractor.
 */
object VidyStreamExtractor {
    private const val TAG = "VidyStream"
    private const val SOURCE_NAME = "سيرفر الرئيسي"
    private const val VIDY_ORIGIN = "https://www.vidy.st"
    private const val API_ORIGIN = "https://api.wecollege.net"
    private const val API_REGION = "miami"
    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/145.0.0.0 Mobile Safari/537.36"
    private const val MAX_PAYLOAD_CHARS = 2_000_000
    private const val REQUEST_TIMEOUT_SECONDS = 18L
    private const val RESOLVE_TIMEOUT_MS = 45_000L

    private val http by lazy {
        com.apix.app.security.SecureNetwork.builder()
            .connectTimeout(REQUEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(REQUEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .callTimeout(REQUEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private data class VidyMetadata(
        val tmdbId: Int,
        val title: String,
        val year: String,
        val imdbId: String,
        val totalSeasons: Int,
    )

    private data class QualitySource(
        val label: String,
        val url: String,
        val height: Int,
    )

    /**
     * Main entry point. Its signature is compatible with the repository's streaming callback
     * pattern: resolve(context, item, season, episode, onLink, onProgress).
     */
    suspend fun resolve(
        context: Context,
        item: ApixItem,
        season: Int? = null,
        episode: Int? = null,
        onLink: (ExtractorLink) -> Unit,
        onProgress: (String) -> Unit = {},
        englishTitle: String? = null,
        imdbId: String? = null,
    ) {
        withTimeout(RESOLVE_TIMEOUT_MS) {
            withContext(Dispatchers.IO) {
                val tmdbId = resolveTmdbId(item)
                if (tmdbId <= 0) {
                    onProgress("Vidy: TMDB ID غير متوفر")
                    return@withContext
                }

                onProgress("Vidy: قراءة بيانات العمل…")
                val metadata = loadMetadata(
                    context = context,
                    item = item,
                    tmdbId = tmdbId,
                    titleOverride = englishTitle,
                    imdbOverride = imdbId,
                )

                if (metadata.title.isBlank()) {
                    onProgress("Vidy: تعذر تحديد عنوان العمل")
                    return@withContext
                }

                onProgress("Vidy: طلب قائمة الجودات من API…")
                // This API accepts TMDB movie/TV metadata. Never reinterpret AniList as TMDB.
                val mediaType = if (item.kind == ApixKind.MOVIE) "movie" else "tv"
                val seasonNumber = (season ?: 1).coerceAtLeast(1)
                val episodeNumber = (episode ?: 1).coerceAtLeast(1)

                val sourcesJson = fetchAllSources(
                    metadata = metadata,
                    mediaType = mediaType,
                    season = seasonNumber,
                    episode = episodeNumber,
                    isMovie = item.kind == ApixKind.MOVIE,
                )

                val sources = parseQualitySources(sourcesJson)
                if (sources.isEmpty()) {
                    val playlist = sourcesJson.optString("playlist").takeIf(::isHttpsUrl)
                    if (playlist != null) {
                        onLink(
                            newExtractorLink(
                                source = SOURCE_NAME,
                                name = SOURCE_NAME,
                                url = playlist,
                                type = ExtractorLinkType.M3U8,
                            ) {
                                quality = 0
                                referer = "$VIDY_ORIGIN/"
                                headers = playbackHeaders()
                            }
                        )
                        onProgress("Vidy: لم تُرجع الواجهة جودات منفصلة؛ أُعيد رابط Auto")
                    } else {
                        onProgress("Vidy: API لم يُرجع روابط تشغيل")
                    }
                    return@withContext
                }

                // Emit highest resolution first: 4K/2160p down to the lowest advertised quality.
                sources.sortedByDescending { it.height }.forEach { source ->
                    onLink(
                        newExtractorLink(
                            source = SOURCE_NAME,
                            name = SOURCE_NAME,
                            url = source.url,
                            type = ExtractorLinkType.M3U8,
                        ) {
                            quality = source.height
                            referer = "$VIDY_ORIGIN/"
                            headers = playbackHeaders()
                        }
                    )
                }

                val labels = sources.sortedByDescending { it.height }
                    .joinToString(", ") { it.label }
                Log.i(TAG, "Vidy returned ${sources.size} rendition(s): $labels")
                onProgress("Vidy: تم استخراج ${sources.size} دقات: $labels")
            }
        }
    }

    private fun resolveTmdbId(item: ApixItem): Int {
        if (item.tmdbId > 0) return item.tmdbId
        return item.id.substringAfterLast('_')
            .substringAfterLast(':')
            .toIntOrNull()
            ?.takeIf { it > 0 }
            ?: 0
    }

    /**
     * Mirrors Vidy's detail page: English-language title, release year and TMDB external IMDb id.
     * Metadata is read through the app's existing MovieGateway (the same gateway used by
     * ApixRepository for TMDB metadata), so no TMDB API key is embedded in this file.
     */
    private fun loadMetadata(
        context: Context,
        item: ApixItem,
        tmdbId: Int,
        titleOverride: String?,
        imdbOverride: String?,
    ): VidyMetadata {
        val titleFallback = titleOverride?.takeIf(String::isNotBlank)
            ?: item.altTitles.firstOrNull(String::isNotBlank)
            ?: item.title
        val imdbFallback = imdbOverride?.takeIf(String::isNotBlank) ?: item.imdbId
        val yearFallback = item.year.take(4).filter(Char::isDigit)

        return runCatching {
            val mediaPath = if (item.kind == ApixKind.MOVIE) "movie" else "tv"
            val path = "/3/$mediaPath/$tmdbId?append_to_response=external_ids,translations"
            val result = MovieGateway(context.applicationContext).post(
                JSONObject()
                    .put("action", "metadata")
                    .put("path", path)
                    .put("language", "en-US")
            )
            val metadata = result.optJSONObject("metadata") ?: result
            val externalIds = metadata.optJSONObject("external_ids")
            val name = if (item.kind == ApixKind.MOVIE) {
                metadata.cleanString("title").ifBlank { metadata.cleanString("original_title") }
            } else {
                metadata.cleanString("name").ifBlank { metadata.cleanString("original_name") }
            }
            val date = if (item.kind == ApixKind.MOVIE) {
                metadata.cleanString("release_date")
            } else {
                metadata.cleanString("first_air_date")
            }
            val externalImdb = externalIds?.cleanString("imdb_id").orEmpty()
            VidyMetadata(
                tmdbId = tmdbId,
                title = titleOverride?.takeIf(String::isNotBlank)
                    ?: name.takeIf(String::isNotBlank)
                    ?: titleFallback,
                year = date.take(4).ifBlank { yearFallback },
                imdbId = imdbFallback.ifBlank { externalImdb },
                totalSeasons = metadata.optInt("number_of_seasons", 0),
            )
        }.getOrElse { error ->
            Log.w(TAG, "Could not load TMDB details through MovieGateway: ${error.message}")
            VidyMetadata(
                tmdbId = tmdbId,
                title = titleFallback,
                year = yearFallback,
                imdbId = imdbFallback,
                totalSeasons = 0,
            )
        }
    }

    private fun JSONObject.cleanString(name: String): String =
        optString(name).takeUnless { it.isBlank() || it.equals("null", ignoreCase = true) }.orEmpty()

    private fun fetchAllSources(
        metadata: VidyMetadata,
        mediaType: String,
        season: Int,
        episode: Int,
        isMovie: Boolean,
    ): JSONObject {
        // The seed is short-lived (ttlMs=30000 in the captured response); always request a fresh one.
        val seedUrl = "$API_ORIGIN/seed".toHttpUrl().newBuilder()
            .addQueryParameter("mediaId", metadata.tmdbId.toString())
            .build()
        val seedJson = getText(seedUrl.toString())
        val seed = JSONObject(seedJson).optString("seed")
        require(seed.isNotBlank()) { "Vidy seed API returned an empty seed" }

        val builder = "$API_ORIGIN/$API_REGION/sources".toHttpUrl().newBuilder()
            // Vidy's browser client runs encodeURIComponent(title) before its HTTP client encodes
            // query parameters. Passing the pre-encoded title here reproduces title=...%2520...
            .addQueryParameter("title", Uri.encode(metadata.title))
            .addQueryParameter("mediaType", mediaType)
            .addQueryParameter("year", metadata.year)
            .addQueryParameter("tmdbId", metadata.tmdbId.toString())
            .addQueryParameter("enc", "2")
            .addQueryParameter("seed", seed)

        if (!isMovie) {
            builder.addQueryParameter("seasonId", season.toString())
                .addQueryParameter("episodeId", episode.toString())
            if (metadata.totalSeasons > 0) {
                builder.addQueryParameter("totalSeasons", metadata.totalSeasons.toString())
            }
        }
        if (metadata.imdbId.isNotBlank()) {
            builder.addQueryParameter("imdbId", metadata.imdbId)
        }

        val encryptedPayload = getText(builder.build().toString())
        val decryptedJson = VidyPayload.decode(
            encodedPayload = encryptedPayload,
            seed = seed,
            mediaId = metadata.tmdbId,
        )
        return JSONObject(decryptedJson)
    }

    private fun getText(url: String): String {
        val request = Request.Builder()
            .url(url)
            .get()
            .header("User-Agent", USER_AGENT)
            .header("Origin", VIDY_ORIGIN)
            .header("Referer", "$VIDY_ORIGIN/")
            // Ask Cloudflare for an uncompressed response. This avoids requiring a Zstandard
            // library in the Android app; the endpoint's payload itself remains base64 text.
            .header("Accept-Encoding", "identity")
            .header("Accept", "*/*")
            .build()

        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("Vidy API HTTP ${response.code} for ${request.url.encodedPath}")
            }
            val encoding = response.header("Content-Encoding").orEmpty()
            if (encoding.isNotBlank() && !encoding.equals("identity", ignoreCase = true)) {
                throw IOException("Vidy API returned unsupported Content-Encoding: $encoding")
            }
            val body = response.body?.string().orEmpty().trim()
            require(body.isNotBlank()) { "Vidy API returned an empty response" }
            require(body.length <= MAX_PAYLOAD_CHARS) { "Vidy API response is too large" }
            return body
        }
    }

    private fun parseQualitySources(root: JSONObject): List<QualitySource> {
        val array = root.optJSONArray("sources") ?: return emptyList()
        val result = LinkedHashMap<String, QualitySource>()
        for (index in 0 until array.length()) {
            val entry = array.optJSONObject(index) ?: continue
            val url = entry.optString("url").trim()
            if (!isHttpsUrl(url) || !url.contains(".m3u8", ignoreCase = true)) continue

            val label = entry.optString("quality").ifBlank { "Auto" }
            val height = qualityHeight(label).takeIf { it > 0 } ?: qualityHeight(url)
            val source = QualitySource(label = label, url = url, height = height)
            result.putIfAbsent(url, source)
        }
        return result.values.toList()
    }

    private fun qualityHeight(value: String): Int {
        val normalized = value.lowercase()
        if (normalized.contains("4k") || normalized.contains("2160") || normalized.contains("uhd")) {
            return 2160
        }
        return Regex("(4320|2160|1440|1080|720|576|540|480|360)")
            .find(normalized)
            ?.groupValues
            ?.getOrNull(1)
            ?.toIntOrNull()
            ?: 0
    }

    private fun isHttpsUrl(value: String): Boolean = runCatching {
        val url = value.toHttpUrl()
        url.isHttps && url.host.isNotBlank() && url.username.isEmpty() && url.password.isEmpty()
    }.getOrDefault(false)

    private fun playbackHeaders(): Map<String, String> = mapOf(
        "User-Agent" to USER_AGENT,
        "Origin" to VIDY_ORIGIN,
        "Referer" to "$VIDY_ORIGIN/",
    )

}
