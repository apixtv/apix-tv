package com.apix.app.ui.Home.Movies.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.apix.app.ui.Home.Movies.data.ApixUiState
import com.apix.app.ui.Home.Movies.data.ReleaseDates
import com.apix.app.ui.Home.Movies.notifications.ReleaseNotifications
import com.apix.app.ui.Home.Movies.notifications.SeriesNotifications
import com.apix.app.ui.Home.Movies.ui.components.*
import com.apix.app.ui.Home.Movies.ui.theme.*

/** One followed title: series bell (new episodes) or release reminder (unlock date). */
data class FollowedEntry(val key: String, val title: String, val route: String, val detail: String, val series: Boolean)

@Composable
fun NotificationsScreen(state: ApixUiState, onBack: () -> Unit, onOpen: (String) -> Unit, onUnfollow: (Boolean, String) -> Unit) {
    val context = LocalContext.current
    // Re-read whenever follow state changes (bell in details or unfollow here).
    val entries = remember(state.followedSeries, state.followedReleases) {
        val series = SeriesNotifications.entries(context).let { json ->
            json.keys().asSequence().toList().mapNotNull { k ->
                val o = json.optJSONObject(k) ?: return@mapNotNull null
                val last = o.optString("last")
                FollowedEntry(k, o.optString("title").ifBlank { "مسلسل" }, o.optString("route"),
                    if (last.contains(':')) "آخر حلقة: الموسم ${last.substringBefore(':')} - الحلقة ${last.substringAfter(':')}" else "إشعار عند نزول حلقة جديدة", true)
            }
        }
        val releases = ReleaseNotifications.entries(context).let { json ->
            json.keys().asSequence().toList().mapNotNull { k ->
                val o = json.optJSONObject(k) ?: return@mapNotNull null
                FollowedEntry(k, o.optString("title").ifBlank { "عمل قادم" }, o.optString("route"),
                    "ينزل بتاريخ ${ReleaseDates.display(o.optString("date"))}", false)
            }
        }
        series + releases
    }
    val themed = com.apix.app.theme.themeFor("notifications")
    if (themed != null) {
        val key = { e: FollowedEntry -> (if (e.series) "s:" else "r:") + e.key }
        val items = entries.map { e ->
            mapOf(
                "id" to key(e), "title" to e.title, "detail" to e.detail,
                "kind" to (if (e.series) "series" else "release"),
                "kindLabel" to (if (e.series) "حلقات جديدة" else "موعد النزول"),
                "isSeries" to e.series, "isRelease" to !e.series, "canOpen" to e.route.isNotBlank(),
                "openLabel" to "فتح", "unfollowLabel" to "إيقاف",
            )
        }
        com.apix.app.theme.ThemedAppScreen(themed, "notifications", mapOf("notifications" to mapOf(
            "title" to "الإشعارات", "items" to items, "count" to items.size, "hasItems" to items.isNotEmpty(), "empty" to items.isEmpty(),
            "seriesCount" to entries.count { it.series }, "releaseCount" to entries.count { !it.series },
            "emptyText" to "لم تفعّل الجرس لأي مسلسل بعد. فعّله من صفحة المسلسل لتصلك إشعارات الحلقات الجديدة.",
        )), mapOf(
            "navigation.back" to com.apix.app.theme.themeAct { onBack() },
            "notifications.open" to com.apix.app.theme.themeAct { a -> entries.firstOrNull { key(it) == a["id"]?.toString() }?.takeIf { it.route.isNotBlank() }?.let { onOpen(it.route) } },
            "notifications.unfollow" to com.apix.app.theme.themeAct { a -> entries.firstOrNull { key(it) == a["id"]?.toString() }?.let { onUnfollow(it.series, it.key) } },
        ))
        return
    }
    Column(Modifier.fillMaxSize().background(ApixBackground)) {
        AppTopBar("الإشعارات", onBack = onBack)
        if (entries.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text("لم تفعّل الجرس لأي مسلسل بعد. فعّله من صفحة المسلسل لتصلك إشعارات الحلقات الجديدة.", color = ApixGray)
            }
        } else {
            LazyColumn(contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(entries, key = { (if (it.series) "s:" else "r:") + it.key }) { entry ->
                    SettingsRow(entry.title, entry.detail) {
                        Row {
                            if (entry.route.isNotBlank()) TextButton(onClick = { onOpen(entry.route) }) { Text("فتح") }
                            TextButton(onClick = { onUnfollow(entry.series, entry.key) }) { Text("إيقاف") }
                        }
                    }
                }
            }
        }
    }
}
