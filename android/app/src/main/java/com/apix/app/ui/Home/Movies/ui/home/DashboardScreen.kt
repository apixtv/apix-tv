package com.apix.app.ui.Home.Movies.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.apix.app.ui.Home.Movies.ApixRoute
import com.apix.app.ui.Home.Movies.data.*
import com.apix.app.ui.Home.Movies.ui.components.*
import com.apix.app.ui.Home.Movies.ui.theme.*
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.*

@Composable
fun DashboardScreen(
    state: ApixUiState,
    isTv: Boolean,
    onOpen: (ApixRoute) -> Unit,
    onPlay: (ApixItem) -> Unit,
    onFavorite: (String) -> Unit,
    onSearch: () -> Unit,
    onResumeHistory: (WatchHistoryEntry) -> Unit = {},
    onRemoveHistory: (WatchHistoryEntry) -> Unit = {},
) {
    val isForeignMovie: (ApixItem) -> Boolean = { item ->
        item.kind == ApixKind.MOVIE && item.originalLanguage !in setOf("ar", "ko") &&
            item.tags.none { it.contains("عربي", ignoreCase = true) }
    }
    // Slider: 15-20 of the newest + currently most popular works, movies and series mixed.
    val featured = remember(state.catalog) {
        val sliderOk: (ApixItem) -> Boolean = { item ->
            (item.kind == ApixKind.MOVIE || item.kind == ApixKind.SERIES) &&
                item.originalLanguage !in setOf("ar", "ko") &&
                item.tags.none { it.contains("عربي", ignoreCase = true) } &&
                !item.isUnreleased() && (item.backdropUrl.isNotBlank() || item.posterUrl.isNotBlank())
        }
        val freshMovies = state.catalog.sectionById("new_movies")?.items.orEmpty().filter(sliderOk)
        val freshSeries = state.catalog.sectionById("new_series")?.items.orEmpty().filter(sliderOk)
        val mixed = buildList {
            val a = freshMovies.iterator(); val b = freshSeries.iterator()
            while (a.hasNext() || b.hasNext()) { if (a.hasNext()) add(a.next()); if (b.hasNext()) add(b.next()) }
        }
        (state.catalog.featuredItems().filter(sliderOk) + mixed +
            state.catalog.itemsOf(ApixKind.MOVIE).filter(sliderOk) + state.catalog.itemsOf(ApixKind.SERIES).filter(sliderOk))
            .distinctBy { it.id }
            .take(20)
    }
    val recentForeignMovies = state.catalog.itemsOf(ApixKind.MOVIE).filter(isForeignMovie)
    val configuration = LocalConfiguration.current
    val showSliderArrows = isTv || configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    val now = remember { Date() }
    val dateText = remember(now) { SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(now) }

    Column(modifier = Modifier.fillMaxSize().background(ApixBackground).verticalScroll(rememberScrollState())) {
        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Default.CalendarMonth, null, tint = ApixGold)
                Text("$dateText", color = ApixGold, fontWeight = FontWeight.Bold)
            }
            TextButton(onClick = onSearch) { Icon(Icons.Default.Search, null, tint = Color.White); Spacer(Modifier.width(8.dp)); Text("بحث", color = Color.White) }
        }
        if (featured.isNotEmpty()) {
            FeaturedSlider(
                featured = featured,
                favorites = state.favorites,
                showArrows = showSliderArrows,
                onPlay = onPlay,
                onFavorite = onFavorite,
                onOpen = { onOpen(ApixRoute.Detail(it.id)) },
            )
        }
        Spacer(Modifier.height(18.dp))
        SectionHeader("الشركات والشبكات")
        LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp)) {
            items(state.catalog.studios) { studio ->
                StudioCard(studio = studio, onClick = { onOpen(ApixRoute.Browse("studio:${studio.id}")) })
            }
        }
        // "آخر ما تم مشاهدته" — local history; hidden entirely until something has been watched.
        if (state.watchHistory.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            com.apix.app.ui.Home.Movies.ui.history.WatchHistoryRail(
                entries = state.watchHistory,
                onResume = onResumeHistory,
                onOpenDetails = { onOpen(ApixRoute.Detail(it.id)) },
                onRemove = onRemoveHistory,
                onMore = { onOpen(ApixRoute.History) },
            )
        }
        Spacer(Modifier.height(8.dp))
        SectionHeader("أفلام حديثة", onMore = { onOpen(ApixRoute.Movies) })
        LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp)) {
            items(recentForeignMovies.take(10)) { item ->
                PosterCard(item = item, onClick = { onOpen(ApixRoute.Detail(item.id)) })
            }
        }
        Spacer(Modifier.height(6.dp))
        SectionHeader("مسلسلات رائعة", onMore = { onOpen(ApixRoute.Series) })
        LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp)) {
            val allSeries = state.catalog.itemsOf(ApixKind.SERIES)
            val foreignSeries = state.catalog.sectionById(ApixSectionCategory.SERIES_FOREIGN.key)?.items.orEmpty()
                .ifEmpty { allSeries.filter { it.originalLanguage != "ar" && !it.tags.contains("عربي") } }
            items(foreignSeries.take(10)) { item ->
                PosterCard(item = item, onClick = { onOpen(ApixRoute.Detail(item.id)) })
            }
        }
        Spacer(Modifier.height(6.dp))
        SectionHeader("أنمي مختار", onMore = { onOpen(ApixRoute.Anime) })
        LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp)) {
            items(state.catalog.itemsOf(ApixKind.ANIME).take(10)) { item ->
                PosterCard(item = item, onClick = { onOpen(ApixRoute.Detail(item.id)) })
            }
        }
        Spacer(Modifier.height(6.dp))
        val upcoming = state.catalog.upcoming.filter { "upcoming" in it.tags && it.isUnreleased() }
        if (upcoming.isNotEmpty()) {
            SectionHeader("سينزل قريباً")
            LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp)) {
                items(upcoming) { item ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        PosterCard(item = item, onClick = { onOpen(ApixRoute.Detail(item.id)) })
                        Text(ReleaseDates.display(item.releaseDate), color = ApixGold, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
        }
        SectionHeader("استكشف حسب التصنيف")
        LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp)) {
            items(ApixGenres.all, key = { it.slug }) { genre ->
                GenreCard(genre = genre, onClick = { onOpen(ApixRoute.Browse("genre:${genre.slug}")) })
            }
        }
        Spacer(Modifier.height(6.dp))
        SectionHeader("سلاسل الأفلام", onMore = { onOpen(ApixRoute.Browse(ApixSectionCategory.MOVIE_COLLECTIONS.key)) })
        LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp)) {
            val collections = state.catalog.sectionById(ApixSectionCategory.MOVIE_COLLECTIONS.key)?.items.orEmpty().ifEmpty { com.apix.app.ui.Home.Movies.data.FAMOUS_COLLECTIONS }
            itemsIndexed(collections.take(10)) { idx, item ->
                CollectionCard(item = item, index = idx + 1, onClick = { onOpen(ApixRoute.Browse("collection:${item.id.removePrefix("collection:")}")) })
            }
        }
        Spacer(Modifier.height(12.dp))
        if (!isTv) Spacer(Modifier.height(18.dp))
    }
}


