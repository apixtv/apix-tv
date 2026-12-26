package com.apix.app.ui.screens

import android.app.Activity
import android.app.PictureInPictureParams
import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.util.Base64
import android.util.Log
import android.util.Rational
import android.view.KeyEvent
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.shadow
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.hls.DefaultHlsExtractorFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.*
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.drm.DefaultDrmSessionManager
import androidx.media3.exoplayer.drm.FrameworkMediaDrm
import androidx.media3.exoplayer.drm.LocalMediaDrmCallback
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.rememberAsyncImagePainter
import com.apix.app.SanitizingHlsPlaylistParserFactory
import com.apix.app.data.*
import com.apix.app.ui.theme.Gold as ClassicGold
import com.apix.app.theme.SkinDlg
import com.apix.app.ui.theme.MediumRed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.zIndex
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.nio.charset.StandardCharsets

// ===== Custom Helper =====


/** Accent of the player and its menus: the theme's `ui.dialog.accent`, else Classic gold. */
private val Gold: Color get() = SkinDlg.accent(ClassicGold)

@Composable
fun isSystemInTvMode(): Boolean {
    val context = LocalContext.current
    val uiModeManager = context.getSystemService(Context.UI_MODE_SERVICE) as UiModeManager
    return uiModeManager.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
}

// ===== Custom Outline Icons =====

private val PlayOutlineIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "PlayOutline", defaultWidth = 24.dp, defaultHeight = 24.dp,
        viewportWidth = 24f, viewportHeight = 24f
    ).apply {
        path(
            fill = SolidColor(Color.Transparent),
            stroke = SolidColor(Color.White),
            strokeLineWidth = 1.5f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ) {
            moveTo(8f, 6f); lineTo(8f, 18f); lineTo(18f, 12f); close()
        }
    }.build()
}

private val PauseOutlineIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "PauseOutline", defaultWidth = 24.dp, defaultHeight = 24.dp,
        viewportWidth = 24f, viewportHeight = 24f
    ).apply {
        path(
            fill = SolidColor(Color.Transparent),
            stroke = SolidColor(Color.White),
            strokeLineWidth = 1.5f,
            strokeLineJoin = StrokeJoin.Round
        ) {
            moveTo(6f, 7f); arcTo(2f, 2f, 0f, false, true, 10f, 7f); lineTo(10f, 17f); arcTo(2f, 2f, 0f, false, true, 6f, 17f); close()
            moveTo(14f, 7f); arcTo(2f, 2f, 0f, false, true, 18f, 7f); lineTo(18f, 17f); arcTo(2f, 2f, 0f, false, true, 14f, 17f); close()
        }
    }.build()
}

private val ForwardOutlineIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "ForwardOutline", defaultWidth = 24.dp, defaultHeight = 24.dp,
        viewportWidth = 24f, viewportHeight = 24f
    ).apply {
        path(
            fill = SolidColor(Color.Transparent),
            stroke = SolidColor(Color.White),
            strokeLineWidth = 1.5f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ) {
            moveTo(9f, 7f); lineTo(14f, 12f); lineTo(9f, 17f)
            moveTo(15f, 7f); lineTo(20f, 12f); lineTo(15f, 17f)
        }
    }.build()
}

private val RewindOutlineIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "RewindOutline", defaultWidth = 24.dp, defaultHeight = 24.dp,
        viewportWidth = 24f, viewportHeight = 24f
    ).apply {
        path(
            fill = SolidColor(Color.Transparent),
            stroke = SolidColor(Color.White),
            strokeLineWidth = 1.5f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ) {
            moveTo(15f, 7f); lineTo(10f, 12f); lineTo(15f, 17f)
            moveTo(9f, 7f); lineTo(4f, 12f); lineTo(9f, 17f)
        }
    }.build()
}

private val SettingsOutlineIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "SettingsOutline", defaultWidth = 24.dp, defaultHeight = 24.dp,
        viewportWidth = 24f, viewportHeight = 24f
    ).apply {
        path(
            fill = SolidColor(Color.Transparent),
            stroke = SolidColor(Color.White),
            strokeLineWidth = 1.5f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ) {
            moveTo(19.14f, 12.94f)
            curveTo(19.18f, 12.63f, 19.2f, 12.31f, 19.2f, 12f)
            curveTo(19.2f, 11.69f, 19.18f, 11.37f, 19.14f, 11.06f)
            lineTo(21.17f, 9.48f)
            curveTo(21.35f, 9.34f, 21.4f, 9.07f, 21.29f, 8.87f)
            lineTo(19.37f, 5.55f)
            curveTo(19.25f, 5.33f, 19f, 5.26f, 18.78f, 5.33f)
            lineTo(16.39f, 6.29f)
            curveTo(15.89f, 5.91f, 15.36f, 5.59f, 14.77f, 5.35f)
            lineTo(14.41f, 2.81f)
            curveTo(14.37f, 2.57f, 14.17f, 2.4f, 13.93f, 2.4f)
            lineTo(10.09f, 2.4f)
            curveTo(9.85f, 2.4f, 9.66f, 2.57f, 9.62f, 2.81f)
            lineTo(9.26f, 5.35f)
            curveTo(8.67f, 5.59f, 8.13f, 5.92f, 7.64f, 6.29f)
            lineTo(5.25f, 5.33f)
            curveTo(5.03f, 5.25f, 4.78f, 5.33f, 4.66f, 5.55f)
            lineTo(2.74f, 8.87f)
            curveTo(2.62f, 9.08f, 2.66f, 9.34f, 2.86f, 9.48f)
            lineTo(4.89f, 11.06f)
            curveTo(4.85f, 11.37f, 4.81f, 11.69f, 4.81f, 12f)
            curveTo(4.81f, 12.31f, 4.83f, 12.63f, 4.87f, 12.94f)
            lineTo(2.84f, 14.52f)
            curveTo(2.66f, 14.66f, 2.61f, 14.93f, 2.73f, 15.13f)
            lineTo(4.65f, 18.45f)
            curveTo(4.77f, 18.67f, 5.02f, 18.74f, 5.24f, 18.67f)
            lineTo(7.63f, 17.71f)
            curveTo(8.13f, 18.09f, 8.66f, 18.41f, 9.25f, 18.65f)
            lineTo(9.61f, 21.19f)
            curveTo(9.66f, 21.43f, 9.85f, 21.6f, 10.09f, 21.6f)
            lineTo(13.93f, 21.6f)
            curveTo(14.17f, 21.6f, 14.37f, 21.43f, 14.4f, 21.19f)
            lineTo(14.76f, 18.65f)
            curveTo(15.35f, 18.41f, 15.89f, 18.09f, 16.38f, 17.71f)
            lineTo(18.77f, 18.67f)
            curveTo(18.99f, 18.75f, 19.24f, 18.67f, 19.36f, 18.45f)
            lineTo(21.28f, 15.13f)
            curveTo(21.4f, 14.91f, 21.35f, 14.66f, 21.16f, 14.52f)
            lineTo(19.14f, 12.94f)
            close()
            moveTo(12f, 15.6f)
            curveTo(10.02f, 15.6f, 8.4f, 13.98f, 8.4f, 12f)
            curveTo(8.4f, 10.02f, 10.02f, 8.4f, 12f, 8.4f)
            curveTo(13.98f, 8.4f, 15.6f, 10.02f, 15.6f, 12f)
            curveTo(15.6f, 13.98f, 13.98f, 15.6f, 12f, 15.6f)
            close()
        }
    }.build()
}

private val PipOutlineIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "PipOutline", defaultWidth = 24.dp, defaultHeight = 24.dp,
        viewportWidth = 24f, viewportHeight = 24f
    ).apply {
        path(
            fill = SolidColor(Color.Transparent),
            stroke = SolidColor(Color.White),
            strokeLineWidth = 1.5f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ) {
            moveTo(9f, 19f); lineTo(5f, 19f); arcTo(2f, 2f, 0f, false, true, 3f, 17f)
            lineTo(3f, 7f); arcTo(2f, 2f, 0f, false, true, 5f, 5f)
            lineTo(19f, 5f); arcTo(2f, 2f, 0f, false, true, 21f, 7f); lineTo(21f, 10f)
            moveTo(13f, 13f); lineTo(19f, 13f); arcTo(2f, 2f, 0f, false, true, 21f, 15f)
            lineTo(21f, 17f); arcTo(2f, 2f, 0f, false, true, 19f, 19f)
            lineTo(13f, 19f); arcTo(2f, 2f, 0f, false, true, 11f, 17f)
            lineTo(11f, 15f); arcTo(2f, 2f, 0f, false, true, 13f, 13f); close()
        }
    }.build()
}

private val ResizeOutlineIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "ResizeOutline", defaultWidth = 24.dp, defaultHeight = 24.dp,
        viewportWidth = 24f, viewportHeight = 24f
    ).apply {
        path(
            fill = SolidColor(Color.Transparent),
            stroke = SolidColor(Color.White),
            strokeLineWidth = 1.5f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ) {
            moveTo(15f, 3f); lineTo(21f, 3f); lineTo(21f, 9f)
            moveTo(9f, 21f); lineTo(3f, 21f); lineTo(3f, 15f)
            moveTo(21f, 3f); lineTo(14f, 10f)
            moveTo(3f, 21f); lineTo(10f, 14f)
        }
    }.build()
}

private val CastOutlineIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "CastOutline", defaultWidth = 24.dp, defaultHeight = 24.dp,
        viewportWidth = 24f, viewportHeight = 24f
    ).apply {
        path(
            fill = SolidColor(Color.Transparent),
            stroke = SolidColor(Color.White),
            strokeLineWidth = 1.5f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ) {
            moveTo(2f, 16.1f); arcTo(5f, 5f, 0f, false, true, 5.9f, 20f)
            moveTo(2f, 12.05f); arcTo(9f, 9f, 0f, false, true, 9.95f, 20f)
            moveTo(2f, 8f); arcTo(13f, 13f, 0f, false, true, 14f, 20f)
            moveTo(2f, 20f); lineTo(2.01f, 20f)
            moveTo(20f, 4f); lineTo(4f, 4f)
            moveTo(20f, 4f); lineTo(20f, 20f); lineTo(14f, 20f)
        }
    }.build()
}

private val CellTowerOutlineIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "CellTowerOutline", defaultWidth = 24.dp, defaultHeight = 24.dp,
        viewportWidth = 24f, viewportHeight = 24f
    ).apply {
        path(
            fill = SolidColor(Color.Transparent),
            stroke = SolidColor(Color.White),
            strokeLineWidth = 1.5f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ) {
            moveTo(7.05f, 16.95f); arcTo(7f, 7f, 0f, false, true, 7.05f, 7.05f)
            moveTo(4.22f, 19.78f); arcTo(11f, 11f, 0f, false, true, 4.22f, 4.22f)
            moveTo(16.95f, 7.05f); arcTo(7f, 7f, 0f, false, true, 16.95f, 16.95f)
            moveTo(19.78f, 4.22f); arcTo(11f, 11f, 0f, false, true, 19.78f, 19.78f)
            moveTo(10.5f, 11f); lineTo(8f, 22f)
            moveTo(13.5f, 11f); lineTo(16f, 22f)
            moveTo(9f, 18f); lineTo(15f, 18f)
            moveTo(12f, 10f); arcTo(2f, 2f, 0f, true, true, 12.01f, 10f); close()
        }
    }.build()
}

private val BackOutlineIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "BackOutline", defaultWidth = 24.dp, defaultHeight = 24.dp,
        viewportWidth = 24f, viewportHeight = 24f
    ).apply {
        path(
            fill = SolidColor(Color.Transparent),
            stroke = SolidColor(Color.White),
            strokeLineWidth = 1.5f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ) {
            moveTo(19f, 12f); lineTo(5f, 12f)
            moveTo(12f, 19f); lineTo(5f, 12f); lineTo(12f, 5f)
        }
    }.build()
}

