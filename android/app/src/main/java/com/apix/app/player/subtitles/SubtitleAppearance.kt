package com.apix.app.player.subtitles

import android.content.Context
import android.graphics.Typeface
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView

/** Device-local appearance only; never tied to or mixed with VIP favorites. */
data class SubtitleAppearance(
    val color: Int = android.graphics.Color.WHITE,
    val background: Boolean = false,
    /** Background strength 0..100 (%). */
    val opacity: Int = 60,
    val size: Int = 100,
    val position: Int = 12,
    /** Colour of the box behind the text (alpha comes from [opacity]). */
    val backgroundColor: Int = android.graphics.Color.BLACK,
    /** One of [EDGE_NONE], [EDGE_OUTLINE], [EDGE_SHADOW], [EDGE_RAISED], [EDGE_DEPRESSED]. */
    val edge: Int = EDGE_OUTLINE,
    val edgeColor: Int = android.graphics.Color.BLACK,
    val bold: Boolean = false,
) {
    fun save(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putInt("color", color).putBoolean("background", background)
            .putInt("opacity", opacity).putInt("size", size).putInt("position", position)
            .putInt("bg_color", backgroundColor).putInt("edge", edge).putInt("edge_color", edgeColor)
            .putBoolean("bold", bold)
            .putBoolean("position_user_set", true).apply()
    }

    /** Background colour with its strength applied (transparent when the box is off). */
    fun backdropArgb(): Int = if (!background) android.graphics.Color.TRANSPARENT else android.graphics.Color.argb(
        opacity.coerceIn(0, 100) * 255 / 100,
        android.graphics.Color.red(backgroundColor),
        android.graphics.Color.green(backgroundColor),
        android.graphics.Color.blue(backgroundColor),
    )

    fun apply(view: SubtitleView) {
        view.setApplyEmbeddedStyles(false)
        view.setApplyEmbeddedFontSizes(false)
        val edgeType = when (edge) {
            EDGE_NONE -> CaptionStyleCompat.EDGE_TYPE_NONE
            EDGE_SHADOW -> CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW
            EDGE_RAISED -> CaptionStyleCompat.EDGE_TYPE_RAISED
            EDGE_DEPRESSED -> CaptionStyleCompat.EDGE_TYPE_DEPRESSED
            else -> CaptionStyleCompat.EDGE_TYPE_OUTLINE
        }
        view.setStyle(CaptionStyleCompat(color, backdropArgb(), android.graphics.Color.TRANSPARENT,
            edgeType, edgeColor, if (bold) Typeface.DEFAULT_BOLD else null))
        view.setFractionalTextSize(0.0533f * size.coerceIn(50, 200) / 100f)
        view.setBottomPaddingFraction(position.coerceIn(0, 45) / 100f)
    }

    companion object {
        private const val PREFS = "apix_subtitle_appearance"
        const val EDGE_NONE = 0
        const val EDGE_OUTLINE = 1
        const val EDGE_SHADOW = 2
        const val EDGE_RAISED = 3
        const val EDGE_DEPRESSED = 4

        fun load(context: Context): SubtitleAppearance {
            val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val savedPosition = p.getInt("position", 8)
            // Older builds used 8% as the untouched default. Move that default slightly upward,
            // but retain any position the user explicitly selected in the appearance dialog.
            val position = if (!p.getBoolean("position_user_set", false) && savedPosition == 8) {
                p.edit().putInt("position", 12).putBoolean("position_user_set", true).apply()
                12
            } else savedPosition.coerceIn(0, 45)
            return SubtitleAppearance(
                color = p.getInt("color", android.graphics.Color.WHITE),
                background = p.getBoolean("background", false),
                opacity = p.getInt("opacity", 60).coerceIn(0, 100),
                size = p.getInt("size", 100).coerceIn(50, 200),
                position = position,
                backgroundColor = p.getInt("bg_color", android.graphics.Color.BLACK),
                edge = p.getInt("edge", EDGE_OUTLINE).coerceIn(0, 4),
                edgeColor = p.getInt("edge_color", android.graphics.Color.BLACK),
                bold = p.getBoolean("bold", false),
            )
        }
    }
}
