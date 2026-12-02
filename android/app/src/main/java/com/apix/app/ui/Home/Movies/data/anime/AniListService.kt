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
    private val SERIES_FORMATS = setOf("TV", "TV_SHORT", "ONA", "OVA")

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
        media(type: ANIME, sort: ${'$'}sort, format_in: ${'$'}format_in, search: ${'$'}search, isAdult: false) {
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
            month
            day
          }
          averageScore
          meanScore
          genres
          isAdult
          countryOfOrigin
          relations {
            edges {
              relationType
              node {
                id
                type
                title { romaji english native }
                format
                status
                episodes
                nextAiringEpisode { episode }
                coverImage { extraLarge large }
                bannerImage
                isAdult
                genres
                startDate { year month day }
              }
            }
          }
        }
      }
    }
    """

    private const val SEARCH_MATCH_QUERY = """
    query (${'$'}search: String, ${'$'}type: MediaType) {
      Page(page: 1, perPage: 8) {
        media(type: ${'$'}type, search: ${'$'}search, isAdult: false, sort: [SEARCH_MATCH, POPULARITY_DESC]) {
          id
          format
          status
          episodes
          startDate { year month day }
          title { romaji english native }
          synonyms
          relations {
            edges {
              relationType
              node {
                id
                format
                type
                episodes
                startDate { year month day }
                title { romaji english native }
              }
            }
          }
        }
      }
    }
    """

    private const val DETAIL_QUERY = """
    query (${'$'}id: Int) {
      Media(id: ${'$'}id, type: ANIME, isAdult: false) {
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
          month
          day
        }
        averageScore
        meanScore
        genres
        isAdult
        countryOfOrigin
        studios(isMain: true) {
          nodes {
            id
            name
          }
        }
        relations {
          edges {
            relationType
            node {
              id
              title {
                romaji
                english
                native
              }
              format
              type
              status
              episodes
              nextAiringEpisode {
                episode
              }
              coverImage {
                extraLarge
                large
              }
              bannerImage
              isAdult
              genres
              startDate {
                year
                month
                day
              }
            }
          }
        }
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
        val rootMedia = resolveSeriesRoot(media, emptyMap())
        val item = mapMediaToApixItem(rootMedia) ?: return null
        itemCache.put(aniListId, item)
        itemCache.put(item.aniListId, item)
        return item
    }

    private suspend fun parseMediaList(data: JSONObject?): List<ApixItem> {
        if (data == null) return emptyList()
        val page = data.optJSONObject("Page") ?: return emptyList()
        val mediaArr = page.optJSONArray("media") ?: return emptyList()
        val pageMedia = LinkedHashMap<Int, JSONObject>()
        for (i in 0 until mediaArr.length()) {
            val media = mediaArr.optJSONObject(i) ?: continue
            val id = media.optInt("id", 0)
            if (id > 0) pageMedia[id] = media
        }

        // Collapse a sequel into its earliest linked season, not a second catalogue card.
        val grouped = LinkedHashMap<Int, ApixItem>()
        for (media in pageMedia.values) {
            if (media.optBoolean("isAdult", false)) continue
            val root = resolveSeriesRoot(media, pageMedia)
            val rootId = root.optInt("id", 0)
            if (rootId <= 0 || grouped.containsKey(rootId)) continue
            val item = mapMediaToApixItem(root) ?: continue
            grouped[rootId] = item
            itemCache.put(item.aniListId, item)
        }
        return grouped.values.toList()
    }

    private suspend fun resolveSeriesRoot(
        media: JSONObject,
        pageMedia: Map<Int, JSONObject>,
    ): JSONObject {
        val prequelId = findSeriesPrequelId(media) ?: return media
        return pageMedia[prequelId]
            ?: executeQuery(DETAIL_QUERY, mapOf("id" to prequelId), "detail_" + prequelId)
                ?.optJSONObject("Media")
            ?: media
    }

    private fun findSeriesPrequelId(media: JSONObject): Int? {
        if (media.optString("format").uppercase(Locale.ROOT) !in SERIES_FORMATS) return null
        val edges = media.optJSONObject("relations")?.optJSONArray("edges") ?: return null
        for (i in 0 until edges.length()) {
            val edge = edges.optJSONObject(i) ?: continue
            if (!edge.optString("relationType").equals("PREQUEL", true)) continue
            val node = edge.optJSONObject("node") ?: continue
            if (node.optString("type").uppercase(Locale.ROOT) != "ANIME") continue
            if (node.optBoolean("isAdult", false)) continue
            if (node.optString("format").uppercase(Locale.ROOT) !in SERIES_FORMATS) continue
            val genres = node.optJSONArray("genres")
            val blocked = (0 until (genres?.length() ?: 0)).any { index ->
                val genre = genres?.optString(index).orEmpty()
                genre.equals("Hentai", true) || genre.contains("Adult", true)
            }
            if (blocked) continue
            val id = node.optInt("id", 0)
            if (id > 0) return id
        }
        return null
    }

    private fun mapMediaToApixItem(m: JSONObject): ApixItem? {
        val id = m.optInt("id", 0)
        if (id <= 0) return null

        // Content safety filter: block 18+ and Hentai explicitly
        val isAdult = m.optBoolean("isAdult", false)
        val genresArr = m.optJSONArray("genres")
        val genresList = if (genresArr != null) {
            (0 until genresArr.length()).mapNotNull { genresArr.optString(it) }
        } else emptyList()

        if (isAdult || genresList.any { it.equals("Hentai", ignoreCase = true) || it.contains("Adult", ignoreCase = true) }) {
            return null
        }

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

        val rawDescription = m.optString("description", "")
        val desc = android.text.Html.fromHtml(rawDescription, android.text.Html.FROM_HTML_MODE_COMPACT)
            .toString()
            .replace(Regex("[\\t\\n\\r\\u0000-\\u001F]+"), " ")
            .replace(Regex("\\s{2,}"), " ")
            .trim()

        val format = m.optString("format", "TV").uppercase(Locale.ROOT)
        val isMovie = format == "MOVIE"

        val status = m.optString("status", "").uppercase(Locale.ROOT)
        val startDateObj = m.optJSONObject("startDate")
        val startYear = startDateObj?.optInt("year", 0) ?: 0
        val startMonth = startDateObj?.optInt("month", 0) ?: 0
        val startDay = startDateObj?.optInt("day", 0) ?: 0
        val yearStr = if (startYear > 0) startYear.toString() else ""

        // Release date & upcoming detection
        val isNotYetReleased = status == "NOT_YET_RELEASED"
        val formattedDate = if (startYear > 0 && startMonth > 0 && startDay > 0) {
            String.format(Locale.US, "%04d-%02d-%02d", startYear, startMonth, startDay)
        } else if (isNotYetReleased) {
            "UPCOMING"
        } else if (startYear > 0) {
            "$startYear-01-01"
        } else ""

        val score = m.optInt("averageScore", m.optInt("meanScore", 0))
        val ratingVal = if (score > 0) score / 10f else 0f
        val ratingStr = if (ratingVal > 0f) String.format(Locale.US, "%.1f", ratingVal) else ""

        // Studio and country information
        val studiosArr = m.optJSONObject("studios")?.optJSONArray("nodes")
        val studioName = if (studiosArr != null && studiosArr.length() > 0) {
            studiosArr.optJSONObject(0)?.optString("name", "").orEmpty()
        } else ""
        val country = m.optString("countryOfOrigin", "JP").uppercase(Locale.ROOT)

        // Calculate available episodes for main work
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

        // Parse relations for multi-season grouping and separate special/movie sections
        val relationsArr = m.optJSONObject("relations")?.optJSONArray("edges")
        val sequels = mutableListOf<JSONObject>()

        if (relationsArr != null) {
            for (i in 0 until relationsArr.length()) {
                val edge = relationsArr.optJSONObject(i) ?: continue
                val relType = edge.optString("relationType", "").uppercase(Locale.ROOT)
                val node = edge.optJSONObject("node") ?: continue
                val nodeType = node.optString("type", "").uppercase(Locale.ROOT)
                val nodeFormat = node.optString("format", "").uppercase(Locale.ROOT)
                if (nodeType != "ANIME" || nodeFormat != "TV") continue
                if (node.optBoolean("isAdult", false)) continue
                val nodeGenres = node.optJSONArray("genres")
                val isNodeAdult = (0 until (nodeGenres?.length() ?: 0)).any {
                    val genre = nodeGenres?.optString(it).orEmpty()
                    genre.equals("Hentai", true) || genre.contains("Adult", true)
                }
                if (isNodeAdult) continue

                // Only chronological sequel seasons are grouped. Movies, recaps and spin-offs stay separate.
                if (relType == "SEQUEL") sequels.add(node)
            }
        }

        val orderedSequels = sequels.sortedWith(compareBy<JSONObject> {
            it.optJSONObject("startDate")?.optInt("year", 0) ?: 0
        }.thenBy {
            it.optJSONObject("startDate")?.optInt("month", 0) ?: 0
        }.thenBy {
            it.optJSONObject("startDate")?.optInt("day", 0) ?: 0
        })
        val seasonsList = mutableListOf<ApixSeason>()
        if (!isMovie) {
            // Season 1: main entry
            var seasonIndex = 1
            val s1Eps = if (availableEpisodes > 0) {
                (1..availableEpisodes).map { epNum ->
                    ApixEpisode(
                        id = "anilist_${id}_s1_e$epNum",
                        number = epNum,
                        season = 1,
                        title = "الحلقة $epNum",
                        overview = "",
                        stillUrl = poster,
                        aniListId = id
                    )
                }
            } else emptyList()

            seasonsList.add(
                ApixSeason(
                    number = 1,
                    title = "الموسم 1",
                    episodes = s1Eps,
                    aniListId = id
                )
            )

            // Sequels grouped as Season 2, Season 3...
            for (seqNode in orderedSequels) {
                seasonIndex++
                val seqId = seqNode.optInt("id", 0)
                val seqTitleObj = seqNode.optJSONObject("title")
                val seqTitle = seqTitleObj?.optString("english", "").orEmpty().ifBlank {
                    seqTitleObj?.optString("romaji", "").orEmpty()
                }
                val seqTotal = seqNode.optInt("episodes", 0)
                val seqNextAir = seqNode.optJSONObject("nextAiringEpisode")
                val seqAvailable = when {
                    seqNextAir != null -> (seqNextAir.optInt("episode", 1) - 1).coerceAtLeast(0)
                    seqTotal > 0 -> seqTotal
                    else -> 0
                }
                val seqPoster = seqNode.optJSONObject("coverImage")?.optString("extraLarge", poster) ?: poster

                val seqEps = if (seqAvailable > 0) {
                    (1..seqAvailable).map { epNum ->
                        ApixEpisode(
                            id = "anilist_${seqId}_s${seasonIndex}_e$epNum",
                            number = epNum,
                            season = seasonIndex,
                            title = "الحلقة $epNum",
                            overview = "",
                            stillUrl = seqPoster,
                            aniListId = seqId
                        )
                    }
                } else emptyList()

                seasonsList.add(
                    ApixSeason(
                        number = seasonIndex,
                        title = "الموسم $seasonIndex",
                        episodes = seqEps,
                        aniListId = seqId
                    )
                )
            }

        }

        val alts = mutableListOf<String>()
        if (romajiTitle.isNotBlank() && romajiTitle != displayTitle) alts.add(romajiTitle)
        if (nativeTitle.isNotBlank() && nativeTitle != displayTitle) alts.add(nativeTitle)

        val genreLabel = if (genresList.isNotEmpty()) genresList.take(3).joinToString(" • ") else "أنمي"
        val subLabel = when {
            isMovie && country == "KR" -> "فيلم أنمي كوري"
            isMovie -> "فيلم أنمي ياباني"
            country == "KR" -> "مسلسل أنمي كوري"
            else -> "مسلسل أنمي ياباني"
        }

        return ApixItem(
            id = "anilist_$id",
            tmdbId = 0,
            aniListId = id,
            title = displayTitle,
            altTitles = alts,
            subtitle = subLabel,
            overview = desc,
            posterUrl = poster,
            backdropUrl = backdrop,
            year = yearStr,
            rating = ratingStr,
            duration = "",
            genre = genreLabel,
            studioId = studioName,
            kind = ApixKind.ANIME,
            seasons = seasonsList,
            contentProvider = "ANILIST",
            releaseDate = formattedDate
        )
    }

    data class AniListMatch(
        val aniListId: Int,
        val episodeNumber: Int,
        val matchedTitle: String = "",
    )

    /**
     * Dynamically matches a TMDB anime item to its corresponding AniList ID on-demand at playback time.
     * No caching or database persistence is performed.
     */
    suspend fun matchTmdbToAniList(
        searchTitle: String,
        englishTitle: String = "",
        nativeTitle: String = "",
        alternativeTitles: List<String> = emptyList(),
        year: String = "",
        seasonNumber: Int = 1,
        episodeNumber: Int = 1,
        isMovie: Boolean = false,
        tmdbToken: String = "",
    ): AniListMatch? {
        val candidates = (listOf(englishTitle, searchTitle, nativeTitle) + alternativeTitles)
            .map { it.trim() }
            .filter { it.isNotBlank() && it.length >= 2 }
            .distinct()

        if (candidates.isEmpty()) return null

        for (queryStr in candidates) {
            val queryWithSeason = if (!isMovie && seasonNumber > 1) "$queryStr Season $seasonNumber" else queryStr
            val vars = mapOf("search" to queryWithSeason, "type" to "ANIME")
            val result = executeQuery(SEARCH_MATCH_QUERY, vars, "match_${queryWithSeason.hashCode()}")
            val mediaArray = result?.optJSONObject("Page")?.optJSONArray("media")
            if (mediaArray != null && mediaArray.length() > 0) {
                if (isMovie) {
                    for (i in 0 until mediaArray.length()) {
                        val m = mediaArray.optJSONObject(i) ?: continue
                        val fmt = m.optString("format")
                        if (fmt == "MOVIE" || fmt.isBlank()) {
                            return AniListMatch(
                                aniListId = m.optInt("id"),
                                episodeNumber = 1,
                                matchedTitle = m.optJSONObject("title")?.optString("romaji").orEmpty()
                            )
                        }
                    }
                    val first = mediaArray.optJSONObject(0)
                    if (first != null) {
                        return AniListMatch(
                            aniListId = first.optInt("id"),
                            episodeNumber = 1,
                            matchedTitle = first.optJSONObject("title")?.optString("romaji").orEmpty()
                        )
                    }
                } else {
                    if (seasonNumber > 1) {
                        for (i in 0 until mediaArray.length()) {
                            val m = mediaArray.optJSONObject(i) ?: continue
                            val romaji = m.optJSONObject("title")?.optString("romaji", "").orEmpty()
                            val eng = m.optJSONObject("title")?.optString("english", "").orEmpty()
                            val romanSeason = when (seasonNumber) { 2 -> "II"; 3 -> "III"; 4 -> "IV"; 5 -> "V"; else -> "" }
                            val seasonRegex = Regex("(?i)\\b(?:season\\s*${seasonNumber}|${seasonNumber}(?:nd|rd|th|st)\\s*season|part\\s*${seasonNumber}|cour\\s*${seasonNumber}${if (romanSeason.isNotEmpty()) "|\\b$romanSeason\\b" else ""})\\b")
                            if (seasonRegex.containsMatchIn(romaji) || seasonRegex.containsMatchIn(eng)) {
                                return AniListMatch(
                                    aniListId = m.optInt("id"),
                                    episodeNumber = episodeNumber,
                                    matchedTitle = romaji.ifBlank { eng }
                                )
                            }
                        }
                    }

                    val baseVars = mapOf("search" to queryStr, "type" to "ANIME")
                    val baseResult = executeQuery(SEARCH_MATCH_QUERY, baseVars, "match_base_${queryStr.hashCode()}")
                    val baseMedia = baseResult?.optJSONObject("Page")?.optJSONArray("media")?.optJSONObject(0)
                        ?: mediaArray.optJSONObject(0)

                    if (baseMedia != null) {
                        if (seasonNumber <= 1) {
                            return AniListMatch(
                                aniListId = baseMedia.optInt("id"),
                                episodeNumber = episodeNumber,
                                matchedTitle = baseMedia.optJSONObject("title")?.optString("romaji").orEmpty()
                            )
                        }

                        val relations = baseMedia.optJSONObject("relations")?.optJSONArray("edges")
                        val sequels = mutableListOf<JSONObject>()
                        if (relations != null) {
                            for (r in 0 until relations.length()) {
                                val edge = relations.optJSONObject(r) ?: continue
                                if (edge.optString("relationType") == "SEQUEL") {
                                    edge.optJSONObject("node")?.let { sequels.add(it) }
                                }
                            }
                        }
                        sequels.sortWith(compareBy<JSONObject> {
                            it.optJSONObject("startDate")?.optInt("year", 0) ?: 0
                        }.thenBy {
                            it.optJSONObject("startDate")?.optInt("month", 0) ?: 0
                        })

                        val sequelIndex = seasonNumber - 2
                        if (sequelIndex in sequels.indices) {
                            val seq = sequels[sequelIndex]
                            return AniListMatch(
                                aniListId = seq.optInt("id"),
                                episodeNumber = episodeNumber,
                                matchedTitle = seq.optJSONObject("title")?.optString("romaji").orEmpty()
                            )
                        }

                        return AniListMatch(
                            aniListId = baseMedia.optInt("id"),
                            episodeNumber = episodeNumber,
                            matchedTitle = baseMedia.optJSONObject("title")?.optString("romaji").orEmpty()
                        )
                    }
                }
            }
        }
        return null
    }

}
