package com.apix.app.ui.Home.Movies

import android.app.Activity
import android.content.res.Configuration
import android.content.Intent
import android.content.pm.ActivityInfo
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModelProvider
import com.apix.app.ui.Home.Movies.data.*
import com.apix.app.ui.Home.Movies.ui.components.BottomNav
import com.apix.app.ui.Home.Movies.ui.components.SideNav
import com.apix.app.ui.Home.Movies.ui.details.DetailScreen
import com.apix.app.ui.Home.Movies.ui.home.DashboardScreen
import com.apix.app.ui.Home.Movies.ui.movies.SectionScreen
import com.apix.app.ui.Home.Movies.ui.search.SearchScreen
import com.apix.app.ui.Home.Movies.ui.settings.SettingsScreen
import com.apix.app.ui.Home.Movies.ui.favorites.FavoritesScreen
import com.apix.app.ui.Home.Movies.ui.theme.APiXTheme
import com.apix.app.ui.Home.Movies.ui.theme.ApixBackground
import com.apix.app.ui.Home.Movies.ui.theme.ApixGold
import com.apix.app.ui.Home.Movies.player.ApixUnifiedPlayback
import com.apix.app.ui.Home.Movies.data.SubtitleData
import com.apix.app.ui.Home.Movies.data.ExtractorLink
import java.util.Collections
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private fun android.content.Context.findApixLauncherActivity(): ApixLauncherActivity? {
    var current: android.content.Context = this
    while (true) {
        if (current is ApixLauncherActivity) return current
        if (current !is android.content.ContextWrapper) return null
        current = current.baseContext
    }
}

private const val PRIMARY_SOURCE_LABEL = "يتم جلب السيرفرات من المصدر الأساسي…"

sealed class ApixRoute {
    data object Home : ApixRoute()
    data object Movies : ApixRoute()
    data object Series : ApixRoute()
    data object Anime : ApixRoute()
    data object Favorites : ApixRoute()
    data object Settings : ApixRoute()
    data object Search : ApixRoute()
    data object Notifications : ApixRoute()
    data object Account : ApixRoute()
    data class Browse(val sectionId: String) : ApixRoute()
    data class Detail(val id: String) : ApixRoute()
    data object History : ApixRoute()
    data object Downloads : ApixRoute()
    data class Download(val id: String, val season: Int?, val episode: Int?) : ApixRoute()
}

class ApixLauncherActivity : ComponentActivity() {
    private val vm by lazy {
        ViewModelProvider(this, ViewModelProvider.AndroidViewModelFactory.getInstance(application))[ApixViewModel::class.java]
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED

        // Keep the system default display mode (no forced 90/120Hz)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                val params = window.attributes
                params.preferredDisplayModeId = 0
                params.preferredRefreshRate = 0f
                window.attributes = params
            } catch (_: Throwable) {}
        }

        val openMovies = intent.getBooleanExtra("open_movies", false)
        val openDownloads = intent.getBooleanExtra(com.apix.app.ui.Home.Movies.downloads.OfflineDownloadService.EXTRA_OPEN_DOWNLOADS, false)
        setContent { APiXTheme { ApixShell(vm, if (openDownloads) "downloads" else if (openMovies) "movies" else "home", downloadsSignal.value) } }
    }

    /** Bumped when a download notification is tapped while this screen is already open. */
    private val downloadsSignal = androidx.compose.runtime.mutableStateOf(0)

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(com.apix.app.ui.Home.Movies.downloads.OfflineDownloadService.EXTRA_OPEN_DOWNLOADS, false)) {
            downloadsSignal.value = downloadsSignal.value + 1
        }
    }

    override fun onResume() {
        super.onResume()
        // Back from the player: refresh "آخر ما تم مشاهدته" with the latest progress.
        vm.refreshHistory()
    }
}

