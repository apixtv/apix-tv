package com.apix.theme.core

/** Property value kinds the validator understands. */
enum class PropKind { COLOR, DIM, NUMBER, STRING, BOOL, ENUM, GRADIENT, EDGES, BORDER, ICON, SRC, ANY }

data class PropSpec(val kind: PropKind, val enumValues: Set<String> = emptySet(), val min: Double = -1e6, val max: Double = 1e6, val bindable: Boolean = true)

data class ComponentSpec(
    val type: String,
    val category: String,
    val props: Map<String, PropSpec>,
    val events: Set<String> = emptySet(),
    val acceptsChildren: Boolean = false,
    /** Requires one of these capabilities to render; otherwise its fallback (skip) applies. */
    val capability: String? = null,
)

/**
 * Versioned component catalogue (v1). Every platform renderer implements exactly this set;
 * anything else is rejected by the validator and never interpreted.
 */
object ThemeCatalogue {
    const val VERSION = 1
    private fun p(k: PropKind, vararg e: String, min: Double = -1e6, max: Double = 1e6) = PropSpec(k, e.toSet(), min, max)

    private val ALIGN = arrayOf("start", "center", "end", "top", "bottom", "topStart", "topCenter", "topEnd",
        "centerStart", "centerEnd", "bottomStart", "bottomCenter", "bottomEnd")

    /** Shared by every component. */
    val COMMON: Map<String, PropSpec> = mapOf(
        "width" to p(PropKind.DIM), "height" to p(PropKind.DIM),
        "minWidth" to p(PropKind.NUMBER, min = 0.0, max = 4000.0), "maxWidth" to p(PropKind.NUMBER, min = 0.0, max = 4000.0),
        "minHeight" to p(PropKind.NUMBER, min = 0.0, max = 4000.0), "maxHeight" to p(PropKind.NUMBER, min = 0.0, max = 4000.0),
        "weight" to p(PropKind.NUMBER, min = 0.01, max = 100.0),
        "aspectRatio" to p(PropKind.NUMBER, min = 0.05, max = 20.0),
        "padding" to p(PropKind.EDGES), "offsetX" to p(PropKind.NUMBER, min = -2000.0, max = 2000.0), "offsetY" to p(PropKind.NUMBER, min = -2000.0, max = 2000.0),
        "background" to p(PropKind.GRADIENT), "border" to p(PropKind.BORDER),
        "radius" to p(PropKind.NUMBER, min = 0.0, max = 1000.0), "shape" to p(PropKind.ENUM, "rect", "rounded", "circle", "pill", "cut"),
        "shadow" to p(PropKind.NUMBER, min = 0.0, max = 48.0), "shadowColor" to p(PropKind.COLOR),
        "alpha" to p(PropKind.NUMBER, min = 0.0, max = 1.0), "blur" to p(PropKind.NUMBER, min = 0.0, max = 40.0),
        "align" to p(PropKind.ENUM, *ALIGN), "zIndex" to p(PropKind.NUMBER, min = -100.0, max = 100.0),
        "clip" to p(PropKind.BOOL),
        "focusBorder" to p(PropKind.BORDER), "focusBackground" to p(PropKind.GRADIENT), "focusScale" to p(PropKind.NUMBER, min = 1.0, max = 1.3),
        "pressedAlpha" to p(PropKind.NUMBER, min = 0.0, max = 1.0),
        "enter" to p(PropKind.ENUM, "none", "fade", "slideUp", "slideDown", "slideStart", "slideEnd", "scale"),
        "requestFocus" to p(PropKind.BOOL),
        // Lays this node's children out left-to-right or right-to-left regardless of the app
        // language (e.g. a player bar whose timeline is always on the left). Runtime 1.1.
        "layoutDirection" to p(PropKind.ENUM, "auto", "ltr", "rtl"),
    )

