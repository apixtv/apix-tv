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
    /** Stable identity used for server ordering/readiness; never derived from the label text. */
    const val SOURCE_ID = "vidy_server1"
    /**
     * Vidy's API (behind Cloudflare) answers /seed with HTTP 403 {"error":"forbidden"} when the
     * request carries no Accept-Language. Browsers always send one; verified live: the same
     * request succeeds with this header and fails without it.
     */
    internal const val ACCEPT_LANGUAGE = "en-US,en;q=0.9"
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

    internal data class QualitySource(
        val label: String,
        val url: String,
        /** 0 = Auto (adaptive master playlist). */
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
                stage("TMDB", "id=$tmdbId kind=${item.kind} season=$season episode=$episode")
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

                stage("Metadata", "titleChars=${metadata.title.length} year=${metadata.year.ifBlank { "-" }} imdb=${metadata.imdbId.isNotBlank()} seasons=${metadata.totalSeasons}")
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
                val renditions = sources.count { it.height > 0 }
                val hasAuto = sources.any { it.height == 0 }
                stage("JSON", "sources=${sourcesJson.optJSONArray("sources")?.length() ?: 0} playlist=${sourcesJson.has("playlist")}")
                stage("Quality", "valid=${sources.size} renditions=$renditions auto=$hasAuto")
                if (sources.isEmpty()) {
                    onProgress("Vidy: API لم يُرجع روابط تشغيل")
                    return@withContext
                }

                // Auto (real master playlist) first, then 4K/2160p down to the lowest rendition.
                // The individual renditions stay selectable; the master stays the Auto choice.
                sources.forEach { source ->
                    onLink(
                        newExtractorLink(
                            source = SOURCE_NAME,
                            name = if (source.height == 0) "Auto" else SOURCE_NAME,
                            url = source.url,
                            type = ExtractorLinkType.M3U8,
                        ) {
                            sourceId = SOURCE_ID
                            quality = source.height
                            referer = "$VIDY_ORIGIN/"
                            headers = playbackHeaders()
                        }
                    )
                }
                stage("Bridge", "emitted=${sources.size}")

                val labels = sources.joinToString(", ") { it.label }
                Log.i(TAG, "Vidy returned ${sources.size} link(s): $labels")
                onProgress("Vidy: تم استخراج ${sources.size} روابط: $labels")
            }
        }
    }

    /** Stage log for diagnosis. Never logs seeds, cookies, tokens or signed stream URLs. */
    private fun stage(name: String, detail: String) {
        Log.i(TAG, "[$name] $detail")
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
        val seedJson = getText(seedUrl.toString(), "Seed")
        val seed = JSONObject(seedJson).optString("seed")
        stage("Seed", "valid=${seed.isNotBlank()} chars=${seed.length}")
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

        val encryptedPayload = getText(builder.build().toString(), "Sources")
        val decryptedJson = runCatching {
            VidyPayload.decode(
                encodedPayload = encryptedPayload,
                seed = seed,
                mediaId = metadata.tmdbId,
            )
        }.onFailure { stage("VidyPayload", "decode failed: ${it.javaClass.simpleName}") }
            .getOrThrow()
        stage("VidyPayload", "decoded chars=${decryptedJson.length}")
        return JSONObject(decryptedJson)
    }

    /** Request headers sent to Vidy's API. Exposed for unit tests. */
    internal fun apiHeaders(): Map<String, String> = linkedMapOf(
        "User-Agent" to USER_AGENT,
        "Origin" to VIDY_ORIGIN,
        "Referer" to "$VIDY_ORIGIN/",
        "Accept-Language" to ACCEPT_LANGUAGE,
        // Ask Cloudflare for an uncompressed response. This avoids requiring a Zstandard
        // library in the Android app; the endpoint's payload itself remains base64 text.
        "Accept-Encoding" to "identity",
        "Accept" to "*/*",
    )

    private fun getText(url: String, stageName: String): String {
        val builder = Request.Builder().url(url).get()
        apiHeaders().forEach { (name, value) -> builder.header(name, value) }
        val request = builder.build()

        http.newCall(request).execute().use { response ->
            stage(
                stageName,
                "http=${response.code} encoding=${response.header("Content-Encoding").orEmpty().ifBlank { "identity" }}"
            )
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

    /**
     * Parses the decoded payload. Vidy returns BOTH `sources[]` (one HLS media playlist per
     * resolution) and `playlist` (the real adaptive master). The master is kept as Auto
     * (quality 0) even when `sources` is not empty; it used to be dropped in that case, which
     * removed the automatic quality. Result order: Auto first, then highest resolution first.
     */
    internal fun parseQualitySources(root: JSONObject): List<QualitySource> {
        val result = LinkedHashMap<String, QualitySource>()
        root.optString("playlist").trim()
            .takeIf { isHttpsUrl(it) && isHlsPlaylistUrl(it) }
            ?.let { result[it] = QualitySource(label = "Auto", url = it, height = 0) }

        val array = root.optJSONArray("sources")
        val renditions = ArrayList<QualitySource>()
        if (array != null) for (index in 0 until array.length()) {
            val entry = array.optJSONObject(index) ?: continue
            val url = entry.optString("url").trim()
            if (!isHttpsUrl(url) || !isHlsPlaylistUrl(url) || result.containsKey(url)) continue

            val label = entry.optString("quality").ifBlank { "Auto" }
            val height = qualityHeight(label).takeIf { it > 0 } ?: qualityHeight(url)
            if (renditions.none { it.url == url }) {
                renditions += QualitySource(label = label, url = url, height = height)
            }
        }
        renditions.sortedByDescending { it.height }.forEach { result.putIfAbsent(it.url, it) }
        return result.values.toList()
    }

    /** A playable HLS playlist, never an init segment (init.mp4) or a media segment (.m4s/.ts). */
    internal fun isHlsPlaylistUrl(url: String): Boolean {
        val path = runCatching { url.toHttpUrl().encodedPath }.getOrDefault(url).lowercase()
        if (path.endsWith(".m4s") || path.endsWith(".ts") || path.endsWith(".mp4")) return false
        return url.contains(".m3u8", ignoreCase = true) || url.contains(".txt", ignoreCase = true)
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
