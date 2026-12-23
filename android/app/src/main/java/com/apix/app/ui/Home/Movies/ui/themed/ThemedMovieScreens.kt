package com.apix.app.ui.Home.Movies.ui.themed

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.apix.app.theme.ThemedAppScreen
import com.apix.app.theme.int
import com.apix.app.theme.str
import com.apix.app.theme.themeAct
import com.apix.app.ui.Home.Movies.data.*
import com.apix.theme.core.ThemePackage

/**
 * Full-app theme versions of the movies area. Each one reuses exactly the native callbacks
 * and loading of the Classic screen it replaces; only the presentation comes from the theme.
 * The launcher picks these only when the active theme defines that screen.
 */

private typealias Act = (Map<String, Any?>) -> Unit

/** Opens what a theme handed back: a tab, a section/studio/genre/creator/collection, or a work. */
class MoviesNav(
    val state: () -> ApixUiState,
    val onTab: (ApixTab) -> Unit,
    val onOpenItem: (String) -> Unit,
    val onOpenSection: (String) -> Unit,
    val onRegister: (ApixItem) -> Unit,
    val onSearch: () -> Unit,
    val onHistory: () -> Unit,
    val onBack: () -> Unit,
) {
    fun find(id: String): ApixItem? {
        val s = state()
        return s.catalog.itemById(id) ?: s.searchResults.firstOrNull { it.id == id } ?: s.favoriteItems.firstOrNull { it.id == id }
            ?: s.dynamicItems.firstOrNull { it.id == id } ?: s.watchHistory.firstOrNull { it.id == id }?.item
            ?: s.browsePages.values.asSequence().flatMap { it.items.asSequence() }.firstOrNull { it.id == id }
            ?: s.similarItems.values.asSequence().flatten().firstOrNull { it.id == id }
            ?: s.catalog.upcoming.firstOrNull { it.id == id }
    }

    fun openWork(id: String) {
        when {
            id.startsWith("collection:") -> onOpenSection("collection:${id.removePrefix("collection:")}")
            id.startsWith("creator:") -> onOpenSection(id)
            else -> { find(id)?.let(onRegister); onOpenItem(id) }
        }
    }

    fun openSection(id: String) {
        when (id) {
            "tab:home" -> onTab(ApixTab.HOME); "tab:movies" -> onTab(ApixTab.MOVIES); "tab:series" -> onTab(ApixTab.SERIES)
            "tab:anime" -> onTab(ApixTab.ANIME); "tab:favorites" -> onTab(ApixTab.FAVORITES); "tab:settings" -> onTab(ApixTab.SETTINGS)
            else -> onOpenSection(id)
        }
    }

    fun common(): Map<String, Act> = mapOf(
        "navigation.back" to themeAct { _ -> onBack() },
        "nav.openTab" to themeAct { a -> openSection("tab:${a.str("tab")}") },
        "media.open" to themeAct { a -> openWork(a.str("id")) },
        "media.openSection" to themeAct { a -> openSection(a.str("id")) },
        "media.openSearch" to themeAct { _ -> onSearch() },
    )
}

private fun base(state: ApixUiState, tab: ApixTab, extra: Map<String, Any?>): Map<String, Any?> = mapOf(
    "movies" to (mapOf(
        "nav" to MoviesThemeData.tabs(tab),
        "loading" to (state.booting || state.loading),
        "loadingLabel" to state.bootLabel,
        "error" to state.error.orEmpty(),
    ) + extra),
)

// ---------------------------------------------------------------- movies.home

