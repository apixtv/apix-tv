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
import androidx.compose.foundation.border
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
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
    onDownload: (ApixItem, Int?, Int?) -> Unit = { _, _, _ -> },
    onRefreshEpisodes: (ApixItem) -> Unit = onLoadEpisodes,
    onLoadSimilar: (ApixItem) -> Unit = {},
    onRegisterItem: (ApixItem) -> Unit = {},
) {
    var showDownloadPicker by remember(itemId) { mutableStateOf(false) }
    val item = state.catalog.itemById(itemId)
        ?: state.searchResults.firstOrNull { it.id == itemId }
        ?: state.favoriteItems.firstOrNull { it.id == itemId }
        ?: state.dynamicItems.firstOrNull { it.id == itemId }
    val fetchedSimilar = item?.let { state.similarItems[it.id] }.orEmpty()
    val similar = remember(item?.id, item?.similarIds, fetchedSimilar) {
        (item?.similarIds.orEmpty().mapNotNull { state.catalog.itemById(it) } + fetchedSimilar)
            .filter { it.id != item?.id }
            .distinctBy { if (it.tmdbId > 0) "${it.kind}:${it.tmdbId}" else it.id }
            .take(20)
    }

    // Focus requesters for remote / TV D-pad navigation
    val sortButtonFocusRequester = remember { FocusRequester() }
    val firstEpisodeFocusRequester = remember { FocusRequester() }

    // Season currently selected in the season picker.
    var selectedSeason by remember(itemId) { mutableStateOf<Int?>(null) }
    val seasons = item?.seasons.orEmpty()
    val activeSeason = seasons.firstOrNull { it.number == selectedSeason } ?: seasons.firstOrNull()
    val currentSeasonNum = activeSeason?.number ?: 1

    // Per-season ascending order. Default is always ascending (1, 2, 3...) when opening any series.
    // Toggling reversal applies only temporarily to the active season without altering other seasons.
    val seasonAscendingMap = remember(itemId) { mutableStateMapOf<Int, Boolean>() }
    val isCurrentSeasonAscending = seasonAscendingMap[currentSeasonNum] ?: true
    val displayedEpisodes = remember(activeSeason, isCurrentSeasonAscending) {
        val episodes = activeSeason?.episodes.orEmpty().sortedBy { it.number }
        if (isCurrentSeasonAscending) episodes else episodes.asReversed()
    }

    // Re-runs when a catalogue refresh hands us the same work without its seasons
    // (e.g. after coming back from a long episode) so the episodes are restored.
    LaunchedEffect(itemId, item?.id, item?.seasons?.isEmpty()) {
        if (item != null) onLoadEpisodes(item)
        else onLoadItem(itemId)
    }
    LaunchedEffect(item?.id) { if (item != null) onLoadSimilar(item) }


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
                                "${if (item.kind == ApixKind.MOVIE || item.isAnimeMovie()) "الفيلم" else "المسلسل"} سينزل بتاريخ ${ReleaseDates.display(item.releaseDate)}" else null,
                        )
                        // «تحميل»: a movie opens the download screen directly; a series asks for the
                        // season first, then the episode.
                        if (!item.isUnreleased()) {
                            val isFilm = item.kind == ApixKind.MOVIE || item.isAnimeMovie()
                            Spacer(Modifier.height(12.dp))
                            ApixActionButton(
                                text = "تحميل",
                                icon = com.apix.app.ui.Home.Movies.downloads.DownloadIcon,
                                onClick = { if (isFilm) onDownload(item, null, null) else { onLoadEpisodes(item); showDownloadPicker = true } },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            if (showDownloadPicker && !isFilm) {
                                com.apix.app.ui.Home.Movies.downloads.DownloadEpisodePicker(
                                    item = item,
                                    onPick = { s, e -> showDownloadPicker = false; onDownload(item, s, e) },
                                    onDismiss = { showDownloadPicker = false },
                                )
                            }
                        }
                        // Anime films never get notification buttons: notifications are for series only.
                        val animeFilm = item.isAnimeMovie() || (item.kind == ApixKind.MOVIE && (item.isTimdpAnime() || item.isAnime()))
                        if (animeFilm) {
                            // no release / series notification for anime films
                        } else if (item.isUnreleased() && item.tmdbId > 0) {
                            val enabled = (if (item.kind == ApixKind.MOVIE || item.isAnimeMovie()) "movie:" else "tv:") + item.tmdbId in state.followedReleases
                            Spacer(Modifier.height(12.dp))
                            ApixActionButton(
                                text = if (enabled) "إيقاف تنبيه النزول" else "نبّهني عند النزول",
                                icon = if (enabled) Icons.Default.NotificationsOff else Icons.Default.Notifications,
                                onClick = { onNotifications(item, !enabled) },
                                highlighted = enabled,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else if (item.kind != ApixKind.MOVIE && !item.isAnimeMovie() && item.tmdbId > 0) {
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

            if (item != null && item.kind != ApixKind.MOVIE && !item.isAnimeMovie()) {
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
                    item {
                        Button(
                            onClick = { onRefreshEpisodes(item) },
                            colors = ButtonDefaults.buttonColors(containerColor = ApixGold, contentColor = Color.Black),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.padding(horizontal = 18.dp),
                        ) {
                            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("تحديث", fontWeight = FontWeight.Bold)
                        }
                    }
                } else {
                    // Season picker — only the selected season's episodes are shown.
                    item {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
                            modifier = Modifier.focusProperties {
                                down = sortButtonFocusRequester
                            },
                        ) {
                            items(seasons) { season ->
                                Box(
                                    modifier = Modifier.focusProperties {
                                        down = sortButtonFocusRequester
                                    }
                                ) {
                                    CategoryPill(
                                        title = season.title.ifBlank { "الموسم ${season.number}" },
                                        selected = season.number == (activeSeason?.number ?: -1),
                                        onClick = { selectedSeason = season.number },
                                    )
                                }
                            }
                        }
                    }
                    item {
                        var isSortFocused by remember { mutableStateOf(false) }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 18.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("${displayedEpisodes.size} حلقة", color = ApixGray, fontSize = 12.sp)
                            FilledTonalIconButton(
                                onClick = { seasonAscendingMap[currentSeasonNum] = !isCurrentSeasonAscending },
                                modifier = Modifier
                                    .size(42.dp)
                                    .focusRequester(sortButtonFocusRequester)
                                    .onFocusChanged { isSortFocused = it.isFocused }
                                    .focusProperties {
                                        down = firstEpisodeFocusRequester
                                    }
                                    .then(
                                        if (isSortFocused) Modifier.border(2.dp, ApixGold, RoundedCornerShape(12.dp))
                                        else Modifier
                                    ),
                                colors = IconButtonDefaults.filledTonalIconButtonColors(
                                    containerColor = if (isSortFocused) ApixGold.copy(alpha = 0.25f) else Color(0xFF1E1E1E),
                                    contentColor = if (isSortFocused) ApixGold else Color.White,
                                ),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.SwapVert,
                                    contentDescription = if (isCurrentSeasonAscending) "ترتيب الحلقات من الأحدث إلى الأقدم" else "ترتيب الحلقات من الأقدم إلى الأحدث",
                                )
                            }
                        }
                    }
                    itemsIndexed(displayedEpisodes, key = { _, ep -> ep.id }) { index, ep ->
                        Box(
                            modifier = Modifier
                                .padding(horizontal = 18.dp)
                                .then(
                                    if (index == 0) Modifier
                                        .focusRequester(firstEpisodeFocusRequester)
                                        .focusProperties { up = sortButtonFocusRequester }
                                    else Modifier
                                )
                        ) {
                            EpisodeRow(episode = ep, onPlay = { onPlayEpisode(item, ep) })
                        }
                    }
                }

            }

            if (similar.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(22.dp))
                    SectionHeader("محتوى مشابه")
                    Spacer(Modifier.height(8.dp))
                }
                item {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        contentPadding = PaddingValues(horizontal = 18.dp),
                    ) {
                        items(similar, key = { "similar:${it.id}" }) { s -> PosterCard(item = s, onClick = { onRegisterItem(s); onOpenItem(s.id) }) }
                    }
                }
            }
        }
        }
    }
}
