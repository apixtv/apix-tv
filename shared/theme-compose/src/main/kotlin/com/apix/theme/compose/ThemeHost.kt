package com.apix.theme.compose

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import com.apix.theme.core.ThemeDataScope
import com.apix.theme.core.ThemeEnvironment
import java.io.File

/**
 * What a screen integration gives the renderer. The renderer never sees classes, lambdas or
 * player objects: only semantic action IDs (checked against the registry) and data paths.
 */
interface ThemeActionHost {
    /** False hides controls bound to this action (no dead buttons). */
    fun isAvailable(actionId: String): Boolean
    fun invoke(actionId: String, args: Map<String, Any?>)
}

/** Platform services the shared Compose renderer cannot implement itself. */
interface ThemePlatformServices {
    fun decodeImage(file: File): ImageBitmap?
    fun loadFont(file: File): FontFamily?
    /** Remote artwork that comes from real app data (posters, logos). Uses the app's image loader. */
    @Composable fun RemoteImage(url: String, contentScale: ContentScale, modifier: Modifier)
    /** Native glyph for a catalogue icon name, or null to use the built-in Material mapping. */
    fun icon(name: String): ImageVector? = null
    /** App-drawn artwork for a `builtin:<name>` image source; draws nothing by default. */
    @Composable fun BuiltinImage(name: String, modifier: Modifier) {}
}