@Composable
fun ThemedMoviesHome(
    pkg: ThemePackage,
    state: ApixUiState,
    nav: MoviesNav,
    onPlay: (ApixItem) -> Unit,
    onFavorite: (String) -> Unit,
    onResumeHistory: (WatchHistoryEntry) -> Unit,
    onRemoveHistory: (WatchHistoryEntry) -> Unit,
    onEnsureBrowse: (String, ApixSort) -> Unit,
) {
    val event = remember { SeasonalEvents.active() }
    val seasonalKey = event?.let { SeasonalEvents.browseKey(it) }
    LaunchedEffect(Unit) {
        onEnsureBrowse(GENRE_ART_KEY, ApixSort.POPULAR)
        onEnsureBrowse(ApixCreators.LIST_KEY, ApixSort.POPULAR)
    }
    LaunchedEffect(seasonalKey) {
        if (seasonalKey != null) while (true) { onEnsureBrowse(seasonalKey, ApixSort.POPULAR); kotlinx.coroutines.delay(5 * 60_000L) }
    }
    val c = state.catalog
    val featured = remember(c) {
        val ok: (ApixItem) -> Boolean = { (it.kind == ApixKind.MOVIE || it.kind == ApixKind.SERIES) && it.originalLanguage !in setOf("ar", "ko") &&
            it.tags.none { t -> t.contains("عربي") } && !it.isUnreleased() && (it.backdropUrl.isNotBlank() || it.posterUrl.isNotBlank()) }
        (c.featuredItems().filter(ok) + c.sectionById("new_movies")?.items.orEmpty().filter(ok) + c.sectionById("new_series")?.items.orEmpty().filter(ok) +
            c.itemsOf(ApixKind.MOVIE).filter(ok)).distinctBy { it.id }.take(10)
    }
    val movies = c.itemsOf(ApixKind.MOVIE).filter { it.originalLanguage !in setOf("ar", "ko") && it.tags.none { t -> t.contains("عربي") } }
    val series = c.sectionById(ApixSectionCategory.SERIES_FOREIGN.key)?.items.orEmpty().ifEmpty { c.itemsOf(ApixKind.SERIES).filter { it.originalLanguage != "ar" } }
    val anime = c.itemsOf(ApixKind.ANIME)
    val upcoming = c.upcoming.filter { "upcoming" in it.tags && it.isUnreleased() }
    val genreArt = state.browsePages[GENRE_ART_KEY]?.items.orEmpty().associate { it.id.removePrefix("genreart:") to it.backdropUrl }
    val creators = state.browsePages[ApixCreators.LIST_KEY]?.items.orEmpty()
    val collections = c.sectionById(ApixSectionCategory.MOVIE_COLLECTIONS.key)?.items.orEmpty().ifEmpty { FAMOUS_COLLECTIONS }
    val seasonalItems = seasonalKey?.let { state.browsePages[it]?.items.orEmpty().filter { i -> i.posterUrl.isNotBlank() } }.orEmpty()
    val hero = MoviesThemeData.items(featured, state)

    val rails = buildList {
        if (seasonalItems.isNotEmpty() && event != null) add(MoviesThemeData.rail("seasonal", event.title, MoviesThemeData.items(seasonalItems, state, 12), seasonalKey))
        add(MoviesThemeData.rail("movies", "أفلام حديثة", MoviesThemeData.items(movies, state, 12), "tab:movies"))
        add(MoviesThemeData.rail("series", "مسلسلات رائعة", MoviesThemeData.items(series, state, 12), "tab:series"))
        add(MoviesThemeData.rail("anime", "أنمي مختار", MoviesThemeData.items(anime, state, 12), "tab:anime"))
        if (upcoming.isNotEmpty()) add(MoviesThemeData.rail("upcoming", "سينزل قريباً", MoviesThemeData.items(upcoming, state, 12)))
    }.filter { (it["count"] as Int) > 0 }

    val data = base(state, ApixTab.HOME, mapOf(
        "hero" to hero, "heroFirst" to hero.firstOrNull(), "hasHero" to hero.isNotEmpty(),
        "history" to MoviesThemeData.history(state.watchHistory, state), "hasHistory" to state.watchHistory.isNotEmpty(),
        "studios" to MoviesThemeData.studios(c.studios.withCuratedStudios()),
        "rails" to rails,
        "genres" to MoviesThemeData.genres(genreArt),
        "creators" to MoviesThemeData.items(creators, state, 20), "hasCreators" to creators.isNotEmpty(), "creatorsMoreId" to ApixCreators.LIST_KEY,
        "collections" to MoviesThemeData.items(collections, state, 20), "collectionsMoreId" to ApixSectionCategory.MOVIE_COLLECTIONS.key,
    ))
    fun historyEntry(id: String) = state.watchHistory.firstOrNull { it.id == id }
    ThemedAppScreen(pkg, "movies.home", data, nav.common() + mapOf(
        "media.play" to themeAct { a -> nav.find(a.str("id"))?.let(onPlay) },
        "media.toggleFavorite" to themeAct { a -> onFavorite(a.str("id")) },
        "media.openHistory" to themeAct { _ -> nav.onHistory() },
        "media.resumeHistory" to themeAct { a -> historyEntry(a.str("id"))?.let(onResumeHistory) },
        "media.removeHistory" to themeAct { a -> historyEntry(a.str("id"))?.let(onRemoveHistory) },
    ))
}

