package com.apix.app.ui.Home.Movies.data

import androidx.compose.runtime.Immutable

enum class ApixKind { MOVIE, SERIES, ANIME }

enum class ApixTab { HOME, MOVIES, SERIES, ANIME, FAVORITES, SETTINGS }

enum class ApixSectionCategory(val key: String, val title: String) {
    MOVIES_FOREIGN("movies_foreign", "أفلام أجنبية"),
    MOVIES_ANIMATION("movies_animation", "أفلام أنميشن"),
    MOVIES_KOREAN("movies_ko", "أفلام كورية"),
    MOVIES_ARABIC("movies_ar", "أفلام عربية"),
    SERIES_ARABIC("series_ar", "مسلسلات عربية"),
    SERIES_FOREIGN("series_foreign", "مسلسلات أجنبية"),
    SERIES_KOREAN("series_ko", "مسلسلات كورية"),
    ANIME_POPULAR("anime_popular", "مسلسلات أنمي"),
    ANIME_TOP_RATED("anime_top_rated", "مسلسلات أنمي"),
    ANIME_MOVIES("anime_movies", "أفلام أنمي"),
    ANIME_FOREIGN("anime_foreign", "مسلسلات أنيميشن"),
    ANIME_JAPANESE("anime_ja", "أنمي ياباني"),
    ANIME_KOREAN("anime_ko", "أنمي كوري"),
    MOVIE_COLLECTIONS("movie_collections", "سلاسل الأفلام"),
    UPCOMING_MOVIES("upcoming_movies", "سينزل قريباً"),
    UPCOMING_SERIES("upcoming_series", "سينزل قريباً"),
    UPCOMING_ANIME("upcoming_anime", "سينزل قريباً");

    companion object {
        fun fromKey(value: String): ApixSectionCategory? = entries.firstOrNull { it.key == value }
    }
}

@Immutable
data class ApixCatalog(
    val updatedAt: String = "",
    val workerUrl: String = "",
    val featuredIds: List<String> = emptyList(),
    val studios: List<ApixStudio> = emptyList(),
    val sections: List<ApixSection> = emptyList(),
    
    val hasTmdb: Boolean = false,
    val tmdbToken: String = "",
    /** Last loaded TIMPD page per category/section id, used by the "المزيد" button. */
    val pages: Map<String, Int> = emptyMap(),
    /** Titles releasing later this year ("سينزل قريباً"). Kept outside category sections. */
    val upcoming: List<ApixItem> = emptyList(),
) {
    fun allItems(): List<ApixItem> = sections.flatMap { it.items } + upcoming
    fun itemById(id: String): ApixItem? = allItems().firstOrNull { it.id == id }
    fun featuredItems(): List<ApixItem> {
        val map = allItems().associateBy { it.id }
        val featured = featuredIds.mapNotNull { map[it] }.toMutableList()
        if (featured.isEmpty()) featured.addAll(allItems().take(6))
        return featured
    }
    fun sectionsOf(kind: ApixKind): List<ApixSection> = sections.filter { it.kind == kind }
    fun sectionById(id: String): ApixSection? = sections.firstOrNull { it.id == id }
    fun categorySections(kind: ApixKind): List<ApixSection> = sections.filter { it.kind == kind && (ApixSectionCategory.fromKey(it.id) != null || it.id.startsWith("anime_") || it.id.startsWith("new_")) }
    fun categorySections(): List<ApixSection> = sections.filter { ApixSectionCategory.fromKey(it.id) != null }
    fun itemsOf(kind: ApixKind): List<ApixItem> = sections.filter { it.kind == kind && !it.id.startsWith("upcoming_") }.flatMap { it.items }
    fun studioById(id: String): ApixStudio? = studios.firstOrNull { it.id == id }
}

@Immutable
data class ApixStudio(
    val id: String,
    val name: String,
    val logo: String = "",
    val accent: String = "#FFD700",
    val overview: String = "",
)

@Immutable
data class ApixSection(
    val id: String,
    val title: String,
    val kind: ApixKind,
    val items: List<ApixItem> = emptyList(),
)

