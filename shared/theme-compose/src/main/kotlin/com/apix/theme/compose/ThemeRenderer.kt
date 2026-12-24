package com.apix.theme.compose

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.apix.theme.core.*
import java.io.File

/** Everything a node needs while rendering; created once per screen. */
@Stable
class ThemeRenderContext internal constructor(
    val pkg: ThemePackage,
    val env: ThemeEnvironment,
    val host: ThemeActionHost,
    val services: ThemePlatformServices,
    val ui: SnapshotStateMap<String, Any?>,
    private val assetResolver: (String) -> File?,
) {
    private val bitmaps = HashMap<String, ImageBitmap?>()
    private val fonts = HashMap<String, FontFamily?>()
    fun bitmap(src: String): ImageBitmap? = bitmaps.getOrPut(src) { assetResolver(src)?.let(services::decodeImage) }
    fun font(name: String): FontFamily? = fonts.getOrPut(name) {
        val src = ThemeBinding.walk(pkg.tokens, "fonts.$name") as? String ?: return@getOrPut null
        assetResolver(src)?.let(services::loadFont)
    }
    fun available(id: String) = if (id.startsWith("ui.")) true else host.isAvailable(id)
    /** Sheets / overlays currently open (runtime 1.2): lets a host keep e.g. player controls visible. */
    internal var openSurfaces by mutableIntStateOf(0)
    /** Remote-control navigation: a TV screen always has a focused control. */
    val autoFocus: Boolean get() = env.formFactor == "tv" || "device.tv" in env.capabilities

    fun dispatch(ref: ThemeActionRef, scope: ThemeDataScope) {
        val args = ref.args.mapValues { (_, v) -> ThemeBinding.resolve(v, scope) }
        when (ref.action) {
            "ui.set" -> (args["key"] as? String)?.let { ui[it] = args["value"] }
            "ui.toggle" -> (args["key"] as? String)?.let { ui[it] = !ThemeConditions.truthy(ui[it]) }
            else -> if (host.isAvailable(ref.action)) host.invoke(ref.action, args)
        }
    }
}

/**
 * Renders one screen of a validated theme. The tree comes from the package; layout, focus,
 * input and drawing are native Compose. Player screens draw over the app's own video surface.
 */
