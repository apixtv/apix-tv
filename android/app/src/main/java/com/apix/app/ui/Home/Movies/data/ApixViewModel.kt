package com.apix.app.ui.Home.Movies.data

import android.app.Activity
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext

class ApixViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = ApixRepository(app.applicationContext)
    var state = androidx.compose.runtime.mutableStateOf(ApixUiState())
        private set

    init {
        state.value = state.value.copy(followedSeries = com.apix.app.ui.Home.Movies.notifications.SeriesNotifications.followed(app))
        com.apix.app.ui.Home.Movies.notifications.SeriesNotifications.schedule(app)
        state.value = state.value.copy(followedReleases = com.apix.app.ui.Home.Movies.notifications.ReleaseNotifications.followed(app))
        com.apix.app.ui.Home.Movies.notifications.ReleaseNotifications.schedule(app)
        refreshHistory()
        reload()
    }

    // ------------------------------------------------------------------ watch history (local only)
    fun refreshHistory() {
        viewModelScope.launch {
            val list = withContext(Dispatchers.IO) { WatchHistoryStore.entries(getApplication()) }
            state.value = state.value.copy(watchHistory = list)
        }
    }

    fun recordWatch(item: ApixItem, season: Int?, episode: Int?) {
        viewModelScope.launch {
            val list = withContext(Dispatchers.IO) {
                WatchHistoryStore.record(getApplication(), item, season, episode)
                WatchHistoryStore.entries(getApplication())
            }
            state.value = state.value.copy(watchHistory = list)
        }
    }

    fun removeFromHistory(itemId: String) {
        state.value = state.value.copy(watchHistory = state.value.watchHistory.filterNot { it.id == itemId })
        viewModelScope.launch(Dispatchers.IO) { WatchHistoryStore.remove(getApplication(), itemId) }
    }

    fun clearHistory() {
        state.value = state.value.copy(watchHistory = emptyList())
        viewModelScope.launch(Dispatchers.IO) { WatchHistoryStore.clear(getApplication()) }
    }

    fun reload(force: Boolean = false) {
        viewModelScope.launch {
            state.value = state.value.copy(
                loading = true, error = null,
                booting = true, bootProgress = 0.02f, bootLabel = "بدء التحميل",
            )
            runCatching {
                withContext(Dispatchers.IO) {
                    repo.loadCatalog(forceRefresh = force) { p, label ->
                        state.value = state.value.copy(bootProgress = p.coerceIn(0f, 1f), bootLabel = label)
                    }
                }
            }.onSuccess { catalog ->
                state.value = state.value.copy(
                    loading = false,
                    catalog = catalog,
                    favorites = favoriteIds(repo.favoriteItems()),
                    workerSyncedAt = System.currentTimeMillis(),
                    workerStatus = if (catalog.workerUrl.isNotBlank()) "متصل بالوركر" else "تحميل محلي",
                    language = repo.getLanguage(),
                    downloadsEnabled = repo.getDownloadsEnabled(),
                    bypassIsp = repo.getBypassIsp(),
                    bootLabel = "جاهز", bootProgress = 1f, booting = false,
                    favoriteItems = repo.favoriteItems(),
                )
                refreshFavorites()
            }.onFailure { err ->
                state.value = state.value.copy(
                    loading = false, booting = false, bootProgress = 1f,
                    error = err.message ?: "فشل تحميل البيانات",
                )
            }
        }
    }

    // ------------------------------------------------------------------ search

    fun setSearchQuery(value: String) {
        state.value = state.value.copy(searchQuery = value)
    }

    private fun searchIdentity(item: ApixItem): String =
        if (item.tmdbId > 0) {
            val group = if (item.tags.any { it.equals("animation", true) }) "animation" else item.kind.name
            "tmdb:" + group + ":" + item.tmdbId
        } else item.id

    /** Runs a fresh TIMPD search (page 1). */
    fun search(query: String) {
        val q = query.trim()
        if (q.isBlank()) {
            state.value = state.value.copy(
                searchQuery = q, searchResults = emptyList(), searchPage = 1,
                searchLoading = false, searchDone = false,
            )
            return
        }
        state.value = state.value.copy(searchQuery = q, searchLoading = true, searchDone = false)
        viewModelScope.launch {
            val results = withContext(Dispatchers.IO) {
                runCatching { repo.searchContent(q, 1, state.value.catalog) }.getOrDefault(emptyList())
            }
            // AniList search returns franchise-root cards with sequel seasons merged.
            // Ignore pre-migration AniList cache entries so they cannot re-add a sequel
            // as a separate standalone search result.
            val local = state.value.catalog.allItems()
                .filterNot { it.isAniList() || it.isTimdpAnime() }
                .filter { it.title.contains(q, true) || it.subtitle.contains(q, true) }
            val merged = (results + local).distinctBy(::searchIdentity)
            state.value = state.value.copy(
                searchResults = merged, searchPage = 1,
                searchLoading = false, searchDone = merged.isEmpty(),
            )
        }
    }

    /** "المزيد" inside the search screen. */
    fun searchMore() {
        val s = state.value
        if (s.searchLoading || s.searchQuery.isBlank() || s.searchDone) return
        val next = s.searchPage + 1
        state.value = s.copy(searchLoading = true)
        viewModelScope.launch {
            val more = withContext(Dispatchers.IO) {
                runCatching { repo.searchContent(s.searchQuery, next, s.catalog) }.getOrDefault(emptyList())
            }
            val existing = state.value.searchResults.map(::searchIdentity).toSet()
            val fresh = more.filterNot { searchIdentity(it) in existing }
            state.value = state.value.copy(
                searchResults = state.value.searchResults + fresh,
                searchPage = next,
                searchLoading = false,
                searchDone = fresh.isEmpty(),
            )
        }
    }


    private val browseVersions = mutableMapOf<String, Int>()

    private val seasonalLoadedDay = HashMap<String, Long>()

    fun ensureBrowse(key: String, sort: ApixSort = ApixSort.POPULAR) {
        val old = state.value.browsePages[key]
        // The occasion rail changes every day: a page loaded on an earlier day is reloaded.
        val staleSeasonal = key.startsWith("seasonal:") && old != null && !old.loading &&
            seasonalLoadedDay[key] != SeasonalEvents.rotationDay()
        if (!staleSeasonal && old != null && old.sort == sort && (old.loading || old.page > 0)) return
        if (key.startsWith("seasonal:")) seasonalLoadedDay[key] = SeasonalEvents.rotationDay()
        fetchBrowse(key, sort, reset = true)
    }

    fun sortSections(kind: ApixKind, sectionId: String?, sort: ApixSort) {
        val selectorKey = sectionId ?: kind.name
        state.value = state.value.copy(sectionSorts = state.value.sectionSorts + (selectorKey to sort))
        val keys = if (sectionId != null) listOf(sectionId) else state.value.catalog.categorySections(kind)
            .filter { it.id != ApixSectionCategory.MOVIE_COLLECTIONS.key }.map { it.id }
        keys.forEach { fetchBrowse(it, sort, reset = true) }
    }

    fun loadMore(sectionId: String) {
        val old = state.value.browsePages[sectionId]
        if (old?.loading == true || old?.exhausted == true) return
        fetchBrowse(sectionId, old?.sort ?: ApixSort.POPULAR, reset = false)
    }

    private fun fetchBrowse(key: String, sort: ApixSort, reset: Boolean) {
        val old = state.value.browsePages[key] ?: BrowsePage()
        val next = if (reset) 1 else old.page.coerceAtLeast(1) + 1
        val version = (browseVersions[key] ?: 0) + 1
        browseVersions[key] = version
        val pending = if (reset) BrowsePage(sort = sort, loading = true) else old.copy(loading = true, error = null)
        state.value = state.value.copy(browsePages = state.value.browsePages + (key to pending))
        viewModelScope.launch {
            try {
                val more = withContext(Dispatchers.IO) {
                    if (key == ApixCreators.LIST_KEY) {
                        repo.fetchCreators(next)
                    } else if (key == GENRE_ART_KEY) {
                        repo.fetchGenreArtwork(next)
                    } else if (key.startsWith("creator:")) {
                        val parts = key.split(':')
                        repo.fetchCreatorItems(parts[1], ApixKind.valueOf(parts[2]), next)
                    } else if (key.startsWith("seasonal:")) {
                        repo.fetchSeasonalItems(key.removePrefix("seasonal:"), next)
                    } else if (key.startsWith("studio:")) {
                        val parts = key.split(':')
                        repo.fetchStudioItems(parts[1], ApixKind.valueOf(parts[2]), page = next, sort = sort)
                    } else if (key.startsWith("genre:")) {
                        val parts = key.split(':')
                        repo.fetchGenreItems(parts[1], ApixKind.valueOf(parts[2]), page = next, sort = sort)
                    } else repo.loadMore(key, next, state.value.catalog, sort)
                }
                if (browseVersions[key] != version) return@launch
                val current = state.value.browsePages[key] ?: pending
                val items = BrowseRules.append(current.items, more) { it.id }
                state.value = state.value.copy(browsePages = state.value.browsePages + (key to
                    current.copy(items = items, page = next, loading = false, exhausted = more.isEmpty(), error = null)))
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (_: Exception) {
                if (browseVersions[key] == version) {
                    val current = state.value.browsePages[key] ?: pending
                    state.value = state.value.copy(browsePages = state.value.browsePages + (key to current.copy(loading = false, error = "تعذر التحميل؛ أعد المحاولة")))
                }
            }
        }
    }

    fun unfollowNotification(series: Boolean, key: String) {
        val app = getApplication<android.app.Application>()
        if (series) {
            val e = com.apix.app.ui.Home.Movies.notifications.SeriesNotifications.entries(app)
            e.remove(key); com.apix.app.ui.Home.Movies.notifications.SeriesNotifications.save(app, e)
            state.value = state.value.copy(followedSeries = com.apix.app.ui.Home.Movies.notifications.SeriesNotifications.followed(app))
        } else {
            val e = com.apix.app.ui.Home.Movies.notifications.ReleaseNotifications.entries(app)
            e.remove(key); com.apix.app.ui.Home.Movies.notifications.ReleaseNotifications.save(app, e)
            state.value = state.value.copy(followedReleases = com.apix.app.ui.Home.Movies.notifications.ReleaseNotifications.followed(app))
        }
    }

    fun setSeriesNotifications(item: ApixItem, enabled: Boolean) {
        if (item.isUnreleased()) {
            com.apix.app.ui.Home.Movies.notifications.ReleaseNotifications.set(getApplication(), item, enabled)
            state.value = state.value.copy(followedReleases = com.apix.app.ui.Home.Movies.notifications.ReleaseNotifications.followed(getApplication()))
            return
        }
        com.apix.app.ui.Home.Movies.notifications.SeriesNotifications.set(getApplication(), item, enabled)
        state.value = state.value.copy(followedSeries = com.apix.app.ui.Home.Movies.notifications.SeriesNotifications.followed(getApplication()))
    }

    /** Fetches seasons/episodes for a series or anime the first time its detail page opens. */
    fun registerDynamicItem(item: ApixItem) {
        if (state.value.catalog.itemById(item.id) != null) return
        val currentDynamic = state.value.dynamicItems
        if (currentDynamic.none { it.id == item.id }) {
            state.value = state.value.copy(dynamicItems = currentDynamic + item)
        }
    }

    fun loadItemById(id: String) {
        if (state.value.catalog.itemById(id) != null ||
            state.value.searchResults.any { it.id == id } ||
            state.value.favoriteItems.any { it.id == id } ||
            state.value.dynamicItems.any { it.id == id }) return
        state.value = state.value.copy(detailLoading = true, detailError = null)
        viewModelScope.launch {
            val item = withContext(Dispatchers.IO) {
                runCatching { repo.fetchItemDetails(id, state.value.catalog.tmdbToken) }.getOrNull()
            }
            state.value = state.value.copy(detailLoading = false,
                detailError = if (item == null) "تعذر تحميل تفاصيل هذا العمل" else null)
            if (item != null) {
                registerDynamicItem(item)
                ensureEpisodes(item)
            }
        }
    }

    private val episodeRequests = mutableSetOf<String>()
    /** Seasons already fetched this session, by work id. A catalogue refresh (or coming
     *  back from a long playback) can hand the detail page a copy of the work WITHOUT its
     *  seasons; the old «already enriched» shortcut then skipped the fetch and the page
     *  said «لا توجد حلقات». Now the cached seasons are re-applied, or fetched again. */
    private val seasonsCache = java.util.concurrent.ConcurrentHashMap<String, List<ApixSeason>>()

    private fun applySeasons(item: ApixItem, seasons: List<ApixSeason>, persist: Boolean) {
        fun enrich(works: List<ApixItem>) = works.map {
            if (it.id == item.id || (it.kind == item.kind && it.tmdbId > 0 && it.tmdbId == item.tmdbId)) it.copy(seasons = seasons) else it
        }
        val catalog = state.value.catalog.copy(sections = state.value.catalog.sections.map { it.copy(items = enrich(it.items)) })
        val dyn = enrich(state.value.dynamicItems).let { list ->
            if (list.any { it.id == item.id } || catalog.itemById(item.id) != null) list else list + item.copy(seasons = seasons)
        }
        state.value = state.value.copy(catalog = catalog,
            searchResults = enrich(state.value.searchResults), favoriteItems = enrich(state.value.favoriteItems),
            dynamicItems = dyn, detailLoading = false, detailError = null,
            enrichedIds = state.value.enrichedIds + item.id)
        if (persist) viewModelScope.launch(Dispatchers.IO) { repo.persist(catalog) }
    }

    /** «تحديث» button under «الأجزاء والحلقات»: always fetches the seasons again. */
    fun refreshEpisodes(item: ApixItem) = ensureEpisodes(item, force = true)

    fun ensureEpisodes(item: ApixItem) = ensureEpisodes(item, force = false)

    private fun ensureEpisodes(item: ApixItem, force: Boolean) {
        if (item.kind == ApixKind.MOVIE || item.isAnimeMovie()) return
        if (!force && item.seasons.isNotEmpty()) return
        if (!force) seasonsCache[item.id]?.takeIf { it.isNotEmpty() }?.let { applySeasons(item, it, persist = false); return }
        if (!episodeRequests.add(item.id)) return
        state.value = state.value.copy(detailLoading = true, detailError = null)
        viewModelScope.launch {
            try {
                var seasons = withContext(Dispatchers.IO) { runCatching { repo.fetchSeasons(item, state.value.catalog) }.getOrDefault(emptyList()) }
                if (seasons.isEmpty()) {
                    // One quiet retry: the first call after a long playback often hits a cold connection.
                    kotlinx.coroutines.delay(1500)
                    seasons = withContext(Dispatchers.IO) { repo.fetchSeasons(item, state.value.catalog) }
                }
                if (seasons.isEmpty()) {
                    state.value = state.value.copy(detailLoading = false, detailError = "تعذر تحميل الحلقات؛ اضغط تحديث")
                } else {
                    seasonsCache[item.id] = seasons
                    applySeasons(item, seasons, persist = true)
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) {
                state.value = state.value.copy(detailLoading = false, detailError = "تعذر تحميل الحلقات؛ اضغط تحديث")
            } finally { episodeRequests.remove(item.id) }
        }
    }

    private val similarRequests = mutableSetOf<String>()
    /** «محتوى مشابه» under the details / episodes. */
    fun ensureSimilar(item: ApixItem) {
        if (state.value.similarItems[item.id]?.isNotEmpty() == true || !similarRequests.add(item.id)) return
        viewModelScope.launch {
            val list = withContext(Dispatchers.IO) { runCatching { repo.fetchSimilarItems(item) }.getOrDefault(emptyList()) }
            similarRequests.remove(item.id)
            if (list.isNotEmpty()) state.value = state.value.copy(similarItems = state.value.similarItems + (item.id to list))
        }
    }

    /** Resolves every available server across all installed extensions. */
    suspend fun resolvePlayback(
        item: ApixItem,
        season: Int? = null,
        episode: Int? = null,
        onProgress: (String) -> Unit = {},
    ): ApixPlayback = withContext(Dispatchers.IO) {
        repo.resolvePlayback(item, season, episode, onProgress)
    }

    suspend fun resolvePlaybackStreaming(
        item: ApixItem,
        season: Int? = null,
        episode: Int? = null,
        onLink: (com.apix.app.ui.Home.Movies.data.ExtractorLink) -> Unit,
        onSub: (com.apix.app.ui.Home.Movies.data.SubtitleData) -> Unit,
        onProgress: (String) -> Unit = {},
        cinemaOsActivity: Activity? = null,
    ) = withContext(Dispatchers.IO) {
        repo.resolvePlaybackStreaming(
            item, season, episode, onLink, onSub, onProgress,
            cinemaOsActivity = cinemaOsActivity,
        )
    }

    /** Arabic-only safety check after playback started; see ApixRepository.rescueArabicSubtitles. */
    suspend fun rescueArabicSubtitles(
        item: ApixItem, season: Int?, episode: Int?,
        onSub: (com.apix.app.ui.Home.Movies.data.SubtitleData) -> Unit,
    ): Int = withContext(Dispatchers.IO) { repo.rescueArabicSubtitles(item, season, episode, onSub) }

    fun toggleFavorite(id: String) {
        val item = state.value.catalog.itemById(id)
            ?: state.value.searchResults.firstOrNull { it.id == id }
            ?: state.value.favoriteItems.firstOrNull { it.id == id }
            ?: state.value.dynamicItems.firstOrNull { it.id == id }
            ?: state.value.browsePages.values.asSequence().flatMap { it.items.asSequence() }.firstOrNull { it.id == id }
            ?: run {
                val tmdb = id.substringAfterLast(':').substringAfterLast('_').toIntOrNull() ?: 0
                val kind = when {
                    id.contains("series", ignoreCase = true) -> ApixKind.SERIES
                    id.contains("anime", ignoreCase = true) -> ApixKind.ANIME
                    else -> ApixKind.MOVIE
                }
                ApixItem(id = id, tmdbId = tmdb, title = "", kind = kind)
            }
        // Optimistic: the heart and the favorites list change instantly; the VIP account sync runs after.
        val wasFavorite = id in state.value.favorites
        val nextItems = if (wasFavorite) {
            state.value.favoriteItems.filterNot { it.id == id || (item.tmdbId > 0 && it.tmdbId == item.tmdbId && it.kind == item.kind) }
        } else {
            listOf(item) + state.value.favoriteItems.filterNot { it.id == id || (item.tmdbId > 0 && it.tmdbId == item.tmdbId && it.kind == item.kind) }
        }
        state.value = state.value.copy(
            favorites = if (wasFavorite) state.value.favorites - id else state.value.favorites + id,
            favoriteItems = nextItems,
        )
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { repo.toggleFavorite(item) }
                val local = repo.favoriteItems()
                state.value = state.value.copy(error = null, favorites = favoriteIds(local), favoriteItems = local)
                val synced = withContext(Dispatchers.IO) { repo.pushFavorites(); repo.syncFavorites() }
                state.value = state.value.copy(favorites = favoriteIds(synced), favoriteItems = synced)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) {
                val items = runCatching { repo.favoriteItems() }.getOrDefault(state.value.favoriteItems)
                state.value = state.value.copy(error = e.message ?: "تعذر حفظ المفضلة", favorites = favoriteIds(items), favoriteItems = items)
            }
        }
    }

    private fun favoriteIds(items: List<ApixItem>): Set<String> = buildSet {
        addAll(items.map { it.id })
        (state.value.catalog.allItems() + state.value.searchResults).forEach { candidate ->
            if (items.any { it.tmdbId > 0 && it.tmdbId == candidate.tmdbId && it.kind == candidate.kind }) add(candidate.id)
        }
    }

    fun refreshFavorites() {
        viewModelScope.launch {
            val items = withContext(Dispatchers.IO) { repo.syncFavorites() }
            state.value = state.value.copy(favoriteItems = items, favorites = favoriteIds(items))
        }
    }

    fun setLanguage(value: String) {
        repo.setLanguage(value)
        state.value = state.value.copy(language = value)
    }

    fun setDownloadsEnabled(value: Boolean) {
        repo.setDownloadsEnabled(value)
        state.value = state.value.copy(downloadsEnabled = value)
    }

    fun setBypassIsp(value: Boolean) {
        repo.setBypassIsp(value)
        state.value = state.value.copy(bypassIsp = value)
    }

    fun setWorkerUrl(value: String) {
        repo.setWorkerUrl(value)
        reload(force = true)
    }
}

/** Browse key of the genre tiles' pictures («استكشف حسب التصنيف»). */
const val GENRE_ART_KEY = "genreart"