    private val CONTAINER = mapOf(
        "spacing" to p(PropKind.NUMBER, min = 0.0, max = 400.0),
        "arrange" to p(PropKind.ENUM, "start", "center", "end", "spaceBetween", "spaceAround", "spaceEvenly"),
        "crossAlign" to p(PropKind.ENUM, "start", "center", "end"),
        "scroll" to p(PropKind.BOOL),
    )
    private val TEXT = mapOf(
        "text" to p(PropKind.STRING), "size" to p(PropKind.NUMBER, min = 6.0, max = 160.0), "color" to p(PropKind.COLOR),
        // Font weight (layout weight is the common "weight").
        "fontWeight" to p(PropKind.ENUM, "thin", "light", "regular", "medium", "semibold", "bold", "black"),
        "maxLines" to p(PropKind.NUMBER, min = 1.0, max = 100.0), "textAlign" to p(PropKind.ENUM, "start", "center", "end"),
        "lineHeight" to p(PropKind.NUMBER, min = 6.0, max = 200.0), "letterSpacing" to p(PropKind.NUMBER, min = -5.0, max = 30.0),
        "font" to p(PropKind.STRING), "italic" to p(PropKind.BOOL), "direction" to p(PropKind.ENUM, "auto", "rtl", "ltr"),
        "shadowText" to p(PropKind.BOOL),
    )
    private val ICONISH = mapOf("icon" to p(PropKind.ICON), "iconSize" to p(PropKind.NUMBER, min = 6.0, max = 200.0), "iconColor" to p(PropKind.COLOR))

