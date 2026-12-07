package com.apix.app.player

import android.content.Context
import java.util.Locale

/** Desktop subset of Android VideoQualityPolicy used by the download screens (same labels). */
object VideoQualityPolicy {
    /** A Windows PC decodes 4K with its GPU / CPU; Android shows the warning only on weak devices. */
    @Suppress("UNUSED_PARAMETER")
    fun supports4K(context: Context): Boolean = true

    fun is4K(height: Int, label: String = ""): Boolean =
        height >= 2000 || label.contains("2160") || label.contains("4k", ignoreCase = true)

    const val WARNING_4K = "جهازك لا يدعم فور كي ستواجه تقطعات في المشاهدة"

    fun formatFps(fps: Float?): String? {
        if (fps == null || fps <= 0f) return null
        val rounded = if (kotlin.math.abs(fps - Math.round(fps)) < 0.05f) Math.round(fps).toString()
        else String.format(Locale.US, "%.2f", fps).trimEnd('0').trimEnd('.')
        return "$rounded FPS"
    }
}
