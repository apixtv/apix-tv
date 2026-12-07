package com.apix.app.ui.Home.Movies.downloads

import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.apix.app.PlaybackProgressStore
import com.apix.app.data.PlayerConfig
import com.apix.app.data.SubtitleTrack
import com.apix.app.ui.screens.PlayerScreen
import com.apix.app.ui.theme.APiXTheme
import java.io.File

/**
 * Plays a downloaded movie/episode from private storage with the app's own APiX player
 * (same controls, quality/audio/subtitle dialogs, subtitle delay and styling as online
 * playback) instead of the stock ExoPlayer controller. Works with no network: the video is
 * a local file/HLS playlist and the saved Arabic/English subtitles are local files.
 */
class OfflinePlayerActivity : ComponentActivity() {
    private var entryId: String = ""
    private val progressKey get() = "offline:$entryId"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        entryId = intent.getStringExtra(EXTRA_ID).orEmpty()
        val entry = OfflineDownloadStore.get(this, entryId)
        val path = entry?.localPath
        if (entry == null || path == null || !File(path).exists()) {
            Toast.makeText(this, "الملف غير موجود، أعد تحميله", Toast.LENGTH_LONG).show()
            finish(); return
        }

        // Arabic first, exactly like online playback picks Arabic by default.
        val subs = entry.subtitles.filter { File(it.path).exists() }
            .sortedByDescending { it.language.startsWith("ar", true) }
            .mapIndexed { i, s ->
                SubtitleTrack(
                    url = Uri.fromFile(File(s.path)).toString(),
                    language = s.language.ifBlank { "ar" },
                    label = s.label.ifBlank { "ترجمة ${i + 1}" },
                    mimeType = s.mimeType,
                    source = "offline",
                )
            }
        val resumeMs = (OfflineDownloadStore.position(this, entryId)?.first ?: 0L)
            .let { if (it > 5_000) it - 2_000 else 0L }
        val title = if (entry.isSeriesEpisode) "${entry.title} • الموسم ${entry.season ?: 1} • الحلقة ${entry.episode}" else entry.title

        val config = PlayerConfig(
            url = Uri.fromFile(File(path)).toString(),
            title = title,
            actionType = "native",
            subtitles = subs.takeIf { it.isNotEmpty() },
            subtitleUrl = subs.firstOrNull()?.url,
            startPositionMs = resumeMs,
            progressKey = progressKey,
            isMovie = entry.isMovie,
            isLive = false,
        )
        // No online "next episode" bar inside an offline file.
        com.apix.app.ui.screens.EpisodeNavigator.clear()
        setContent { APiXTheme { PlayerScreen(config = config, onBack = { finish() }) } }
    }

    /** Mirror the player's saved position into the downloads list (progress bar on the card). */
    private fun savePosition() {
        if (entryId.isBlank()) return
        val rec = PlaybackProgressStore.record(this, progressKey) ?: return
        if (rec.durationMs > 0) OfflineDownloadStore.savePosition(this, entryId, rec.positionMs, rec.durationMs)
        // Keep offline files out of the online "continue watching" history.
        PlaybackProgressStore.clear(this, progressKey)
    }

    override fun onPause() { savePosition(); super.onPause() }
    override fun onDestroy() { super.onDestroy(); savePosition() }

    companion object {
        const val EXTRA_ID = "offline_download_id"
        fun open(context: Context, id: String) {
            context.startActivity(Intent(context, OfflinePlayerActivity::class.java).putExtra(EXTRA_ID, id)
                .addFlags(if (context is android.app.Activity) 0 else Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
