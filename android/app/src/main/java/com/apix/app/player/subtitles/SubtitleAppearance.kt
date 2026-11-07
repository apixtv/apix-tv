package com.apix.app.player.subtitles

import android.content.Context
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView

/** Device-local appearance only; never tied to or mixed with VIP favorites. */
data class SubtitleAppearance(
    val color: Int = android.graphics.Color.WHITE,
    val background: Boolean = false,
    val opacity: Int = 60,
    val size: Int = 100,
    val position: Int = 8,
) {
    fun save(context: Context) {
        context.getSharedPreferences("apix_subtitle_appearance", Context.MODE_PRIVATE).edit()
            .putInt("color", color).putBoolean("background", background)
            .putInt("opacity", opacity).putInt("size", size).putInt("position", position).apply()
    }
    fun apply(view: SubtitleView) {
        val backdrop = if (background) android.graphics.Color.argb(opacity.coerceIn(0, 100) * 255 / 100, 0, 0, 0) else android.graphics.Color.TRANSPARENT
        view.setApplyEmbeddedStyles(false)
        view.setApplyEmbeddedFontSizes(false)
        view.setStyle(CaptionStyleCompat(color, backdrop, android.graphics.Color.TRANSPARENT,
            CaptionStyleCompat.EDGE_TYPE_OUTLINE, android.graphics.Color.BLACK, null))
        view.setFractionalTextSize(0.0533f * size.coerceIn(50, 200) / 100f)
        view.setBottomPaddingFraction(position.coerceIn(0, 45) / 100f)
    }
    companion object {
        fun load(context: Context): SubtitleAppearance {
            val p = context.getSharedPreferences("apix_subtitle_appearance", Context.MODE_PRIVATE)
            return SubtitleAppearance(p.getInt("color", android.graphics.Color.WHITE), p.getBoolean("background", false),
                p.getInt("opacity", 60).coerceIn(0, 100), p.getInt("size", 100).coerceIn(50, 200), p.getInt("position", 8).coerceIn(0, 45))
        }
    }
}
