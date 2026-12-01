package com.apix.app.ui.Home.Movies.data

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import android.util.Log
import com.apix.app.ui.Home.Movies.engine.UniversalExtractor
import com.apix.app.ui.Home.Movies.engine.MovieGateway
import com.apix.app.ui.Home.Movies.engine.FavoriteStore
import com.apix.app.ui.Home.Movies.player.ApixLinkPolicy
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Collections
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

val FAMOUS_COLLECTIONS = listOf(
    ApixItem(
        id = "collection:86311",
        title = "سلسلة المنتقمون (Avengers)",
        subtitle = "عالم مارفل السينمائي",
        overview = "جميع أجزاء سلسلة المنتقمون ملحمة الأبطال الخارقين الكاملة",
        posterUrl = "https://image.tmdb.org/t/p/w500/tL6n05PPbK8c6DoxO9Ucx6w21iN.jpg",
        backdropUrl = "https://image.tmdb.org/t/p/w1280/2UNUv4NJdC36E5myDHACBJ99EwL.jpg",
        kind = ApixKind.MOVIE,
        rating = "8.6",
        year = "2012-2019",
        tags = listOf("مارفل", "خيال علمي", "أكشن")
    ),
    ApixItem(
        id = "collection:1241",
        title = "سلسلة هاري بوتر (Harry Potter)",
        subtitle = "عالم السحر وهوغوورتس",
        overview = "المجموعة الكاملة لجميع أفلام هاري بوتر من البداية حتى النهاية",
        posterUrl = "https://image.tmdb.org/t/p/w500/eVPs2Y0LyvTLZn6AP5Z6taG9cuC.jpg",
        backdropUrl = "https://image.tmdb.org/t/p/w1280/4gV0rKUjB1nLUdZB4zIltLvNZZr.jpg",
        kind = ApixKind.MOVIE,
        rating = "8.4",
        year = "2001-2011",
        tags = listOf("سحر", "مغامرة", "فانتازيا")
    ),
    ApixItem(
        id = "collection:119",
        title = "سلسلة سيد الخواتم (The Lord of the Rings)",
        subtitle = "ثلاثية الأرض الوسطى الملحمية",
        overview = "ثلاثية سيد الخواتم الحائزة على جوائز الأوسكار",
        posterUrl = "https://image.tmdb.org/t/p/w500/p4A545t1q1iW9Xl3Qf84L4m90N5.jpg",
        backdropUrl = "https://image.tmdb.org/t/p/w1280/bccR2CGTWVVSZAG0yqmy3DIvhTX.jpg",
        kind = ApixKind.MOVIE,
        rating = "8.9",
        year = "2001-2003",
        tags = listOf("فانتازيا", "مغامرة", "ملحمي")
    ),
    ApixItem(
        id = "collection:531241",
        title = "سلسلة سبايدرمان (Spider-Man)",
        subtitle = "أفلام الرجل العنكبوت",
        overview = "مغامرات الرجل العنكبوت بيتر باركر في مواجهة أشرس الأعداء",
        posterUrl = "https://image.tmdb.org/t/p/w500/8X0Xn1f33kC4ZfV5Qf84L4m90N5.jpg",
        backdropUrl = "https://image.tmdb.org/t/p/w1280/AvnqpRwlEaYNVL6wzC4RN94EdSd.jpg",
        kind = ApixKind.MOVIE,
        rating = "8.3",
        year = "2017-2021",
        tags = listOf("مارفل", "أكشن", "بطل خارق")
    ),
    ApixItem(
        id = "collection:9485",
        title = "سلسلة السرعة والغضب (Fast & Furious)",
        subtitle = "سباقات ومغامرات دوم توريتو وعائلته",
        overview = "جميع أجزاء سلسلة Fast & Furious الحافلة بالإثارة والسيارات الخارقة",
        posterUrl = "https://image.tmdb.org/t/p/w500/mBaXZzM19r5eZgK1N94EdSd8.jpg",
        backdropUrl = "https://image.tmdb.org/t/p/w1280/zBG5B6LpXfG5mN64EdSd9.jpg",
        kind = ApixKind.MOVIE,
        rating = "7.5",
        year = "2001-2023",
        tags = listOf("أكشن", "سباقات", "إثارة")
    ),
    ApixItem(
        id = "collection:263",
        title = "سلسلة فارس الظلام (The Dark Knight)",
        subtitle = "ثلاثية كريستوفر نولان الأسطورية",
        overview = "ملحمة باتمان في مواجهة الجوكر وبين في مدينة غوثام",
        posterUrl = "https://image.tmdb.org/t/p/w500/qJ2tW6WMUDux911r6m7haRef0WH.jpg",
        backdropUrl = "https://image.tmdb.org/t/p/w1280/c86hn5lq1K0lO2uL8yR1xV7wG.jpg",
        kind = ApixKind.MOVIE,
        rating = "9.0",
        year = "2005-2012",
        tags = listOf("دي سي", "جريمة", "إثارة")
    ),
    ApixItem(
        id = "collection:404609",
        title = "سلسلة جون ويك (John Wick)",
        subtitle = "أسطورة القاتل المأجور بابا ياجا",
        overview = "المجموعة الكاملة لجميع أجزاء فيلم الأكشن الشهير جون ويك",
        posterUrl = "https://image.tmdb.org/t/p/w500/fZPS29VPZ572BI05MuT6eaJ2j5A.jpg",
        backdropUrl = "https://image.tmdb.org/t/p/w1280/vI5n4m4f346eM47aN32b21.jpg",
        kind = ApixKind.MOVIE,
        rating = "8.5",
        year = "2014-2023",
        tags = listOf("أكشن", "جريمة", "انتقام")
    ),
    ApixItem(
        id = "collection:295",
        title = "سلسلة قراصنة الكاريبي (Pirates of the Caribbean)",
        subtitle = "مغامرات الكابتن جاك سبارو في أعالي البحار",
        overview = "جميع أجزاء قراصنة الكاريبي ورحلات البحث عن الكنوز الغامضة",
        posterUrl = "https://image.tmdb.org/t/p/w500/tL6n05PPbK8c6DoxO9Ucx6w21iN.jpg",
        backdropUrl = "https://image.tmdb.org/t/p/w1280/7FjXN3Y1Z7R9X1X2.jpg",
        kind = ApixKind.MOVIE,
        rating = "8.2",
        year = "2003-2017",
        tags = listOf("مغامرة", "فانتازيا", "كوميديا")
    ),
    ApixItem(
        id = "collection:87359",
        title = "سلسلة مهمة مستحيلة (Mission: Impossible)",
        subtitle = "عمليات إيثان هانت وأخطر المغامرات الجاسوسية",
        overview = "المجموعة الكاملة لأفلام توم كروز في مهمة مستحيلة",
        posterUrl = "https://image.tmdb.org/t/p/w500/AkGQo80a4xJjG5m61.jpg",
        backdropUrl = "https://image.tmdb.org/t/p/w1280/628Dep6AxEtDxjUI4888oxbm2.jpg",
        kind = ApixKind.MOVIE,
        rating = "8.0",
        year = "1996-2023",
        tags = listOf("أكشن", "تجسس", "إثارة")
    )
)

val GLOBAL_STUDIOS = listOf(
    ApixStudio("netflix", "Netflix", logo = "https://image.tmdb.org/t/p/w500/wwemzKWzjKYJFfCeiB57q3r4Bcm.png", accent = "#E50914", overview = "عالم نيتفلكس"),
    ApixStudio("prime", "Prime Video", logo = "https://image.tmdb.org/t/p/w500/w7HfLNm9CWwRmAMU58udl2L7We7.png", accent = "#00A8E1", overview = "أعمال برايم فيديو الحصرية"),
    ApixStudio("disney", "Disney+", logo = "https://image.tmdb.org/t/p/w500/1edZOYAfoyZyZ3rklNSiUpXX30Q.png", accent = "#113CCF", overview = "ديزني ومارفل وستار وورز"),
    ApixStudio("hbo", "HBO Max", logo = "https://image.tmdb.org/t/p/w500/tuomPhY2UtuPTqqFnKMVHvSb724.png", accent = "#9900FF", overview = "مسلسلات وأفلام HBO الأصلية"),
    ApixStudio("apple", "Apple TV+", logo = "https://image.tmdb.org/t/p/w500/bngHRFi794mnMq34gfVcm9nDxN1.png", accent = "#FFFFFF", overview = "إنتاجات آبل الأصلية"),
    ApixStudio("osn", "OSN+", logo = "https://image.tmdb.org/t/p/w500/fjK6FNOciAA7UnDE5ANaGzCSpGT.png", accent = "#E31B23", overview = "محتوى OSN الحصري"),
    ApixStudio("shahid", "Shahid", logo = "https://image.tmdb.org/t/p/w500/9WNCdYfkJYs4Yjv2i4ElcoazDly.png", accent = "#23B878", overview = "عالم شاهد VIP العربي")
)

