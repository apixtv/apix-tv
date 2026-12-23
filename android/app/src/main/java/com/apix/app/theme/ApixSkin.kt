package com.apix.app.theme

import android.content.Context
import android.content.res.Configuration
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import com.apix.theme.core.ThemeBinding
import com.apix.theme.core.ThemePackage

/**
 * Runtime 1.2 "skin": the `ui` section of a theme's tokens.json styles every native part of the
 * app that is not a declarative screen — player menus (subtitles, qualities, servers, episodes,
 * channels), the shared loading screen, the start-up screens (gate / code / IPTV login), the
 * native tab bars and the classic settings pages. Only looks come from the theme; the menus keep
 * their own logic (grouped servers, «عربي 1» subtitle groups, season → episodes).
 *
 * `ui.phone`, `ui.tablet` and `ui.tv` override any part for that form factor. With no theme (or
 * no `ui` section) every getter returns null and each screen keeps its Classic look exactly.
 */
object ApixSkin {
    class Dialog(
        val panel: Brush, val panelColor: Color, val border: Color, val borderWidth: Float, val radius: Float,
        val rowRadius: Float, val title: Color, val text: Color, val subText: Color, val accent: Color, val onAccent: Color,
        val rowBg: Color, val rowActive: Color, val rowFocus: Color, val focusBorder: Color, val divider: Color,
        val header: Color, val scrim: Color, val chip: Color,
    ) {
        val panelShape get() = RoundedCornerShape(radius.dp)
        val rowShape get() = RoundedCornerShape(rowRadius.dp)
    }

    class Loader(
        val background: Brush, val logoTint: Color, val bar: Brush, val track: Color, val text: Color, val subText: Color,
        val accent: Color, val style: String, val showLogo: Boolean, val barWidth: Float, val barHeight: Float, val logoWidth: Float,
    )

    class Screen(
        val background: Brush, val backgroundColor: Color, val surface: Color, val surface2: Color, val text: Color, val text2: Color,
        val accent: Color, val onAccent: Color, val danger: Color, val line: Color, val radius: Float, val buttonRadius: Float,
        val fieldBackground: Color, val fieldText: Color, val fieldHint: Color, val fieldBorder: Color, val buttonBackground: Color,
        val buttonText: Color, val secondaryButtonBackground: Color, val secondaryButtonText: Color, val statusBar: Color,
    )

    class Nav(
        val background: Brush, val backgroundColor: Color, val item: Color, val selected: Color, val selectedBackground: Color,
        val border: Color, val radius: Float, val floating: Boolean, val showLabels: Boolean, val height: Float,
    )

    var themed by mutableStateOf(false); private set
    var dialog by mutableStateOf<Dialog?>(null); private set
    var loader by mutableStateOf<Loader?>(null); private set
    var screen by mutableStateOf<Screen?>(null); private set
    var nav by mutableStateOf<Nav?>(null); private set
    /** Movies tabs the theme hides (e.g. "settings") and the order of the rest. */
    var hiddenTabs by mutableStateOf<Set<String>>(emptySet()); private set
    var tabOrder by mutableStateOf<List<String>>(emptyList()); private set
    /** Hidden rows of the classic settings pages (ids: favorites, downloads, notifications, account, reload…). */
    var hiddenSettings by mutableStateOf<Set<String>>(emptySet()); private set
    var settingsOrder by mutableStateOf<List<String>>(emptyList()); private set
    var playerAutoHideMs by mutableStateOf<Long?>(null); private set
    /** Colour of the native buffering ring while a theme is active (ui.player.bufferingColor, else the accent). */
    var playerBufferingColor by mutableStateOf<Color?>(null); private set
    /** ui.player.buffering: "auto" (theme ring when the theme draws one), "native" (always the app ring) or "hidden". */
    var playerBufferingMode by mutableStateOf("auto"); private set
    var loadingLabel by mutableStateOf<String?>(null); private set

