package com.lagradost.cloudstream3.ui.player

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import com.lagradost.cloudstream3.TvType

/**
 * Minimal stand-ins for pieces of the removed CloudStream player (Move/Player/).
 * Playback now goes through the unified APiX PlayerActivity.
 */
const val NEXT_WATCH_EPISODE_PERCENTAGE = 90

data class ExtractorUri(
    val uri: Uri,
    val name: String,
    val basePath: String? = null,
    val relativePath: String? = null,
    val displayName: String? = null,
    val id: Int? = null,
    val parentId: Int? = null,
    val episode: Int? = null,
    val season: Int? = null,
    val headerName: String? = null,
    val tvType: TvType? = null,
)

object PlayerPipHelper {
    fun Context.isPIPPossible(): Boolean = try {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
    } catch (_: Throwable) {
        false
    }
}

/** Torrent playback was part of the old player; kept as a no-op. */
object Torrent {
    suspend fun deleteAllFiles(): Boolean = true
}