// ---------------------------------------------------------------- movies.section

@Composable
fun ThemedMoviesSection(
    pkg: ThemePackage,
    title: String,
    kind: ApixKind,
    state: ApixUiState,
    sectionId: String?,
    nav: MoviesNav,
    onFavorite: (String) -> Unit,
    onLoadMore: (String) -> Unit,
    onEnsureBrowse: (String, ApixSort) -> Unit,
    onSort: (ApixKind, String?, ApixSort) -> Unit,
) {
    val context = LocalContext.current
    val studioId = sectionId?.takeIf { it.startsWith("studio:") }?.removePrefix("studio:")
    val studio = studioId?.let { id -> state.catalog.studios.firstOrNull { it.id.equals(id, true) } ?: GLOBAL_STUDIOS.firstOrNull { it.id.equals(id, true) }
        ?: CURATED_STUDIOS.firstOrNull { it.id.equals(id, true) } ?: ApixStudio(id, id.replaceFirstChar { it.uppercase() }) }
    val genre = sectionId?.takeIf { it.startsWith("genre:") }?.let { ApixGenres.bySlug(it.removePrefix("genre:")) }
    val seasonal = sectionId?.let { SeasonalEvents.fromKey(it) }
    val isCreatorsList = sectionId == ApixCreators.LIST_KEY
    val creator = sectionId?.takeIf { it.startsWith("creator:") }?.let { ApixCreators.bySlug(it.removePrefix("creator:")) }
    val moviesOnly = seasonal != null || studioId?.lowercase() in MOVIES_ONLY_STUDIOS || (creator != null && creator.series.isEmpty()) || (genre != null && genre.tvGenreId == null)
    val grouped = studio != null || genre != null || seasonal != null || creator != null
    val collectionId = sectionId?.takeIf { it.startsWith("collection:") }?.removePrefix("collection:")
    val isCollectionsList = sectionId == ApixSectionCategory.MOVIE_COLLECTIONS.key

    var tab by rememberSaveable(sectionId) { mutableIntStateOf(0) }
    val groupKind = if (tab == 0 || moviesOnly) ApixKind.MOVIE else ApixKind.SERIES
    val browseKey = when {
        studioId != null -> BrowseRules.studioKey(studioId, groupKind)
        genre != null -> BrowseRules.genreKey(genre.slug, groupKind)
        seasonal != null -> SeasonalEvents.browseKey(seasonal)
        creator != null -> ApixCreators.browseKey(creator.slug, groupKind)
        else -> sectionId
    }
    val sort = if (grouped) state.browsePages[browseKey]?.sort ?: ApixSort.POPULAR
        else state.sectionSorts[sectionId ?: kind.name] ?: state.sectionSorts[kind.name] ?: ApixSort.POPULAR

    var parts by remember(collectionId) { mutableStateOf<List<ApixItem>>(emptyList()) }
    var partsLoading by remember(collectionId) { mutableStateOf(collectionId != null) }
    LaunchedEffect(collectionId) {
        if (collectionId != null) {
            partsLoading = true
            parts = runCatching { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { ApixRepository(context).fetchCollectionParts(collectionId) } }.getOrDefault(emptyList())
            partsLoading = false
        }
    }
    LaunchedEffect(browseKey, sort) {
        if (browseKey != null && collectionId == null) onEnsureBrowse(browseKey, sort)
    }

    val collectionItem = collectionId?.let { id -> "collection:$id".let { k -> state.catalog.itemById(k) ?: state.browsePages.values.asSequence().flatMap { it.items.asSequence() }.firstOrNull { it.id == k }
        ?: state.favoriteItems.firstOrNull { it.id == k } ?: FAMOUS_COLLECTIONS.firstOrNull { it.id == k } } }
    val page = browseKey?.let { state.browsePages[it] }

    // What the screen lists: "grid" (one list of works), "rails" (a main tab) or "collection" (a franchise).
    val mode: String
    val gridItems: List<ApixItem>
    var rails: List<Map<String, Any?>> = emptyList()
    when {
        collectionId != null -> { mode = "collection"; gridItems = parts.distinctBy { it.id } }
        sectionId == null -> {
            mode = "rails"; gridItems = emptyList()
            val order = when (kind) {
                ApixKind.MOVIE -> listOf(ApixSectionCategory.MOVIES_FOREIGN.key, ApixSectionCategory.MOVIES_ANIMATION.key, ApixSectionCategory.MOVIES_KOREAN.key, ApixSectionCategory.MOVIES_ARABIC.key)
                ApixKind.SERIES -> listOf(ApixSectionCategory.SERIES_FOREIGN.key, ApixSectionCategory.SERIES_KOREAN.key, ApixSectionCategory.SERIES_ARABIC.key)
                ApixKind.ANIME -> listOf(ApixSectionCategory.ANIME_MOVIES.key, ApixSectionCategory.ANIME_POPULAR.key, ApixSectionCategory.ANIME_FOREIGN.key, ApixSectionCategory.UPCOMING_ANIME.key)
            }
            rails = state.catalog.categorySections(kind).distinctBy { it.id }.map { s ->
                val p = state.browsePages[s.id]
                if (p != null && p.sort == sort) s.copy(items = p.items) else s
            }.filter { it.items.isNotEmpty() }
                .sortedBy { s -> order.indexOf(s.id).let { if (it >= 0) it else 99 } }
                .map { s -> MoviesThemeData.rail(s.id, s.title, MoviesThemeData.items(s.items, state, 12), s.id) }
        }
        isCollectionsList -> { mode = "grid"; gridItems = (state.catalog.sectionById(sectionId)?.items.orEmpty() + page?.items.orEmpty()).distinctBy { it.id } }
        grouped || isCreatorsList -> { mode = "grid"; gridItems = page?.items.orEmpty().distinctBy { it.id } }
        else -> { mode = "grid"; gridItems = (page?.items?.takeIf { it.isNotEmpty() } ?: state.catalog.sectionById(sectionId)?.items.orEmpty()).distinctBy { it.id } }
    }
    val showTabs = grouped && !moviesOnly
    val showSort = sectionId != null && collectionId == null && !isCollectionsList && seasonal == null && creator == null && !isCreatorsList && !studioId.equals("oscar", true)
    val heading = studio?.name ?: genre?.title ?: seasonal?.title ?: creator?.name ?: (if (isCreatorsList) "أعظم المنتجين" else null) ?: collectionItem?.title ?: title
    val currentTab = when { sectionId == null && kind == ApixKind.MOVIE -> ApixTab.MOVIES; sectionId == null && kind == ApixKind.SERIES -> ApixTab.SERIES
        sectionId == null -> ApixTab.ANIME; else -> ApixTab.HOME }
    val items = MoviesThemeData.items(gridItems, state, 500).mapIndexed { i, m -> m + ("rank" to i + 1) }
    val loading = when (mode) { "collection" -> partsLoading; "rails" -> state.loading && rails.isEmpty(); else -> gridItems.isEmpty() && (page == null || page.loading) }
    val canLoadMore = mode == "grid" && browseKey != null && page?.exhausted != true

    val data = base(state, currentTab, mapOf(
        "section" to mapOf(
            "id" to sectionId.orEmpty(), "title" to heading, "isRoot" to (sectionId == null), "mode" to mode,
            "isGrid" to (mode == "grid"), "isRails" to (mode == "rails"), "isCollection" to (mode == "collection"),
            "isCreators" to isCreatorsList, "isCollections" to isCollectionsList,
            "items" to items, "hasItems" to items.isNotEmpty(), "count" to items.size, "rails" to rails,
            "loading" to loading, "loadingMore" to (page?.loading == true && gridItems.isNotEmpty()),
            "canLoadMore" to canLoadMore, "error" to (page?.error.orEmpty()), "empty" to (!loading && items.isEmpty() && rails.isEmpty()),
            "showTabs" to showTabs, "tab" to tab,
            "tabs" to listOf(mapOf("index" to 0, "label" to "الأفلام", "selected" to (tab == 0)), mapOf("index" to 1, "label" to "المسلسلات", "selected" to (tab == 1))),
            "showSort" to showSort, "sorts" to MoviesThemeData.sorts(sort), "sortLabel" to sort.label,
            "banner" to (collectionItem?.backdropUrl?.ifBlank { collectionItem.posterUrl }.orEmpty()),
            "overview" to (collectionItem?.overview ?: studio?.overview).orEmpty(),
            "isFavorite" to (collectionItem?.id?.let { it in state.favorites } == true), "favoriteId" to collectionItem?.id.orEmpty(),
            "subtitle" to when (mode) { "collection" -> "أفلام السلسلة بالترتيب (${items.size})"; else -> "" },
        ),
    ))
    ThemedAppScreen(pkg, "movies.section", data, nav.common() + mapOf(
        "media.toggleFavorite" to themeAct { a -> onFavorite(a.str("id")) },
        "media.setTab" to themeAct { a -> tab = (a.int("index") ?: 0).coerceIn(0, 1) },
        "media.setSort" to themeAct { a ->
            val opt = ApixSort.values().firstOrNull { it.name == a.str("id") } ?: return@themeAct
            if (grouped && browseKey != null) onEnsureBrowse(browseKey, opt) else onSort(kind, sectionId, opt)
        },
        "media.loadMore" to themeAct { _ ->
            if (browseKey != null) { if (page == null || page.page == 0) onEnsureBrowse(browseKey, sort) else onLoadMore(browseKey) }
        },
    ).let { if (sectionId == null) it - "navigation.back" else it })
}