    fun formFactor(context: Context): String {
        if (AndroidThemeEngine.isTv(context)) return "tv"
        val sw = context.resources.configuration.smallestScreenWidthDp
        return if (sw >= 600) "tablet" else "phone"
    }

    fun apply(pkg: ThemePackage?, context: Context) {
        val tokens = pkg?.tokens.orEmpty()
        val base = tokens["ui"] as? Map<*, *>
        if (pkg == null || base == null) { clear(); return }
        val ff = formFactor(context)
        @Suppress("UNCHECKED_CAST")
        val ui = deepMerge(base as Map<String, Any?>, (base[ff] as? Map<String, Any?>).orEmpty())
        val r = Reader(tokens)
        val d = ui["dialog"] as? Map<*, *>
        val l = ui["loader"] as? Map<*, *>
        val s = ui["screen"] as? Map<*, *>
        val n = ui["nav"] as? Map<*, *>
        val accent = r.color(s?.get("accent")) ?: r.color(d?.get("accent")) ?: r.color(tokens["colors"].let { (it as? Map<*, *>)?.get("gold") }) ?: Color(0xFFF4C84A)
        dialog = d?.let {
            val panelColor = r.color(it["panelColor"]) ?: r.color(it["panel"]) ?: Color(0xF20D0F13)
            Dialog(
                panel = r.brush(it["panel"]) ?: SolidColor(panelColor), panelColor = panelColor,
                border = r.color(it["border"]) ?: Color(0x33FFFFFF), borderWidth = r.num(it["borderWidth"]) ?: 1f,
                radius = r.num(it["radius"]) ?: 22f, rowRadius = r.num(it["rowRadius"]) ?: 14f,
                title = r.color(it["title"]) ?: accent, text = r.color(it["text"]) ?: Color(0xFFF7F7F8),
                subText = r.color(it["subText"]) ?: Color(0xFFA1A3AA), accent = r.color(it["accent"]) ?: accent,
                onAccent = r.color(it["onAccent"]) ?: Color(0xFF08090C), rowBg = r.color(it["rowBackground"]) ?: Color(0x0BFFFFFF),
                rowActive = r.color(it["rowActive"]) ?: Color(0x29F4C84A), rowFocus = r.color(it["rowFocus"]) ?: Color(0x1FFFFFFF),
                focusBorder = r.color(it["focusBorder"]) ?: accent, divider = r.color(it["divider"]) ?: Color(0x1FFFFFFF),
                header = r.color(it["header"]) ?: Color.Transparent, scrim = r.color(it["scrim"]) ?: Color(0x8C000000),
                chip = r.color(it["chip"]) ?: Color(0x13FFFFFF),
            )
        }
        loader = l?.let {
            Loader(
                background = r.brush(it["background"]) ?: SolidColor(Color.Black), logoTint = r.color(it["logoTint"]) ?: Color(0xFFECECF0),
                bar = r.brush(it["bar"]) ?: SolidColor(Color(0xFFEDEDF0)), track = r.color(it["track"]) ?: Color(0x33FFFFFF),
                text = r.color(it["text"]) ?: Color(0xFF8E8E93), subText = r.color(it["subText"]) ?: Color(0xFF636366),
                accent = r.color(it["accent"]) ?: accent, style = (it["style"] as? String) ?: "bar",
                showLogo = it["showLogo"] as? Boolean ?: true, barWidth = r.num(it["barWidth"]) ?: 150f,
                barHeight = r.num(it["barHeight"]) ?: 4f, logoWidth = r.num(it["logoWidth"]) ?: 170f,
            )
        }
        screen = s?.let {
            val bg = r.color(it["backgroundColor"]) ?: r.color(it["background"]) ?: Color(0xFF08090C)
            Screen(
                background = r.brush(it["background"]) ?: SolidColor(bg), backgroundColor = bg,
                surface = r.color(it["surface"]) ?: Color(0xD9111318), surface2 = r.color(it["surface2"]) ?: Color(0xFF171A20),
                text = r.color(it["text"]) ?: Color(0xFFF7F7F8), text2 = r.color(it["text2"]) ?: Color(0xFFA1A3AA),
                accent = accent, onAccent = r.color(it["onAccent"]) ?: Color(0xFF08090C), danger = r.color(it["danger"]) ?: Color(0xFFE5484D),
                line = r.color(it["line"]) ?: Color(0x1FFFFFFF), radius = r.num(it["radius"]) ?: 20f, buttonRadius = r.num(it["buttonRadius"]) ?: 16f,
                fieldBackground = r.color(it["fieldBackground"]) ?: Color(0x13FFFFFF), fieldText = r.color(it["fieldText"]) ?: Color(0xFFF7F7F8),
                fieldHint = r.color(it["fieldHint"]) ?: Color(0xFF737780), fieldBorder = r.color(it["fieldBorder"]) ?: Color(0x33FFFFFF),
                buttonBackground = r.color(it["buttonBackground"]) ?: accent, buttonText = r.color(it["buttonText"]) ?: Color(0xFF08090C),
                secondaryButtonBackground = r.color(it["secondaryButtonBackground"]) ?: Color(0x1CFFFFFF),
                secondaryButtonText = r.color(it["secondaryButtonText"]) ?: Color(0xFFF7F7F8),
                statusBar = r.color(it["statusBar"]) ?: bg,
            )
        }
        nav = n?.let {
            val bg = r.color(it["backgroundColor"]) ?: r.color(it["background"]) ?: Color(0xF2111318)
            Nav(
                background = r.brush(it["background"]) ?: SolidColor(bg), backgroundColor = bg,
                item = r.color(it["item"]) ?: Color(0xFFA1A3AA), selected = r.color(it["selected"]) ?: accent,
                selectedBackground = r.color(it["selectedBackground"]) ?: Color(0x29F4C84A), border = r.color(it["border"]) ?: Color(0x1FFFFFFF),
                radius = r.num(it["radius"]) ?: 28f, floating = it["floating"] as? Boolean ?: true,
                showLabels = it["showLabels"] as? Boolean ?: true, height = r.num(it["height"]) ?: 64f,
            )
        }
        val movies = ui["movies"] as? Map<*, *>
        hiddenTabs = (movies?.get("hiddenTabs") as? List<*>)?.mapNotNull { it as? String }?.toSet().orEmpty()
        tabOrder = (movies?.get("tabOrder") as? List<*>)?.mapNotNull { it as? String }.orEmpty()
        val settings = ui["settings"] as? Map<*, *>
        hiddenSettings = (settings?.get("hidden") as? List<*>)?.mapNotNull { it as? String }?.toSet().orEmpty()
        settingsOrder = (settings?.get("order") as? List<*>)?.mapNotNull { it as? String }.orEmpty()
        val pl = ui["player"] as? Map<*, *>
        playerAutoHideMs = r.num(pl?.get("autoHideMs"))?.toLong()?.coerceIn(1500L, 15000L)
        playerBufferingColor = r.color(pl?.get("bufferingColor")) ?: accent
        playerBufferingMode = (pl?.get("buffering") as? String)?.takeIf { it in setOf("auto", "native", "hidden") } ?: "auto"
        loadingLabel = (l?.get("label") as? String)?.takeIf { it.isNotBlank() }
        themed = true
    }

