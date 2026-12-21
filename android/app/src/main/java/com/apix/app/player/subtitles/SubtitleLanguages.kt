package com.apix.app.player.subtitles

import java.util.Locale

/**
 * Real language names for subtitle tracks: «عربي» and «انكليزي» as before, every other
 * language by its own name in Arabic («الفرنسية»، «السويدية»…), never «ترجمة إضافية»
 * when the language is known from its code or from the provider's label.
 */
object SubtitleLanguages {
    private val AR = Locale("ar")

    /** ISO 639-2/B codes Locale does not know as three-letter codes. */
    private val BIBLIOGRAPHIC = mapOf(
        "fre" to "fr", "ger" to "de", "dut" to "nl", "chi" to "zh", "cze" to "cs", "gre" to "el",
        "per" to "fa", "rum" to "ro", "slo" to "sk", "alb" to "sq", "arm" to "hy", "baq" to "eu",
        "bur" to "my", "geo" to "ka", "ice" to "is", "mac" to "mk", "mao" to "mi", "may" to "ms",
        "tib" to "bo", "wel" to "cy", "scc" to "sr", "scr" to "hr", "jpn" to "ja", "kor" to "ko",
        "arb" to "ar", "nob" to "nb", "nno" to "nn", "pob" to "pt", "spn" to "es",
    )

    private val threeToTwo: Map<String, String> by lazy {
        val out = HashMap<String, String>()
        for (code in Locale.getISOLanguages()) {
            runCatching { Locale(code).isO3Language }.getOrNull()?.takeIf { it.isNotBlank() }?.let { out[it] = code }
        }
        out + BIBLIOGRAPHIC
    }

    /** English (and Arabic) language names → ISO code, for tracks labelled only "Swedish". */
    private val nameToCode: Map<String, String> by lazy {
        val out = HashMap<String, String>()
        for (code in Locale.getISOLanguages()) {
            val l = Locale(code)
            l.getDisplayLanguage(Locale.ENGLISH).lowercase(Locale.ROOT).takeIf { it.isNotBlank() && it != code }?.let { out[it] = code }
            l.getDisplayLanguage(AR).takeIf { it.isNotBlank() && it != code }?.let { out[it] = code }
        }
        out["brazilian"] = "pt"; out["portuguese (brazil)"] = "pt"; out["farsi"] = "fa"
        out["chinese simplified"] = "zh"; out["chinese traditional"] = "zh"
        out
    }

    /** Two-letter code of a track, from its language code or its label; null when unknown. */
    fun code(language: String?, label: String? = null): String? {
        val raw = language.orEmpty().trim().lowercase(Locale.ROOT).replace('_', '-')
        val base = raw.substringBefore('-')
        if (base.length == 2 && base in Locale.getISOLanguages()) return base
        if (base.length == 3) threeToTwo[base]?.let { return it }
        val text = label.orEmpty().trim().lowercase(Locale.ROOT)
        if (text.contains("عرب") || text.contains("arab")) return "ar"
        if (text.contains("english") || text.contains("انكليز") || text.contains("إنجليز") || text.contains("انجليز")) return "en"
        if (text.isNotBlank()) {
            nameToCode[text]?.let { return it }
            // "Swedish SDH", "French (Canada)", "[Forced] Spanish"…
            text.split(Regex("""[^\p{L}]+""")).filter { it.length >= 4 }.forEach { word -> nameToCode[word]?.let { return it } }
        }
        if (raw.isNotBlank() && raw !in setOf("und", "unknown", "other", "xx")) nameToCode[raw]?.let { return it }
        return null
    }

    /** Arabic name of a two-letter code («الفرنسية»), or null when Locale does not know it. */
    fun nameOf(code: String): String? = when (code) {
        "ar" -> "عربي"
        "en" -> "انكليزي"
        else -> Locale(code).getDisplayLanguage(AR).takeIf { it.isNotBlank() && !it.equals(code, true) }
    }

    /** Display name for a track; regional variants keep their region («البرتغالية (البرازيل)»). */
    fun displayName(language: String?, label: String? = null): String {
        val code = code(language, label)
        if (code != null) {
            val base = nameOf(code)
            if (base != null) {
                val region = language.orEmpty().replace('_', '-').substringAfter('-', "").uppercase(Locale.ROOT)
                if (code != "ar" && code != "en" && region.length == 2) {
                    val country = Locale("", region).getDisplayCountry(AR)
                    if (country.isNotBlank() && country != region) return "$base ($country)"
                }
                return base
            }
        }
        // Unknown code: keep the provider's own name rather than renaming it.
        return label?.trim()?.takeIf { it.isNotBlank() && !it.equals("und", true) } ?: "ترجمة إضافية"
    }
}
