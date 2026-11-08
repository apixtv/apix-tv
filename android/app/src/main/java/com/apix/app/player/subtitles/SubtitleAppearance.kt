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
    val position: Int = 12,
) {
    fun save(context: Context) {
        context.getSharedPreferences("apix_subtitle_appearance", Context.MODE_PRIVATE).edit()
            .putInt("color", color).putBoolean("background", background)
            .putInt("opacity", opacity).putInt("size", size).putInt("position", position)
            .putBoolean("position_user_set", true).apply()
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
            val savedPosition = p.getInt("position", 8)
            // Older builds used 8% as the untouched default. Move that default slightly upward,
            // but retain any position the user explicitly selected in the appearance dialog.
            val position = if (!p.getBoolean("position_user_set", false) && savedPosition == 8) {
                p.edit().putInt("position", 12).putBoolean("position_user_set", true).apply()
                12
            } else savedPosition.coerceIn(0, 45)
            return SubtitleAppearance(p.getInt("color", android.graphics.Color.WHITE), p.getBoolean("background", false),
                p.getInt("opacity", 60).coerceIn(0, 100), p.getInt("size", 100).coerceIn(50, 200), position)
        }
    }
}
