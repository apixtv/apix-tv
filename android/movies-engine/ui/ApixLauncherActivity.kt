package com.lagradost.cloudstream3.apix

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
import com.lagradost.cloudstream3.apix.data.*
import com.lagradost.cloudstream3.apix.ui.components.BottomNav
import com.lagradost.cloudstream3.apix.ui.components.SideNav
import com.lagradost.cloudstream3.apix.ui.details.DetailScreen
import com.lagradost.cloudstream3.apix.ui.home.DashboardScreen
import com.lagradost.cloudstream3.apix.ui.movies.SectionScreen
import com.lagradost.cloudstream3.apix.ui.search.SearchScreen
import com.lagradost.cloudstream3.apix.ui.settings.SettingsScreen
import com.lagradost.cloudstream3.apix.ui.theme.APiXTheme
import com.lagradost.cloudstream3.apix.ui.theme.ApixBackground
import com.lagradost.cloudstream3.apix.ui.theme.ApixGold
import com.lagradost.cloudstream3.apix.player.ApixUnifiedPlayback
import com.lagradost.cloudstream3.ui.player.SubtitleData
import com.lagradost.cloudstream3.utils.ExtractorLink
import java.util.Collections
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

sealed class ApixRoute {
    data object Home : ApixRoute()
    data object Movies : ApixRoute()
    data object Series : ApixRoute()
    data object Anime : ApixRoute()
    data object Settings : ApixRoute()
    data object Search : ApixRoute()
    data class Browse(val sectionId: String) : ApixRoute()
    data class Detail(val id: String) : ApixRoute()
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
        setContent { APiXTheme { ApixShell(vm, if (openMovies) "movies" else "home") } }
    }
}