@Composable
fun ThemeScreenView(
    pkg: ThemePackage,
    screenId: String,
    env: ThemeEnvironment,
    data: ThemeDataScope,
    host: ThemeActionHost,
    services: ThemePlatformServices,
    assetResolver: (String) -> File?,
    modifier: Modifier = Modifier,
    onFirstFrame: () -> Unit = {},
    onSurfacesOpen: (Boolean) -> Unit = {},
) {
    val screen = pkg.screens[screenId] ?: return
    val ui = remember(pkg.manifest.themeId, screenId) { mutableStateMapOf<String, Any?>() }
    val ctx = remember(pkg, env, host, services) { ThemeRenderContext(pkg, env, host, services, ui, assetResolver) }
    val scope = remember(ctx, data) { RootScope(data, ctx) }
    LaunchedEffect(pkg.manifest.themeId, screenId) { onFirstFrame() }
    val anyOpen = ctx.openSurfaces > 0
    LaunchedEffect(anyOpen) { onSurfacesOpen(anyOpen) }
    val registry = remember(ctx) { FocusRegistry() }
    var hasFocus by remember { mutableStateOf(false) }
    // Remote control: give the screen a focused control on entry and whenever the focused
    // control leaves the tree (play ↔ pause swap, a sheet closing, a list reloading).
    LaunchedEffect(registry, hasFocus) {
        if (!hasFocus && (ctx.autoFocus || registry.hasExplicit())) {
            kotlinx.coroutines.delay(90)
            if (!hasFocus) registry.focusBest()
        }
    }
    CompositionLocalProvider(
        LocalLayoutDirection provides if (env.rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
        LocalFocusRegistry provides registry,
    ) {
        val root = ThemeSelection.root(screen, env, scope, ctx::available)
        Box(modifier.fillMaxSize().onFocusChanged { hasFocus = it.hasFocus }) { RenderNode(root, scope, ctx, Slot.BOX, Modifier.matchParentSize()) }
    }
}

/**
 * Focusable controls of one screen or one open sheet, in composition order. Used to put the
 * remote-control focus somewhere sensible: the last focused control if it still exists, else a
 * control marked requestFocus, else the first one.
 */
internal class FocusRegistry {
    private class Entry(val nodeId: String, val fr: FocusRequester, val explicit: Boolean)
    private val entries = LinkedHashMap<Any, Entry>()
    private var lastFocused: String? = null
    fun add(key: Any, nodeId: String, fr: FocusRequester, explicit: Boolean) { entries[key] = Entry(nodeId, fr, explicit) }
    fun remove(key: Any) { entries.remove(key) }
    fun focused(nodeId: String) { lastFocused = nodeId }
    fun hasExplicit() = entries.values.any { it.explicit }
    fun focusBest(): Boolean {
        val order = buildList {
            lastFocused?.let { id -> entries.values.filter { it.nodeId == id }.forEach { add(it) } }
            entries.values.filter { it.explicit }.forEach { add(it) }
            addAll(entries.values)
        }
        for (e in order) if (runCatching { e.fr.requestFocus() }.isSuccess) return true
        return false
    }
}

internal val LocalFocusRegistry = staticCompositionLocalOf<FocusRegistry?> { null }

private class RootScope(private val data: ThemeDataScope, private val ctx: ThemeRenderContext) : ThemeDataScope {
    override fun get(path: String): Any? = when {
        path.startsWith("ui.") -> ctx.ui[path.substring(3)]
        path.startsWith("env.") -> when (path) {
            "env.formFactor" -> ctx.env.formFactor; "env.orientation" -> ctx.env.orientation
            "env.width" -> ctx.env.widthDp; "env.height" -> ctx.env.heightDp; "env.platform" -> ctx.env.platform.id
            "env.rtl" -> ctx.env.rtl; else -> null
        }
        path.startsWith("theme.") -> when (path) { "theme.name" -> ctx.pkg.manifest.name; "theme.version" -> ctx.pkg.manifest.version; else -> null }
        else -> data.get(path)
    }
}

private class EventScope(private val parent: ThemeDataScope, private val value: Any?) : ThemeDataScope {
    override fun get(path: String) = if (path == "event.value") value else parent.get(path)
}

internal enum class Slot { BOX, ROW, COLUMN, NONE }

// ───────────────────────── value helpers ─────────────────────────

internal class P(private val raw: Map<String, Any?>, private val scope: ThemeDataScope, private val tokens: Map<String, Any?>) {
    operator fun get(k: String): Any? = ThemeBinding.token(ThemeBinding.resolve(ThemeBinding.token(raw[k], tokens), scope), tokens)
    fun str(k: String): String? = get(k)?.let { ThemeBinding.display(it) }
    fun num(k: String): Float? = (get(k) as? Number)?.toFloat() ?: (get(k) as? String)?.toFloatOrNull()
    fun bool(k: String): Boolean? = when (val v = get(k)) { is Boolean -> v; null -> null; else -> ThemeConditions.truthy(v) }
    fun color(k: String): Color? = parseColor(get(k))
    fun brush(k: String): Brush? = parseBrush(get(k), tokens)
    fun has(k: String) = raw.containsKey(k)
}

internal fun parseColor(v: Any?): Color? {
    val s = v as? String ?: return null
    if (s == "transparent") return Color.Transparent
    if (!s.startsWith("#")) return null
    val hex = s.substring(1)
    val n = hex.toLongOrNull(16) ?: return null
    return when (hex.length) { 6 -> Color(0xFF000000 or n); 8 -> Color(n); else -> null }
}

internal fun parseBrush(v: Any?, tokens: Map<String, Any?>): Brush? {
    parseColor(v)?.let { return SolidColor(it) }
    val m = v as? Map<*, *> ?: return null
    val cols = (m["colors"] as? List<*>)?.mapNotNull { parseColor(ThemeBinding.token(it, tokens)) } ?: return null
    if (cols.size < 2) return null
    val stops = (m["stops"] as? List<*>)?.mapNotNull { (it as? Number)?.toFloat() }
    val pairs = if (stops != null && stops.size == cols.size) stops.zip(cols).toTypedArray() else null
    return when (m["type"]) {
        "horizontal" -> if (pairs != null) Brush.horizontalGradient(*pairs) else Brush.horizontalGradient(cols)
        "radial" -> if (pairs != null) Brush.radialGradient(*pairs) else Brush.radialGradient(cols)
        "linear" -> if (pairs != null) Brush.linearGradient(*pairs) else Brush.linearGradient(cols)
        else -> if (pairs != null) Brush.verticalGradient(*pairs) else Brush.verticalGradient(cols)
    }
}

private fun align2d(s: String?): Alignment = when (s) {
    "start", "centerStart" -> Alignment.CenterStart; "end", "centerEnd" -> Alignment.CenterEnd
    "top", "topCenter" -> Alignment.TopCenter; "bottom", "bottomCenter" -> Alignment.BottomCenter
    "topStart" -> Alignment.TopStart; "topEnd" -> Alignment.TopEnd
    "bottomStart" -> Alignment.BottomStart; "bottomEnd" -> Alignment.BottomEnd
    else -> Alignment.Center
}
private fun alignH(s: String?): Alignment.Horizontal = when (s) { "start", "topStart", "bottomStart", "centerStart" -> Alignment.Start; "end", "topEnd", "bottomEnd", "centerEnd" -> Alignment.End; else -> Alignment.CenterHorizontally }
private fun alignV(s: String?): Alignment.Vertical = when (s) { "top", "topStart", "topEnd", "topCenter", "start" -> Alignment.Top; "bottom", "bottomStart", "bottomEnd", "bottomCenter", "end" -> Alignment.Bottom; else -> Alignment.CenterVertically }

private fun shapeOf(p: P): Shape {
    val r = (p.num("radius") ?: 0f).dp
    return when (p.str("shape")) {
        "circle" -> CircleShape; "pill" -> RoundedCornerShape(50); "cut" -> CutCornerShape(r)
        "rect" -> RoundedCornerShape(0.dp); else -> RoundedCornerShape(r)
    }
}

private fun edges(v: Any?): PaddingValues? = when (v) {
    is Number -> PaddingValues(v.toFloat().dp)
    is List<*> -> {
        val n = v.mapNotNull { (it as? Number)?.toFloat() }
        when (n.size) { 2 -> PaddingValues(horizontal = n[0].dp, vertical = n[1].dp); 4 -> PaddingValues(n[0].dp, n[1].dp, n[2].dp, n[3].dp); else -> null }
    }
    else -> null
}

private fun fontWeight(s: String?) = when (s) {
    "thin" -> FontWeight.Thin; "light" -> FontWeight.Light; "medium" -> FontWeight.Medium; "semibold" -> FontWeight.SemiBold
    "bold" -> FontWeight.Bold; "black" -> FontWeight.Black; else -> FontWeight.Normal
}

/** Expands repeat nodes into (node, scope) instances. */
private fun expand(children: List<ThemeNode>, scope: ThemeDataScope): List<Triple<ThemeNode, ThemeDataScope, Any>> {
    val out = ArrayList<Triple<ThemeNode, ThemeDataScope, Any>>()
    for (c in children) {
        val r = c.repeat
        if (r == null) { out += Triple(c, scope, c.id); continue }
        val items = (scope.get(r.items) as? List<*>).orEmpty().let { if (r.limit != null) it.take(r.limit) else it }
        items.forEachIndexed { i, item ->
            val key = r.key?.let { ThemeBinding.walk(item, it) }?.toString() ?: "$i"
            out += Triple(c, ItemScope(scope, r.alias, item, i), "${c.id}#$key")
        }
    }
    return out
}

// ───────────────────────── node rendering ─────────────────────────

private val INTERACTIVE = setOf("button", "iconButton", "chip", "card", "listItem")

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun RenderNode(node: ThemeNode, scope: ThemeDataScope, ctx: ThemeRenderContext, slot: Slot, slotModifier: Modifier = Modifier) {
    if (node.condition != null && !ThemeConditions.eval(node.condition, ctx.env, scope, ctx::available)) return
    // A control bound to an action this device/session cannot perform is not shown.
    val click = node.on["click"]; val longClick = node.on["longClick"]
    if (click != null && !ctx.available(click.action) && (longClick == null || !ctx.available(longClick.action))) return
    val p = P(ThemeSelection.props(node, ctx.env, scope, ctx::available), scope, ctx.pkg.tokens)
    val interactive = node.type in INTERACTIVE || ((node.type == "box" || node.type == "row" || node.type == "column") && (click != null || longClick != null))
    val enabled = p.bool("enabled") != false
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val pressed by interaction.collectIsPressedAsState()
    val selected = p.bool("selected") == true
    val shape = shapeOf(p)

    var m: Modifier = slotModifier
    val ox = p.num("offsetX"); val oy = p.num("offsetY")
    if (ox != null || oy != null) m = m.offset((ox ?: 0f).dp, (oy ?: 0f).dp)
    p.num("zIndex")?.let { m = m.zIndex(it) }
    m = m.then(sizeModifier(p))
    p.num("aspectRatio")?.let { m = m.aspectRatio(it) }
    if (interactive && focused) {
        val s = p.num("focusScale") ?: 1.04f
        if (s > 1f && !ctx.env.reducedMotion) m = m.scale(s)
    }
    if (!ctx.env.lowPerformance) p.num("shadow")?.takeIf { it > 0 }?.let { e ->
        val sc = p.color("shadowColor") ?: Color.Black
        m = m.shadow(e.dp, shape, clip = false, ambientColor = sc, spotColor = sc)
    }
    if (!ctx.env.lowPerformance) p.num("blur")?.takeIf { it > 0 }?.let { m = m.blur(it.dp) }
    val bg = when {
        interactive && focused && p.has("focusBackground") -> p.brush("focusBackground")
        selected && p.has("selectedBackground") -> p.brush("selectedBackground")
        else -> p.brush("background")
    }
    if (bg != null || p.bool("clip") == true || p.has("radius") || p.has("shape")) m = m.clip(shape)
    bg?.let { m = m.background(it, shape) }
    val border = when {
        interactive && focused -> (p["focusBorder"] as? Map<*, *>) ?: mapOf("width" to 2, "color" to (ThemeBinding.walk(ctx.pkg.tokens, "focus.color") ?: "#FFFFFFFF"))
        else -> p["border"] as? Map<*, *>
    }
    border?.let { b ->
        val w = (ThemeBinding.token(b["width"], ctx.pkg.tokens) as? Number)?.toFloat() ?: 0f
        val c = parseColor(ThemeBinding.token(b["color"], ctx.pkg.tokens))
        if (w > 0 && c != null) m = m.border(w.dp, c, shape)
    }
    p.num("alpha")?.let { m = m.graphicsLayer { alpha = it } }
    if (interactive && pressed) m = m.graphicsLayer { alpha = p.num("pressedAlpha") ?: 0.75f }
    val label = node.a11yLabel?.let { ThemeBinding.resolveString(it, scope) } ?: p.str("label") ?: p.str("title")
    if (label != null) m = m.semantics { contentDescription = label }
    // The requester must sit before the clickable's focus target in the chain, otherwise
    // requestFocus() finds no target (this is what left TV remotes with nothing focused).
    val explicitFocus = p.bool("requestFocus") == true
    if (interactive || explicitFocus) {
        val fr = remember { FocusRequester() }
        val registry = LocalFocusRegistry.current
        m = m.focusRequester(fr)
        if (interactive) m = m.onFocusChanged { if (it.isFocused) registry?.focused(node.id) }
        if (registry != null) {
            val key = remember { Any() }
            DisposableEffect(registry, explicitFocus) { registry.add(key, node.id, fr, explicitFocus && enabled); onDispose { registry.remove(key) } }
        }
        if (explicitFocus) LaunchedEffect(Unit) { kotlinx.coroutines.delay(32); runCatching { fr.requestFocus() } }
    }
    if (interactive) {
        m = m.combinedClickable(
            interactionSource = interaction, indication = null, enabled = enabled,
            role = Role.Button, onClickLabel = label,
            onLongClick = longClick?.takeIf { ctx.available(it.action) }?.let { { ctx.dispatch(it, scope) } },
            onClick = { click?.let { ctx.dispatch(it, scope) } },
        )
    }
    val pad = edges(p["padding"])
    val inner = if (pad != null) Modifier.padding(pad) else Modifier

    val enter = p.str("enter")
    val body: @Composable () -> Unit = {
        if (enter != null && enter != "none" && !ctx.env.reducedMotion) {
            val shown = remember { MutableTransitionStateCompat() }
            AnimatedVisibility(visibleState = shown.state, enter = enterOf(enter), exit = ExitTransition.None) {
                NodeBody(node, scope, ctx, p, m, inner, focused, selected)
            }
        } else NodeBody(node, scope, ctx, p, m, inner, focused, selected)
    }
    // Per-node layout direction: e.g. a player bar that keeps its timeline on the left in an RTL app.
    when (p.str("layoutDirection")) {
        "ltr" -> CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) { body() }
        "rtl" -> CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) { body() }
        else -> body()
    }
}

