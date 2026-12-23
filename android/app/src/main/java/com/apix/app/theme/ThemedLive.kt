package com.apix.app.theme

import androidx.compose.runtime.Composable
import com.apix.app.data.Category
import com.apix.app.data.Channel
import com.apix.app.viewmodel.UiState
import com.apix.theme.core.ThemePackage

/**
 * Live TV through a full-app theme. Only display fields reach the theme (id, name, logo);
 * stream configs, PINs and URLs never leave the host. Opening a channel goes back through
 * the native click handler, so PIN prompts, packages and players behave exactly as Classic.
 */
private fun channelData(c: Channel): Map<String, Any?> = mapOf(
    "id" to c.id, "name" to c.name, "image" to c.imageUrl, "hasImage" to c.imageUrl.isNotBlank(),
    "isPackage" to (c.sideMenuId != null || (c.androidActionType ?: c.actionType).contains("menu", ignoreCase = true)),
    "locked" to !c.pinCode.isNullOrBlank(),
)

@Composable
fun ThemedLiveMain(
    pkg: ThemePackage,
    uiState: UiState,
    channels: List<Channel>,
    onCategory: (Category) -> Unit,
    onChannel: (Channel) -> Unit,
    onSearch: () -> Unit,
    onSettings: () -> Unit,
) {
    val cats = uiState.categories
    val selected = uiState.selectedCategory
    val data = mapOf("live" to mapOf(
        "loading" to uiState.isLoading,
        "error" to uiState.error.orEmpty(), "hasError" to (uiState.error != null),
        "categories" to cats.map { c -> mapOf("id" to c.id, "name" to c.name, "selected" to (c.id == selected?.id),
            "count" to (c.channels?.values?.count { !it.hidden } ?: 0)) },
        "category" to mapOf("id" to selected?.id.orEmpty(), "name" to selected?.name.orEmpty()),
        "channels" to channels.map(::channelData),
        "hasChannels" to channels.isNotEmpty(), "count" to channels.size,
        "showSettings" to uiState.showSettingsSection,
        "source" to (uiState.liveSources.firstOrNull { it.first == uiState.liveSourceId }?.second ?: "APiX TV"),
    ))
    val actions = buildMap<String, (Map<String, Any?>) -> Unit> {
        put("live.selectCategory") { a -> cats.firstOrNull { it.id == a.str("id") }?.let(onCategory) }
        put("live.openChannel") { a -> channels.firstOrNull { it.id == a.str("id") }?.let(onChannel) }
        put("live.openSearch") { _ -> onSearch() }
        if (uiState.showSettingsSection) put("live.openSettings") { _ -> onSettings() }
    }
    ThemedAppScreen(pkg, "live.main", data, actions)
}

@Composable
fun ThemedLiveSubChannels(
    pkg: ThemePackage,
    title: String,
    channels: List<Channel>,
    onChannel: (Channel) -> Unit,
    onBack: () -> Unit,
) {
    val data = mapOf("live" to mapOf(
        "title" to title, "channels" to channels.map(::channelData), "hasChannels" to channels.isNotEmpty(), "count" to channels.size,
    ))
    ThemedAppScreen(pkg, "live.subchannels", data, mapOf(
        "live.openChannel" to themeAct { a -> channels.firstOrNull { it.id == a.str("id") }?.let(onChannel) },
        "navigation.back" to themeAct { _ -> onBack() },
    ))
}
