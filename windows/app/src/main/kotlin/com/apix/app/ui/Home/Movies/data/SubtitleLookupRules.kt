package com.apix.app.ui.Home.Movies.data

import java.util.Locale

/** Content identity for caption lookup; Workers retain their IMDb-only contract. */
object SubtitleLookupRules {
    fun contentId(imdb: String, tmdb: Int = 0): String? {
        val id = imdb.trim().lowercase(Locale.ROOT)
        return when {
            id.matches(Regex("^tt\\d{5,12}$")) -> id
            id.matches(Regex("^\\d{1,10}$")) -> id
            tmdb > 0 -> tmdb.toString()
            else -> null
        }
    }
    fun isImdb(id: String): Boolean = id.matches(Regex("^tt\\d{5,12}$"))
}