private class MutableTransitionStateCompat {
    val state = androidx.compose.animation.core.MutableTransitionState(false).apply { targetState = true }
}

private fun enterOf(s: String): EnterTransition = when (s) {
    "fade" -> fadeIn()
    "slideUp" -> slideInVertically { it / 3 } + fadeIn()
    "slideDown" -> slideInVertically { -it / 3 } + fadeIn()
    "slideStart" -> slideInHorizontally { -it / 3 } + fadeIn()
    "slideEnd" -> slideInHorizontally { it / 3 } + fadeIn()
    "scale" -> scaleIn(initialScale = 0.92f) + fadeIn()
    else -> EnterTransition.None
}

private fun sizeModifier(p: P): Modifier {
    var m: Modifier = Modifier
    fun dim(k: String, isW: Boolean) {
        when (val v = p[k]) {
            "fill" -> m = if (isW) m.fillMaxWidth() else m.fillMaxHeight()
            "wrap" -> m = if (isW) m.wrapContentWidth() else m.wrapContentHeight()
            is Number -> m = if (isW) m.width(v.toFloat().dp) else m.height(v.toFloat().dp)
            is String -> v.removeSuffix("%").toFloatOrNull()?.let { f -> m = if (isW) m.fillMaxWidth(f / 100f) else m.fillMaxHeight(f / 100f) }
        }
    }
    dim("width", true); dim("height", false)
    val minW = p.num("minWidth"); val maxW = p.num("maxWidth"); val minH = p.num("minHeight"); val maxH = p.num("maxHeight")
    if (minW != null || maxW != null) m = m.widthIn(min = (minW ?: 0f).dp, max = maxW?.dp ?: androidx.compose.ui.unit.Dp.Unspecified)
    if (minH != null || maxH != null) m = m.heightIn(min = (minH ?: 0f).dp, max = maxH?.dp ?: androidx.compose.ui.unit.Dp.Unspecified)
    return m
}

