package com.apix.theme.core

enum class ArgType { STRING, NUMBER, BOOL, ANY }

data class ActionSpec(
    val id: String,
    val description: String,
    val args: Map<String, ArgType> = emptyMap(),
    val requiredArgs: Set<String> = emptySet(),
    /** Screens this action is meaningful on; empty = any. */
    val screens: Set<String> = emptySet(),
)

/**
 * Semantic action registry v1. IDs are stable across Android, iOS and Windows. A theme can only
 * reference these; each platform adapter decides at runtime whether an action is available
 * (e.g. player.openEpisodes only for a series with episode navigation). Unavailable actions are
 * hidden by the renderer, never shown as dead buttons.
 */
object ThemeActions {
    const val VERSION = 1
    private fun a(id: String, d: String, args: Map<String, ArgType> = emptyMap(), req: Set<String> = emptySet(), screens: Set<String> = emptySet()) =
        ActionSpec(id, d, args, req, screens)

    val all: Map<String, ActionSpec> = listOf(
        // Theme-local UI state (menus, tabs, sheets) — no app side effects.
        a("ui.set", "Set a theme-local ui.* value", mapOf("key" to ArgType.STRING, "value" to ArgType.ANY), setOf("key")),
        a("ui.toggle", "Toggle a theme-local ui.* boolean", mapOf("key" to ArgType.STRING), setOf("key")),
        // App hub
        a("app.openLive", "Open Live TV", screens = setOf("app.home")),
        a("app.openMovies", "Open Movies & Series", screens = setOf("app.home")),
        a("app.openSettings", "Open Settings", screens = setOf("app.home")),
        a("app.openNotifications", "Open the notifications panel", screens = setOf("app.home")),
        a("app.openProfile", "Open the account/profile panel", screens = setOf("app.home")),
        a("app.openThemes", "Open theme management", screens = setOf("app.home")),
        a("navigation.back", "Platform back navigation"),
        // Player — routed to the existing player controller; never creates a player.
        a("player.back", "Leave the player", screens = setOf("player.native")),
        a("player.playPause", "Toggle play/pause", screens = setOf("player.native")),
        a("player.seekBy", "Seek relative (ms)", mapOf("ms" to ArgType.NUMBER), setOf("ms"), setOf("player.native")),
        a("player.seekTo", "Seek absolute (ms)", mapOf("ms" to ArgType.NUMBER), setOf("ms"), setOf("player.native")),
        a("player.openSubtitles", "Open the subtitle menu", screens = setOf("player.native")),
        a("player.openTrackSelection", "Open video quality / audio track selection", screens = setOf("player.native")),
        a("player.openAudioSource", "Open external audio source picker", screens = setOf("player.native")),
        a("player.openPrimaryServers", "Open primary server list", screens = setOf("player.native")),
        a("player.openFallbackServers", "Open grouped fallback sources", screens = setOf("player.native")),
        a("player.openEpisodes", "Open season/episode picker", screens = setOf("player.native")),
        a("player.playNextEpisode", "Play the next episode", screens = setOf("player.native")),
        a("player.openChannels", "Open the package channel list", screens = setOf("player.native")),
        a("player.cycleResizeMode", "Cycle fit / fill / zoom", screens = setOf("player.native")),
        a("player.setResizeMode", "Set resize mode", mapOf("mode" to ArgType.STRING), setOf("mode"), setOf("player.native")),
        a("player.setSpeed", "Set playback speed", mapOf("speed" to ArgType.NUMBER), setOf("speed"), setOf("player.native")),
        a("player.toggleHdr", "Toggle the HDR colour layer", screens = setOf("player.native")),
        a("player.enterPictureInPicture", "Enter picture-in-picture", screens = setOf("player.native")),
        a("player.toggleLock", "Lock/unlock the controls", screens = setOf("player.native")),
        a("player.showErrorDetails", "Show the current playback error", screens = setOf("player.native")),
        a("player.retry", "Retry the current source", screens = setOf("player.native")),
    ).associateBy { it.id }

    fun validateArgs(spec: ActionSpec, args: Map<String, Any?>): String? {
        for (k in spec.requiredArgs) if (k !in args) return "missing argument '$k'"
        for ((k, v) in args) {
            val t = spec.args[k] ?: return "unknown argument '$k'"
            if (v is String && ThemeBinding.hasTemplate(v)) { ThemeBinding.check(v)?.let { return it }; continue }
            val ok = when (t) { ArgType.STRING -> v is String; ArgType.NUMBER -> v is Number; ArgType.BOOL -> v is Boolean; ArgType.ANY -> v == null || v is String || v is Number || v is Boolean }
            if (!ok) return "argument '$k' must be ${t.name.lowercase()}"
        }
        return null
    }
}

/** Approved data roots. Anything else in a binding is rejected at import time. */
object ThemeDataKeys {
    val ROOTS: Map<String, Set<String>> = mapOf(
        // root → screens where it is provided (empty = everywhere)
        "app" to emptySet(), "env" to emptySet(), "ui" to emptySet(), "theme" to emptySet(),
        // Value produced by the event that triggered an action (timeline seek target, field text).
        "event" to emptySet(),
        "home" to setOf("app.home"),
        "player" to setOf("player.native"),
    )
    fun rootOf(path: String) = path.substringBefore('.')
}

/** Screen IDs of contract v1 and whether a platform renders them through the theme runtime. */
object ThemeScreens {
    val ALL = setOf(
        "app.home", "player.native",
        // Declared in the contract; platforms that cannot theme them yet keep Classic for that screen.
        "live.main", "live.subchannels", "live.search", "movies.home", "movies.section", "media.detail",
        "media.search", "favorites", "history", "downloads", "settings", "player.hybrid",
    )
}
