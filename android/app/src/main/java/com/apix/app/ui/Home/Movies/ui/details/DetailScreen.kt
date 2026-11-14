package com.apix.app.ui.Home.Movies.ui.details

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.apix.app.ui.Home.Movies.data.*
import com.apix.app.ui.Home.Movies.ui.components.*
import com.apix.app.ui.Home.Movies.ui.theme.*

@Composable
fun DetailScreen(
    state: ApixUiState,
    itemId: String,
    onBack: () -> Unit,
    onOpenItem: (String) -> Unit,
    onPlay: (ApixItem) -> Unit,
    onPlayEpisode: (ApixItem, ApixEpisode) -> Unit,
    onLoadEpisodes: (ApixItem) -> Unit,
    onFavorite: (String) -> Unit,
    onLoadItem: (String) -> Unit = {},
    onNotifications: (ApixItem, Boolean) -> Unit = { _, _ -> },
) {
    val item = state.catalog.itemById(itemId)
        ?: state.searchResults.firstOrNull { it.id == itemId }
        ?: state.favoriteItems.firstOrNull { it.id == itemId }
        ?: state.dynamicItems.firstOrNull { it.id == itemId }
    val similar = remember(item) { item?.similarIds.orEmpty().mapNotNull { state.catalog.itemById(it) } }

    // Season currently selected in the season picker.
    var selectedSeason by remember(itemId) { mutableStateOf<Int?>(null) }
    var episodesAscending by remember(itemId) { mutableStateOf(false) }
    val seasons = item?.seasons.orEmpty()
    val activeSeason = seasons.firstOrNull { it.number == selectedSeason } ?: seasons.firstOrNull()
    val displayedEpisodes = remember(activeSeason, episodesAscending) {
        val episodes = activeSeason?.episodes.orEmpty().sortedBy { it.number }
        if (episodesAscending) episodes else episodes.asReversed()
    }

    LaunchedEffect(itemId, item?.id) {
        if (item != null) onLoadEpisodes(item)
        else onLoadItem(itemId)
    }


    Column(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        AppTopBar(title = item?.title ?: "التفاصيل", onBack = onBack)
        if (item == null) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (state.detailError != null) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(state.detailError, color = ApixGray)
                        TextButton(onClick = { onLoadItem(itemId) }) { Text("إعادة المحاولة") }
                    }
                } else CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            }
        } else {
            LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
                item {
                    Column(modifier = Modifier.padding(horizontal = 18.dp)) {
                        HeroCard(
                            item = item,
                            favorite = state.favorites.contains(item.id),
                            onPlay = { if (!item.isUnreleased()) onPlay(item) },
                            onFav = { onFavorite(item.id) },
                            lockedUntil = if (item.isUnreleased())
                                "${if (item.kind == ApixKind.MOVIE) "الفيلم" else "المسلسل"} سينزل بتاريخ ${ReleaseDates.display(item.releaseDate)}" else null,
                        )
                        if (item.isUnreleased() && item.tmdbId > 0) {
                            val enabled = (if (item.kind == ApixKind.MOVIE) "movie:" else "tv:") + item.tmdbId in state.followedReleases
                            Spacer(Modifier.height(12.dp))
                            ApixActionButton(
                                text = if (enabled) "إيقاف تنبيه النزول" else "نبّهني عند النزول",
                                icon = if (enabled) Icons.Default.NotificationsOff else Icons.Default.Notifications,
                                onClick = { onNotifications(item, !enabled) },
                                highlighted = enabled,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else if (item.kind != ApixKind.MOVIE && item.tmdbId > 0) {
                            val enabled = item.tmdbId in state.followedSeries
                            Spacer(Modifier.height(12.dp))
                            ApixActionButton(
                                text = if (enabled) "إيقاف إشعارات المسلسل" else "تفعيل إشعارات المسلسل",
                                icon = if (enabled) Icons.Default.NotificationsOff else Icons.Default.Notifications,
                                onClick = { onNotifications(item, !enabled) },
                                highlighted = enabled,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            item {
                Spacer(Modifier.height(18.dp))
                if (item != null) {
                    Row(
                        modifier = Modifier.padding(horizontal = 18.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (item.year.isNotBlank()) Text(item.year, color = ApixGold, fontWeight = FontWeight.Bold)
                        if (item.genre.isNotBlank()) { Text("•", color = ApixGray); Text(item.genre, color = ApixGray) }
                        if (item.duration.isNotBlank()) { Text("•", color = ApixGray); Text(item.duration, color = ApixGray) }
                        if (item.rating.isNotBlank()) { Text("•", color = ApixGray); Text("★ ${item.rating}", color = ApixGray) }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        item.overview, color = Color(0xFFE8E8E8), fontSize = 15.sp,
                        modifier = Modifier.padding(horizontal = 18.dp),
                        maxLines = 6, overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (item != null && item.kind != ApixKind.MOVIE) {
                item {
                    Spacer(Modifier.height(22.dp))
                    SectionHeader("الأجزاء والحلقات")
                }
                if (state.detailLoading && item.seasons.isEmpty()) {
                    item {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(24.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(color = ApixGold, strokeWidth = 3.dp, modifier = Modifier.size(28.dp))
                        }
                    }
                } else if (item.seasons.isEmpty()) {
                    item {
                        Text(
                            state.detailError ?: "لا توجد حلقات متاحة لهذا العمل",
                            color = ApixGray,
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                        )
                    }
                    if (state.detailError != null) item {
                        TextButton(onClick = { onLoadEpisodes(item) }) { Text("إعادة تحميل الحلقات") }
                    }
                } else {
                    // Season picker — only the selected season's episodes are shown.
                    item {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
                        ) {
                            items(seasons) { season ->
                                CategoryPill(
                                    title = season.title.ifBlank { "الموسم ${season.number}" },
                                    selected = season.number == (activeSeason?.number ?: -1),
                                    onClick = { selectedSeason = season.number },
                                )
                            }
                        }
                    }
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("${displayedEpisodes.size} حلقة", color = ApixGray, fontSize = 12.sp)
                            FilledTonalIconButton(
                                onClick = { episodesAscending = !episodesAscending },
                                modifier = Modifier.size(42.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.SwapVert,
                                    contentDescription = if (episodesAscending) "ترتيب الحلقات من الأحدث إلى الأقدم" else "ترتيب الحلقات من الأقدم إلى الأحدث",
                                )
                            }
                        }
                    }
                    items(displayedEpisodes, key = { it.id }) { ep ->
                        Box(modifier = Modifier.padding(horizontal = 18.dp)) {
                            EpisodeRow(episode = ep, onPlay = { onPlayEpisode(item, ep) })
                        }
                    }
                }

            }

            if (similar.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(16.dp))
                    SectionHeader("عناصر مشابهة")
                }
                item {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        contentPadding = PaddingValues(horizontal = 18.dp),
                    ) {
                        items(similar) { s -> PosterCard(item = s, onClick = { onOpenItem(s.id) }) }
                    }
                }
            }
        }
        }
    }
}