    private fun clear() {
        themed = false; dialog = null; loader = null; screen = null; nav = null
        hiddenTabs = emptySet(); tabOrder = emptyList(); hiddenSettings = emptySet(); settingsOrder = emptyList()
        playerAutoHideMs = null; loadingLabel = null; playerBufferingColor = null; playerBufferingMode = "auto"
    }

    /** Orders ids by the theme's list (unknown ids keep their place after the listed ones) and drops hidden ones. */
    fun <T> arrange(items: List<T>, id: (T) -> String, order: List<String>, hidden: Set<String>): List<T> {
        val visible = items.filter { id(it) !in hidden }
        if (order.isEmpty()) return visible
        return visible.sortedBy { order.indexOf(id(it)).let { i -> if (i < 0) order.size + visible.indexOf(it) else i } }
    }

    fun argb(c: Color): Int = c.toArgb()

    @Suppress("UNCHECKED_CAST")
    private fun deepMerge(a: Map<String, Any?>, b: Map<String, Any?>): Map<String, Any?> {
        if (b.isEmpty()) return a
        val out = LinkedHashMap(a)
        for ((k, v) in b) {
            val cur = out[k]
            out[k] = if (cur is Map<*, *> && v is Map<*, *>) deepMerge(cur as Map<String, Any?>, v as Map<String, Any?>) else v
        }
        return out
    }

