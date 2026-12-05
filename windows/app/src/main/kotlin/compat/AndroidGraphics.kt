@file:Suppress("unused")
package android.graphics

object Color {
    const val BLACK = 0xFF000000.toInt()
    const val WHITE = 0xFFFFFFFF.toInt()
    const val TRANSPARENT = 0
    @JvmStatic fun parseColor(s: String): Int {
        val h = s.removePrefix("#")
        val v = h.toLong(16)
        return if (h.length <= 6) (0xFF000000 or v).toInt() else v.toInt()
    }
    @JvmStatic fun argb(a: Int, r: Int, g: Int, b: Int) = (a shl 24) or (r shl 16) or (g shl 8) or b
    @JvmStatic fun rgb(r: Int, g: Int, b: Int) = argb(255, r, g, b)
}