@Immutable
data class ApixItem(
    val id: String,
    val tmdbId: Int = 0,
    val title: String,
    /** Same work's titles in other languages (Arabic/original) — used when searching extensions. */
    val altTitles: List<String> = emptyList(),
    val subtitle: String = "",
    val overview: String = "",
    val posterUrl: String = "",
    val backdropUrl: String = "",
    val year: String = "",
    val rating: String = "",
    val duration: String = "",
    val genre: String = "",
    val studioId: String = "",
    val kind: ApixKind = ApixKind.MOVIE,
    val tags: List<String> = emptyList(),
    val similarIds: List<String> = emptyList(),
    val playbackUrl: String = "",
    val seasons: List<ApixSeason> = emptyList(),
    val trailerQuery: String? = null,
    /** TMDB/worker original language, used to classify the modern category shelves. */
    val originalLanguage: String = "",
    val originalTitle: String = "",
    val imdbId: String = "",
    val aniListId: Int = 0,
    val contentProvider: String = "",
    /** Full TIMPD release date (yyyy-MM-dd); a future date locks playback. */
    val releaseDate: String = "",
) {
    fun isAniList(): Boolean = contentProvider.equals("ANILIST", ignoreCase = true) || (aniListId > 0 && tmdbId == 0)
    fun isAnimeMovie(): Boolean =
        kind == ApixKind.ANIME && (subtitle.trim().contains("فيلم") || tags.any { it.equals("movie", ignoreCase = true) } ||
            id.contains("anime_movie") || id.startsWith("movie_") || id.startsWith("anime_movies_") || id.contains(":movie:"))
    fun isAnime(): Boolean =
        kind == ApixKind.ANIME || isTimdpAnime() || isAniList() || aniListId > 0
    fun isTimdpAnime(): Boolean =
        !isAniList() && tags.any { it.equals("animation", ignoreCase = true) } &&
            originalLanguage.trim().lowercase(java.util.Locale.ROOT) in setOf("ja", "ko", "zh")
    fun isUnreleased(today: String = ReleaseDates.today()): Boolean = releaseDate == "UPCOMING" || (releaseDate.length >= 10 && releaseDate > today)
}

object ReleaseDates {
    fun today(): String = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).apply {
        timeZone = java.util.TimeZone.getTimeZone("Asia/Baghdad")
    }.format(java.util.Date())
    fun addDays(days: Int): String {
        val calendar = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("Asia/Baghdad"))
        calendar.add(java.util.Calendar.DAY_OF_YEAR, days)
        return java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).apply {
            timeZone = java.util.TimeZone.getTimeZone("Asia/Baghdad")
        }.format(calendar.time)
    }
    fun display(date: String): String = runCatching {
        val d = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).parse(date)!!
        java.text.SimpleDateFormat("d MMMM yyyy", java.util.Locale("ar")).format(d)
    }.getOrDefault(date)
}

@Immutable
data class ApixSeason(
    val number: Int,
    val title: String = "",
    val episodes: List<ApixEpisode> = emptyList(),
    val aniListId: Int? = null,
)

@Immutable
data class ApixEpisode(
    val id: String,
    val number: Int,
    val season: Int = 1,
    val title: String,
    val duration: String = "",
    val overview: String = "",
    val stillUrl: String = "",
    val playbackUrl: String = "",
    val airDate: String = "",
    val isLocked: Boolean = false,
    val aniListId: Int? = null,
)

data class ApixUiState(
    val loading: Boolean = true,
    val error: String? = null,
    val catalog: ApixCatalog = ApixCatalog(),
    val favorites: Set<String> = emptySet(),
    val favoriteItems: List<ApixItem> = emptyList(),
    val workerSyncedAt: Long = 0L,
    val workerStatus: String = "",
    val language: String = "ar",
    val downloadsEnabled: Boolean = true,
    val bypassIsp: Boolean = false,
    val bootProgress: Float = 0f,
    val bootLabel: String = "",
    val booting: Boolean = true,
    /** True while a "المزيد" request is in flight. */
    val loadingMore: Boolean = false,
    /** ids of items whose seasons/episodes have been fetched from TIMPD. */
    val enrichedIds: Set<String> = emptySet(),
    val detailLoading: Boolean = false,
    val detailError: String? = null,
    /** Dedicated search screen state. */
    val searchQuery: String = "",
    val searchResults: List<ApixItem> = emptyList(),
    val searchLoading: Boolean = false,
    val searchPage: Int = 1,
    val searchDone: Boolean = false,
    val dynamicItems: List<ApixItem> = emptyList(),
    val browsePages: Map<String, BrowsePage> = emptyMap(),
    val sectionSorts: Map<String, ApixSort> = emptyMap(),
    val followedSeries: Set<Int> = emptySet(),
    val followedReleases: Set<String> = emptySet(),
    /** Local-only "آخر ما تم مشاهدته" (newest first, max 30). */
    val watchHistory: List<WatchHistoryEntry> = emptyList(),
    /** «محتوى مشابه» per work id (loaded when its detail page opens). */
    val similarItems: Map<String, List<ApixItem>> = emptyMap(),
)

