package com.apix.app.theme

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.apix.theme.compose.ThemeActionHost
import com.apix.theme.compose.ThemeScreenView
import com.apix.theme.core.ThemeBinding
import com.apix.theme.core.ThemeDataScope
import com.apix.theme.core.ThemePackage

/**
 * Generic bridge for every full-app theme screen (movies, details, search, favourites, live).
 * The native screen keeps its own state, loading and navigation; it hands the theme a plain
 * data tree (maps / lists / strings / numbers) and the semantic actions it can perform. Only
 * actions present in [actions] are "available", so the theme hides everything else.
 */
@Composable
fun ThemedAppScreen(
    pkg: ThemePackage,
    screenId: String,
    data: Map<String, Any?>,
    actions: Map<String, (Map<String, Any?>) -> Unit>,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val d = rememberUpdatedState(data)
    val a = rememberUpdatedState(actions)
    val scope = remember {
        ThemeDataScope { path ->
            when (path) {
                "app.name" -> "APiX TV"
                "app.version" -> com.apix.app.BuildConfig.VERSION_NAME
                else -> ThemeBinding.walk(d.value, path)
            }
        }
    }
    val host = remember {
        object : ThemeActionHost {
            override fun isAvailable(actionId: String) = actionId in a.value
            override fun invoke(actionId: String, args: Map<String, Any?>) { a.value[actionId]?.invoke(args) }
        }
    }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val env = remember(maxWidth, maxHeight) {
            AndroidThemeEngine.environment(context, maxWidth.value.toInt(), maxHeight.value.toInt(), rtl = (pkg.manifest.raw["direction"] as? String) != "ltr")
        }
        remember(pkg, screenId) { AndroidThemeEngine.onRenderStart(context, pkg, screenId); 0 }
        ThemeScreenView(
            pkg = pkg, screenId = screenId, env = env, data = scope, host = host,
            services = AndroidThemeEngine.services, assetResolver = AndroidThemeEngine.asset(context, pkg),
            onFirstFrame = { AndroidThemeEngine.onFirstFrame(context, pkg, screenId) },
        )
    }
}

/** Argument helpers for action lambdas. */
fun Map<String, Any?>.str(k: String): String = this[k]?.toString().orEmpty()
fun Map<String, Any?>.int(k: String): Int? = (this[k] as? Number)?.toInt() ?: this[k]?.toString()?.toDoubleOrNull()?.toInt()

/** Gives an action lambda its argument type (Kotlin cannot infer it through `to`). */
fun themeAct(f: (Map<String, Any?>) -> Unit): (Map<String, Any?>) -> Unit = f

/**
 * The active theme when it draws [screenId], read through the engine's state so a theme
 * switched while the screen is open applies at once. Null: draw the classic screen.
 */
@Composable
fun themeFor(screenId: String): ThemePackage? {
    val context = LocalContext.current
    AndroidThemeEngine.active // state read: recompose on theme changes
    return AndroidThemeEngine.activeFor(context, screenId)
}
