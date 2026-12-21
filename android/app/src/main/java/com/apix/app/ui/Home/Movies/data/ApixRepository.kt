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
    ApixStudio("apple", "Apple TV+", logo = "https://image.tmdb.org/t/p/w500/bngHRFi794mnMq34gfVcm9nDxN1.png", accent = "#FFFFFF", overview = "إنتاجات آبل الأصلية") 
)

/** Curated home cards with app-drawn logos (see BuiltinStudioLogo); always appended. */
val CURATED_STUDIOS = listOf(
    ApixStudio("pixar", "Pixar", logo = "builtin:pixar", accent = "#2F80ED", overview = "أفلام بيكسار"),
    ApixStudio("imdb_top", "أعلى تقييمات IMDb", logo = "builtin:imdb_top", accent = "#F5C518", overview = "الأعلى تقييماً"),
    ApixStudio("oscar", "جوائز الأوسكار", logo = "builtin:oscar", accent = "#D4AF37", overview = "الأفلام الفائزة بأوسكار أفضل فيلم"),
)

/** Studios from the catalogue + the curated cards (no duplicates). */
fun List<ApixStudio>.withCuratedStudios(): List<ApixStudio> =
    this + CURATED_STUDIOS.filter { c -> none { it.id.equals(c.id, true) } }

/** Studios whose page has films only (no «المسلسلات» tab). */
val MOVIES_ONLY_STUDIOS = setOf("pixar", "oscar")

/** Best Picture winners (film title, release year), newest first. */
val OSCAR_BEST_PICTURE: List<Pair<String, String>> = listOf(
    "Anora" to "2024", "Oppenheimer" to "2023", "Everything Everywhere All at Once" to "2022", "CODA" to "2021",
    "Nomadland" to "2020", "Parasite" to "2019", "Green Book" to "2018", "The Shape of Water" to "2017",
    "Moonlight" to "2016", "Spotlight" to "2015", "Birdman" to "2014", "12 Years a Slave" to "2013",
    "Argo" to "2012", "The Artist" to "2011", "The King's Speech" to "2010", "The Hurt Locker" to "2008",
    "Slumdog Millionaire" to "2008", "No Country for Old Men" to "2007", "The Departed" to "2006", "Crash" to "2004",
    "Million Dollar Baby" to "2004", "The Lord of the Rings: The Return of the King" to "2003", "Chicago" to "2002",
    "A Beautiful Mind" to "2001", "Gladiator" to "2000", "American Beauty" to "1999", "Shakespeare in Love" to "1998",
    "Titanic" to "1997", "The English Patient" to "1996", "Braveheart" to "1995", "Forrest Gump" to "1994",
    "Schindler's List" to "1993", "Unforgiven" to "1992", "The Silence of the Lambs" to "1991", "Dances with Wolves" to "1990",
    "Rain Man" to "1988", "The Last Emperor" to "1987", "Platoon" to "1986", "Amadeus" to "1984",
    "Gandhi" to "1982", "Rocky" to "1976", "One Flew Over the Cuckoo's Nest" to "1975", "The Godfather Part II" to "1974",
    "The Godfather" to "1972", "Ben-Hur" to "1959", "Casablanca" to "1942",
)

