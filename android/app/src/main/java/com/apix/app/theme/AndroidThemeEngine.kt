package com.apix.app.theme

import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.BitmapFactory
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import coil.compose.AsyncImage
import com.apix.theme.compose.ThemePlatformServices
import com.apix.theme.core.ThemeEnvironment
import com.apix.theme.core.ThemeIntegrity
import com.apix.theme.core.ThemePackage
import com.apix.theme.core.ThemePlatform
import com.apix.theme.core.ThemeRepository
import java.io.File

/**
 * Android entry point of the theme engine. Classic UI is "no active theme"; every screen asks
 * [activeFor] and falls back to its own Classic composable when it gets null.
 */
object AndroidThemeEngine {
    /** Publisher keys trusted for "verified" packages (keyId → raw 32-byte Ed25519 key). */
    private val TRUSTED_KEYS: Map<String, ByteArray> = emptyMap()

    @Volatile private var repo: ThemeRepository? = null
    /** Screens of the active theme disabled after a crash (cached; reset on refresh). */
    @Volatile private var disabled: Set<String>? = null
    var active by mutableStateOf<ThemePackage?>(null)
        private set
    /** Set when the previous launch crashed while drawing a theme and we fell back. */
    var recoveredFrom by mutableStateOf<String?>(null)

    fun capabilities(context: Context): Set<String> = buildSet {
        add("input.touch"); add("input.remote"); add("player.hdrLayer")
        if (isTv(context)) add("device.tv")
        if (android.os.Build.VERSION.SDK_INT >= 26 &&
            context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)) add("player.pip")
    }

    /**
     * formFactor "tv": Android TV / Google TV (TV ui mode or leanback), boxes that declare TV
     * hardware, and generic Android TV Boxes, which often report none of those but never have a
     * touchscreen. Same rule as ApixApplication's TV-Box detection, plus the touchscreen check.
     */
    fun isTv(context: Context): Boolean {
        val pm = context.packageManager
        return (context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager)?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION ||
            pm.hasSystemFeature("android.software.leanback") ||
            pm.hasSystemFeature("android.hardware.type.television") ||
            !pm.hasSystemFeature("android.hardware.touchscreen")
    }

    @Synchronized fun repository(context: Context): ThemeRepository = repo ?: ThemeRepository(
        root = File(context.applicationContext.filesDir, "theme-engine"),
        platform = ThemePlatform.ANDROID,
        capabilities = { capabilities(context.applicationContext) },
        trustStore = ThemeIntegrity.TrustStore(TRUSTED_KEYS, allowUntrusted = true),
    ).also { r ->
        repo = r
        recoveredFrom = runCatching { r.recoverFromCrash() }.getOrNull()
        active = runCatching { r.activePackage() }.getOrNull()
        runCatching { ApixSkin.apply(active, context.applicationContext) }
    }

    fun refresh(context: Context) {
        disabled = null
        active = runCatching { repository(context).activePackage() }.getOrNull()
        runCatching { ApixSkin.apply(active, context.applicationContext) }
    }

    /** The active theme (for skins of native screens) — loads the repository on first use. */
    fun current(context: Context): ThemePackage? { repository(context); return active }

    /**
     * The active theme when it draws [screenId]; null means "use the classic screen". A theme
     * that lacks the screen, or whose screen crashed while drawing, is classic there only.
     */
    fun activeFor(context: Context, screenId: String): ThemePackage? {
        val r = repository(context)
        val pkg = active?.takeIf { screenId in it.screens } ?: return null
        val off = disabled ?: runCatching { r.disabledScreens(pkg.manifest.themeId) }.getOrDefault(emptySet()).also { disabled = it }
        return pkg.takeIf { screenId !in off }
    }

    fun environment(context: Context, widthDp: Int, heightDp: Int, rtl: Boolean): ThemeEnvironment {
        val tv = isTv(context)
        val animScale = runCatching { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) }.getOrDefault(1f)
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
        return ThemeEnvironment(
            platform = ThemePlatform.ANDROID,
            formFactor = when { tv -> "tv"; minOf(widthDp, heightDp) >= 600 -> "tablet"; else -> "phone" },
            widthDp = widthDp, heightDp = heightDp, rtl = rtl,
            reducedMotion = animScale == 0f,
            // TV boxes and low-RAM phones skip blur/shadows/glow.
            lowPerformance = tv || am?.isLowRamDevice == true,
            capabilities = capabilities(context),
        )
    }

    fun onRenderStart(context: Context, pkg: ThemePackage, screenId: String) = repository(context).beginRender(pkg.manifest.themeId, screenId)
    fun onFirstFrame(context: Context, pkg: ThemePackage, screenId: String) = repository(context).confirmRender(pkg.manifest.themeId, screenId)
    fun asset(context: Context, pkg: ThemePackage): (String) -> File? = { repository(context).assetFile(pkg, it) }

    val services: ThemePlatformServices = object : ThemePlatformServices {
        override fun decodeImage(file: File): ImageBitmap? = runCatching {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, opts)
            // Never decode a huge bitmap into memory: downsample to <= 2048 px.
            var sample = 1
            while (maxOf(opts.outWidth, opts.outHeight) / sample > 2048) sample *= 2
            BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
        }.getOrNull()

        override fun loadFont(file: File): FontFamily? = runCatching { FontFamily(Font(file)) }.getOrNull()

        @Composable
        override fun RemoteImage(url: String, contentScale: ContentScale, modifier: Modifier) {
            AsyncImage(model = url, contentDescription = null, contentScale = contentScale, modifier = modifier)
        }

        @Composable
        override fun BuiltinImage(name: String, modifier: Modifier) {
            androidx.compose.foundation.layout.Box(modifier, contentAlignment = androidx.compose.ui.Alignment.Center) {
                com.apix.app.ui.Home.Movies.ui.components.BuiltinStudioLogo(name, androidx.compose.ui.Modifier.matchParentSize())
            }
        }
    }
}