// ---------------------------------------------------------------- media.detail

@Composable
fun ThemedMediaDetail(
    pkg: ThemePackage,
    state: ApixUiState,
    itemId: String,
    nav: MoviesNav,
    onPlay: (ApixItem) -> Unit,
    onPlayEpisode: (ApixItem, ApixEpisode) -> Unit,
    onLoadEpisodes: (ApixItem) -> Unit,
    onFavorite: (String) -> Unit,
    onLoadItem: (String) -> Unit,
    onNotifications: (ApixItem, Boolean) -> Unit,
    onDownload: (ApixItem, Int?, Int?) -> Unit,
    onRefreshEpisodes: (ApixItem) -> Unit,
    onLoadSimilar: (ApixItem) -> Unit,
) {
    val item = state.catalog.itemById(itemId) ?: state.searchResults.firstOrNull { it.id == itemId }
        ?: state.favoriteItems.firstOrNull { it.id == itemId } ?: state.dynamicItems.firstOrNull { it.id == itemId }
    LaunchedEffect(itemId, item?.id, item?.seasons?.isEmpty()) { if (item != null) onLoadEpisodes(item) else onLoadItem(itemId) }
    LaunchedEffect(item?.id) { if (item != null) onLoadSimilar(item) }
    var selectedSeason by remember(itemId) { mutableStateOf<Int?>(null) }
    val ascending = remember(itemId) { mutableStateMapOf<Int, Boolean>() }
    var showPicker by remember(itemId) { mutableStateOf(false) }

    val seasons = item?.seasons.orEmpty()
    val active = seasons.firstOrNull { it.number == selectedSeason } ?: seasons.firstOrNull()
    val seasonNum = active?.number ?: 1
    val asc = ascending[seasonNum] ?: true
    val episodes = active?.episodes.orEmpty().sortedBy { it.number }.let { if (asc) it else it.asReversed() }
    val similar = item?.let { (it.similarIds.mapNotNull { id -> state.catalog.itemById(id) } + state.similarItems[it.id].orEmpty())
        .filter { s -> s.id != it.id }.distinctBy { s -> if (s.tmdbId > 0) "${s.kind}:${s.tmdbId}" else s.id }.take(20) }.orEmpty()

    val isFilm = item != null && (item.kind == ApixKind.MOVIE || item.isAnimeMovie())
    val animeFilm = item != null && (item.isAnimeMovie() || (item.kind == ApixKind.MOVIE && (item.isTimdpAnime() || item.isAnime())))
    val notifKind: String? = when {
        item == null || animeFilm || item.tmdbId <= 0 -> null
        item.isUnreleased() -> "release"
        !isFilm -> "series"
        else -> null
    }
    val notifOn = when (notifKind) {
        "release" -> ((if (isFilm) "movie:" else "tv:") + item!!.tmdbId) in state.followedReleases
        "series" -> item!!.tmdbId in state.followedSeries
        else -> false
    }
    val history = item?.let { state.watchHistory.firstOrNull { e -> e.id == it.id } }
    val detail: Map<String, Any?> = if (item == null) mapOf(
        "ready" to false, "loading" to (state.detailError == null), "error" to state.detailError.orEmpty(), "hasError" to (state.detailError != null),
    ) else MoviesThemeData.item(item, state) + mapOf(
        "ready" to true, "loading" to false, "hasError" to false,
        "isFilm" to isFilm, "isSeries" to !isFilm,
        "locked" to item.isUnreleased(),
        "lockedText" to if (item.isUnreleased()) "${if (isFilm) "الفيلم" else "المسلسل"} سينزل بتاريخ ${ReleaseDates.display(item.releaseDate)}" else "",
        "playLabel" to when { history != null && history.isEpisode -> "متابعة S${history.season ?: 1} E${history.episode}"; history?.progress != null -> "متابعة المشاهدة"; else -> "شاهد الآن" },
        "canDownload" to (!item.isUnreleased() && state.downloadsEnabled),
        "notifications" to (notifKind != null), "notificationsOn" to notifOn,
        "notificationsLabel" to when (notifKind) {
            "release" -> if (notifOn) "إيقاف تنبيه النزول" else "نبّهني عند النزول"
            else -> if (notifOn) "إيقاف إشعارات المسلسل" else "تفعيل إشعارات المسلسل"
        },
        "hasSeasons" to seasons.isNotEmpty(),
        "seasons" to seasons.map { s -> mapOf("number" to s.number, "title" to s.title.ifBlank { "الموسم ${s.number}" }, "selected" to (s.number == seasonNum), "count" to s.episodes.size) },
        "season" to mapOf("number" to seasonNum, "title" to (active?.title?.ifBlank { null } ?: "الموسم $seasonNum"), "ascending" to asc, "count" to episodes.size),
        "episodes" to episodes.map { e -> mapOf(
            "season" to e.season, "number" to e.number, "title" to e.title.ifBlank { "الحلقة ${e.number}" }, "label" to "الحلقة ${e.number}",
            "overview" to e.overview, "still" to e.stillUrl.ifBlank { item.backdropUrl.ifBlank { item.posterUrl } }, "duration" to e.duration,
            "locked" to e.isLocked, "current" to (history?.season == e.season && history.episode == e.number),
        ) },
        "hasEpisodes" to episodes.isNotEmpty(),
        "episodesLoading" to (!isFilm && seasons.isEmpty()),
        "similar" to MoviesThemeData.items(similar, state, 20), "hasSimilar" to similar.isNotEmpty(),
    )
    val data = base(state, ApixTab.HOME, mapOf("detail" to detail))
    ThemedAppScreen(pkg, "media.detail", data, nav.common() + buildMap<String, Act> {
        put("media.retry") { _: Map<String, Any?> -> onLoadItem(itemId) }
        if (item != null) {
            put("media.play") { a: Map<String, Any?> ->
                val target = a.str("id").ifBlank { item.id }
                if (target == item.id) { if (!item.isUnreleased()) onPlay(item) } else nav.find(target)?.let(onPlay)
            }
            put("media.playEpisode") { a: Map<String, Any?> ->
                val s = a.int("season") ?: seasonNum; val n = a.int("episode") ?: return@put
                seasons.firstOrNull { it.number == s }?.episodes?.firstOrNull { it.number == n }?.let { onPlayEpisode(item, it) }
            }
            put("media.toggleFavorite") { a: Map<String, Any?> -> onFavorite(a.str("id").ifBlank { item.id }) }
            put("media.selectSeason") { a: Map<String, Any?> -> selectedSeason = a.int("number") }
            put("media.reverseEpisodes") { _: Map<String, Any?> -> ascending[seasonNum] = !asc }
            put("media.refreshEpisodes") { _: Map<String, Any?> -> onRefreshEpisodes(item) }
            if (!item.isUnreleased() && state.downloadsEnabled) put("media.download") { _: Map<String, Any?> ->
                if (isFilm) onDownload(item, null, null) else { onLoadEpisodes(item); showPicker = true }
            }
            if (notifKind != null) put("media.toggleNotifications") { _: Map<String, Any?> -> onNotifications(item, !notifOn) }
        }
    })
    if (showPicker && item != null && !isFilm) {
        com.apix.app.ui.Home.Movies.downloads.DownloadEpisodePicker(
            item = item,
            onPick = { s, e -> showPicker = false; onDownload(item, s, e) },
            onDismiss = { showPicker = false },
        )
    }
}