/**
 * Home slider: swipe left/right with a finger on phones; on TV or in landscape two arrow
 * buttons (bottom-left) move it with the remote. Advances by itself every 5 s, and the
 * timer restarts after every manual move.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun FeaturedSlider(
    featured: List<ApixItem>,
    favorites: Set<String>,
    showArrows: Boolean,
    onPlay: (ApixItem) -> Unit,
    onFavorite: (String) -> Unit,
    onOpen: (ApixItem) -> Unit,
) {
    val pagerState = androidx.compose.foundation.pager.rememberPagerState(pageCount = { featured.size })
    val scope = rememberCoroutineScope()
    val dragged by pagerState.interactionSource.collectIsDraggedAsState()
    // Keyed on settledPage, NOT currentPage: currentPage flips half-way through the slide
    // animation, which restarted this effect and cancelled the running animation, so the
    // slider bounced between two works instead of moving on to the next one.
    LaunchedEffect(pagerState.settledPage, featured.size, dragged) {
        if (featured.size <= 1 || dragged) return@LaunchedEffect
        delay(5000)
        if (!pagerState.isScrollInProgress) {
            pagerState.animateScrollToPage((pagerState.settledPage + 1) % featured.size)
        }
    }
    fun go(delta: Int) {
        if (featured.isEmpty()) return
        val target = (pagerState.settledPage + delta + featured.size) % featured.size
        scope.launch { pagerState.animateScrollToPage(target) }
    }
    Column {
        androidx.compose.foundation.pager.HorizontalPager(
            state = pagerState,
            contentPadding = PaddingValues(horizontal = 18.dp),
            pageSpacing = 12.dp,
            key = { featured[it].id },
        ) { page ->
            val item = featured[page]
            // Tapping anywhere on the card (artwork, poster, title) opens its detail page;
            // the watch / favourite buttons keep their own actions.
            HeroCard(
                item = item,
                favorite = favorites.contains(item.id),
                onPlay = { onPlay(item) },
                onFav = { onFavorite(item.id) },
                modifier = Modifier.pointerInput(item.id) { detectTapGestures { onOpen(item) } },
            )
        }
        Spacer(Modifier.height(10.dp))
        // Physical left/right regardless of RTL: arrows bottom-left, dots on the right.
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr,
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                if (showArrows) {
                    // RTL pager: the next work sits to the LEFT, so the left arrow moves forward.
                    SliderArrowButton(left = true) { go(+1) }
                    Spacer(Modifier.width(10.dp))
                    SliderArrowButton(left = false) { go(-1) }
                }
                Spacer(Modifier.weight(1f))
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                    val count = featured.size
                    val current = pagerState.currentPage
                    for (i in (count - 1) downTo 0) {
                        val selected = i == current
                        Box(
                            Modifier.height(6.dp).width(if (selected) 18.dp else 6.dp)
                                .clip(RoundedCornerShape(50))
                                .background(if (selected) ApixGold else Color.White.copy(alpha = 0.25f)),
                        )
                    }
                }
            }
        }
    }
}


@Composable
private fun SliderArrowButton(left: Boolean, onClick: () -> Unit) {
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Surface(
        onClick = onClick,
        interactionSource = interaction,
        shape = CircleShape,
        color = if (focused) ApixGold else Color.White.copy(alpha = 0.10f),
        modifier = Modifier.size(42.dp).border(
            if (focused) 3.dp else 1.dp,
            if (focused) ApixGold else Color.White.copy(alpha = 0.25f),
            CircleShape,
        ),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                if (left) Icons.AutoMirrored.Filled.KeyboardArrowLeft else Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = if (left) "العمل التالي" else "العمل السابق",
                tint = if (focused) Color.Black else Color.White,
                modifier = Modifier.size(26.dp),
            )
        }
    }
}
