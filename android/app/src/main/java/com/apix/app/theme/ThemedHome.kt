package com.apix.app.theme

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.apix.app.BuildConfig
import com.apix.theme.compose.ThemeActionHost
import com.apix.theme.compose.ThemeScreenView
import com.apix.theme.core.ThemeDataScope
import com.apix.theme.core.ThemePackage

/** Real callbacks of the Android home hub, exposed to themes as semantic actions. */
class HomeActions(
    val openLive: () -> Unit,
    val openMovies: () -> Unit,
    val openSettings: () -> Unit,
    val openNotifications: () -> Unit,
    val openProfile: () -> Unit,
    val openThemes: () -> Unit,
)

@Composable
fun ThemedHome(pkg: ThemePackage, time: String, date: String, unread: Int, actions: HomeActions, preview: Boolean = false, showThemes: Boolean = false) {
    val context = LocalContext.current
    val t = rememberUpdatedState(time); val d = rememberUpdatedState(date); val u = rememberUpdatedState(unread)
    val a = rememberUpdatedState(actions)
    val st = rememberUpdatedState(showThemes)
    val data = remember {
        ThemeDataScope { path ->
            when (path) {
                "home.time" -> t.value
                "home.date" -> d.value
                "home.unreadNotifications" -> u.value
                "home.hasUnread" -> u.value > 0
                "home.showThemes" -> st.value
                "app.name" -> "APiX TV"
                "app.version" -> BuildConfig.VERSION_NAME
                "app.preview" -> preview
                else -> null
            }
        }
    }
    val host = remember(preview) {
        object : ThemeActionHost {
            override fun isAvailable(actionId: String) = actionId in setOf(
                "app.openLive", "app.openMovies", "app.openSettings", "app.openNotifications", "app.openProfile") ||
                // «الثيمات» exists only while the admin switch «إظهار الثيمات» is on.
                (actionId == "app.openThemes" && st.value)
            override fun invoke(actionId: String, args: Map<String, Any?>) {
                if (preview) return // preview shows the design; navigation stays in the manager
                when (actionId) {
                    "app.openLive" -> a.value.openLive()
                    "app.openMovies" -> a.value.openMovies()
                    "app.openSettings" -> a.value.openSettings()
                    "app.openNotifications" -> a.value.openNotifications()
                    "app.openProfile" -> a.value.openProfile()
                    "app.openThemes" -> a.value.openThemes()
                }
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val env = remember(maxWidth, maxHeight) {
            AndroidThemeEngine.environment(context, maxWidth.value.toInt(), maxHeight.value.toInt(), rtl = (pkg.manifest.raw["direction"] as? String) != "ltr")
        }
        remember(pkg) { if (!preview) AndroidThemeEngine.onRenderStart(context, pkg, "app.home"); 0 }
        ThemeScreenView(
            pkg = pkg, screenId = "app.home", env = env, data = data, host = host,
            services = AndroidThemeEngine.services, assetResolver = AndroidThemeEngine.asset(context, pkg),
            onFirstFrame = { if (!preview) AndroidThemeEngine.onFirstFrame(context, pkg, "app.home") },
        )
    }
}
