package com.apix.app.ui.Home.Movies.data.anime

import java.util.Locale

/**
 * Language detection for anime embed subtitle tracks.
 *
 * The old per-resolver checks used `contains("ara")` / `contains("/ar")`, which tagged
 * "Paradise", "/archive/" or "parasite" as Arabic and missed tracks labelled just "ar",
 * "ara", "ar-SA" or "العربية". A blank label was also defaulted to "Arabic", so unlabelled
 * English tracks were shown as Arabic and the real Arabic track was never preferred.
 *
 * Detection now works on whole tokens of the declared language code, the label and the
 * file name, in that order of trust.
 */
object AnimeSubtitleLanguage {
    private val ARABIC_TOKENS = setOf("ar", "ara", "arabic", "arab", "arb", "عربي", "العربية", "عربية", "العربي")
    private val ENGLISH_TOKENS = setOf("en", "eng", "english", "انكليزي", "إنجليزي", "انجليزي")
    private val SPLIT = Regex("""[^\p{L}\p{N}]+""")

    /** Returns "ar", "en" or "other". */
    fun detect(lang: String?, label: String?, url: String? = null): String {
        fromTokens(lang)?.let { return it }
        fromTokens(label)?.let { return it }
        if (!label.isNullOrBlank()) {
            val l = label.lowercase(Locale.ROOT)
            if (l.contains("arabic") || l.contains("عرب")) return "ar"
            if (l.contains("english") || l.contains("انكليز") || l.contains("إنجليز")) return "en"
        }
        if (!url.isNullOrBlank()) {
            // Only the file name and query values; never the host or folders like /archive/.
            val path = url.substringBefore('#')
            val fileName = path.substringBefore('?').substringAfterLast('/')
            val query = path.substringAfter('?', "")
            fromTokens(fileName.substringBeforeLast('.'))?.let { return it }
            fromTokens(query.replace('=', ' ').replace('&', ' '))?.let { return it }
        }
        return "other"
    }

    private fun fromTokens(value: String?): String? {
        if (value.isNullOrBlank()) return null
        val tokens = value.lowercase(Locale.ROOT).split(SPLIT).filter { it.isNotBlank() }
        // "ar-SA", "ara_1" → first token "ar"/"ara"
        if (tokens.any { it in ARABIC_TOKENS }) return "ar"
        if (tokens.any { it in ENGLISH_TOKENS }) return "en"
        return null
    }

    /** Display label used for anime subtitle tracks, keeping the provider's variant name. */
    fun label(lang: String, original: String?): String {
        val base = when (lang) {
            "ar" -> "عربي"
            "en" -> "English"
            else -> original?.takeIf { it.isNotBlank() } ?: "ترجمة"
        }
        return base
    }
}
