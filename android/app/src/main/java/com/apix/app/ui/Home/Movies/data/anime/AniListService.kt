package com.apix.app.ui.Home.Movies.data.anime

import android.util.Log
import android.util.LruCache
import com.apix.app.ui.Home.Movies.data.ApixEpisode
import com.apix.app.ui.Home.Movies.data.ApixItem
import com.apix.app.ui.Home.Movies.data.ApixKind
import com.apix.app.ui.Home.Movies.data.ApixSeason
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Direct client for AniList GraphQL API (https://graphql.anilist.co).
 * Independent of TMDB/TIMPD tokens. Handles rate-limits, in-memory caching,
 * format separation (TV vs MOVIE), and mapping to ApixItem.
 */
object AniListService {
    private const val TAG = "AniListService"
    private const val ENDPOINT = "https://graphql.anilist.co"

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    private val mediaTypeJson = "application/json; charset=utf-8".toMediaType()

    // Cache: key -> JSON result
    private val queryCache = LruCache<String, JSONObject>(150)
    private val itemCache = LruCache<Int, ApixItem>(200)

    // In-flight mutex per query to deduplicate requests
    private val inFlightMap = ConcurrentHashMap<String, Mutex>()

    private const val LIST_PAGE_QUERY = """
    query (${'$'}page: Int, ${'$'}perPage: Int, ${'$'}sort: [MediaSort], ${'$'}format_in: [MediaFormat], ${'$'}search: String) {
      Page(page: ${'$'}page, perPage: ${'$'}perPage) {
        pageInfo {
          total
          currentPage
          lastPage
          hasNextPage
        }
        media(type: ANIME, sort: ${'$'}sort, format_in: ${'$'}format_in, search: ${'$'}search) {
          id
          title {
            romaji
            english
            native
          }
          description(asHtml: false)
          coverImage {
            extraLarge
            large
            medium
          }
          bannerImage
          format
          status
          episodes
          nextAiringEpisode {
            episode
            airingAt
          }
          startDate {
            year
          }
          averageScore
          meanScore
          genres
        }
      }
    }
    """

    private const val DETAIL_QUERY = """
    query (${'$'}id: Int) {
      Media(id: ${'$'}id, type: ANIME) {
        id
        title {
          romaji
          english
          native
        }
        description(asHtml: false)
        coverImage {
          extraLarge
          large
          medium
        }
        bannerImage
        format
        status
        episodes
        nextAiringEpisode {
          episode
          airingAt
        }
        startDate {
          year
        }
        averageScore
        meanScore
        genres
        trailer {
          id
          site
        }
      }
    }
    """

    /**
     * Executes a raw GraphQL query with caching and rate limit back-off.
     */
    private suspend fun executeQuery(
        query: String,
        variables: Map<String, Any?>,
        cacheKey: String? = null
    ): JSONObject? = withContext(Dispatchers.IO) {
        if (cacheKey != null) {
            val cached = queryCache.get(cacheKey)
            if (cached != null) return@withContext cached
        }

        val mutex = if (cacheKey != null) {
            inFlightMap.computeIfAbsent(cacheKey) { Mutex() }
        } else Mutex()

        mutex.withLock {
            if (cacheKey != null) {
                val cached = queryCache.get(cacheKey)
                if (cached != null) return@withContext cached
            }

            val payload = JSONObject().apply {
                put("query", query)
                val vars = JSONObject()
                variables.forEach { (k, v) ->
                    if (v is List<*>) {
                        val arr = JSONArray()
                        v.forEach { arr.put(it) }
                        vars.put(k, arr)
                    } else {
                        vars.put(k, v)
                    }
                }
                put("variables", vars)
            }

            var attempts = 0
            while (attempts < 3) {
                attempts++
                try {
                    val req = Request.Builder()
                        .url(ENDPOINT)
                        .addHeader("Accept", "application/json")
                        .addHeader("Content-Type", "application/json")
                        .post(payload.toString().toRequestBody(mediaTypeJson))
                        .build()

                    httpClient.newCall(req).execute().use { resp ->
                        if (resp.code == 429) {
                            val retryAfter = resp.header("Retry-After")?.toLongOrNull() ?: 2L
                            Log.w(TAG, "AniList 429 Rate limited. Backing off for $retryAfter seconds.")
                            delay(retryAfter * 1000L)
                            return@use
                        }

                        if (!resp.isSuccessful) {
                            Log.e(TAG, "AniList query failed with code ${resp.code}: ${resp.message}")
                            return@withContext null
                        }

                        val bodyStr = resp.body?.string() ?: return@withContext null
                        val json = JSONObject(bodyStr)
                        if (json.has("errors")) {
                            Log.e(TAG, "AniList GraphQL errors: ${json.optJSONArray("errors")}")
                        }

                        val data = json.optJSONObject("data")
                        if (data != null && cacheKey != null) {
                            queryCache.put(cacheKey, data)
                        }
                        return@withContext data
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    Log.w(TAG, "AniList network exception attempt $attempts: ${e.message}")
                    if (attempts < 3) delay(1000L)
                }
            }
            null
        }
    }

    /**
     * Fetches trending / popular anime series.
     */
    suspend fun getPopularAnimeSeries(page: Int = 1, perPage: Int = 20): List<ApixItem> {
        val vars = mapOf(
            "page" to page,
            "perPage" to perPage,
            "sort" to listOf("TRENDING_DESC", "POPULARITY_DESC"),
            "format_in" to listOf("TV", "TV_SHORT", "ONA", "OVA")
        )
        val data = executeQuery(LIST_PAGE_QUERY, vars, "popular_series_$page")
        return parseMediaList(data)
    }

    /**
     * Fetches top rated anime series.
     */
    suspend fun getTopRatedAnimeSeries(page: Int = 1, perPage: Int = 20): List<ApixItem> {
        val vars = mapOf(
            "page" to page,
            "perPage" to perPage,
            "sort" to listOf("SCORE_DESC"),
            "format_in" to listOf("TV", "TV_SHORT", "ONA", "OVA")
        )
        val data = executeQuery(LIST_PAGE_QUERY, vars, "top_rated_series_$page")
        return parseMediaList(data)
    }

    /**
     * Fetches popular anime movies.
     */
    suspend fun getPopularAnimeMovies(page: Int = 1, perPage: Int = 20): List<ApixItem> {
        val vars = mapOf(
            "page" to page,
            "perPage" to perPage,
            "sort" to listOf("TRENDING_DESC", "POPULARITY_DESC"),
            "format_in" to listOf("MOVIE")
        )
        val data = executeQuery(LIST_PAGE_QUERY, vars, "popular_movies_$page")
        return parseMediaList(data)
    }

    /**
     * Searches AniList for anime by keyword.
     */
    suspend fun searchAnime(query: String, page: Int = 1, perPage: Int = 20): List<ApixItem> {
        if (query.isBlank()) return emptyList()
        val vars = mapOf(
            "page" to page,
            "perPage" to perPage,
            "search" to query.trim(),
            "sort" to listOf("SEARCH_MATCH", "POPULARITY_DESC")
        )
        val data = executeQuery(LIST_PAGE_QUERY, vars, "search_${query.trim()}_$page")
        return parseMediaList(data)
    }

    /**
     * Fetches complete anime details by AniList ID.
     */
    suspend fun getAnimeDetails(aniListId: Int): ApixItem? {
        val cached = itemCache.get(aniListId)
        if (cached != null) return cached

        val vars = mapOf("id" to aniListId)
        val data = executeQuery(DETAIL_QUERY, vars, "detail_$aniListId") ?: return null
        val media = data.optJSONObject("Media") ?: return null
        val item = mapMediaToApixItem(media)
        itemCache.put(aniListId, item)
        return item
    }

    private fun parseMediaList(data: JSONObject?): List<ApixItem> {
        if (data == null) return emptyList()
        val page = data.optJSONObject("Page") ?: return emptyList()
        val mediaArr = page.optJSONArray("media") ?: return emptyList()
        val items = mutableListOf<ApixItem>()
        for (i in 0 until mediaArr.length()) {
            val m = mediaArr.optJSONObject(i) ?: continue
            val item = mapMediaToApixItem(m)
            items.add(item)
            itemCache.put(item.aniListId, item)
        }
        return items
    }

    private fun mapMediaToApixItem(m: JSONObject): ApixItem {
        val id = m.optInt("id", 0)
        val titleObj = m.optJSONObject("title")
        val englishTitle = titleObj?.optString("english", "").orEmpty()
        val romajiTitle = titleObj?.optString("romaji", "").orEmpty()
        val nativeTitle = titleObj?.optString("native", "").orEmpty()
        val displayTitle = when {
            englishTitle.isNotBlank() -> englishTitle
            romajiTitle.isNotBlank() -> romajiTitle
            nativeTitle.isNotBlank() -> nativeTitle
            else -> "Anime #$id"
        }

        val coverObj = m.optJSONObject("coverImage")
        val poster = coverObj?.optString("extraLarge", "")
            ?: coverObj?.optString("large", "")
            ?: coverObj?.optString("medium", "")
            ?: ""

        val backdrop = m.optString("bannerImage", "").ifBlank { poster }

        var desc = m.optString("description", "")
        desc = desc.replace(Regex("<[^>]*>"), "").replace("&quot;", "\"").replace("&amp;", "&")

        val format = m.optString("format", "TV").uppercase(Locale.ROOT)
        val isMovie = format == "MOVIE"

        val year = m.optJSONObject("startDate")?.optInt("year", 0) ?: 0
        val yearStr = if (year > 0) year.toString() else ""

        val score = m.optInt("averageScore", m.optInt("meanScore", 0))
        val ratingVal = if (score > 0) score / 10f else 0f
        val ratingStr = if (ratingVal > 0f) String.format(Locale.US, "%.1f", ratingVal) else ""

        // Calculate available episodes
        val totalReportedEpisodes = m.optInt("episodes", 0)
        val nextAiring = m.optJSONObject("nextAiringEpisode")
        val availableEpisodes = when {
            isMovie -> 1
            nextAiring != null -> {
                val nextEp = nextAiring.optInt("episode", 1)
                (nextEp - 1).coerceAtLeast(0)
            }
            totalReportedEpisodes > 0 -> totalReportedEpisodes
            else -> 0
        }

        // Build logical seasons and episodes
        val seasons = if (isMovie) {
            listOf(
                ApixSeason(
                    number = 1,
                    title = "فيلم",
                    episodes = listOf(
                        ApixEpisode(
                            id = "anilist_${id}_m1",
                            number = 1,
                            season = 1,
                            title = displayTitle,
                            overview = desc,
                            stillUrl = poster
                        )
                    )
                )
            )
        } else {
            val epCount = if (availableEpisodes > 0) availableEpisodes else 12
            val eps = (1..epCount).map { epNum ->
                ApixEpisode(
                    id = "anilist_${id}_s1_e$epNum",
                    number = epNum,
                    season = 1,
                    title = "الحلقة $epNum",
                    overview = "",
                    stillUrl = poster
                )
            }
            listOf(
                ApixSeason(
                    number = 1,
                    title = "الموسم 1",
                    episodes = eps
                )
            )
        }

        val alts = mutableListOf<String>()
        if (romajiTitle.isNotBlank() && romajiTitle != displayTitle) alts.add(romajiTitle)
        if (nativeTitle.isNotBlank() && nativeTitle != displayTitle) alts.add(nativeTitle)

        return ApixItem(
            id = "anilist_$id",
            tmdbId = 0,
            aniListId = id,
            title = displayTitle,
            altTitles = alts,
            subtitle = if (isMovie) "فيلم أنمي" else "مسلسل أنمي",
            overview = desc,
            posterUrl = poster,
            backdropUrl = backdrop,
            year = yearStr,
            rating = ratingStr,
            duration = "",
            genre = "أنمي",
            kind = ApixKind.ANIME,
            seasons = seasons,
            contentProvider = "ANILIST"
        )
    }
}
