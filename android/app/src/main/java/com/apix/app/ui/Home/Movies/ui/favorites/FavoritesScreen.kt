package com.apix.app.ui.Home.Movies.ui.favorites

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.apix.app.ui.Home.Movies.data.*
import com.apix.app.ui.Home.Movies.engine.FavoriteGroup
import com.apix.app.ui.Home.Movies.ui.components.*

@Composable
fun FavoritesScreen(state: ApixUiState, onBack: () -> Unit, onOpen: (String) -> Unit,
    onCollection: (String) -> Unit, onFavorite: (String) -> Unit) {
    var expanded by remember { mutableStateOf<FavoriteGroup?>(null) }
    Column(Modifier.fillMaxSize()) {
        AppTopBar(expanded?.title ?: "المفضلة", onBack = { if (expanded != null) expanded = null else onBack() })
        LazyColumn(verticalArrangement = Arrangement.spacedBy(20.dp)) {
            FavoriteGroup.entries.filter { expanded == null || it == expanded }.forEach { group ->
                item {
                    val works = state.favoriteItems.filter(group::matches).distinctBy { it.id }
                    SectionHeader(group.title, onMore = { expanded = group })
                    if (works.isEmpty()) Text("لا توجد أعمال محفوظة", Modifier.padding(18.dp))
                    LazyRow(contentPadding = PaddingValues(18.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        items(if (expanded == group) works else works.take(10), key = { it.id }) { work ->
                            Column {
                                PosterCard(work, onClick = { if (group == FavoriteGroup.COLLECTIONS) onCollection(work.id) else onOpen(work.id) })
                                TextButton(onClick = { onFavorite(work.id) }) { Text("إزالة من المفضلة") }
                            }
                        }
                    }
                }
            }
        }
    }
}