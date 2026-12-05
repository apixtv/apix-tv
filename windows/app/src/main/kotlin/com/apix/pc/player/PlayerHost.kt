package com.apix.pc.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.apix.pc.data.StreamConfig

/**
 * Every non-DRM stream (HLS incl. `.txt` playlists, MP4, TS, RTMP…) plays on the bundled
 * libVLC engine with the Android player UI ([VlcPlayerScreen]). Only DRM / DASH / web-player
 * channels stay on JCEF Shaka, which VLC cannot decrypt.
 */
@Composable
fun PlayerHost(stream: StreamConfig, onClose: () -> Unit, onSwitchChannel: ((com.apix.pc.data.Channel) -> Unit)? = null) {
    // ok.ru live links are first turned into their HLS playlist (Android OkRuExtractor).
    if (OkRuResolver.isLiveUrl(stream.url)) {
        var resolved by remember(stream) { mutableStateOf<StreamConfig?>(null) }
        var failed by remember(stream) { mutableStateOf(false) }
        var attempt by remember(stream) { mutableStateOf(0) }
        LaunchedEffect(stream, attempt) {
            val hls = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { OkRuResolver.resolve(stream.url) }
            if (hls == null) failed = true
            else resolved = stream.copy(
                url = hls,
                userAgent = stream.userAgent ?: OkRuResolver.UA,
                referer = stream.referer ?: "https://ok.ru/",
                origin = stream.origin ?: "https://ok.ru",
            )
        }
        val ready = resolved
        if (ready != null) { PlayerHost(ready, onClose, onSwitchChannel); return }
        Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = androidx.compose.ui.Alignment.Center) {
            Column(horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                if (failed) {
                    Text("تعذر تشغيل بث ok.ru", color = Color.White)
                    Spacer(Modifier.height(12.dp))
                    Row {
                        Button(onClick = { OkRuResolver.clearCache(stream.url); failed = false; resolved = null; attempt++ }) { Text("إعادة المحاولة") }
                        Spacer(Modifier.width(8.dp))
                        OutlinedButton(onClick = onClose) { Text("رجوع") }
                    }
                } else {
                    CircularProgressIndicator(color = Color(0xFFFFD24A))
                    Spacer(Modifier.height(12.dp))
                    Text("جارٍ تجهيز البث…", color = Color.White)
                }
            }
        }
        return
    }
    val useJcef = remember(stream) {
        stream.playerType.equals("webview", true) ||
        stream.playerType.equals("shaka_web", true) ||
        stream.playerType.equals("shaka", true) ||
        stream.playerType.equals("jw_web", true) ||
        !stream.drmKey.isNullOrBlank() ||
        !stream.drmLicenseUrl.isNullOrBlank() ||
        !stream.drmKeyId.isNullOrBlank() ||
        stream.drmScheme?.let { it.isNotBlank() && !it.equals("none", true) } == true ||
        stream.url.substringBefore('?').endsWith(".mpd", true) ||
        stream.url.contains("/dash/", true) || stream.url.contains("format=mpd", true)
    }
    var resizeMode by remember { mutableStateOf(0) } // 0 contain, 1 fill, 2 cover
    var showQualityDialog by remember { mutableStateOf(false) }
    var showAudioDialog by remember { mutableStateOf(false) }
    var selectedQ by remember { mutableStateOf(0) }
    var selectedA by remember { mutableStateOf(0) }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        if (useJcef) {
            val bridge = remember { ShakaBridge() }
            JcefPlayer(stream, bridge)
            PlayerOverlayControls(
                title = stream.title, state = bridge.state,
                onBack = onClose,
                onPlayPause = { bridge.playPause() },
                onSeekBy = { bridge.seekBy(it) },
                onSeekTo = { bridge.seekTo(it) },
                onResize = {
                    resizeMode = (resizeMode + 1) % 3
                    bridge.setFit(resizeMode)
                },
                onSubtitle = { showAudioDialog = true },
                onSettings = { showQualityDialog = true },
            )
            if (showQualityDialog) {
                TrackSelectionDialog(
                    title = "الجودة",
                    items = listOf("تلقائي") + bridge.qualities.map { "${it}p" },
                    selectedIndex = selectedQ,
                    onSelect = { idx ->
                        selectedQ = idx
                        if (idx == 0) bridge.setQuality(-1) else bridge.setQuality(bridge.qualities[idx - 1])
                    },
                    onDismiss = { showQualityDialog = false }
                )
            }
            if (showAudioDialog) {
                TrackSelectionDialog(
                    title = "الصوت / الترجمة",
                    items = bridge.audioLanguages,
                    selectedIndex = selectedA,
                    onSelect = { idx ->
                        selectedA = idx
                        bridge.setAudio(bridge.audioLanguages[idx])
                    },
                    onDismiss = { showAudioDialog = false }
                )
            }
        } else {
            // libVLC engine (bundled with the app) + Android-identical player UI.
            key(stream) { VlcPlayerScreen(config = stream, onBack = onClose, onSwitchChannel = onSwitchChannel) }
        }
    }
}