package com.apix.app.ui.Home.Movies.data

/** Home "استكشف حسب التصنيف" genres, mapped to TMDB movie / TV genre ids. */
data class ApixGenre(
    val slug: String,
    val title: String,
    val movieGenreId: Int,
    /** null when TMDB has no matching TV genre: the genre then lists movies only. */
    val tvGenreId: Int?,
    val colors: Pair<Long, Long>,
)

object ApixGenres {
    val all = listOf(
        ApixGenre("action", "أكشن", 28, 10759, 0xFFB71C1C to 0xFFFF6F00),
        ApixGenre("adventure", "مغامرة", 12, 10759, 0xFF1B5E20 to 0xFF9E9D24),
        ApixGenre("comedy", "كوميديا", 35, 35, 0xFFF9A825 to 0xFFFF7043),
        ApixGenre("drama", "دراما", 18, 18, 0xFF4A148C to 0xFFAD1457),
        ApixGenre("horror", "رعب", 27, null, 0xFF1A0000 to 0xFF7F0000),
        ApixGenre("thriller", "إثارة", 53, null, 0xFF263238 to 0xFF00838F),
        ApixGenre("scifi", "خيال علمي", 878, 10765, 0xFF0D47A1 to 0xFF00B8D4),
        ApixGenre("fantasy", "فانتازيا", 14, 10765, 0xFF311B92 to 0xFF7C4DFF),
        ApixGenre("crime", "جريمة", 80, 80, 0xFF212121 to 0xFF5D4037),
        ApixGenre("mystery", "غموض", 9648, 9648, 0xFF1A237E to 0xFF37474F),
        ApixGenre("romance", "رومانسي", 10749, null, 0xFF880E4F to 0xFFFF4081),
        ApixGenre("animation", "أنميشن", 16, 16, 0xFF00695C to 0xFF64DD17),
        ApixGenre("family", "عائلي", 10751, 10751, 0xFF01579B to 0xFF4FC3F7),
        ApixGenre("history", "تاريخي", 36, null, 0xFF3E2723 to 0xFFA1887F),
        ApixGenre("war", "حروب", 10752, 10768, 0xFF33691E to 0xFF5D4037),
    )

    fun bySlug(slug: String): ApixGenre? = all.firstOrNull { it.slug == slug }
}