@Composable
private fun ApixShell(vm: ApixViewModel, initialRoute: String) {
    val state = vm.state.value
    val configuration = LocalConfiguration.current
    val context = LocalContext.current
    val uiMode = context.resources.configuration.uiMode
    val isTelevision = (uiMode and Configuration.UI_MODE_TYPE_MASK) == Configuration.UI_MODE_TYPE_TELEVISION
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val useSideNav = isTelevision || isLandscape
    val isTv = isTelevision
    val activity = context as? ApixLauncherActivity
    val saveableStateHolder = rememberSaveableStateHolder()

    var routeStack by rememberSaveable(initialRoute) { mutableStateOf(listOf(initialRoute)) }
    var route by remember(initialRoute) { mutableStateOf(parseRoute(initialRoute)) }

    LaunchedEffect(routeStack.lastOrNull()) { route = parseRoute(routeStack.lastOrNull()) }
    LaunchedEffect(state.loading, state.catalog.updatedAt, state.catalog.extensions.size) {
        if (activity != null && !state.loading) vm.syncExtensions(activity)
    }

    val scope = rememberCoroutineScope()
    var resolving by remember { mutableStateOf(false) }
    var resolveLabel by remember { mutableStateOf("") }
    var resolveTitle by remember { mutableStateOf("") }
    var requestGeneration by remember { mutableStateOf(0) }
    var resolveJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val notifications = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) { /* In-app progress is independent of notification permission. */ }
    DisposableEffect(Unit) { onDispose { resolveJob?.cancel() } }

    fun push(next: ApixRoute) {
        val key = routeKey(next)
        if (routeStack.lastOrNull() == key) return
        routeStack = routeStack + key
    }

    fun replaceRoot(next: ApixRoute) {
        routeStack = listOf(routeKey(next))
    }

    fun popOne(): Boolean {
        if (routeStack.size <= 1) return false
        routeStack = routeStack.dropLast(1)
        return true
    }

    fun startPlayback(item: ApixItem, season: Int?, episode: Int?) {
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
        val progressKey = "${item.id}_s${season ?: 0}_e${episode ?: 0}"

        resolveJob = scope.launch {
            val requestScope = this
            try {
                val activity = context as? Activity
                // Only block on the extension sync when nothing is loaded yet; otherwise searching
                // starts immediately with the providers already in memory.
                if (activity != null && vm.state.value.providerCount == 0) {
                    resolveLabel = "تجهيز المصادر…"
                    vm.ensureExtensionsLoaded(activity)
                }
                resolveLabel = "جاري البحث في الإضافات…"
                vm.resolvePlaybackStreaming(
                    item, season, episode,
                    onLink = { link ->
                        links.add(link)
                        requestScope.launch(Dispatchers.Main) {
                        if (generation != requestGeneration) return@launch
                        if (!launched && links.isNotEmpty()) {
                            launched = true
                            resolving = false
                            resolveLabel = ""
                            ApixUnifiedPlayback.launch(
                                context = context,
                                title = label,
                                links = synchronized(links) { links.toList() },
                                subtitles = synchronized(subs) { subs.toList() },
                                progressKey = progressKey,
                            )
                        }
                        }
                    },
                    onSub = { sub -> subs.add(sub) },
                    onProgress = { progress -> requestScope.launch(Dispatchers.Main) {
                        if (generation == requestGeneration) resolveLabel = progress
                    } },
                )
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) {
                com.lagradost.cloudstream3.plugins.ExtensionDiagnostics.failure("playback", item.title, e)
            }
            if (generation != requestGeneration) return@launch
            resolving = false
            resolveLabel = ""

            if (!launched) {
                if (links.isNotEmpty()) {
                    launched = true
                    ApixUnifiedPlayback.launch(
                        context = context,
                        title = label,
                        links = links.toList(),
                        subtitles = subs.toList(),
                        progressKey = progressKey,
                    )
                } else {
                    val message = if (vm.state.value.providerCount == 0) {
                        "لم يتم تحميل أي إضافة/مصدر. تحقق من روابط المستودعات والاتصال ثم أعد المزامنة."
                    } else {
                        "لم تُرجع الإضافات مصدراً لهذا العنوان. تحقق من الاسم أو جرّب عنواناً آخر."
                    }
                    Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    fun openPlay(item: ApixItem) {
        val firstEpisode = item.seasons.firstOrNull()?.episodes?.firstOrNull()
        startPlayback(item, firstEpisode?.season, firstEpisode?.number)
    }

    fun openPlayEpisode(item: ApixItem, episode: ApixEpisode) = startPlayback(item, episode.season, episode.number)

    BackHandler(enabled = true) {
        if (resolving) {
            requestGeneration++
            resolveJob?.cancel()
            vm.cancelExtensionSync()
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
                ApixTab.SETTINGS -> ApixRoute.Settings
            },
        )
    }

    @Composable
    fun ContentBody(modifier: Modifier) {
        saveableStateHolder.SaveableStateProvider(routeKey(route)) {
            Box(modifier = modifier.statusBarsPadding()) {
                when (val current = route) {
                    ApixRoute.Home -> DashboardScreen(state, isTv, onOpen = ::push, onPlay = ::openPlay, onFavorite = vm::toggleFavorite, onSearch = { push(ApixRoute.Search) })
                    ApixRoute.Movies -> SectionScreen("الأفلام", ApixKind.MOVIE, state, onBack = { popOne() }, onOpenItem = { push(ApixRoute.Detail(it)) }, onPlay = ::openPlay, onFavorite = vm::toggleFavorite, onLoadMore = vm::loadMore, onOpenSection = { push(ApixRoute.Browse(it)) })
                    ApixRoute.Series -> SectionScreen("المسلسلات", ApixKind.SERIES, state, onBack = { popOne() }, onOpenItem = { push(ApixRoute.Detail(it)) }, onPlay = ::openPlay, onFavorite = vm::toggleFavorite, onLoadMore = vm::loadMore, onOpenSection = { push(ApixRoute.Browse(it)) })
                    ApixRoute.Anime -> SectionScreen("الأنمي", ApixKind.ANIME, state, onBack = { popOne() }, onOpenItem = { push(ApixRoute.Detail(it)) }, onPlay = ::openPlay, onFavorite = vm::toggleFavorite, onLoadMore = vm::loadMore, onOpenSection = { push(ApixRoute.Browse(it)) })
                    ApixRoute.Settings -> SettingsScreen(state, onBack = { popOne() }, onToggleLanguage = vm::setLanguage, onToggleDownloads = vm::setDownloadsEnabled, onToggleBypass = vm::setBypassIsp, onReload = { vm.reload(true) }, onSyncExtensions = {
                        if (activity != null) {
                            if (Build.VERSION.SDK_INT >= 33 && androidx.core.content.ContextCompat.checkSelfPermission(context,
                                    android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                                notifications.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                            }
                            vm.syncExtensions(activity, force = true)
                        }
                    }, onCancelSync = vm::cancelExtensionSync)
                    ApixRoute.Search -> SearchScreen(state, onBack = { popOne() }, onOpenItem = { push(ApixRoute.Detail(it)) }, onPlay = ::openPlay, onFavorite = vm::toggleFavorite, onSearch = vm::search, onLoadMore = vm::searchMore)
                    is ApixRoute.Browse -> {
                        val section = state.catalog.sectionById(current.sectionId)
                        SectionScreen(section?.title ?: "القائمة", section?.kind ?: ApixKind.MOVIE, state, sectionId = current.sectionId, onBack = { popOne() }, onOpenItem = { push(ApixRoute.Detail(it)) }, onPlay = ::openPlay, onFavorite = vm::toggleFavorite, onLoadMore = vm::loadMore, onOpenSection = { push(ApixRoute.Browse(it)) })
                    }
                    is ApixRoute.Detail -> DetailScreen(state, current.id, onBack = { popOne() }, onOpenItem = { push(ApixRoute.Detail(it)) }, onPlay = ::openPlay, onPlayEpisode = ::openPlayEpisode, onLoadEpisodes = vm::ensureEpisodes, onFavorite = vm::toggleFavorite)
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
        val isDedicatedScreen = activeRoute is ApixRoute.Detail || activeRoute is ApixRoute.Search ||
            (activeRoute is ApixRoute.Browse && (activeRoute.sectionId.startsWith("collection:") || activeRoute.sectionId.startsWith("studio:"))) ||
            (activeRoute is ApixRoute.Browse && activeRoute.sectionId == com.lagradost.cloudstream3.apix.data.ApixSectionCategory.MOVIE_COLLECTIONS.key)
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
    // Player-style screen shown the instant playback is requested; sources keep resolving behind it.
    if (resolving) {
        Box(
            Modifier.fillMaxSize().background(Color.Black).clickable(enabled = false) {},
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                androidx.compose.material3.CircularProgressIndicator(color = ApixGold, strokeWidth = 3.dp)
                Spacer(Modifier.height(18.dp))
                if (resolveTitle.isNotBlank()) {
                    Text(resolveTitle, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                }
                Text(resolveLabel.ifBlank { "جاري جلب المصادر…" }, color = ApixGold, fontSize = 13.sp)
                Spacer(Modifier.height(10.dp))
                Text("اضغط رجوع للإلغاء", color = Color(0xFF8A8A8A), fontSize = 11.sp)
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
    ApixRoute.Settings -> "settings"
    ApixRoute.Search -> "search"
    is ApixRoute.Browse -> "browse:${route.sectionId}"
    is ApixRoute.Detail -> "detail:${route.id}"
}

private fun parseRoute(key: String?): ApixRoute = when {
    key == "movies" -> ApixRoute.Movies
    key == "series" -> ApixRoute.Series
    key == "anime" -> ApixRoute.Anime
    key == "settings" -> ApixRoute.Settings
    key == "search" -> ApixRoute.Search
    key?.startsWith("browse:") == true -> ApixRoute.Browse(key.removePrefix("browse:"))
    key?.startsWith("detail:") == true -> ApixRoute.Detail(key.removePrefix("detail:"))
    else -> ApixRoute.Home
}

private fun routeSectionKind(state: ApixUiState, sectionId: String): ApixKind? = state.catalog.sectionById(sectionId)?.kind