// ===== Main Player Screen =====

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    config: PlayerConfig,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onSwitchEngine: ((PlayerConfig, String) -> Unit)? = null,
    onSwitchChannel: ((com.apix.app.data.Channel) -> Unit)? = null
) {
    val context = LocalContext.current
    var showChannelsDrawer by remember { mutableStateOf(false) }
    val episodeNav by EpisodeNavigator.state.collectAsState()
    var showEpisodesDrawer by remember { mutableStateOf(false) }
    var playbackEnded by remember(config.url) { mutableStateOf(false) }
    var showSubtitleDialog by remember { mutableStateOf(false) }

    var subtitleAppearance by remember { mutableStateOf(com.apix.app.player.subtitles.SubtitleAppearance.load(context)) }
    // Per-item delay is intentionally transient and never written to appearance preferences.
    var subtitleDelayMs by remember(config.progressKey ?: config.url) { mutableIntStateOf(0) }
    var subtitleTracks by remember { mutableStateOf(Tracks.EMPTY) }
    var subtitleChosen by remember(config.title) { mutableStateOf(false) }
    var subtitleSelecting by remember(config.title) { mutableStateOf(false) }
    var playerReady by remember(config.title) { mutableStateOf(false) }
    val subtitleAttempts = remember(config.title) { mutableMapOf<String, Int>() }
    var activeSubtitle by remember { mutableStateOf<String?>(null) }
    // External subtitle shown over the video (no media-source rebuild → the video never stops).
    var externalCues by remember(config.progressKey ?: config.url) { mutableStateOf<List<com.apix.app.player.subtitles.ExternalSubtitleCues.Line>?>(null) }
    val subScope = androidx.compose.runtime.rememberCoroutineScope()
    val activity = context as? Activity
    val isTv = isSystemInTvMode()

    // Edge-to-edge + draw behind the display cutout (notch) so the player fills
    // the WHOLE screen with no black notch bar, plus immersive (hide system bars).
    // Restored to defaults when leaving the player.
    DisposableEffect(activity) {
        try {
            com.apix.app.security.VpnMonitor.start(context)
        } catch (_: Throwable) {}
        val window = activity?.window
        var prevCutout = -100
        if (window != null) {
            try {
                androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    prevCutout = window.attributes.layoutInDisplayCutoutMode
                    window.attributes = window.attributes.apply {
                        layoutInDisplayCutoutMode =
                            android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                    }
                }
                val controller = androidx.core.view.WindowCompat
                    .getInsetsController(window, window.decorView)
                controller.systemBarsBehavior =
                    androidx.core.view.WindowInsetsControllerCompat
                        .BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            } catch (_: Throwable) {}
        }
        onDispose {
            try {
                com.apix.app.security.VpnMonitor.stop()
            } catch (_: Throwable) {}
            if (window != null) {
                try {
                    androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, true)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && prevCutout != -100) {
                        window.attributes = window.attributes.apply {
                            layoutInDisplayCutoutMode = prevCutout
                        }
                    }
                    val controller = androidx.core.view.WindowCompat
                        .getInsetsController(window, window.decorView)
                    controller.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
                } catch (_: Throwable) {}
            }
        }
    }



    var isPlaying by remember { mutableStateOf(false) }
    var isBuffering by remember { mutableStateOf(true) }
    var currentPosition by remember { mutableStateOf(0L) }
    var duration by remember { mutableStateOf(0L) }
    var bufferedPosition by remember { mutableStateOf(0L) }
    var showControls by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var showErrorDialog by remember { mutableStateOf(false) }
    var currentResizeMode by remember { mutableStateOf(0) }
    var showTrackDialog by remember { mutableStateOf(false) }
    var showServerDialog by remember { mutableStateOf(false) }
    var currentServerUrl by remember { mutableStateOf(config.url) }
    var showAudioSourceDialog by remember { mutableStateOf(false) }
    var showAudioSpeedDialog by remember { mutableStateOf(false) }
    var externalAudioSpeed by remember { mutableStateOf(1.0f) }
    var showFallbackServerDialog by remember { mutableStateOf(false) }
    var latestPlaybackError by remember { mutableStateOf<String?>(null) }
    var currentFallbackIndex by remember { mutableStateOf(-1) }
    var retryCountSameServer by remember { mutableStateOf(0) }
    var retryScheduled by remember { mutableStateOf(false) }
    var showServersButtonEnabled by remember { mutableStateOf(false) }
    // HDR colour layer: the button exists only when the control panel enables it
    // (playerUiConfig.showHdrButton); the user's on/off choice is remembered.
    val playerUiPrefs = remember { context.getSharedPreferences("apix_player_ui", android.content.Context.MODE_PRIVATE) }
    var showHdrButton by remember { mutableStateOf(playerUiPrefs.getBoolean("show_hdr_button", false)) }
    var hdrOn by remember { mutableStateOf(playerUiPrefs.getBoolean("hdr_on", false)) }
    var okVideoQualities by remember { mutableStateOf<List<com.apix.app.OkVideoQuality>>(emptyList()) }

    var currentOkQualityIndex by remember { mutableStateOf(0) }
    // Movie/series fixed-URL qualities start on "تلقائي" (device + connection aware).
    var movieAutoQuality by remember { mutableStateOf(true) }
    
    LaunchedEffect(Unit) {
        try {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                val sp = context.getSharedPreferences("apix_player_ui", android.content.Context.MODE_PRIVATE)
                val cached = sp.getBoolean("show_servers_button", false)
                showServersButtonEnabled = cached
                try {
                    val url = java.net.URL(com.apix.app.Net.base() +
                        "/rest/v1/system_settings?key=eq.playerUiConfig&select=value")
                    val c = com.apix.app.security.SecureNetwork.open(url) as java.net.HttpURLConnection
                    c.setRequestProperty("apikey", com.apix.app.Net.anon())
                    c.setRequestProperty("Authorization", "Bearer " + com.apix.app.Net.anon())
                    c.connectTimeout = 5000; c.readTimeout = 5000
                    com.apix.app.Net.verifyPins(c)
                    if (c.responseCode == 200) {
                        var body = c.inputStream.bufferedReader().use { it.readText() }
                        // The Worker gateway encrypts system_settings responses
                        // into a { iv, data } envelope — decrypt before parsing.
                        val encHeader = c.getHeaderField("X-Payload-Encryption")
                        val looksEnvelope = body.trim().startsWith("{") &&
                            body.contains("\"iv\"") && body.contains("\"data\"")
                        if ((encHeader != null && encHeader.isNotEmpty()) || looksEnvelope) {
                            try { body = com.apix.app.PayloadCipher.decryptEnvelope(body.trim()) }
                            catch (_: Throwable) {}
                        }
                        val arr = com.google.gson.JsonParser.parseString(body).asJsonArray
                        if (arr.size() > 0) {
                            val v = arr.get(0).asJsonObject.getAsJsonObject("value")
                            val flag = v?.get("showServersButton")?.asBoolean ?: false
                            showServersButtonEnabled = flag
                            val hdrFlag = runCatching { v?.get("showHdrButton")?.asBoolean }.getOrNull() ?: false
                            showHdrButton = hdrFlag
                            sp.edit().putBoolean("show_servers_button", flag).putBoolean("show_hdr_button", hdrFlag).apply()
                        }
                    }
                } catch (_: Throwable) {}
            }
        } catch (_: Throwable) {}
    }

    var controlsResetKey by remember { mutableStateOf(0L) }
    // Themed player (runtime 1.2): a theme sheet (more / speed / aspect…) keeps the controls up,
    // and the remote's first key only reveals the controls instead of also pressing something.
    var themeSurfaceOpen by remember { mutableStateOf(false) }
    // Read through the engine's state so a theme switched while the player is open applies at once.
    val playerThemePkg = com.apix.app.theme.AndroidThemeEngine.run { active; activeFor(context, "player.native") }
    val playerThemeActive = playerThemePkg != null
    // A themed player that draws its own buffering ring (binds player.isBuffering) owns that
    // moment while its controls are up; the app's ring then stays out of the way.
    val themeDrawsBuffering = remember(playerThemePkg) { playerThemePkg?.let { com.apix.app.theme.ThemeBindingsScan.usesPath(it, "player.native", "player.isBuffering") } == true }
    val pipFocusRequester = remember { FocusRequester() }

    // Movies and episodes open stretched to the full screen (cinematic look); the user
    // can still cycle modes. Live channels keep their configured/default mode.
    val isVodContent = !config.isLive && (config.isMovie || !config.progressKey.isNullOrBlank())
    val initialResizeMode = remember {
        when (config.forcedAspectRatio) {
            "fit" -> 0
            "stretch", "fill" -> 1
            "16:9", "4:3" -> 2
            else -> if (isVodContent) 1 else 0
        }
    }

    val canChangeResize = !config.lockAspectRatio

    LaunchedEffect(Unit) { currentResizeMode = initialResizeMode }

    val resizeModes = remember {
        intArrayOf(
            AspectRatioFrameLayout.RESIZE_MODE_FIT,
            AspectRatioFrameLayout.RESIZE_MODE_FILL,
            AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        )
    }

    // Keep one selector for this player. Use the same adaptive selection policy for
    // live and VOD so TV boxes are not unnecessarily restricted to a different set
    // of tracks merely because a source is marked as live.
    val trackSelector = remember(context) { buildOptimalTrackSelector(context) }

    val player = remember {
        // Enable any extension renderers bundled with the app, but keep them
        // AFTER the platform renderers. Media3 will prefer a suitable platform
        // decoder and use an extension renderer only when needed for compatibility.
        // This preserves formats supported by the old player without preferring
        // software/extension decoding over an available hardware decoder.
        val renderersFactory = DefaultRenderersFactory(context)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            .setEnableDecoderFallback(true)

        // Live keeps Media3's standard LoadControl. Movies/episodes read further ahead from
        // the moment the stream opens (also while paused or on the quality/subtitle menus):
        // a longer forward buffer, a quicker start, and a byte cap sized to this device's
        // memory so TV boxes don't run out of RAM. Nothing is re-encoded.
        val builder = ExoPlayer.Builder(context)
            .setRenderersFactory(renderersFactory)
            .setTrackSelector(trackSelector)
        if (!config.isLive) builder.setLoadControl(buildVodLoadControl(context))
        builder.build()
    }
    val externalAudioPlayer = remember(config.isLive) {
        val audioTrackSelector = DefaultTrackSelector(context).apply {
            setParameters(
                buildUponParameters()
                    .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true)
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                    .build()
            )
        }
        ExoPlayer.Builder(context).setTrackSelector(audioTrackSelector).build()
    }

    val embeddedSubtitleTracks = remember(subtitleTracks) {
        val list = mutableListOf<com.apix.app.data.SubtitleTrack>()
        for ((groupIndex, group) in subtitleTracks.groups.withIndex()) {
            if (group.type == C.TRACK_TYPE_TEXT) {
                val mediaGroup = group.mediaTrackGroup
                for (i in 0 until mediaGroup.length) {
                    val format = mediaGroup.getFormat(i)
                    val lang = format.language ?: "und"
                    val languageTag = lang.substringBefore('-').lowercase()
                    val label = com.apix.app.player.subtitles.SubtitleLanguages.displayName(lang, format.label)
                    list.add(com.apix.app.data.SubtitleTrack(url = "embedded:$groupIndex:$i", language = lang, label = label, source = "embedded"))
                }
            }
        }
        list
    }
    val hasEmbeddedSubtitles = embeddedSubtitleTracks.isNotEmpty()

    var resolvedConfig by remember { mutableStateOf(config) }
    val hasMultipleServers by remember {
        derivedStateOf {
            val fb = resolvedConfig.fallbackServers
            val hasFb = !fb.isNullOrEmpty()
            showServersButtonEnabled || hasFb
        }
    }

    fun loadStreamAsMp4(url: String) {
        playerReady = false
        try {
            val mediaItem = androidx.media3.common.MediaItem.Builder()
                .setUri(url)
                .setMimeType(androidx.media3.common.MimeTypes.VIDEO_MP4)
                .build()
            player.stop()
            player.clearMediaItems()
            player.setMediaItem(mediaItem)
            player.prepare()
            player.playWhenReady = true
        } catch (_: Exception) {}
    }

    suspend fun loadStream(streamUrl: String, cfg: PlayerConfig) {
        playerReady = false
        try {
            // ── كشف OK.ru في أي سيرفر ─────────────────────────────────────
            if (com.apix.app.OkVideoex.isVideoUrl(streamUrl)) {
                val videoId = com.apix.app.OkVideoex.extractVideoId(streamUrl)
                if (videoId != null) {
                    isBuffering = true
                    val qualities = kotlinx.coroutines.suspendCancellableCoroutine<List<com.apix.app.OkVideoQuality>> { cont ->
                        com.apix.app.OkVideoex.resolve(context, streamUrl) { list ->
                            if (cont.isActive) cont.resume(list) {}
                        }
                    }
                    if (qualities.isNotEmpty()) {
                        okVideoQualities = qualities
                        currentOkQualityIndex = 0
                        val primary = qualities.first()
                        val finalCfg = cfg.copy(url = primary.url, drm = null, useLocalProxy = false, fallbackServers = emptyList())
                        resolvedConfig = finalCfg
                        currentServerUrl = primary.url
                        loadStreamAsMp4(primary.url)
                    } else {
                        errorMessage = "تعذر تحميل الفيديو"
                    }
                }
                return
            }
            if (com.apix.app.OkRuExtractor.isLiveUrl(streamUrl)) {
                val videoId = com.apix.app.OkRuExtractor.extractVideoId(streamUrl)
                if (videoId != null) {
                    val svrKey = "${videoId}_${cfg.title.take(20)}"
                    isBuffering = true
                    val liveUrl = kotlinx.coroutines.suspendCancellableCoroutine<String?> { cont ->
                        com.apix.app.OkRuExtractor.resolve(context, streamUrl, svrKey) { url ->
                            if (cont.isActive) cont.resume(url) {}
                        }
                    }
                    if (liveUrl != null) {
                        val finalCfg = cfg.copy(
                            url           = liveUrl,
                            okruVideoId   = videoId,
                            okruChannel   = svrKey,
                            drm           = null,
                            useLocalProxy = false
                        )
                        resolvedConfig   = finalCfg
                        currentServerUrl = liveUrl
                        loadStream(liveUrl, finalCfg)
                    } else {
                        errorMessage = "تعذر استخراج رابط البث"
                    }
                }
                return
            }

            // CDN فيديو مسجل (okcdn/vkuser) — MP4 مباشر بدون امتداد
            if ((streamUrl.contains("okcdn.ru") || streamUrl.contains("vkuser.net")) &&
                streamUrl.contains("sig=")) {
                val mediaItem = MediaItem.Builder()
                    .setUri(streamUrl)
                    .setMimeType(MimeTypes.VIDEO_MP4)
                    .build()
                player.stop()
                player.clearMediaItems()
                player.setMediaItem(mediaItem)
                player.prepare()
                player.playWhenReady = true
                return
            }

            if (streamUrl.lowercase().contains(".json")) {
            
                withContext(kotlinx.coroutines.Dispatchers.IO) {
                    var success = false
                    var attempts = 0
                    var realUrl = ""
                    val dynamicHeaders = mutableMapOf<String, String>()

                    while (attempts < 3 && !success) {
                        try {
                            val connection = com.apix.app.security.SecureNetwork.open(java.net.URL(streamUrl)) as java.net.HttpURLConnection
                            connection.requestMethod = "GET"
                            connection.connectTimeout = 10000
                            connection.readTimeout = 10000

                            cfg.headers?.referer?.let { connection.setRequestProperty("Referer", it) }
                            cfg.customHeaders?.forEach { (k, v) -> connection.setRequestProperty(k, v) }

                            val response = connection.inputStream.bufferedReader().use { it.readText() }
                            val jsonElement = com.google.gson.JsonParser.parseString(response)
                            val jsonObject = if (jsonElement.isJsonArray) {
                                jsonElement.asJsonArray.get(0).asJsonObject
                            } else {
                                jsonElement.asJsonObject
                            }

                            realUrl = jsonObject.get("url")?.asString ?: ""

                            if (jsonObject.has("Referer")) dynamicHeaders["Referer"] = jsonObject.get("Referer").asString
                            if (jsonObject.has("userAgent")) dynamicHeaders["User-Agent"] = jsonObject.get("userAgent").asString

                            if (jsonObject.has("otherHeaders")) {
                                val others = jsonObject.get("otherHeaders").asString
                                others.split("|").forEach { part ->
                                    val pair = part.split(":", limit = 2)
                                    if (pair.size == 2) dynamicHeaders[pair[0].trim()] = pair[1].trim()
                                }
                            }

                            if (realUrl.isNotEmpty()) success = true
                        } catch (e: Exception) {
                            attempts++
                            kotlinx.coroutines.delay(1000)
                        }
                    }

                    withContext(kotlinx.coroutines.Dispatchers.Main) {
                        if (success) {
                            val updatedHeaders = (cfg.customHeaders ?: emptyMap()).toMutableMap()
                            updatedHeaders.putAll(dynamicHeaders)
                            val newCfg = cfg.copy(url = realUrl, customHeaders = updatedHeaders)
                            loadStream(realUrl, newCfg)
                        } else {
                            val backup = cfg.backupUrl
                            if (!backup.isNullOrEmpty() && streamUrl != backup) {
                                loadStream(backup, cfg)
                            } else {
                                errorMessage = "فشل تحليل رابط الـ JSON للحصول على البث."
                            }
                        }
                    }
                }
                return
            }

            // حل الرابط ديناميكياً ودعم HLS والروابط المشابهة لـ VixSrc و TVHub
            val resolvedStream = withContext(kotlinx.coroutines.Dispatchers.IO) {
                com.apix.app.DynamicStreamResolver.resolve(streamUrl)
            }
            val workingUrl = if (!resolvedStream.url.isNullOrBlank()) resolvedStream.url else streamUrl
            val isForceHls = resolvedStream.forceHls || detectStreamFormat(workingUrl) == "hls"
            val isMajedCssHls = isMajedCssHlsStream(workingUrl)
            val customUserAgent = cfg.customHeaders?.entries
                ?.firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }?.value
            val customReferer = cfg.customHeaders?.entries
                ?.firstOrNull { it.key.equals("Referer", ignoreCase = true) || it.key.equals("Referrer", ignoreCase = true) }?.value

            val updatedCustom = (cfg.customHeaders ?: emptyMap()).toMutableMap()
            if (resolvedStream.headers != null && resolvedStream.headers.isNotEmpty()) {
                updatedCustom.putAll(resolvedStream.headers)
            }
            val updatedHeaders = com.apix.app.data.PlayerHeaders(
                userAgent = resolvedStream.userAgent ?: customUserAgent ?: cfg.headers?.userAgent
                    ?: if (isMajedCssHls) MAJED_CSS_HLS_USER_AGENT else null,
                referer = resolvedStream.referer ?: customReferer ?: cfg.headers?.referer
                    ?: if (isMajedCssHls) MAJED_CSS_HLS_REFERER else null,
                cookie = cfg.headers?.cookie,
                origin = cfg.headers?.origin
            )
            val effectiveCfg = cfg.copy(url = workingUrl, headers = updatedHeaders, customHeaders = updatedCustom)

            var playUrl = workingUrl
            if (effectiveCfg.useLocalProxy && !com.apix.app.LocalStreamServer.shouldBypass(workingUrl)) {
                withContext(kotlinx.coroutines.Dispatchers.IO) {
                    val hdrs = HashMap<String, String>()
                    effectiveCfg.headers?.userAgent?.let { hdrs["User-Agent"] = it }
                    effectiveCfg.headers?.referer?.let { hdrs["Referer"] = it }
                    effectiveCfg.headers?.cookie?.let { hdrs["Cookie"] = it }
                    effectiveCfg.headers?.origin?.let { hdrs["Origin"] = it }
                    effectiveCfg.customHeaders?.forEach { (k, v) -> hdrs[k] = v }
                    com.apix.app.LocalStreamServer.setHeaders(hdrs)
                    com.apix.app.LocalStreamServer.ensureStarted()
                    playUrl = com.apix.app.LocalStreamServer.wrap(workingUrl)
                }
            }

            player.stop()
            player.clearMediaItems()
            val effectiveConfig = effectiveCfg.copy(url = playUrl)
            resolvedConfig = effectiveConfig
            val mediaSource = buildMediaSourceWithDrm(context, effectiveConfig, playUrl, isForceHls)

            player.setMediaSource(mediaSource)
            if (effectiveConfig.startPositionMs > 0L && !effectiveConfig.isLive) {
                player.seekTo(effectiveConfig.startPositionMs)
            }
            player.prepare()
            player.playWhenReady = true
        } catch (e: Exception) {
            errorMessage = "فشل إعداد البث: ${e.message}"
            latestPlaybackError = e.message
        }
    }

    val playbackIdentity = com.apix.app.player.PlaybackUpdates.sourceIdentity(config)
    LaunchedEffect(config.fallbackServers, config.servers, config.subtitles, config.subtitleUrl, config.audioSources, config.packageChannels, config.logoOverlay, config.videoQualities) {
        resolvedConfig = com.apix.app.player.PlaybackUpdates.metadata(resolvedConfig, config)
        currentFallbackIndex = config.fallbackServers.orEmpty().indexOfFirst { it.url == currentServerUrl }
    }
    LaunchedEffect(playbackIdentity) {
        try {
            // معالجة OK.ru: إذا كان config يحمل okruVideoId نبدأ الاستخراج في الخلفية
            val okruId = config.okruVideoId
            if (!okruId.isNullOrBlank()) {
                isBuffering = true
                val isVideo = config.okruChannel == "video"

                if (isVideo) {
                    // فيديو مسجل — OkVideoex (جميع الدقات)
                    val qualities = kotlinx.coroutines.suspendCancellableCoroutine<List<com.apix.app.OkVideoQuality>> { cont ->
                        com.apix.app.OkVideoex.resolve(context, "https://ok.ru/video/$okruId.mp4") { list ->
                            if (cont.isActive) cont.resume(list) {}
                        }
                    }
                    if (qualities.isNotEmpty()) {
                        okVideoQualities = qualities
                        currentOkQualityIndex = 0
                        val primary = qualities.first()
                        val finalConfig = config.copy(
                            url           = primary.url,
                            drm           = null,
                            useLocalProxy = false,
                            fallbackServers = emptyList()
                        )
                        resolvedConfig   = finalConfig
                        currentServerUrl = primary.url
                        loadStreamAsMp4(primary.url)
                    } else {
                        errorMessage = "تعذر تحميل الفيديو"
                    }
                } else {
                    // بث مباشر — OkRuExtractor
                    val streamUrl = kotlinx.coroutines.suspendCancellableCoroutine<String?> { cont ->
                        com.apix.app.OkRuExtractor.resolve(
                            context, "https://ok.ru/video/$okruId", config.okruChannel ?: ""
                        ) { url ->
                            if (cont.isActive) cont.resume(url) {}
                        }
                    }
                    if (streamUrl != null) {
                        val finalConfig = config.copy(url = streamUrl, useLocalProxy = false, drm = null)
                        resolvedConfig = finalConfig
                        currentServerUrl = streamUrl
                        loadStream(streamUrl, finalConfig)
                    } else {
                        errorMessage = "تعذر استخراج رابط البث"
                    }
                }
                return@LaunchedEffect
            }

            val apixResolved = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                resolveApixIfNeeded(config)
            }

            // إذا كان apixResolved يحمل okruVideoId (جاء من JSON خارجي)
            // نعيد توجيهه لنفس مسار OK.ru
            val resolvedOkruId = apixResolved.okruVideoId
            if (!resolvedOkruId.isNullOrBlank()) {
                isBuffering = true
                val isVideo = apixResolved.okruChannel == "video"
                if (isVideo) {
                    val qualities = kotlinx.coroutines.suspendCancellableCoroutine<List<com.apix.app.OkVideoQuality>> { cont ->
                        com.apix.app.OkVideoex.resolve(context, "https://ok.ru/video/$resolvedOkruId.mp4") { list ->
                            if (cont.isActive) cont.resume(list) {}
                        }
                    }
                    if (qualities.isNotEmpty()) {
                        okVideoQualities = qualities
                        currentOkQualityIndex = 0
                        val primary = qualities.first()
                        val finalConfig = apixResolved.copy(url = primary.url, drm = null, useLocalProxy = false, fallbackServers = emptyList())
                        resolvedConfig = finalConfig
                        currentServerUrl = primary.url
                        loadStreamAsMp4(primary.url)
                    } else {
                        errorMessage = "تعذر تحميل الفيديو"
                    }
                } else {
                    val streamUrl = kotlinx.coroutines.suspendCancellableCoroutine<String?> { cont ->
                        com.apix.app.OkRuExtractor.resolve(
                            context, "https://ok.ru/video/$resolvedOkruId", apixResolved.okruChannel ?: ""
                        ) { url -> if (cont.isActive) cont.resume(url) {} }
                    }
                    if (streamUrl != null) {
                        val finalConfig = apixResolved.copy(url = streamUrl, useLocalProxy = false, drm = null)
                        resolvedConfig = finalConfig
                        currentServerUrl = streamUrl
                        loadStream(streamUrl, finalConfig)
                    } else {
                        errorMessage = "تعذر استخراج رابط البث"
                    }
                }
                return@LaunchedEffect
            }

            if (apixResolved.dynamicApi?.enabled == true && !apixResolved.dynamicApi?.endpoint.isNullOrEmpty()) {
                val apiConfig = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    fetchDynamicStreamConfig(apixResolved)
                }
                val finalConfig = apiConfig ?: apixResolved
                resolvedConfig = finalConfig
                currentServerUrl = finalConfig.url
                loadStream(finalConfig.url, finalConfig)
            } else {
                resolvedConfig = apixResolved
                currentServerUrl = apixResolved.url
                loadStream(apixResolved.url, apixResolved)
            }
        } catch (e: Exception) {
            Log.e("PlayerScreen", "Error resolving config", e)
            loadStream(config.url, config)
        }
    }

    val brokenSubtitles = remember { mutableStateListOf<String>() }
    suspend fun selectExternalSubtitle(track: SubtitleTrack): Boolean {
        if (track.url.isBlank()) {
            Log.w("PlayerScreen", "Subtitle URL is empty")
            return false
        }
        // Keep the provider's direct HTTP(S) URL. Do not download it into cache or convert it
        // to file://; the subtitle DataSource below applies Vidy's own request headers.
        // A file whose text was already destroyed at its source (only "�" left) is skipped so
        // it never replaces a working subtitle.
        if (track.url.startsWith("http") &&
            SubtitleProbe.check(resolvedConfig, track) == com.apix.app.player.subtitles.SubtitleText.Health.BROKEN) {
            Log.w("PlayerScreen", "Skipping broken subtitle: ${track.url.substringBefore('?')}")
            brokenSubtitles.add(track.url)
            return false
        }
        // Preferred path: parse the file and draw it over the video. The video keeps playing;
        // nothing is rebuilt. Falls back to the old sidecar path for formats we don't parse.
        val cues = loadExternalSubtitleCues(context, resolvedConfig, track)
        if (cues != null) {
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .build()
            resolvedConfig = resolvedConfig.copy(subtitles = (resolvedConfig.subtitles.orEmpty() + track).distinctBy { it.url })
            externalCues = cues
            activeSubtitle = track.url
            return true
        }
        externalCues = null
        val position = player.currentPosition
        val playing = player.playWhenReady
        // Metadata can arrive in a separate StateFlow update from the first video link.
        // Keep the exact chosen track in the player config so its MIME type and request
        // headers are available even if the config-update effect has not run yet.
        val availableSubtitles = (resolvedConfig.subtitles.orEmpty() + track).distinctBy { it.url }
        val next = resolvedConfig.copy(subtitleUrl = track.url, subtitles = availableSubtitles)
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .setPreferredTextLanguage(track.language)
            .build()
        resolvedConfig = next
        player.setMediaSource(buildMediaSourceWithDrm(context, next, next.url), position)
        player.prepare()
        player.playWhenReady = playing
        activeSubtitle = track.url
        return true
    }

    LaunchedEffect(subtitleDelayMs) {
        // Overlay subtitles apply the offset live; only the fallback sidecar needs a rebuild.
        if (activeSubtitle != null && externalCues == null) {
            val track = resolvedConfig.subtitles?.firstOrNull { it.url == activeSubtitle }
            if (track != null) {
                withContext(Dispatchers.IO) {
                    com.apix.app.player.subtitles.SubtitleShiftHelper.getShiftedSubtitleUri(
                        context, track.url, track.headers.orEmpty(), subtitleDelayMs
                    )
                }
                val position = player.currentPosition
                val playing = player.playWhenReady
                player.setMediaSource(buildMediaSourceWithDrm(context, resolvedConfig, resolvedConfig.url, subtitleDelayMs = subtitleDelayMs), position)
                player.prepare()
                player.playWhenReady = playing
            }
        }
    }

    LaunchedEffect(resolvedConfig.subtitles, playerReady) {
        if (!subtitleChosen && !subtitleSelecting && playerReady) {
            val arabic = resolvedConfig.subtitles
                ?.filter { track ->
                    val language = track.language.trim().lowercase(Locale.ROOT).substringBefore('-')
                    language in setOf("ar", "ara", "arab", "arabic") ||
                        track.label.contains("عرب") || track.label.contains("arab", ignoreCase = true)
                }
                ?.filter { it.url.isNotBlank() && it.url !in brokenSubtitles && (subtitleAttempts[it.url] ?: 0) < 2 }
                .orEmpty()
            if (arabic.isNotEmpty()) subScope.launch {
                subtitleSelecting = true
                try {
                    // Try the Arabic versions in order; a broken one is skipped for the next.
                    for (candidate in arabic) {
                        subtitleAttempts[candidate.url] = (subtitleAttempts[candidate.url] ?: 0) + 1
                        Log.i("PlayerScreen", "Auto-select Arabic subtitle: language=${candidate.language}, mime=${candidate.mimeType}, url=${candidate.url.substringBefore('?')}")
                        if (selectExternalSubtitle(candidate)) { subtitleChosen = true; break }
                    }
                } finally {
                    subtitleSelecting = false
                }
            }
        }
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onTracksChanged(tracks: Tracks) { subtitleTracks = tracks }
            override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                // A 2160p picture is really being decoded here: remember that this device plays 4K.
                if (maxOf(videoSize.width, videoSize.height) >= 3800 && minOf(videoSize.width, videoSize.height) >= 1600) {
                    com.apix.app.player.VideoQualityPolicy.confirm4KPlayback(context)
                }
            }
            override fun onPlaybackStateChanged(state: Int) {
                isBuffering = state == Player.STATE_BUFFERING
                playerReady = state == Player.STATE_READY
                playbackEnded = state == Player.STATE_ENDED
                if (state == Player.STATE_ENDED && !config.progressKey.isNullOrBlank()) {
                    com.apix.app.PlaybackProgressStore.clear(context, config.progressKey!!)
                }
                if (state == Player.STATE_READY) {
                    errorMessage = null
                }
            }
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (externalAudioPlayer.mediaItemCount > 0) externalAudioPlayer.playWhenReady = playing
            }
            override fun onPlayerError(error: PlaybackException) {
                latestPlaybackError = error.message ?: error.errorCodeName
                var httpCause: Throwable? = error
                var httpStatus = 0
                var failedResource = "مورد غير محدد"
                var responseMessage = ""
                var responseBodyBytes = 0
                var diagnosticHeaders = emptyMap<String, List<String>>()
                while (httpCause != null) {
                    if (httpCause is androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException) {
                        httpStatus = httpCause.responseCode
                        responseMessage = httpCause.responseMessage.orEmpty()
                        responseBodyBytes = httpCause.responseBody.size
                        val failedUri = httpCause.dataSpec.uri
                        val failedPath = failedUri.path.orEmpty().lowercase()
                        val resourceType = when {
                            failedPath.endsWith(".css") || failedPath.endsWith(".m3u8") -> "قائمة HLS"
                            failedPath.endsWith(".js") || failedPath.endsWith(".ts") || failedPath.endsWith(".m4s") -> "مقطع فيديو/صوت"
                            else -> "طلب تابع للبث"
                        }
                        // Never log the signed path, query, cookies, or authorization values.
                        failedResource = "$resourceType على ${failedUri.host ?: "خادم غير معروف"}"
                        val safeHeaderNames = setOf("content-type", "server", "www-authenticate", "cf-ray", "x-request-id")
                        diagnosticHeaders = httpCause.headerFields.filterKeys {
                            it != null && safeHeaderNames.contains(it.lowercase())
                        }
                        Log.w(
                            "PlayerScreen",
                            "HTTP $httpStatus on $failedResource; message=$responseMessage; " +
                                "bodyBytes=$responseBodyBytes; responseHeaders=$diagnosticHeaders"
                        )
                        break
                    }
                    httpCause = httpCause.cause
                }
                errorMessage = when (httpStatus) {
                    404 -> "خطأ تقني: ${error.errorCodeName}\nالخادم أعاد 404 على $failedResource: المورد أو أحد مقاطع البث غير موجود."
                    403 -> "خطأ تقني: ${error.errorCodeName}\nالخادم رفض طلب $failedResource (403). هذا لا يثبت وحده انتهاء التوكن؛ يلزم فحص صلاحية الرابط ومتطلبات الوصول لدى مزوّد البث."
                    0 -> "خطأ تقني: ${error.errorCodeName}\n${error.cause?.message ?: error.message.orEmpty()}"
                    else -> "خطأ تقني: ${error.errorCodeName}\nرمز HTTP: $httpStatus"
                }
                isBuffering = true
                Log.w("PlayerScreen", "Playback failed; retrying current source in background", error)
                if (!retryScheduled) {
                    retryScheduled = true
                    kotlinx.coroutines.MainScope().launch {
                        kotlinx.coroutines.delay(2500)
                        retryScheduled = false
                        if (player.playbackState != Player.STATE_READY) {
                            retryCountSameServer += 1
                            val fallbacks = resolvedConfig.fallbackServers.orEmpty()
                            val nextIndex = currentFallbackIndex + 1
                            val fallback = fallbacks.getOrNull(nextIndex)
                            if (fallback != null && !fallback.url.isNullOrBlank()) {
                                currentFallbackIndex = nextIndex
                                val retryConfig = mergeFallbackConfig(resolvedConfig, fallback).copy(
                                    fallbackServers = resolvedConfig.fallbackServers
                                )
                                if (engineForPlayerType(fallback.playerType) == ENGINE_HYBRID && onSwitchEngine != null) {
                                    onSwitchEngine.invoke(retryConfig, ENGINE_HYBRID)
                                } else {
                                    resolvedConfig = retryConfig
                                    currentServerUrl = fallback.url!!
                                    loadStream(fallback.url!!, retryConfig)
                                }
                            } else {
                                // Cycle through backup and original source indefinitely.
                                currentFallbackIndex = -1
                                val retryUrl = if (!resolvedConfig.backupUrl.isNullOrBlank() && currentServerUrl != resolvedConfig.backupUrl) {
                                    resolvedConfig.backupUrl!!
                                } else {
                                    config.url
                                }
                                if (retryUrl.isNotBlank()) {
                                    currentServerUrl = retryUrl
                                    loadStream(retryUrl, config.copy(url = retryUrl))
                                }
                            }
                        }
                    }
                }
            }
        }
        val videoAnalytics = object : AnalyticsListener {
            override fun onVideoDecoderInitialized(
                eventTime: AnalyticsListener.EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long
            ) {
                Log.i(
                    "APiXVideoPerf",
                    "decoder=$decoderName model=${Build.MODEL} device=${Build.DEVICE} " +
                        "init=${initializationDurationMs}ms"
                )
            }

            override fun onVideoInputFormatChanged(
                eventTime: AnalyticsListener.EventTime,
                format: Format,
                decoderReuseEvaluation: androidx.media3.exoplayer.DecoderReuseEvaluation?
            ) {
                Log.i(
                    "APiXVideoPerf",
                    "input mime=${format.sampleMimeType} codecs=${format.codecs} " +
                        "size=${format.width}x${format.height} fps=${format.frameRate} " +
                        "bitrate=${format.bitrate} decoderReuse=${decoderReuseEvaluation?.result}"
                )
            }

            override fun onDroppedVideoFrames(
                eventTime: AnalyticsListener.EventTime,
                droppedFrames: Int,
                elapsedMs: Long
            ) {
                if (droppedFrames > 0) {
                    Log.w(
                        "APiXVideoPerf",
                        "dropped=$droppedFrames elapsed=${elapsedMs}ms " +
                            "position=${player.currentPosition}ms model=${Build.MODEL}"
                    )
                }
            }

            override fun onVideoFrameProcessingOffset(
                eventTime: AnalyticsListener.EventTime,
                totalProcessingOffsetUs: Long,
                frameCount: Int
            ) {
                if (frameCount > 0) {
                    val averageOffsetUs = totalProcessingOffsetUs / frameCount
                    if (averageOffsetUs < 0) {
                        Log.w(
                            "APiXVideoPerf",
                            "lateFrames=$frameCount avgProcessingOffset=${averageOffsetUs}us " +
                                "position=${player.currentPosition}ms model=${Build.MODEL}"
                        )
                    }
                }
            }
        }
        player.addListener(listener)
        subtitleTracks = player.currentTracks
        playerReady = player.playbackState == Player.STATE_READY
        player.addAnalyticsListener(videoAnalytics)
        onDispose {
            try {
                val finalPos = player.currentPosition
                val finalDur = player.duration
                if (!config.progressKey.isNullOrBlank() && finalPos > 0L) {
                    com.apix.app.PlaybackProgressStore.save(
                        context, config.progressKey!!, config.title, finalPos, finalDur, config.isMovie,
                    )
                }
            } catch (_: Throwable) {}
            player.removeListener(listener)
            player.removeAnalyticsListener(videoAnalytics)
            externalAudioPlayer.release()
            player.stop()
            player.clearMediaItems()
            player.release()
        }
    }

    LaunchedEffect(player, config.progressKey, config.title, config.isLive, config.isMovie) {
        var lastPersistedAt = 0L
        while (true) {
            currentPosition = player.currentPosition
            duration = player.duration.coerceAtLeast(0)
            bufferedPosition = player.bufferedPosition.coerceAtLeast(0)
            val now = android.os.SystemClock.elapsedRealtime()
            if (!config.isLive && !config.progressKey.isNullOrBlank() && currentPosition > 0L && now - lastPersistedAt >= 5000L) {
                com.apix.app.PlaybackProgressStore.save(
                    context, config.progressKey!!, config.title, currentPosition, duration, config.isMovie,
                )
                lastPersistedAt = now
            }
            delay(500)
        }
    }

    LaunchedEffect(showControls, controlsResetKey, config.url, themeSurfaceOpen) {
        if (showControls) {
            if (themeSurfaceOpen) return@LaunchedEffect
            delay(com.apix.app.theme.ApixSkin.playerAutoHideMs ?: if (playerThemeActive) 4000L else 2000L)
            showControls = false
        }
        val window = activity?.window
        if (window != null && !showControls) {
            try {
                val controller = androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
                controller.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            } catch (_: Throwable) {}
        }
    }

    LaunchedEffect(showControls) {
        if (showControls && isTv && !playerThemeActive) {
            delay(100)
            try { pipFocusRequester.requestFocus() } catch (_: Exception) {}
        }
    }

    // iOS-style volume / brightness: touch strips on phones, remote keys on TV.
    val levelState = rememberPlayerLevelState(context, activity)
    val levelScope = rememberCoroutineScope()
    val levelAccent = remember { playerLevelAccent(com.apix.app.theme.AndroidThemeEngine.activeFor(context, "player.native")) }

    // Real 2K/4K test while it plays: a device that drops many frames at that size is
    // locked for that tier (stored on the device) and steps down at once, without stopping.
    LaunchedEffect(player) {
        val judge = com.apix.app.player.VideoQualityPolicy.PlaybackJudge(context)
        while (true) {
            delay(2000)
            val counters = runCatching { player.videoDecoderCounters }.getOrNull() ?: continue
            counters.ensureUpdated()
            val h = player.videoFormat?.height ?: 0
            val smooth = player.isPlaying && player.playbackState == Player.STATE_READY
            val lockedTier = judge.sample(h, counters.renderedOutputBufferCount.toLong(), counters.droppedBufferCount.toLong(), 2000L, smooth)
                ?: continue
            val cap = com.apix.app.player.VideoQualityPolicy.deviceCapSize(context)
            trackSelector.setParameters(
                trackSelector.buildUponParameters()
                    .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                    .setMaxVideoSize(cap.first, cap.second)
                    .build()
            )
            // Separate links per quality (movies): move to the best quality this device plays.
            val qualities = resolvedConfig.videoQualities.orEmpty()
            val current = qualities.firstOrNull { it.url == currentServerUrl }
            if (current != null && com.apix.app.player.VideoQualityPolicy.isLocked(context, current.quality, current.name)) {
                val q = com.apix.app.player.VideoQualityPolicy.pickAuto(context, qualities)
                if (q != null && q.url != current.url) {
                    val hMap = q.headers ?: emptyMap()
                    val cfg = resolvedConfig.copy(
                        url = q.url,
                        headers = com.apix.app.data.PlayerHeaders(
                            userAgent = hMap["User-Agent"] ?: resolvedConfig.headers?.userAgent,
                            referer = hMap["Referer"] ?: resolvedConfig.headers?.referer,
                            cookie = hMap["Cookie"] ?: resolvedConfig.headers?.cookie,
                            origin = hMap["Origin"] ?: resolvedConfig.headers?.origin,
                        ),
                        customHeaders = resolvedConfig.customHeaders.orEmpty() + hMap,
                        drm = q.drm ?: resolvedConfig.drm,
                        useLocalProxy = false
                    )
                    resolvedConfig = cfg
                    currentServerUrl = q.url
                    val savePos = player.currentPosition
                    player.setMediaSource(buildMediaSourceWithDrm(context, cfg, cfg.url), savePos)
                    player.prepare()
                    player.playWhenReady = true
                }
            }
            android.widget.Toast.makeText(
                context,
                "جهازك لا يدعم دقة ${lockedTier.label} — تم التحويل لأعلى دقة يدعمها جهازك",
                android.widget.Toast.LENGTH_LONG
            ).show()
        }
    }

    // Themed controls: once they hide, nothing focusable is left, so remote keys never reached
    // this screen and the controls could not come back. This invisible target holds focus
    // while the controls are hidden, so the first key reveals them again.
    val themeKeyCatcher = remember { FocusRequester() }
    LaunchedEffect(showControls, playerThemeActive) {
        if (playerThemeActive && !showControls) {
            delay(60)
            runCatching { themeKeyCatcher.requestFocus() }
        }
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(Color.Black)
                .onPreviewKeyEvent { keyEvent ->
                    if (keyEvent.type == KeyEventType.KeyDown) {
                        val key = keyEvent.nativeKeyEvent?.keyCode ?: 0
                        if (isTv) PlayerLevelState.kindOfKey(key)?.let { kind ->
                            // The system changes the level itself; show the capsule once it has.
                            levelScope.launch { kotlinx.coroutines.delay(90); levelState.fromKey(kind) }
                        }
                        val isDpadKey = key == KeyEvent.KEYCODE_DPAD_UP ||
                                key == KeyEvent.KEYCODE_DPAD_DOWN ||
                                key == KeyEvent.KEYCODE_DPAD_LEFT ||
                                key == KeyEvent.KEYCODE_DPAD_RIGHT ||
                                key == KeyEvent.KEYCODE_DPAD_CENTER ||
                                key == KeyEvent.KEYCODE_ENTER

                        if (isDpadKey) {
                            if (!showControls && playerThemeActive) {
                                // Reveal only; the themed overlay then focuses its main control.
                                showControls = true
                                controlsResetKey = System.currentTimeMillis()
                                return@onPreviewKeyEvent true
                            }
                            if (!showControls) showControls = true
                            controlsResetKey = System.currentTimeMillis()
                        }
                    }
                    false
                }
                .playerLevelGestures(levelState, enabled = !isTv)
                // With a themed overlay the background never takes remote focus (OK would hide the controls).
                .then(if (playerThemeActive) Modifier.focusProperties { canFocus = false } else Modifier)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { showControls = !showControls }
        ) {
            if (playerThemeActive) {
                Box(Modifier.size(1.dp).focusRequester(themeKeyCatcher).focusable())
            }
            Box(Modifier.fillMaxSize().zIndex(50f)) { PlayerLevelIndicator(levelState, levelAccent) }
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        this.player = player
                        useController = false
                        subtitleView?.let { subtitleAppearance.apply(it) }
                        layoutParams = FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        setResizeMode(resizeModes[initialResizeMode])
                    }
                },
                update = { view ->
                    view.player = player
                    view.subtitleView?.let { subtitleAppearance.apply(it) }
                    view.resizeMode = resizeModes[currentResizeMode]
                },
                modifier = Modifier.fillMaxSize()
            )

            externalCues?.let { lines ->
                com.apix.app.player.subtitles.ExternalSubtitleLayer(
                    player = player,
                    lines = lines,
                    delayMs = subtitleDelayMs,
                    appearance = subtitleAppearance,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            // Colour layer only; disabled for everyone when the control panel hides the button.
            if (showHdrButton && hdrOn) {
                com.apix.app.player.HdrColorLayer(Modifier.fillMaxSize())
            }

            resolvedConfig.logoOverlay?.let { logo ->
                if (!logo.url.isNullOrEmpty()) {
                    val alignment = when (logo.position) {
                        "top-left" -> Alignment.TopStart
                        "top-right" -> Alignment.TopEnd
                        "bottom-left" -> Alignment.BottomStart
                        "bottom-right" -> Alignment.BottomEnd
                        else -> Alignment.TopEnd
                    }
                    Box(
                        modifier = Modifier
                            .align(alignment)
                            .padding(
                                start = (logo.offsetX).dp, top = (logo.offsetY).dp,
                                end = (logo.offsetX).dp, bottom = (logo.offsetY).dp
                            )
                    ) {
                        Image(
                            painter = coil.compose.rememberAsyncImagePainter(logo.url),
                            contentDescription = "Logo",
                            modifier = Modifier.size(width = (logo.width ?: 80).dp, height = (logo.height ?: 40).dp),
                            alpha = logo.opacity ?: 1.0f
                        )
                    }
                }
            }

            val skinRing = com.apix.app.theme.ApixSkin.playerBufferingMode
            val ringHiddenByTheme = playerThemeActive && when (skinRing) {
                "hidden" -> true
                "native" -> false
                else -> themeDrawsBuffering && showControls
            }
            if (isBuffering && !ringHiddenByTheme) {
                CircularProgressIndicator(
                    color = com.apix.app.theme.ApixSkin.playerBufferingColor ?: MediumRed, strokeWidth = 3.dp,
                    modifier = Modifier
                        .size(44.dp)
                        .align(Alignment.Center)
                )
            }

            if (showErrorDialog && errorMessage != null) {
                val dismissFocus = remember { FocusRequester() }
                LaunchedEffect(Unit) {
                    runCatching { dismissFocus.requestFocus() }
                }
                AlertDialog(
                    onDismissRequest = { showErrorDialog = false },
                    icon = {
                        Icon(Icons.Default.Info, contentDescription = null, tint = MediumRed, modifier = Modifier.size(32.dp))
                    },
                    title = {
                        Text("تفاصيل الخطأ التقني", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    },
                    text = {
                        Column {
                            Text(
                                text = errorMessage ?: "",
                                color = Color(0xFFE0E0E0),
                                fontSize = 13.sp,
                                lineHeight = 18.sp
                            )
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = "جاري إعادة المحاولة تلقائياً في الخلفية...",
                                color = Color(0xFFFFD54F),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    },
                    confirmButton = {
                        Button(
                            onClick = { showErrorDialog = false },
                            modifier = Modifier.focusRequester(dismissFocus),
                            colors = ButtonDefaults.buttonColors(containerColor = MediumRed)
                        ) {
                            Text("إلغاء / إغلاق", color = Color.White, fontWeight = FontWeight.Bold)
                        }
                    },
                    containerColor = Color(0xFF1E1E1E),
                    tonalElevation = 8.dp
                )
            }

            // Theme engine: an active theme with a player.native screen draws this control layer.
            // Same player, PlayerView, dialogs and drawers; Classic below is untouched.
            val playerTheme = playerThemePkg
            if (playerTheme != null) {
                val hasFallbacksT = !config.fallbackServers.isNullOrEmpty() || !resolvedConfig.fallbackServers.isNullOrEmpty()
                val hasSubsT = !resolvedConfig.subtitles.isNullOrEmpty() || !resolvedConfig.subtitleUrl.isNullOrEmpty() || hasEmbeddedSubtitles
                var themeSpeed by remember { mutableStateOf(1f) }
                val bridge = com.apix.app.theme.PlayerThemeBridge(
                    data = { path ->
                        when (path) {
                            "player.title" -> resolvedConfig.title
                            "player.subtitle" -> episodeNav?.let { "S${it.season} · E${it.episode}" }
                            "player.isPlaying" -> isPlaying
                            "player.isBuffering" -> isBuffering
                            "player.playIcon" -> if (isPlaying) "pause" else "play"
                            "player.playIconIos" -> if (isPlaying) "iosPause" else "iosPlay"
                            "player.position" -> currentPosition
                            "player.duration" -> duration
                            "player.buffered" -> bufferedPosition
                            "player.positionText" -> formatTime(currentPosition)
                            "player.durationText" -> formatTime(duration)
                            "player.remainingText" -> if (duration > 0) "-" + formatTime((duration - currentPosition).coerceAtLeast(0)) else ""
                            "player.progress" -> if (duration > 0) (currentPosition.toFloat() / duration).coerceIn(0f, 1f) else 0f
                            "player.isLive" -> duration <= 0L
                            "player.hasError" -> errorMessage != null
                            "player.errorMessage" -> errorMessage
                            "player.resizeMode" -> when (currentResizeMode) { 1 -> "fill"; 2 -> "zoom"; else -> "fit" }
                            "player.hdrOn" -> hdrOn
                            "player.speed" -> themeSpeed
                            "player.hasEpisodes" -> episodeNav != null
                            "player.hasNextEpisode" -> episodeNav?.next() != null
                            else -> null
                        }
                    },
                    available = { id ->
                        when (id) {
                            "player.back", "player.playPause", "player.seekBy", "player.seekTo", "player.openTrackSelection", "player.setSpeed" -> true
                            "player.openSubtitles" -> hasSubsT
                            "player.openAudioSource" -> !resolvedConfig.audioSources.isNullOrEmpty()
                            "player.openPrimaryServers" -> !resolvedConfig.servers.isNullOrEmpty()
                            "player.openFallbackServers" -> hasFallbacksT
                            "player.openEpisodes" -> episodeNav != null
                            "player.playNextEpisode" -> episodeNav?.next() != null
                            "player.openChannels" -> !config.packageChannels.isNullOrEmpty() && onSwitchChannel != null
                            "player.cycleResizeMode", "player.setResizeMode" -> canChangeResize
                            "player.toggleHdr" -> showHdrButton
                            "player.enterPictureInPicture" -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && activity != null
                            "player.showErrorDetails" -> errorMessage != null
                            else -> false // e.g. player.toggleLock / player.retry: not wired on Android yet → hidden
                        }
                    },
                    invoke = { id, args ->
                        when (id) {
                            "player.back" -> onBack()
                            "player.playPause" -> player.playWhenReady = !player.playWhenReady
                            "player.seekBy" -> (args["ms"] as? Number)?.toLong()?.let { d ->
                                val target = (player.currentPosition + d).coerceAtLeast(0L)
                                player.seekTo(if (duration > 0) target.coerceAtMost(duration) else target)
                            }
                            "player.seekTo" -> (args["ms"] as? Number)?.toLong()?.let { player.seekTo(it.coerceAtLeast(0L)) }
                            "player.openSubtitles" -> showSubtitleDialog = true
                            "player.openTrackSelection" -> showTrackDialog = true
                            "player.openAudioSource" -> showAudioSourceDialog = true
                            "player.openPrimaryServers" -> showServerDialog = true
                            "player.openFallbackServers" -> showFallbackServerDialog = true
                            "player.openEpisodes" -> showEpisodesDrawer = true
                            "player.playNextEpisode" -> episodeNav?.let { nav -> nav.next()?.let { nav.onPlay(it.first, it.second) } }
                            "player.openChannels" -> showChannelsDrawer = true
                            "player.cycleResizeMode" -> currentResizeMode = (currentResizeMode + 1) % resizeModes.size
                            "player.setResizeMode" -> currentResizeMode = when (args["mode"]) { "fill" -> 1; "zoom" -> 2; else -> 0 }
                            "player.setSpeed" -> (args["speed"] as? Number)?.toFloat()?.coerceIn(0.25f, 3f)?.let { themeSpeed = it; player.setPlaybackSpeed(it) }
                            "player.toggleHdr" -> { hdrOn = !hdrOn; playerUiPrefs.edit().putBoolean("hdr_on", hdrOn).apply() }
                            "player.enterPictureInPicture" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && activity != null) {
                                try { activity.enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).build()) } catch (_: Exception) {}
                            }
                            "player.showErrorDetails" -> showErrorDialog = true
                        }
                    },
                    onInteraction = { controlsResetKey = System.currentTimeMillis() },
                )
                AnimatedVisibility(visible = showControls, enter = fadeIn(), exit = fadeOut()) {
                    com.apix.app.theme.ThemedPlayerOverlay(playerTheme, bridge, onSurfacesOpen = { themeSurfaceOpen = it })
                }
            } else {
            AnimatedVisibility(visible = showControls, enter = fadeIn(), exit = fadeOut()) {
                Box(Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.TopCenter)
                            .background(
                                androidx.compose.ui.graphics.Brush.verticalGradient(
                                    listOf(
                                        Color.Black.copy(0.7f),
                                        Color.Transparent
                                    )
                                )
                            )
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
                    ) {
                        PlayerControlButton(icon = BackOutlineIcon, contentDescription = "Back", size = 36, onClick = onBack)
                        Text(text = resolvedConfig.title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 300.dp))
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.BottomCenter)
                            .background(
                                androidx.compose.ui.graphics.Brush.verticalGradient(
                                    listOf(
                                        Color.Transparent,
                                        Color.Black.copy(0.8f)
                                    )
                                )
                            )
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(formatTime(currentPosition), color = Color.White, fontSize = 14.sp, maxLines = 1, modifier = Modifier.padding(end = 8.dp))
                            CinematicProgressBar(
                                position = currentPosition,
                                bufferedPosition = bufferedPosition,
                                duration = duration,
                                onSeek = { player.seekTo(it) },
                                modifier = Modifier
                                    .weight(1f)
                                    .focusable()
                            )
                            Text(formatTime(duration), color = Color.White, fontSize = 14.sp, maxLines = 1, modifier = Modifier.padding(start = 8.dp))
                        }

                        Spacer(Modifier.height(4.dp))

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                PlayerControlButton(icon = RewindOutlineIcon, contentDescription = "Rewind", size = 38, onClick = { player.seekBack() })
                                PlayerControlButton(icon = if (isPlaying) PauseOutlineIcon else PlayOutlineIcon, contentDescription = "Play/Pause", size = 44, onClick = { player.playWhenReady = !player.playWhenReady })
                                PlayerControlButton(icon = ForwardOutlineIcon, contentDescription = "Forward", size = 38, onClick = { player.seekForward() })
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                // Error details: small white control, only while a playback error exists;
                                // shown and hidden together with the rest of the controls.
                                if (errorMessage != null) {
                                    PlayerControlButton(icon = Icons.Default.Info, contentDescription = "معلومات الخطأ", size = 28) { showErrorDialog = true }
                                }
                                if (!resolvedConfig.audioSources.isNullOrEmpty()) {
                                    PlayerControlButton(icon = Icons.Default.Audiotrack, contentDescription = "Audio", size = 32) { showAudioSourceDialog = true }
                                }

                                if (!resolvedConfig.servers.isNullOrEmpty()) {
                                    PlayerControlButton(icon = CastOutlineIcon, contentDescription = "Server", size = 32) { showServerDialog = true }
                                }

                                val hasFallbacks = !config.fallbackServers.isNullOrEmpty() ||
                                                   !resolvedConfig.fallbackServers.isNullOrEmpty()
                                if (showServersButtonEnabled && hasFallbacks || hasFallbacks) {
                                    PlayerControlButton(icon = CellTowerOutlineIcon, contentDescription = "Fallback Servers", size = 32) { showFallbackServerDialog = true }
                                }

                                if (!config.packageChannels.isNullOrEmpty() && onSwitchChannel != null) {
                                    PlayerControlButton(icon = Icons.Default.Tv, contentDescription = "Channels", size = 32) { showChannelsDrawer = true }
                                }

                                if (episodeNav != null) {
                                    PlayerControlButton(icon = Icons.Default.Tv, contentDescription = "Episodes", size = 32) { showEpisodesDrawer = true }
                                }

                                if (!resolvedConfig.subtitles.isNullOrEmpty() || !resolvedConfig.subtitleUrl.isNullOrEmpty() || hasEmbeddedSubtitles) {
                                    PlayerControlButton(icon = Icons.Default.ClosedCaption, contentDescription = "Subtitles", size = 32) { showSubtitleDialog = true }
                                }

                                if (showHdrButton) {
                                    com.apix.app.player.HdrToggleButton(on = hdrOn, size = 32) {
                                        hdrOn = !hdrOn
                                        playerUiPrefs.edit().putBoolean("hdr_on", hdrOn).apply()
                                    }
                                }

                                PlayerControlButton(icon = SettingsOutlineIcon, contentDescription = "Quality", size = 32) { showTrackDialog = true }

                                if (canChangeResize) {
                                    PlayerControlButton(icon = ResizeOutlineIcon, contentDescription = "Resize", size = 32) { currentResizeMode = (currentResizeMode + 1) % resizeModes.size }
                                }

                                PlayerControlButton(icon = PipOutlineIcon, contentDescription = "PiP", size = 32, focusRequester = pipFocusRequester, onClick = {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && activity != null) {
                                        try { activity.enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).build()) } catch (_: Exception) {}
                                    }
                                })
                            }
                        }
                    }
                }
            }

            }

            val navState = episodeNav
            if (showEpisodesDrawer && navState != null) {
                EpisodesDrawer(
                    state = navState,
                    onSelect = { se, ep ->
                        showEpisodesDrawer = false
                        if (se != navState.season || ep != navState.episode) navState.onPlay(se, ep)
                    },
                    onDismiss = { showEpisodesDrawer = false }
                )
            }
            val nextEp = navState?.next()
            if (playbackEnded && navState != null && nextEp != null) {
                LaunchedEffect(Unit) { showControls = false; showEpisodesDrawer = false }
                NextEpisodeOverlay(
                    nextSeason = nextEp.first,
                    nextEpisode = nextEp.second,
                    onPlayNow = { playbackEnded = false; navState.onPlay(nextEp.first, nextEp.second) },
                    onBackToSeries = onBack,
                )
            }

            if (showChannelsDrawer && !config.packageChannels.isNullOrEmpty()) {
                ChannelsDrawer(
                    channels = config.packageChannels!!,
                    currentId = config.currentChannelId,
                    onSelect = { ch ->
                        showChannelsDrawer = false
                        if (ch.id != config.currentChannelId) onSwitchChannel?.invoke(ch)
                    },
                    onDismiss = { showChannelsDrawer = false }
                )
            }

            if (showSubtitleDialog) {
                val externalTracks = resolvedConfig.subtitles ?: listOfNotNull(resolvedConfig.subtitleUrl?.let { SubtitleTrack(it, "ar", "عربي") })
                com.apix.app.player.subtitles.SubtitleDialog(
                    tracks = com.apix.app.player.subtitles.ApixSubtitles.sortArabicFirst((externalTracks + embeddedSubtitleTracks).distinctBy { it.url }),
                    activeUrl = activeSubtitle,
                    appearance = subtitleAppearance,
                    onAppearance = { subtitleAppearance = it; it.save(context) },
                    subtitleDelayMs = subtitleDelayMs,
                    onSubtitleDelayChange = { subtitleDelayMs = it },
                    onSelect = { track ->
                        subtitleChosen = true
                        showSubtitleDialog = false
                        if (track == null || track.url.startsWith("embedded:")) externalCues = null
                        if (track == null) {
                            activeSubtitle = null
                            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
                        } else if (track.url.startsWith("embedded:")) {
                            val parts = track.url.split(":")
                            val group = parts.getOrNull(1)?.toIntOrNull()?.let { subtitleTracks.groups.getOrNull(it) }
                            val index = parts.getOrNull(2)?.toIntOrNull()
                            if (group != null && index != null && index in 0 until group.length) {
                                activeSubtitle = track.url
                                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                                    .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                                    .addOverride(TrackSelectionOverride(group.mediaTrackGroup, listOf(index))).build()
                            }
                        } else subScope.launch {
                            if (!selectExternalSubtitle(track) && track.url in brokenSubtitles) {
                                android.widget.Toast.makeText(context, "هذه الترجمة تالفة من مصدرها، اختر نسخة أخرى", android.widget.Toast.LENGTH_LONG).show()
                            }
                        }
                    },
                    onDismiss = { showSubtitleDialog = false },
                    onAddExternal = { track ->
                        subtitleChosen = true
                        showSubtitleDialog = false
                        subScope.launch {
                            if (selectExternalSubtitle(track)) {
                                android.widget.Toast.makeText(context, "تمت إضافة الترجمة", android.widget.Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                )
            }

            if (showTrackDialog) {
                val movieQualities = resolvedConfig.videoQualities.orEmpty()
                if (movieQualities.isNotEmpty()) {
                    // Frames per quality (read from each HLS manifest), never internet speed.
                    val fpsByUrl = remember(movieQualities) { mutableStateMapOf<String, Float>() }
                    LaunchedEffect(movieQualities) {
                        movieQualities.forEach { q ->
                            val fps = withContext(Dispatchers.IO) {
                                com.apix.app.player.VideoQualityPolicy.probeFrameRate(q.url, q.headers.orEmpty(), q.quality)
                            }
                            if (fps != null && fps > 0f) fpsByUrl[q.url] = fps
                        }
                    }
                    val playingFps = player.videoFormat?.frameRate?.takeIf { it > 0f }
                    val currentIdx = movieQualities.indexOfFirst { it.url == currentServerUrl }.takeIf { it >= 0 } ?: 0
                    val okMapped = listOf(com.apix.app.OkVideoQuality(name = com.apix.app.player.VideoQualityPolicy.autoLabel(context), url = "auto")) +
                        movieQualities.map { com.apix.app.OkVideoQuality(name = if (it.quality >= 2000) "4K (${it.quality}p)" else it.name, url = it.url) }
                    val details = listOf<String?>(null) + movieQualities.map { q ->
                        val fps = fpsByUrl[q.url] ?: if (q.url == currentServerUrl) playingFps else null
                        com.apix.app.player.VideoQualityPolicy.formatFps(fps)
                    }
                    val lockedRows = listOf(false) + movieQualities.map { q ->
                        com.apix.app.player.VideoQualityPolicy.isLocked(context, q.quality, q.name)
                    }
                    val noteRows = listOf<String?>(null) + movieQualities.map { q ->
                        com.apix.app.player.VideoQualityPolicy.tierNote(context, q.quality, q.name)
                    }
                    OkVideoQualityDialog(
                        qualities = okMapped,
                        selectedIndex = if (movieAutoQuality) 0 else currentIdx + 1,
                        details = details,
                        locked = lockedRows,
                        notes = noteRows,
                        onSelect = { pickedIdx ->
                            showTrackDialog = false
                            movieAutoQuality = pickedIdx == 0
                            val idx = if (pickedIdx == 0) com.apix.app.player.VideoQualityPolicy.pickAutoIndex(context, movieQualities) else pickedIdx - 1
                            val q = movieQualities[idx]
                            val hMap = q.headers ?: emptyMap()
                            val updatedHeaders = com.apix.app.data.PlayerHeaders(
                                userAgent = hMap["User-Agent"] ?: resolvedConfig.headers?.userAgent,
                                referer = hMap["Referer"] ?: resolvedConfig.headers?.referer,
                                cookie = hMap["Cookie"] ?: resolvedConfig.headers?.cookie,
                                origin = hMap["Origin"] ?: resolvedConfig.headers?.origin,
                            )
                            val cfg = resolvedConfig.copy(
                                url = q.url,
                                headers = updatedHeaders,
                                customHeaders = resolvedConfig.customHeaders.orEmpty() + hMap,
                                drm = q.drm ?: resolvedConfig.drm,
                                useLocalProxy = false
                            )
                            resolvedConfig = cfg
                            currentServerUrl = q.url
                            val savePos = player.currentPosition
                            val mediaSource = buildMediaSourceWithDrm(context, cfg, cfg.url)
                            player.setMediaSource(mediaSource, savePos)
                            player.prepare()
                            player.playWhenReady = true
                        },
                        onDismiss = { showTrackDialog = false }
                    )
                } else if (okVideoQualities.isNotEmpty()) {
                    OkVideoQualityDialog(
                        qualities = okVideoQualities,
                        selectedIndex = currentOkQualityIndex,
                        onSelect = { idx ->
                            currentOkQualityIndex = idx
                            showTrackDialog = false
                            val q = okVideoQualities[idx]
                            val cfg = resolvedConfig.copy(url = q.url, drm = null, useLocalProxy = false)
                            resolvedConfig = cfg
                            currentServerUrl = q.url
                            loadStreamAsMp4(q.url)
                        },
                        onDismiss = { showTrackDialog = false }
                    )
                } else {
                    TrackSelectionDialog(player = player, trackSelector = trackSelector, onDismiss = { showTrackDialog = false })
                }
            }
            if (showServerDialog && !resolvedConfig.servers.isNullOrEmpty()) {
                ServerSelectionDialog(
                    servers = resolvedConfig.servers!!,
                    currentUrl = currentServerUrl,
                    onSelect = { server ->
                        showServerDialog = false
                        currentServerUrl = server.url ?: return@ServerSelectionDialog
                        currentFallbackIndex = -1 
                        kotlinx.coroutines.MainScope().launch { loadStream(server.url!!, resolvedConfig) }
                    },
                    onDismiss = { showServerDialog = false }
                )
            }
            if (showAudioSourceDialog && !resolvedConfig.audioSources.isNullOrEmpty()) {
                AudioSourceDialog(
                    sources = resolvedConfig.audioSources!!,
                    onSelect = { source ->
                        showAudioSourceDialog = false
                        val audioUrl = source.url ?: return@AudioSourceDialog
                        kotlinx.coroutines.MainScope().launch {
                            try {
                                player.volume = 0f
                                externalAudioPlayer.stop()
                                externalAudioPlayer.clearMediaItems()
                                val audioConfig = resolvedConfig.copy(url = audioUrl, drm = null, subtitleUrl = null)
                                externalAudioPlayer.setMediaSource(buildMediaSourceWithDrm(context, audioConfig, audioUrl))
                                externalAudioPlayer.prepare()
                                externalAudioPlayer.playWhenReady = player.playWhenReady
                                externalAudioPlayer.playbackParameters = PlaybackParameters(externalAudioSpeed)
                            } catch (e: Exception) { Log.e("PlayerScreen", "External audio failed", e) }
                        }
                    },
                    onOpenSpeedSettings = { showAudioSourceDialog = false; showAudioSpeedDialog = true },
                    onDismiss = { showAudioSourceDialog = false }
                )
            }
            if (showAudioSpeedDialog) {
                AudioSpeedDialog(
                    currentSpeed = externalAudioSpeed,
                    onSpeedChange = { speed ->
                        externalAudioSpeed = speed
                        try {
                            externalAudioPlayer.playbackParameters = PlaybackParameters(speed)
                        } catch (_: Exception) {}
                    },
                    onDismiss = { showAudioSpeedDialog = false }
                )
            }
            val fallbackList = resolvedConfig.fallbackServers?.takeIf { it.isNotEmpty() }
                ?: config.fallbackServers?.takeIf { it.isNotEmpty() }
            if (showFallbackServerDialog && fallbackList != null) {
                FallbackServerSelectionDialog(
                    servers = fallbackList,
                    currentUrl = currentServerUrl,
                    primaryUrl = config.url,
                    onSelectPrimary = {
                        showFallbackServerDialog = false
                        currentFallbackIndex = -1
                        retryCountSameServer = 0
                        currentServerUrl = config.url
                        resolvedConfig = config
                        kotlinx.coroutines.MainScope().launch { loadStream(config.url, config) }
                    },
                    onSelect = { idx, fb ->
                        showFallbackServerDialog = false
                        retryCountSameServer = 0
                        currentFallbackIndex = idx
                        val u = fb.url ?: return@FallbackServerSelectionDialog
                        val merged = mergeFallbackConfig(resolvedConfig, fb).copy(
                            fallbackServers = resolvedConfig.fallbackServers
                        )
                        // Cross-engine: play this server on the Hybrid/Shaka engine instead.
                        if (engineForPlayerType(fb.playerType) == ENGINE_HYBRID && onSwitchEngine != null) {
                            kotlinx.coroutines.MainScope().launch { onSwitchEngine.invoke(merged, ENGINE_HYBRID) }
                            return@FallbackServerSelectionDialog
                        }
                        resolvedConfig = merged
                        currentServerUrl = u
                        kotlinx.coroutines.MainScope().launch { loadStream(u, merged) }
                    },
                    onDismiss = { showFallbackServerDialog = false }
                )
            }
        }
    }
}

// ===== Fallback Server Selection Dialog =====
@Composable
fun FallbackServerSelectionDialog(
    servers: List<com.apix.app.data.FallbackServer>,
    currentUrl: String,
    primaryUrl: String,
    onSelectPrimary: () -> Unit,
    onSelect: (Int, com.apix.app.data.FallbackServer) -> Unit,
    onDismiss: () -> Unit
) {
    val isTv = isSystemInTvMode()
    // Two levels: main sources, then the servers of the opened source. Back closes the level.
    var openGroup by remember { mutableStateOf<String?>(null) }
    Dialog(onDismissRequest = { if (openGroup != null) openGroup = null else onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(modifier = Modifier
            .fillMaxWidth(0.5f)
            .fillMaxHeight(if (isTv) 0.6f else 0.85f)
            .clip(SkinDlg.panelShape)
            .background(SkinDlg.panel)
            .border(if (isTv) 2.dp else 0.dp, SkinDlg.border, SkinDlg.panelShape)) {
            Column(Modifier.fillMaxSize()) {
                Text(openGroup ?: "اختر السيرفر", color = Gold, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(16.dp))
                HorizontalDivider(color = SkinDlg.divider)
                if (com.apix.app.player.ServerMenu.hasGroups(servers)) {
                    GroupedServerList(
                        servers = servers, currentUrl = currentUrl, primaryUrl = primaryUrl, isTv = isTv,
                        openGroup = openGroup, onOpenGroup = { openGroup = it },
                        onSelectPrimary = onSelectPrimary, onSelect = onSelect,
                        modifier = Modifier.weight(1f).padding(8.dp),
                    )
                } else
                LazyColumn(
                    Modifier
                        .weight(1f)
                        .padding(8.dp)) {
                    if (servers.none { it.url == primaryUrl || it.qualities.orEmpty().any { q -> q.url == primaryUrl } }) item {
                        val interactionSource = remember { MutableInteractionSource() }
                        val isFocused by interactionSource.collectIsFocusedAsState()
                        val isActive = currentUrl == primaryUrl
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp)
                                .clip(SkinDlg.rowShape)
                                .background(if (isTv && isFocused) SkinDlg.rowFocus else if (isActive) SkinDlg.rowActive else Color.Transparent)
                                .then(if (isTv && isFocused) Modifier.border(2.dp, SkinDlg.focusBorder, SkinDlg.rowShape) else Modifier)
                                .clickable(interactionSource = interactionSource, indication = null) { onSelectPrimary() }
                                .focusable(interactionSource = interactionSource)
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("السيرفر الأساسي", color = if (isActive || isFocused) Gold else SkinDlg.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            if (isActive) Icon(Icons.Default.CheckCircle, null, tint = Gold, modifier = Modifier.size(18.dp))
                        }
                    }
                    itemsIndexed(servers) { idx, server ->
                        val interactionSource = remember { MutableInteractionSource() }
                        val isFocused by interactionSource.collectIsFocusedAsState()
                        val isActive = server.url == currentUrl || server.qualities.orEmpty().any { it.url == currentUrl }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp)
                                .clip(SkinDlg.rowShape)
                                .background(if (isTv && isFocused) SkinDlg.rowFocus else if (isActive) SkinDlg.rowActive else Color.Transparent)
                                .then(if (isTv && isFocused) Modifier.border(2.dp, SkinDlg.focusBorder, SkinDlg.rowShape) else Modifier)
                                .clickable(interactionSource = interactionSource, indication = null) { onSelect(idx, server) }
                                .focusable(interactionSource = interactionSource)
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(server.name ?: "سيرفر بديل ${idx + 1}", color = if (isActive || isFocused) Gold else SkinDlg.text, fontSize = 14.sp)
                            if (isActive) Icon(Icons.Default.CheckCircle, null, tint = Gold, modifier = Modifier.size(18.dp))
                        }
                    }
                }
                HorizontalDivider(color = SkinDlg.divider)
                Box(Modifier
                    .fillMaxWidth()
                    .clickable { onDismiss() }
                    .padding(12.dp), contentAlignment = Alignment.Center) {
                    Text("إغلاق", color = Gold, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun ServerMenuRow(
    title: String,
    subtitle: String? = null,
    active: Boolean,
    isTv: Boolean,
    chevron: Boolean = false,
    back: Boolean = false,
    focusRequester: FocusRequester? = null,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .clip(SkinDlg.rowShape)
            .background(if (isTv && isFocused) SkinDlg.rowFocus else if (active) SkinDlg.rowActive else Color.Transparent)
            .then(if (isTv && isFocused) Modifier.border(2.dp, SkinDlg.focusBorder, SkinDlg.rowShape) else Modifier)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .clickable(interactionSource = interactionSource, indication = null) { onClick() }
            .focusable(interactionSource = interactionSource)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                if (back) "‹ رجوع" else title,
                color = if (active || isFocused) Gold else SkinDlg.text, fontSize = 14.sp,
                fontWeight = if (chevron || active) FontWeight.Bold else FontWeight.Normal,
            )
            if (!subtitle.isNullOrBlank()) Text(subtitle, color = SkinDlg.subText, fontSize = 11.sp)
        }
        when {
            active -> Icon(Icons.Default.CheckCircle, null, tint = Gold, modifier = Modifier.size(18.dp))
            chevron -> Text("›", color = SkinDlg.subText, fontSize = 20.sp)
        }
    }
}

/** «مصدر رئيسي 1…4» first; opening one lists its servers («سيرفر متعدد 1»، «سيرفر 1080»…). */
@Composable
private fun GroupedServerList(
    servers: List<com.apix.app.data.FallbackServer>,
    currentUrl: String,
    primaryUrl: String,
    isTv: Boolean,
    openGroup: String?,
    onOpenGroup: (String?) -> Unit,
    onSelectPrimary: () -> Unit,
    onSelect: (Int, com.apix.app.data.FallbackServer) -> Unit,
    modifier: Modifier = Modifier,
) {
    fun isActive(s: com.apix.app.data.FallbackServer) = s.url == currentUrl || s.qualities.orEmpty().any { it.url == currentUrl }
    val rows = remember(servers) { com.apix.app.player.ServerMenu.rows(servers) }
    val firstFocus = remember(openGroup) { FocusRequester() }
    LaunchedEffect(openGroup) { if (isTv) runCatching { firstFocus.requestFocus() } }
    val group = rows.filterIsInstance<com.apix.app.player.ServerMenu.Row.Group>().firstOrNull { it.name == openGroup }
    LazyColumn(modifier) {
        if (group == null) {
            if (servers.none { it.url == primaryUrl || it.qualities.orEmpty().any { q -> q.url == primaryUrl } }) item {
                ServerMenuRow("السيرفر الأساسي", active = currentUrl == primaryUrl, isTv = isTv, onClick = onSelectPrimary)
            }
            itemsIndexed(rows) { pos, row ->
                val fr = if (pos == 0) firstFocus else null
                when (row) {
                    is com.apix.app.player.ServerMenu.Row.Group -> {
                        val count = row.indices.size
                        ServerMenuRow(
                            row.name,
                            subtitle = if (count == 1) "سيرفر واحد" else if (count == 2) "سيرفران" else "$count سيرفرات",
                            active = row.indices.any { isActive(servers[it]) }, isTv = isTv, chevron = true,
                            focusRequester = fr, onClick = { onOpenGroup(row.name) },
                        )
                    }
                    is com.apix.app.player.ServerMenu.Row.Single -> {
                        val s = servers[row.index]
                        ServerMenuRow(s.name ?: "سيرفر بديل ${row.index + 1}", active = isActive(s), isTv = isTv,
                            focusRequester = fr, onClick = { onSelect(row.index, s) })
                    }
                }
            }
        } else {
            item { ServerMenuRow("", active = false, isTv = isTv, back = true, onClick = { onOpenGroup(null) }) }
            val entries = com.apix.app.player.ServerMenu.entries(servers, group.indices)
            itemsIndexed(entries) { pos, entry ->
                val s = servers[entry.index]
                ServerMenuRow(entry.label, active = isActive(s), isTv = isTv,
                    focusRequester = if (pos == 0) firstFocus else null,
                    onClick = { onSelect(entry.index, s) })
            }
        }
    }
}

// ===== Server Selection Dialog =====
@Composable
fun ServerSelectionDialog(servers: List<com.apix.app.data.Server>, currentUrl: String, onSelect: (com.apix.app.data.Server) -> Unit, onDismiss: () -> Unit) {
    val isTv = isSystemInTvMode()
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(modifier = Modifier
            .fillMaxWidth(0.45f)
            .fillMaxHeight(if (isTv) 0.5f else 0.85f)
            .clip(SkinDlg.panelShape)
            .background(SkinDlg.panel)
            .border(if (isTv) 2.dp else 0.dp, SkinDlg.border, SkinDlg.panelShape)) {
            Column(Modifier.fillMaxSize()) {
                Text("اختر السيرفر", color = Gold, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(16.dp))
                HorizontalDivider(color = SkinDlg.divider)
                LazyColumn(
                    Modifier
                        .weight(1f)
                        .padding(8.dp)) {
                    itemsIndexed(servers) { _, server ->
                        val interactionSource = remember { MutableInteractionSource() }
                        val isFocused by interactionSource.collectIsFocusedAsState()
                        val isActive = server.url == currentUrl
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp)
                                .clip(SkinDlg.rowShape)
                                .background(if (isTv && isFocused) SkinDlg.rowFocus else if (isActive) SkinDlg.rowActive else Color.Transparent)
                                .then(if (isTv && isFocused) Modifier.border(2.dp, SkinDlg.focusBorder, SkinDlg.rowShape) else Modifier)
                                .clickable(interactionSource = interactionSource, indication = null) { onSelect(server) }
                                .focusable(interactionSource = interactionSource)
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(server.name ?: "Server", color = if (isActive || isFocused) Gold else SkinDlg.text, fontSize = 14.sp)
                            if (isActive) Icon(Icons.Default.CheckCircle, null, tint = Gold, modifier = Modifier.size(18.dp))
                        }
                    }
                }
                HorizontalDivider(color = SkinDlg.divider)
                Box(Modifier
                    .fillMaxWidth()
                    .clickable { onDismiss() }
                    .padding(12.dp), contentAlignment = Alignment.Center) { Text("إغلاق", color = Gold, fontSize = 14.sp, fontWeight = FontWeight.Bold) }
            }
        }
    }
}

