package com.apix.app.ui.Home.Movies.ui.favorites

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.apix.app.ui.Home.Movies.data.*
import com.apix.app.ui.Home.Movies.engine.FavoriteGroup
import com.apix.app.ui.Home.Movies.ui.components.*

@Composable
fun FavoritesScreen(
    state: ApixUiState,
    onBack: () -> Unit,
    onOpen: (String) -> Unit,
    onCollection: (String) -> Unit,
    onFavorite: (String) -> Unit
) {
    var expanded by remember { mutableStateOf<FavoriteGroup?>(null) }
    var displayedLimit by remember(expanded) { mutableIntStateOf(20) }

    Column(Modifier.fillMaxSize().background(Color.Black)) {
        AppTopBar(
            title = expanded?.title ?: "المفضلة",
            onBack = {
                if (expanded != null) {
                    expanded = null
                    displayedLimit = 20
                } else {
                    onBack()
                }
            }
        )

        val activeGroup = expanded
        if (activeGroup != null) {
            val allWorks = state.favoriteItems.filter(activeGroup::matches).distinctBy { it.id }
            val visibleWorks = allWorks.take(displayedLimit)

            if (allWorks.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text("لا توجد أعمال محفوظة في هذا القسم", color = Color.Gray)
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    contentPadding = PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(visibleWorks, key = { it.id }) { work ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            PosterCard(
                                work,
                                onClick = {
                                    if (activeGroup == FavoriteGroup.COLLECTIONS) onCollection(work.id)
                                    else onOpen(work.id)
                                }
                            )
                            Spacer(Modifier.height(4.dp))
                            TextButton(
                                onClick = { onFavorite(work.id) },
                                colors = ButtonDefaults.textButtonColors(contentColor = Color.Red.copy(alpha = 0.85f))
                            ) {
                                Text("إزالة من المفضلة")
                            }
                        }
                    }
                    if (visibleWorks.size < allWorks.size) {
                        item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(2) }) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 16.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                TextButton(
                                    onClick = { displayedLimit += 20 },
                                    colors = ButtonDefaults.textButtonColors(contentColor = Color.White)
                                ) {
                                    Text("عرض المزيد...")
                                }
                            }
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                FavoriteGroup.entries.forEach { group ->
                    item {
                        val works = state.favoriteItems.filter(group::matches).distinctBy { it.id }
                        SectionHeader(
                            group.title,
                            onMore = if (works.size > 2) { { expanded = group; displayedLimit = 20 } } else null
                        )
                        if (works.isEmpty()) {
                            Text("لا توجد أعمال محفوظة", Modifier.padding(horizontal = 18.dp, vertical = 8.dp), color = Color.Gray)
                        } else {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 18.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                items(works.take(10), key = { it.id }) { work ->
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        PosterCard(
                                            work,
                                            onClick = {
                                                if (group == FavoriteGroup.COLLECTIONS) onCollection(work.id)
                                                else onOpen(work.id)
                                            }
                                        )
                                        Spacer(Modifier.height(4.dp))
                                        TextButton(
                                            onClick = { onFavorite(work.id) },
                                            colors = ButtonDefaults.textButtonColors(contentColor = Color.Red.copy(alpha = 0.85f))
                                        ) {
                                            Text("إزالة من المفضلة")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
