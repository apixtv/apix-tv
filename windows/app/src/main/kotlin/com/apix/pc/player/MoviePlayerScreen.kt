package com.apix.pc.player

import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import android.content.DesktopApp
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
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
import com.apix.app.PlaybackProgressStore
import com.apix.app.ui.Home.Movies.player.ApixUnifiedPlayback
import com.apix.app.ui.screens.EpisodeNavigator
import com.apix.app.ui.screens.EpisodesDrawer
import com.apix.pc.data.ServerOption
import com.apix.pc.data.StreamConfig
import com.apix.pc.data.SubtitleTrack
import com.apix.pc.player.subtitles.Cue
import com.apix.pc.player.subtitles.SubtitleAppearance
import com.apix.pc.player.subtitles.SubtitleCues
import com.apix.pc.player.subtitles.SubtitleDialog
import com.apix.pc.player.subtitles.SubtitleOverlay
import com.apix.pc.player.vlc.VlcEngine
import com.apix.pc.ui.LocalAppWindowState
import com.apix.pc.ui.theme.Gold
import com.apix.pc.ui.theme.MediumRed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * The movies / series / anime player on Windows. It speaks the same progressive JSON contract
 * as Android's MoviePlaybackScreen (ApixUnifiedPlayback.streamUpdates): it opens in the
 * "waiting for sources" state, starts the first server as soon as one arrives, and merges every
 * later server and subtitle into the open player without restarting the video. Progress is
 * saved per title/episode (PlaybackProgressStore) and resumed on the next play.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun MoviePlayerScreen(onClose: () -> Unit) {
    val raw by ApixUnifiedPlayback.streamUpdates.collectAsState()
    val parsed = remember(raw) { raw?.let { runCatching { MovieStream.parse(it) }.getOrNull() } }

    // Everything below is keyed by the progress key: switching episode inside the player resets it.
    var session by remember { mutableStateOf<MovieStream?>(null) }
    LaunchedEffect(parsed) { if (parsed != null) session = parsed }
    val current = session

    val engine = remember { VlcEngine() }
    DisposableEffect(Unit) { onDispose { engine.release() } }
    val scope = rememberCoroutineScope()
    val episodeNav by EpisodeNavigator.state.collectAsState()

    if (!engine.available) {
        Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(engine.unavailableReason ?: "محرك الفيديو غير متاح.", color = Color.White, fontSize = 16.sp, textAlign = TextAlign.Center)
                Spacer(Modifier.height(16.dp))
                Button(onClick = onClose, colors = ButtonDefaults.buttonColors(containerColor = Gold)) { Text("رجوع", color = Color.Black) }
            }
        }
        return
    }

    val key = current?.progressKey
    var started by remember(key) { mutableStateOf(false) }
    var currentServerId by remember(key) { mutableStateOf<String?>(null) }
    var currentUrl by remember(key) { mutableStateOf<String?>(null) }
    val triedServers = remember(key) { mutableStateListOf<String>() }
    var errorMessage by remember(key) { mutableStateOf<String?>(null) }
    var showErrorDialog by remember { mutableStateOf(false) }
    var showControls by remember { mutableStateOf(true) }
    var controlsResetKey by remember { mutableStateOf(0L) }
    var showServerDialog by remember { mutableStateOf(false) }
    var showTrackDialog by remember { mutableStateOf(false) }
    var showSubtitleDialog by remember { mutableStateOf(false) }
    var showEpisodes by remember { mutableStateOf(false) }
    var resizeMode by remember { mutableStateOf(0) }
    var appearance by remember { mutableStateOf(SubtitleAppearance.load()) }
    // Subtitle delay is temporary for the current title only (never saved to the appearance).
    var subtitleDelayMs by remember(key) { mutableStateOf(0) }
    var activeSubtitleUrl by remember(key) { mutableStateOf<String?>(null) }
    var userPickedSubtitle by remember(key) { mutableStateOf(false) }
    var cues by remember(key) { mutableStateOf<List<Cue>>(emptyList()) }
    var qualities by remember(key) { mutableStateOf<List<HlsQuality>>(emptyList()) }
    var selectedQualityUrl by remember(key) { mutableStateOf<String?>(null) }

    val servers = current?.servers.orEmpty()
    val currentServer = servers.firstOrNull { it.id == currentServerId }
    val anyDialog = showServerDialog || showTrackDialog || showSubtitleDialog || showEpisodes || showErrorDialog

    fun saveProgress() {
        val s = current ?: return
        val k = s.progressKey ?: return
        if (!started || engine.durationMs <= 0) return
        runCatching { PlaybackProgressStore.save(DesktopApp, k, s.title, engine.positionMs, engine.durationMs, s.isMovie) }
    }

    fun play(server: MovieStream.Server, url: String = server.url, startAt: Long = 0L) {
        errorMessage = null
        selectedQualityUrl = null
        currentServerId = server.id
        currentUrl = url
        if (!triedServers.contains(server.id)) triedServers.add(server.id)
        engine.play(url, server.headers, startAt)
        scope.launch { qualities = withContext(Dispatchers.IO) { HlsQualities.load(url, server.headers) } }
    }

    // Episode switch inside the player: stop the old video and wait for the new sources.
    LaunchedEffect(key) { if (started) engine.stop() }

    // First server that arrives starts playback (resuming where the viewer left off).
    LaunchedEffect(key, servers.size) {
        val s = current ?: return@LaunchedEffect
        if (started || servers.isEmpty()) return@LaunchedEffect
        val first = servers.first()
        val resume = s.progressKey?.let { runCatching { PlaybackProgressStore.position(DesktopApp, it) }.getOrDefault(0L) } ?: 0L
        started = true
        play(first, startAt = maxOf(resume, s.startPositionMs))
    }

    // Arabic first, automatically, until the viewer picks a track themselves.
    // Subtitles the viewer added (link / file) stay listed for this title across servers.
    val addedSubtitles = remember(key) { mutableStateListOf<SubtitleTrack>() }
    val subtitles = (addedSubtitles + current?.subtitles.orEmpty()).distinctBy { it.url }
    LaunchedEffect(key, subtitles.size) {
        if (userPickedSubtitle || subtitles.isEmpty()) return@LaunchedEffect
        val pick = subtitles.firstOrNull { it.language.startsWith("ar") } ?: if (activeSubtitleUrl == null) subtitles.first() else null
        if (pick == null || pick.url == activeSubtitleUrl) return@LaunchedEffect
        activeSubtitleUrl = pick.url
        cues = withContext(Dispatchers.IO) { runCatching { SubtitleCues.load(pick, currentServer?.headers.orEmpty()) }.getOrDefault(emptyList()) }
    }

    // Save the watch position every 5 s and when leaving.
    LaunchedEffect(key, started) {
        while (started) { delay(5_000); saveProgress() }
    }
    DisposableEffect(key) { onDispose { saveProgress() } }

    // Automatic recovery like Android: retry, then walk to the next server not tried yet.
    LaunchedEffect(engine.hasError, engine.playbackGeneration) {
        if (!engine.hasError) return@LaunchedEffect
        errorMessage = "تعذر تشغيل هذا السيرفر\n" + (engine.errorText ?: "")
        delay(2500)
        if (!engine.hasError) return@LaunchedEffect
        val next = servers.firstOrNull { it.id !in triedServers }
        if (next != null) play(next)
    }

    LaunchedEffect(showControls, controlsResetKey, anyDialog, engine.isPlaying) {
        if (showControls && !anyDialog && engine.isPlaying) { delay(4000); showControls = false }
    }
    fun poke() { showControls = true; controlsResetKey = System.nanoTime() }

    val windowState = LocalAppWindowState.current
    fun toggleFullscreen() {
        windowState ?: return
        windowState.placement = if (windowState.placement == WindowPlacement.Fullscreen) WindowPlacement.Floating else WindowPlacement.Fullscreen
    }
    fun close() {
        saveProgress()
        engine.stop()
        if (windowState?.placement == WindowPlacement.Fullscreen) windowState.placement = WindowPlacement.Floating
        onClose()
    }

    val rootFocus = remember { FocusRequester() }
    LaunchedEffect(anyDialog) { if (!anyDialog) runCatching { rootFocus.requestFocus() } }

    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .focusRequester(rootFocus)
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown || anyDialog) return@onPreviewKeyEvent false
                when (e.key) {
                    Key.Spacebar, Key.K, Key.MediaPlayPause, Key.Enter -> { engine.togglePlay(); poke(); true }
                    Key.DirectionRight -> { if (engine.isSeekable) engine.seekBy(10_000); poke(); true }
                    Key.DirectionLeft -> { if (engine.isSeekable) engine.seekBy(-10_000); poke(); true }
                    Key.DirectionUp -> { engine.changeVolume(engine.volume + 10); poke(); true }
                    Key.DirectionDown -> { engine.changeVolume(engine.volume - 10); poke(); true }
                    Key.F, Key.F11 -> { toggleFullscreen(); true }
                    Key.M -> { engine.setMuted(true); true }
                    Key.Escape -> {
                        when {
                            windowState?.placement == WindowPlacement.Fullscreen -> toggleFullscreen()
                            showControls -> close()
                            else -> poke()
                        }
                        true
                    }
                    Key.Backspace -> { close(); true }
                    else -> false
                }
            }
            .focusable()
            .onPointerEvent(PointerEventType.Move) { poke() }
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { if (showControls) showControls = false else poke() },
                    onDoubleTap = { toggleFullscreen() },
                )
            }
    ) {
        val frame = engine.frame
        if (started) Canvas(Modifier.fillMaxSize()) {
            val img = frame ?: return@Canvas
            val sw = img.width.toFloat(); val sh = img.height.toFloat()
            if (sw <= 0 || sh <= 0) return@Canvas
            val (dw, dh) = when (resizeMode) {
                1 -> size.width to size.height
                2 -> { val s = maxOf(size.width / sw, size.height / sh); sw * s to sh * s }
                else -> { val s = minOf(size.width / sw, size.height / sh); sw * s to sh * s }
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
        if (HdrSettings.active && started) HdrColorLayer(Modifier.fillMaxSize())

        val cueText by remember(cues, subtitleDelayMs) {
            derivedStateOf { SubtitleCues.at(cues, engine.positionMs - subtitleDelayMs) }
        }
        if (started) SubtitleOverlay(cueText, appearance)

        // Waiting for sources / no source found
        if (!started) {
            Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if (current?.sourceError != null) {
                    Text(current.sourceError, color = Color.White, fontSize = 16.sp, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = { close() }, colors = ButtonDefaults.buttonColors(containerColor = Gold)) { Text("رجوع", color = Color.Black) }
                } else {
                    CircularProgressIndicator(color = Gold, strokeWidth = 3.dp, modifier = Modifier.size(46.dp))
                    Spacer(Modifier.height(16.dp))
                    Text(current?.title.orEmpty(), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(6.dp))
                    Text("يتم جلب السيرفرات والترجمات…", color = Color.White.copy(0.7f), fontSize = 13.sp)
                }
            }
        } else if (engine.isBuffering || (engine.hasError && errorMessage != null)) {
            CircularProgressIndicator(color = MediumRed, strokeWidth = 3.dp, modifier = Modifier.size(44.dp).align(Alignment.Center))
        }

        AnimatedVisibility(visible = showControls || !started, enter = fadeIn(), exit = fadeOut()) {
            Box(Modifier.fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth().align(Alignment.TopCenter)
                        .background(Brush.verticalGradient(listOf(Color.Black.copy(0.7f), Color.Transparent)))
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
                ) {
                    PlayerControlButton(icon = BackOutlineIcon, contentDescription = "Back", size = 36, onClick = { close() })
                    Column(horizontalAlignment = Alignment.End) {
                        Text(current?.title.orEmpty(), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 420.dp))
                        currentServer?.let { Text(it.name, color = Gold, fontSize = 12.sp, maxLines = 1) }
                    }
                }
                if (started) Column(
                    Modifier.fillMaxWidth().align(Alignment.BottomCenter)
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(0.8f))))
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    val duration = engine.durationMs
                    val position = engine.positionMs
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(formatPlayerTime(position), color = Color.White, fontSize = 14.sp, maxLines = 1, modifier = Modifier.padding(end = 8.dp))
                        CinematicProgressBar(
                            position = position, bufferedPosition = position, duration = duration,
                            onSeek = { if (engine.isSeekable) engine.seekTo(it) },
                            modifier = Modifier.weight(1f).focusable()
                        )
                        Text(formatPlayerTime(duration), color = Color.White, fontSize = 14.sp, maxLines = 1, modifier = Modifier.padding(start = 8.dp))
                    }
                    Spacer(Modifier.height(4.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            PlayerControlButton(icon = RewindOutlineIcon, contentDescription = "Rewind", size = 38, onClick = { engine.seekBy(-10_000); poke() })
                            PlayerControlButton(icon = if (engine.isPlaying) PauseOutlineIcon else PlayOutlineIcon, contentDescription = "Play/Pause", size = 44, onClick = { engine.togglePlay(); poke() })
                            PlayerControlButton(icon = ForwardOutlineIcon, contentDescription = "Forward", size = 38, onClick = { engine.seekBy(10_000); poke() })
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (errorMessage != null) PlayerControlButton(icon = Icons.Default.Info, contentDescription = "معلومات الخطأ", size = 28) { showErrorDialog = true }
                            val nav = episodeNav
                            if (nav != null) {
                                nav.next()?.let { (se, ep) ->
                                    PlayerControlButton(icon = Icons.Default.SkipNext, contentDescription = "الحلقة التالية", size = 32) { saveProgress(); nav.onPlay(se, ep) }
                                }
                                PlayerControlButton(icon = Icons.Default.VideoLibrary, contentDescription = "الحلقات", size = 32) { showEpisodes = true }
                            }
                            if (servers.isNotEmpty()) PlayerControlButton(icon = CastOutlineIcon, contentDescription = "Server", size = 32) { showServerDialog = true }
                            PlayerControlButton(icon = Icons.Default.ClosedCaption, contentDescription = "Subtitles", size = 32) { showSubtitleDialog = true }
                            if (HdrSettings.buttonEnabled) HdrToggleButton(on = HdrSettings.userOn, size = 32) { HdrSettings.toggle(); poke() }
                            PlayerControlButton(icon = SettingsOutlineIcon, contentDescription = "Quality", size = 32) { showTrackDialog = true }
                            PlayerControlButton(icon = ResizeOutlineIcon, contentDescription = "Resize", size = 32) { resizeMode = (resizeMode + 1) % 3 }
                            PlayerControlButton(
                                icon = if (windowState?.placement == WindowPlacement.Fullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                                contentDescription = "Fullscreen", size = 32
                            ) { toggleFullscreen() }
                        }
                    }
                }
            }
        }

        if (showErrorDialog && errorMessage != null) {
            AlertDialog(
                onDismissRequest = { showErrorDialog = false },
                title = { Text("تفاصيل الخطأ", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp) },
                text = { Text(errorMessage.orEmpty(), color = Color(0xFFE0E0E0), fontSize = 13.sp) },
                confirmButton = { Button(onClick = { showErrorDialog = false }, colors = ButtonDefaults.buttonColors(containerColor = MediumRed)) { Text("إغلاق", color = Color.White) } },
                containerColor = Color(0xFF1E1E1E),
            )
        }
        if (showServerDialog && servers.isNotEmpty()) {
            ServerSelectionDialog(
                servers = servers.map { ServerOption(it.name, it.url) }, currentUrl = currentServer?.url ?: "",
                onSelect = { opt ->
                    showServerDialog = false
                    servers.firstOrNull { it.url == opt.url }?.let { s ->
                        val at = if (engine.isSeekable) engine.positionMs else 0L
                        play(s, startAt = at)
                    }
                },
                onDismiss = { showServerDialog = false }
            )
        }
        if (showTrackDialog) {
            // Qualities: the HLS master's renditions, or the server's own variants (one per quality).
            val variantQualities = currentServer?.variants?.takeIf { it.size > 1 }?.map { HlsQuality(it.name, it.quality, 0L, it.url) }
            VlcTrackSelectionDialog(
                qualities = variantQualities ?: qualities,
                selectedQualityUrl = selectedQualityUrl,
                onQuality = { q ->
                    val s = currentServer ?: return@VlcTrackSelectionDialog
                    val at = if (engine.isSeekable) engine.positionMs else 0L
                    if (q == null) play(s, startAt = at)
                    else { selectedQualityUrl = q.url; engine.play(q.url, s.headers, at) }
                },
                audioTracks = engine.audioTracks.map { it.id to it.label },
                selectedAudio = engine.selectedAudio,
                onAudio = { engine.selectAudio(it) },
                onDismiss = { showTrackDialog = false },
            )
        }
        if (showSubtitleDialog) {
            SubtitleDialog(
                tracks = subtitles,
                activeUrl = activeSubtitleUrl,
                appearance = appearance,
                onAppearance = { appearance = it; it.save() },
                onSelect = { track ->
                    userPickedSubtitle = true
                    activeSubtitleUrl = track?.url
                    cues = emptyList()
                    if (track != null) scope.launch {
                        cues = withContext(Dispatchers.IO) { runCatching { SubtitleCues.load(track, currentServer?.headers.orEmpty()) }.getOrDefault(emptyList()) }
                    }
                },
                onDismiss = { showSubtitleDialog = false },
                subtitleDelayMs = subtitleDelayMs,
                onSubtitleDelayChange = { subtitleDelayMs = it },
                onAddExternal = { track ->
                    if (addedSubtitles.none { it.url == track.url }) addedSubtitles.add(0, track)
                    userPickedSubtitle = true
                    showSubtitleDialog = false
                    activeSubtitleUrl = track.url
                    cues = emptyList()
                    scope.launch {
                        cues = withContext(Dispatchers.IO) { runCatching { SubtitleCues.load(track, currentServer?.headers.orEmpty()) }.getOrDefault(emptyList()) }
                    }
                },
            )
        }
        val nav = episodeNav
        if (showEpisodes && nav != null) {
            EpisodesDrawer(state = nav, onSelect = { se, ep -> showEpisodes = false; saveProgress(); nav.onPlay(se, ep) }, onDismiss = { showEpisodes = false })
        }
    }
}