// ===== Audio Source Dialog =====
@Composable
fun AudioSourceDialog(
    sources: List<com.apix.app.data.AudioSource>,
    onSelect: (com.apix.app.data.AudioSource) -> Unit,
    onOpenSpeedSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    val isTv = isSystemInTvMode()
    var selectedTab by remember { mutableStateOf(0) }
    val tabs = listOf("مصدر صوت", "إعدادات")

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(modifier = Modifier
            .fillMaxWidth(0.45f)
            .fillMaxHeight(if (isTv) 0.55f else 0.85f)
            .clip(SkinDlg.panelShape)
            .background(SkinDlg.panel)
            .border(if (isTv) 2.dp else 0.dp, SkinDlg.border, SkinDlg.panelShape)) {
            Column(Modifier.fillMaxSize()) {

                // ── تبويبات مماثلة لقائمة الجودة ──
                Row(modifier = Modifier
                    .fillMaxWidth()
                    .background(SkinDlg.header)
                    .padding(top = 8.dp)) {
                    tabs.forEachIndexed { index, title ->
                        val isActive = selectedTab == index
                        val tabInteraction = remember { MutableInteractionSource() }
                        val tabFocused by tabInteraction.collectIsFocusedAsState()
                        Column(modifier = Modifier
                            .weight(1f)
                            .clickable(interactionSource = tabInteraction, indication = null) {
                                if (index == 1) onOpenSpeedSettings() else selectedTab = index
                            }
                            .focusable(interactionSource = tabInteraction)
                            .then(if (tabFocused) Modifier.border(2.dp, Gold, RoundedCornerShape(4.dp)) else Modifier)
                            .padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(text = title, color = if (isActive) Gold else SkinDlg.subText, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            if (isActive) { Spacer(Modifier.height(6.dp)); Box(Modifier.width(32.dp).height(2.dp).background(Gold, RoundedCornerShape(1.dp))) }
                        }
                    }
                }
                HorizontalDivider(color = SkinDlg.divider)

                LazyColumn(
                    Modifier
                        .weight(1f)
                        .padding(8.dp)) {
                    itemsIndexed(sources) { _, source ->
                        val interactionSource = remember { MutableInteractionSource() }
                        val isFocused by interactionSource.collectIsFocusedAsState()
                        Row(modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp)
                            .clip(SkinDlg.rowShape)
                            .background(if (isTv && isFocused) SkinDlg.rowFocus else Color.Transparent)
                            .then(if (isTv && isFocused) Modifier.border(2.dp, SkinDlg.focusBorder, SkinDlg.rowShape) else Modifier)
                            .clickable(interactionSource = interactionSource, indication = null) { onSelect(source) }
                            .focusable(interactionSource = interactionSource)
                            .padding(horizontal = 14.dp, vertical = 12.dp)) {
                            Icon(Icons.Default.Audiotrack, null, tint = Gold, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(12.dp))
                            Text(source.name ?: "Audio", color = SkinDlg.text, fontSize = 14.sp)
                        }
                    }
                }
                HorizontalDivider(color = SkinDlg.divider)
                Box(Modifier
                    .fillMaxWidth()
                    .clickable { onDismiss() }
                    .padding(12.dp), contentAlignment = Alignment.Center) { Text("إغلاق", color = Gold, fontSize = 14.sp, fontWeight = FontWeight.Bold) }
            }
        }
    }
}

