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
    Column(Modifier.fillMaxSize().background(com.apix.app.theme.ApixSkin.screen?.background ?: androidx.compose.ui.graphics.SolidColor(ApixBackground))) {
        AppTopBar("إعدادات الأفلام", onBack = onBack)
        // Rows the theme hides (`ui.settings.hidden`) disappear; `ui.settings.order` reorders them.
        val rows = com.apix.app.theme.ApixSkin.let { k -> k.arrange(listOf("favorites", "downloads", "notifications", "account", "reload"), { it }, k.settingsOrder, k.hiddenSettings) }
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            rows.forEach { id ->
                when (id) {
                    "favorites" -> SettingsRow("المفضلة", "${state.favorites.size} عمل") {
                        TextButton(onClick = onFavorites) { Text("المفضلة") }
                    }
                    "downloads" -> SettingsRow("التحميلات", if (downloadsCount > 0) "$downloadsCount فيلم وحلقة محفوظة للمشاهدة بدون إنترنت" else "الأفلام والحلقات المحمّلة للمشاهدة بدون إنترنت") {
                        TextButton(onClick = onDownloads) { Text("عرض") }
                    }
                    "notifications" -> SettingsRow("الإشعارات", "${state.followedSeries.size + state.followedReleases.size} عمل مفعّل عليه الجرس") {
                        TextButton(onClick = onNotifications) { Text("عرض") }
                    }
                    "account" -> SettingsRow("الحساب والجهاز", "الاشتراك وموعد الانتهاء ومعلومات الجهاز") {
                        TextButton(onClick = onAccount) { Text("عرض") }
                    }
                    "reload" -> SettingsRow("الأفلام والمسلسلات", state.error ?: "") {
                        TextButton(onClick = onReload) { Text("تحديث") }
                    }
                }
            }
        }
    }
}