@Composable
private fun Children(node: ThemeNode, scope: ThemeDataScope, ctx: ThemeRenderContext, slot: Slot, mod: @Composable (ThemeNode, P) -> Modifier) {
    for ((child, s, key) in expand(node.children, scope)) key(key) {
        val cp = P(ThemeSelection.props(child, ctx.env, s, ctx::available), s, ctx.pkg.tokens)
        RenderNode(child, s, ctx, slot, mod(child, cp))
    }
}

private val LocalScrollAxis = compositionLocalOf { 0 } // bit 1 = vertical scroll ancestor, bit 2 = horizontal

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NodeBody(node: ThemeNode, scope: ThemeDataScope, ctx: ThemeRenderContext, p: P, m: Modifier, inner: Modifier, focused: Boolean, selected: Boolean) {
    val axis = LocalScrollAxis.current
    when (node.type) {
        "box", "stack", "card" -> Box(m.then(inner), contentAlignment = align2d(p.str("contentAlign"))) {
            Children(node, scope, ctx, Slot.BOX) { c, cp -> if (cp.has("align")) Modifier.align(align2d(cp.str("align"))) else Modifier }
        }
        "row" -> {
            val scroll = p.bool("scroll") == true && axis and 2 == 0
            Row(
                (if (scroll) m.horizontalScroll(rememberScrollState()) else m).then(inner),
                horizontalArrangement = arrangementH(p.str("arrange"), (p.num("spacing") ?: 0f)),
                verticalAlignment = alignV(p.str("crossAlign") ?: "center"),
            ) {
                CompositionLocalProvider(LocalScrollAxis provides (if (scroll) axis or 2 else axis)) {
                    Children(node, scope, ctx, Slot.ROW) { _, cp ->
                        var cm: Modifier = Modifier
                        cp.num("weight")?.let { cm = cm.weight(it) }
                        if (cp.has("align")) cm = cm.align(alignV(cp.str("align")))
                        cm
                    }
                }
            }
        }
        "column" -> {
            val scroll = p.bool("scroll") == true && axis and 1 == 0
            Column(
                (if (scroll) m.verticalScroll(rememberScrollState()) else m).then(inner),
                verticalArrangement = arrangementV(p.str("arrange"), (p.num("spacing") ?: 0f)),
                horizontalAlignment = alignH(p.str("crossAlign") ?: "start"),
            ) {
                CompositionLocalProvider(LocalScrollAxis provides (if (scroll) axis or 1 else axis)) {
                    Children(node, scope, ctx, Slot.COLUMN) { _, cp ->
                        var cm: Modifier = Modifier
                        cp.num("weight")?.let { cm = cm.weight(it) }
                        if (cp.has("align")) cm = cm.align(alignH(cp.str("align")))
                        cm
                    }
                }
            }
        }
        "grid" -> {
            val spacing = (p.num("spacing") ?: 8f).dp
            BoxWithConstraints(m.then(inner)) {
                val cols = p.num("columns")?.toInt() ?: p.num("minCellWidth")?.let { (maxWidth.value / (it + spacing.value)).toInt().coerceAtLeast(1) } ?: 3
                val items = expand(node.children, scope)
                Column(verticalArrangement = Arrangement.spacedBy(spacing)) {
                    items.chunked(cols).forEach { rowItems ->
                        Row(horizontalArrangement = Arrangement.spacedBy(spacing)) {
                            rowItems.forEach { (c, s, k) -> key(k) { Box(Modifier.weight(1f)) { RenderNode(c, s, ctx, Slot.BOX, Modifier) } } }
                            repeat(cols - rowItems.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
        "list", "carousel" -> {
            val horizontal = node.type == "carousel" || p.str("orientation") == "horizontal"
            val spacing = (p.num("spacing") ?: 8f).dp
            val cp = edges(p["contentPadding"]) ?: PaddingValues(0.dp)
            val items = expand(node.children, scope)
            // A lazy list inside a scroll container on the same axis would have unbounded size: fall back to eager.
            if (horizontal && axis and 2 == 0) {
                LazyRow(m.then(inner), contentPadding = cp, horizontalArrangement = Arrangement.spacedBy(spacing)) {
                    itemsIndexed(items, key = { _, it -> it.third }) { _, (c, s, _) -> CompositionLocalProvider(LocalScrollAxis provides (axis or 2)) { RenderNode(c, s, ctx, Slot.NONE) } }
                }
            } else if (!horizontal && axis and 1 == 0) {
                LazyColumn(m.then(inner), contentPadding = cp, verticalArrangement = Arrangement.spacedBy(spacing)) {
                    itemsIndexed(items, key = { _, it -> it.third }) { _, (c, s, _) -> CompositionLocalProvider(LocalScrollAxis provides (axis or 1)) { RenderNode(c, s, ctx, Slot.NONE) } }
                }
            } else if (horizontal) {
                Row(m.then(inner).padding(cp), horizontalArrangement = Arrangement.spacedBy(spacing)) { items.forEach { (c, s, k) -> key(k) { RenderNode(c, s, ctx, Slot.ROW) } } }
            } else {
                Column(m.then(inner).padding(cp), verticalArrangement = Arrangement.spacedBy(spacing)) { items.forEach { (c, s, k) -> key(k) { RenderNode(c, s, ctx, Slot.COLUMN) } } }
            }
        }
        "tabs" -> {
            val key = "tabs_${node.id}"
            val sel = ((ctx.ui[key] as? Number)?.toInt() ?: 0).coerceIn(0, (node.children.size - 1).coerceAtLeast(0))
            val ind = p.color("indicatorColor") ?: Color.White
            Column(m.then(inner)) {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    node.children.forEachIndexed { i, c ->
                        val src = remember { MutableInteractionSource() }
                        val f by src.collectIsFocusedAsState()
                        val title = c.a11yLabel?.let { ThemeBinding.resolveString(it, scope) } ?: "${i + 1}"
                        Column(
                            Modifier.combinedClickable(interactionSource = src, indication = null, role = Role.Tab, onClick = { ctx.ui[key] = i })
                                .then(if (f) Modifier.border(2.dp, ind, RoundedCornerShape(6.dp)) else Modifier).padding(8.dp, 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(title, color = if (i == sel) (p.color("selectedLabelColor") ?: Color.White) else (p.color("labelColor") ?: Color.Gray), fontSize = (p.num("labelSize") ?: 15f).sp)
                            Box(Modifier.padding(top = 4.dp).height(2.dp).width(24.dp).background(if (i == sel) ind else Color.Transparent))
                        }
                    }
                }
                node.children.getOrNull(sel)?.let { RenderNode(it, scope, ctx, Slot.COLUMN, Modifier.fillMaxWidth()) }
            }
        }
        "split" -> {
            val r = p.num("ratio") ?: 0.5f
            val sp = (p.num("spacing") ?: 0f).dp
            val kids = expand(node.children, scope).take(2)
            if (p.str("orientation") == "vertical") Column(m.then(inner), verticalArrangement = Arrangement.spacedBy(sp)) {
                kids.getOrNull(0)?.let { (c, s, _) -> RenderNode(c, s, ctx, Slot.BOX, Modifier.weight(r).fillMaxWidth()) }
                kids.getOrNull(1)?.let { (c, s, _) -> RenderNode(c, s, ctx, Slot.BOX, Modifier.weight(1f - r).fillMaxWidth()) }
            } else Row(m.then(inner), horizontalArrangement = Arrangement.spacedBy(sp)) {
                kids.getOrNull(0)?.let { (c, s, _) -> RenderNode(c, s, ctx, Slot.BOX, Modifier.weight(r).fillMaxHeight()) }
                kids.getOrNull(1)?.let { (c, s, _) -> RenderNode(c, s, ctx, Slot.BOX, Modifier.weight(1f - r).fillMaxHeight()) }
            }
        }
        "switch" -> {
            val chosen = node.children.firstOrNull { it.condition == null || ThemeConditions.eval(it.condition, ctx.env, scope, ctx::available) }
            Box(m.then(inner)) { chosen?.let { RenderNode(it, scope, ctx, Slot.BOX) } }
        }
        "spacer" -> Spacer(m)
        "text", "badge" -> ThemeText(p, ctx, m.then(inner), if (node.type == "badge") 11f else 14f, p.str("text").orEmpty())
        "image" -> ThemeImage(p, ctx, m.then(inner))
        "icon" -> ThemeIconView(p.str("icon"), ctx, p.color("color") ?: p.color("iconColor") ?: Color.White, (p.num("size") ?: p.num("iconSize") ?: 24f), m.then(inner))
        "divider" -> {
            val t = (p.num("thickness") ?: 1f).dp; val c = p.color("color") ?: Color(0x33FFFFFF)
            Box(if (p.bool("vertical") == true) m.width(t).fillMaxHeight().background(c) else m.height(t).fillMaxWidth().background(c))
        }
        "progress" -> ThemeProgress(p, m.then(inner))
        "button", "chip" -> {
            val color = (if (selected) p.color("selectedColor") else null) ?: p.color("color") ?: Color.White
            val content: @Composable () -> Unit = {
                p.str("icon")?.let { ThemeIconView(it, ctx, p.color("iconColor") ?: color, p.num("iconSize") ?: 20f, Modifier) }
                p.str("label")?.takeIf { it.isNotEmpty() }?.let { ThemeText(p, ctx, Modifier, 14f, it, color) }
                Children(node, scope, ctx, Slot.NONE) { _, _ -> Modifier }
            }
            val sp = (p.num("spacing") ?: 8f).dp
            if (p.str("iconPosition") == "top") Column(m.then(inner), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(sp)) { content() }
            else Row(m.then(inner), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(sp, Alignment.CenterHorizontally)) { content() }
        }
        "iconButton" -> {
            val size = (p.num("size") ?: 44f)
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(m.then(if (p.has("width") || p.has("height")) Modifier else Modifier.size(size.dp)).then(inner), contentAlignment = Alignment.Center) {
                    ThemeIconView(p.str("icon"), ctx, p.color("iconColor") ?: Color.White, p.num("iconSize") ?: (size * 0.5f), Modifier)
                }
                p.str("caption")?.takeIf { it.isNotEmpty() }?.let {
                    Text(it, color = p.color("captionColor") ?: Color(0xCCFFFFFF), fontSize = (p.num("captionSize") ?: 11f).sp, maxLines = 1, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
        "listItem" -> Row(m.then(inner), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val tc = (if (selected) p.color("selectedColor") else null) ?: p.color("titleColor") ?: Color.White
            p.str("icon")?.let { ThemeIconView(it, ctx, p.color("iconColor") ?: tc, p.num("iconSize") ?: 22f, Modifier) }
            Column(Modifier.weight(1f)) {
                Text(p.str("title").orEmpty(), color = tc, fontSize = (p.num("titleSize") ?: 15f).sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                p.str("subtitle")?.takeIf { it.isNotEmpty() }?.let { Text(it, color = p.color("subtitleColor") ?: Color(0x99FFFFFF), fontSize = 12.sp, maxLines = 2) }
            }
            p.str("trailing")?.takeIf { it.isNotEmpty() }?.let { Text(it, color = p.color("subtitleColor") ?: Color(0x99FFFFFF), fontSize = 12.sp) }
            if (selected) ThemeIconView("check", ctx, tc, 18f, Modifier)
        }
        "toggle" -> Row(m.then(inner), verticalAlignment = Alignment.CenterVertically) {
            p.str("label")?.let { Text(it, color = p.color("labelColor") ?: Color.White, modifier = Modifier.weight(1f)) }
            val checked = p.bool("checked") == true
            Switch(checked = checked, onCheckedChange = { v -> node.on["change"]?.let { ctx.dispatch(it, EventScope(scope, v)) } },
                colors = SwitchDefaults.colors(checkedThumbColor = p.color("color") ?: Color.White, checkedTrackColor = p.color("trackColor") ?: Color.Gray))
        }
        "slider" -> {
            val min = p.num("min") ?: 0f; val max = (p.num("max") ?: 1f).coerceAtLeast(min + 0.0001f)
            var local by remember { mutableStateOf<Float?>(null) }
            Slider(value = (local ?: p.num("value") ?: min).coerceIn(min, max), valueRange = min..max, modifier = m.then(inner),
                onValueChange = { local = it },
                onValueChangeFinished = { val v = local; local = null; if (v != null) node.on["change"]?.let { ctx.dispatch(it, EventScope(scope, v)) } },
                colors = SliderDefaults.colors(thumbColor = p.color("color") ?: Color.White, activeTrackColor = p.color("color") ?: Color.White, inactiveTrackColor = p.color("trackColor") ?: Color.Gray))
        }
        "searchField" -> {
            val k = "field_${node.id}"
            val text = (ctx.ui[k] as? String) ?: p.str("value").orEmpty()
            val color = p.color("color") ?: Color.White
            Row(m.then(inner), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ThemeIconView(p.str("icon") ?: "search", ctx, p.color("iconColor") ?: color, p.num("iconSize") ?: 20f, Modifier)
                Box(Modifier.weight(1f)) {
                    if (text.isEmpty()) Text(p.str("placeholder").orEmpty(), color = p.color("placeholderColor") ?: Color(0x88FFFFFF), fontSize = (p.num("size") ?: 15f).sp)
                    BasicTextField(value = text, singleLine = true, textStyle = TextStyle(color = color, fontSize = (p.num("size") ?: 15f).sp),
                        // Phone keyboards send «بحث» as an IME action, not an Enter key: submit on it too.
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { node.on["submit"]?.let { ctx.dispatch(it, EventScope(scope, text)) } }),
                        cursorBrush = SolidColor(color), modifier = Modifier.fillMaxWidth()
                            .onPreviewKeyEvent { e -> if (e.type == KeyEventType.KeyUp && e.key == Key.Enter) { node.on["submit"]?.let { ctx.dispatch(it, EventScope(scope, text)) }; true } else false },
                        onValueChange = { v -> val t = v.take(200); ctx.ui[k] = t; node.on["change"]?.let { ctx.dispatch(it, EventScope(scope, t)) } })
                }
            }
        }
        "overlay", "sheet" -> ThemeSurface(node, scope, ctx, p, m, inner)
        "videoSlot" -> Spacer(m.fillMaxSize())
        "timeline" -> ThemeTimeline(node, scope, ctx, p, m.then(inner), focused)
        else -> {}
    }
}

private fun arrangementH(s: String?, spacing: Float): Arrangement.Horizontal = when (s) {
    "center" -> Arrangement.spacedBy(spacing.dp, Alignment.CenterHorizontally)
    "end" -> Arrangement.spacedBy(spacing.dp, Alignment.End)
    "spaceBetween" -> Arrangement.SpaceBetween; "spaceAround" -> Arrangement.SpaceAround; "spaceEvenly" -> Arrangement.SpaceEvenly
    else -> Arrangement.spacedBy(spacing.dp, Alignment.Start)
}
private fun arrangementV(s: String?, spacing: Float): Arrangement.Vertical = when (s) {
    "center" -> Arrangement.spacedBy(spacing.dp, Alignment.CenterVertically)
    "end" -> Arrangement.spacedBy(spacing.dp, Alignment.Bottom)
    "spaceBetween" -> Arrangement.SpaceBetween; "spaceAround" -> Arrangement.SpaceAround; "spaceEvenly" -> Arrangement.SpaceEvenly
    else -> Arrangement.spacedBy(spacing.dp, Alignment.Top)
}

@Composable
private fun ThemeText(p: P, ctx: ThemeRenderContext, m: Modifier, defaultSize: Float, text: String, colorOverride: Color? = null) {
    val size = p.num("size") ?: defaultSize
    val dirText = when (p.str("direction")) { "ltr" -> "\u2066$text\u2069"; "rtl" -> "\u2067$text\u2069"; else -> text }
    Text(
        dirText, modifier = m,
        color = colorOverride ?: p.color("color") ?: Color.White,
        fontSize = size.sp,
        fontWeight = fontWeight(p.str("fontWeight")),
        fontStyle = if (p.bool("italic") == true) FontStyle.Italic else FontStyle.Normal,
        fontFamily = p.str("font")?.let { ctx.font(it) },
        maxLines = p.num("maxLines")?.toInt() ?: Int.MAX_VALUE,
        overflow = TextOverflow.Ellipsis,
        textAlign = when (p.str("textAlign")) { "center" -> TextAlign.Center; "end" -> TextAlign.End; "start" -> TextAlign.Start; else -> null },
        lineHeight = p.num("lineHeight")?.sp ?: androidx.compose.ui.unit.TextUnit.Unspecified,
        letterSpacing = p.num("letterSpacing")?.sp ?: androidx.compose.ui.unit.TextUnit.Unspecified,
        style = if (p.bool("shadowText") == true) TextStyle(shadow = androidx.compose.ui.graphics.Shadow(Color(0xAA000000), Offset(0f, 2f), 6f)) else TextStyle.Default,
    )
}

@Composable
private fun ThemeIconView(name: String?, ctx: ThemeRenderContext, tint: Color, size: Float, m: Modifier) {
    if (name.isNullOrEmpty()) return
    if (name.startsWith("asset://")) {
        ctx.bitmap(name)?.let { Image(it, null, m.size(size.dp)) }
        return
    }
    val v = ctx.services.icon(name) ?: ThemeIcons.of(name) ?: return
    Icon(v, contentDescription = null, tint = tint, modifier = m.size(size.dp))
}

@Composable
private fun ThemeImage(p: P, ctx: ThemeRenderContext, m: Modifier) {
    val fit = when (p.str("fit")) { "contain" -> ContentScale.Fit; "fill" -> ContentScale.FillBounds; "fitWidth" -> ContentScale.FillWidth; "fitHeight" -> ContentScale.FillHeight; "none" -> ContentScale.None; else -> ContentScale.Crop }
    val src = p.str("src").orEmpty()
    val placeholder = p.color("placeholder")
    val base = if (placeholder != null) m.background(placeholder) else m
    when {
        src.startsWith("asset://") -> ctx.bitmap(src)?.let { Image(it, p.str("description"), base, contentScale = fit, colorFilter = p.color("tint")?.let { c -> androidx.compose.ui.graphics.ColorFilter.tint(c) }) } ?: Box(base)
        // Remote artwork only ever comes from bound app data, never from a literal in the package.
        src.startsWith("https://") || src.startsWith("http://") -> ctx.services.RemoteImage(src, fit, base)
        // App-drawn artwork named by app data (e.g. the curated Pixar / IMDb / Oscars studio logos).
        src.startsWith("builtin:") -> ctx.services.BuiltinImage(src.removePrefix("builtin:"), base)
        else -> Box(base)
    }
}

@Composable
private fun ThemeProgress(p: P, m: Modifier) {
    if (p.bool("circular") == true || p.bool("indeterminate") == true) {
        CircularProgressIndicator(m, color = (p.brush("color") as? SolidColor)?.value ?: p.color("color") ?: Color.White, strokeWidth = (p.num("thickness") ?: 3f).dp)
        return
    }
    val v = (p.num("value") ?: 0f).coerceIn(0f, 1f); val b = (p.num("buffered") ?: 0f).coerceIn(0f, 1f)
    val track = p.color("trackColor") ?: Color(0x33FFFFFF); val buf = p.color("bufferColor") ?: Color(0x55FFFFFF)
    val fill = p.brush("color") ?: SolidColor(Color.White)
    val t = (p.num("thickness") ?: 4f)
    Box(m.fillMaxWidth().height(t.dp).drawBehind {
        val r = CornerRadius(size.height / 2)
        drawRoundRect(track, cornerRadius = r)
        if (b > 0) drawRoundRect(buf, size = Size(size.width * b, size.height), cornerRadius = r)
        if (v > 0) drawRoundRect(fill, size = Size(size.width * v, size.height), cornerRadius = r)
    })
}

@Composable
private fun ThemeSurface(node: ThemeNode, scope: ThemeDataScope, ctx: ThemeRenderContext, p: P, m: Modifier, inner: Modifier) {
    val open = p.bool("open") == true
    val dismiss: () -> Unit = {
        val d = node.on["dismiss"]
        if (d != null) ctx.dispatch(d, scope)
        else (node.props["open"] as? String)?.let { ThemeBinding.paths(it).firstOrNull() }?.takeIf { it.startsWith("ui.") }?.let { ctx.ui[it.substring(3)] = false }
    }
    val edge = p.str("edge") ?: "bottom"
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val enter: EnterTransition; val exit: ExitTransition
    if (ctx.env.reducedMotion || node.type == "overlay") { enter = fadeIn(); exit = fadeOut() } else when (edge) {
        "top" -> { enter = slideInVertically { -it }; exit = slideOutVertically { -it } }
        "start" -> { enter = slideInHorizontally { if (rtl) it else -it }; exit = slideOutHorizontally { if (rtl) it else -it } }
        "end" -> { enter = slideInHorizontally { if (rtl) -it else it }; exit = slideOutHorizontally { if (rtl) -it else it } }
        else -> { enter = slideInVertically { it }; exit = slideOutVertically { it } }
    }
    val scrim = p.color("scrim") ?: Color(0x99000000)
    DisposableEffect(open) {
        if (open) ctx.openSurfaces++
        onDispose { if (open) ctx.openSurfaces-- }
    }
    if (open) {
        // Scrim swallows touches so nothing behind the surface (e.g. play/pause) fires by accident.
        Box(Modifier.fillMaxSize().background(scrim).pointerInput(Unit) { detectTapGestures { dismiss() } })
    }
    AnimatedVisibility(visible = open, enter = enter, exit = exit, modifier = Modifier.fillMaxSize()) {
        val fr = remember { FocusRequester() }
        val sheetFocus = remember { FocusRegistry() }
        val align = if (node.type == "overlay") align2d(p.str("contentAlign")) else when (edge) {
            "top" -> Alignment.TopCenter; "start" -> Alignment.CenterStart; "end" -> Alignment.CenterEnd; else -> Alignment.BottomCenter
        }
        Box(Modifier.fillMaxSize().onPreviewKeyEvent { e ->
            if (e.type == KeyEventType.KeyUp && (e.key == Key.Back || e.key == Key.Escape)) { dismiss(); true } else false
        }, contentAlignment = align) {
            Box(m.pointerInput(Unit) { detectTapGestures { } }.focusRequester(fr).focusable().then(inner)) {
                // Content taller than the sheet scrolls, so the last options (e.g. «تكبير») stay reachable
                // on a short landscape phone. A sheet that lays its parts out with weights keeps its own layout.
                val weighted = node.children.any { it.props.containsKey("weight") }
                val scrollable = p.bool("scroll") ?: !weighted
                val axis = LocalScrollAxis.current
                Column(if (scrollable && axis and 1 == 0) Modifier.verticalScroll(rememberScrollState()) else Modifier) {
                    CompositionLocalProvider(LocalScrollAxis provides (if (scrollable) axis or 1 else axis), LocalFocusRegistry provides sheetFocus) {
                        Children(node, scope, ctx, Slot.COLUMN) { _, cp -> var cm: Modifier = Modifier; if (!scrollable) cp.num("weight")?.let { cm = cm.weight(it) }; cm }
                    }
                }
            }
        }
        // Focus the first option (or the selected / marked one) so the remote can move at once;
        // the sheet itself only keeps focus when it has no control at all.
        LaunchedEffect(Unit) {
            runCatching { fr.requestFocus() }
            kotlinx.coroutines.delay(60)
            sheetFocus.focusBest()
        }
    }
}

@Composable
private fun ThemeTimeline(node: ThemeNode, scope: ThemeDataScope, ctx: ThemeRenderContext, p: P, m: Modifier, focused: Boolean) {
    val duration = (p.num("duration") ?: 0f).coerceAtLeast(0f)
    val position = (p.num("position") ?: 0f).coerceIn(0f, if (duration > 0) duration else Float.MAX_VALUE)
    val buffered = (p.num("buffered") ?: 0f)
    var drag by remember { mutableStateOf<Float?>(null) }
    var widthPx by remember { mutableStateOf(1f) }
    val seek = node.on["seek"]?.takeIf { ctx.available(it.action) }
    val frac = if (duration > 0) ((drag ?: position) / duration).coerceIn(0f, 1f) else 0f
    val bfrac = if (duration > 0) (buffered / duration).coerceIn(0f, 1f) else 0f
    val fill = p.brush("color") ?: SolidColor(Color.White)
    val thumb = p.color("thumbColor") ?: Color.White
    val track = p.color("trackColor") ?: Color(0x33FFFFFF); val buf = p.color("bufferColor") ?: Color(0x66FFFFFF)
    val thick = (p.num("thickness") ?: 4f); val thumbR = (p.num("thumbSize") ?: 14f) / 2f
    val glow = p.bool("glow") == true && !ctx.env.lowPerformance
    val src = remember { MutableInteractionSource() }
    val isFocused by src.collectIsFocusedAsState()
    // Follows the node's layout direction, so a theme can draw an LTR timeline inside an RTL app.
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    fun commit(ms: Float) { seek?.let { ctx.dispatch(it, EventScope(scope, ms.toLong())) } }
    Box(
        m.fillMaxWidth().height((thumbR * 2 + 12).dp)
            .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
            .then(if (seek != null && duration > 0) Modifier
                .pointerInput(duration) {
                    detectTapGestures { o -> val f = (if (rtl) 1 - o.x / widthPx else o.x / widthPx).coerceIn(0f, 1f); commit(f * duration) }
                }
                .pointerInput(duration) {
                    detectHorizontalDragGestures(
                        onDragEnd = { drag?.let { commit(it) }; drag = null },
                        onDragCancel = { drag = null },
                    ) { change, delta ->
                        val d = (if (rtl) -delta else delta) / widthPx * duration
                        drag = ((drag ?: position) + d).coerceIn(0f, duration); change.consume()
                    }
                }
                .onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    val step = 10_000f * (if (rtl) -1 else 1)
                    when (e.key) {
                        Key.DirectionRight -> { commit((position + step).coerceIn(0f, duration)); true }
                        Key.DirectionLeft -> { commit((position - step).coerceIn(0f, duration)); true }
                        else -> false
                    }
                }
                .focusable(interactionSource = src)
            else Modifier)
            .drawBehind {
                val h = thick.dp.toPx(); val y = size.height / 2 - h / 2; val r = CornerRadius(h / 2)
                val w = size.width
                fun x(f: Float) = if (rtl) w - f * w else f * w
                fun seg(f: Float, brush: Brush) {
                    val left = if (rtl) w - f * w else 0f
                    drawRoundRect(brush, topLeft = Offset(left, y), size = Size(f * w, h), cornerRadius = r)
                }
                drawRoundRect(track, topLeft = Offset(0f, y), size = Size(w, h), cornerRadius = r)
                if (bfrac > 0) seg(bfrac, SolidColor(buf))
                if (frac > 0) seg(frac, fill)
                val cx = x(frac); val tr = thumbR.dp.toPx() * (if (isFocused || drag != null) 1.25f else 1f)
                if (glow) drawCircle(thumb.copy(alpha = 0.28f), radius = tr * 2.1f, center = Offset(cx, size.height / 2))
                drawCircle(thumb, radius = tr, center = Offset(cx, size.height / 2))
            }
    )
}
