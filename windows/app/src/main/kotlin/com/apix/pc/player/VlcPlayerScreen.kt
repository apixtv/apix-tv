package com.apix.pc.player

import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import com.apix.pc.data.Channel
import com.apix.pc.data.StreamConfig
import com.apix.pc.data.SubtitleTrack
import com.apix.pc.player.subtitles.Cue
import com.apix.pc.player.subtitles.SubtitleAppearance
import com.apix.pc.player.subtitles.SubtitleCues
import com.apix.pc.player.subtitles.SubtitleDialog
import com.apix.pc.player.subtitles.SubtitleOverlay
import com.apix.pc.player.vlc.VlcEngine
import com.apix.pc.ui.LocalAppWindow
import com.apix.pc.ui.LocalAppWindowState
import com.apix.pc.ui.theme.Gold
import com.apix.pc.ui.theme.MediumRed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.Toolkit

private const val EMBEDDED_PREFIX = "embedded:"

/**
 * The Windows player: libVLC engine + a Compose port of Android's PlayerScreen.
 * Same top bar, cinematic progress bar, control row (rewind / play / forward, error info,
 * audio source, servers, fallback servers, channels, subtitles, quality, resize, PiP),
 * same dialogs and the same automatic fallback chain on errors.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun VlcPlayerScreen(
    config: StreamConfig,
    onBack: () -> Unit,
    onSwitchChannel: ((Channel) -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    val engine = remember { VlcEngine() }
    val audioEngine = remember { lazy { VlcEngine(audioOnly = true) } }
    DisposableEffect(Unit) {
        onDispose {
            engine.release()
            if (audioEngine.isInitialized()) audioEngine.value.release()
        }
    }

    if (!engine.available) {
        Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(engine.unavailableReason ?: "محرك الفيديو غير متاح.", color = Color.White, fontSize = 16.sp, textAlign = TextAlign.Center)
                Spacer(Modifier.height(16.dp))
                Button(onClick = onBack, colors = ButtonDefaults.buttonColors(containerColor = Gold)) { Text("رجوع", color = Color.Black) }
            }
        }
        return
    }

    var resolvedConfig by remember(config) { mutableStateOf(config) }
    var currentServerUrl by remember(config) { mutableStateOf(config.url) }
    var currentFallbackIndex by remember(config) { mutableStateOf(-1) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var showErrorDialog by remember { mutableStateOf(false) }

    var showControls by remember { mutableStateOf(true) }
    var controlsResetKey by remember { mutableStateOf(0L) }
    var showServerDialog by remember { mutableStateOf(false) }
    var showFallbackServerDialog by remember { mutableStateOf(false) }
    var showAudioSourceDialog by remember { mutableStateOf(false) }
    var showAudioSpeedDialog by remember { mutableStateOf(false) }
    var showTrackDialog by remember { mutableStateOf(false) }
    var showSubtitleDialog by remember { mutableStateOf(false) }
    var showChannelsDrawer by remember { mutableStateOf(false) }
    var externalAudioSpeed by remember { mutableStateOf(1f) }

    val initialResizeMode = remember(config) {
        when (config.forcedAspectRatio) { "fit" -> 0; "stretch", "fill" -> 1; "16:9", "4:3" -> 2; else -> 0 }
    }
    var currentResizeMode by remember(config) { mutableStateOf(initialResizeMode) }
    val canChangeResize = !config.lockAspectRatio

    // Subtitles
    var appearance by remember { mutableStateOf(SubtitleAppearance.load()) }
    var subtitleDelayMs by remember { mutableStateOf(0) }
    var activeSubtitleUrl by remember { mutableStateOf<String?>(null) }
    var cues by remember { mutableStateOf<List<Cue>>(emptyList()) }

    // Qualities of the current HLS master
    var qualities by remember { mutableStateOf<List<HlsQuality>>(emptyList()) }
    var selectedQualityUrl by remember { mutableStateOf<String?>(null) }

    val anyDialog = showServerDialog || showFallbackServerDialog || showAudioSourceDialog || showAudioSpeedDialog ||
        showTrackDialog || showSubtitleDialog || showChannelsDrawer || showErrorDialog

    fun loadStream(url: String, cfg: StreamConfig, startAt: Long = 0L) {
        errorMessage = null
        selectedQualityUrl = null
        engine.play(url, cfg.allHeaders(), startAt)
        scope.launch {
            qualities = withContext(Dispatchers.IO) { HlsQualities.load(url, cfg.allHeaders()) }
        }
    }

    LaunchedEffect(config) {
        currentServerUrl = config.url
        loadStream(config.url, config)
        // Auto-select the first Arabic subtitle, like Android.
        val first = config.subtitles.firstOrNull { it.language.startsWith("ar") } ?: config.subtitles.firstOrNull()
        if (first != null) {
            activeSubtitleUrl = first.url
            cues = withContext(Dispatchers.IO) { runCatching { SubtitleCues.load(first, config.allHeaders()) }.getOrDefault(emptyList()) }
        }
    }

    // Same automatic recovery as Android onPlayerError: retry after 2.5 s, walk the fallback
    // servers, then cycle backup ↔ original indefinitely.
    LaunchedEffect(engine.hasError, engine.playbackGeneration) {
        if (!engine.hasError) return@LaunchedEffect
        errorMessage = "خطأ تقني: ERROR_CODE_IO\n" + (engine.errorText ?: "تعذر تشغيل البث.")
        delay(2500)
        if (!engine.hasError) return@LaunchedEffect
        val fallbacks = resolvedConfig.fallbackServers
        val next = fallbacks.getOrNull(currentFallbackIndex + 1)
        if (next != null) {
            currentFallbackIndex += 1
            val merged = resolvedConfig.withFallback(next).copy(fallbackServers = resolvedConfig.fallbackServers)
            resolvedConfig = merged
            currentServerUrl = next.url
            loadStream(next.url, merged)
        } else {
            currentFallbackIndex = -1
            val retry = if (!resolvedConfig.backupUrl.isNullOrBlank() && currentServerUrl != resolvedConfig.backupUrl) resolvedConfig.backupUrl!! else config.url
            currentServerUrl = retry
            resolvedConfig = config
            loadStream(retry, config.copy(url = retry))
        }
    }

    // Auto-hide controls (Android: hidden after inactivity, never while a dialog is open).
    LaunchedEffect(showControls, controlsResetKey, anyDialog, engine.isPlaying) {
        if (showControls && !anyDialog && engine.isPlaying) {
            delay(4000)
            showControls = false
        }
    }
    fun poke() { showControls = true; controlsResetKey = System.nanoTime() }

    val window = LocalAppWindow.current
    val windowState = LocalAppWindowState.current
    var miniMode by remember { mutableStateOf(false) }
    var savedBounds by remember { mutableStateOf<java.awt.Rectangle?>(null) }
    fun toggleFullscreen() {
        windowState ?: return
        windowState.placement = if (windowState.placement == WindowPlacement.Fullscreen) WindowPlacement.Floating else WindowPlacement.Fullscreen
    }
    // Desktop analogue of Android PiP: a small always-on-top window in the screen corner.
    fun togglePip() {
        val w = window ?: return
        val ws = windowState ?: return
        if (!miniMode) {
            savedBounds = w.bounds
            ws.placement = WindowPlacement.Floating
            val screen = Toolkit.getDefaultToolkit().screenSize
            val width = 480; val height = 270
            ws.size = androidx.compose.ui.unit.DpSize(width.dp, height.dp)
            ws.position = WindowPosition((screen.width - width - 24).dp, (screen.height - height - 72).dp)
            w.isAlwaysOnTop = true
            miniMode = true
            showControls = false
        } else {
            w.isAlwaysOnTop = false
            savedBounds?.let { b ->
                ws.size = androidx.compose.ui.unit.DpSize(b.width.dp, b.height.dp)
                ws.position = WindowPosition(b.x.dp, b.y.dp)
            }
            miniMode = false
            poke()
        }
    }
    DisposableEffect(Unit) { onDispose { if (miniMode) window?.isAlwaysOnTop = false } }

    val rootFocus = remember { FocusRequester() }
    LaunchedEffect(anyDialog) { if (!anyDialog) runCatching { rootFocus.requestFocus() } }

    // Embedded (in-stream) subtitle tracks reported by VLC, offered next to external ones.
    val addedSubtitles = remember { mutableStateListOf<SubtitleTrack>() }
    val allSubtitles = remember(resolvedConfig.subtitles, engine.spuTracks, addedSubtitles.size) {
        addedSubtitles.toList() + resolvedConfig.subtitles + engine.spuTracks.map {
            SubtitleTrack(url = "$EMBEDDED_PREFIX${it.id}", language = guessLang(it.label), label = it.label, source = "embedded")
        }
    }

    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .focusRequester(rootFocus)
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown || anyDialog) return@onPreviewKeyEvent false
                when (e.key) {
                    Key.Spacebar, Key.K, Key.MediaPlayPause -> { engine.togglePlay(); poke(); true }
                    Key.DirectionRight -> { if (engine.isSeekable) engine.seekBy(10_000); poke(); true }
                    Key.DirectionLeft -> { if (engine.isSeekable) engine.seekBy(-10_000); poke(); true }
                    Key.DirectionUp -> { engine.changeVolume(engine.volume + 10); poke(); true }
                    Key.DirectionDown -> { engine.changeVolume(engine.volume - 10); poke(); true }
                    Key.F, Key.F11 -> { toggleFullscreen(); true }
                    Key.M -> { engine.setMuted(true); true }
                    Key.Escape -> {
                        when {
                            miniMode -> togglePip()
                            windowState?.placement == WindowPlacement.Fullscreen -> toggleFullscreen()
                            showControls -> onBack()
                            else -> poke()
                        }
                        true
                    }
                    Key.Backspace -> { onBack(); true }
                    else -> false
                }
            }
            .focusable()
            .onPointerEvent(PointerEventType.Move) { poke() }
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { if (showControls) showControls = false else poke() },
                    onDoubleTap = { if (miniMode) togglePip() else toggleFullscreen() },
                )
            }
    ) {
        // ── Video ──
        val frame = engine.frame
        Canvas(Modifier.fillMaxSize()) {
            val img = frame ?: return@Canvas
            val sw = img.width.toFloat(); val sh = img.height.toFloat()
            if (sw <= 0 || sh <= 0) return@Canvas
            val (dw, dh) = when (currentResizeMode) {
                1 -> size.width to size.height                                    // fill / stretch
                2 -> { val s = maxOf(size.width / sw, size.height / sh); sw * s to sh * s } // zoom
                else -> { val s = minOf(size.width / sw, size.height / sh); sw * s to sh * s } // fit
            }
            drawIntoCanvas { canvas ->
                canvas.nativeCanvas.drawImageRect(
                    img,
                    org.jetbrains.skia.Rect.makeWH(sw, sh),
                    org.jetbrains.skia.Rect.makeXYWH((size.width - dw) / 2f, (size.height - dh) / 2f, dw, dh),
                    org.jetbrains.skia.FilterMipmap(org.jetbrains.skia.FilterMode.LINEAR, org.jetbrains.skia.MipmapMode.NONE),
                    null,
                    true,
                )
            }
        }

        // HDR colour layer (only when the control panel shows the button and the user turned it on).
        LaunchedEffect(Unit) { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { HdrSettings.refresh() } }
        if (HdrSettings.active && frame != null) HdrColorLayer(Modifier.fillMaxSize())

        // ── External subtitles (Android-style appearance + delay) ──
        val cueText by remember(cues, subtitleDelayMs) {
            derivedStateOf { if (activeSubtitleUrl?.startsWith(EMBEDDED_PREFIX) == true) null else SubtitleCues.at(cues, engine.positionMs - subtitleDelayMs) }
        }
        SubtitleOverlay(cueText, appearance)

        // ── Channel logo overlay ──
        resolvedConfig.logoOverlay?.let { logo ->
            val alignment = when (logo.position) {
                "top-left" -> Alignment.TopStart; "top-right" -> Alignment.TopEnd
                "bottom-left" -> Alignment.BottomStart; "bottom-right" -> Alignment.BottomEnd
                else -> Alignment.TopEnd
            }
            Box(Modifier.align(alignment).padding(start = logo.offsetX.dp, top = logo.offsetY.dp, end = logo.offsetX.dp, bottom = logo.offsetY.dp)) {
                coil3.compose.AsyncImage(
                    model = logo.url, contentDescription = "Logo",
                    modifier = Modifier.size(width = logo.width.dp, height = logo.height.dp),
                    alpha = logo.opacity,
                )
            }
        }

        if (engine.isBuffering || (engine.hasError && errorMessage != null)) {
            CircularProgressIndicator(color = MediumRed, strokeWidth = 3.dp, modifier = Modifier.size(44.dp).align(Alignment.Center))
        }

        // ── Controls (same layout as Android PlayerScreen) ──
        AnimatedVisibility(visible = showControls && !miniMode, enter = fadeIn(), exit = fadeOut()) {
            Box(Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter)
                        .background(Brush.verticalGradient(listOf(Color.Black.copy(0.7f), Color.Transparent)))
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
                ) {
                    PlayerControlButton(icon = BackOutlineIcon, contentDescription = "Back", size = 36, onClick = onBack)
                    Text(text = resolvedConfig.title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 300.dp))
                }

                Column(
                    modifier = Modifier.fillMaxWidth().align(Alignment.BottomCenter)
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(0.8f))))
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    val duration = engine.durationMs
                    val position = engine.positionMs
                    val buffered = if (duration > 0) (position + (duration - position) * (engine.bufferPercent / 100f) * 0.1f).toLong() else 0L
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(formatPlayerTime(position), color = Color.White, fontSize = 14.sp, maxLines = 1, modifier = Modifier.padding(end = 8.dp))
                        CinematicProgressBar(
                            position = position, bufferedPosition = buffered, duration = duration,
                            onSeek = { if (engine.isSeekable) engine.seekTo(it) },
                            modifier = Modifier.weight(1f).focusable()
                        )
                        Text(formatPlayerTime(duration), color = Color.White, fontSize = 14.sp, maxLines = 1, modifier = Modifier.padding(start = 8.dp))
                    }
                    Spacer(Modifier.height(4.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            PlayerControlButton(icon = RewindOutlineIcon, contentDescription = "Rewind", size = 38, onClick = { engine.seekBy(-10_000); poke() })
                            PlayerControlButton(icon = if (engine.isPlaying) PauseOutlineIcon else PlayOutlineIcon, contentDescription = "Play/Pause", size = 44, onClick = { engine.togglePlay(); poke() })
                            PlayerControlButton(icon = ForwardOutlineIcon, contentDescription = "Forward", size = 38, onClick = { engine.seekBy(10_000); poke() })
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (errorMessage != null) {
                                PlayerControlButton(icon = Icons.Default.Info, contentDescription = "معلومات الخطأ", size = 28) { showErrorDialog = true }
                            }
                            if (resolvedConfig.audioSources.isNotEmpty()) {
                                PlayerControlButton(icon = Icons.Default.Audiotrack, contentDescription = "Audio", size = 32) { showAudioSourceDialog = true }
                            }
                            if (resolvedConfig.servers.isNotEmpty()) {
                                PlayerControlButton(icon = CastOutlineIcon, contentDescription = "Server", size = 32) { showServerDialog = true }
                            }
                            if (config.fallbackServers.isNotEmpty() || resolvedConfig.fallbackServers.isNotEmpty()) {
                                PlayerControlButton(icon = CellTowerOutlineIcon, contentDescription = "Fallback Servers", size = 32) { showFallbackServerDialog = true }
                            }
                            if (config.packageChannels.isNotEmpty() && onSwitchChannel != null) {
                                PlayerControlButton(icon = Icons.Default.Tv, contentDescription = "Channels", size = 32) { showChannelsDrawer = true }
                            }
                            if (allSubtitles.isNotEmpty()) {
                                PlayerControlButton(icon = Icons.Default.ClosedCaption, contentDescription = "Subtitles", size = 32) { showSubtitleDialog = true }
                            }
                            if (HdrSettings.buttonEnabled) HdrToggleButton(on = HdrSettings.userOn, size = 32) { HdrSettings.toggle(); poke() }
                            PlayerControlButton(icon = SettingsOutlineIcon, contentDescription = "Quality", size = 32) { showTrackDialog = true }
                            if (canChangeResize) {
                                PlayerControlButton(icon = ResizeOutlineIcon, contentDescription = "Resize", size = 32) { currentResizeMode = (currentResizeMode + 1) % 3 }
                            }
                            PlayerControlButton(icon = PipOutlineIcon, contentDescription = "PiP", size = 32) { togglePip() }
                        }
                    }
                }
            }
        }

        // ── Dialogs ──
        if (showErrorDialog && errorMessage != null) {
            AlertDialog(
                onDismissRequest = { showErrorDialog = false },
                icon = { Icon(Icons.Default.Info, contentDescription = null, tint = MediumRed, modifier = Modifier.size(32.dp)) },
                title = { Text("تفاصيل الخطأ التقني", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp) },
                text = {
                    Column {
                        Text(text = errorMessage ?: "", color = Color(0xFFE0E0E0), fontSize = 13.sp, lineHeight = 18.sp)
                        Spacer(Modifier.height(10.dp))
                        Text("جاري إعادة المحاولة تلقائياً في الخلفية...", color = Color(0xFFFFD54F), fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    }
                },
                confirmButton = {
                    Button(onClick = { showErrorDialog = false }, colors = ButtonDefaults.buttonColors(containerColor = MediumRed)) {
                        Text("إلغاء / إغلاق", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                },
                containerColor = Color(0xFF1E1E1E),
                tonalElevation = 8.dp
            )
        }
        if (showTrackDialog) {
            VlcTrackSelectionDialog(
                qualities = qualities,
                selectedQualityUrl = selectedQualityUrl,
                onQuality = { q ->
                    val at = if (!resolvedConfig.isLive && engine.isSeekable) engine.positionMs else 0L
                    if (q == null) { loadStream(currentServerUrl, resolvedConfig, at) }
                    else { selectedQualityUrl = q.url; engine.play(q.url, resolvedConfig.allHeaders(), at) }
                },
                audioTracks = engine.audioTracks.map { it.id to it.label },
                selectedAudio = engine.selectedAudio,
                onAudio = { engine.selectAudio(it) },
                onDismiss = { showTrackDialog = false },
            )
        }
        if (showServerDialog && resolvedConfig.servers.isNotEmpty()) {
            ServerSelectionDialog(
                servers = resolvedConfig.servers, currentUrl = currentServerUrl,
                onSelect = { server ->
                    showServerDialog = false
                    currentServerUrl = server.url
                    currentFallbackIndex = -1
                    loadStream(server.url, resolvedConfig)
                },
                onDismiss = { showServerDialog = false }
            )
        }
        if (showAudioSourceDialog && resolvedConfig.audioSources.isNotEmpty()) {
            AudioSourceDialog(
                sources = resolvedConfig.audioSources,
                onSelect = { source ->
                    showAudioSourceDialog = false
                    engine.setMuted(true)
                    val ae = audioEngine.value
                    ae.play(source.url, resolvedConfig.allHeaders())
                    ae.setSpeed(externalAudioSpeed)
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
                    if (audioEngine.isInitialized()) audioEngine.value.setSpeed(speed)
                },
                onDismiss = { showAudioSpeedDialog = false }
            )
        }
        val fallbackList = resolvedConfig.fallbackServers.takeIf { it.isNotEmpty() } ?: config.fallbackServers.takeIf { it.isNotEmpty() }
        if (showFallbackServerDialog && fallbackList != null) {
            FallbackServerSelectionDialog(
                servers = fallbackList, currentUrl = currentServerUrl, primaryUrl = config.url,
                onSelectPrimary = {
                    showFallbackServerDialog = false
                    currentFallbackIndex = -1
                    currentServerUrl = config.url
                    resolvedConfig = config
                    loadStream(config.url, config)
                },
                onSelect = { idx, fb ->
                    showFallbackServerDialog = false
                    currentFallbackIndex = idx
                    val merged = resolvedConfig.withFallback(fb).copy(fallbackServers = resolvedConfig.fallbackServers)
                    resolvedConfig = merged
                    currentServerUrl = fb.url
                    loadStream(fb.url, merged)
                },
                onDismiss = { showFallbackServerDialog = false }
            )
        }
        if (showSubtitleDialog) {
            SubtitleDialog(
                tracks = allSubtitles,
                activeUrl = activeSubtitleUrl,
                appearance = appearance,
                onAppearance = { appearance = it; it.save() },
                onSelect = { track ->
                    activeSubtitleUrl = track?.url
                    cues = emptyList()
                    when {
                        track == null -> engine.selectSpu(-1)
                        track.url.startsWith(EMBEDDED_PREFIX) -> engine.selectSpu(track.url.removePrefix(EMBEDDED_PREFIX).toIntOrNull() ?: -1)
                        else -> {
                            engine.selectSpu(-1)
                            scope.launch {
                                cues = withContext(Dispatchers.IO) { runCatching { SubtitleCues.load(track, resolvedConfig.allHeaders()) }.getOrDefault(emptyList()) }
                            }
                        }
                    }
                },
                onDismiss = { showSubtitleDialog = false },
                subtitleDelayMs = subtitleDelayMs,
                onSubtitleDelayChange = { ms ->
                    subtitleDelayMs = ms
                    // Embedded tracks are timed by VLC itself (microseconds).
                    if (activeSubtitleUrl?.startsWith(EMBEDDED_PREFIX) == true) engine.setSpuDelayMs(ms)
                },
                onAddExternal = { track ->
                    if (addedSubtitles.none { it.url == track.url }) addedSubtitles.add(0, track)
                    showSubtitleDialog = false
                    activeSubtitleUrl = track.url
                    cues = emptyList()
                    engine.selectSpu(-1)
                    scope.launch {
                        cues = withContext(Dispatchers.IO) { runCatching { SubtitleCues.load(track, resolvedConfig.allHeaders()) }.getOrDefault(emptyList()) }
                    }
                },
            )
        }
        if (showChannelsDrawer && config.packageChannels.isNotEmpty()) {
            ChannelsDrawer(
                channels = config.packageChannels, currentId = config.currentChannelId,
                onSelect = { ch ->
                    showChannelsDrawer = false
                    if (ch.id != config.currentChannelId) onSwitchChannel?.invoke(ch)
                },
                onDismiss = { showChannelsDrawer = false }
            )
        }
    }
}

private fun guessLang(label: String): String {
    val l = label.lowercase()
    return when {
        l.contains("arab") || l.contains("عرب") || l.contains("[ar") -> "ar"
        l.contains("eng") || l.contains("[en") -> "en"
        else -> "und"
    }
}

/** Android TrackSelectionDialog layout: tabs الجودة | الصوت, Auto first, one row per height. */
@Composable
fun VlcTrackSelectionDialog(
    qualities: List<HlsQuality>,
    selectedQualityUrl: String?,
    onQuality: (HlsQuality?) -> Unit,
    audioTracks: List<Pair<Int, String>>,
    selectedAudio: Int,
    onAudio: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val isTv = isSystemInTvMode()
    var selectedTab by remember { mutableStateOf(0) }
    val tabs = listOf("الجودة", "الصوت")
    val videoLabels = listOf("تلقائي") + qualities.map { it.label }
    val audioLabels = audioTracks.map { it.second }.ifEmpty { listOf("افتراضي") }
    var selectedVideoIndex by remember { mutableStateOf((qualities.indexOfFirst { it.url == selectedQualityUrl } + 1).coerceAtLeast(0)) }
    var selectedAudioIndex by remember { mutableStateOf(audioTracks.indexOfFirst { it.first == selectedAudio }.coerceAtLeast(0)) }

    ApixOverlayDialog(onDismissRequest = onDismiss) {
        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Box(modifier = Modifier
                .width(maxWidth * 0.45f)
                .height(maxHeight * 0.65f)
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xFF111111))
                .border(if (isTv) 2.dp else 0.dp, Color.White.copy(0.2f), RoundedCornerShape(12.dp))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}) {
                Column(Modifier.fillMaxSize()) {
                    Row(modifier = Modifier.fillMaxWidth().background(Color(0xFF0A0A0A)).padding(top = 8.dp)) {
                        tabs.forEachIndexed { index, title ->
                            val isActive = selectedTab == index
                            val tabInteraction = remember { MutableInteractionSource() }
                            val tabFocused by tabInteraction.collectIsFocusedAsState()
                            Column(modifier = Modifier.weight(1f)
                                .clickable(interactionSource = tabInteraction, indication = null) { selectedTab = index }
                                .focusable(interactionSource = tabInteraction)
                                .then(if (tabFocused) Modifier.border(2.dp, Gold, RoundedCornerShape(4.dp)) else Modifier)
                                .padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(text = title, color = if (isActive) Gold else Color(0xFF888888), fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                if (isActive) { Spacer(Modifier.height(6.dp)); Box(Modifier.width(32.dp).height(2.dp).background(Gold, RoundedCornerShape(1.dp))) }
                            }
                        }
                    }
                    HorizontalDivider(color = Color(0xFF222222), thickness = 1.dp)
                    val items = if (selectedTab == 0) videoLabels else audioLabels
                    val current = if (selectedTab == 0) selectedVideoIndex else selectedAudioIndex
                    LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
                        itemsIndexed(items) { index, label ->
                            val itemInteraction = remember { MutableInteractionSource() }
                            val itemFocused by itemInteraction.collectIsFocusedAsState()
                            val isItemSelected = index == current
                            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(when {
                                    isTv && itemFocused -> Color.White.copy(0.1f)
                                    isItemSelected -> Color(0xFF2A2A2A)
                                    itemFocused -> Color(0xFF1E1E1E)
                                    else -> Color.Transparent
                                })
                                .then(if (isTv && itemFocused) Modifier.border(1.5.dp, Color.White, RoundedCornerShape(8.dp)) else Modifier)
                                .clickable(interactionSource = itemInteraction, indication = null) {
                                    if (selectedTab == 0) {
                                        selectedVideoIndex = index
                                        onQuality(if (index == 0) null else qualities[index - 1])
                                    } else if (audioTracks.isNotEmpty()) {
                                        selectedAudioIndex = index
                                        onAudio(audioTracks[index].first)
                                    }
                                }
                                .focusable(interactionSource = itemInteraction)
                                .padding(horizontal = 14.dp, vertical = 12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(text = label, color = if (isItemSelected || (isTv && itemFocused)) Gold else Color.White, fontSize = 13.sp, fontWeight = if (isItemSelected) FontWeight.Bold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                if (isItemSelected) Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Gold, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                    HorizontalDivider(color = Color(0xFF222222), thickness = 1.dp)
                    val closeInteraction = remember { MutableInteractionSource() }
                    val closeFocused by closeInteraction.collectIsFocusedAsState()
                    Box(modifier = Modifier.fillMaxWidth()
                        .then(if (closeFocused) Modifier.border(1.5.dp, Gold, RoundedCornerShape(4.dp)) else Modifier)
                        .clickable(interactionSource = closeInteraction, indication = null) { onDismiss() }
                        .focusable(interactionSource = closeInteraction)
                        .padding(12.dp), contentAlignment = Alignment.Center) { Text("إغلاق", color = Gold, fontSize = 14.sp, fontWeight = FontWeight.Bold) }
                }
            }
        }
    }
}