/** Result of a full playback resolution: every server found across every installed extension. */
data class ApixPlayback(
    val links: List<ExtractorLink>,
    val subtitles: List<SubtitleData>,
)

class ApixRepository(private val context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val gateway = MovieGateway(context)
    private val favoriteStore = FavoriteStore(context, gateway)
    private fun tmdbToken(fallback: String = ""): String =
        if (gateway.config().timpdEnabled) gateway.config().timpdKeys.firstOrNull().orEmpty() else ""

    // ---------------------------------------------------------------- catalog

    /**
     * Loads the catalog. The fully-built catalog (worker data + TIMPD sections) is cached
     * on disk, so a cold start within [CACHE_TTL_MS] does **zero** network work — no worker
     * call, no TIMPD call, no extension re-download.
     */
    suspend fun loadCatalog(
        forceRefresh: Boolean = false,
        onProgress: (Float, String) -> Unit = { _, _ -> },
    ): ApixCatalog {
        onProgress(0.05f, "تهيئة")
        gateway.refreshConfig()
        if (!gateway.config().enabled) return ApixCatalog()


        val cachedAt = prefs.getLong(KEY_CACHED_AT, 0L)
        val cachedJson = prefs.getString(KEY_CATALOG, null)
        val calNow = java.util.Calendar.getInstance()
        // Refresh at local midnight (00:00), including year rollover.
        val isNewDay = DashboardRefresh.isNewDay(cachedAt, calNow.timeInMillis)

        val fresh = !forceRefresh && !isNewDay &&
            cachedJson != null &&
            System.currentTimeMillis() - cachedAt < CACHE_TTL_MS

        if (fresh) {
            val cached = runCatching { parseCatalog(cachedJson.orEmpty()) }.getOrNull()
                ?.withoutTimdpAnime()
            if (cached != null && cached.sections.any { it.items.isNotEmpty() }) {
                prefs.edit().putString(KEY_CATALOG, serializeCatalog(cached)).apply()
                onProgress(1f, "جاهز (مخزّن)")
                return cached
            }
        }

        val workerUrl = com.apix.app.BuildConfig.WORKER_URL
        var catalog = cachedJson?.let { runCatching { parseCatalog(it) }.getOrNull() }
            ?.withoutTimdpAnime() ?: ApixCatalog(workerUrl = workerUrl)
        if (!gateway.config().enabled) return ApixCatalog(workerUrl = workerUrl)
        val token = tmdbToken(catalog.tmdbToken)
        val shouldFetchSections = (!catalog.sections.any { it.items.isNotEmpty() } ||
            catalog.categorySections().isEmpty() || isNewDay || forceRefresh ||
            catalog.sections.none { it.id.startsWith("upcoming_") }) && gateway.config().timpdEnabled
        if (shouldFetchSections) {
            onProgress(0.65f, "جلب وتحديث المحتوى اليومي")
            val daySeed = calNow.get(java.util.Calendar.DAY_OF_YEAR)
            val dynamicPage = (daySeed % 3) + 1
            val fetched = runCatching { fetchTmdbSections(token, page = dynamicPage) }.getOrDefault(emptyList())
            if (fetched.isNotEmpty()) {
                val trendingMovies = runCatching {
                    val res = tmdbCall(token, "/3/trending/movie/day")?.optJSONArray("results")
                    mapTmdb(res, ApixKind.MOVIE, "trend_m").filter { it.backdropUrl.isNotBlank() }
                }.getOrDefault(emptyList())
                val trendingTv = runCatching {
                    val res = tmdbCall(token, "/3/trending/tv/day")?.optJSONArray("results")
                    mapTmdb(res, ApixKind.SERIES, "trend_tv").filter { it.backdropUrl.isNotBlank() }
                }.getOrDefault(emptyList())
                // Merge the most popular with new-and-popular releases (now playing / on the air).
                val newPopular = runCatching {
                    mapTmdb(tmdbCall(token, "/3/movie/now_playing?page=1")?.optJSONArray("results"), ApixKind.MOVIE, "trend_m")
                        .filter { it.backdropUrl.isNotBlank() && !it.isUnreleased() }
                }.getOrDefault(emptyList())
                val hotItems = (trendingMovies + trendingTv).distinctBy { it.id }
                val mixed = buildList {
                    val a = hotItems.iterator(); val b = newPopular.iterator()
                    while (a.hasNext() || b.hasNext()) { if (a.hasNext()) add(a.next()); if (b.hasNext()) add(b.next()) }
                }.distinctBy { it.id }
                val newFeatured = (mixed.take(8).map { it.id } + fetched.flatMap { it.items }.take(6).map { it.id }).distinct().take(8)
                val featuredPool = mixed.filter { it.id in newFeatured }

                val upcoming = runCatching { fetchUpcoming() }.getOrDefault(emptyList())
                val animeSections = runCatching { fetchAnimeSections() }.getOrDefault(emptyList())
                catalog = catalog.copy(
                    sections = fetched + animeSections,
                    upcoming = upcoming.ifEmpty { catalog.upcoming } + featuredPool.filter { p -> upcoming.none { it.id == p.id } && fetched.none { s -> s.items.any { it.id == p.id } } }.map { it.copy(tags = it.tags + "featured") },
                    studios = if (catalog.studios.isEmpty() || catalog.studios.all { it.id == "tmdb" }) GLOBAL_STUDIOS else catalog.studios,
                    featuredIds = if (newFeatured.isNotEmpty()) newFeatured else catalog.featuredIds,
                    tmdbToken = token,
                    hasTmdb = true,
                )
            }
        }

        // Remove anime records left by older TIMPD caches before persisting or displaying them.
        catalog = catalog.withoutTimdpAnime()

        // Never leak demo/example.com playback URLs to the player — force plugin resolution.
        catalog = catalog.copy(sections = catalog.sections.map { sec ->
            sec.copy(items = sec.items.map { it.stripFakePlayback() })
        })

        onProgress(0.90f, "حفظ الكتالوج")
        prefs.edit()
            .putString(KEY_CATALOG, serializeCatalog(catalog))
            .putLong(KEY_CACHED_AT, System.currentTimeMillis())
            .apply()
        onProgress(1.0f, "جاهز")
        return catalog
    }

    /** Movies and series releasing after today and before the end of the current year. */
    private fun fetchUpcoming(): List<ApixItem> {
        val today = ReleaseDates.today()
        val end = "${today.take(4)}-12-31"
        if (today >= end) return emptyList()
        val movies = mapTmdb(tmdbCall("", "/3/discover/movie?primary_release_date.gte=$today&primary_release_date.lte=$end&sort_by=popularity.desc&without_genres=$BLOCKED_GENRES&without_keywords=$BLOCKED_KEYWORDS&page=1")?.optJSONArray("results"), ApixKind.MOVIE, "soon_movie")
        val series = mapTmdb(tmdbCall("", "/3/discover/tv?first_air_date.gte=$today&first_air_date.lte=$end&sort_by=popularity.desc&without_genres=$BLOCKED_GENRES&without_keywords=$BLOCKED_KEYWORDS&page=1")?.optJSONArray("results"), ApixKind.SERIES, "soon_tv")
        val merged = buildList {
            val a = movies.iterator(); val b = series.iterator()
            while (a.hasNext() || b.hasNext()) { if (a.hasNext()) add(a.next()); if (b.hasNext()) add(b.next()) }
        }
        return merged.filter { it.isUnreleased(today) && it.posterUrl.isNotBlank() }.map { it.copy(tags = it.tags + "upcoming") }.take(20)
    }

    /** Fetches the next TIMPD page for one kind (the "المزيد" button). */
    suspend fun loadMore(sectionId: String, page: Int, catalog: ApixCatalog, sort: ApixSort = ApixSort.POPULAR): List<ApixItem> {
        if (sectionId == "anime_popular" || sectionId == "anime_top_rated" || sectionId == "anime_movies" || sectionId.startsWith("anime_")) {
            return when (sectionId) {
                "anime_top_rated" -> com.apix.app.ui.Home.Movies.data.anime.AniListService.getTopRatedAnimeSeries(page = page)
                "anime_movies" -> com.apix.app.ui.Home.Movies.data.anime.AniListService.getPopularAnimeMovies(page = page)
                else -> com.apix.app.ui.Home.Movies.data.anime.AniListService.getPopularAnimeSeries(page = page)
            }
        }
        val token = tmdbToken(catalog.tmdbToken)
        if (!gateway.config().timpdEnabled) return emptyList()
        val category = ApixSectionCategory.fromKey(sectionId) ?: return emptyList()
        return fetchTmdbSection(token, category, page, sort)
    }

    /** Persists a catalog snapshot (used after "load more" / episode enrichment). */
    
    suspend fun fetchItemDetails(itemId: String, token: String = ""): ApixItem? {
        if (itemId.startsWith("anilist_")) {
            val aniId = itemId.removePrefix("anilist_").toIntOrNull() ?: return null
            return com.apix.app.ui.Home.Movies.data.anime.AniListService.getAnimeDetails(aniId)
        }
        val t = tmdbToken(token)
        if (!gateway.config().timpdEnabled) return null
        val tmdbId = itemId.substringAfterLast(':').substringAfterLast('_').toIntOrNull()?.takeIf { it > 0 } ?: return null
        val isTv = itemId.contains("series", ignoreCase = true) || itemId.contains("anime", ignoreCase = true) || itemId.contains("tv", ignoreCase = true)
        val path = if (isTv) "/3/tv/$tmdbId" else "/3/movie/$tmdbId"
        val json = tmdbCall(t, path) ?: return null
        val kind = if (isTv) ApixKind.SERIES else ApixKind.MOVIE
        return mapTmdb(org.json.JSONArray().put(json), kind, "tmdb").firstOrNull()?.copy(id = itemId)
    }

    suspend fun fetchCollectionParts(collectionId: String, token: String = ""): List<ApixItem> {
        val cleanId = collectionId.removePrefix("collection:")
        val t = tmdbToken(token)
        if (!gateway.config().timpdEnabled) return emptyList()
        val path = "/3/collection/$cleanId"
        val json = tmdbCall(t, path) ?: return emptyList()
        val parts = json.optJSONArray("parts") ?: return emptyList()
        val list = mutableListOf<ApixItem>()
        for (i in 0 until parts.length()) {
            val p = parts.optJSONObject(i) ?: continue
            val id = p.optInt("id", 0)
            if (id <= 0) continue
            val title = p.optString("title").ifBlank { p.optString("original_title") }
            val posterPath = p.optString("poster_path").takeIf { it.isNotBlank() }
            val backdropPath = p.optString("backdrop_path").takeIf { it.isNotBlank() }
            val releaseDate = p.optString("release_date")
            val year = releaseDate.take(4).ifBlank { "" }
            val vote = p.optDouble("vote_average", 0.0)
            val overview = p.optString("overview")
            list.add(
                ApixItem(
                    id = "tmdb:movie:$id", tmdbId = id,
                    title = title,
                    subtitle = year,
                    overview = overview,
                    posterUrl = posterPath?.let { "https://image.tmdb.org/t/p/w500$it" }.orEmpty(),
                    backdropUrl = backdropPath?.let { "https://image.tmdb.org/t/p/w1280$it" }.orEmpty(),
                    kind = ApixKind.MOVIE,
                    rating = ((vote * 10).toInt() / 10.0).toString(),
                    year = year
                )
            )
        }
        list.sortBy { it.year }
        return list
    }

    suspend fun fetchStudioItems(studioId: String, kind: ApixKind, token: String = "", page: Int = 1, sort: ApixSort = ApixSort.POPULAR): List<ApixItem> {
        val t = tmdbToken(token)
        if (!gateway.config().timpdEnabled) return emptyList()
        val path = when (studioId.lowercase()) {
            "netflix" -> if (kind == ApixKind.MOVIE) "/3/discover/movie?with_companies=178464&sort_by=popularity.desc" else "/3/discover/tv?with_networks=213&sort_by=popularity.desc&vote_count.gte=10"
            "prime" -> if (kind == ApixKind.MOVIE) "/3/discover/movie?with_companies=20580&sort_by=popularity.desc&vote_count.gte=10" else "/3/discover/tv?with_networks=1024&sort_by=popularity.desc&vote_count.gte=10"
            "disney" -> if (kind == ApixKind.MOVIE) "/3/discover/movie?with_companies=2&sort_by=popularity.desc&vote_count.gte=10" else "/3/discover/tv?with_networks=2739&sort_by=popularity.desc&vote_count.gte=10"
            "hbo" -> if (kind == ApixKind.MOVIE) "/3/discover/movie?with_companies=3268&sort_by=popularity.desc&vote_count.gte=10" else "/3/discover/tv?with_networks=49&sort_by=popularity.desc&vote_count.gte=10"
            "apple" -> if (kind == ApixKind.MOVIE) "/3/discover/movie?with_companies=194232&sort_by=popularity.desc&vote_count.gte=10" else "/3/discover/tv?with_networks=2552&sort_by=popularity.desc&vote_count.gte=10"
            "osn" -> if (kind == ApixKind.MOVIE) "/3/discover/movie?with_companies=210541&sort_by=popularity.desc" else "/3/discover/tv?with_networks=2868&sort_by=popularity.desc"
            "shahid" -> if (kind == ApixKind.MOVIE) "/3/discover/movie?with_companies=150718&sort_by=popularity.desc" else "/3/discover/tv?with_networks=150718&sort_by=popularity.desc"
            else -> if (kind == ApixKind.MOVIE) "/3/discover/movie?sort_by=popularity.desc&vote_count.gte=20" else "/3/discover/tv?sort_by=popularity.desc&vote_count.gte=20"
        }
        // tmdbCall applies one canonical language parameter to every request.
        val json = tmdbCall(t, BrowseRules.orderedPath(path, sort, page)) ?: error("تعذر تحميل محتوى الشركة")
        val results = json.optJSONArray("results") ?: return emptyList()
        return mapTmdb(results, kind, "studio_${studioId.lowercase()}_${kind.name.lowercase()}").map { it.copy(studioId = studioId) }
    }

    fun persist(catalog: ApixCatalog) {
        runCatching {
            prefs.edit()
                .putString(KEY_CATALOG, serializeCatalog(catalog))
                .putLong(KEY_CACHED_AT, System.currentTimeMillis())
                .apply()
        }
    }

    private fun ApixCatalog.withoutTimdpAnime(): ApixCatalog {
        val blockedIds = allItems().filter { it.isTimdpAnime() }.map { it.id }.toSet()
        if (blockedIds.isEmpty()) return this
        return copy(
            sections = sections.map { section ->
                section.copy(items = section.items.filterNot { it.id in blockedIds })
            }.filter { it.items.isNotEmpty() },
            upcoming = upcoming.filterNot { it.id in blockedIds },
            featuredIds = featuredIds.filterNot { it in blockedIds },
        )
    }

    private fun ApixItem.stripFakePlayback(): ApixItem {
        val bad = playbackUrl.contains("example.com", ignoreCase = true)
        val cleanedSeasons = seasons.map { s ->
            s.copy(episodes = s.episodes.map { e ->
                if (e.playbackUrl.contains("example.com", true)) e.copy(playbackUrl = "") else e
            })
        }
        return copy(playbackUrl = if (bad) "" else playbackUrl, seasons = cleanedSeasons)
    }

    // ------------------------------------------------------------------ TMDB

    private fun tmdbCall(
        token: String,
        path: String,
        language: String = TMDB_LANG,
    ): JSONObject? {
        if (!gateway.config().timpdEnabled) return null
        return runCatching { gateway.post(JSONObject().put("action", "metadata").put("path", path).put("language", language)).getJSONObject("metadata") }.getOrNull()
    }

    private fun isTimdpAnime(o: JSONObject): Boolean {
        val genreIds = o.optJSONArray("genre_ids")?.let { arr ->
            (0 until arr.length()).map { arr.optInt(it) }
        }.orEmpty()
        val originCountries = o.optJSONArray("origin_country")?.let { arr ->
            (0 until arr.length()).map { arr.optString(it) }
        }.orEmpty()
        return TimdpContentRules.isAnime(
            originalLanguage = o.optString("original_language"),
            genreIds = genreIds,
            originCountries = originCountries,
        )
    }

    private fun mapTmdb(arr: JSONArray?, kind: ApixKind, prefix: String): List<ApixItem> {
        arr ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val title = o.optString("title").ifBlank { o.optString("name") }
            if (title.isBlank()) return@mapNotNull null
            if (isBlockedContent(o) || isTimdpAnime(o)) return@mapNotNull null
            val date = o.optString("release_date").ifBlank { o.optString("first_air_date") }
            val poster = o.optString("poster_path").takeIf { it.isNotBlank() && it != "null" }
                ?.let { "https://image.tmdb.org/t/p/w500$it" }.orEmpty()
            val backdrop = o.optString("backdrop_path").takeIf { it.isNotBlank() && it != "null" }
                ?.let { "https://image.tmdb.org/t/p/w780$it" }.orEmpty()
            val parsedImdb = o.optString("imdb_id").ifBlank { o.optJSONObject("external_ids")?.optString("imdb_id").orEmpty() }
            ApixItem(
                imdbId = parsedImdb,
                id = "${prefix}_${o.optInt("id")}",
                tmdbId = o.optInt("id"),
                title = title,
                subtitle = when (kind) {
                    ApixKind.MOVIE -> "فيلم"
                    ApixKind.SERIES -> "مسلسل"
                    ApixKind.ANIME -> "أنميشن أجنبي"
                },
                overview = o.optString("overview"),
                posterUrl = poster,
                backdropUrl = backdrop,
                year = if (date.length >= 4) date.substring(0, 4) else "",
                rating = if (o.has("vote_average"))
                    String.format(Locale.US, "%.1f", o.optDouble("vote_average")) else "",
                kind = kind,
                studioId = "tmdb",
                tags = buildList {
                    add("TIMPD")
                    if (o.optJSONArray("genre_ids")?.let { arr -> (0 until arr.length()).any { arr.optInt(it) == 16 } } == true) add("animation")
                },
                originalLanguage = o.optString("original_language"),
                releaseDate = date,
            )
        }
    }

    private fun fetchTmdbSection(token: String, category: ApixSectionCategory, page: Int, sort: ApixSort = ApixSort.POPULAR): List<ApixItem> {
        val path = when (category) {
            ApixSectionCategory.MOVIES_ARABIC -> "/3/discover/movie?with_original_language=ar&sort_by=popularity.desc&vote_count.gte=20&without_genres=$BLOCKED_GENRES"
            ApixSectionCategory.MOVIES_FOREIGN -> "/3/discover/movie?without_original_language=ar,ko,ja,zh&sort_by=popularity.desc&vote_count.gte=20&without_genres=$BLOCKED_GENRES,16"
            ApixSectionCategory.MOVIES_ANIMATION -> "/3/discover/movie?with_genres=16&without_original_language=ja,ko,zh&sort_by=popularity.desc&vote_count.gte=20&without_genres=$BLOCKED_GENRES"
            ApixSectionCategory.MOVIES_KOREAN -> "/3/discover/movie?with_original_language=ko&sort_by=popularity.desc&vote_count.gte=20&without_genres=$BLOCKED_GENRES,16"
            ApixSectionCategory.SERIES_ARABIC -> "/3/discover/tv?with_original_language=ar&sort_by=popularity.desc&vote_count.gte=20&without_genres=$BLOCKED_GENRES"
            ApixSectionCategory.SERIES_FOREIGN -> "/3/discover/tv?without_original_language=ar,ko&without_genres=$BLOCKED_GENRES,16&sort_by=popularity.desc&vote_count.gte=20"
            ApixSectionCategory.SERIES_KOREAN -> "/3/discover/tv?with_original_language=ko&without_genres=$BLOCKED_GENRES,16&sort_by=popularity.desc&vote_count.gte=20"
            ApixSectionCategory.ANIME_FOREIGN -> "/3/discover/tv?with_genres=16&without_original_language=ja,ko,zh&sort_by=popularity.desc&vote_count.gte=10&without_genres=$BLOCKED_GENRES"
            ApixSectionCategory.ANIME_JAPANESE,
            ApixSectionCategory.ANIME_KOREAN -> return emptyList()
            // AniList-only categories must never be sent through the TIMPD/TMDB fetcher.
            ApixSectionCategory.ANIME_POPULAR,
            ApixSectionCategory.ANIME_TOP_RATED,
            ApixSectionCategory.ANIME_MOVIES -> return emptyList()
            ApixSectionCategory.MOVIE_COLLECTIONS -> return FAMOUS_COLLECTIONS
            ApixSectionCategory.UPCOMING_MOVIES -> "/3/discover/movie?primary_release_date.gte=${upcomingStart()}&primary_release_date.lte=${upcomingEnd()}&without_genres=$BLOCKED_GENRES"
            ApixSectionCategory.UPCOMING_SERIES -> "/3/discover/tv?first_air_date.gte=${upcomingStart()}&first_air_date.lte=${upcomingEnd()}&without_genres=$BLOCKED_GENRES,16"
            ApixSectionCategory.UPCOMING_ANIME -> return emptyList()
        } + "&without_keywords=$BLOCKED_KEYWORDS&page=$page"
        val kind = when (category) {
            ApixSectionCategory.MOVIES_FOREIGN, ApixSectionCategory.MOVIES_ANIMATION, ApixSectionCategory.MOVIES_KOREAN, ApixSectionCategory.MOVIES_ARABIC, ApixSectionCategory.MOVIE_COLLECTIONS -> ApixKind.MOVIE
            ApixSectionCategory.SERIES_ARABIC, ApixSectionCategory.SERIES_FOREIGN, ApixSectionCategory.SERIES_KOREAN -> ApixKind.SERIES
            ApixSectionCategory.ANIME_FOREIGN, ApixSectionCategory.ANIME_JAPANESE, ApixSectionCategory.ANIME_KOREAN,
            ApixSectionCategory.ANIME_POPULAR, ApixSectionCategory.ANIME_TOP_RATED, ApixSectionCategory.ANIME_MOVIES -> ApixKind.ANIME
            ApixSectionCategory.UPCOMING_MOVIES -> ApixKind.MOVIE
            ApixSectionCategory.UPCOMING_SERIES -> ApixKind.SERIES
            ApixSectionCategory.UPCOMING_ANIME -> ApixKind.ANIME
        }
        val json = tmdbCall(token, BrowseRules.orderedPath(path, sort, page)) ?: error("تعذر تحميل المحتوى")
        val items = mapTmdb(json.optJSONArray("results"), kind, category.key)
        return if (category.key.startsWith("upcoming_")) {
            val today = ReleaseDates.today()
            items.filter { it.isUnreleased(today) && it.posterUrl.isNotBlank() }.map { it.copy(tags = it.tags + "upcoming") }
        } else items
    }

    private fun fetchTmdbKind(token: String, kind: ApixKind, page: Int): List<ApixItem> {
        val categories = when (kind) {
            ApixKind.MOVIE -> listOf(ApixSectionCategory.MOVIES_FOREIGN, ApixSectionCategory.MOVIES_ANIMATION, ApixSectionCategory.MOVIES_KOREAN, ApixSectionCategory.MOVIES_ARABIC)
            ApixKind.SERIES -> listOf(ApixSectionCategory.SERIES_ARABIC, ApixSectionCategory.SERIES_FOREIGN, ApixSectionCategory.SERIES_KOREAN)
            ApixKind.ANIME -> listOf(ApixSectionCategory.ANIME_FOREIGN)
        }
        return categories.flatMap { fetchTmdbSection(token, it, page) }
    }

    private fun upcomingStart(): String = ReleaseDates.today()
    private fun upcomingEnd(): String = "${ReleaseDates.today().take(4)}-12-31"

    private suspend fun fetchAnimeSections(): List<ApixSection> = buildList {
        val popular = runCatching { com.apix.app.ui.Home.Movies.data.anime.AniListService.getPopularAnimeSeries(1) }.getOrDefault(emptyList())
        if (popular.isNotEmpty()) {
            add(ApixSection("anime_popular", "أنمي متصدر (AniList)", ApixKind.ANIME, popular))
        }
        val topRated = runCatching { com.apix.app.ui.Home.Movies.data.anime.AniListService.getTopRatedAnimeSeries(1) }.getOrDefault(emptyList())
        if (topRated.isNotEmpty()) {
            add(ApixSection("anime_top_rated", "أعلى تقييماً (AniList)", ApixKind.ANIME, topRated))
        }
        val movies = runCatching { com.apix.app.ui.Home.Movies.data.anime.AniListService.getPopularAnimeMovies(1) }.getOrDefault(emptyList())
        if (movies.isNotEmpty()) {
            add(ApixSection("anime_movies", "أفلام الأنمي (AniList)", ApixKind.ANIME, movies))
        }
    }

    private fun fetchTmdbSections(token: String, page: Int): List<ApixSection> = buildList {
        val categories = listOf(
            ApixSectionCategory.MOVIES_FOREIGN, ApixSectionCategory.MOVIES_ANIMATION, ApixSectionCategory.MOVIES_KOREAN, ApixSectionCategory.MOVIES_ARABIC,
            ApixSectionCategory.SERIES_ARABIC, ApixSectionCategory.SERIES_FOREIGN, ApixSectionCategory.SERIES_KOREAN,
            ApixSectionCategory.ANIME_FOREIGN,
        )
        categories.forEach { category ->
            val items = fetchTmdbSection(token, category, page)
            if (items.isNotEmpty()) add(ApixSection(category.key, category.title, when (category) {
                ApixSectionCategory.MOVIES_FOREIGN, ApixSectionCategory.MOVIES_ANIMATION, ApixSectionCategory.MOVIES_KOREAN, ApixSectionCategory.MOVIES_ARABIC -> ApixKind.MOVIE
                ApixSectionCategory.SERIES_ARABIC, ApixSectionCategory.SERIES_FOREIGN, ApixSectionCategory.SERIES_KOREAN -> ApixKind.SERIES
                else -> ApixKind.ANIME
            }, items))
        }
        // "سينزل قريباً" rail at the end of the Movies / Series / Anime screens (always page 1).
        listOf(
            ApixSectionCategory.UPCOMING_MOVIES to ApixKind.MOVIE,
            ApixSectionCategory.UPCOMING_SERIES to ApixKind.SERIES,
            ApixSectionCategory.UPCOMING_ANIME to ApixKind.ANIME,
        ).forEach { (category, kind) ->
            val items = runCatching { fetchTmdbSection(token, category, 1) }.getOrDefault(emptyList())
            if (items.isNotEmpty()) add(ApixSection(category.key, category.title, kind, items))
        }
        val collections = fetchTmdbSection(token, ApixSectionCategory.MOVIE_COLLECTIONS, page)
        if (collections.isNotEmpty()) add(ApixSection(ApixSectionCategory.MOVIE_COLLECTIONS.key, ApixSectionCategory.MOVIE_COLLECTIONS.title, ApixKind.MOVIE, collections))
    }

    /**
     * Full TIMPD search (multi endpoint) used by the dedicated search screen.
     * Returns items of all kinds, the screen groups them by [ApixKind].
     */
    suspend fun searchContent(query: String, page: Int, catalog: ApixCatalog): List<ApixItem> {
        if (query.isBlank()) return emptyList()
        val token = tmdbToken(catalog.tmdbToken)
        val timpdItems = if (gateway.config().timpdEnabled) {
            val encoded = java.net.URLEncoder.encode(query.trim(), "UTF-8")
            val base = "/3/search/multi?query=$encoded&page=$page"

            // TIMPD matches alternative titles, but only returns them in the requested language.
            // We ask twice (English + Arabic) so an English query still surfaces an Arabic-named
            // work — and every item keeps BOTH titles for the extension search.
            val english = collectSearchItems(tmdbCall(token, base, TMDB_LANG))
            val arabic = collectSearchItems(tmdbCall(token, base, "ar-SA"))

            val arabicByTmdb = arabic.associateBy { it.tmdbId }
            val englishByTmdb = english.associateBy { it.tmdbId }

            val merged = LinkedHashMap<String, ApixItem>()
            english.forEach { item ->
                val other = arabicByTmdb[item.tmdbId]?.title.orEmpty()
                merged[item.id] = item.copy(
                    altTitles = listOfNotNull(other.takeIf { it.isNotBlank() && !it.equals(item.title, true) })
                )
            }
            arabic.forEach { item ->
                val existing = merged[item.id]
                if (existing == null) {
                    val other = englishByTmdb[item.tmdbId]?.title.orEmpty()
                    merged[item.id] = item.copy(
                        altTitles = listOfNotNull(other.takeIf { it.isNotBlank() && !it.equals(item.title, true) })
                    )
                } else if (!item.title.equals(existing.title, true) &&
                    item.title !in existing.altTitles
                ) {
                    merged[item.id] = existing.copy(altTitles = existing.altTitles + item.title)
                }
            }
            merged.values.toList()
        } else emptyList()

        val aniListResults = runCatching {
            com.apix.app.ui.Home.Movies.data.anime.AniListService.searchAnime(query, page)
        }.getOrDefault(emptyList())

        return (timpdItems + aniListResults)
    }

    /** Splits a /search/multi payload into movie / series / anime items. */
    private fun collectSearchItems(root: JSONObject?): List<ApixItem> {
        val arr = root?.optJSONArray("results") ?: return emptyList()
        val movies = JSONArray()
        val series = JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (isTimdpAnime(o)) continue
            when (o.optString("media_type")) {
                "movie" -> movies.put(o)
                "tv" -> series.put(o)
            }
        }
        return mapTmdb(movies, ApixKind.MOVIE, "movie") +
            mapTmdb(series, ApixKind.SERIES, "series")
    }

    /** Loads seasons + episodes for a TIMPD series/anime item. */
    suspend fun fetchSeasons(item: ApixItem, catalog: ApixCatalog): List<ApixSeason> {
        if (item.kind == ApixKind.MOVIE || item.isAnimeMovie()) return emptyList()
        if (item.isAniList() || (item.kind == ApixKind.ANIME && item.aniListId > 0)) {
            if (item.seasons.isNotEmpty()) return item.seasons
            val detail = com.apix.app.ui.Home.Movies.data.anime.AniListService.getAnimeDetails(item.aniListId)
            return detail?.seasons ?: item.seasons
        }
        val token = tmdbToken(catalog.tmdbToken)
        val id = item.tmdbId.takeIf { it > 0 }
            ?: item.id.substringAfterLast(':').substringAfterLast('_').toIntOrNull()
            ?: return emptyList()
        if (!gateway.config().timpdEnabled) return emptyList()

        val detail = tmdbCall(token, "/3/tv/$id") ?: return emptyList()
        val seasonsArr = detail.optJSONArray("seasons") ?: return emptyList()
        val numbers = (0 until seasonsArr.length())
            .mapNotNull { seasonsArr.optJSONObject(it)?.optInt("season_number", -1) }
            .filter { it >= 1 } // season 0 = TMDB "Specials"; only real seasons are shown
            .sorted()

        return numbers.mapNotNull { n ->
            val s = tmdbCall(token, "/3/tv/$id/season/$n") ?: return@mapNotNull null
            val eps = s.optJSONArray("episodes").orEmpty().objList { e ->
                val airDate = e.optString("air_date")
                val isLocked = if (airDate.isNotBlank()) {
                    runCatching {
                        val sdf = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
                        val parsed = sdf.parse(airDate)
                        parsed != null && parsed.after(java.util.Date())
                    }.getOrDefault(false)
                } else false
                ApixEpisode(
                    id = "${item.id}_s${n}e${e.optInt("episode_number")}",
                    number = e.optInt("episode_number", 1),
                    season = n,
                    title = e.optString("name").ifBlank { "الحلقة ${e.optInt("episode_number")}" },
                    duration = e.optInt("runtime", 0).takeIf { it > 0 }?.let { "$it دقيقة" }.orEmpty(),
                    overview = e.optString("overview"),
                    stillUrl = e.optString("still_path").takeIf { it.isNotBlank() && it != "null" }
                        ?.let { "https://image.tmdb.org/t/p/w300$it" }.orEmpty(),
                    airDate = airDate,
                    isLocked = isLocked,
                )
            }
            if (eps.isEmpty()) null
            else ApixSeason(number = n, title = s.optString("name").ifBlank { "الموسم $n" }, episodes = eps)
        }
    }

    // ------------------------------------------------------------- playback
    suspend fun resolvePlaybackStreaming(
        item: ApixItem, season: Int? = null, episode: Int? = null,
        onLink: (ExtractorLink) -> Unit, onSub: (SubtitleData) -> Unit,
        onProgress: (String) -> Unit = {},
        cinemaOsActivity: Activity? = null,
    ) = kotlinx.coroutines.coroutineScope {
        if (item.isAniList() || (item.kind == ApixKind.ANIME && item.aniListId > 0)) {
            onProgress("جلب مصادر الأنمي (AniList)...")
            val targetEp = episode ?: 1
            val targetSeason = item.seasons.firstOrNull { it.number == season }
            val targetEpisode = targetSeason?.episodes?.firstOrNull { it.number == targetEp }
            val targetAniListId = targetEpisode?.aniListId
                ?: targetSeason?.aniListId
                ?: item.aniListId

            val cfg = gateway.config()
            com.apix.app.ui.Home.Movies.data.anime.AnimePlaybackManager.resolveAnimeStreams(
                context = context,
                aniListId = targetAniListId,
                episode = targetEp,
                config = cfg,
                onStreamAvailable = onLink,
                onSubtitleAvailable = onSub
            )
            return@coroutineScope
        }
        val tmdb = item.tmdbId.takeIf { it > 0 } ?: item.id.substringAfterLast(':').substringAfterLast('_').toIntOrNull() ?: 0
        val seenSubtitles = Collections.synchronizedSet(mutableSetOf<String>())

        // 1. Resolve internal & worker subtitles first before launching video playback
        onProgress("جلب الترجمات...")
        val preloadedSubs = runCatching {
            withTimeoutOrNull(4000L) {
                resolveSubtitles(item.copy(tmdbId = tmdb), season, episode)
            }.orEmpty()
        }.getOrDefault(emptyList())

        preloadedSubs.forEach { sub ->
            if (seenSubtitles.add("${sub.languageCode}|${sub.url}")) {
                onSub(sub)
            }
        }

        // 2. Resolve video links
        onProgress("جلب مصادر الفيديو...")
        val seen = Collections.synchronizedSet(mutableSetOf<String>())
        val emit: (ExtractorLink) -> Unit = {
            val identity = listOf(it.sourceId.orEmpty(), it.source, it.url,
                it.headers.toSortedMap().toString(), it.playerType,
                (it as? DrmExtractorLink)?.let { drm -> listOf(drm.scheme, drm.kid, drm.key, drm.licenseUrl).toString() }.orEmpty()
            ).joinToString("|")
            if (seen.add(identity)) {
                onLink(it)
            }
        }
        val config = gateway.refreshConfigIfStale()
        if (com.apix.app.iptv.IptvAccount.isActive(context)) {
            launch {
                try {
                    com.apix.app.iptv.IptvVodMatcher.resolve(context, listOf(item.title) + item.altTitles,
                        item.year, item.kind == ApixKind.MOVIE, season, episode, emit)
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { Log.w(TAG, "IptvVodMatcher error", e) }
            }
        }
        val direct = item.seasons.flatMap { it.episodes }.firstOrNull {
            it.season == season && it.number == episode
        }?.playbackUrl?.ifBlank { null } ?: item.playbackUrl
        if (direct.isNotBlank()) emit(ExtractorLink("TIMPD", "TIMPD", direct))

        val vidySucceeded = java.util.concurrent.atomic.AtomicBoolean(false)
        val vixsrcSucceeded = java.util.concurrent.atomic.AtomicBoolean(false)

        if (config.enabled && (tmdb > 0 || item.aniListId > 0)) launch {
            try {
                VidyStreamExtractor.resolve(context, item.copy(tmdbId = tmdb), season, episode, {
                    vidySucceeded.set(true)
                    emit(it)
                }, onProgress)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { Log.w(TAG, "Vidy resolution failed", e) }
        }
        if (config.vixsrcEnabled && tmdb > 0) launch {
            try {
                VixSrcResolver.resolve(context, tmdb, item.kind == ApixKind.MOVIE,
                    season, episode, { link ->
                        vixsrcSucceeded.set(true)
                        emit(newExtractorLink("سيرفر الأساسي 2", "Auto", link.url, link.type) {
                            quality = 0; referer = link.referer; headers = link.headers
                        })
                    }, { sub ->
                        val lang = sub.languageCode?.lowercase(java.util.Locale.ROOT) ?: ""
                        if (lang in setOf("ar", "en")) {
                            val s = sub.copy(source = "internal")
                            if (seenSubtitles.add("${s.languageCode}|${s.url}")) {
                                onSub(s)
                            }
                        }
                    })
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { Log.w(TAG, "VixSrc resolution failed", e) }
        }
        val isMovie = item.kind == ApixKind.MOVIE && season == null && episode == null
        val isEpisode = season != null && episode != null
        if ((isMovie || isEpisode) && tmdb > 0) launch {
            try {
                CinemaOsWebViewExtractor.resolve(
                    context = cinemaOsActivity ?: context,
                    item = item.copy(tmdbId = tmdb),
                    season = season,
                    episode = episode,
                    onLink = emit,
                    onProgress = onProgress,
                    onSubtitle = { sub ->
                        val code = when (sub.language) {
                            "العربية" -> "ar"
                            "English" -> "en"
                            else -> if (sub.language.lowercase(java.util.Locale.ROOT).startsWith("ar")) "ar" else "en"
                        }
                        val s = SubtitleData(
                            originalName = sub.name,
                            languageCode = code,
                            url = sub.url,
                            headers = sub.headers,
                            source = "internal",
                            origin = SubtitleOrigin.URL,
                        )
                        if (seenSubtitles.add("${s.languageCode}|${s.url}")) {
                            onSub(s)
                        }
                    }
                )
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { Log.w(TAG, "CinemaOS resolution failed", e) }
        }


        // Retry in background if one primary server didn't succeed in initial pass
        launch(Dispatchers.IO) {
            delay(3500L)
            if (!vidySucceeded.get() && config.enabled && (tmdb > 0 || item.aniListId > 0)) {
                try {
                    Log.i(TAG, "Retrying Vidy in background...")
                    VidyStreamExtractor.resolve(context, item.copy(tmdbId = tmdb), season, episode, emit, onProgress)
                } catch (_: Exception) {}
            }
            if (!vixsrcSucceeded.get() && config.vixsrcEnabled && tmdb > 0) {
                try {
                    Log.i(TAG, "Retrying VixSrc in background...")
                    VixSrcResolver.resolve(context, tmdb, item.kind == ApixKind.MOVIE,
                        season, episode, { link ->
                            emit(newExtractorLink("سيرفر الأساسي 2", "Auto", link.url, link.type) {
                                quality = 0; referer = link.referer; headers = link.headers
                            })
                        }, { sub ->
                            val lang = sub.languageCode?.lowercase(java.util.Locale.ROOT) ?: ""
                            if (lang in setOf("ar", "en")) {
                                val s = sub.copy(source = "internal")
                                if (seenSubtitles.add("${s.languageCode}|${s.url}")) {
                                    onSub(s)
                                }
                            }
                        })
                } catch (_: Exception) {}
            }
        }

                // Movie Engine 3 is a separate, ordered Worker failover path. It never calls the
        // subtitle Worker or the older provider Worker list, and it does not replace the two
        // existing playback engines above. It emits each Worker source as an ExtractorLink;
        // ApixUnifiedPlayback then adds it to the existing server selector.
        val rawEngine3 = (config.movieEngine3 as com.apix.app.ui.Home.Movies.engine.MovieEngine3Config?)
            ?: com.apix.app.ui.Home.Movies.engine.MovieEngine3Config()
        val movieEngine3 = rawEngine3.copy(workers = (rawEngine3.workers as List<String>?).orEmpty())
        if (movieEngine3.enabled && movieEngine3.workers.isNotEmpty()) launch {
            try {
                val summary = com.apix.app.ui.Home.Movies.engine.MovieEngine3Client().resolve(
                    settings = movieEngine3,
                    item = item.copy(tmdbId = tmdb),
                    season = season,
                    episode = episode,
                    onLink = emit,
                    onSub = { /* Video providers do not supply subtitles; independent engine only. */ },
                    onProgress = { stage -> onProgress("محرك 3: $stage") },
                )
                Log.i(TAG, "Movie Engine 3 finished: workers=${summary.attemptedWorkers.size}, sources=${summary.successfulSources}, links=${summary.emittedLinks}, result=${summary.stoppedBy}")
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { Log.w(TAG, "Movie Engine 3 failed: ${e.javaClass.simpleName}") }
        }

        UniversalExtractor(context).resolve(config.providers, item, season, episode, emit, onProgress)
    }

    suspend fun resolveSubtitles(item: ApixItem, season: Int? = null, episode: Int? = null): List<SubtitleData> {
        val tmdb = item.tmdbId.takeIf { it > 0 }
            ?: (item.id.substringAfterLast(':').substringAfterLast('_').toIntOrNull() ?: 0)
        var imdb = item.imdbId.takeIf { SubtitleLookupRules.isImdb(it) }.orEmpty()
        if (imdb.isBlank() && tmdb > 0) {
            val extPath = if (item.kind == ApixKind.MOVIE) "/3/movie/$tmdb/external_ids" else "/3/tv/$tmdb/external_ids"
            val extJson = tmdbCall("", extPath)
            val fetched = extJson?.optString("imdb_id").orEmpty()
            if (SubtitleLookupRules.isImdb(fetched)) {
                imdb = fetched
            }
        }
        val contentId = imdb.ifBlank { tmdb.takeIf { it > 0 }?.toString().orEmpty() }
        if (contentId.isBlank()) return emptyList()
        // Gson may leave nested objects null for partial/old panel JSON; normalize safely.
        val rawSubs = (gateway.refreshConfigIfStale().subtitleEngines as com.apix.app.ui.Home.Movies.engine.SubtitleEnginesConfig?)
            ?: com.apix.app.ui.Home.Movies.engine.SubtitleEnginesConfig()
        val rawWorker = (rawSubs.worker as com.apix.app.ui.Home.Movies.engine.SubtitleWorkerConfig?)
            ?: com.apix.app.ui.Home.Movies.engine.SubtitleWorkerConfig()
        val subtitleSettings = com.apix.app.ui.Home.Movies.engine.SubtitleEnginesConfig(
            internalEngine = (rawSubs.internalEngine as com.apix.app.ui.Home.Movies.engine.SubtitleInternalConfig?)
                ?: com.apix.app.ui.Home.Movies.engine.SubtitleInternalConfig(),
            worker = com.apix.app.ui.Home.Movies.engine.SubtitleWorkerConfig(
                enabled = rawWorker.enabled,
                urls = (rawWorker.urls as List<String>?).orEmpty(),
            ),
            requiredLanguages = (rawSubs.requiredLanguages as List<String>?).orEmpty().ifEmpty { listOf("ar", "en") },
            maxPerLanguage = rawSubs.maxPerLanguage.takeIf { it > 0 } ?: 20,
        )
        Log.i(TAG, "Resolving subtitles: imdb=$imdb, season=$season, episode=$episode, internal=${subtitleSettings.internalEngine.enabled}, worker=${subtitleSettings.worker.enabled}, workers=${subtitleSettings.worker.urls.size}")
        return runCatching {
            SubtitleProviderEngine.resolve(
                settings = subtitleSettings,
                imdbId = contentId,
                isMovie = item.kind == ApixKind.MOVIE,
                season = if (item.kind == ApixKind.MOVIE) null else (season ?: 1),
                episode = if (item.kind == ApixKind.MOVIE) null else (episode ?: 1),
            )
        }.getOrElse { Log.w(TAG, "subtitle engine failed: ${it.message}"); emptyList() }
    }

    suspend fun resolvePlayback(item: ApixItem, season: Int? = null, episode: Int? = null,
        onProgress: (String) -> Unit = {}): ApixPlayback {
        val links = Collections.synchronizedList(mutableListOf<ExtractorLink>())
        val subs = Collections.synchronizedList(mutableListOf<SubtitleData>())
        resolvePlaybackStreaming(item, season, episode, { links.add(it) }, { subs.add(it) }, onProgress)
        return ApixPlayback(links.toList(), subs.toList())
    }

    // ------------------------------------------------------------- settings

    private val favoriteMetadata = java.util.concurrent.ConcurrentHashMap<String, ApixItem>()
    private fun hydrateFavorite(entry: ApixItem): ApixItem {
        favoriteMetadata[entry.id]?.let { return it }
        if (entry.id.startsWith("anilist_") || entry.isAniList()) {
            return entry
        }
        val id = entry.tmdbId
        if (entry.id.startsWith("collection:")) return FAMOUS_COLLECTIONS.firstOrNull { it.id == entry.id } ?: entry
        val media = if (entry.kind == ApixKind.MOVIE) "movie" else "tv"
        val json = if (id > 0) tmdbCall(tmdbToken(), "/3/$media/$id") else null
        val item = json?.let { mapTmdb(JSONArray().put(it), entry.kind, "favorite").firstOrNull() }
            ?.copy(id = entry.id, kind = entry.kind) ?: return entry // retried on next sync; never cached as a placeholder
        favoriteMetadata[entry.id] = item
        return item
    }
    fun readFavorites(): Set<String> = favoriteStore.items().map { it.id }.toSet()
    fun favoriteItems(): List<ApixItem> = favoriteStore.items().map { e ->
        favoriteMetadata[e.id] ?: e
    }
    suspend fun syncFavorites(): List<ApixItem> {
        favoriteStore.sync().forEach { hydrateFavorite(it) }
        return favoriteItems()
    }
    suspend fun toggleFavorite(item: ApixItem): Set<String> {
        val entry = item.copy(id = com.apix.app.ui.Home.Movies.engine.FavoriteIdentity.canonicalId(item.tmdbId, item.kind.name, item.id))
        if (entry.title.isNotBlank() && entry.posterUrl.isNotBlank()) favoriteMetadata[entry.id] = entry
        favoriteStore.toggleLocal(item)
        return readFavorites()
    }
    /** Pushes queued favorite changes to the VIP account in the background. */
    suspend fun pushFavorites() { favoriteStore.sync() }

    fun getLanguage(): String = prefs.getString(KEY_LANGUAGE, "ar") ?: "ar"
    fun setLanguage(value: String) { prefs.edit().putString(KEY_LANGUAGE, value).apply() }
    fun getDownloadsEnabled(): Boolean = prefs.getBoolean(KEY_DOWNLOADS, true)
    fun setDownloadsEnabled(value: Boolean) { prefs.edit().putBoolean(KEY_DOWNLOADS, value).apply() }
    fun getBypassIsp(): Boolean = prefs.getBoolean(KEY_BYPASS_ISP, false)
    fun setBypassIsp(value: Boolean) { prefs.edit().putBoolean(KEY_BYPASS_ISP, value).apply() }
    fun getWorkerUrl(): String = prefs.getString(KEY_WORKER_URL, DEFAULT_WORKER_URL).orEmpty()
    fun setWorkerUrl(value: String) { prefs.edit().putString(KEY_WORKER_URL, value).apply() }

    // ---------------------------------------------------------- (de)serialize

    private fun parseCatalog(raw: String): ApixCatalog {
        val root = JSONObject(raw)
        val rawStudios = root.optJSONArray("studios").orEmpty().objList { obj ->
            ApixStudio(
                id = obj.optString("id"),
                name = obj.optString("name"),
                logo = obj.optString("logo"),
                accent = obj.optString("accent", "#FFD700"),
                overview = obj.optString("overview"),
            )
        }
        val studios = if (rawStudios.isEmpty() || rawStudios.all { it.id == "tmdb" }) GLOBAL_STUDIOS else rawStudios
        val sections = root.optJSONArray("sections").orEmpty().objList { obj ->
            ApixSection(
                id = obj.optString("id"),
                title = obj.optString("title"),
                kind = obj.optString("kind", "MOVIE").toKind(),
                items = obj.optJSONArray("items").orEmpty().objList { parseItem(it) },
            )
        }
        val tmdbObject = root.optJSONObject("tmdb")
        return ApixCatalog(
            updatedAt = root.optString("updatedAt"),
            workerUrl = root.optString("workerUrl"),
            featuredIds = root.optJSONArray("featuredIds").orEmpty().stringList(),
            studios = studios,
            sections = sections,
            upcoming = root.optJSONArray("upcoming").orEmpty().objList { parseItem(it) },
            hasTmdb = tmdbObject?.optBoolean("hasToken", false) ?: root.optBoolean("hasTmdb", false),
            tmdbToken = tmdbObject?.optString("token").orEmpty(),
            pages = root.optJSONObject("pages")?.let { p ->
                buildMap {
                    ApixSectionCategory.entries.forEach { category ->
                        val value = p.optInt(category.key, 0)
                        if (value > 0) put(category.key, value)
                    }
                }
            } ?: emptyMap(),
        )
    }

    private fun parseItem(obj: JSONObject): ApixItem {
        val seasons = obj.optJSONArray("seasons").orEmpty().objList { season ->
            ApixSeason(
                number = season.optInt("number", 1),
                title = season.optString("title"),
                episodes = season.optJSONArray("episodes").orEmpty().objList { ep ->
                    ApixEpisode(
                        id = ep.optString("id"),
                        number = ep.optInt("number", 1),
                        season = ep.optInt("season", season.optInt("number", 1)),
                        title = ep.optString("title"),
                        duration = ep.optString("duration"),
                        overview = ep.optString("overview"),
                        stillUrl = ep.optString("stillUrl"),
                        playbackUrl = ep.optString("playbackUrl"),
                        airDate = ep.optString("airDate"),
                        isLocked = ep.optBoolean("isLocked", false),
                    )
                },
            )
        }
        return ApixItem(
            id = obj.optString("id"),
            tmdbId = obj.optInt("tmdbId", 0),
            imdbId = obj.optString("imdbId"),
            aniListId = obj.optInt("aniListId", 0),
            title = obj.optString("title"),
            subtitle = obj.optString("subtitle"),
            overview = obj.optString("overview"),
            posterUrl = obj.optString("posterUrl"),
            backdropUrl = obj.optString("backdropUrl"),
            year = obj.optString("year"),
            rating = obj.optString("rating"),
            duration = obj.optString("duration"),
            genre = obj.optString("genre"),
            studioId = obj.optString("studioId"),
            kind = obj.optString("kind", "MOVIE").toKind(),
            tags = obj.optJSONArray("tags").orEmpty().stringList(),
            altTitles = obj.optJSONArray("altTitles").orEmpty().stringList(),
            similarIds = obj.optJSONArray("similarIds").orEmpty().stringList(),
            playbackUrl = obj.optString("playbackUrl"),
            seasons = seasons,
            trailerQuery = obj.optString("trailerQuery").takeIf { it.isNotBlank() },
            originalLanguage = obj.optString("originalLanguage"),
            releaseDate = obj.optString("releaseDate"),
        )
    }

    private fun serializeCatalog(catalog: ApixCatalog): String = JSONObject().apply {
        put("updatedAt", catalog.updatedAt)
        put("workerUrl", catalog.workerUrl)
        put("hasTmdb", catalog.hasTmdb)
        put("featuredIds", JSONArray(catalog.featuredIds))
        put("pages", JSONObject().apply { catalog.pages.forEach { (k, v) -> put(k, v) } })
        put("studios", JSONArray().apply {
            catalog.studios.forEach {
                put(JSONObject().apply {
                    put("id", it.id); put("name", it.name); put("logo", it.logo)
                    put("accent", it.accent); put("overview", it.overview)
                })
            }
        })
        put("upcoming", JSONArray().apply { catalog.upcoming.forEach { put(serializeItem(it)) } })
        put("sections", JSONArray().apply {
            catalog.sections.forEach { sec ->
                put(JSONObject().apply {
                    put("id", sec.id); put("title", sec.title); put("kind", sec.kind.name)
                    put("items", JSONArray().apply { sec.items.forEach { put(serializeItem(it)) } })
                })
            }
        })
    }.toString()

    private fun serializeItem(item: ApixItem): JSONObject = JSONObject().apply {
        put("id", item.id); put("tmdbId", item.tmdbId); put("title", item.title)
        put("imdbId", item.imdbId); put("aniListId", item.aniListId)
        put("subtitle", item.subtitle); put("overview", item.overview)
        put("posterUrl", item.posterUrl); put("backdropUrl", item.backdropUrl)
        put("year", item.year); put("rating", item.rating); put("duration", item.duration)
        put("genre", item.genre); put("studioId", item.studioId); put("kind", item.kind.name)
        put("tags", JSONArray(item.tags)); put("similarIds", JSONArray(item.similarIds))
        put("altTitles", JSONArray(item.altTitles))
        put("playbackUrl", item.playbackUrl)
        put("originalLanguage", item.originalLanguage)
        put("releaseDate", item.releaseDate)
        put("seasons", JSONArray().apply {
            item.seasons.forEach { s ->
                put(JSONObject().apply {
                    put("number", s.number); put("title", s.title)
                    put("episodes", JSONArray().apply {
                        s.episodes.forEach { e ->
                            put(JSONObject().apply {
                                put("id", e.id); put("number", e.number); put("season", e.season)
                                put("title", e.title); put("duration", e.duration)
                                put("overview", e.overview); put("stillUrl", e.stillUrl)
                                put("playbackUrl", e.playbackUrl)
                                put("airDate", e.airDate); put("isLocked", e.isLocked)
                            })
                        }
                    })
                })
            }
        })
    }

    private fun parseStringSet(raw: String): Set<String> =
        JSONArray(raw).let { arr -> buildSet { for (i in 0 until arr.length()) add(arr.optString(i)) } }

    private fun encodeStringSet(set: Set<String>): String = JSONArray(set.toList()).toString()

    /** True when the TIMPD entry is adult / otherwise unwanted content. */
    private fun isBlockedContent(o: JSONObject): Boolean {
        if (o.optBoolean("adult", false)) return true
        val genres = o.optJSONArray("genre_ids")
        val genreIds = (0 until (genres?.length() ?: 0)).map { genres?.optInt(it) ?: 0 }
        // 10402 = Music, 99 = Documentary — kept out of the main catalog
        if (genreIds.any { it == BLOCKED_GENRE_DOC || it == BLOCKED_GENRE_MUSIC }) return true
        val text = (o.optString("title") + " " + o.optString("name") + " " +
            o.optString("original_title") + " " + o.optString("original_name") + " " +
            o.optString("overview")).lowercase(Locale.ROOT)
        return BLOCKED_WORDS.any { text.contains(it) }
    }

    companion object {
        private const val TAG = "ApixRepository"

        /** All TIMPD metadata is fetched in English only. */
        private const val TMDB_LANG = "en-US"


        /** Documentary (99) + Music (10402) are filtered out of the browse rows. */
        private const val BLOCKED_GENRE_DOC = 99
        private const val BLOCKED_GENRE_MUSIC = 10402
        private const val BLOCKED_GENRES = "99,10402"

        /**
         * TIMPD keyword ids removed from every browse request:
         * 190370 gay, 158718 lgbt, 258067 lesbian, 210024 (anime-adult), 13141 softcore,
         * 190043 erotic movie, 155477 erotic, 230416 sex scene, 6270 pornography.
         */
        private const val BLOCKED_KEYWORDS =
            "190370,158718,258067,13141,190043,155477,230416,6270"

        /** Extra text guard for anything the keyword filter misses. */
        private val BLOCKED_WORDS = listOf(
            "porn", "erotic", "softcore", "hentai", "xxx", "sex scene",
            "gay ", "lesbian", "lgbt", "transgender", "queer", "drag queen",
        )
    }

}

private fun String.toKind(): ApixKind =
    runCatching { ApixKind.valueOf(uppercase(Locale.ROOT)) }.getOrDefault(ApixKind.MOVIE)

/** Very small token-overlap similarity, enough to accept "Dune Part Two" vs "Dune: Part Two". */
private fun String.similarTo(other: String): Double {
    val a = split(' ', ':', '-', '.').filter { it.length > 2 }.toSet()
    val b = other.split(' ', ':', '-', '.').filter { it.length > 2 }.toSet()
    if (a.isEmpty() || b.isEmpty()) return 0.0
    return a.intersect(b).size.toDouble() / minOf(a.size, b.size)
}

private fun JSONArray?.orEmpty(): JSONArray = this ?: JSONArray()
private fun <T> JSONArray.objList(block: (JSONObject) -> T): List<T> =
    buildList { for (i in 0 until length()) add(block(optJSONObject(i) ?: JSONObject())) }
private fun JSONArray.stringList(): List<String> =
    buildList { for (i in 0 until length()) add(optString(i)) }

private const val PREFS = "apix_ui"
private const val KEY_CATALOG = "cache_catalog"
private const val KEY_CACHED_AT = "cache_at"
private const val KEY_EXT_SIG = "ext_signature"
private const val KEY_EXT_AT = "ext_synced_at"
private const val KEY_FAVORITES = "favorites"
private const val KEY_LANGUAGE = "language"
private const val KEY_DOWNLOADS = "downloads"
private const val KEY_BYPASS_ISP = "bypass_isp"
private const val KEY_WORKER_URL = "worker_url"
private const val DEFAULT_WORKER_URL = ""

private const val CACHE_TTL_MS = 6L * 60 * 60 * 1000      // 6 hours
private const val SEARCH_TIMEOUT = 10_000L
private const val LOAD_TIMEOUT = 12_000L
private const val LINK_TIMEOUT = 15_000L
