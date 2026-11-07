package com.apix.app.ui.Home.Movies.ui.settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.apix.app.ui.Home.Movies.data.ApixUiState
import com.apix.app.ui.Home.Movies.ui.components.*
import com.apix.app.ui.Home.Movies.ui.theme.*
@Composable
fun SettingsScreen(state: ApixUiState, onBack: () -> Unit, onToggleLanguage: (String) -> Unit,
    onToggleDownloads: (Boolean) -> Unit, onToggleBypass: (Boolean) -> Unit,
    onReload: () -> Unit, onFavorites: () -> Unit) {
    Column(Modifier.fillMaxSize().background(ApixBackground)) {
        AppTopBar("إعدادات الأفلام", onBack = onBack)
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            SettingsRow("المفضلة", "${state.favorites.size} عمل") {
                TextButton(onClick = onFavorites) { Text("المفضلة") }
            }
            SettingsRow("الأفلام والمسلسلات", state.error ?: "") {
                TextButton(onClick = onReload) { Text("تحديث") }
            }
        }
    }
}
