package com.apix.pc.player.subtitles

import java.util.prefs.Preferences

/** Same model and defaults as Android `SubtitleAppearance`; stored per device. */
data class SubtitleAppearance(
    val color: Int = 0xFFFFFFFF.toInt(),
    val background: Boolean = false,
    val opacity: Int = 60,
    val size: Int = 100,
    val position: Int = 12,
) {
    fun save() {
        val p = prefs()
        p.putInt("color", color); p.putBoolean("background", background)
        p.putInt("opacity", opacity); p.putInt("size", size); p.putInt("position", position)
    }

    companion object {
        const val WHITE = 0xFFFFFFFF.toInt()
        const val YELLOW = 0xFFFFFF00.toInt()
        const val GREEN = 0xFF00FF00.toInt()
        const val CYAN = 0xFF00FFFF.toInt()
        private fun prefs() = Preferences.userRoot().node("com/apix/pc/subtitle_appearance")
        fun load(): SubtitleAppearance {
            val p = prefs()
            return SubtitleAppearance(
                p.getInt("color", WHITE), p.getBoolean("background", false),
                p.getInt("opacity", 60).coerceIn(0, 100), p.getInt("size", 100).coerceIn(50, 200),
                p.getInt("position", 12).coerceIn(0, 45),
            )
        }
    }
}
