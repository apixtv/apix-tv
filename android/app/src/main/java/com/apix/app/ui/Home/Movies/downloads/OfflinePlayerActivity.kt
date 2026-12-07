package com.apix.app.ui.Home.Movies.downloads

import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.annotation.OptIn
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.DefaultHlsExtractorFactory
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.source.SingleSampleMediaSource
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import androidx.media3.ui.PlayerView
import java.io.File

/**
 * Plays a downloaded movie/episode straight from private storage with no network.
 * The saved Arabic/English subtitles are merged in, Arabic selected first; resume position is kept.
 */
@OptIn(UnstableApi::class)
class OfflinePlayerActivity : ComponentActivity() {
    private var player: ExoPlayer? = null
    private lateinit var playerView: PlayerView
    private var entryId: String = ""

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
        playerView = PlayerView(this).apply {
            setBackgroundColor(android.graphics.Color.BLACK)
            setShowSubtitleButton(true)
            setShowNextButton(false); setShowPreviousButton(false)
            keepScreenOn = true
            isFocusable = true
            isFocusableInTouchMode = true
        }
        setContentView(playerView)

        val dataSource = DefaultDataSource.Factory(this)
        val videoUri = Uri.fromFile(File(path))
        val main: MediaSource = if (path.endsWith(".m3u8")) {
            HlsMediaSource.Factory(dataSource)
                .setExtractorFactory(DefaultHlsExtractorFactory(DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES, true))
                .setAllowChunklessPreparation(true)
                .createMediaSource(MediaItem.fromUri(videoUri))
        } else {
            ProgressiveMediaSource.Factory(dataSource).createMediaSource(MediaItem.fromUri(videoUri))
        }
        val subs = entry.subtitles.filter { File(it.path).exists() }
            .sortedByDescending { it.language.startsWith("ar", true) }
        val subSources = subs.mapIndexed { i, s ->
            val cfg = MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(File(s.path)))
                .setMimeType(s.mimeType)
                .setLanguage(s.language.ifBlank { null })
                .setLabel(s.label.ifBlank { "ترجمة ${i + 1}" })
                .setSelectionFlags(if (i == 0) C.SELECTION_FLAG_DEFAULT else 0)
                .build()
            SingleSampleMediaSource.Factory(dataSource).createMediaSource(cfg, C.TIME_UNSET)
        }
        val source = if (subSources.isEmpty()) main else MergingMediaSource(main, *subSources.toTypedArray())

        val exo = ExoPlayer.Builder(this).build()
        exo.trackSelectionParameters = TrackSelectionParameters.Builder(this)
            .setPreferredTextLanguage("ar")
            .setPreferredAudioLanguage("ar")
            .build()
        exo.setMediaSource(source)
        OfflineDownloadStore.position(this, entryId)?.let { (pos, _) -> if (pos > 5_000) exo.seekTo(pos - 2_000) }
        exo.prepare()
        exo.playWhenReady = true
        playerView.player = exo
        player = exo
        playerView.requestFocus()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (::playerView.isInitialized && event.keyCode != KeyEvent.KEYCODE_BACK) {
            if (!playerView.isControllerFullyVisible && event.action == KeyEvent.ACTION_DOWN) {
                when (event.keyCode) {
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                        playerView.showController(); return true
                    }
                    KeyEvent.KEYCODE_DPAD_LEFT -> { player?.let { it.seekTo((it.currentPosition - 10_000).coerceAtLeast(0)) }; return true }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> { player?.let { it.seekTo(it.currentPosition + 10_000) }; return true }
                }
            }
            if (playerView.dispatchKeyEvent(event)) return true
        }
        return super.dispatchKeyEvent(event)
    }

    private fun savePosition() {
        val p = player ?: return
        if (p.duration > 0) OfflineDownloadStore.savePosition(this, entryId, p.currentPosition, p.duration)
    }

    override fun onPause() { savePosition(); player?.pause(); super.onPause() }
    override fun onDestroy() {
        savePosition()
        player?.release(); player = null
        super.onDestroy()
    }


    companion object {
        const val EXTRA_ID = "offline_download_id"
        fun open(context: Context, id: String) {
            context.startActivity(Intent(context, OfflinePlayerActivity::class.java).putExtra(EXTRA_ID, id)
                .addFlags(if (context is android.app.Activity) 0 else Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
