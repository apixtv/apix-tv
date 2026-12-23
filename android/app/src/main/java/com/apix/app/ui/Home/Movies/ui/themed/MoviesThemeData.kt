package com.apix.app.ui.Home.Movies.ui.themed

import com.apix.app.ui.Home.Movies.data.*

/**
 * Turns the movies area's real state into the plain data tree a theme reads (movies.*).
 * Values are only strings, numbers, booleans, lists and maps — never app objects.
 */
object MoviesThemeData {
    fun kindId(item: ApixItem): String = when {
        item.id.startsWith("collection:") -> "collection"
        item.id.startsWith("creator:") -> "creator"
        item.kind == ApixKind.ANIME || item.isAnime() -> "anime"
        item.kind == ApixKind.SERIES -> "series"
        else -> "movie"
    }

    fun kindLabel(item: ApixItem): String = when (kindId(item)) {
        "collection" -> "سلسلة أفلام"; "creator" -> "منتج"; "anime" -> if (item.isAnimeMovie()) "فيلم أنمي" else "أنمي"
        "series" -> "مسلسل"; else -> "فيلم"
    }

    fun item(item: ApixItem, state: ApixUiState): Map<String, Any?> {
        val rating = item.rating.trim()
        val meta = listOf(item.year, item.genre.substringBefore(',').trim(), item.duration).filter { it.isNotBlank() }.joinToString(" · ")
        return mapOf(
            "id" to item.id,
            "title" to item.title,
            "subtitle" to item.subtitle,
            "overview" to item.overview,
            "poster" to item.posterUrl.ifBlank { item.backdropUrl },
            "backdrop" to item.backdropUrl.ifBlank { item.posterUrl },
            "year" to item.year,
            "rating" to rating,
            "ratingText" to if (rating.isNotBlank() && rating != "0" && rating != "0.0") "★ $rating" else "",
            "hasRating" to (rating.isNotBlank() && rating != "0" && rating != "0.0"),
            "duration" to item.duration,
            "genre" to item.genre,
            "meta" to meta,
            "kind" to kindId(item),
            "kindLabel" to kindLabel(item),
            "isFavorite" to (item.id in state.favorites),
            "isCollection" to item.id.startsWith("collection:"),
            "isUpcoming" to item.isUnreleased(),
            "releaseText" to if (item.isUnreleased() && item.releaseDate.length >= 10) ReleaseDates.display(item.releaseDate) else "",
            "seasonsCount" to item.seasons.size,
            "tags" to item.tags.take(4),
        )
    }

    fun items(list: List<ApixItem>, state: ApixUiState, limit: Int = 40): List<Map<String, Any?>> =
        list.distinctBy { it.id }.take(limit).map { item(it, state) }

    fun history(entries: List<WatchHistoryEntry>, state: ApixUiState, limit: Int = 20): List<Map<String, Any?>> = entries.take(limit).map { e ->
        item(e.item, state) + mapOf(
            "progress" to (e.progress ?: 0f).coerceIn(0f, 1f),
            "hasProgress" to ((e.progress ?: 0f) > 0.01f),
            "episodeText" to if (e.isEpisode) "S${e.season ?: 1} · E${e.episode}" else "",
        )
    }

    fun studios(list: List<ApixStudio>): List<Map<String, Any?>> = list.map {
        mapOf("id" to "studio:${it.id}", "title" to it.name, "logo" to it.logo, "accent" to it.accent)
    }

    fun genres(art: Map<String, String>): List<Map<String, Any?>> = ApixGenres.all.map {
        mapOf("id" to "genre:${it.slug}", "title" to it.title, "image" to art[it.slug].orEmpty())
    }

    fun rail(id: String, title: String, items: List<Map<String, Any?>>, more: String? = null) = mapOf(
        "id" to id, "title" to title, "items" to items, "moreId" to more.orEmpty(), "hasMore" to (more != null), "count" to items.size,
    )

    fun tabs(current: ApixTab): Map<String, Any?> = mapOf(
        "current" to current.name.lowercase(),
        "items" to listOf(
            mapOf("id" to "home", "label" to "الرئيسية", "icon" to "homeOutline"),
            mapOf("id" to "movies", "label" to "الأفلام", "icon" to "movieOutline"),
            mapOf("id" to "series", "label" to "المسلسلات", "icon" to "seriesOutline"),
            mapOf("id" to "anime", "label" to "الأنمي", "icon" to "anime"),
            mapOf("id" to "favorites", "label" to "المفضلة", "icon" to "favoriteOutline"),
            mapOf("id" to "settings", "label" to "الإعدادات", "icon" to "settingsOutline"),
        ).let { com.apix.app.theme.ApixSkin.arrange(it, { m -> m["id"] as String }, com.apix.app.theme.ApixSkin.tabOrder, com.apix.app.theme.ApixSkin.hiddenTabs) }
            .map { it + ("selected" to (it["id"] == current.name.lowercase())) },
    )

    fun sorts(current: ApixSort): List<Map<String, Any?>> = ApixSort.values().map {
        mapOf("id" to it.name, "label" to it.label, "selected" to (it == current))
    }

    fun filters(current: String, options: List<Pair<String, String>>): List<Map<String, Any?>> =
        options.map { (id, label) -> mapOf("id" to id, "label" to label, "selected" to (id == current)) }
}
