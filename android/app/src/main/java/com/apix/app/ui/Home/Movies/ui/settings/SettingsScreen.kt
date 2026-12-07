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
    onReload: () -> Unit, onFavorites: () -> Unit, onNotifications: () -> Unit = {}, onAccount: () -> Unit = {},
    onDownloads: () -> Unit = {}, downloadsCount: Int = 0) {
    Column(Modifier.fillMaxSize().background(ApixBackground)) {
        AppTopBar("إعدادات الأفلام", onBack = onBack)
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            SettingsRow("المفضلة", "${state.favorites.size} عمل") {
                TextButton(onClick = onFavorites) { Text("المفضلة") }
            }
            SettingsRow("التحميلات", if (downloadsCount > 0) "$downloadsCount فيلم وحلقة محفوظة للمشاهدة بدون إنترنت" else "الأفلام والحلقات المحمّلة للمشاهدة بدون إنترنت") {
                TextButton(onClick = onDownloads) { Text("عرض") }
            }
            SettingsRow("الإشعارات", "${state.followedSeries.size + state.followedReleases.size} عمل مفعّل عليه الجرس") {
                TextButton(onClick = onNotifications) { Text("عرض") }
            }
            SettingsRow("الحساب والجهاز", "الاشتراك وموعد الانتهاء ومعلومات الجهاز") {
                TextButton(onClick = onAccount) { Text("عرض") }
            }
            SettingsRow("الأفلام والمسلسلات", state.error ?: "") {
                TextButton(onClick = onReload) { Text("تحديث") }
            }
        }
    }
}