@Composable
private fun ApixShell(vm: ApixViewModel, initialRoute: String, downloadsSignal: Int = 0) {
    val state = vm.state.value
    val configuration = LocalConfiguration.current
    val context = LocalContext.current
    val uiMode = context.resources.configuration.uiMode
    val isTelevision = (uiMode and Configuration.UI_MODE_TYPE_MASK) == Configuration.UI_MODE_TYPE_TELEVISION
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val useSideNav = isTelevision || isLandscape
    val isTv = isTelevision
    val activity = context.findApixLauncherActivity()
    val saveableStateHolder = rememberSaveableStateHolder()

    var routeStack by rememberSaveable(initialRoute) { mutableStateOf(listOf(initialRoute)) }
    var route by remember(initialRoute) { mutableStateOf(parseRoute(initialRoute)) }

    LaunchedEffect(routeStack.lastOrNull()) { route = parseRoute(routeStack.lastOrNull()) }
    val scope = rememberCoroutineScope()
    var resolving by remember { mutableStateOf(false) }
    var resolveLabel by remember { mutableStateOf("") }
    var resolveTitle by remember { mutableStateOf("") }
    var requestGeneration by remember { mutableStateOf(0) }
    var resolveJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var pendingNotificationItem by remember { mutableStateOf<ApixItem?>(null) }
    val notifications = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val pending = pendingNotificationItem
        pendingNotificationItem = null
        if (granted && pending != null) vm.setSeriesNotifications(pending, true)
        else if (!granted) Toast.makeText(context, "لم يتم تفعيل الإشعارات؛ اسمح بها من إعدادات الجهاز", Toast.LENGTH_LONG).show()
    }
    fun toggleNotifications(item: ApixItem, enabled: Boolean) {
        if (enabled && Build.VERSION.SDK_INT >= 33 &&
            androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            pendingNotificationItem = item
            notifications.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        } else vm.setSeriesNotifications(item, enabled)
    }
    DisposableEffect(Unit) { onDispose { resolveJob?.cancel(); ApixUnifiedPlayback.cancel() } }

    fun push(next: ApixRoute) {
        // A movie collection (سلسلة أفلام) always opens its list of films, never a movie page.
        if (next is ApixRoute.Detail && next.id.startsWith("collection:")) {
            push(ApixRoute.Browse("collection:${next.id.removePrefix("collection:")}"))
            return
        }
        val key = routeKey(next)
        if (routeStack.lastOrNull() == key) return
        routeStack = routeStack + key
    }

    LaunchedEffect(downloadsSignal) { if (downloadsSignal > 0) push(ApixRoute.Downloads) }
    // «تفاصيل العمل» chosen in the player's resume prompt (the player closes itself first).
    val detailsRequest by ApixUnifiedPlayback.detailsRequest.collectAsState()
    LaunchedEffect(detailsRequest) {
        val id = detailsRequest ?: return@LaunchedEffect
        ApixUnifiedPlayback.detailsRequest.value = null
        push(ApixRoute.Detail(id))
    }
    LaunchedEffect(Unit) { com.apix.app.ui.Home.Movies.downloads.OfflineDownloadStore.ensureLoaded(context) }
    val offlineDownloads by com.apix.app.ui.Home.Movies.downloads.OfflineDownloadStore.downloads.collectAsState()

    /** Any known copy of an item (catalog, search, favourites, opened pages). */
    fun findItem(id: String): ApixItem? = state.catalog.itemById(id)
        ?: state.searchResults.firstOrNull { it.id == id }
        ?: state.favoriteItems.firstOrNull { it.id == id }
        ?: state.dynamicItems.firstOrNull { it.id == id }

    fun openDownload(item: ApixItem, season: Int?, episode: Int?) {
        vm.registerDynamicItem(item)
        push(ApixRoute.Download(item.id, season, episode))
    }

    fun replaceRoot(next: ApixRoute) {
        routeStack = listOf(routeKey(next))
    }

    fun popOne(): Boolean {
        if (routeStack.size <= 1) return false
        routeStack = routeStack.dropLast(1)
        return true
    }

    fun startPlayback(item: ApixItem, season: Int?, episode: Int?, inPlayer: Boolean = false) {
        requestGeneration++
        val generation = requestGeneration
        resolveJob?.cancel()
        resolving = true
        resolveLabel = "جاري جلب المصادر…"
        resolveTitle = item.title

        val links = Collections.synchronizedList(mutableListOf<ExtractorLink>())
        val subs = Collections.synchronizedList(mutableListOf<SubtitleData>())
        var launched = false

        val label = buildString {
            append(item.title)
            if (season != null && episode != null) append(" • S${season}E${episode}")
            else if (episode != null) append(" • E${episode}")
        }
        val isMovie = season == null && episode == null
        val progressKey = WatchHistoryStore.progressKey(item.id, season, episode)
        vm.recordWatch(item, season, episode)
        ApixUnifiedPlayback.onCancel = { requestGeneration++; resolveJob?.cancel() }
        if (item.kind != ApixKind.MOVIE && season != null && episode != null && item.seasons.any { it.episodes.isNotEmpty() }) {
            com.apix.app.ui.screens.EpisodeNavigator.set(
                com.apix.app.ui.screens.EpisodeNavState(
                    seasons = item.seasons.map { s ->
                        com.apix.app.ui.screens.NavSeason(s.number, s.title,
                            s.episodes.map { com.apix.app.ui.screens.NavEpisode(it.number, it.title, it.isLocked) })
                    },
                    season = season,
                    episode = episode,
                    onPlay = { se, ep -> startPlayback(item, se, ep, inPlayer = true) },
                )
            )
        } else {
            com.apix.app.ui.screens.EpisodeNavigator.clear()
        }
        val playerOpened = if (inPlayer) {
            ApixUnifiedPlayback.switchWaiting(label, progressKey, isMovie, item.id, item.title); true
        } else ApixUnifiedPlayback.launchWaiting(context, label, progressKey, isMovie, item.id, item.title)
        if (!playerOpened) {
            resolving = false
            Toast.makeText(context, "تعذر فتح مشغل الفيديو", Toast.LENGTH_LONG).show()
            return
        }

        resolveJob = scope.launch {
            val requestScope = this
            var launchJob: kotlinx.coroutines.Job? = null
            val doLaunch: () -> Unit = {
                if (generation == requestGeneration && links.isNotEmpty()) {
                    launched = true
                    resolving = false
                    resolveLabel = ""
                    ApixUnifiedPlayback.launch(
                        context = context,
                        title = label,
                        links = synchronized(links) { links.toList() },
                        subtitles = synchronized(subs) { subs.toList() },
                        progressKey = progressKey,
                        isMovie = isMovie,
                    )
                }
            }
            try {
                resolveLabel = PRIMARY_SOURCE_LABEL
                vm.resolvePlaybackStreaming(
                    item, season, episode,
                    onLink = { link ->
                        links.add(link)
                        requestScope.launch(Dispatchers.Main) {
                            if (generation != requestGeneration) return@launch
                            if (launched) {
                                doLaunch()
                            } else {
                                val currentLinks = synchronized(links) { links.toList() }
                                val hasAnimeSource1 = currentLinks.any {
                                    it.sourceId == "anime_aniembed" || it.source.contains("مصدر رئيسي 1")
                                }
                                val hasAnimeSource2 = currentLinks.any {
                                    it.sourceId == "anime_animeembed" || it.source.contains("مصدر رئيسي 2")
                                }
                                // Identity by stable sourceId (1 Vidy, 2 VixSrc, 3 VidQueen, 4 CinemaOS),
                                // never by label text: Vidy's label "سيرفر الرئيسي" never matched
                                // "سيرفر الأساسي", while VixSrc's "سيرفر الأساسي 2" counted as server 1.
                                val slots = currentLinks.mapNotNull { com.apix.app.ui.Home.Movies.player.ApixUnifiedPlayback.primarySlot(it) }.toSet()
                                val hasServer1 = 1 in slots
                                val hasServer2 = 2 in slots
                                val hasExtraServer = 3 in slots || 4 in slots
                                val isAnimeItem = item.isAnime() || item.kind == ApixKind.ANIME || item.isAniList() || item.aniListId > 0
                                val primaryReady = if (isAnimeItem) {
                                    hasAnimeSource1 && hasAnimeSource2
                                } else {
                                    (hasServer1 && hasServer2) || (isMovie && hasExtraServer && (hasServer1 || hasServer2))
                                }
                                if (primaryReady) {
                                    launchJob?.cancel()
                                    doLaunch()
                                } else if (launchJob == null) {
                                    val graceMs = if (isAnimeItem) 2_800L else 1_600L
                                    launchJob = requestScope.launch(Dispatchers.Main) {
                                        kotlinx.coroutines.delay(graceMs)
                                        if (generation == requestGeneration && !launched && links.isNotEmpty()) {
                                            doLaunch()
                                        }
                                    }
                                }
                            }
                        }
                    },
                    onSub = { sub ->
                        subs.add(sub)
                        requestScope.launch(Dispatchers.Main) {
                            if (generation == requestGeneration && launched && links.isNotEmpty()) {
                                doLaunch()
                            }
                        }
                    },
                    // Internal extractor stages (Vidy/VixSrc/API checks) are never shown to viewers.
                    onProgress = { _ -> requestScope.launch(Dispatchers.Main) {
                        if (generation == requestGeneration && resolving) resolveLabel = PRIMARY_SOURCE_LABEL
                    } },
                    cinemaOsActivity = activity,
                )
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) {
                Log.w("Movies", "Playback resolution failed", e)
            }
            if (generation != requestGeneration) return@launch
            resolving = false
            resolveLabel = ""

            if (!launched) {
                if (links.isNotEmpty()) {
                    doLaunch()
                } else {
                    val message = "لم يتم العثور على مصدر مشاهدة متاح لهذا العمل."
                    ApixUnifiedPlayback.closeWaiting(context)
                    Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                }
            }

            // Arabic safety check: every lookup has finished and the player is running. Wait
            // 3 s; if no Arabic subtitle reached the player for any reason, search again for
            // Arabic only (free engines + paid APIs) in the background and hand it to the player.
            if (launched) {
                kotlinx.coroutines.delay(3_000L)
                val hasArabicNow = SubtitleApiFallback.hasArabic(synchronized(subs) { subs.toList() })
                if (generation == requestGeneration && !hasArabicNow) {
                    var relaunchJob: kotlinx.coroutines.Job? = null
                    try {
                        vm.rescueArabicSubtitles(item, season, episode) { sub ->
                            subs.add(sub)
                            requestScope.launch(Dispatchers.Main) {
                                if (generation != requestGeneration) return@launch
                                // Several tracks can arrive together: refresh the player once.
                                relaunchJob?.cancel()
                                relaunchJob = requestScope.launch(Dispatchers.Main) {
                                    kotlinx.coroutines.delay(400L)
                                    doLaunch()
                                }
                            }
                        }
                    } catch (e: CancellationException) { throw e
                    } catch (e: Exception) {
                        Log.w("Movies", "Arabic safety check failed", e)
                    }
                }
            }
        }
    }

    fun openPlay(item: ApixItem) {
        val firstEpisode = item.seasons.firstOrNull()?.episodes?.firstOrNull()
        startPlayback(item, firstEpisode?.season, firstEpisode?.number)
    }

    fun openPlayEpisode(item: ApixItem, episode: ApixEpisode) = startPlayback(item, episode.season, episode.number)

    /** Freshest known copy of a history item (with episode lists when loaded), else the saved one. */
    fun historyItem(entry: WatchHistoryEntry): ApixItem {
        val candidates = listOfNotNull(state.catalog.itemById(entry.id)) +
            state.dynamicItems.filter { it.id == entry.id } +
            state.favoriteItems.filter { it.id == entry.id } +
            state.searchResults.filter { it.id == entry.id }
        return candidates.firstOrNull { it.seasons.any { s -> s.episodes.isNotEmpty() } }
            ?: candidates.firstOrNull()?.let { found -> if (found.seasons.isEmpty()) found.copy(seasons = entry.item.seasons) else found }
            ?: entry.item
    }

    fun resumeHistory(entry: WatchHistoryEntry) {
        val item = historyItem(entry)
        if (item.kind == ApixKind.MOVIE || item.isAnimeMovie() || !entry.isEpisode) startPlayback(item, null, null)
        else startPlayback(item, entry.season ?: 1, entry.episode)
    }

    fun openHistoryDetails(entry: WatchHistoryEntry) {
        vm.registerDynamicItem(historyItem(entry))
        push(ApixRoute.Detail(entry.id))
    }

    BackHandler(enabled = true) {
        if (resolving) {
            requestGeneration++
            resolveJob?.cancel()
            resolving = false
            resolveLabel = ""
            return@BackHandler
        }
        if (!popOne()) {
            (context as? Activity)?.finish()
        }
    }

    val currentRoute = route
    val currentTab = when (currentRoute) {
        ApixRoute.Home -> ApixTab.HOME
        ApixRoute.Movies -> ApixTab.MOVIES
        is ApixRoute.Browse -> when (routeSectionKind(state, currentRoute.sectionId)) {
            ApixKind.MOVIE -> ApixTab.MOVIES
            ApixKind.SERIES -> ApixTab.SERIES
            ApixKind.ANIME -> ApixTab.ANIME
            null -> ApixTab.HOME
        }
        ApixRoute.Series -> ApixTab.SERIES
        ApixRoute.Anime -> ApixTab.ANIME
        ApixRoute.Favorites -> ApixTab.FAVORITES
        ApixRoute.Settings -> ApixTab.SETTINGS
        else -> ApixTab.HOME
    }
    val onTab: (ApixTab) -> Unit = { tab ->
        requestGeneration++
        resolveJob?.cancel()
        resolving = false
        replaceRoot(
            when (tab) {
                ApixTab.HOME -> ApixRoute.Home
                ApixTab.MOVIES -> ApixRoute.Movies
                ApixTab.SERIES -> ApixRoute.Series
                ApixTab.ANIME -> ApixRoute.Anime
                ApixTab.FAVORITES -> ApixRoute.Favorites
                ApixTab.SETTINGS -> ApixRoute.Settings
            },
        )
    }

    // Full-app theme: a route whose screen the active theme defines is drawn by the theme
    // (with the theme's own tab bar); every other route keeps its Classic screen.
    fun themedFor(r: ApixRoute): com.apix.theme.core.ThemePackage? {
        val screenId = when (r) {
            ApixRoute.Home -> "movies.home"
            ApixRoute.Movies, ApixRoute.Series, ApixRoute.Anime, is ApixRoute.Browse -> "movies.section"
            ApixRoute.Favorites -> "favorites"
            ApixRoute.Search -> "media.search"
            is ApixRoute.Detail -> "media.detail"
            ApixRoute.Settings -> "settings"
            else -> null
        } ?: return null
        return com.apix.app.theme.AndroidThemeEngine.activeFor(context, screenId)
    }
    val themedNav = com.apix.app.ui.Home.Movies.ui.themed.MoviesNav(
        state = { state }, onTab = onTab, onOpenItem = { push(ApixRoute.Detail(it)) }, onOpenSection = { push(ApixRoute.Browse(it)) },
        onRegister = vm::registerDynamicItem, onSearch = { push(ApixRoute.Search) }, onHistory = { push(ApixRoute.History) },
        onBack = { if (!popOne()) (context as? Activity)?.finish() },
    )

    @Composable
    fun ContentBody(modifier: Modifier) {
        saveableStateHolder.SaveableStateProvider(routeKey(route)) {
            Box(modifier = modifier.statusBarsPadding()) {
                when (val current = route) {
                    ApixRoute.Home -> themedFor(current)?.let { pkg -> com.apix.app.ui.Home.Movies.ui.themed.ThemedMoviesHome(pkg, state, themedNav, onPlay = ::openPlay, onFavorite = vm::toggleFavorite, onResumeHistory = ::resumeHistory, onRemoveHistory = { vm.removeFromHistory(it.id) }, onEnsureBrowse = vm::ensureBrowse) } ?: DashboardScreen(state, isTv, onOpen = { r -> if (r is ApixRoute.Detail && state.watchHistory.any { it.id == r.id } && state.catalog.itemById(r.id) == null) openHistoryDetails(state.watchHistory.first { it.id == r.id }) else push(r) }, onPlay = ::openPlay, onFavorite = vm::toggleFavorite, onSearch = { push(ApixRoute.Search) }, onResumeHistory = ::resumeHistory, onRemoveHistory = { vm.removeFromHistory(it.id) }, onEnsureBrowse = vm::ensureBrowse, onRegisterItem = vm::registerDynamicItem)
                    ApixRoute.History -> com.apix.app.ui.Home.Movies.ui.history.WatchHistoryScreen(
                        entries = state.watchHistory, isTv = isTv, onBack = { popOne() },
                        onResume = ::resumeHistory, onOpenDetails = ::openHistoryDetails,
                        onRemove = { vm.removeFromHistory(it.id) }, onClearAll = vm::clearHistory, state = state,
                    )
                    ApixRoute.Movies -> themedFor(current)?.let { pkg -> com.apix.app.ui.Home.Movies.ui.themed.ThemedMoviesSection(pkg, "الأفلام", ApixKind.MOVIE, state, null, themedNav, onFavorite = vm::toggleFavorite, onLoadMore = vm::loadMore, onEnsureBrowse = vm::ensureBrowse, onSort = vm::sortSections) } ?: SectionScreen("الأفلام", ApixKind.MOVIE, state, onBack = { popOne() }, onOpenItem = { push(ApixRoute.Detail(it)) }, onPlay = ::openPlay, onFavorite = vm::toggleFavorite, onLoadMore = vm::loadMore, onOpenSection = { push(ApixRoute.Browse(it)) }, onRegisterItem = vm::registerDynamicItem, onEnsureBrowse = vm::ensureBrowse, onSort = vm::sortSections)
                    ApixRoute.Series -> themedFor(current)?.let { pkg -> com.apix.app.ui.Home.Movies.ui.themed.ThemedMoviesSection(pkg, "المسلسلات", ApixKind.SERIES, state, null, themedNav, onFavorite = vm::toggleFavorite, onLoadMore = vm::loadMore, onEnsureBrowse = vm::ensureBrowse, onSort = vm::sortSections) } ?: SectionScreen("المسلسلات", ApixKind.SERIES, state, onBack = { popOne() }, onOpenItem = { push(ApixRoute.Detail(it)) }, onPlay = ::openPlay, onFavorite = vm::toggleFavorite, onLoadMore = vm::loadMore, onOpenSection = { push(ApixRoute.Browse(it)) }, onRegisterItem = vm::registerDynamicItem, onEnsureBrowse = vm::ensureBrowse, onSort = vm::sortSections)
                    ApixRoute.Anime -> themedFor(current)?.let { pkg -> com.apix.app.ui.Home.Movies.ui.themed.ThemedMoviesSection(pkg, "الأنمي", ApixKind.ANIME, state, null, themedNav, onFavorite = vm::toggleFavorite, onLoadMore = vm::loadMore, onEnsureBrowse = vm::ensureBrowse, onSort = vm::sortSections) } ?: SectionScreen("الأنمي", ApixKind.ANIME, state, onBack = { popOne() }, onOpenItem = { push(ApixRoute.Detail(it)) }, onPlay = ::openPlay, onFavorite = vm::toggleFavorite, onLoadMore = vm::loadMore, onOpenSection = { push(ApixRoute.Browse(it)) }, onRegisterItem = vm::registerDynamicItem, onEnsureBrowse = vm::ensureBrowse, onSort = vm::sortSections)
                    ApixRoute.Settings -> themedFor(current)?.let { pkg -> com.apix.app.ui.Home.Movies.ui.themed.ThemedMoviesSettings(pkg, state, themedNav, downloadsCount = offlineDownloads.count { it.status == com.apix.app.ui.Home.Movies.downloads.DownloadStatus.COMPLETED }, onFavorites = { push(ApixRoute.Favorites) }, onDownloads = { push(ApixRoute.Downloads) }, onNotifications = { push(ApixRoute.Notifications) }, onAccount = { push(ApixRoute.Account) }, onHistory = { push(ApixRoute.History) }, onReload = { vm.reload(true) }) } ?: SettingsScreen(state, onBack = { popOne() }, onToggleLanguage = vm::setLanguage, onToggleDownloads = vm::setDownloadsEnabled, onToggleBypass = vm::setBypassIsp, onReload = { vm.reload(true) }, onFavorites = { push(ApixRoute.Favorites) }, onNotifications = { push(ApixRoute.Notifications) }, onAccount = { push(ApixRoute.Account) }, onDownloads = { push(ApixRoute.Downloads) }, downloadsCount = offlineDownloads.count { it.status == com.apix.app.ui.Home.Movies.downloads.DownloadStatus.COMPLETED })
                    ApixRoute.Notifications -> com.apix.app.ui.Home.Movies.ui.settings.NotificationsScreen(state, onBack = { popOne() }, onOpen = { push(ApixRoute.Detail(it)) }, onUnfollow = vm::unfollowNotification)
                    ApixRoute.Account -> com.apix.app.ui.Home.Movies.ui.settings.AccountScreen(onBack = { popOne() })
                    ApixRoute.Favorites -> themedFor(current)?.let { pkg -> com.apix.app.ui.Home.Movies.ui.themed.ThemedFavorites(pkg, state, themedNav, onFavorite = vm::toggleFavorite) } ?: FavoritesScreen(state, onBack = { popOne() }, onOpen = { push(ApixRoute.Detail(it)) }, onCollection = { push(ApixRoute.Browse(it)) }, onFavorite = vm::toggleFavorite)
                    ApixRoute.Search -> themedFor(current)?.let { pkg -> com.apix.app.ui.Home.Movies.ui.themed.ThemedMediaSearch(pkg, state, themedNav, onPlay = ::openPlay, onFavorite = vm::toggleFavorite, onSearch = vm::search, onLoadMore = vm::searchMore) } ?: SearchScreen(state, onBack = { popOne() }, onOpenItem = { push(ApixRoute.Detail(it)) }, onPlay = ::openPlay, onFavorite = vm::toggleFavorite, onSearch = vm::search, onLoadMore = vm::searchMore)
                    is ApixRoute.Browse -> {
                        val section = state.catalog.sectionById(current.sectionId)
                        themedFor(current)?.let { pkg -> com.apix.app.ui.Home.Movies.ui.themed.ThemedMoviesSection(pkg, section?.title ?: "القائمة", section?.kind ?: ApixKind.MOVIE, state, current.sectionId, themedNav, onFavorite = vm::toggleFavorite, onLoadMore = vm::loadMore, onEnsureBrowse = vm::ensureBrowse, onSort = vm::sortSections) } ?: SectionScreen(section?.title ?: "القائمة", section?.kind ?: ApixKind.MOVIE, state, sectionId = current.sectionId, onBack = { popOne() }, onOpenItem = { push(ApixRoute.Detail(it)) }, onPlay = ::openPlay, onFavorite = vm::toggleFavorite, onLoadMore = vm::loadMore, onOpenSection = { push(ApixRoute.Browse(it)) }, onRegisterItem = vm::registerDynamicItem, onEnsureBrowse = vm::ensureBrowse, onSort = vm::sortSections)
                    }
                    is ApixRoute.Detail -> themedFor(current)?.let { pkg -> com.apix.app.ui.Home.Movies.ui.themed.ThemedMediaDetail(pkg, state, current.id, themedNav, onPlay = ::openPlay, onPlayEpisode = ::openPlayEpisode, onLoadEpisodes = vm::ensureEpisodes, onFavorite = vm::toggleFavorite, onLoadItem = vm::loadItemById, onNotifications = ::toggleNotifications, onDownload = ::openDownload, onRefreshEpisodes = vm::refreshEpisodes, onLoadSimilar = vm::ensureSimilar) } ?: DetailScreen(state, current.id, onBack = { popOne() }, onOpenItem = { push(ApixRoute.Detail(it)) }, onPlay = ::openPlay, onPlayEpisode = ::openPlayEpisode, onLoadEpisodes = vm::ensureEpisodes, onFavorite = vm::toggleFavorite, onLoadItem = vm::loadItemById, onNotifications = ::toggleNotifications, onDownload = ::openDownload, onRefreshEpisodes = vm::refreshEpisodes, onLoadSimilar = vm::ensureSimilar, onRegisterItem = vm::registerDynamicItem)
                    ApixRoute.Downloads -> com.apix.app.ui.Home.Movies.downloads.DownloadsScreen(isTv = isTv, onBack = { popOne() })
                    is ApixRoute.Download -> {
                        val dlItem = findItem(current.id)
                        if (dlItem == null) {
                            LaunchedEffect(current.id) { popOne() }
                        } else {
                            com.apix.app.ui.Home.Movies.downloads.DownloadSourceScreen(
                                item = dlItem, season = current.season, episode = current.episode, vm = vm,
                                activity = activity, isTv = isTv, onBack = { popOne() },
                                onOpenDownloads = { popOne(); push(ApixRoute.Downloads) },
                            )
                        }
                    }
                }
            }
        }
    }

  Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().background(ApixBackground)) {
        AnimatedVisibility(visible = state.booting || state.loading || resolving) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp)) {
                Text(if (resolving) resolveLabel.ifBlank { "جاري البحث" } else state.bootLabel.ifBlank { "جاري التحميل" }, color = ApixGold, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(progress = { state.bootProgress.coerceIn(0.02f, 1f) }, modifier = Modifier.fillMaxWidth(), color = ApixGold, trackColor = Color(0xFF2A2A2A))
            }
        }
        val activeRoute = route
        val isDedicatedScreen = themedFor(activeRoute) != null || activeRoute is ApixRoute.Detail || activeRoute is ApixRoute.Search ||
            activeRoute is ApixRoute.Download || activeRoute is ApixRoute.Downloads ||
            (activeRoute is ApixRoute.Browse && (activeRoute.sectionId.startsWith("collection:") || activeRoute.sectionId.startsWith("studio:") || activeRoute.sectionId.startsWith("genre:") || activeRoute.sectionId.startsWith("creator:") || activeRoute.sectionId == com.apix.app.ui.Home.Movies.data.ApixCreators.LIST_KEY)) ||
            (activeRoute is ApixRoute.Browse && activeRoute.sectionId == com.apix.app.ui.Home.Movies.data.ApixSectionCategory.MOVIE_COLLECTIONS.key)
        if (isDedicatedScreen) {
            // Full-Screen Dedicated Screen for Detail: hide side nav and bottom nav completely
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                ContentBody(Modifier.fillMaxSize())
            }
        } else if (useSideNav) {
            // RTL SideNav on far right
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                Row(Modifier.weight(1f).fillMaxWidth()) {
                    SideNav(currentTab, onTab, Modifier.fillMaxHeight().width(196.dp).navigationBarsPadding().statusBarsPadding())
                    Box(Modifier.fillMaxHeight().width(1.dp).background(Color(0xFF1E1E1E)))
                    ContentBody(Modifier.weight(1f).fillMaxHeight())
                }
            }
        } else {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                ContentBody(Modifier.weight(1f).fillMaxWidth())
                BottomNav(currentTab, onTab, modifier = Modifier.navigationBarsPadding())
            }
        }
    }

  }
}