    val components: Map<String, ComponentSpec> = listOf(
        // Layout
        ComponentSpec("box", "layout", mapOf("contentAlign" to p(PropKind.ENUM, *ALIGN)), setOf("click", "longClick"), true),
        ComponentSpec("row", "layout", CONTAINER, setOf("click", "longClick"), true),
        ComponentSpec("column", "layout", CONTAINER, setOf("click", "longClick"), true),
        ComponentSpec("stack", "layout", mapOf("contentAlign" to p(PropKind.ENUM, *ALIGN)), emptySet(), true),
        ComponentSpec("grid", "layout", mapOf("columns" to p(PropKind.NUMBER, min = 1.0, max = 12.0), "minCellWidth" to p(PropKind.NUMBER, min = 40.0, max = 1000.0),
            "spacing" to p(PropKind.NUMBER, min = 0.0, max = 200.0)), emptySet(), true),
        ComponentSpec("list", "layout", mapOf("orientation" to p(PropKind.ENUM, "vertical", "horizontal"), "spacing" to p(PropKind.NUMBER, min = 0.0, max = 200.0),
            "contentPadding" to p(PropKind.EDGES), "snap" to p(PropKind.BOOL)), emptySet(), true),
        ComponentSpec("carousel", "layout", mapOf("spacing" to p(PropKind.NUMBER, min = 0.0, max = 200.0), "contentPadding" to p(PropKind.EDGES)), emptySet(), true),
        ComponentSpec("tabs", "layout", mapOf("indicatorColor" to p(PropKind.COLOR), "labelColor" to p(PropKind.COLOR), "selectedLabelColor" to p(PropKind.COLOR),
            "labelSize" to p(PropKind.NUMBER, min = 8.0, max = 60.0)), emptySet(), true),
        ComponentSpec("split", "layout", mapOf("ratio" to p(PropKind.NUMBER, min = 0.05, max = 0.95), "orientation" to p(PropKind.ENUM, "horizontal", "vertical"),
            "spacing" to p(PropKind.NUMBER, min = 0.0, max = 200.0)), emptySet(), true),
        ComponentSpec("switch", "layout", emptyMap(), emptySet(), true),
        ComponentSpec("spacer", "layout", emptyMap()),
        // Visual
        ComponentSpec("text", "visual", TEXT),
        ComponentSpec("image", "visual", mapOf("src" to p(PropKind.SRC), "fit" to p(PropKind.ENUM, "cover", "contain", "fill", "fitWidth", "fitHeight", "none"),
            "placeholder" to p(PropKind.COLOR), "tint" to p(PropKind.COLOR), "description" to p(PropKind.STRING))),
        ComponentSpec("icon", "visual", ICONISH + mapOf("size" to p(PropKind.NUMBER, min = 6.0, max = 200.0), "color" to p(PropKind.COLOR))),
        ComponentSpec("badge", "visual", TEXT),
        ComponentSpec("divider", "visual", mapOf("color" to p(PropKind.COLOR), "thickness" to p(PropKind.NUMBER, min = 0.0, max = 20.0), "vertical" to p(PropKind.BOOL))),
        ComponentSpec("progress", "visual", mapOf("value" to p(PropKind.NUMBER, min = 0.0, max = 1.0), "buffered" to p(PropKind.NUMBER, min = 0.0, max = 1.0),
            "color" to p(PropKind.GRADIENT), "trackColor" to p(PropKind.COLOR), "bufferColor" to p(PropKind.COLOR), "thickness" to p(PropKind.NUMBER, min = 1.0, max = 40.0),
            "indeterminate" to p(PropKind.BOOL), "circular" to p(PropKind.BOOL))),
        // Interactive
        ComponentSpec("button", "interactive", TEXT + ICONISH + mapOf("label" to p(PropKind.STRING), "spacing" to p(PropKind.NUMBER, min = 0.0, max = 60.0),
            "iconPosition" to p(PropKind.ENUM, "start", "end", "top"), "selected" to p(PropKind.BOOL), "selectedBackground" to p(PropKind.GRADIENT),
            "selectedBorder" to p(PropKind.BORDER), "selectedColor" to p(PropKind.COLOR), "enabled" to p(PropKind.BOOL)), setOf("click", "longClick"), true),
        ComponentSpec("iconButton", "interactive", ICONISH + mapOf("size" to p(PropKind.NUMBER, min = 16.0, max = 240.0), "label" to p(PropKind.STRING),
            "selected" to p(PropKind.BOOL), "selectedBackground" to p(PropKind.GRADIENT), "enabled" to p(PropKind.BOOL), "caption" to p(PropKind.STRING),
            "captionSize" to p(PropKind.NUMBER, min = 6.0, max = 40.0), "captionColor" to p(PropKind.COLOR)), setOf("click", "longClick")),
        ComponentSpec("chip", "interactive", TEXT + ICONISH + mapOf("label" to p(PropKind.STRING), "selected" to p(PropKind.BOOL),
            "selectedBackground" to p(PropKind.GRADIENT), "selectedColor" to p(PropKind.COLOR)), setOf("click")),
        ComponentSpec("card", "interactive", mapOf("contentAlign" to p(PropKind.ENUM, *ALIGN), "label" to p(PropKind.STRING)), setOf("click", "longClick"), true),
        ComponentSpec("listItem", "interactive", ICONISH + mapOf("title" to p(PropKind.STRING), "subtitle" to p(PropKind.STRING), "trailing" to p(PropKind.STRING),
            "titleColor" to p(PropKind.COLOR), "subtitleColor" to p(PropKind.COLOR), "titleSize" to p(PropKind.NUMBER, min = 8.0, max = 60.0),
            "selected" to p(PropKind.BOOL), "selectedBackground" to p(PropKind.GRADIENT), "selectedColor" to p(PropKind.COLOR)), setOf("click", "longClick")),
        ComponentSpec("toggle", "interactive", mapOf("checked" to p(PropKind.BOOL), "label" to p(PropKind.STRING), "color" to p(PropKind.COLOR),
            "trackColor" to p(PropKind.COLOR), "labelColor" to p(PropKind.COLOR)), setOf("change")),
        ComponentSpec("slider", "interactive", mapOf("value" to p(PropKind.NUMBER), "min" to p(PropKind.NUMBER), "max" to p(PropKind.NUMBER),
            "color" to p(PropKind.COLOR), "trackColor" to p(PropKind.COLOR)), setOf("change")),
        ComponentSpec("searchField", "interactive", TEXT + ICONISH + mapOf("placeholder" to p(PropKind.STRING), "value" to p(PropKind.STRING),
            "placeholderColor" to p(PropKind.COLOR)), setOf("change", "submit")),
        // Surfaces (opened through theme-local ui.* state)
        ComponentSpec("overlay", "surface", mapOf("open" to p(PropKind.BOOL), "scrim" to p(PropKind.COLOR), "contentAlign" to p(PropKind.ENUM, *ALIGN)), setOf("dismiss"), true),
        ComponentSpec("sheet", "surface", mapOf("open" to p(PropKind.BOOL), "scrim" to p(PropKind.COLOR), "edge" to p(PropKind.ENUM, "bottom", "top", "start", "end"),
            // Content taller than the sheet scrolls (default on); false keeps a fixed layout.
            "scroll" to p(PropKind.BOOL)), setOf("dismiss"), true),
        // Player slots: presentation only; the media engine stays owned by the host.
        ComponentSpec("videoSlot", "player", emptyMap()),
        ComponentSpec("timeline", "player", mapOf("position" to p(PropKind.NUMBER, min = 0.0, max = 1e13), "duration" to p(PropKind.NUMBER, min = 0.0, max = 1e13),
            "buffered" to p(PropKind.NUMBER, min = 0.0, max = 1e13), "color" to p(PropKind.GRADIENT), "trackColor" to p(PropKind.COLOR),
            "bufferColor" to p(PropKind.COLOR), "thumbColor" to p(PropKind.COLOR), "thumbSize" to p(PropKind.NUMBER, min = 0.0, max = 40.0),
            "thickness" to p(PropKind.NUMBER, min = 1.0, max = 20.0), "glow" to p(PropKind.BOOL)), setOf("seek")),
    ).associateBy { it.type }

