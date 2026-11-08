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

    init { reload() }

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
            val local = state.value.catalog.allItems().filter {
                it.title.contains(q, true) || it.subtitle.contains(q, true)
            }
            val merged = (results + local).distinctBy { it.id }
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
            val existing = state.value.searchResults.map { it.id }.toSet()
            val fresh = more.filterNot { it.id in existing }
            state.value = state.value.copy(
                searchResults = state.value.searchResults + fresh,
                searchPage = next,
                searchLoading = false,
                searchDone = fresh.isEmpty(),
            )
        }
    }


    /** "المزيد" — appends the next TIMPD page to every section of [kind]. */
    fun loadMore(sectionId: String) {
        if (state.value.loadingMore) return
        val catalog = state.value.catalog
        val next = (catalog.pages[sectionId] ?: 1) + 1
        state.value = state.value.copy(loadingMore = true)
        viewModelScope.launch {
            val more = withContext(Dispatchers.IO) { repo.loadMore(sectionId, next, catalog) }
            if (more.isEmpty()) {
                state.value = state.value.copy(loadingMore = false)
                return@launch
            }
            val existing = catalog.allItems().map { it.id }.toSet()
            val fresh = more.filterNot { it.id in existing }
            var appended = false
            val sections = catalog.sections.map { sec ->
                if (sec.id == sectionId) {
                    appended = true
                    sec.copy(items = sec.items + fresh)
                } else sec
            }.toMutableList()
            if (!appended) { state.value = state.value.copy(loadingMore = false); return@launch }
            val updated = catalog.copy(sections = sections, pages = catalog.pages + (sectionId to next))
            withContext(Dispatchers.IO) { repo.persist(updated) }
            state.value = state.value.copy(catalog = updated, loadingMore = false)
        }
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
    fun ensureEpisodes(item: ApixItem) {
        if (item.kind == ApixKind.MOVIE || item.id in state.value.enrichedIds ||
            item.seasons.isNotEmpty() || !episodeRequests.add(item.id)) return
        state.value = state.value.copy(detailLoading = true, detailError = null)
        viewModelScope.launch {
            try {
                val seasons = withContext(Dispatchers.IO) { repo.fetchSeasons(item, state.value.catalog) }
                fun enrich(works: List<ApixItem>) = works.map {
                    if (it.id == item.id || (it.kind == item.kind && it.tmdbId > 0 && it.tmdbId == item.tmdbId)) it.copy(seasons = seasons) else it
                }
                val catalog = state.value.catalog.copy(sections = state.value.catalog.sections.map { it.copy(items = enrich(it.items)) })
                state.value = state.value.copy(catalog = catalog,
                    searchResults = enrich(state.value.searchResults), favoriteItems = enrich(state.value.favoriteItems),
                    dynamicItems = enrich(state.value.dynamicItems), detailLoading = false,
                    detailError = if (seasons.isEmpty()) "تعذر تحميل الحلقات؛ أعد المحاولة" else null,
                    enrichedIds = if (seasons.isEmpty()) state.value.enrichedIds else state.value.enrichedIds + item.id)
                withContext(Dispatchers.IO) { repo.persist(catalog) }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) {
                state.value = state.value.copy(detailLoading = false, detailError = "تعذر تحميل الحلقات؛ أعد المحاولة")
            } finally { episodeRequests.remove(item.id) }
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
    ) = withContext(Dispatchers.IO) {
        repo.resolvePlaybackStreaming(item, season, episode, onLink, onSub, onProgress)
    }

    fun toggleFavorite(id: String) {
        val item = state.value.catalog.itemById(id)
            ?: state.value.searchResults.firstOrNull { it.id == id }
            ?: state.value.favoriteItems.firstOrNull { it.id == id }
            ?: run {
                val tmdb = id.substringAfterLast(':').substringAfterLast('_').toIntOrNull() ?: 0
                val kind = when {
                    id.contains("series", ignoreCase = true) -> ApixKind.SERIES
                    id.contains("anime", ignoreCase = true) -> ApixKind.ANIME
                    else -> ApixKind.MOVIE
                }
                ApixItem(id = id, tmdbId = tmdb, title = "", kind = kind)
            }
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { repo.toggleFavorite(item) }
                state.value = state.value.copy(error = null)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { state.value = state.value.copy(error = e.message ?: "تعذر حفظ المفضلة") }
            val items = repo.favoriteItems()
            state.value = state.value.copy(favorites = favoriteIds(items), favoriteItems = items)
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

