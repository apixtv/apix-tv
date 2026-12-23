package com.apix.app.theme

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import com.apix.theme.compose.ThemeActionHost
import com.apix.theme.compose.ThemeScreenView
import com.apix.theme.core.ThemeDataScope
import com.apix.theme.core.ThemePackage

/**
 * Bridge from the existing PlayerScreen to a theme. The ExoPlayer instance, PlayerView, dialogs,
 * drawers, subtitle engine and source switching all stay in PlayerScreen; the theme only draws
 * the control layer and calls back through these semantic actions.
 */
class PlayerThemeBridge(
    val data: (String) -> Any?,
    val available: (String) -> Boolean,
    val invoke: (String, Map<String, Any?>) -> Unit,
    val onInteraction: () -> Unit,
)

@Composable
fun ThemedPlayerOverlay(pkg: ThemePackage, bridge: PlayerThemeBridge, modifier: Modifier = Modifier, onSurfacesOpen: (Boolean) -> Unit = {}) {
    val context = LocalContext.current
    val b = rememberUpdatedState(bridge)
    val data = remember { ThemeDataScope { path -> b.value.data(path) } }
    val host = remember {
        object : ThemeActionHost {
            override fun isAvailable(actionId: String) = b.value.available(actionId)
            override fun invoke(actionId: String, args: Map<String, Any?>) { b.value.onInteraction(); b.value.invoke(actionId, args) }
        }
    }
    BoxWithConstraints(
        modifier.fillMaxSize().pointerInput(Unit) {
            // Any touch on the themed layer keeps the controls alive (same as D-pad presses).
            awaitPointerEventScope { while (true) { awaitPointerEvent(PointerEventPass.Initial); b.value.onInteraction() } }
        }
    ) {
        val env = remember(maxWidth, maxHeight) {
            AndroidThemeEngine.environment(context, maxWidth.value.toInt(), maxHeight.value.toInt(), rtl = (pkg.manifest.raw["direction"] as? String) != "ltr")
        }
        remember(pkg) { AndroidThemeEngine.onRenderStart(context, pkg, "player.native"); 0 }
        ThemeScreenView(
            pkg = pkg, screenId = "player.native", env = env, data = data, host = host,
            services = AndroidThemeEngine.services, assetResolver = AndroidThemeEngine.asset(context, pkg),
            onFirstFrame = { AndroidThemeEngine.onFirstFrame(context, pkg, "player.native") },
            onSurfacesOpen = onSurfacesOpen,
        )
    }
}