// ===== Audio Speed Settings Dialog =====
@kotlin.OptIn(ExperimentalLayoutApi::class)
@Composable
fun AudioSpeedDialog(
    currentSpeed: Float,
    onSpeedChange: (Float) -> Unit,
    onDismiss: () -> Unit
) {
    val isTv = isSystemInTvMode()
    val minSpeed = 0.25f
    val maxSpeed = 3.0f
    val stepSize = 0.05f
    var sliderValue by remember { mutableStateOf(currentSpeed.coerceIn(minSpeed, maxSpeed)) }

    fun applySpeed(v: Float) {
        val clamped = (kotlin.math.round(v / stepSize) * stepSize).coerceIn(minSpeed, maxSpeed)
        sliderValue = clamped
        onSpeedChange(clamped)
    }

    val sliderFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { try { sliderFocus.requestFocus() } catch (_: Throwable) {} }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(modifier = Modifier
            .fillMaxWidth(if (isTv) 0.5f else 0.7f)
            .clip(SkinDlg.panelShape)
            .background(SkinDlg.panel)
            .border(if (isTv) 2.dp else 0.dp, SkinDlg.border, SkinDlg.panelShape)) {
            Column(Modifier.fillMaxWidth()) {
                Text(
                    "سرعة مصدر الصوت",
                    color = Gold, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(16.dp)
                )
                HorizontalDivider(color = SkinDlg.divider)

                Column(Modifier.fillMaxWidth().padding(20.dp)) {
                    // القيمة الحالية بشكل كبير وواضح
                    Text(
                        "${String.format("%.2f", sliderValue)}x",
                        color = SkinDlg.text, fontSize = 26.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )

                    Spacer(Modifier.height(20.dp))

                    // ── شريط السحب الدقيق + دعم الريموت (يمين/يسار) ──
                    Slider(
                        value = sliderValue,
                        onValueChange = { applySpeed(it) },
                        valueRange = minSpeed..maxSpeed,
                        steps = ((maxSpeed - minSpeed) / stepSize).toInt() - 1,
                        colors = SliderDefaults.colors(
                            thumbColor = Gold,
                            activeTrackColor = Gold,
                            inactiveTrackColor = Color(0x44FFFFFF)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(sliderFocus)
                            .focusable()
                            .onPreviewKeyEvent { ev ->
                                if (ev.type == KeyEventType.KeyDown) {
                                    when (ev.nativeKeyEvent?.keyCode) {
                                        KeyEvent.KEYCODE_DPAD_RIGHT -> { applySpeed(sliderValue + stepSize); true }
                                        KeyEvent.KEYCODE_DPAD_LEFT -> { applySpeed(sliderValue - stepSize); true }
                                        KeyEvent.KEYCODE_DPAD_CENTER,
                                        KeyEvent.KEYCODE_ENTER -> { applySpeed(1.0f); true }
                                        else -> false
                                    }
                                } else false
                            }
                    )

                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("${minSpeed}x", color = SkinDlg.subText, fontSize = 11.sp)
                        if (isTv) Text("◀ الريموت يغيّر السرعة ▶", color = Color(0xFF666666), fontSize = 10.sp)
                        Text("${maxSpeed}x", color = SkinDlg.subText, fontSize = 11.sp)
                    }

                    Spacer(Modifier.height(20.dp))

                    // إعادة الضبط الطبيعي
                    val resetInteraction = remember { MutableInteractionSource() }
                    val resetFocused by resetInteraction.collectIsFocusedAsState()
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(SkinDlg.rowShape)
                            .then(
                                if (isTv && resetFocused) Modifier.border(2.dp, SkinDlg.focusBorder, SkinDlg.rowShape)
                                else Modifier
                            )
                            .clickable(interactionSource = resetInteraction, indication = null) {
                                applySpeed(1.0f)
                            }
                            .focusable(interactionSource = resetInteraction)
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("إعادة الضبط الطبيعي (1x)", color = SkinDlg.subText, fontSize = 13.sp)
                    }
                }

                HorizontalDivider(color = SkinDlg.divider)
                val closeInteraction = remember { MutableInteractionSource() }
                val closeFocused by closeInteraction.collectIsFocusedAsState()
                Box(Modifier
                    .fillMaxWidth()
                    .then(if (isTv && closeFocused) Modifier.border(1.5.dp, Gold, RoundedCornerShape(4.dp)) else Modifier)
                    .clickable(interactionSource = closeInteraction, indication = null) { onDismiss() }
                    .focusable(interactionSource = closeInteraction)
                    .padding(12.dp), contentAlignment = Alignment.Center) {
                    Text("إغلاق", color = Gold, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

// ===== Track Selection Dialog =====
@OptIn(UnstableApi::class)
@Composable
fun TrackSelectionDialog(player: ExoPlayer, trackSelector: DefaultTrackSelector, onDismiss: () -> Unit) {
    val isTv = isSystemInTvMode()
    var selectedTab by remember { mutableStateOf(0) }
    val tabs = listOf("الجودة", "الصوت")

    val dialogContext = LocalContext.current
    val videoTracks = remember(player.currentTracks) {
        val autoTrack = TrackInfo(com.apix.app.player.VideoQualityPolicy.autoLabel(dialogContext), -1, -1, true)
        val qualityTracks = mutableListOf<Triple<TrackInfo, Int, Int>>()
        try {
            player.currentTracks.groups.forEachIndexed { groupIndex, group ->
                if (group.type == C.TRACK_TYPE_VIDEO) {
                    for (i in 0 until group.length) {
                        val format = group.getTrackFormat(i)
                        val label = getTrackLabel(format)
                        qualityTracks.add(
                            Triple(
                                TrackInfo(label, groupIndex, i, group.isTrackSelected(i), format.height),
                                format.height,
                                format.bitrate
                            )
                        )
                    }
                }
            }
        } catch (_: Exception) {}
        // ترتيب من الأعلى للأسفل: حسب الدقة أولاً، ثم البتريت كمعيار ثانٍ
        val sorted = qualityTracks
            .sortedWith(
                compareByDescending<Triple<TrackInfo, Int, Int>> { it.second }
                    .thenByDescending { it.third }
            )
            // HLS may expose several codecs/bitrates at the same resolution. Keep
            // one selectable entry per actual height; Auto remains adaptive.
            .distinctBy { if (it.second > 0) it.second else it.first.label.lowercase() }
            .map { it.first }
        // Auto stays selected unless the user pinned one quality (an override exists).
        val pinned = player.trackSelectionParameters.overrides.keys.any { it.type == C.TRACK_TYPE_VIDEO }
        val auto = autoTrack.copy(isSelected = !pinned)
        mutableListOf(auto).apply { addAll(if (pinned) sorted else sorted.map { it.copy(isSelected = false) }) }
    }

    val audioTracks = remember(player.currentTracks) {
        val tracks = mutableListOf<TrackInfo>()
        try {
            player.currentTracks.groups.forEachIndexed { groupIndex, group ->
                if (group.type == C.TRACK_TYPE_AUDIO) {
                    for (i in 0 until group.length) {
                        val format = group.getTrackFormat(i)
                        val lang = format.language ?: "Unknown"
                        val label = format.label ?: lang.uppercase()
                        val bitrate = format.bitrate
                        val displayLabel = if (bitrate > 0) "$label · ${bitrate / 1000}kbps" else label
                        tracks.add(TrackInfo(displayLabel, groupIndex, i, group.isTrackSelected(i)))
                    }
                }
            }
        } catch (_: Exception) {}
        if (tracks.isEmpty()) tracks.add(TrackInfo("افتراضي", -1, -1, true))
        tracks
    }

    var selectedVideoIndex by remember { mutableStateOf(videoTracks.indexOfFirst { it.isSelected }.coerceAtLeast(0)) }
    var selectedAudioIndex by remember { mutableStateOf(audioTracks.indexOfFirst { it.isSelected }.coerceAtLeast(0)) }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        // On some Xiaomi/MIUI devices the system navigation bar re-appears when a
        // dialog window opens and never hides again. Re-apply immersive to THIS
        // dialog's own window and auto-hide the bars after 3 seconds.
        val dialogView = androidx.compose.ui.platform.LocalView.current
        LaunchedEffect(Unit) {
            val win = (dialogView.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
            if (win != null) {
                try {
                    androidx.core.view.WindowCompat.setDecorFitsSystemWindows(win, false)
                    val controller = androidx.core.view.WindowCompat.getInsetsController(win, win.decorView)
                    controller.systemBarsBehavior =
                        androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    kotlinx.coroutines.delay(3000)
                    controller.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
                } catch (_: Throwable) {}
            }
        }
        Box(modifier = Modifier
            .fillMaxWidth(0.45f)
            .fillMaxHeight(if (isTv) 0.65f else 0.85f)
            .clip(SkinDlg.panelShape)
            .background(SkinDlg.panel)
            .border(if (isTv) 2.dp else 0.dp, SkinDlg.border, SkinDlg.panelShape)) {
            Column(Modifier.fillMaxSize()) {
                Row(modifier = Modifier
                    .fillMaxWidth()
                    .background(SkinDlg.header)
                    .padding(top = 8.dp)) {
                    tabs.forEachIndexed { index, title ->
                        val isActive = selectedTab == index
                        val tabInteraction = remember { MutableInteractionSource() }
                        val tabFocused by tabInteraction.collectIsFocusedAsState()
                        Column(modifier = Modifier
                            .weight(1f)
                            .clickable(interactionSource = tabInteraction, indication = null) { selectedTab = index }
                            .focusable(interactionSource = tabInteraction)
                            .then(if (tabFocused) Modifier.border(2.dp, Gold, RoundedCornerShape(4.dp)) else Modifier)
                            .padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(text = title, color = if (isActive) Gold else SkinDlg.subText, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            if (isActive) { Spacer(Modifier.height(6.dp)); Box(Modifier.width(32.dp).height(2.dp).background(Gold, RoundedCornerShape(1.dp))) }
                        }
                    }
                }
                HorizontalDivider(color = SkinDlg.divider, thickness = 1.dp)
                
                val currentTracks = if (selectedTab == 0) videoTracks else audioTracks
                val currentSelected = if (selectedTab == 0) selectedVideoIndex else selectedAudioIndex
                
                LazyColumn(modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp)) {
                    itemsIndexed(currentTracks) { index, track ->
                        val itemInteraction = remember { MutableInteractionSource() }
                        val itemFocused by itemInteraction.collectIsFocusedAsState()
                        val isItemSelected = index == currentSelected
                        // 2K/4K rows: real device verdict; unsupported ones are locked.
                        val tierNote = if (selectedTab == 0 && track.groupIndex >= 0)
                            com.apix.app.player.VideoQualityPolicy.tierNote(dialogContext, track.height, track.label) else null
                        val rowLocked = selectedTab == 0 && track.groupIndex >= 0 &&
                            com.apix.app.player.VideoQualityPolicy.isLocked(dialogContext, track.height, track.label)
                        Row(modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp)
                            .alpha(if (rowLocked) 0.55f else 1f)
                            .clip(SkinDlg.rowShape)
                            .background(
                                when {
                                    isTv && itemFocused -> SkinDlg.rowFocus
                                    isItemSelected -> SkinDlg.rowActive
                                    itemFocused -> SkinDlg.chip
                                    else -> Color.Transparent
                                }
                            )
                            .then(if (isTv && itemFocused) Modifier.border(1.5.dp, SkinDlg.text, SkinDlg.rowShape) else Modifier)
                            .clickable(interactionSource = itemInteraction, indication = null) {
                                if (rowLocked) {
                                    android.widget.Toast.makeText(dialogContext, com.apix.app.player.VideoQualityPolicy.LOCKED_NOTE, android.widget.Toast.LENGTH_SHORT).show()
                                    return@clickable
                                }
                                try {
                                    if (selectedTab == 0) {
                                        selectedVideoIndex = index
                                        applyVideoTrackSafe(trackSelector, track, player)
                                    } else {
                                        selectedAudioIndex = index
                                        applyAudioTrackSafe(trackSelector, track, player)
                                    }
                                } catch (_: Exception) {}
                            }
                            .focusable(interactionSource = itemInteraction)
                            .padding(horizontal = 14.dp, vertical = 12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(text = track.label, color = if (isItemSelected || (isTv && itemFocused)) Gold else SkinDlg.text, fontSize = 13.sp, fontWeight = if (isItemSelected) FontWeight.Bold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (tierNote != null) {
                                    Text(text = tierNote, color = if (rowLocked) Gold else SkinDlg.subText, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                            if (rowLocked) { Icon(Icons.Default.Lock, contentDescription = com.apix.app.player.VideoQualityPolicy.LOCKED_NOTE, tint = Gold, modifier = Modifier.size(18.dp)) }
                            else if (isItemSelected) { Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Gold, modifier = Modifier.size(18.dp)) }
                        }
                    }
                }

                HorizontalDivider(color = SkinDlg.divider, thickness = 1.dp)
                val closeInteraction = remember { MutableInteractionSource() }
                val closeFocused by closeInteraction.collectIsFocusedAsState()
                Box(modifier = Modifier
                    .fillMaxWidth()
                    .then(if (closeFocused) Modifier.border(1.5.dp, Gold, RoundedCornerShape(4.dp)) else Modifier)
                    .clickable(interactionSource = closeInteraction, indication = null) { onDismiss() }
                    .focusable(interactionSource = closeInteraction)
                    .padding(12.dp), contentAlignment = Alignment.Center) { Text("إغلاق", color = Gold, fontSize = 14.sp, fontWeight = FontWeight.Bold) }
            }
        }
    }
}

data class TrackInfo(val label: String, val groupIndex: Int, val trackIndex: Int, val isSelected: Boolean, val height: Int = 0)

@OptIn(UnstableApi::class)
private fun applyVideoTrackSafe(trackSelector: DefaultTrackSelector, track: TrackInfo, player: ExoPlayer) {
    try {
        if (track.groupIndex == -1) {
            val cap = com.apix.app.player.VideoQualityPolicy.cachedCapSize()
            trackSelector.setParameters(
                trackSelector.buildUponParameters()
                    .setMaxVideoSize(cap.first, cap.second)
                    .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                    .build()
            )
            return
        }
        val trackGroup = player.currentTracks.groups[track.groupIndex].mediaTrackGroup
        val override = TrackSelectionOverride(trackGroup, listOf(track.trackIndex))
        
        trackSelector.setParameters(
            trackSelector.buildUponParameters()
                .clearVideoSizeConstraints()
                .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                .addOverride(override)
                .build()
        )
    } catch (e: Exception) { Log.e("PlayerScreen", "Error applying video track", e) }
}

@OptIn(UnstableApi::class)
private fun applyAudioTrackSafe(trackSelector: DefaultTrackSelector, track: TrackInfo, player: ExoPlayer) {
    try {
        if (track.groupIndex == -1) {
            trackSelector.setParameters(
                trackSelector.buildUponParameters()
                    .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                    .build()
            )
            return
        }
        val trackGroup = player.currentTracks.groups[track.groupIndex].mediaTrackGroup
        val override = TrackSelectionOverride(trackGroup, listOf(track.trackIndex))
        
        trackSelector.setParameters(
            trackSelector.buildUponParameters()
                .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                .addOverride(override)
                .build()
        )
    } catch (e: Exception) { Log.e("PlayerScreen", "Error applying audio track", e) }
}

@Composable
fun PlayerControlButton(icon: ImageVector, contentDescription: String, size: Int = 44, focusRequester: FocusRequester? = null, onClick: () -> Unit) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val isPressed by interactionSource.collectIsPressedAsState()
    val isTv = isSystemInTvMode()
    val isHighlighted = isFocused || isPressed
    val scale by animateFloatAsState(if (isHighlighted) 1.2f else 1f, label = "playerBtnScale")
    Box(modifier = Modifier
        .size(size.dp)
        .scale(scale)
        .then(if (isTv && isFocused) Modifier.border(3.dp, SkinDlg.text, CircleShape) else if (isFocused) Modifier.border(2.dp, Gold, CircleShape) else Modifier)
        .clip(CircleShape)
        .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
        .then(if (focusRequester != null) Modifier.focusRequester(focusRequester).focusable(interactionSource = interactionSource) else Modifier.focusable(interactionSource = interactionSource)), contentAlignment = Alignment.Center) {
        Icon(imageVector = icon, contentDescription = contentDescription, tint = SkinDlg.text, modifier = Modifier.size((size * 0.65f).dp))
    }
}

private fun formatTime(ms: Long): String {
    val totalSeconds = ms / 1000
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) String.format("%d:%02d:%02d", hours, minutes, seconds) else String.format("%02d:%02d", minutes, seconds)
}

// ===== Player utilities =====

@OptIn(UnstableApi::class)
private fun buildDataSourceFactory(
    config: PlayerConfig,
    extraHeaders: Map<String, String> = emptyMap()
): OkHttpDataSource.Factory {
    val transport = com.apix.app.security.SecureNetwork.builder()
        .connectTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
        .readTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
        .followRedirects(true).followSslRedirects(true).build()
    val factory = OkHttpDataSource.Factory(transport)

    val requestHeaders = linkedMapOf<String, String>()
    val fallbackUserAgent = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
    var userAgent = config.headers?.userAgent ?: fallbackUserAgent

    config.headers?.let { headers ->
        headers.referer?.let { requestHeaders["Referer"] = it }
        headers.cookie?.let { requestHeaders["Cookie"] = it }
        headers.origin?.let { requestHeaders["Origin"] = it }
    }
    config.customHeaders?.forEach { (key, value) ->
        if (key.equals("User-Agent", ignoreCase = true)) userAgent = value
        else requestHeaders[key] = value
    }
    // Subtitle endpoints may require a different Origin/Referer/User-Agent than the video.
    extraHeaders.forEach { (key, value) ->
        if (key.equals("User-Agent", ignoreCase = true)) userAgent = value
        else requestHeaders[key] = value
    }

    factory.setUserAgent(userAgent)
    if (requestHeaders.isNotEmpty()) factory.setDefaultRequestProperties(requestHeaders)
    return factory
}

// بناء وإعداد الـ TrackSelector لدعم الـ 4K والـ 120fps على نطاق محرك الميديا بالكامل تلقائياً
@OptIn(UnstableApi::class)
private fun buildOptimalTrackSelector(context: Context): DefaultTrackSelector {
    // Preserve the adaptive-track behavior from the previously working player.
    // 120 is a maximum selection constraint, not a request to render at 120 fps.
    // Auto never climbs to 4K on devices without a 4K hardware decoder (manual 4K stays possible).
    // Real per-device check (decoder performance data + dropped-frame verdicts), stored once.
    val autoMax = com.apix.app.player.VideoQualityPolicy.deviceCapSize(context)
    val params = DefaultTrackSelector.Parameters.Builder(context)
        .setMaxVideoSize(autoMax.first, autoMax.second)
        .setMaxVideoFrameRate(120)
        .setMaxVideoBitrate(Int.MAX_VALUE)
        .setForceHighestSupportedBitrate(false)
        .setAllowVideoMixedMimeTypeAdaptiveness(true)
        .setAllowVideoNonSeamlessAdaptiveness(true)
        .setExceedRendererCapabilitiesIfNecessary(true)
        .build()
    return DefaultTrackSelector(context, params)
}

// استخراج FPS وعرض اسم الدقة بدقة عالية داخل حوار الجودات
@OptIn(UnstableApi::class)
private fun getTrackLabel(format: Format): String {
    val height = format.height
    // Frame rate only (no bitrate/internet speed), e.g. "4K · 24 FPS".
    val fpsText = com.apix.app.player.VideoQualityPolicy.formatFps(format.frameRate.takeIf { it > 0f })

    val quality = when {
        height >= 2160 -> "4K"
        height >= 1440 -> "2K (1440p)"
        height >= 1080 -> "FHD (1080p)"
        height >= 720  -> "HD (720p)"
        height >= 480  -> "SD (480p)"
        height >= 360  -> "360p"
        height > 0     -> "${height}p"
        else           -> "تلقائي"
    }

    return if (fpsText != null) "$quality · $fpsText" else quality
}

@OptIn(UnstableApi::class)
private fun buildMediaSourceWithDrm(
    context: Context,
    config: PlayerConfig,
    streamUrl: String,
    forceHls: Boolean = false,
    subtitleDelayMs: Int = 0
): MediaSource {
    // DefaultDataSource keeps HTTP(S) on OkHttp (headers unchanged) and adds file:// so
    // downloaded movies/episodes play offline in this same player.
    val dataSourceFactory = androidx.media3.datasource.DefaultDataSource.Factory(context, buildDataSourceFactory(config))
    // Use Media3's default extractors. In particular, do not force TS access-unit
    // detection for every stream: it adds CPU-side parsing work and is unnecessary
    // for streams that already carry access-unit delimiters.
    val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory)

    val jsonKeys = resolveClearKeySync(config)
    if (jsonKeys != null) {
        val callback = LocalMediaDrmCallback(jsonKeys.toByteArray(StandardCharsets.UTF_8))
        val drmSessionManager = DefaultDrmSessionManager.Builder()
            .setUuidAndExoMediaDrmProvider(C.CLEARKEY_UUID, FrameworkMediaDrm.DEFAULT_PROVIDER)
            .setMultiSession(false)
            .build(callback)
        mediaSourceFactory.setDrmSessionManagerProvider { drmSessionManager }
    }

    // Restore the older player's default live configuration instead of imposing
    // the new explicit +/-2% speed window on every source.
    val mediaItemBuilder = MediaItem.Builder().setUri(Uri.parse(streamUrl))
    val format = if (forceHls) "hls" else detectStreamFormat(streamUrl)

    val drm = config.drm
    if (drm != null && drm.scheme?.lowercase() == "widevine" && !drm.licenseUrl.isNullOrEmpty()) {
        val drmBuilder = MediaItem.DrmConfiguration.Builder(C.WIDEVINE_UUID)
            .setLicenseUri(drm.licenseUrl)
        config.drmLicenseHeaders?.let { drmBuilder.setLicenseRequestHeaders(it) }
        mediaItemBuilder.setDrmConfiguration(drmBuilder.build())
    }

    val videoSource: MediaSource = if (format == "hls") {
        // Keep the compatibility flag used by streams that start on non-IDR
        // keyframes, but do NOT force DETECT_ACCESS_UNITS on every TS segment.
        // That avoids the extra CPU-side parsing cost implicated in TV stutter.
        val hlsExtractorFactory = DefaultHlsExtractorFactory(
            DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES,
            true
        )
        // The playlist parser first tries the original manifest and sanitizes
        // only when the standard parser rejects it.
        val hlsFactory = HlsMediaSource.Factory(dataSourceFactory)
            .setExtractorFactory(hlsExtractorFactory)
            .setPlaylistParserFactory(SanitizingHlsPlaylistParserFactory())
            .setAllowChunklessPreparation(true)

        if (jsonKeys != null) {
            val callback = LocalMediaDrmCallback(jsonKeys.toByteArray(StandardCharsets.UTF_8))
            val drmSessionManager = DefaultDrmSessionManager.Builder()
                .setUuidAndExoMediaDrmProvider(C.CLEARKEY_UUID, FrameworkMediaDrm.DEFAULT_PROVIDER)
                .setMultiSession(false)
                .build(callback)
            hlsFactory.setDrmSessionManagerProvider { drmSessionManager }
        }
        hlsFactory.createMediaSource(mediaItemBuilder.build())
    } else {
        when (format) {
            "dash" -> mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_MPD)
        }
        mediaSourceFactory.createMediaSource(mediaItemBuilder.build())
    }

    // External subtitles are always loaded as a separate HTTP sidecar source. This supports
    // direct SRT/VTT URLs with per-track headers for both HLS and progressive/DASH video.
    val rawSubUrl = config.subtitleUrl?.takeIf { it.isNotBlank() } ?: return videoSource
    val subtitleTrack = config.subtitles?.firstOrNull { it.url == rawSubUrl }
    val effectiveUri = if (subtitleDelayMs != 0) {
        com.apix.app.player.subtitles.SubtitleShiftHelper.getShiftedSubtitleUri(
            context, rawSubUrl, subtitleTrack?.headers.orEmpty(), subtitleDelayMs
        )
    } else {
        Uri.parse(rawSubUrl)
    }

    val subtitleMime = subtitleTrack?.mimeType?.takeIf { it.isNotBlank() }
        ?: if (rawSubUrl.substringBefore('?').endsWith(".srt", true)) {
            MimeTypes.APPLICATION_SUBRIP
        } else {
            MimeTypes.TEXT_VTT
        }
    val subtitleConfiguration = MediaItem.SubtitleConfiguration.Builder(effectiveUri)
        .setMimeType(subtitleMime)
        .setLanguage(subtitleTrack?.language?.takeIf { it.isNotBlank() } ?: "ar")
        .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
        .build()
    // DefaultDataSource adds file:// (shifted or unpacked subtitles) while HTTP(S) stays on OkHttp.
    // Every subtitle is converted to UTF-8 first (Windows-1256 Arabic, UTF-16, double-encoded
    // files…), otherwise Media3 shows rows of "�" instead of the text.
    val subtitleDataSource = com.apix.app.player.subtitles.Utf8SubtitleDataSource.Factory(
        androidx.media3.datasource.DefaultDataSource.Factory(
            context, buildDataSourceFactory(config, subtitleTrack?.headers.orEmpty())
        ),
        subtitleTrack?.language,
    )
    val subtitleSource = androidx.media3.exoplayer.source.SingleSampleMediaSource.Factory(subtitleDataSource)
        .createMediaSource(subtitleConfiguration, C.TIME_UNSET)

    return androidx.media3.exoplayer.source.MergingMediaSource(videoSource, subtitleSource)
}

private const val MAJED_CSS_HLS_REFERER = "https://player.majedfiles.site"
private const val MAJED_CSS_HLS_USER_AGENT =
    "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/145.0.0.0 Mobile Safari/537.36"

private fun isMajedCssHlsStream(url: String): Boolean {
    val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return false
    return uri.host?.equals("smarter.majedfiles.site", ignoreCase = true) == true &&
        uri.path.orEmpty().endsWith(".css", ignoreCase = true)
}

private fun detectStreamFormat(url: String): String {
    val lower = url.lowercase()
    val pathWithoutQuery = lower.substringBefore("?").substringBefore("#")
    // Downloaded files: decide by extension only (a private path must never match the
    // online provider heuristics below).
    if (lower.startsWith("file://") || lower.startsWith("/")) {
        return if (pathWithoutQuery.endsWith(".m3u8")) "hls" else "progressive"
    }

    return when {
        lower.endsWith("#hls") || lower.contains(".png") ||
            lower.contains(".jpg") || lower.contains(".webp") ||
            lower.contains(".json") || pathWithoutQuery.endsWith(".css") -> "hls"
        pathWithoutQuery.endsWith(".m3u8") || lower.contains(".m3u8") ||
            pathWithoutQuery.endsWith(".txt") || lower.contains(".txt") ||
            lower.contains("master.txt") || lower.contains("/media/") ||
            lower.contains("aniembed") || lower.contains("animeembed") ||
            lower.contains("/hls/") || lower.contains("format=m3u8") -> "hls"
        lower.contains("/playlist") || lower.contains("vixsrc") ||
            lower.contains("rendition=") ||
            (lower.contains("type=video") && lower.contains("token=")) -> "hls"
        // Keep compatibility with providers (including extracted live URLs)
        // that expose an HLS manifest through .html/.htm/.php endpoints.
        pathWithoutQuery.endsWith(".html") || pathWithoutQuery.endsWith(".htm") ||
            pathWithoutQuery.endsWith(".php") || lower.contains(".html") ||
            lower.contains(".htm") || lower.contains(".php") ||
            lower.contains("centerfastai") || lower.contains("/index.") ||
            lower.contains("/hd/") || lower.contains("apiforyourbusiness") ||
            lower.contains("/pages/") -> "hls"
        pathWithoutQuery.endsWith(".mpd") || lower.contains(".mpd") ||
            lower.contains("/dash/") || lower.contains("format=mpd") ||
            lower.contains("/pltv/") || lower.contains("manifest(format=mpd") -> "dash"
        else -> "progressive"
    }
}

private fun resolveClearKeySync(config: PlayerConfig): String? {
    val drm = config.drm ?: return null
    val keyId = drm.keyId
    val key = drm.key

    if (!keyId.isNullOrEmpty() && !key.isNullOrEmpty()) {
        val cleanKid = keyId.replace(Regex("[^a-fA-F0-9]"), "").take(32)
        val cleanKey = key.replace(Regex("[^a-fA-F0-9]"), "").take(32)
        if (cleanKid.length >= 16 && cleanKey.length >= 16) {
            return buildClearKeyJson(cleanKid, cleanKey)
        }
    }
    if (!keyId.isNullOrEmpty() && keyId.contains(":") && !keyId.contains("http")) {
        val parts = keyId.split(":")
        if (parts.size >= 2) {
            val kid = parts[0].replace(Regex("[^a-fA-F0-9]"), "").take(32)
            val k = parts[1].replace(Regex("[^a-fA-F0-9]"), "").take(32)
            if (kid.length >= 16 && k.length >= 16) {
                return buildClearKeyJson(kid, k)
            }
        }
    }
    return null
}

private fun buildClearKeyJson(keyId: String, key: String): String {
    val cleanKid = keyId.replace(Regex("[^a-fA-F0-9]"), "").take(32)
    val cleanKey = key.replace(Regex("[^a-fA-F0-9]"), "").take(32)
    if (cleanKid.length != 32 || cleanKey.length != 32) return ""

    val keyIdB64 = hexToBase64Url(cleanKid)
    val keyB64 = hexToBase64Url(cleanKey)

    val reversedKid = cleanKid.substring(6, 8) + cleanKid.substring(4, 6) +
            cleanKid.substring(2, 4) + cleanKid.substring(0, 2) +
            cleanKid.substring(10, 12) + cleanKid.substring(8, 10) +
            cleanKid.substring(14, 16) + cleanKid.substring(12, 14) +
            cleanKid.substring(16)
    val reversedKidB64 = hexToBase64Url(reversedKid)

    return """{"keys":[{"kty":"oct","k":"$keyB64","kid":"$keyIdB64"},{"kty":"oct","k":"$keyB64","kid":"$reversedKidB64"}],"type":"temporary"}"""
}

private fun hexToBase64Url(hex: String): String {
    val clean = hex.replace(Regex("[:\\s-]"), "")
    val data = ByteArray(clean.length / 2) { i ->
        ((Character.digit(clean[i * 2], 16) shl 4) + Character.digit(clean[i * 2 + 1], 16)).toByte()
    }
    return Base64.encodeToString(data, Base64.NO_WRAP or Base64.URL_SAFE or Base64.NO_PADDING)
}

private fun resolveApixIfNeeded(config: PlayerConfig): PlayerConfig {
    val url = config.url ?: return config
    if (!com.apix.app.data.ApixStreamResolver.isApixStream(url)) return config
    return com.apix.app.data.ApixStreamResolver.resolve(url, config) ?: config
}

private fun fetchDynamicStreamConfig(config: PlayerConfig): PlayerConfig? {
    val api = config.dynamicApi ?: return null
    val endpoint = api.endpoint ?: return null
    var conn: HttpURLConnection? = null
    try {
        val urlStr = if (!api.channelIdParam.isNullOrEmpty()) {
            if (endpoint.contains("?")) "$endpoint&${api.channelIdParam}=${config.title}"
            else "$endpoint?${api.channelIdParam}=${config.title}"
        } else endpoint

        conn = com.apix.app.security.SecureNetwork.open(URL(urlStr)) as HttpURLConnection
        conn.requestMethod = api.method ?: "GET"
        conn.connectTimeout = 15000
        conn.readTimeout = 15000
        conn.setRequestProperty("User-Agent", "Mozilla/5.0")
        api.headers?.forEach { (k, v) -> conn.setRequestProperty(k, v) }
        conn.instanceFollowRedirects = true

        if (conn.responseCode == 200) {
            val body = BufferedReader(InputStreamReader(conn.inputStream)).readText().trim()
            val json = com.google.gson.JsonParser.parseString(body).asJsonObject
            val newConfig = config.copy()

            if (!api.tokenParam.isNullOrEmpty()) {
                val field = api.tokenJsonField?.takeIf { it.isNotEmpty() } ?: "token"
                val token = when {
                    json.has(field) -> json[field].asString
                    json.has("data") && json["data"].isJsonObject && json["data"].asJsonObject.has(field) ->
                        json["data"].asJsonObject[field].asString
                    else -> ""
                }
                if (token.isNotEmpty()) {
                    val sep = if (config.url.contains("?")) "&" else "?"
                    newConfig.url = "${config.url}$sep${api.tokenParam}=$token"
                    Log.i("PlayerScreen", "Dynamic token appended (param=${api.tokenParam})")
                    return newConfig
                }
            }

            if (json.has("url")) newConfig.url = json["url"].asString
            if (json.has("headers")) {
                val h = json["headers"].asJsonObject
                val headers = mutableMapOf<String, String>()
                h.entrySet().forEach { headers[it.key] = it.value.asString }
                newConfig.customHeaders = headers
            }
            if (json.has("drm")) {
                val d = json["drm"].asJsonObject
                newConfig.drm = PlayerDrm(
                    licenseUrl = d.get("licenseUrl")?.asString,
                    scheme = d.get("scheme")?.asString,
                    keyId = d.get("keyId")?.asString,
                    key = d.get("key")?.asString
                )
            }
            return newConfig
        }
    } catch (e: Exception) {
        Log.e("PlayerScreen", "Dynamic API fetch failed", e)
    } finally { conn?.disconnect() }
    return null
}

@Composable
fun OkVideoQualityDialog(
    qualities: List<com.apix.app.OkVideoQuality>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
    details: List<String?> = emptyList(),
    warnings: List<Boolean> = emptyList(),
    /** Rows above what this device can play: lock icon, note, not selectable. */
    locked: List<Boolean> = emptyList(),
    /** Note under a row (e.g. "جهازك يدعم هذه الدقة"); overrides the 4K warning text. */
    notes: List<String?> = emptyList(),
) {
    val isTv = isSystemInTvMode()
    val okContext = LocalContext.current
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(modifier = Modifier
            .fillMaxWidth(0.5f)
            .fillMaxHeight(if (isTv) 0.6f else 0.75f)
            .clip(SkinDlg.panelShape)
            .background(SkinDlg.panel)
            .border(if (isTv) 2.dp else 0.dp, SkinDlg.border, SkinDlg.panelShape)
        ) {
            Column(Modifier.fillMaxSize()) {
                Text("الجودة", color = Gold, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(16.dp))
                HorizontalDivider(color = SkinDlg.divider)
                LazyColumn(Modifier.weight(1f).padding(8.dp)) {
                    itemsIndexed(qualities) { idx, q ->
                        val isSelected = idx == selectedIndex
                        val interactionSource = remember { MutableInteractionSource() }
                        val isFocused by interactionSource.collectIsFocusedAsState()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp)
                                .clip(SkinDlg.rowShape)
                                .background(
                                    when { isSelected -> SkinDlg.rowActive
                                        isTv && isFocused -> SkinDlg.rowFocus
                                        else -> Color.Transparent }
                                )
                                .then(if (isTv && isFocused) Modifier.border(2.dp, SkinDlg.focusBorder, SkinDlg.rowShape) else Modifier)
                                .alpha(if (locked.getOrNull(idx) == true) 0.55f else 1f)
                                .clickable(interactionSource = interactionSource, indication = null) {
                                    if (locked.getOrNull(idx) == true) {
                                        android.widget.Toast.makeText(okContext, com.apix.app.player.VideoQualityPolicy.LOCKED_NOTE, android.widget.Toast.LENGTH_SHORT).show()
                                    } else onSelect(idx)
                                }
                                .focusable(interactionSource = interactionSource)
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(q.name,
                                        color = if (isSelected || (isTv && isFocused)) Gold else SkinDlg.text,
                                        fontSize = 14.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal)
                                    details.getOrNull(idx)?.let { fps ->
                                        Spacer(Modifier.width(8.dp))
                                        Text(fps, color = SkinDlg.subText, fontSize = 12.sp)
                                    }
                                }
                                val note = notes.getOrNull(idx)
                                if (note != null) {
                                    Text(note, color = if (locked.getOrNull(idx) == true) Gold else SkinDlg.subText, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                } else if (warnings.getOrNull(idx) == true) {
                                    Text(com.apix.app.player.VideoQualityPolicy.WARNING_4K, color = Gold, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                            if (locked.getOrNull(idx) == true) Icon(Icons.Default.Lock, com.apix.app.player.VideoQualityPolicy.LOCKED_NOTE, tint = Gold, modifier = Modifier.size(18.dp))
                            else if (isSelected) Icon(Icons.Default.CheckCircle, null, tint = Gold, modifier = Modifier.size(18.dp))
                        }
                    }
                }
                HorizontalDivider(color = SkinDlg.divider)
                Box(Modifier.fillMaxWidth().clickable { onDismiss() }.padding(12.dp),
                    contentAlignment = Alignment.Center) {
                    Text("إغلاق", color = Gold, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}




// ===== In-player channels drawer (Plasma TV button) =====
@Composable
fun ChannelsDrawer(
    channels: List<com.apix.app.data.Channel>,
    currentId: String?,
    onSelect: (com.apix.app.data.Channel) -> Unit,
    onDismiss: () -> Unit
) {
    // A Dialog is its own window: the D-pad focus stays trapped inside the drawer
    // until it is closed (X / Back) or a channel is chosen.
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
    ) {
    val firstFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    Box(
        Modifier.fillMaxSize()
            .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.25f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onDismiss() }
    ) {
        Column(
            Modifier.align(Alignment.CenterEnd)
                .padding(16.dp)
                .fillMaxHeight(0.92f)
                .width(300.dp)
                .clip(com.apix.app.theme.ApixSkin.dialog?.panelShape ?: androidx.compose.foundation.shape.RoundedCornerShape(18.dp))
                .background(com.apix.app.theme.ApixSkin.dialog?.panel ?: androidx.compose.ui.graphics.SolidColor(androidx.compose.ui.graphics.Color(0xFF111111)))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
                .padding(12.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                PlayerControlButton(icon = Icons.Default.Close, contentDescription = "Close", size = 30) { onDismiss() }
                Spacer(Modifier.weight(1f))
                Text("القنوات", color = SkinDlg.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(10.dp))
            val listState = androidx.compose.foundation.lazy.rememberLazyListState()
            LaunchedEffect(Unit) {
                val idx = channels.indexOfFirst { it.id == currentId }
                if (idx > 0) listState.scrollToItem(idx)
                kotlinx.coroutines.delay(120)
                runCatching { firstFocus.requestFocus() }
            }
            androidx.compose.foundation.lazy.LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(channels.size) { i ->
                    val ch = channels[i]
                    val active = ch.id == currentId
                    val src = remember { MutableInteractionSource() }
                    val focused by src.collectIsFocusedAsState()
                    Row(
                        Modifier.fillMaxWidth()
                            .clip(SkinDlg.panelShape)
                            .background(
                                when {
                                    active -> Gold.copy(alpha = 0.28f)
                                    focused -> SkinDlg.rowFocus
                                    else -> (com.apix.app.theme.ApixSkin.dialog?.rowBg ?: androidx.compose.ui.graphics.Color.White.copy(alpha = 0.06f))
                                }
                            )
                            .border(if (active || focused) 1.5.dp else 0.dp, if (active || focused) Gold else androidx.compose.ui.graphics.Color.Transparent, SkinDlg.panelShape)
                            .then(if (active || (currentId == null && i == 0) || (channels.none { it.id == currentId } && i == 0)) Modifier.focusRequester(firstFocus) else Modifier)
                            .clickable(interactionSource = src, indication = null) { onSelect(ch) }
                            .padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        coil.compose.AsyncImage(
                            model = ch.imageUrl, contentDescription = null,
                            modifier = Modifier.size(52.dp, 36.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(6.dp)),
                            contentScale = androidx.compose.ui.layout.ContentScale.Fit
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(ch.name, color = SkinDlg.text, fontSize = 14.sp, maxLines = 1, modifier = Modifier.weight(1f))
                        if (active) Icon(Icons.Default.CheckCircle, null, tint = Gold, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}
}

@Composable
fun CinematicProgressBar(
    position: Long,
    bufferedPosition: Long,
    duration: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val progress = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val bufferedProgress = if (duration > 0) (bufferedPosition.toFloat() / duration).coerceIn(0f, 1f) else 0f

    var isDragging by remember { mutableStateOf(false) }
    var dragProgress by remember { mutableFloatStateOf(0f) }
    val displayProgress = if (isDragging) dragProgress else progress

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(28.dp)
            .pointerInput(duration) {
                detectTapGestures { offset ->
                    if (duration > 0 && size.width > 0) {
                        val newProgress = (offset.x / size.width).coerceIn(0f, 1f)
                        onSeek((newProgress * duration).toLong())
                    }
                }
            }
            .pointerInput(duration) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        isDragging = true
                        if (size.width > 0) {
                            dragProgress = (offset.x / size.width).coerceIn(0f, 1f)
                        }
                    },
                    onDragEnd = {
                        isDragging = false
                        if (duration > 0) {
                            onSeek((dragProgress * duration).toLong())
                        }
                    },
                    onDragCancel = {
                        isDragging = false
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        if (size.width > 0) {
                            dragProgress = (change.position.x / size.width).coerceIn(0f, 1f)
                        }
                    }
                )
            },
        contentAlignment = Alignment.CenterStart
    ) {
        val totalWidth = maxWidth

        // Background track (3.5dp height with rounded corners)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(3.5.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(Color.White.copy(alpha = 0.2f))
        )

        // Buffered track (3.5dp height with Color.White.copy(alpha = 0.35f))
        if (bufferedProgress > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(bufferedProgress)
                    .height(3.5.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color.White.copy(alpha = 0.35f))
            )
        }

        // Active played track (3.5dp height with Color(0xFFE50914))
        if (displayProgress > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(displayProgress)
                    .height(3.5.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color(0xFFE50914))
            )
        }

        // Circular thumb (12dp CircleShape pure white)
        val thumbOffset = (totalWidth - 12.dp) * displayProgress
        Box(
            modifier = Modifier
                .offset(x = thumbOffset.coerceAtLeast(0.dp))
                .size(12.dp)
                .shadow(3.dp, CircleShape)
                .clip(CircleShape)
                .background(Color.White)
        )
    }
}


/** Forward-buffer policy for movies/episodes (see the player builder). */
@OptIn(UnstableApi::class)
private fun buildVodLoadControl(context: android.content.Context): androidx.media3.exoplayer.DefaultLoadControl {
    val am = context.getSystemService(android.content.Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
    val lowRam = am?.isLowRamDevice == true
    val maxBufferMs = if (lowRam) 60_000 else 120_000
    return androidx.media3.exoplayer.DefaultLoadControl.Builder()
        .setBufferDurationsMs(
            /* minBufferMs = */ if (lowRam) 30_000 else 50_000,
            /* maxBufferMs = */ maxBufferMs,
            /* bufferForPlaybackMs = */ 1_500,
            /* bufferForPlaybackAfterRebufferMs = */ 3_000,
        )
        // Byte cap stays Media3's default (sized from the selected tracks), so the longer time
        // window can never use more memory than the standard player would.
        .setPrioritizeTimeOverSizeThresholds(false)
        .setBackBuffer(20_000, true)
        .build()
}


/**
 * Reads an external SRT/VTT subtitle (http, file or content URI, with its own headers),
 * converts it to UTF-8 and parses it into timed lines. Null when it can't be read or parsed.
 */
@OptIn(UnstableApi::class)
private suspend fun loadExternalSubtitleCues(
    context: Context,
    config: PlayerConfig,
    track: SubtitleTrack,
): List<com.apix.app.player.subtitles.ExternalSubtitleCues.Line>? = withContext(Dispatchers.IO) {
    runCatching {
        val upstream = androidx.media3.datasource.DefaultDataSource.Factory(
            context, buildDataSourceFactory(config, track.headers.orEmpty())
        )
        val ds = com.apix.app.player.subtitles.Utf8SubtitleDataSource.Factory(upstream, track.language).createDataSource()
        val out = java.io.ByteArrayOutputStream()
        try {
            ds.open(androidx.media3.datasource.DataSpec(android.net.Uri.parse(track.url)))
            val buf = ByteArray(16 * 1024)
            while (true) {
                val n = ds.read(buf, 0, buf.size)
                if (n == C.RESULT_END_OF_INPUT) break
                out.write(buf, 0, n)
            }
        } finally { runCatching { ds.close() } }
        com.apix.app.player.subtitles.ExternalSubtitleCues.parse(out.toString("UTF-8"))
    }.onFailure { Log.w("PlayerScreen", "Overlay subtitle load failed, using sidecar", it) }
        .getOrNull()?.takeIf { it.isNotEmpty() }
}

/** Downloads a subtitle once (with its own headers) to see whether its text survived. */
private object SubtitleProbe {
    private val client by lazy {
        com.apix.app.security.SecureNetwork.builder()
            .connectTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
            .followRedirects(true).followSslRedirects(true).build()
    }

    suspend fun check(config: PlayerConfig, track: SubtitleTrack): com.apix.app.player.subtitles.SubtitleText.Health? =
        withContext(Dispatchers.IO) {
            runCatching {
                val builder = okhttp3.Request.Builder().url(track.url)
                var userAgent = config.headers?.userAgent
                    ?: "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
                config.headers?.referer?.let { builder.header("Referer", it) }
                config.headers?.cookie?.let { builder.header("Cookie", it) }
                config.headers?.origin?.let { builder.header("Origin", it) }
                (config.customHeaders.orEmpty() + track.headers.orEmpty()).forEach { (k, v) ->
                    if (k.equals("User-Agent", true)) userAgent = v else builder.header(k, v)
                }
                builder.header("User-Agent", userAgent)
                client.newCall(builder.build()).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val bytes = resp.body?.bytes() ?: return@use null
                    val result = com.apix.app.player.subtitles.SubtitleText.decode(bytes, track.language)
                    // The converted text is reused by the player's subtitle source.
                    com.apix.app.player.subtitles.SubtitleTextCache.put(track.url, result.text.toByteArray(Charsets.UTF_8))
                    result.health
                }
            }.getOrNull()
        }
}