// ---------------------------------------------------------------- media.search

@Composable
fun ThemedMediaSearch(
    pkg: ThemePackage,
    state: ApixUiState,
    nav: MoviesNav,
    onPlay: (ApixItem) -> Unit,
    onFavorite: (String) -> Unit,
    onSearch: (String) -> Unit,
    onLoadMore: () -> Unit,
) {
    var query by remember { mutableStateOf(state.searchQuery) }
    var filter by rememberSaveable { mutableStateOf("all") }
    LaunchedEffect(query) {
        val q = query.trim()
        if (q.length >= 2 && q != state.searchQuery) { kotlinx.coroutines.delay(400); onSearch(q) }
    }
    val all = state.searchResults.distinctBy { it.id }
    val shown = all.filter { filter == "all" || MoviesThemeData.kindId(it) == filter }
    val searched = state.searchQuery.isNotBlank()
    val data = base(state, ApixTab.HOME, mapOf("search" to mapOf(
        "query" to query, "hasQuery" to query.isNotBlank(),
        "results" to MoviesThemeData.items(shown, state, 500), "hasResults" to shown.isNotEmpty(), "count" to shown.size,
        "loading" to (state.searchLoading), "canLoadMore" to (searched && all.isNotEmpty() && !state.searchDone),
        "empty" to (searched && !state.searchLoading && shown.isEmpty()),
        "filters" to MoviesThemeData.filters(filter, listOf("all" to "الكل", "movie" to "أفلام", "series" to "مسلسلات", "anime" to "أنمي", "collection" to "سلاسل الأفلام")),
        "suggestions" to MoviesThemeData.items(state.catalog.featuredItems().ifEmpty { state.catalog.itemsOf(ApixKind.MOVIE) }, state, 12),
    )))
    ThemedAppScreen(pkg, "media.search", data, nav.common() + mapOf(
        "media.search" to themeAct { a -> query = a.str("query") },
        "media.searchMore" to themeAct { _ -> onLoadMore() },
        "media.setFilter" to themeAct { a -> filter = a.str("value").ifBlank { "all" } },
        "media.play" to themeAct { a -> nav.find(a.str("id"))?.let(onPlay) },
        "media.toggleFavorite" to themeAct { a -> onFavorite(a.str("id")) },
    ) - "media.openSearch")
}

