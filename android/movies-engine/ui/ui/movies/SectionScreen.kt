package com.lagradost.cloudstream3.apix.ui.movies

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import coil3.compose.AsyncImage
import androidx.compose.ui.layout.ContentScale
import com.lagradost.cloudstream3.apix.data.*
import com.lagradost.cloudstream3.apix.ui.components.*
import com.lagradost.cloudstream3.apix.ui.theme.ApixGold
import com.lagradost.cloudstream3.apix.ui.theme.ApixSurface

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
) {
    // Retain scroll position across navigation
    val listState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }
    val gridState = rememberSaveable(saver = LazyGridState.Saver) { LazyGridState() }

    val context = LocalContext.current
    val isStudio = sectionId?.startsWith("studio:") == true
    val studioId = if (isStudio) sectionId!!.removePrefix("studio:") else null
    val studio = if (isStudio) state.catalog.studios.firstOrNull { it.id == studioId } else null

    val isCollectionDetail = sectionId?.startsWith("collection:") == true
    val collectionId = if (isCollectionDetail) sectionId!!.removePrefix("collection:") else null
    val collectionItem = if (isCollectionDetail) FAMOUS_COLLECTIONS.firstOrNull { it.id == sectionId || it.id.endsWith(collectionId ?: "") } else null

    var collectionParts by remember(collectionId) { mutableStateOf<List<ApixItem>>(emptyList()) }
    var collectionLoading by remember(collectionId) { mutableStateOf(isCollectionDetail) }

    LaunchedEffect(collectionId) {
        if (collectionId != null) {
            collectionLoading = true
            val parts = runCatching { ApixRepository(context).fetchCollectionParts(collectionId) }.getOrDefault(emptyList())
            collectionParts = parts
            collectionLoading = false
        }
    }

    // For studio view: 0 = Movies, 1 = Series
    var studioTab by rememberSaveable(studioId) { mutableIntStateOf(0) }
    var studioItems by remember(studioId, studioTab) { mutableStateOf<List<ApixItem>>(emptyList()) }
    var studioLoading by remember(studioId, studioTab) { mutableStateOf(isStudio) }

    LaunchedEffect(studioId, studioTab) {
        if (studioId != null) {
            studioLoading = true
            val targetKind = if (studioTab == 0) ApixKind.MOVIE else ApixKind.SERIES
            val items = runCatching { ApixRepository(context).fetchStudioItems(studioId, targetKind) }.getOrDefault(emptyList())
            studioItems = if (items.isNotEmpty()) items else {
                val all = state.catalog.itemsOf(targetKind)
                all.filter { it.studioId.equals(studioId, true) || it.tags.any { t -> t.contains(studioId, true) } }
            }
            studioLoading = false
        }
    }

    // For Series category filtering: 0 = All, 1 = Arabic, 2 = Foreign, 3 = Korean, 4 = Anime
    var seriesCategoryFilter by rememberSaveable { mutableIntStateOf(0) }

    Column(Modifier.fillMaxSize().background(Color.Black)) {
        AppTopBar(title = studio?.name ?: collectionItem?.title ?: title, onBack = onBack)

        if (isStudio && studio != null) {
            // Dedicated Studio Screen split into Movies and Series
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                listOf("الأفلام", "المسلسلات").forEachIndexed { idx, tabTitle ->
                    val selected = studioTab == idx
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (selected) ApixGold else ApixSurface)
                            .clickable { studioTab = idx }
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

            val displayItems = if (studioItems.isNotEmpty()) studioItems else {
                val targetKind = if (studioTab == 0) ApixKind.MOVIE else ApixKind.SERIES
                state.catalog.itemsOf(targetKind).filter {
                    it.studioId.equals(studio.id, ignoreCase = true) ||
                    it.tags.any { t -> t.contains(studio.id, ignoreCase = true) }
                }
            }

            if (studioLoading) {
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
                        PosterCard(item = item, onClick = { onOpenItem(item.id) })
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
                                    collectionItem!!.overview,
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
                    collectionParts.forEachIndexed { idx, part ->
                        item(key = part.id) {
                            Box(modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp)) {
                                CollectionCard(
                                    item = part,
                                    index = idx + 1,
                                    onClick = { onOpenItem(part.id) },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }
            }
} else if (sectionId != null) {
            val isCollections = sectionId == ApixSectionCategory.MOVIE_COLLECTIONS.key
            val sectionItems = state.catalog.sectionById(sectionId)?.items.orEmpty().ifEmpty {
                if (isCollections) state.catalog.itemsOf(ApixKind.MOVIE).take(20) else emptyList()
            }
            val loadedPages = (state.catalog.pages[sectionId] ?: 1).coerceAtLeast(1)
            val visibleCount = loadedPages * 20
            val visibleItems = sectionItems.take(visibleCount)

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
                    itemsIndexed(visibleItems, key = { _, item -> item.id }) { idx, item ->
                        CollectionCard(item = item, index = idx + 1, onClick = { onOpenSection("collection:${item.id}") })
                    }
                    if (visibleItems.isNotEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            LoadMoreButton(loading = state.loadingMore, onClick = { onLoadMore(sectionId) })
                        }
                    }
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
                        PosterCard(item = item, onClick = { onOpenItem(item.id) })
                    }
                    if (visibleItems.isNotEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            LoadMoreButton(loading = state.loadingMore, onClick = { onLoadMore(sectionId) })
                        }
                    }
                }
            }
        } else {
            // Multi-category filter for Series
            if (kind == ApixKind.SERIES) {
                val seriesCategories = listOf("الكل", "مسلسلات عربية", "مسلسلات أجنبية", "مسلسلات كورية", "أنمي")
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    seriesCategories.forEachIndexed { idx, catTitle ->
                        item(key = "cat_$idx") {
                            val selected = seriesCategoryFilter == idx
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (selected) ApixGold else ApixSurface)
                                    .clickable { seriesCategoryFilter = idx }
                                    .padding(horizontal = 14.dp, vertical = 7.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    catTitle,
                                    color = if (selected) Color.Black else Color.White,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp
                                )
                            }
                        }
                    }
                }
            }

            val rawSections = state.catalog.categorySections(kind).filter { it.items.isNotEmpty() }
            val sections = if (kind == ApixKind.SERIES && seriesCategoryFilter > 0) {
                when (seriesCategoryFilter) {
                    1 -> rawSections.filter { it.id == ApixSectionCategory.SERIES_ARABIC.key }
                    2 -> rawSections.filter { it.id == ApixSectionCategory.SERIES_FOREIGN.key }
                    3 -> rawSections.filter { it.id == ApixSectionCategory.SERIES_KOREAN.key }
                    4 -> state.catalog.categorySections(ApixKind.ANIME).filter { it.items.isNotEmpty() }
                    else -> rawSections
                }.ifEmpty { rawSections }
            } else {
                rawSections
            }

            val moreFocusers = remember(sections.map { it.id }) {
                sections.associate { it.id to FocusRequester() }
            }
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(bottom = 28.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                sections.forEachIndexed { index, section ->
                    item(key = "head:${section.id}") {
                        Spacer(Modifier.height(6.dp))
                    }
                    item(key = "rail:${section.id}") {
                        val moreFocus = moreFocusers.getValue(section.id)
                        val nextMoreFocus = sections.getOrNull(index + 1)?.let { moreFocusers.getValue(it.id) }
                        Column(Modifier.fillMaxWidth()) {
                            SectionHeader(section.title, onMore = { onOpenSection(section.id) }, moreFocusRequester = moreFocus)
                            Spacer(Modifier.height(8.dp))
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
                            ) {
                                items(section.items.take(10), key = { it.id }) { item ->
                                    PosterCard(
                                        item = item,
                                        modifier = Modifier.focusProperties {
                                            if (nextMoreFocus != null) down = nextMoreFocus
                                        },
                                        onClick = { onOpenItem(item.id) },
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
