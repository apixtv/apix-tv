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
    private val MOVIES = setOf("movies.home", "movies.section", "media.detail", "media.search", "favorites", "history", "settings", "movies.account")
    private val LIVE = setOf("live.main", "live.subchannels")
    private val DOWNLOADS = setOf("downloads", "download.setup")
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
        // Movies & series (runtime 1.1). Every id refers to a work the host itself supplied in movies.* data.
        a("nav.openTab", "Open a main tab: home, movies, series, anime, favorites, settings", mapOf("tab" to ArgType.STRING), setOf("tab"), MOVIES),
        a("media.open", "Open a work's details (or a collection's films)", mapOf("id" to ArgType.STRING), setOf("id"), MOVIES),
        a("media.play", "Play a work", mapOf("id" to ArgType.STRING), setOf("id"), MOVIES),
        a("media.playEpisode", "Play one episode", mapOf("id" to ArgType.STRING, "season" to ArgType.NUMBER, "episode" to ArgType.NUMBER), setOf("id", "season", "episode"), MOVIES),
        a("media.toggleFavorite", "Add/remove a work from favourites", mapOf("id" to ArgType.STRING), setOf("id"), MOVIES),
        a("media.openSection", "Open a section, studio, genre, creator or collection list", mapOf("id" to ArgType.STRING), setOf("id"), MOVIES),
        a("media.openSearch", "Open search", screens = MOVIES),
        a("media.openHistory", "Open the full watch history", screens = MOVIES),
        a("media.resumeHistory", "Resume a watch-history entry", mapOf("id" to ArgType.STRING), setOf("id"), MOVIES),
        a("media.removeHistory", "Remove a watch-history entry", mapOf("id" to ArgType.STRING), setOf("id"), MOVIES),
        a("media.loadMore", "Load the next page of the current list", screens = MOVIES),
        a("media.setTab", "Switch the movies / series tab of a grouped section", mapOf("index" to ArgType.NUMBER), setOf("index"), MOVIES),
        a("media.setSort", "Change the sort of the current section", mapOf("id" to ArgType.STRING), setOf("id"), MOVIES),
        a("media.setFilter", "Filter the current list (all, movie, series, anime, collection)", mapOf("value" to ArgType.STRING), setOf("value"), MOVIES),
        a("media.selectSeason", "Show a season's episodes", mapOf("number" to ArgType.NUMBER), setOf("number"), MOVIES),
        a("media.reverseEpisodes", "Reverse the episode order of the shown season", screens = MOVIES),
        a("media.refreshEpisodes", "Reload the episode list", screens = MOVIES),
        a("media.download", "Download the shown work", screens = MOVIES),
        a("media.toggleNotifications", "Follow / unfollow new episodes or the release", screens = MOVIES),
        a("media.retry", "Retry loading the shown work", screens = MOVIES),
        a("media.search", "Search works", mapOf("query" to ArgType.STRING), setOf("query"), MOVIES),
        a("media.searchMore", "Load more search results", screens = MOVIES),
        // Live TV
        a("live.selectCategory", "Show a live category", mapOf("id" to ArgType.STRING), setOf("id"), LIVE),
        a("live.openChannel", "Open a channel or package", mapOf("id" to ArgType.STRING), setOf("id"), LIVE),
        a("live.openSearch", "Open channel search", screens = LIVE),
        a("live.openSettings", "Open the live settings section", screens = LIVE),
        // Runtime 1.2: every remaining app screen.
        a("settings.open", "Open a settings entry: favorites, downloads, notifications, account, history, live, home", mapOf("id" to ArgType.STRING), setOf("id"), setOf("settings", "app.settings")),
        a("settings.reload", "Reload the movies catalogue", screens = setOf("settings")),
        a("media.clearHistory", "Clear the whole watch history", screens = setOf("history")),
        a("account.refresh", "Re-check the subscription / code status", screens = setOf("app.settings", "movies.account", "settings")),
        a("account.openDeviceInfo", "Show the device information panel", screens = setOf("app.settings", "movies.account")),
        a("account.openNotifications", "Show the smart notifications panel", screens = setOf("app.settings")),
        a("account.logout", "Change the code / sign out (asks for confirmation)", screens = setOf("app.settings", "movies.account")),
        a("loading.retry", "Retry what the loading screen is waiting for", screens = setOf("app.loading")),
        // Runtime 1.3: notifications, downloads library, download setup, resume prompt.
        a("notifications.open", "Open the work of a followed entry", mapOf("id" to ArgType.STRING), setOf("id"), setOf("notifications")),
        a("notifications.unfollow", "Turn the bell off for a followed entry", mapOf("id" to ArgType.STRING), setOf("id"), setOf("notifications")),
        a("downloads.setTab", "Show downloaded movies or episodes: movies, series", mapOf("id" to ArgType.STRING), setOf("id"), setOf("downloads")),
        a("downloads.play", "Play a completed download offline", mapOf("id" to ArgType.STRING), setOf("id"), DOWNLOADS),
        a("downloads.openOptions", "Show the native options of a download (play / retry / cancel / delete)", mapOf("id" to ArgType.STRING), setOf("id"), setOf("downloads")),
        a("downloads.retry", "Retry a failed download", mapOf("id" to ArgType.STRING), setOf("id"), setOf("downloads")),
        a("downloads.cancel", "Cancel a queued or running download", mapOf("id" to ArgType.STRING), setOf("id"), setOf("downloads")),
        a("downloads.delete", "Delete a finished or failed download with its subtitles", mapOf("id" to ArgType.STRING), setOf("id"), setOf("downloads")),
        a("downloads.start", "Start downloading one offered quality", mapOf("id" to ArgType.STRING), setOf("id"), setOf("download.setup")),
        a("downloads.openLibrary", "Open the downloads library", screens = setOf("download.setup")),
        a("media.historyOptions", "Show the native options of a history entry (resume / details / remove)", mapOf("id" to ArgType.STRING), setOf("id"), setOf("history")),
        a("resume.continue", "Continue from the saved position", screens = setOf("player.resume")),
        a("resume.restart", "Start from the beginning (forgets the saved position)", screens = setOf("player.resume")),
        // Runtime 1.4: the resume prompt's «المزيد» menu (details, server choice, leave).
        a("resume.openMore", "Open the native «More» menu of the resume prompt (details / server / back)", screens = setOf("player.resume")),
        a("resume.openDetails", "Leave the player and open the work's details page", screens = setOf("player.resume")),
        a("resume.openServers", "Open the native server list; the chosen server plays from the saved position", screens = setOf("player.resume")),
        a("resume.exit", "Leave the player without playing", screens = setOf("player.resume")),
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
        // Runtime 1.1: real catalogue data of the movies area and of live TV.
        "movies" to setOf("movies.home", "movies.section", "media.detail", "media.search", "favorites", "history", "settings", "movies.account"),
        "live" to setOf("live.main", "live.subchannels"),
        // Runtime 1.2.
        "account" to setOf("app.settings", "movies.account", "settings"),
        "loading" to setOf("app.loading"),
        // Runtime 1.3.
        "notifications" to setOf("notifications"),
        "downloads" to setOf("downloads", "download.setup"),
        "resume" to setOf("player.resume"),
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
        // Runtime 1.2: home settings (account / code), movies account page and the shared
        // loading screen (playback waiting for servers, live TV loading).
        "app.settings", "movies.account", "app.loading",
        // Runtime 1.3: followed-series notifications, the download setup page of one work and
        // the "continue watching?" prompt shown before playback.
        "notifications", "download.setup", "player.resume",
    )
}