/** Parsed form of the player JSON built by ApixUnifiedPlayback.buildConfigJson. */
data class MovieStream(
    val title: String,
    val progressKey: String?,
    val isMovie: Boolean,
    val startPositionMs: Long,
    val sourceError: String?,
    val servers: List<Server>,
    val subtitles: List<SubtitleTrack>,
) {
    data class Variant(val name: String, val url: String, val quality: Int)
    data class Server(val id: String, val name: String, val url: String, val headers: Map<String, String>, val variants: List<Variant>, val drm: JSONObject?)

    companion object {
        private fun headers(o: JSONObject?): Map<String, String> = buildMap {
            o ?: return@buildMap
            o.keys().forEach { k -> o.optString(k).takeIf { it.isNotBlank() }?.let { put(k, it) } }
        }

        fun parse(json: String): MovieStream {
            val o = JSONObject(json)
            val rootHeaders = headers(o.optJSONObject("headers")) + headers(o.optJSONObject("customHeaders"))
            val servers = mutableListOf<Server>()
            o.optJSONArray("servers")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val s = arr.optJSONObject(i) ?: continue
                    val h = LinkedHashMap<String, String>()
                    s.optString("userAgent").takeIf { it.isNotBlank() }?.let { h["User-Agent"] = it }
                    s.optString("referer").takeIf { it.isNotBlank() }?.let { h["Referer"] = it }
                    h.putAll(headers(s.optJSONObject("headers")))
                    val variants = mutableListOf<Variant>()
                    var variantHeaders: Map<String, String> = emptyMap()
                    var drm: JSONObject? = null
                    s.optJSONArray("variants")?.let { va ->
                        for (j in 0 until va.length()) {
                            val v = va.optJSONObject(j) ?: continue
                            val url = v.optString("url"); if (url.isBlank()) continue
                            if (j == 0) { variantHeaders = headers(v.optJSONObject("headers")); drm = v.optJSONObject("drm") }
                            val q = v.optInt("quality", 0)
                            variants += Variant(v.optString("name").ifBlank { if (q > 0) "${q}p" else "Auto" }, url, q)
                        }
                    }
                    val url = s.optString("url").ifBlank { variants.firstOrNull()?.url.orEmpty() }
                    if (url.isBlank()) continue
                    servers += Server(
                        id = s.optString("id").ifBlank { url },
                        name = s.optString("name").ifBlank { "سيرفر ${servers.size + 1}" },
                        url = url, headers = h + variantHeaders, variants = variants, drm = drm,
                    )
                }
            }
            if (servers.isEmpty() && o.optString("url").isNotBlank() && !o.optBoolean("waitingForSources")) {
                servers += Server("main", "سيرفر رئيسي 1", o.optString("url"), rootHeaders, emptyList(), o.optJSONObject("drm"))
            }
            val subs = mutableListOf<SubtitleTrack>()
            o.optJSONArray("subtitleTracks")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val t = arr.optJSONObject(i) ?: continue
                    val url = t.optString("url"); if (url.isBlank()) continue
                    subs += SubtitleTrack(
                        url = url,
                        language = t.optString("language").ifBlank { if (t.optString("name").contains("عرب")) "ar" else "und" },
                        label = t.optString("name"),
                        headers = headers(t.optJSONObject("headers")),
                        source = t.optString("source"),
                    )
                }
            }
            return MovieStream(
                title = o.optString("title"),
                progressKey = o.optString("progressKey").takeIf { it.isNotBlank() && it != "null" },
                isMovie = o.optBoolean("isMovie", false),
                startPositionMs = o.optLong("startPositionMs", 0L),
                sourceError = o.optString("sourceError").takeIf { it.isNotBlank() },
                servers = servers,
                subtitles = subs,
            )
        }
    }
}