// ---------------------------------------------------------------- favorites

@Composable
fun ThemedFavorites(
    pkg: ThemePackage,
    state: ApixUiState,
    nav: MoviesNav,
    onFavorite: (String) -> Unit,
) {
    var filter by rememberSaveable { mutableStateOf("all") }
    val works = state.favoriteItems.distinctBy { it.id }
    val shown = works.filter { filter == "all" || MoviesThemeData.kindId(it) == filter }
    val counts = works.groupingBy { MoviesThemeData.kindId(it) }.eachCount()
    val data = base(state, ApixTab.FAVORITES, mapOf("favorites" to mapOf(
        "items" to MoviesThemeData.items(shown, state, 500), "hasItems" to shown.isNotEmpty(), "count" to shown.size, "total" to works.size,
        "empty" to works.isEmpty(),
        "filters" to MoviesThemeData.filters(filter, listOf("all" to "الكل (${works.size})", "movie" to "أفلام (${counts["movie"] ?: 0})",
            "series" to "مسلسلات (${counts["series"] ?: 0})", "anime" to "أنمي (${counts["anime"] ?: 0})", "collection" to "سلاسل (${counts["collection"] ?: 0})")),
    )))
    ThemedAppScreen(pkg, "favorites", data, nav.common() + mapOf(
        "media.toggleFavorite" to themeAct { a -> onFavorite(a.str("id")) },
        "media.setFilter" to themeAct { a -> filter = a.str("value").ifBlank { "all" } },
    ))
}