    /** Built-in vector icon names every renderer maps to a native glyph. */
    val ICONS = setOf(
        "back", "close", "play", "pause", "replay10", "forward10", "skipNext", "skipPrevious", "subtitles", "audio", "quality", "hd",
        "aspectRatio", "more", "moreVert", "settings", "server", "cast", "tv", "live", "movie", "series", "episodes", "pip", "lock", "unlock",
        "speed", "info", "error", "retry", "hdr", "search", "home", "favorite", "favoriteBorder", "history", "download", "notifications",
        "person", "star", "check", "chevronStart", "chevronEnd", "chevronUp", "chevronDown", "list", "grid", "filter", "sort",
        "delete", "add", "refresh", "language", "volume", "fullscreen", "palette", "upload", "timer", "category",
        // Runtime 1.1: thin outlined glyphs and extra symbols for full-app themes.
        "backOutline", "closeOutline", "playOutline", "pauseOutline", "replay10Outline", "forward10Outline", "subtitlesOutline",
        "audioOutline", "qualityOutline", "hdOutline", "aspectRatioOutline", "moreOutline", "settingsOutline", "serverOutline",
        "tvOutline", "liveOutline", "movieOutline", "seriesOutline", "episodesOutline", "pipOutline", "lockOutline", "speedOutline",
        "infoOutline", "hdrOutline", "searchOutline", "homeOutline", "favoriteOutline", "historyOutline", "downloadOutline",
        "notificationsOutline", "personOutline", "starOutline", "gridOutline", "fullscreenOutline", "fullscreenExit", "volumeOutline",
        "volumeOff", "volumeDown", "brightness", "brightnessLow", "skipNextOutline", "playCircle", "share", "calendar", "sports",
        "anime", "theaters", "trending", "explore", "menu", "apps", "radio", "news", "kids", "music", "globe",
        // Runtime 1.2: thin iOS-style glyphs (hairline strokes, rounded caps).
        "iosBack", "iosChevron", "iosChevronDown", "iosChevronUp", "iosClose", "iosCheck", "iosPlay", "iosPause", "iosReplay10", "iosForward10", "iosSubtitles", "iosAudio", "iosSpeed", "iosFullscreen", "iosExitFullscreen", "iosEpisodes", "iosStack", "iosMore", "iosQuality", "iosServer", "iosAspect", "iosLock", "iosPip", "iosSettings", "iosHome", "iosMovie", "iosTv", "iosLive", "iosHeart", "iosSearch", "iosPerson", "iosBell", "iosDownload", "iosHistory", "iosRefresh", "iosInfo", "iosLogout", "iosGrid",
    )

    val EVENTS = setOf("click", "longClick", "change", "submit", "seek", "dismiss")
}
