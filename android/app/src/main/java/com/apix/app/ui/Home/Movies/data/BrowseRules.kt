package com.apix.app.ui.Home.Movies.data

enum class ApixSort(val label: String) {
    NEWEST("الأحدث"), OLDEST("الأقدم"), POPULAR("الأكثر شهرة");
    fun value(isMovie: Boolean): String = when (this) {
        NEWEST -> if (isMovie) "primary_release_date.desc" else "first_air_date.desc"
        OLDEST -> if (isMovie) "primary_release_date.asc" else "first_air_date.asc"
        POPULAR -> "popularity.desc"
    }
}

object BrowseRules {
    fun orderedPath(path: String, sort: ApixSort, page: Int): String {
        val base = path.substringBefore('?')
        val params = path.substringAfter('?', "").split('&')
            .filter { it.isNotBlank() && !it.startsWith("sort_by=") && !it.startsWith("page=") }
        return base + "?" + (params + "sort_by=${sort.value(base.endsWith("/movie"))}" + "page=${page.coerceAtLeast(1)}").joinToString("&")
    }
    fun studioKey(id: String, kind: ApixKind) = "studio:$id:${kind.name}"
    fun genreKey(slug: String, kind: ApixKind) = "genre:$slug:${kind.name}"
    fun <T> append(current: List<T>, incoming: List<T>, key: (T) -> String): List<T> = (current + incoming).distinctBy(key)
}

data class BrowsePage(
    val items: List<ApixItem> = emptyList(),
    val page: Int = 0,
    val sort: ApixSort = ApixSort.POPULAR,
    val loading: Boolean = false,
    val exhausted: Boolean = false,
    val error: String? = null,
)