// ---------------------------------------------------------------- settings (runtime 1.2)

/** Movies settings drawn by the theme: same entries and callbacks as the Classic page. */
@Composable
fun ThemedMoviesSettings(
    pkg: ThemePackage,
    state: ApixUiState,
    nav: MoviesNav,
    downloadsCount: Int,
    onFavorites: () -> Unit,
    onDownloads: () -> Unit,
    onNotifications: () -> Unit,
    onAccount: () -> Unit,
    onHistory: () -> Unit,
    onReload: () -> Unit,
) {
    val k = com.apix.app.theme.ApixSkin
    val all = listOf(
        mapOf("id" to "favorites", "label" to "المفضلة", "subtitle" to "${state.favorites.size} عمل", "icon" to "iosHeart"),
        mapOf("id" to "downloads", "label" to "التحميلات", "subtitle" to (if (downloadsCount > 0) "$downloadsCount فيلم وحلقة محفوظة" else "المشاهدة بدون إنترنت"), "icon" to "iosDownload"),
        mapOf("id" to "notifications", "label" to "الإشعارات", "subtitle" to "${state.followedSeries.size + state.followedReleases.size} عمل مفعّل عليه الجرس", "icon" to "iosBell"),
        mapOf("id" to "history", "label" to "سجل المشاهدة", "subtitle" to "${state.watchHistory.size} عمل", "icon" to "iosHistory"),
        mapOf("id" to "account", "label" to "الحساب والجهاز", "subtitle" to "الاشتراك وموعد الانتهاء ومعلومات الجهاز", "icon" to "iosPerson"),
        mapOf("id" to "reload", "label" to "تحديث الأفلام والمسلسلات", "subtitle" to (state.error ?: "جلب أحدث المحتوى"), "icon" to "iosRefresh"),
    )
    val items = k.arrange(all, { it["id"] as String }, k.settingsOrder, k.hiddenSettings)
    val data = base(state, ApixTab.SETTINGS, mapOf("settings" to mapOf("items" to items, "count" to items.size, "downloads" to downloadsCount)))
    ThemedAppScreen(pkg, "settings", data, nav.common() + mapOf(
        "settings.open" to themeAct { a ->
            when (a.str("id")) {
                "favorites" -> onFavorites(); "downloads" -> onDownloads(); "notifications" -> onNotifications()
                "account" -> onAccount(); "history" -> onHistory(); "reload" -> onReload()
            }
        },
        "settings.reload" to themeAct { _ -> onReload() },
        "account.refresh" to themeAct { _ -> onReload() },
    ))
}