/** OSN and Shahid were removed from the app; also drop them if a server catalogue still sends them. */
fun List<ApixStudio>.withoutRemovedStudios(): List<ApixStudio> = filterNot { s ->
    val key = "${s.id} ${s.name}".lowercase(java.util.Locale.ROOT)
    key.contains("osn") || key.contains("shahid") || key.contains("شاهد")
}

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
            onProgress(0.65f, "اكتشاف المحتوى الجديد والرائج")
            val fetched = runCatching { fetchTmdbSections(token, page = 1) }.getOrDefault(emptyList())
            val discovery = runCatching { fetchFreshTmdbItems(token) }.getOrDefault(emptyList())
            val freshMovies = discovery.filter { it.kind == ApixKind.MOVIE && !it.isUnreleased() }
            val freshSeries = discovery.filter { it.kind == ApixKind.SERIES && !it.isUnreleased() }
            val upcoming = runCatching { fetchUpcoming() }.getOrDefault(emptyList())
            val animeSections = runCatching { fetchAnimeSections(token) }.getOrDefault(emptyList())
            val discoverySections = buildList {
                if (freshMovies.isNotEmpty()) add(ApixSection("new_movies", "أفلام جديدة ورائجة", ApixKind.MOVIE, freshMovies))
                if (freshSeries.isNotEmpty()) add(ApixSection("new_series", "مسلسلات جديدة ومواسم حديثة", ApixKind.SERIES, freshSeries))
            }
            val mergedSections = preserveKnownSeasons(fetched + discoverySections + animeSections, catalog.sections)
                .distinctBy { it.id }
                .map { sec -> sec.copy(items = sec.items.distinctBy { it.id }) }
            // Home slider: the newest + currently most popular works, movies and series mixed (20).
            val featuredPool = buildList {
                val a = freshMovies.iterator(); val b = freshSeries.iterator()
                while (a.hasNext() || b.hasNext()) { if (a.hasNext()) add(a.next()); if (b.hasNext()) add(b.next()) }
            }.take(24)
            recordTmdbRefresh(System.currentTimeMillis(), discovery)
            catalog = catalog.copy(
                sections = mergedSections,
                upcoming = (upcoming + discovery.filter { it.isUnreleased() })
                    .distinctBy { contentIdentity(it) }
                    .take(60),
                studios = (if (catalog.studios.isEmpty() || catalog.studios.all { it.id == "tmdb" }) GLOBAL_STUDIOS else catalog.studios).withoutRemovedStudios(),
                featuredIds = (featuredPool.take(20).map { it.id } + fetched.flatMap { it.items }.take(4).map { it.id })
                    .distinct().take(20).ifEmpty { catalog.featuredIds },
                tmdbToken = token,
                hasTmdb = true,
            )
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

    private fun contentIdentity(item: ApixItem): String = "${item.kind}:${item.tmdbId.takeIf { it > 0 } ?: item.id}"

    /** Keep season/episode metadata already enriched by the user in prior catalog snapshots. */
    private fun preserveKnownSeasons(fresh: List<ApixSection>, old: List<ApixSection>): List<ApixSection> {
        val history = old.flatMap { it.items }.filter { it.tmdbId > 0 }
            .associateBy { "${it.kind}:${it.tmdbId}" }
        return fresh.map { section -> section.copy(items = section.items.map { item ->
            val previous = history[contentIdentity(item)]
            if (previous == null || previous.seasons.isEmpty()) item else item.copy(
                seasons = (previous.seasons + item.seasons).distinctBy { it.number }
            )
        }) }
    }

    private fun recordTmdbRefresh(at: Long, items: List<ApixItem>) {
        runCatching {
            val history = org.json.JSONArray(prefs.getString(KEY_TMDB_REFRESH_HISTORY, "[]"))
            val entry = JSONObject().put("at", at).put("ids", JSONArray().also { ids ->
                items.map(::contentIdentity).distinct().forEach { ids.put(it) }
            }).put("seasonIds", JSONArray().also { ids ->
                items.filter { "fresh_season" in it.tags }.map(::contentIdentity).distinct().forEach { ids.put(it) }
            })
            val kept = (0 until history.length()).mapNotNull { history.optJSONObject(it) }.takeLast(29)
            val next = JSONArray().apply { kept.forEach { put(it) }; put(entry) }
            prefs.edit().putString(KEY_TMDB_REFRESH_HISTORY, next.toString()).apply()
        }
    }

    /**
     * Combines trending, now-playing, new-airing and upcoming TMDb feeds. A popular
     * legacy show only enters the new rail when its first air date or a season start
     * is inside the overlap window.
     */
    private fun fetchFreshTmdbItems(token: String, page: Int = 1): List<ApixItem> {
        val today = ReleaseDates.today()
        val recentStart = ReleaseDates.addDays(-45)
        val futureEnd = ReleaseDates.addDays(45)
        val ranked = LinkedHashMap<String, Pair<ApixItem, JSONObject>>()
        fun collect(path: String, kind: ApixKind, key: String) {
            val results = tmdbCall(token, path)?.optJSONArray("results") ?: return
            for (index in 0 until results.length()) {
                val raw = results.optJSONObject(index) ?: continue
                val date = raw.optString("release_date").ifBlank { raw.optString("first_air_date") }
                if (!TmdbDiscoveryPolicy.isRecent(date, recentStart, today) &&
                    !TmdbDiscoveryPolicy.isUpcoming(date, today, futureEnd)) continue
                val item = mapTmdb(JSONArray().put(raw), kind, key).firstOrNull() ?: continue
                val tags = item.tags + if (date > today) "upcoming" else "fresh_release"
                val mapped = item.copy(tags = tags)
                val identity = contentIdentity(mapped)
                val previous = ranked[identity]
                if (previous == null || discoveryScore(raw, date) > discoveryScore(previous.second, previous.first.releaseDate)) {
                    ranked[identity] = mapped to raw
                }
            }
        }
        val dateWindowMovie = "/3/discover/movie?primary_release_date.gte=$recentStart&primary_release_date.lte=$futureEnd&sort_by=popularity.desc&without_genres=$BLOCKED_GENRES&without_keywords=$BLOCKED_KEYWORDS&page=1"
        val dateWindowTv = "/3/discover/tv?first_air_date.gte=$recentStart&first_air_date.lte=$futureEnd&sort_by=popularity.desc&without_genres=$BLOCKED_GENRES,16&without_keywords=$BLOCKED_KEYWORDS&page=1"
        listOf("/3/trending/movie/day?page=$page", "/3/trending/movie/week?page=$page", "/3/movie/now_playing?page=$page", "/3/movie/upcoming?page=$page", dateWindowMovie.replace("page=1", "page=$page"))
            .forEach { collect(it, ApixKind.MOVIE, "movie") }
        listOf("/3/trending/tv/day?page=$page", "/3/trending/tv/week?page=$page", "/3/tv/on_the_air?page=$page", "/3/tv/airing_today?page=$page", dateWindowTv.replace("page=1", "page=$page"))
            .forEach { collect(it, ApixKind.SERIES, "series") }

        // Scan recent season starts independently of a series' original premiere.
        val tvCandidates = ranked.values.map { it.first }.filter { it.kind == ApixKind.SERIES }
            .sortedByDescending { it.rating.toDoubleOrNull() ?: 0.0 }.take(24)
        for (candidate in tvCandidates) {
            val detail = tmdbCall(token, "/3/tv/${candidate.tmdbId}") ?: continue
            val season = detail.optJSONObject("last_season_to_air") ?: continue
            val seasonDate = season.optString("air_date")
            val seasonNumber = season.optInt("season_number", 0)
            if (seasonNumber <= 0 || !TmdbDiscoveryPolicy.isRecent(seasonDate, recentStart, today)) continue
            val seasonItem = mapTmdb(JSONArray().put(detail), ApixKind.SERIES, "series").firstOrNull() ?: continue
            val updated = seasonItem.copy(
                subtitle = "موسم جديد · الموسم $seasonNumber",
                releaseDate = seasonDate,
                year = seasonDate.take(4),
                tags = seasonItem.tags + "fresh_season",
            )
            val identity = contentIdentity(updated)
            val rawForScore = detail.put("release_date", seasonDate)
            val previous = ranked[identity]
            if (previous == null || "fresh_season" !in previous.first.tags) ranked[identity] = updated to rawForScore
        }
        return ranked.values.map { it.first }.sortedWith(
            compareByDescending<ApixItem> { it.releaseDate }
                .thenByDescending { it.tags.contains("fresh_season") }
                .thenByDescending { it.rating.toDoubleOrNull() ?: 0.0 }
                .thenByDescending { ranked[contentIdentity(it)]?.second?.optDouble("popularity", 0.0) ?: 0.0 }
                .thenByDescending { ranked[contentIdentity(it)]?.second?.optInt("vote_count", 0) ?: 0 }
        ).take(40).map { item ->
            if (item.releaseDate > today) item.copy(tags = item.tags + "upcoming") else item
        }
    }

    private fun discoveryScore(raw: JSONObject, date: String): Double =
        (date.filter(Char::isDigit).toLongOrNull() ?: 0L) * 1_000_000.0 +
            raw.optDouble("popularity", 0.0) * 1_000.0 +
            raw.optDouble("vote_average", 0.0) * 10.0 + raw.optInt("vote_count", 0) / 1_000.0

    /** Movies and series releasing within the rolling upcoming window. */
    private fun fetchUpcoming(): List<ApixItem> {
        val today = ReleaseDates.today()
        val end = ReleaseDates.addDays(180)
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
        val token = tmdbToken(catalog.tmdbToken)
        if (!gateway.config().timpdEnabled) return emptyList()
        if (sectionId == "anime_popular" || sectionId == "anime_top_rated" || sectionId == "anime_movies" || sectionId.startsWith("anime_")) {
            val category = ApixSectionCategory.fromKey(sectionId) ?: return emptyList()
            return fetchTmdbSection(token, category, page, sort)
        }
        if (sectionId == ApixSectionCategory.MOVIE_COLLECTIONS.key) return fetchMoreCollections(token, page)
        if (sectionId == "new_movies" || sectionId == "new_series") {
            val kind = if (sectionId == "new_movies") ApixKind.MOVIE else ApixKind.SERIES
            return fetchFreshTmdbItems(token, page).filter { it.kind == kind && !it.isUnreleased() }
        }
        val category = ApixSectionCategory.fromKey(sectionId) ?: return emptyList()
        return fetchTmdbSection(token, category, page, sort)
    }

    /** Persists a catalog snapshot (used after "load more" / episode enrichment). */
    
    suspend fun fetchItemDetails(itemId: String, token: String = ""): ApixItem? {
        val t = tmdbToken(token)
        if (!gateway.config().timpdEnabled) return null
        val tmdbId = itemId.substringAfterLast(':').substringAfterLast('_').toIntOrNull()?.takeIf { it > 0 } ?: return null
        val isAnime = itemId.contains("anime", ignoreCase = true)
        val isTv = isAnime || itemId.contains("series", ignoreCase = true) || itemId.contains("tv", ignoreCase = true)
        val isMovie = itemId.contains("movie", ignoreCase = true) && !itemId.contains("series", ignoreCase = true)
        val path = if (isMovie) "/3/movie/$tmdbId" else "/3/tv/$tmdbId"
        val json = tmdbCall(t, path) ?: return null
        val kind = when {
            isAnime -> ApixKind.ANIME
            isTv -> ApixKind.SERIES
            else -> ApixKind.MOVIE
        }
        return mapTmdb(org.json.JSONArray().put(json), kind, if (isAnime) "anime" else "tmdb").firstOrNull()?.copy(id = itemId)
    }

    suspend fun fetchCollectionItem(collectionId: String): ApixItem? {
        val cleanId = collectionId.removePrefix("collection:")
        val json = tmdbCall(tmdbToken(), "/3/collection/$cleanId") ?: return null
        return collectionFromJson(json)
    }

    private fun collectionFromJson(json: JSONObject, fallback: ApixItem? = null): ApixItem? {
        val id = json.optInt("id", fallback?.id?.removePrefix("collection:")?.toIntOrNull() ?: 0)
        if (id <= 0) return null
        fun image(field: String, width: String, old: String): String {
            val path = json.optString(field).takeIf { it.isNotBlank() && it != "null" }
                ?: old.substringAfter("/t/p/").substringAfter('/', "").takeIf { it.isNotBlank() }
            return path?.let { "https://image.tmdb.org/t/p/$width/$it" }.orEmpty()
        }
        return ApixItem(
            id = "collection:$id", tmdbId = id,
            title = json.optString("name").ifBlank { fallback?.title.orEmpty() },
            subtitle = fallback?.subtitle.orEmpty(),
            overview = json.optString("overview").ifBlank { fallback?.overview.orEmpty() },
            posterUrl = image("poster_path", "w500", fallback?.posterUrl.orEmpty()),
            backdropUrl = image("backdrop_path", "w1280", fallback?.backdropUrl.orEmpty()),
            kind = ApixKind.MOVIE,
            year = fallback?.year.orEmpty(),
            tags = fallback?.tags.orEmpty(),
        ).takeIf { it.title.isNotBlank() }
    }

    private fun fetchCollectionMetadata(token: String, items: List<ApixItem>): List<ApixItem> =
        items.map { item ->
            val id = item.id.removePrefix("collection:")
            val detail = tmdbCall(token, "/3/collection/$id")
            detail?.let { collectionFromJson(it, item) } ?: item
        }

    /** Discover more collections through each page of popular movies; no hard-coded IDs required. */
    private fun fetchMoreCollections(token: String, page: Int): List<ApixItem> {
        val found = LinkedHashMap<Int, ApixItem>()
        val startPage = (page - 1) * 2 + 1
        val endPage = startPage + 2
        for (p in startPage..endPage) {
            val movies = tmdbCall(token, "/3/movie/popular?page=$p")?.optJSONArray("results")
                ?: tmdbCall(token, "/3/discover/movie?sort_by=vote_count.desc&page=$p")?.optJSONArray("results")
                ?: continue
            for (index in 0 until movies.length()) {
                val movieId = movies.optJSONObject(index)?.optInt("id", 0) ?: 0
                if (movieId <= 0) continue
                val detail = tmdbCall(token, "/3/movie/$movieId") ?: continue
                val collection = detail.optJSONObject("belongs_to_collection") ?: continue
                val item = collectionFromJson(collection) ?: continue
                if (FAMOUS_COLLECTIONS.none { it.id == item.id }) found.putIfAbsent(item.tmdbId, item)
                if (found.size >= 8) break
            }
            if (found.size >= 6) break
        }
        if (found.isEmpty()) {
            val topMovies = tmdbCall(token, "/3/movie/top_rated?page=$page")?.optJSONArray("results")
            if (topMovies != null) {
                for (index in 0 until topMovies.length()) {
                    val movieId = topMovies.optJSONObject(index)?.optInt("id", 0) ?: continue
                    val detail = tmdbCall(token, "/3/movie/$movieId") ?: continue
                    val collection = detail.optJSONObject("belongs_to_collection") ?: continue
                    val item = collectionFromJson(collection) ?: continue
                    found.putIfAbsent(item.tmdbId, item)
                    if (found.size >= 6) break
                }
            }
        }
        return found.values.toList()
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
        when (studioId.lowercase()) {
            "oscar" -> return if (kind == ApixKind.MOVIE) fetchOscarWinners(page) else emptyList()
            "imdb_top" -> if (sort == ApixSort.POPULAR) {
                // Highest-rated titles with a very large number of votes (the IMDb Top style list).
                val base = if (kind == ApixKind.MOVIE) "/3/discover/movie?sort_by=vote_average.desc&vote_count.gte=8000&without_genres=$BLOCKED_GENRES,16&page=$page"
                    else "/3/discover/tv?sort_by=vote_average.desc&vote_count.gte=3000&without_genres=$BLOCKED_GENRES,16&page=$page"
                val top = tmdbCall(t, base) ?: error("تعذر تحميل أعلى التقييمات")
                return mapTmdb(top.optJSONArray("results"), kind, "studio_imdb_top_${kind.name.lowercase()}").map { it.copy(studioId = studioId) }
            }
        }
        val path = when (studioId.lowercase()) {
            "pixar" -> if (kind == ApixKind.MOVIE) "/3/discover/movie?with_companies=3&sort_by=popularity.desc" else "/3/discover/tv?with_companies=3&sort_by=popularity.desc"
            "imdb_top" -> if (kind == ApixKind.MOVIE) "/3/discover/movie?vote_count.gte=8000&without_genres=$BLOCKED_GENRES,16&sort_by=popularity.desc" else "/3/discover/tv?vote_count.gte=3000&without_genres=$BLOCKED_GENRES,16&sort_by=popularity.desc"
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

    /** "استكشف حسب التصنيف": one TMDB genre, movies or series, with the user's sort order. */
    suspend fun fetchGenreItems(slug: String, kind: ApixKind, token: String = "", page: Int = 1, sort: ApixSort = ApixSort.POPULAR): List<ApixItem> {
        val t = tmdbToken(token)
        if (!gateway.config().timpdEnabled) return emptyList()
        val genre = ApixGenres.bySlug(slug) ?: return emptyList()
        val isMovie = kind == ApixKind.MOVIE
        val genreId = if (isMovie) genre.movieGenreId else genre.tvGenreId
        // Animation is its own genre here; other genres exclude it so they don't fill with cartoons.
        val excluded = if (genreId == 16) BLOCKED_GENRES else "$BLOCKED_GENRES,16"
        val path = (if (isMovie) "/3/discover/movie" else "/3/discover/tv") +
            "?with_genres=$genreId&without_genres=$excluded&sort_by=popularity.desc&vote_count.gte=20&without_keywords=$BLOCKED_KEYWORDS"
        val json = tmdbCall(t, BrowseRules.orderedPath(freshPopularPath(path, sort), sort, page)) ?: error("تعذر تحميل التصنيف")
        val prefix = "genre_${slug}_${if (isMovie) "movie" else "series"}"
        return mapTmdb(json.optJSONArray("results"), kind, prefix).filter { !it.isUnreleased() }
    }

    // ------------------------------------------------------------------ «أعظم المنتجين»

    /** TMDB person id + photo path of a creator, cached for 30 days. */
    private fun creatorPerson(creator: ApixCreator): Pair<Int, String>? {
        val cacheKey = "creator_person_${creator.slug}"
        prefs.getString(cacheKey, null)?.split('|')?.let { parts ->
            val at = parts.getOrNull(0)?.toLongOrNull() ?: 0L
            val id = parts.getOrNull(1)?.toIntOrNull() ?: 0
            if (id > 0 && System.currentTimeMillis() - at < 30L * 86_400_000L) return id to parts.getOrNull(2).orEmpty()
        }
        val q = java.net.URLEncoder.encode(creator.searchName, "UTF-8")
        val arr = tmdbCall("", "/3/search/multi?query=$q&page=1", language = "en-US")?.optJSONArray("results") ?: return null
        val people = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.filter { it.optString("media_type") == "person" }
        val person = people.firstOrNull { it.optString("name").equals(creator.searchName, ignoreCase = true) } ?: people.firstOrNull() ?: return null
        val id = person.optInt("id").takeIf { it > 0 } ?: return null
        val photo = person.optString("profile_path").takeIf { it.isNotBlank() && it != "null" }.orEmpty()
        prefs.edit().putString(cacheKey, "${System.currentTimeMillis()}|$id|$photo").apply()
        return id to photo
    }

    /** The «أعظم المنتجين» list: one item per creator, with the person's photo. */
    suspend fun fetchCreators(page: Int = 1): List<ApixItem> = kotlinx.coroutines.coroutineScope {
        if (page > 1 || !gateway.config().timpdEnabled) return@coroutineScope emptyList()
        ApixCreators.all.map { creator ->
            async(kotlinx.coroutines.Dispatchers.IO) {
                val person = runCatching { creatorPerson(creator) }.getOrNull()
                ApixItem(
                    id = ApixCreators.itemId(creator),
                    tmdbId = person?.first ?: 0,
                    title = creator.name,
                    originalTitle = creator.searchName,
                    subtitle = creator.searchName,
                    posterUrl = person?.second?.takeIf { it.isNotBlank() }?.let { "https://image.tmdb.org/t/p/w342$it" }.orEmpty(),
                    tags = listOf("creator"),
                )
            }
        }.awaitAll()
    }

    /**
     * A creator's films (TMDB crew credits, highest box office first) or series (the
     * creator's known series, most-voted first).
     */
    suspend fun fetchCreatorItems(slug: String, kind: ApixKind, page: Int = 1): List<ApixItem> = kotlinx.coroutines.coroutineScope {
        if (!gateway.config().timpdEnabled) return@coroutineScope emptyList()
        val creator = ApixCreators.bySlug(slug) ?: return@coroutineScope emptyList()
        if (kind == ApixKind.MOVIE) {
            val personId = creatorPerson(creator)?.first ?: error("تعذر تحميل أعمال المنتج")
            val path = "/3/discover/movie?with_crew=$personId&sort_by=revenue.desc&vote_count.gte=20" +
                "&without_genres=$BLOCKED_GENRES&without_keywords=$BLOCKED_KEYWORDS&page=$page"
            val json = tmdbCall(tmdbToken(), path) ?: error("تعذر تحميل أعمال المنتج")
            return@coroutineScope mapTmdb(json.optJSONArray("results"), ApixKind.MOVIE, "creator_${slug.replace('-', '_')}_movie")
                .filter { !it.isUnreleased() && it.posterUrl.isNotBlank() }
        }
        if (page > 1) return@coroutineScope emptyList()
        val found = creator.series.map { (title, year) ->
            async(kotlinx.coroutines.Dispatchers.IO) {
                val q = java.net.URLEncoder.encode(title, "UTF-8")
                val arr = tmdbCall("", "/3/search/multi?query=$q&page=1")?.optJSONArray("results") ?: return@async null
                val shows = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.filter { it.optString("media_type") == "tv" }
                fun yearOf(o: JSONObject) = o.optString("first_air_date").take(4).toIntOrNull()
                val wanted = year.toIntOrNull()
                shows.firstOrNull { yearOf(it) == wanted }
                    ?: shows.firstOrNull { val y = yearOf(it); y != null && wanted != null && kotlin.math.abs(y - wanted) <= 1 }
            }
        }.awaitAll().filterNotNull()
            .distinctBy { it.optInt("id") }
            .sortedByDescending { it.optInt("vote_count") }
        mapTmdb(JSONArray(found), ApixKind.SERIES, "creator_${slug.replace('-', '_')}_series")
            .filter { it.posterUrl.isNotBlank() }
    }

    /**
     * Pictures for «استكشف حسب التصنيف»: a backdrop of a popular recent film of each genre,
     * refreshed every 3 days.
     */
    suspend fun fetchGenreArtwork(page: Int = 1): List<ApixItem> = kotlinx.coroutines.coroutineScope {
        if (page > 1 || !gateway.config().timpdEnabled) return@coroutineScope emptyList()
        ApixGenres.all.map { genre ->
            async(kotlinx.coroutines.Dispatchers.IO) {
                val cacheKey = "genre_art_${genre.slug}"
                prefs.getString(cacheKey, null)?.let { raw ->
                    val at = raw.substringBefore('|').toLongOrNull() ?: 0L
                    val url = raw.substringAfter('|', "")
                    if (url.isNotBlank() && System.currentTimeMillis() - at < 3L * 86_400_000L) {
                        return@async ApixItem(id = "genreart:${genre.slug}", title = genre.title, backdropUrl = url)
                    }
                }
                val excluded = if (genre.movieGenreId == 16) BLOCKED_GENRES else "$BLOCKED_GENRES,16"
                val path = "/3/discover/movie?with_genres=${genre.movieGenreId}&without_genres=$excluded" +
                    "&sort_by=popularity.desc&vote_count.gte=300&primary_release_date.gte=${ReleaseDates.addDays(-5 * 365)}" +
                    "&without_keywords=$BLOCKED_KEYWORDS&page=1"
                val results = tmdbCall("", path)?.optJSONArray("results") ?: return@async null
                val pick = (0 until results.length()).mapNotNull { results.optJSONObject(it) }
                    .filterNot { isBlockedContent(it) }
                    .firstOrNull { it.optString("backdrop_path").let { b -> b.isNotBlank() && b != "null" } } ?: return@async null
                val url = "https://image.tmdb.org/t/p/w780" + pick.optString("backdrop_path")
                prefs.edit().putString(cacheKey, "${System.currentTimeMillis()}|$url").apply()
                ApixItem(id = "genreart:${genre.slug}", title = genre.title, backdropUrl = url)
            }
        }.awaitAll().filterNotNull()
    }

    // ------------------------------------------------------------------ similar / occasions / curated

    /**
     * «محتوى مشابه»: TMDB recommendations + similar titles of the same work, ranked by how
     * many genres they share with it (so a crime drama gets crime dramas, not random hits).
     * AniList-only anime use AniList's own recommendations.
     */
    suspend fun fetchSimilarItems(item: ApixItem): List<ApixItem> {
        if (item.tmdbId <= 0) {
            return if (item.aniListId > 0) runCatching {
                com.apix.app.ui.Home.Movies.data.anime.AniListService.getRecommendations(item.aniListId)
            }.getOrDefault(emptyList()).filter { it.id != item.id }.take(20) else emptyList()
        }
        val isFilm = item.kind == ApixKind.MOVIE || item.isAnimeMovie()
        val path = (if (isFilm) "/3/movie/" else "/3/tv/") + item.tmdbId + "?append_to_response=recommendations,similar"
        val json = tmdbCall(tmdbToken(), path) ?: return emptyList()
        val genres = json.optJSONArray("genres")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optInt("id") } }.orEmpty().toSet()
        val lang = json.optString("original_language")
        fun scored(arr: JSONArray?, bonus: Int): List<Pair<JSONObject, Int>> = (0 until (arr?.length() ?: 0)).mapNotNull { i ->
            val o = arr!!.optJSONObject(i) ?: return@mapNotNull null
            if (o.optInt("id") == item.tmdbId) return@mapNotNull null
            val g = o.optJSONArray("genre_ids")?.let { a -> (0 until a.length()).map { a.optInt(it) } }.orEmpty()
            val shared = g.count { it in genres }
            if (genres.isNotEmpty() && shared == 0) return@mapNotNull null
            val score = shared * 10 + bonus + (if (o.optString("original_language") == lang) 3 else 0) +
                (o.optDouble("vote_average", 0.0)).toInt()
            o to score
        }
        val ranked = (scored(json.optJSONObject("recommendations")?.optJSONArray("results"), 6) +
            scored(json.optJSONObject("similar")?.optJSONArray("results"), 0))
            .distinctBy { it.first.optInt("id") }
            .filter { it.first.optInt("vote_count", 0) >= 15 }
            .sortedByDescending { it.second }
            .map { it.first }
        val kind = if (item.isAnime() && !isFilm) ApixKind.ANIME else if (isFilm) (if (item.kind == ApixKind.ANIME) ApixKind.ANIME else ApixKind.MOVIE) else ApixKind.SERIES
        val prefix = if (isFilm) "similar_movie" else if (kind == ApixKind.ANIME) "similar_anime_series" else "similar_series"
        return mapTmdb(JSONArray(ranked), kind, prefix).filter { !it.isUnreleased() && it.posterUrl.isNotBlank() }.take(20)
    }

    private fun firstMovieIdByTitle(title: String, year: String): Int? {
        val q = java.net.URLEncoder.encode(title, "UTF-8")
        val arr = tmdbCall("", "/3/search/multi?query=$q&page=1", language = "en-US")?.optJSONArray("results") ?: return null
        val movies = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.filter { it.optString("media_type") == "movie" }
        val wanted = year.toIntOrNull()
        fun yearOf(o: JSONObject) = o.optString("release_date").take(4).toIntOrNull()
        return (movies.firstOrNull { yearOf(it) == wanted }
            ?: movies.firstOrNull { val y = yearOf(it); y != null && wanted != null && kotlin.math.abs(y - wanted) <= 1 }
            ?: movies.firstOrNull())?.optInt("id")?.takeIf { it > 0 }
    }

    /** TMDB keyword ids of an occasion, read from its seed films (cached for 30 days). */
    private fun seasonalKeywordIds(event: SeasonalEvent): List<Int> {
        val cacheKey = "seasonal_kw_${event.id}"
        prefs.getString(cacheKey, null)?.let { raw ->
            val (at, ids) = raw.substringBefore('|') to raw.substringAfter('|', "")
            if (System.currentTimeMillis() - (at.toLongOrNull() ?: 0L) < 30L * 86_400_000L) {
                return ids.split(',').mapNotNull { it.toIntOrNull() }
            }
        }
        val found = LinkedHashSet<Int>()
        for ((title, year) in event.seeds) {
            val id = firstMovieIdByTitle(title, year) ?: continue
            val kws = tmdbCall("", "/3/movie/$id?append_to_response=keywords", language = "en-US")
                ?.optJSONObject("keywords")?.optJSONArray("keywords") ?: continue
            for (i in 0 until kws.length()) {
                val k = kws.optJSONObject(i) ?: continue
                val name = k.optString("name").lowercase(Locale.ROOT)
                if (event.keywordHints.any { name.contains(it) }) found += k.optInt("id")
            }
            if (found.size >= 3) break
        }
        if (found.isNotEmpty()) prefs.edit().putString(cacheKey, "${System.currentTimeMillis()}|${found.joinToString(",")}").apply()
        return found.toList()
    }

    private val seasonalPools = java.util.concurrent.ConcurrentHashMap<String, List<ApixItem>>()

    /**
     * Films for an occasion rail («أفلام رأس السنة» …). The rail changes every day at
     * 00:00 (Baghdad time): the day's list is a fresh, stable shuffle of the occasion's
     * best-known films, so the same day shows the same films and the next day new ones.
     */
    suspend fun fetchSeasonalItems(eventId: String, page: Int = 1): List<ApixItem> = kotlinx.coroutines.coroutineScope {
        if (!gateway.config().timpdEnabled) return@coroutineScope emptyList()
        val event = SeasonalEvents.byId(eventId) ?: return@coroutineScope emptyList()
        val day = SeasonalEvents.rotationDay()
        val poolKey = "${event.id}@$day"
        val pool = seasonalPools[poolKey] ?: run {
            val keywords = if (event.seeds.isEmpty()) emptyList() else seasonalKeywordIds(event)
            val pages = (1..SEASONAL_POOL_PAGES).map { p ->
                async(kotlinx.coroutines.Dispatchers.IO) {
                    val path = if (keywords.isNotEmpty())
                        "/3/discover/movie?with_keywords=${keywords.joinToString("|")}&sort_by=popularity.desc&vote_count.gte=30&without_genres=$BLOCKED_GENRES&without_keywords=$BLOCKED_KEYWORDS&page=$p"
                    else "/3/discover/movie?with_genres=${event.fallbackGenres}&sort_by=popularity.desc&vote_count.gte=300&without_genres=$BLOCKED_GENRES,27&without_keywords=$BLOCKED_KEYWORDS&page=$p"
                    tmdbCall(tmdbToken(), path)?.let { mapTmdb(it.optJSONArray("results"), ApixKind.MOVIE, "seasonal_movie_${event.id}") }
                }
            }.awaitAll()
            if (pages.all { it == null }) error("تعذر تحميل أفلام المناسبة")
            val all = pages.filterNotNull().flatten()
                .filter { !it.isUnreleased() && it.posterUrl.isNotBlank() }
                .distinctBy { it.id }
            SeasonalEvents.dailyOrder(all, event.id, day).also { list ->
                seasonalPools.keys.removeAll { it.startsWith("${event.id}@") }
                seasonalPools[poolKey] = list
            }
        }
        pool.drop((page - 1) * SEASONAL_PAGE_SIZE).take(SEASONAL_PAGE_SIZE)
    }

    /** «جوائز الأوسكار»: Best Picture winners, newest first (looked up by title + year). */
    private suspend fun fetchOscarWinners(page: Int): List<ApixItem> = kotlinx.coroutines.coroutineScope {
        val perPage = 12
        val slice = OSCAR_BEST_PICTURE.drop((page - 1) * perPage).take(perPage)
        if (slice.isEmpty()) return@coroutineScope emptyList()
        slice.map { (title, year) ->
            async(kotlinx.coroutines.Dispatchers.IO) {
                val id = firstMovieIdByTitle(title, year) ?: return@async null
                val detail = tmdbCall("", "/3/movie/$id") ?: return@async null
                mapTmdb(JSONArray().put(detail), ApixKind.MOVIE, "studio_oscar_movie").firstOrNull()
                    ?.copy(subtitle = "فائز بأوسكار أفضل فيلم", studioId = "oscar")
            }
        }.mapNotNull { it.await() }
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
        val officialNames = mapOf(
            "anime_popular" to "مسلسلات أنمي",
            "anime_movies" to "أفلام أنمي",
            "anime_foreign" to "مسلسلات أنيميشن",
        )
        return copy(
            sections = sections.map { section ->
                val filteredItems = if (section.kind == ApixKind.ANIME) {
                    section.items
                } else {
                    section.items.filterNot { it.isTimdpAnime() }
                }
                section.copy(
                    title = officialNames[section.id] ?: section.title,
                    items = filteredItems.distinctBy { it.id },
                )
            }.filter { it.items.isNotEmpty() }.distinctBy { it.id },
            upcoming = upcoming,
            featuredIds = featuredIds,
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
            if (isBlockedContent(o)) return@mapNotNull null
            if (kind != ApixKind.ANIME && isTimdpAnime(o)) return@mapNotNull null
            val originalTitle = o.optString("original_title").ifBlank { o.optString("original_name") }
            val origLang = o.optString("original_language")
            val hasAnimationGenre = o.optJSONArray("genre_ids")?.let { a ->
                (0 until a.length()).any { a.optInt(it) == 16 }
            } ?: o.optJSONArray("genres")?.let { a ->
                (0 until a.length()).any { a.optJSONObject(it)?.optInt("id") == 16 }
            } ?: false
            val isMovie = prefix.contains("movie", ignoreCase = true) || o.has("title")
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
                originalTitle = originalTitle,
                originalLanguage = origLang,
                subtitle = when (kind) {
                    ApixKind.MOVIE -> "فيلم"
                    ApixKind.SERIES -> "مسلسل"
                    ApixKind.ANIME -> if (isMovie) "فيلم أنمي" else "مسلسل أنمي"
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
                    if (hasAnimationGenre) add("animation")
                    if (isMovie) add("movie")
                },
                releaseDate = date,
            )
        }
    }

    /**
     * "الأشهر" lists show what is new AND popular right now instead of all-time hits:
     * movies released in the last 12 months, series with episodes airing in the last 4 months.
     * Lists with their own date window or another sort order are left as they are.
     */
    private fun freshPopularPath(path: String, sort: ApixSort): String {
        if (sort != ApixSort.POPULAR || !path.contains("sort_by=popularity.desc")) return path
        if (path.contains("release_date.") || path.contains("air_date.")) return path
        val today = ReleaseDates.today()
        val window = if (path.startsWith("/3/discover/movie"))
            "&primary_release_date.gte=${ReleaseDates.addDays(-365)}&primary_release_date.lte=$today"
        else "&air_date.gte=${ReleaseDates.addDays(-120)}&air_date.lte=$today"
        return path.replace(Regex("vote_count\\.gte=\\d+"), "vote_count.gte=5") + window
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
            ApixSectionCategory.ANIME_MOVIES -> "/3/discover/movie?with_genres=16&with_original_language=ja|ko&sort_by=popularity.desc&vote_count.gte=10&without_genres=$BLOCKED_GENRES"
            ApixSectionCategory.ANIME_POPULAR -> "/3/discover/tv?with_genres=16&with_original_language=ja|ko&sort_by=popularity.desc&vote_count.gte=10&without_genres=$BLOCKED_GENRES"
            ApixSectionCategory.ANIME_TOP_RATED -> "/3/discover/tv?with_genres=16&with_original_language=ja|ko&sort_by=vote_average.desc&vote_count.gte=100&without_genres=$BLOCKED_GENRES"
            ApixSectionCategory.ANIME_FOREIGN -> "/3/discover/tv?with_genres=16&without_original_language=ja,ko,zh&sort_by=popularity.desc&vote_count.gte=10&without_genres=$BLOCKED_GENRES"
            ApixSectionCategory.ANIME_JAPANESE -> "/3/discover/tv?with_genres=16&with_original_language=ja&sort_by=popularity.desc&vote_count.gte=10&without_genres=$BLOCKED_GENRES"
            ApixSectionCategory.ANIME_KOREAN -> "/3/discover/tv?with_genres=16&with_original_language=ko&sort_by=popularity.desc&vote_count.gte=10&without_genres=$BLOCKED_GENRES"
            ApixSectionCategory.MOVIE_COLLECTIONS -> return fetchCollectionMetadata(token, FAMOUS_COLLECTIONS)
            ApixSectionCategory.UPCOMING_MOVIES -> "/3/discover/movie?primary_release_date.gte=${upcomingStart()}&primary_release_date.lte=${upcomingEnd()}&without_genres=$BLOCKED_GENRES"
            ApixSectionCategory.UPCOMING_SERIES -> "/3/discover/tv?first_air_date.gte=${upcomingStart()}&first_air_date.lte=${upcomingEnd()}&without_genres=$BLOCKED_GENRES,16"
            ApixSectionCategory.UPCOMING_ANIME -> "/3/discover/tv?with_genres=16&with_original_language=ja|ko&first_air_date.gte=${upcomingStart()}&first_air_date.lte=${upcomingEnd()}&without_genres=$BLOCKED_GENRES"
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
        val json = tmdbCall(token, BrowseRules.orderedPath(freshPopularPath(path, sort), sort, page)) ?: error("تعذر تحميل المحتوى")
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
    private fun upcomingEnd(): String = ReleaseDates.addDays(180)

    private fun fetchAnimeSections(token: String): List<ApixSection> = buildList {
        val movies = fetchTmdbSection(token, ApixSectionCategory.ANIME_MOVIES, 1)
        if (movies.isNotEmpty()) add(ApixSection(ApixSectionCategory.ANIME_MOVIES.key, "أفلام أنمي", ApixKind.ANIME, movies))

        val series = fetchTmdbSection(token, ApixSectionCategory.ANIME_POPULAR, 1)
        if (series.isNotEmpty()) add(ApixSection(ApixSectionCategory.ANIME_POPULAR.key, "مسلسلات أنمي", ApixKind.ANIME, series))

        val foreign = fetchTmdbSection(token, ApixSectionCategory.ANIME_FOREIGN, 1)
        if (foreign.isNotEmpty()) add(ApixSection(ApixSectionCategory.ANIME_FOREIGN.key, "مسلسلات أنيميشن", ApixKind.ANIME, foreign))

        val upcoming = fetchTmdbSection(token, ApixSectionCategory.UPCOMING_ANIME, 1)
        if (upcoming.isNotEmpty()) add(ApixSection(ApixSectionCategory.UPCOMING_ANIME.key, "سينزل قريباً", ApixKind.ANIME, upcoming))
    }

    private fun fetchTmdbSections(token: String, page: Int): List<ApixSection> = buildList {
        val categories = listOf(
            ApixSectionCategory.MOVIES_FOREIGN, ApixSectionCategory.MOVIES_ANIMATION, ApixSectionCategory.MOVIES_KOREAN, ApixSectionCategory.MOVIES_ARABIC,
            ApixSectionCategory.SERIES_ARABIC, ApixSectionCategory.SERIES_FOREIGN, ApixSectionCategory.SERIES_KOREAN,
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

        return timpdItems
    }

    /** Splits a /search/multi payload into movie / series / anime items completely via TMDB. */
    private fun collectSearchItems(root: JSONObject?): List<ApixItem> {
        val arr = root?.optJSONArray("results") ?: return emptyList()
        val movies = JSONArray()
        val series = JSONArray()
        val animeMovies = JSONArray()
        val animeTv = JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (isBlockedContent(o)) continue
            val mediaType = o.optString("media_type")
            if (isTimdpAnime(o)) {
                if (mediaType == "movie") animeMovies.put(o) else animeTv.put(o)
            } else {
                when (mediaType) {
                    "movie" -> movies.put(o)
                    "tv" -> series.put(o)
                }
            }
        }
        return mapTmdb(movies, ApixKind.MOVIE, "movie") +
            mapTmdb(series, ApixKind.SERIES, "series") +
            mapTmdb(animeMovies, ApixKind.ANIME, "anime_movie") +
            mapTmdb(animeTv, ApixKind.ANIME, "anime_tv")
    }

    /** Loads seasons + episodes for a TIMPD series/anime item. */
    suspend fun fetchSeasons(item: ApixItem, catalog: ApixCatalog): List<ApixSeason> {
        if (item.kind == ApixKind.MOVIE || item.isAnimeMovie()) return emptyList()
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
    private fun cinemaOsSubtitle(sub: CinemaOsWebViewExtractor.Subtitle): SubtitleData {
        val code = when (sub.language) {
            "العربية" -> "ar"
            "English" -> "en"
            else -> if (sub.language.lowercase(java.util.Locale.ROOT).startsWith("ar")) "ar" else "en"
        }
        return SubtitleData(
            originalName = sub.name,
            languageCode = code,
            url = sub.url,
            headers = sub.headers,
            source = "internal",
            origin = SubtitleOrigin.URL,
        )
    }

    suspend fun resolvePlaybackStreaming(
        item: ApixItem, season: Int? = null, episode: Int? = null,
        onLink: (ExtractorLink) -> Unit, onSubRaw: (SubtitleData) -> Unit,
        onProgress: (String) -> Unit = {},
        cinemaOsActivity: Activity? = null,
    ) = kotlinx.coroutines.coroutineScope {
        // Every subtitle from every engine passes here, so the SubDL/Wyzie fallback knows
        // whether an Arabic track already reached the player.
        val arabicDelivered = java.util.concurrent.atomic.AtomicBoolean(false)
        val onSub: (SubtitleData) -> Unit = { sub ->
            if (SubtitleApiFallback.isArabic(sub)) arabicDelivered.set(true)
            onSubRaw(sub)
        }
        val isAnime = item.kind == ApixKind.ANIME || item.isAnime() || item.isAniList() || item.aniListId > 0
        var subtitleAniListId = item.aniListId.takeIf { it > 0 } ?: 0
        var subtitleAniListEpisode = episode?.takeIf { it > 0 } ?: 1
        var subtitleAbsoluteEpisode: Int? = null
        if (isAnime) {
            onProgress("جلب مصادر الأنمي...")
            val targetEp = episode ?: 1
            val targetSeasonNum = season ?: 1
            val isMovie = item.isAnimeMovie() || item.kind == ApixKind.MOVIE

            val searchTitle = item.originalTitle.ifBlank { item.title }
            var engTitle = ""
            var nativeTitle = item.originalTitle
            // AniList-only records use ids such as "anilist_16498". That suffix is an AniList
            // id, NOT a TMDB id; treating it as TMDB silently breaks every downstream subtitle lookup.
            val tmdbId = item.tmdbId.takeIf { it > 0 }
                ?: if (item.isAniList()) 0 else item.id.substringAfterLast(':').substringAfterLast('_').toIntOrNull() ?: 0

            val altTitles = mutableListOf<String>()
            val tmdbSeasons = mutableListOf<com.apix.app.ui.Home.Movies.data.anime.AnimeEpisodeMapper.TmdbSeason>()
            var tmdbOverview = ""
            var tmdbRating = 0.0
            var tmdbYear = item.year
            if (tmdbId > 0) {
                val path = if (isMovie) "/3/movie/$tmdbId" else "/3/tv/$tmdbId"
                val altPathAsync = if (isMovie) "/3/movie/$tmdbId/alternative_titles" else "/3/tv/$tmdbId/alternative_titles"
                // Both TMDB reads run in parallel to keep the time before the first frame short.
                val altJob = async(Dispatchers.IO) { tmdbCall(tmdbToken(), altPathAsync) }
                val tmdbMeta = withContext(Dispatchers.IO) { tmdbCall(tmdbToken(), path, language = "en-US") }
                if (tmdbMeta != null) {
                    engTitle = tmdbMeta.optString("name").ifBlank { tmdbMeta.optString("title") }
                    val orig = tmdbMeta.optString("original_name").ifBlank { tmdbMeta.optString("original_title") }
                    if (orig.isNotBlank()) nativeTitle = orig
                    tmdbOverview = tmdbMeta.optString("overview")
                    tmdbRating = tmdbMeta.optDouble("vote_average", 0.0).takeIf { !it.isNaN() } ?: 0.0
                    tmdbMeta.optString("first_air_date").ifBlank { tmdbMeta.optString("release_date") }
                        .take(4).takeIf { it.length == 4 }?.let { tmdbYear = it }
                    tmdbMeta.optJSONArray("seasons")?.let { arr ->
                        for (i in 0 until arr.length()) {
                            val so = arr.optJSONObject(i) ?: continue
                            tmdbSeasons += com.apix.app.ui.Home.Movies.data.anime.AnimeEpisodeMapper.TmdbSeason(
                                so.optInt("season_number"), so.optInt("episode_count"),
                            )
                        }
                    }
                }
                val altMeta = altJob.await()
                if (altMeta != null) {
                    val titlesArr = altMeta.optJSONArray("titles") ?: altMeta.optJSONArray("results")
                    if (titlesArr != null) {
                        for (i in 0 until titlesArr.length()) {
                            val tObj = titlesArr.optJSONObject(i) ?: continue
                            val t = tObj.optString("title")
                            if (t.isNotBlank()) altTitles.add(t)
                        }
                    }
                }
            }

            // AniList-only catalogue entries already carry the correct AniList id for each sequel
            // season. Use those counts when TMDB season metadata is unavailable.
            val episodeMappingSeasons = tmdbSeasons.ifEmpty {
                item.seasons.map { seasonInfo ->
                    com.apix.app.ui.Home.Movies.data.anime.AnimeEpisodeMapper.TmdbSeason(
                        seasonInfo.number, seasonInfo.episodes.size,
                    )
                }
            }
            val match = com.apix.app.ui.Home.Movies.data.anime.AniListService.matchTmdbToAniList(
                searchTitle = searchTitle,
                englishTitle = engTitle,
                nativeTitle = nativeTitle,
                alternativeTitles = altTitles,
                year = tmdbYear,
                seasonNumber = targetSeasonNum,
                episodeNumber = targetEp,
                isMovie = isMovie,
                tmdbToken = tmdbToken(),
                tmdbSeasons = episodeMappingSeasons,
                overview = tmdbOverview,
                rating = tmdbRating,
            )

            val seasonAniListId = item.seasons.firstOrNull { it.number == targetSeasonNum }
                ?.aniListId?.takeIf { it > 0 } ?: 0
            // An AniList catalogue represents sequels as their own AniList entries. Searching
            // the root entry with a sequel's local episode number returns the wrong episode.
            val useSeasonAniList = item.isAniList() && seasonAniListId > 0
            val targetAniListId = if (useSeasonAniList) seasonAniListId
                else match?.aniListId ?: item.aniListId.takeIf { it > 0 } ?: 0
            val resolvedEp = if (useSeasonAniList) targetEp else match?.episodeNumber ?: targetEp

            // Both the local episode and the cross-season absolute number are retained. Wyzie
            // uses the AniList entry + its local episode; SubDL/Workers can try S01E<absolute>.
            val animeAbsolute = com.apix.app.ui.Home.Movies.data.anime.AnimeEpisodeMapper
                .absoluteEpisode(episodeMappingSeasons, targetSeasonNum, targetEp)
            subtitleAniListId = targetAniListId
            subtitleAniListEpisode = resolvedEp
            subtitleAbsoluteEpisode = animeAbsolute.takeIf { !isMovie && it > 0 }
            // AniList-only items (no TIMPD id) used to get no internal subtitles at all; their
            // TMDB id is now looked up by title, in the background, for subtitles only.
            val animeEmbedsDone = kotlinx.coroutines.CompletableDeferred<Unit>()
            if (targetAniListId > 0) launch(Dispatchers.IO) {
                val subTmdb = tmdbId.takeIf { it > 0 }
                    ?: runCatching { findAnimeTmdbId(item, engTitle, isMovie) }.getOrDefault(0)
                // Anime SERIES use their own staged subtitle lookup: TMDB first, then IMDb
                // numbering, then AniList numbering, for the free engines and the paid APIs alike.
                // Anime movies keep the normal lookup, which already works for them.
                val seriesIdentity = if (isMovie) null else runCatching {
                    SubtitleProviderEngine.AnimeSeriesIdentity(
                        tmdbId = subTmdb,
                        imdbId = subtitleImdbId(item, subTmdb, isMovieItem = false),
                        tmdbSeason = targetSeasonNum,
                        tmdbEpisode = targetEp,
                        absoluteEpisode = animeAbsolute.takeIf { it > 0 },
                        aniListId = targetAniListId,
                        aniListSeason = runCatching {
                            com.apix.app.ui.Home.Movies.data.anime.AniListService.seasonIndexInChain(targetAniListId)
                        }.getOrNull(),
                        aniListEpisode = resolvedEp.takeIf { it > 0 },
                    )
                }.getOrNull()
                // Remembered for the 3-second Arabic safety check that runs after playback starts.
                arabicRescuePlan = ArabicRescuePlan(
                    key = arabicRescueKey(item, season, episode),
                    item = item.copy(tmdbId = subTmdb),
                    tmdbId = subTmdb,
                    imdbId = item.imdbId,
                    isMovie = isMovie,
                    season = if (isMovie) null else targetSeasonNum,
                    episode = if (isMovie) null else targetEp,
                    title = engTitle.ifBlank { item.originalTitle.ifBlank { item.title } },
                    year = tmdbYear,
                    isAnime = !isMovie,
                    aniListId = targetAniListId,
                    aniListEpisode = if (isMovie) null else resolvedEp,
                    absoluteEpisode = if (isMovie) null else animeAbsolute.takeIf { it > 0 },
                    seriesIdentity = seriesIdentity,
                )
                if (seriesIdentity != null) {
                    Log.i(TAG, "Anime series subtitle identity: tmdb=${seriesIdentity.tmdbId}, imdb=${seriesIdentity.imdbId}, S${seriesIdentity.tmdbSeason}E${seriesIdentity.tmdbEpisode}, absolute=${seriesIdentity.absoluteEpisode}, aniList=${seriesIdentity.aniListId} S${seriesIdentity.aniListSeason}E${seriesIdentity.aniListEpisode}")
                }
                // Internal engines and the anime embeds run side by side; the API fallback starts
                // as soon as both finished without Arabic.
                val internalDone = kotlinx.coroutines.CompletableDeferred<Unit>()
                launch(Dispatchers.IO) { try {
                if (seriesIdentity != null) {
                    withTimeoutOrNull(70_000L) {
                        SubtitleProviderEngine.resolveAnimeSeriesStaged(subtitleSettings(), seriesIdentity) { _, found ->
                            found.forEach(onSub)
                        }
                    }
                } else if (subTmdb > 0) {
                    val subs = runCatching {
                        withTimeoutOrNull(15_000L) {
                            resolveSubtitles(
                                item.copy(tmdbId = subTmdb),
                                if (isMovie) null else targetSeasonNum,
                                if (isMovie) null else targetEp,
                                absoluteEpisode = if (isMovie) null else animeAbsolute,
                                aniListId = if (isMovie) 0 else targetAniListId,
                                aniListEpisode = if (isMovie) null else resolvedEp,
                            )
                        }.orEmpty()
                    }.getOrDefault(emptyList())
                    subs.forEach(onSub)
                }
                } catch (e: CancellationException) { throw e
                } catch (e: Exception) { Log.w(TAG, "anime subtitle lookup failed: ${e.message}")
                } finally { internalDone.complete(Unit) } }
                // The anime embeds deliver their own Arabic/English tracks; wait for them and the
                // internal engines before deciding that no Arabic subtitle exists.
                // The staged free lookup keeps running in the background and still delivers late
                // tracks; the paid APIs no longer wait the whole 70 s for it (iOS does not either).
                withTimeoutOrNull(if (seriesIdentity != null) 20_000L else 15_000L) {
                    while (!arabicDelivered.get() && !internalDone.isCompleted) delay(300L)
                }
                // The embeds may still bring their own Arabic track; give them a short grace
                // period only, so the paid APIs are not held back by a slow embed server.
                withTimeoutOrNull(8_000L) {
                    while (!arabicDelivered.get() && !animeEmbedsDone.isCompleted) delay(300L)
                }
                if (seriesIdentity != null) {
                    runAnimeSeriesApiFallbackStaged(
                        arabicDelivered = arabicDelivered,
                        identity = seriesIdentity,
                        title = engTitle.ifBlank { item.originalTitle.ifBlank { item.title } },
                        year = tmdbYear,
                        onSub = onSub,
                    )
                } else runSubtitleApiFallback(
                    arabicDelivered = arabicDelivered,
                    tmdbId = subTmdb,
                    imdbId = item.imdbId,
                    isMovie = isMovie,
                    season = if (isMovie) null else targetSeasonNum,
                    episode = if (isMovie) null else targetEp,
                    title = engTitle.ifBlank { item.originalTitle.ifBlank { item.title } },
                    year = tmdbYear,
                    isAnime = !isMovie,
                    aniListId = targetAniListId,
                    aniListEpisode = if (isMovie) null else resolvedEp,
                    absoluteEpisode = if (isMovie) null else animeAbsolute,
                    onSub = onSub,
                )
            }

            if (targetAniListId > 0) {
                val cfg = gateway.refreshConfigIfStale()
                // CinemaOS is the one source shared by movies, series AND anime. It runs beside the
                // two anime sources and uses the TIMPD/TMDB id with TMDB season/episode numbering.
                if (cfg.enabled && cfg.cinemaOsEnabled && tmdbId > 0) launch {
                    try {
                        CinemaOsWebViewExtractor.resolve(
                            context = cinemaOsActivity ?: context,
                            item = item.copy(tmdbId = tmdbId),
                            season = if (isMovie) null else targetSeasonNum,
                            episode = if (isMovie) null else targetEp,
                            onLink = onLink,
                            onProgress = onProgress,
                            onSubtitle = { sub -> onSub(cinemaOsSubtitle(sub)) },
                        )
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) { Log.w(TAG, "CinemaOS anime resolution failed", e) }
                }
                try {
                    com.apix.app.ui.Home.Movies.data.anime.AnimePlaybackManager.resolveAnimeStreams(
                        context = context,
                        aniListId = targetAniListId,
                        episode = resolvedEp,
                        config = cfg,
                        onStreamAvailable = onLink,
                        onSubtitleAvailable = onSub
                    )
                } finally {
                    animeEmbedsDone.complete(Unit)
                }
                return@coroutineScope
            }
        }
        val tmdb = item.tmdbId.takeIf { it > 0 }
            ?: if (item.isAniList()) 0 else item.id.substringAfterLast(':').substringAfterLast('_').toIntOrNull() ?: 0
        val movieLike = item.kind == ApixKind.MOVIE || item.isAnimeMovie()
        val seenSubtitles = Collections.synchronizedSet(mutableSetOf<String>())

        // 1. Resolve internal & worker subtitles first before launching video playback
        onProgress("جلب الترجمات...")
        val preloadedSubs = runCatching {
            withTimeoutOrNull(4000L) {
                resolveSubtitles(
                    item.copy(tmdbId = tmdb), season, episode,
                    absoluteEpisode = if (isAnime && !movieLike) subtitleAbsoluteEpisode else null,
                    aniListId = if (isAnime && !movieLike) subtitleAniListId else 0,
                    aniListEpisode = if (isAnime && !movieLike) subtitleAniListEpisode else null,
                )
            }.orEmpty()
        }.getOrDefault(emptyList())

        preloadedSubs.forEach { sub ->
            if (seenSubtitles.add("${sub.languageCode}|${sub.url}")) {
                onSub(sub)
            }
        }

        arabicRescuePlan = ArabicRescuePlan(
            key = arabicRescueKey(item, season, episode),
            item = item.copy(tmdbId = tmdb),
            tmdbId = tmdb,
            imdbId = item.imdbId,
            isMovie = movieLike,
            season = if (movieLike) null else (season ?: 1),
            episode = if (movieLike) null else (episode ?: 1),
            title = item.originalTitle.ifBlank { item.title },
            year = item.year,
            isAnime = isAnime && !movieLike,
            aniListId = if (isAnime && !movieLike) subtitleAniListId else 0,
            aniListEpisode = if (isAnime && !movieLike) subtitleAniListEpisode else null,
            absoluteEpisode = if (isAnime && !movieLike) subtitleAbsoluteEpisode else null,
            seriesIdentity = null,
        )
        // SubDL/Wyzie only when no Arabic came from the normal engines. VixSrc and CinemaOS
        // also carry subtitles, so give them a short window first. Never blocks the video.
        if (!arabicDelivered.get()) launch(Dispatchers.IO) {
            withTimeoutOrNull(8_000L) {
                while (!arabicDelivered.get()) delay(400L)
            }
            runSubtitleApiFallback(
                arabicDelivered = arabicDelivered,
                tmdbId = tmdb,
                imdbId = item.imdbId,
                isMovie = movieLike,
                season = if (movieLike) null else (season ?: 1),
                episode = if (movieLike) null else (episode ?: 1),
                title = item.originalTitle.ifBlank { item.title },
                year = item.year,
                isAnime = isAnime && !movieLike,
                aniListId = if (isAnime && !movieLike) subtitleAniListId else 0,
                aniListEpisode = if (isAnime && !movieLike) subtitleAniListEpisode else null,
                absoluteEpisode = if (isAnime && !movieLike) subtitleAbsoluteEpisode else null,
                onSub = onSub,
            )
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

        // One attempt at a time per primary engine: the retry starts only after the previous
        // attempt has finished without producing a link (never in parallel with it), at most once,
        // and is cancelled with this scope when playback is closed.
        val primaryAttempts = 2
        val emitVixSrc: (ExtractorLink) -> Unit = { link ->
            vixsrcSucceeded.set(true)
            emit(newExtractorLink("سيرفر الأساسي 2", "Auto", link.url, link.type) {
                sourceId = "vixsrc_server2"
                quality = 0; referer = link.referer; headers = link.headers
            })
        }
        val onVixSrcSub: (SubtitleData) -> Unit = { sub ->
            val lang = sub.languageCode?.lowercase(java.util.Locale.ROOT) ?: ""
            if (lang in setOf("ar", "en")) {
                val s = sub.copy(source = "internal")
                if (seenSubtitles.add("${s.languageCode}|${s.url}")) {
                    onSub(s)
                }
            }
        }
        if (config.enabled && config.vidyEnabled && (tmdb > 0 || item.aniListId > 0)) launch {
            for (attempt in 1..primaryAttempts) {
                try {
                    VidyStreamExtractor.resolve(context, item.copy(tmdbId = tmdb), season, episode, {
                        vidySucceeded.set(true)
                        emit(it)
                    }, onProgress)
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { Log.w(TAG, "Vidy attempt $attempt failed: ${e.javaClass.simpleName}: ${e.message}") }
                if (vidySucceeded.get()) break
                if (attempt < primaryAttempts) { Log.i(TAG, "Retrying Vidy after a failed attempt"); delay(1_500L) }
            }
        }
        if (config.enabled && config.vixsrcEnabled && tmdb > 0) launch {
            for (attempt in 1..primaryAttempts) {
                try {
                    VixSrcResolver.resolve(context, tmdb, item.kind == ApixKind.MOVIE,
                        season, episode, emitVixSrc, onVixSrcSub)
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { Log.w(TAG, "VixSrc attempt $attempt failed", e) }
                if (vixsrcSucceeded.get()) break
                if (attempt < primaryAttempts) { Log.i(TAG, "Retrying VixSrc after a failed attempt"); delay(1_500L) }
            }
        }
        val isMovie = item.kind == ApixKind.MOVIE && season == null && episode == null
        val isEpisode = item.kind != ApixKind.MOVIE && season != null && episode != null
        // VidQueen — main source 3 (movies and series episodes only, never anime).
        if (config.enabled && !isAnime && (isMovie || isEpisode) && tmdb > 0) launch {
            try {
                VidQueenWebViewExtractor.resolve(
                    context = cinemaOsActivity ?: context,
                    tmdbId = tmdb,
                    season = if (isEpisode) season else null,
                    episode = if (isEpisode) episode else null,
                    onLink = emit,
                    onSubtitle = { sub ->
                        // Dedupe by the real file URL only: Arabic, Arabic2, Arabic3… all stay.
                        if (seenSubtitles.add("${sub.languageCode}|${sub.url}")) onSub(sub)
                    },
                    onProgress = onProgress,
                )
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { Log.w(TAG, "VidQueen resolution failed: ${e.javaClass.simpleName}") }
        }
        if (config.enabled && config.cinemaOsEnabled && (isMovie || isEpisode) && tmdb > 0) launch {
            try {
                CinemaOsWebViewExtractor.resolve(
                    context = cinemaOsActivity ?: context,
                    item = item.copy(tmdbId = tmdb),
                    season = season,
                    episode = episode,
                    onLink = emit,
                    onProgress = onProgress,
                    onSubtitle = { sub ->
                        val s = cinemaOsSubtitle(sub)
                        if (seenSubtitles.add("${s.languageCode}|${s.url}")) {
                            onSub(s)
                        }
                    },
                    // Movies/series: CinemaOS is main source 4 (anime keeps its own labels).
                    serverLabel = { n ->
                        when {
                            isAnime -> "مصدر سيرفري $n"
                            n <= 1 -> "سيرفر الأساسي 4"
                            else -> "سيرفر الأساسي 4 - $n"
                        }
                    },
                )
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { Log.w(TAG, "CinemaOS resolution failed", e) }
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

    /**
     * SubDL + Wyzie fallback. Does nothing when an Arabic subtitle was already delivered or
     * when the panel enabled neither source. Keys never reach the app: the gateway calls
     * the providers and returns at most two subtitles per language per source.
     */
    private suspend fun runSubtitleApiFallback(
        arabicDelivered: java.util.concurrent.atomic.AtomicBoolean,
        tmdbId: Int,
        imdbId: String?,
        isMovie: Boolean,
        season: Int?,
        episode: Int?,
        title: String,
        year: String,
        isAnime: Boolean = false,
        aniListId: Int = 0,
        aniListEpisode: Int? = null,
        absoluteEpisode: Int? = null,
        onSub: (SubtitleData) -> Unit,
    ) {
        if (arabicDelivered.get()) {
            Log.i(TAG, "API subtitle fallback skipped: an Arabic track was already emitted")
            return
        }
        val apiSources = runCatching { gateway.refreshConfigIfStale().subtitleApiSources }.getOrNull()
        if (apiSources?.anyEnabled() != true) {
            Log.i(TAG, "API subtitle fallback skipped: no enabled API source with a key")
            return
        }
        Log.i(TAG, "Calling subtitle APIs: anime=$isAnime, aniList=${aniListId > 0}, S${season ?: 0}E${episode ?: 0}, absolute=${absoluteEpisode ?: 0}")
        val subs = runCatching {
            // The gateway may need ~20 s for anime (AniList + catalogue + absolute numbering),
            // then each file is downloaded once; 25 s used to cut it off before any reply.
            withTimeoutOrNull(50_000L) {
                SubtitleApiFallback.fetch(
                    context,
                    SubtitleApiFallback.Request(
                        tmdbId = tmdbId,
                        imdbId = imdbId?.takeIf { SubtitleLookupRules.isImdb(it) },
                        isMovie = isMovie,
                        season = season,
                        episode = episode,
                        title = title,
                        year = year.take(4),
                        isAnime = isAnime,
                        aniListId = aniListId,
                        aniListEpisode = aniListEpisode,
                        absoluteEpisode = absoluteEpisode,
                    ),
                ) { body -> gateway.post(body, readTimeoutMs = 40_000) }
            }.orEmpty()
        }.onFailure { Log.w(TAG, "Subtitle API fallback failed: ${it.javaClass.simpleName}: ${it.message}") }
            .getOrDefault(emptyList())
        Log.i(TAG, "Subtitle APIs materialized ${subs.size} tracks; Arabic=${subs.count(SubtitleApiFallback::isArabic)}")
        // Arabic first so the player picks it automatically.
        subs.sortedByDescending { SubtitleApiFallback.isArabic(it) }.forEach(onSub)
    }

    /**
     * Paid subtitle APIs (Wyzie/SubDL) for anime SERIES, in the same order as the free engines:
     * AniList identity + AniList episode first (the numbers the anime players use), then TMDB
     * identity + numbering, then IMDb identity + IMDb numbering. Stops at the first Arabic.
     */
    private suspend fun runAnimeSeriesApiFallbackStaged(
        arabicDelivered: java.util.concurrent.atomic.AtomicBoolean,
        identity: SubtitleProviderEngine.AnimeSeriesIdentity,
        title: String,
        year: String,
        onSub: (SubtitleData) -> Unit,
    ) {
        if (arabicDelivered.get()) {
            Log.i(TAG, "Anime API subtitles skipped: an Arabic track was already emitted")
            return
        }
        val apiSources = runCatching { gateway.refreshConfigIfStale().subtitleApiSources }.getOrNull()
        if (apiSources?.anyEnabled() != true) {
            Log.i(TAG, "Anime API subtitles skipped: no enabled API source with a key")
            return
        }
        val imdb = identity.imdbId.takeIf { SubtitleLookupRules.isImdb(it) }
        val imdbNumbering = imdb?.let {
            SubtitleProviderEngine.imdbNumberingFor(identity) ?: (identity.tmdbSeason to identity.tmdbEpisode)
        }
        val cleanYear = year.take(4)
        val stages = mutableListOf<Pair<String, SubtitleApiFallback.Request>>()
        val aniEp = identity.aniListEpisode?.takeIf { it > 0 }
        // 0) The full identity in one request, byte-for-byte what the iOS app sends (and iOS gets
        // Arabic anime subtitles from the same Wyzie/SubDL keys): TMDB + IMDb + TMDB numbering +
        // AniList id/episode + absolute episode with isAnime=true. The gateway then searches every
        // identity itself. The partial stages below only run when this one finds no Arabic.
        stages += "full" to SubtitleApiFallback.Request(
            tmdbId = identity.tmdbId, imdbId = imdb, isMovie = false,
            season = identity.tmdbSeason, episode = identity.tmdbEpisode,
            title = title, year = cleanYear, isAnime = true,
            aniListId = identity.aniListId, aniListEpisode = aniEp,
            absoluteEpisode = identity.absoluteEpisode?.takeIf { it > 0 },
        )
        // 1) AniList: the same AniList entry + episode the anime players resolved.
        if (identity.aniListId > 0 && aniEp != null) {
            val aniSeason = identity.aniListSeason?.takeIf { it > 0 }
            stages += "anilist" to SubtitleApiFallback.Request(
                tmdbId = 0, imdbId = if (aniSeason != null) imdb else null, isMovie = false,
                season = aniSeason ?: 1, episode = aniEp,
                title = title, year = cleanYear, isAnime = true,
                aniListId = identity.aniListId, aniListEpisode = aniEp,
            )
        }
        if (identity.tmdbId > 0) stages += "tmdb" to SubtitleApiFallback.Request(
            tmdbId = identity.tmdbId, imdbId = null, isMovie = false,
            season = identity.tmdbSeason, episode = identity.tmdbEpisode,
            title = title, year = cleanYear, isAnime = false,
        )
        if (imdb != null && imdbNumbering != null) stages += "imdb" to SubtitleApiFallback.Request(
            tmdbId = 0, imdbId = imdb, isMovie = false,
            season = imdbNumbering.first, episode = imdbNumbering.second,
            title = title, year = cleanYear, isAnime = false,
        )
        for ((name, req) in stages) {
            if (arabicDelivered.get()) return
            Log.i(TAG, "Anime API subtitles stage $name: S${req.season}E${req.episode}")
            val subs = runCatching {
                withTimeoutOrNull(50_000L) {
                    SubtitleApiFallback.fetch(context, req) { body -> gateway.post(body, readTimeoutMs = 40_000) }
                }.orEmpty()
            }.onFailure { if (it is CancellationException) throw it; Log.w(TAG, "Anime API stage $name failed: ${it.message}") }
                .getOrDefault(emptyList())
            val arabic = subs.count(SubtitleApiFallback::isArabic)
            Log.i(TAG, "Anime API subtitles stage $name: ${subs.size} tracks; Arabic=$arabic")
            subs.sortedByDescending { SubtitleApiFallback.isArabic(it) }.forEach(onSub)
            if (arabic > 0) return
        }
    }

    /** Everything the post-start Arabic safety check needs, captured during resolution. */
    private data class ArabicRescuePlan(
        val key: String,
        val item: ApixItem,
        val tmdbId: Int,
        val imdbId: String?,
        val isMovie: Boolean,
        val season: Int?,
        val episode: Int?,
        val title: String,
        val year: String,
        val isAnime: Boolean,
        val aniListId: Int,
        val aniListEpisode: Int?,
        val absoluteEpisode: Int?,
        val seriesIdentity: SubtitleProviderEngine.AnimeSeriesIdentity?,
    )

    @Volatile private var arabicRescuePlan: ArabicRescuePlan? = null

    private fun arabicRescueKey(item: ApixItem, season: Int?, episode: Int?) =
        "${item.id}|${season ?: 0}|${episode ?: 0}"

    /**
     * Safety net, called 3 s after playback started and every check finished, only when the
     * player still has no Arabic subtitle. Runs the free subtitle engines and the paid APIs
     * (Wyzie/SubDL) again in parallel and delivers ARABIC tracks only. Never touches video.
     * Returns how many Arabic tracks were delivered.
     */
    suspend fun rescueArabicSubtitles(
        item: ApixItem, season: Int?, episode: Int?,
        onSub: (SubtitleData) -> Unit,
    ): Int = coroutineScope {
        val plan = arabicRescuePlan?.takeIf { it.key == arabicRescueKey(item, season, episode) }
        if (plan == null) {
            Log.i(TAG, "Arabic safety check: no lookup context for this playback")
            return@coroutineScope 0
        }
        Log.i(TAG, "Arabic safety check: no Arabic after start, searching free engines and subtitle APIs")
        val delivered = java.util.concurrent.atomic.AtomicInteger(0)
        val seen = Collections.synchronizedSet(mutableSetOf<String>())
        val emit: (SubtitleData) -> Unit = { sub ->
            if (SubtitleApiFallback.isArabic(sub) && seen.add(sub.url)) {
                delivered.incrementAndGet()
                onSub(sub)
            }
        }
        val free = async(Dispatchers.IO) {
            try {
                val found = withTimeoutOrNull(45_000L) {
                    val identity = plan.seriesIdentity
                    if (identity != null) {
                        SubtitleProviderEngine.resolveAnimeSeriesStaged(subtitleSettings(), identity) { _, stage ->
                            stage.forEach(emit)
                        }
                    } else resolveSubtitles(
                        plan.item, plan.season, plan.episode,
                        absoluteEpisode = plan.absoluteEpisode,
                        aniListId = plan.aniListId,
                        aniListEpisode = plan.aniListEpisode,
                    )
                }.orEmpty()
                found.forEach(emit)
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) { Log.w(TAG, "Arabic safety check (free engines) failed: ${e.message}") }
        }
        val paid = async(Dispatchers.IO) {
            try {
                // A fresh flag: this check runs precisely because the first pass found no Arabic.
                val notYet = java.util.concurrent.atomic.AtomicBoolean(false)
                val identity = plan.seriesIdentity
                if (identity != null) runAnimeSeriesApiFallbackStaged(
                    arabicDelivered = notYet, identity = identity,
                    title = plan.title, year = plan.year, onSub = emit,
                ) else runSubtitleApiFallback(
                    arabicDelivered = notYet,
                    tmdbId = plan.tmdbId,
                    imdbId = plan.imdbId,
                    isMovie = plan.isMovie,
                    season = plan.season,
                    episode = plan.episode,
                    title = plan.title,
                    year = plan.year,
                    isAnime = plan.isAnime,
                    aniListId = plan.aniListId,
                    aniListEpisode = plan.aniListEpisode,
                    absoluteEpisode = plan.absoluteEpisode,
                    onSub = emit,
                )
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) { Log.w(TAG, "Arabic safety check (APIs) failed: ${e.message}") }
        }
        free.await(); paid.await()
        Log.i(TAG, "Arabic safety check delivered ${delivered.get()} Arabic tracks")
        delivered.get()
    }

    /** TMDB id of an AniList-only anime, for subtitle lookups only (never for streams). */
    private fun findAnimeTmdbId(item: ApixItem, englishTitle: String, isMovie: Boolean): Int {
        val wanted = if (isMovie) "movie" else "tv"
        val titles = listOf(englishTitle, item.originalTitle, item.title)
            .map { it.trim() }.filter { it.length >= 2 }.distinct().take(2)
        for (t in titles) {
            val q = java.net.URLEncoder.encode(t, "UTF-8")
            val json = tmdbCall("", "/3/search/multi?query=$q&page=1", language = "en-US") ?: continue
            val results = json.optJSONArray("results") ?: continue
            var best = 0
            for (i in 0 until results.length()) {
                val o = results.optJSONObject(i) ?: continue
                if (o.optString("media_type") != wanted) continue
                val animated = o.optJSONArray("genre_ids")?.let { a -> (0 until a.length()).any { a.optInt(it) == 16 } } ?: false
                if (!animated) continue
                val y = o.optString("release_date").ifBlank { o.optString("first_air_date") }.take(4)
                val id = o.optInt("id")
                if (id <= 0) continue
                if (item.year.isNotBlank() && y == item.year.take(4)) return id
                if (best == 0) best = id
            }
            if (best > 0) return best
        }
        return 0
    }

    /** IMDb id used for subtitle lookups: the item's own, else TMDB external_ids. */
    private fun subtitleImdbId(item: ApixItem, tmdb: Int, isMovieItem: Boolean): String {
        val own = item.imdbId.takeIf { SubtitleLookupRules.isImdb(it) }.orEmpty()
        if (own.isNotBlank() || tmdb <= 0) return own
        val extPath = if (isMovieItem) "/3/movie/$tmdb/external_ids" else "/3/tv/$tmdb/external_ids"
        val fetched = tmdbCall("", extPath)?.optString("imdb_id").orEmpty()
        return if (SubtitleLookupRules.isImdb(fetched)) fetched else ""
    }

    /** Subtitle engine settings from the panel, normalized. */
    private fun subtitleSettings(): com.apix.app.ui.Home.Movies.engine.SubtitleEnginesConfig {
        // Gson may leave nested objects null for partial/old panel JSON; normalize safely.
        val rawSubs = (gateway.refreshConfigIfStale().subtitleEngines as com.apix.app.ui.Home.Movies.engine.SubtitleEnginesConfig?)
            ?: com.apix.app.ui.Home.Movies.engine.SubtitleEnginesConfig()
        val rawWorker = (rawSubs.worker as com.apix.app.ui.Home.Movies.engine.SubtitleWorkerConfig?)
            ?: com.apix.app.ui.Home.Movies.engine.SubtitleWorkerConfig()
        return com.apix.app.ui.Home.Movies.engine.SubtitleEnginesConfig(
            internalEngine = (rawSubs.internalEngine as com.apix.app.ui.Home.Movies.engine.SubtitleInternalConfig?)
                ?: com.apix.app.ui.Home.Movies.engine.SubtitleInternalConfig(),
            worker = com.apix.app.ui.Home.Movies.engine.SubtitleWorkerConfig(
                enabled = rawWorker.enabled,
                urls = (rawWorker.urls as List<String>?).orEmpty(),
            ),
            requiredLanguages = (rawSubs.requiredLanguages as List<String>?).orEmpty().ifEmpty { listOf("ar", "en") },
            maxPerLanguage = rawSubs.maxPerLanguage.takeIf { it > 0 } ?: 20,
        )
    }

    suspend fun resolveSubtitles(
        item: ApixItem,
        season: Int? = null,
        episode: Int? = null,
        absoluteEpisode: Int? = null,
        aniListId: Int = 0,
        aniListEpisode: Int? = null,
    ): List<SubtitleData> {
        val isMovieItem = item.kind == ApixKind.MOVIE || item.isAnimeMovie()
        val tmdb = item.tmdbId.takeIf { it > 0 }
            ?: if (item.isAniList()) 0 else (item.id.substringAfterLast(':').substringAfterLast('_').toIntOrNull() ?: 0)
        val imdb = subtitleImdbId(item, tmdb, isMovieItem)
        val contentId = imdb.ifBlank { tmdb.takeIf { it > 0 }?.toString().orEmpty() }
        if (contentId.isBlank() && aniListId <= 0) return emptyList()
        val subtitleSettings = subtitleSettings()
        Log.i(TAG, "Resolving subtitles: imdb=$imdb, tmdb=$tmdb, aniList=$aniListId, aniListEpisode=$aniListEpisode, season=$season, episode=$episode, absolute=$absoluteEpisode, internal=${subtitleSettings.internalEngine.enabled}, worker=${subtitleSettings.worker.enabled}, workers=${subtitleSettings.worker.urls.size}")
        return runCatching {
            SubtitleProviderEngine.resolve(
                settings = subtitleSettings,
                imdbId = contentId,
                isMovie = isMovieItem,
                season = if (isMovieItem) null else (season ?: 1),
                episode = if (isMovieItem) null else (episode ?: 1),
                absoluteEpisode = if (isMovieItem) null else absoluteEpisode,
                aniListId = if (isMovieItem) 0 else aniListId,
                aniListEpisode = if (isMovieItem) null else aniListEpisode,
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
        if (entry.id.startsWith("collection:")) {
            val collId = entry.id.removePrefix("collection:")
            val json = tmdbCall(tmdbToken(), "/3/collection/$collId")
            val item = json?.let { collectionFromJson(it, entry) }
                ?: FAMOUS_COLLECTIONS.firstOrNull { it.id == entry.id }
                ?: entry
            favoriteMetadata[entry.id] = item
            return item
        }
        if (entry.id.startsWith("anilist_") || entry.isAniList()) {
            return entry
        }
        val id = entry.tmdbId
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
        val studios = (if (rawStudios.isEmpty() || rawStudios.all { it.id == "tmdb" }) GLOBAL_STUDIOS else rawStudios).withoutRemovedStudios()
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
        private const val SEASONAL_POOL_PAGES = 5
        private const val SEASONAL_PAGE_SIZE = 20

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
private const val KEY_CATALOG = "cache_catalog_v2"
private const val KEY_CACHED_AT = "cache_at"
private const val KEY_TMDB_REFRESH_HISTORY = "tmdb_refresh_history"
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
