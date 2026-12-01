package com.apix.app.ui.Home.Movies.data

import java.util.Locale

/**
 * Prevents Japanese/Korean/Chinese animation from entering TIMPD film and series lists.
 * Genre 16 alone does not mean anime: Western animation remains available.
 */
object TimdpContentRules {
    private val animeLanguages = setOf("ja", "ko", "zh")
    private val animeCountries = setOf("JP", "KR", "CN")

    fun isAnime(
        originalLanguage: String,
        genreIds: Collection<Int>,
        originCountries: Collection<String> = emptyList(),
    ): Boolean {
        if (16 !in genreIds) return false
        val language = originalLanguage.trim().lowercase(Locale.ROOT)
        if (language in animeLanguages) return true
        return originCountries.any { it.trim().uppercase(Locale.ROOT) in animeCountries }
    }
}