private fun routeKey(route: ApixRoute): String = when (route) {
    ApixRoute.Home -> "home"
    ApixRoute.Movies -> "movies"
    ApixRoute.Series -> "series"
    ApixRoute.Anime -> "anime"
    ApixRoute.Favorites -> "favorites"
    ApixRoute.Settings -> "settings"
    ApixRoute.Search -> "search"
    ApixRoute.Notifications -> "notifications"
    ApixRoute.Account -> "account"
    ApixRoute.History -> "history"
    is ApixRoute.Browse -> "browse:${route.sectionId}"
    is ApixRoute.Detail -> "detail:${route.id}"
    ApixRoute.Downloads -> "downloads"
    is ApixRoute.Download -> "download:${route.season ?: -1}:${route.episode ?: -1}:${route.id}"
}

private fun parseRoute(key: String?): ApixRoute = when {
    key == "movies" -> ApixRoute.Movies
    key == "series" -> ApixRoute.Series
    key == "anime" -> ApixRoute.Anime
    key == "favorites" -> ApixRoute.Favorites
    key == "settings" -> ApixRoute.Settings
    key == "search" -> ApixRoute.Search
    key == "notifications" -> ApixRoute.Notifications
    key == "account" -> ApixRoute.Account
    key == "history" -> ApixRoute.History
    key?.startsWith("browse:") == true -> ApixRoute.Browse(key.removePrefix("browse:"))
    key?.startsWith("detail:") == true -> ApixRoute.Detail(key.removePrefix("detail:"))
    key == "downloads" -> ApixRoute.Downloads
    key?.startsWith("download:") == true -> {
        val parts = key.removePrefix("download:").split(":", limit = 3)
        ApixRoute.Download(
            id = parts.getOrElse(2) { "" },
            season = parts.getOrNull(0)?.toIntOrNull()?.takeIf { it >= 0 },
            episode = parts.getOrNull(1)?.toIntOrNull()?.takeIf { it >= 0 },
        )
    }
    else -> ApixRoute.Home
}

private fun routeSectionKind(state: ApixUiState, sectionId: String): ApixKind? = state.catalog.sectionById(sectionId)?.kind