    private class Reader(val tokens: Map<String, Any?>) {
        fun tok(v: Any?): Any? = ThemeBinding.token(v, tokens)
        fun num(v: Any?): Float? = (tok(v) as? Number)?.toFloat()
        fun color(v: Any?): Color? {
            val s = tok(v) as? String ?: return null
            if (s == "transparent") return Color.Transparent
            val hex = s.removePrefix("#")
            val n = hex.toLongOrNull(16) ?: return null
            return when (hex.length) {
                6 -> Color((0xFF000000 or n).toInt())
                8 -> Color(n.toInt())
                else -> null
            }
        }
        fun brush(v: Any?): Brush? {
            color(v)?.let { return SolidColor(it) }
            val m = tok(v) as? Map<*, *> ?: return null
            val cols = (m["colors"] as? List<*>)?.mapNotNull { color(it) } ?: return null
            if (cols.size < 2) return cols.firstOrNull()?.let { SolidColor(it) }
            val stops = (m["stops"] as? List<*>)?.mapNotNull { (it as? Number)?.toFloat() }?.takeIf { it.size == cols.size }
            val pairs = stops?.zip(cols)?.toTypedArray()
            return when (m["type"]) {
                "horizontal" -> if (pairs != null) Brush.horizontalGradient(*pairs) else Brush.horizontalGradient(cols)
                "radial" -> if (pairs != null) Brush.radialGradient(*pairs) else Brush.radialGradient(cols)
                "linear" -> if (pairs != null) Brush.linearGradient(*pairs, start = Offset.Zero, end = Offset.Infinite) else Brush.linearGradient(cols)
                else -> if (pairs != null) Brush.verticalGradient(*pairs) else Brush.verticalGradient(cols)
            }
        }
    }
}

/** Player-menu colours: the theme's `ui.dialog` or the Classic look when there is none. */
object SkinDlg {
    private val d get() = ApixSkin.dialog
    val panel: Brush get() = d?.panel ?: SolidColor(Color(0xFF111111))
    val panelColor: Color get() = d?.panelColor ?: Color(0xFF111111)
    val header: Color get() = d?.header ?: Color(0xFF0A0A0A)
    val border: Color get() = d?.border ?: Color.White.copy(0.2f)
    val divider: Color get() = d?.divider ?: Color(0xFF222222)
    val rowActive: Color get() = d?.rowActive ?: Color(0xFF2A2A2A)
    val rowFocus: Color get() = d?.rowFocus ?: Color.White.copy(0.1f)
    val focusBorder: Color get() = d?.focusBorder ?: Color.White
    val text: Color get() = d?.text ?: Color.White
    val subText: Color get() = d?.subText ?: Color(0xFFAAAAAA)
    val chip: Color get() = d?.chip ?: Color(0xFF222222)
    val panelShape get() = d?.panelShape ?: RoundedCornerShape(12.dp)
    val rowShape get() = d?.rowShape ?: RoundedCornerShape(8.dp)
    fun accent(classic: Color): Color = d?.accent ?: classic
}
