package com.apix.app.ui.Home.Movies.engine

import java.security.MessageDigest
import java.util.Locale

/** VIP code is the server's account identity; never fall back to a shared guest bucket. */
object FavoriteIdentity {
    fun accountKey(code: String): String? {
        val normalized = code.trim().lowercase(Locale.ROOT)
        if (normalized.isEmpty()) return null
        return MessageDigest.getInstance("SHA-256").digest(normalized.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }
    fun canonicalId(tmdbId: Int, kind: String, originalId: String): String {
        if (originalId.startsWith("collection:")) return originalId
        require(tmdbId > 0) { "معرّف TIMPD غير متوفر" }
        require(kind in listOf("MOVIE", "SERIES", "ANIME"))
        return "tmdb:${kind.lowercase(Locale.ROOT)}:$tmdbId"
    }
}
