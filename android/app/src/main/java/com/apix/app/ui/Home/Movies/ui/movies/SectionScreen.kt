package com.apix.app.ui.Home.Movies.ui.movies

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import coil.compose.AsyncImage
import androidx.compose.ui.layout.ContentScale
import com.apix.app.ui.Home.Movies.data.*
import com.apix.app.ui.Home.Movies.ui.components.*
import com.apix.app.ui.Home.Movies.ui.theme.ApixGold
import com.apix.app.ui.Home.Movies.ui.theme.ApixSurface

@Composable
fun SectionScreen(
    title: String,
    kind: ApixKind,
    state: ApixUiState,
    onBack: () -> Unit,
    onOpenItem: (String) -> Unit,
    onPlay: (ApixItem) -> Unit,
    onFavorite: (String) -> Unit,
    onLoadMore: (String) -> Unit = {},
    onOpenSection: (String) -> Unit = {},
    sectionId: String? = null,
    onRegisterItem: (ApixItem) -> Unit = {},
    onEnsureBrowse: (String, ApixSort) -> Unit = { _, _ -> },
    onSort: (ApixKind, String?, ApixSort) -> Unit = { _, _, _ -> },
) {
    // Retain scroll position across navigation
    val listState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }
    val gridState = rememberSaveable(saver = LazyGridState.Saver) { LazyGridState() }

    val context = LocalContext.current
    val isStudio = sectionId?.startsWith("studio:") == true
    val studioId = if (isStudio) sectionId.orEmpty().removePrefix("studio:") else null
    val studio = if (isStudio) (state.catalog.studios.firstOrNull { it.id.equals(studioId, true) }
        ?: com.apix.app.ui.Home.Movies.data.GLOBAL_STUDIOS.firstOrNull { it.id.equals(studioId, true) }
        ?: com.apix.app.ui.Home.Movies.data.CURATED_STUDIOS.firstOrNull { it.id.equals(studioId, true) }
        ?: ApixStudio(studioId ?: "", studioId?.replaceFirstChar { it.uppercase() } ?: "الاستوديو")) else null

    // "استكشف حسب التصنيف": genre:<slug> works like a studio page (movies / series + sort).
    val genre = if (sectionId?.startsWith("genre:") == true) ApixGenres.bySlug(sectionId.removePrefix("genre:")) else null
    // «أفلام رأس السنة»… opened from the occasion rail's «المزيد».
    val seasonal = sectionId?.let { SeasonalEvents.fromKey(it) }
    // «أعظم المنتجين»: the list of creators, and one creator's films / series.
    val isCreatorsList = sectionId == ApixCreators.LIST_KEY
    val creator = if (sectionId?.startsWith("creator:") == true) ApixCreators.bySlug(sectionId.removePrefix("creator:")) else null
    val moviesOnly = seasonal != null || studioId?.lowercase() in MOVIES_ONLY_STUDIOS || (creator != null && creator.series.isEmpty())
    val isGrouped = isStudio || genre != null || seasonal != null || creator != null

    val isCollectionDetail = sectionId?.startsWith("collection:") == true
    val collectionId = if (isCollectionDetail) sectionId.orEmpty().removePrefix("collection:") else null
    val collectionItem = if (isCollectionDetail) {
        val collectionKey = "collection:${collectionId.orEmpty()}"
        state.catalog.itemById(collectionKey)
            ?: state.browsePages.values.asSequence().flatMap { it.items.asSequence() }.firstOrNull { it.id == collectionKey }
            ?: state.favoriteItems.firstOrNull { it.id == collectionKey }
            ?: FAMOUS_COLLECTIONS.firstOrNull { it.id == collectionKey }
    } else null

    var collectionParts by remember(collectionId) { mutableStateOf<List<ApixItem>>(emptyList()) }
    var collectionLoading by remember(collectionId) { mutableStateOf(isCollectionDetail) }

    LaunchedEffect(collectionId) {
        if (collectionId != null) {
            collectionLoading = true
            val parts = runCatching { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { ApixRepository(context).fetchCollectionParts(collectionId) } }.getOrDefault(emptyList())
            collectionParts = parts
            collectionLoading = false
        }
    }

    // For studio view: 0 = Movies, 1 = Series
    var studioTab by rememberSaveable(studioId, genre?.slug, creator?.slug) { mutableIntStateOf(0) }
    val studioKind = if (studioTab == 0 || moviesOnly || (genre != null && genre.tvGenreId == null)) ApixKind.MOVIE else ApixKind.SERIES
    val browseKey = when {
        studioId != null -> BrowseRules.studioKey(studioId, studioKind)
        genre != null -> BrowseRules.genreKey(genre.slug, studioKind)
        seasonal != null -> SeasonalEvents.browseKey(seasonal)
        creator != null -> ApixCreators.browseKey(creator.slug, studioKind)
        else -> sectionId
    }
    val selectorKey = sectionId ?: kind.name
    val sort = if (isGrouped) state.browsePages[browseKey]?.sort ?: ApixSort.POPULAR
        else state.sectionSorts[selectorKey] ?: state.sectionSorts[kind.name] ?: ApixSort.POPULAR
    val studioPage = state.browsePages[browseKey]
    var sortExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(browseKey, sort) {
        if (browseKey != null && !isCollectionDetail && browseKey != ApixSectionCategory.MOVIE_COLLECTIONS.key) {
            onEnsureBrowse(browseKey, sort)
        }
    }
    var scrollSort by rememberSaveable { mutableStateOf(sort.name) }
    var scrollStudioTab by rememberSaveable { mutableIntStateOf(studioTab) }
    LaunchedEffect(sort, studioTab) {
        if (scrollSort != sort.name || scrollStudioTab != studioTab) {
            gridState.scrollToItem(0)
            listState.scrollToItem(0)
            scrollSort = sort.name
            scrollStudioTab = studioTab
        }
    }

    Column(Modifier.fillMaxSize().background(Color.Black)) {
        AppTopBar(
            title = studio?.name ?: genre?.title ?: seasonal?.title ?: creator?.name
                ?: (if (isCreatorsList) "أعظم المنتجين" else null) ?: collectionItem?.title ?: title,
            onBack = if (sectionId != null) onBack else null,
        )

        // Sort lives only inside sub-sections (a category, studio…), never on the main tab screens.
        if (sectionId != null && !isCollectionDetail && sectionId != ApixSectionCategory.MOVIE_COLLECTIONS.key &&
            seasonal == null && creator == null && !isCreatorsList && !studioId.equals("oscar", true)) {
            // Absolute left placement even though the surrounding screen is RTL.
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 4.dp)) {
                    Box {
                        // Clear gold focus for the TV remote, like the "المزيد" buttons.
                        val sortInteraction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                        val sortFocused by sortInteraction.collectIsFocusedAsState()
                        Surface(
                            onClick = { sortExpanded = true },
                            interactionSource = sortInteraction,
                            shape = RoundedCornerShape(20.dp),
                            color = if (sortFocused) ApixGold else Color.Transparent,
                            modifier = Modifier.border(if (sortFocused) 3.dp else 1.dp, if (sortFocused) ApixGold else Color(0xFF4A4A4A), RoundedCornerShape(20.dp)),
                        ) {
                            Text(
                                "نوع المحتوى: ${sort.label} ▾",
                                color = if (sortFocused) Color.Black else ApixGold,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                            )
                        }
                        DropdownMenu(expanded = sortExpanded, onDismissRequest = { sortExpanded = false }) {
                            ApixSort.entries.forEach { option ->
                                DropdownMenuItem(text = { Text(option.label) }, onClick = {
                                    sortExpanded = false
                                    if (isGrouped && browseKey != null) onEnsureBrowse(browseKey, option)
                                    else onSort(kind, sectionId, option)
                                })
                            }
                        }
                    }
                }
            }
        }

        if ((isStudio && studio != null) || genre != null || seasonal != null || creator != null) {
            // Dedicated Studio / Genre Screen split into Movies and Series
            if ((genre == null || genre.tvGenreId != null) && !moviesOnly) Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                listOf("الأفلام", "المسلسلات").forEachIndexed { idx, tabTitle ->
                    val selected = studioTab == idx
                    val tabInteraction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                    val tabFocused by tabInteraction.collectIsFocusedAsState()
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (selected) ApixGold else ApixSurface)
                            .border(if (tabFocused) 3.dp else 0.dp, if (tabFocused) Color.White else Color.Transparent, RoundedCornerShape(12.dp))
                            .clickable(interactionSource = tabInteraction, indication = null) { studioTab = idx }
                            .padding(horizontal = 18.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            tabTitle,
                            color = if (selected) Color.Black else Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )
                    }
                }
            }

            val displayItems = studioPage?.items.orEmpty().distinctBy { it.id }
            if (studioPage == null || (studioPage.loading && displayItems.isEmpty())) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = ApixGold)
                }
            } else {
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Adaptive(minSize = 160.dp),
                    contentPadding = PaddingValues(18.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    itemsIndexed(displayItems, key = { _, item -> item.id }) { _, item ->
                        PosterCard(item = item, onClick = { onRegisterItem(item); onOpenItem(item.id) })
                    }
                    if (!studioPage.exhausted) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                studioPage.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                                LoadMoreButton(loading = studioPage.loading, onClick = {
                                    if (browseKey != null) {
                                        if (studioPage.page == 0) onEnsureBrowse(browseKey, sort) else onLoadMore(browseKey)
                                    }
                                })
                            }
                        }
                    }
                }
            }
                } else if (isCreatorsList) {
            // «أعظم المنتجين» → «المزيد»: every creator, in rank order.
            val creators = studioPage?.items.orEmpty()
            if (creators.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    if (studioPage?.loading != false) CircularProgressIndicator(color = ApixGold)
                    else Text(studioPage?.error ?: "تعذر التحميل", color = Color.White)
                }
            } else {
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Adaptive(minSize = 124.dp),
                    contentPadding = PaddingValues(18.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    itemsIndexed(creators, key = { _, item -> item.id }) { idx, item ->
                        CreatorCard(item = item, rank = idx + 1, onClick = { onOpenSection(item.id) })
                    }
                }
            }
                } else if (isCollectionDetail) {
            // Dedicated Franchise / Collection Screen
            val banner = collectionItem?.backdropUrl?.ifBlank { collectionItem.posterUrl }.orEmpty()
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 32.dp)
            ) {
                item {
                    Box(modifier = Modifier.fillMaxWidth().height(240.dp)) {
                        if (banner.isNotBlank()) {
                            AsyncImage(
                                model = banner,
                                contentDescription = collectionItem?.title,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                            Box(
                                modifier = Modifier.fillMaxSize().background(
                                    androidx.compose.ui.graphics.Brush.verticalGradient(
                                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f), Color.Black)
                                    )
                                )
                            )
                        }
                        IconButton(
                            onClick = { collectionItem?.let { onFavorite(it.id) } },
                            modifier = Modifier.align(Alignment.TopEnd).padding(10.dp)
                                .background(Color.Black.copy(alpha = 0.58f), RoundedCornerShape(50))
                        ) {
                            val isSaved = collectionItem?.id?.let { it in state.favorites } == true
                            Icon(
                                imageVector = if (isSaved) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                                contentDescription = if (isSaved) "إزالة من المفضلة" else "إضافة إلى المفضلة",
                                tint = if (isSaved) ApixGold else Color.White,
                            )
                        }
                        Column(
                            modifier = Modifier.align(Alignment.BottomStart).padding(18.dp)
                        ) {
                            Text(
                                collectionItem?.title ?: "سلسلة أفلام",
                                color = Color.White,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 22.sp
                            )
                            if (!collectionItem?.overview.isNullOrBlank()) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    collectionItem?.overview.orEmpty(),
                                    color = Color.LightGray,
                                    fontSize = 13.sp,
                                    maxLines = 3
                                )
                            }
                        }
                    }
                }

                item {
                    Text(
                        "أفلام السلسلة بالترتيب (${collectionParts.size})",
                        color = ApixGold,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                    )
                }

                if (collectionLoading) {
                    item {
                        Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = ApixGold)
                        }
                    }
                } else {
                    collectionParts.distinctBy { it.id }.forEachIndexed { idx, part ->
                        item(key = "part:${part.id}:$idx") {
                            Box(modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp)) {
                                CollectionCard(
                                    item = part,
                                    index = idx + 1,
                                    onClick = { onRegisterItem(part); onOpenItem(part.id) },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }
            }
} else if (sectionId != null) {
            val isCollections = sectionId == ApixSectionCategory.MOVIE_COLLECTIONS.key
            val page = state.browsePages[sectionId]
            val sectionFallback = state.catalog.sectionById(sectionId)?.items.orEmpty()
            val visibleItems = (if (isCollections) sectionFallback
                else (page?.items?.takeIf { it.isNotEmpty() } ?: sectionFallback)).distinctBy { it.id }

            if (isCollections) {
                // Collections with wide banner and golden numbered circles
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Adaptive(minSize = 280.dp),
                    contentPadding = PaddingValues(18.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    val collectionPage = state.browsePages[sectionId]
                    val collectionItems = (visibleItems + collectionPage?.items.orEmpty()).distinctBy { it.id }
                    itemsIndexed(collectionItems, key = { _, item -> item.id }) { idx, item ->
                        CollectionCard(item = item, index = idx + 1, onClick = { onOpenSection("collection:${item.id.removePrefix("collection:")}") })
                    }
                    if (collectionPage?.exhausted != true) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            LoadMoreButton(loading = collectionPage?.loading == true, onClick = {
                                if (collectionPage == null || collectionPage.page == 0) onEnsureBrowse(sectionId, sort)
                                else onLoadMore(sectionId)
                            })
                        }
                    }
                }
            } else if (visibleItems.isEmpty() && (page == null || page.loading)) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = ApixGold)
                }
            } else {
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Adaptive(minSize = 160.dp),
                    contentPadding = PaddingValues(18.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    itemsIndexed(visibleItems, key = { _, item -> item.id }) { _, item ->
                        PosterCard(item = item, onClick = {
                            if (item.id.startsWith("collection:")) onOpenSection("collection:${item.id.removePrefix("collection:")}")
                            else { onRegisterItem(item); onOpenItem(item.id) }
                        })
                    }
                    if (page?.exhausted != true) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                page?.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                                LoadMoreButton(loading = page == null || page.loading, onClick = {
                                    if (page == null || page.page == 0) onEnsureBrowse(sectionId, sort) else onLoadMore(sectionId)
                                })
                            }
                        }
                    }
                }
            }
        } else {
            val rawSections = state.catalog.categorySections(kind).distinctBy { it.id }.map { section ->
                val page = state.browsePages[section.id]
                (if (page != null && page.sort == sort) section.copy(items = page.items) else section)
                    .let { sec -> sec.copy(items = sec.items.distinctBy { it.id }) }
            }.filter { it.items.isNotEmpty() }
            val sections = if (kind == ApixKind.MOVIE) {
                val preferredOrder = listOf(
                    ApixSectionCategory.MOVIES_FOREIGN.key,
                    ApixSectionCategory.MOVIES_ANIMATION.key,
                    ApixSectionCategory.MOVIES_KOREAN.key,
                    ApixSectionCategory.MOVIES_ARABIC.key,
                )
                rawSections.sortedBy { sec -> preferredOrder.indexOf(sec.id).let { if (it >= 0) it else 99 } }
            } else if (kind == ApixKind.SERIES) {
                // Display three distinct horizontal rails: Foreign, Korean, Arabic
                val preferredOrder = listOf(
                    ApixSectionCategory.SERIES_FOREIGN.key,
                    ApixSectionCategory.SERIES_KOREAN.key,
                    ApixSectionCategory.SERIES_ARABIC.key,
                )
                rawSections.sortedBy { sec ->
                    val idx = preferredOrder.indexOf(sec.id)
                    if (idx >= 0) idx else 99
                }
            } else if (kind == ApixKind.ANIME) {
                val preferredOrder = listOf(
                    ApixSectionCategory.ANIME_MOVIES.key,
                    ApixSectionCategory.ANIME_POPULAR.key,
                    ApixSectionCategory.ANIME_FOREIGN.key,
                    ApixSectionCategory.UPCOMING_ANIME.key,
                )
                rawSections.sortedBy { sec ->
                    val idx = preferredOrder.indexOf(sec.id)
                    if (idx >= 0) idx else 99
                }
            } else {
                rawSections
            }

            // Cross-rail D-pad focus links are only needed on TV. On phones they pointed at
            // requesters of rails that the lazy list had already disposed, which crashed the
            // anime tab when scrolling to its last rails.
            val uiModeType = androidx.compose.ui.platform.LocalConfiguration.current.uiMode and
                android.content.res.Configuration.UI_MODE_TYPE_MASK
            val isTvUi = uiModeType == android.content.res.Configuration.UI_MODE_TYPE_TELEVISION
            val sectionIds = sections.map { it.id }
            val moreFocusers = remember(sectionIds, isTvUi) {
                if (isTvUi) sectionIds.associateWith { FocusRequester() } else emptyMap()
            }
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(bottom = 28.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                if (kind == ApixKind.MOVIE && sectionId == null) item(key = "seasonal-rail") {
                    // Occasion rail (رأس السنة، الهالوين…) — shown only around the occasion.
                    com.apix.app.ui.Home.Movies.ui.home.SeasonalRail(
                        state = state,
                        onOpen = { r ->
                            when (r) {
                                is com.apix.app.ui.Home.Movies.ApixRoute.Browse -> onOpenSection(r.sectionId)
                                is com.apix.app.ui.Home.Movies.ApixRoute.Detail -> onOpenItem(r.id)
                                else -> {}
                            }
                        },
                        onEnsureBrowse = onEnsureBrowse,
                        onRegisterItem = onRegisterItem,
                    )
                }
                sections.forEachIndexed { index, section ->
                    item(key = "head:${section.id}") {
                        Spacer(Modifier.height(6.dp))
                    }
                    item(key = "rail:${section.id}") {
                        val moreFocus = moreFocusers[section.id]
                        val nextMoreFocus = sections.getOrNull(index + 1)?.let { moreFocusers[it.id] }
                        Column(Modifier.fillMaxWidth()) {
                            SectionHeader(section.title, onMore = { onOpenSection(section.id) }, moreFocusRequester = moreFocus)
                            Spacer(Modifier.height(8.dp))
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
                            ) {
                                items(section.items.take(10).distinctBy { it.id }, key = { "${section.id}:${it.id}" }) { item ->
                                    if (item.id.startsWith("collection:")) {
                                        CollectionCard(
                                            item = item,
                                            modifier = if (nextMoreFocus != null) Modifier.focusProperties { down = nextMoreFocus } else Modifier,
                                            onClick = { onOpenSection("collection:${item.id.removePrefix("collection:")}") },
                                        )
                                    } else PosterCard(
                                        item = item,
                                        modifier = if (nextMoreFocus != null) Modifier.focusProperties {
                                            down = nextMoreFocus
                                        } else Modifier,
                                        onClick = { onRegisterItem(item); onOpenItem(item.id) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
