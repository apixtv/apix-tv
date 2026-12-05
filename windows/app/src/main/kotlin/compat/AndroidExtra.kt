@file:Suppress("unused", "UNUSED_PARAMETER")
package android.text

object Html {
    const val FROM_HTML_MODE_LEGACY = 0
    const val FROM_HTML_MODE_COMPACT = 63
    @JvmStatic fun fromHtml(source: String?, flags: Int): CharSequence =
        org.jsoup.Jsoup.parse(source.orEmpty().replace(Regex("(?i)<br\\s*/?>"), "\n")).wholeText()
    @JvmStatic fun fromHtml(source: String?): CharSequence = fromHtml(source, 0)
}

object TextUtils {
    @JvmStatic fun isEmpty(s: CharSequence?): Boolean = s == null || s.isEmpty()
}
