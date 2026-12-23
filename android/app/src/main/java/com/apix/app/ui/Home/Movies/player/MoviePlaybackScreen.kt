package com.apix.app.ui.Home.Movies.player

import android.content.Context
import com.apix.app.data.*
import org.json.JSONObject
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import com.apix.app.ui.screens.PlayerScreen
import com.apix.app.ui.screens.ENGINE_NATIVE
import com.apix.app.ui.screens.ENGINE_HYBRID
import com.apix.app.player.PlaybackUpdates

@Composable
fun MoviePlaybackScreen(initialJson: String? = null, onBack: () -> Unit) {
    val context = LocalContext.current
    val update by ApixUnifiedPlayback.streamUpdates.collectAsState()
    var config by remember { mutableStateOf<PlayerConfig?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var currentKey by remember { mutableStateOf<String?>(null) }
    var pendingResumePosition by remember { mutableStateOf<Long?>(null) }
    var pendingConfig by remember { mutableStateOf<PlayerConfig?>(null) }
    var activeEngine by remember { mutableStateOf(ENGINE_NATIVE) }
    BackHandler { onBack() }
    DisposableEffect(Unit) { onDispose { ApixUnifiedPlayback.cancel(); com.apix.app.ui.screens.EpisodeNavigator.clear() } }
    LaunchedEffect(update, initialJson) {
        val payload = update ?: initialJson ?: return@LaunchedEffect
        runCatching {
            val root = JSONObject(payload)
            val key = root.optString("progressKey").takeIf { it.isNotBlank() && it != "null" }
            if (key != null && key != currentKey) {
                // A different episode was requested from inside the player: start fresh.
                if (currentKey != null) {
                    config = null
                    activeEngine = ENGINE_NATIVE
                }
                currentKey = key
                pendingConfig = null
                pendingResumePosition = if (root.optBoolean("isVod", true))
                    com.apix.app.PlaybackProgressStore.record(context, key)?.positionMs
                else null
            }
            when {
                root.has("sourceError") -> error = root.optString("sourceError")
                root.optBoolean("waitingForSources") -> Unit
                else -> {
                    val incoming = parseMovieConfig(root, context)
                    incoming.progressKey = key
                    incoming.isMovie = root.optBoolean("isMovie", false)
                    require(incoming.url.isNotBlank()) { "لم يتم العثور على مصدر مشاهدة متاح" }
                    val active = config
                    if (active == null) {
                        if (pendingResumePosition != null) {
                            pendingConfig = incoming
                        } else {
                            config = incoming
                            activeEngine = when (incoming.actionType) {
                                "shaka_web", "jw_web" -> ENGINE_HYBRID
                                else -> ENGINE_NATIVE
                            }
                        }
                    } else {
                        // Progressive updates add servers. Do not reset the user's current
                        // player engine merely because a later source arrived.
                        config = PlaybackUpdates.metadata(active, incoming)
                    }
                    error = null
                }
            }
        }.onFailure { error = it.message ?: "تعذر فتح المشغل" }
    }
    val resumePosition = pendingResumePosition
    val resumeConfig = pendingConfig
    val resumeTheme = com.apix.app.theme.themeFor("player.resume")
    if (resumePosition != null && resumeConfig != null && resumeTheme != null) {
        val engineOf = { c: PlayerConfig -> if (c.actionType == "shaka_web" || c.actionType == "jw_web") ENGINE_HYBRID else ENGINE_NATIVE }
        val fromStart = {
            config = resumeConfig.copy(startPositionMs = 0L); activeEngine = engineOf(resumeConfig)
            pendingConfig = null; pendingResumePosition = null
        }
        com.apix.app.theme.ThemedAppScreen(resumeTheme, "player.resume", mapOf("resume" to mapOf(
            "isMovie" to resumeConfig.isMovie, "isEpisode" to !resumeConfig.isMovie,
            "title" to (if (resumeConfig.isMovie) "متابعة الفيلم؟" else "متابعة الحلقة؟"),
            "workTitle" to resumeConfig.title.orEmpty(),
            "position" to resumePosition, "positionText" to com.apix.app.PlaybackProgressStore.formatTime(resumePosition),
            "message" to "وجدنا موضع المشاهدة السابق: ${com.apix.app.PlaybackProgressStore.formatTime(resumePosition)}",
            "continueLabel" to "أكمل من حيث وصلت",
            "restartLabel" to (if (resumeConfig.isMovie) "ابدأ الفيلم من البداية" else "ابدأ الحلقة من البداية"),
        )), mapOf(
            "resume.continue" to com.apix.app.theme.themeAct {
                config = resumeConfig.copy(startPositionMs = resumePosition); activeEngine = engineOf(resumeConfig)
                pendingConfig = null; pendingResumePosition = null
            },
            "resume.restart" to com.apix.app.theme.themeAct {
                com.apix.app.PlaybackProgressStore.clear(context, resumeConfig.progressKey ?: ""); fromStart()
            },
            // Back = dismiss, exactly like the classic dialog: start from 0 but keep the saved position.
            "navigation.back" to com.apix.app.theme.themeAct { fromStart() },
        ))
        BackHandler { fromStart() }
    } else if (resumePosition != null && resumeConfig != null) {
        AlertDialog(
            onDismissRequest = {
                val item = resumeConfig
                if (item != null) {
                    config = item.copy(startPositionMs = 0L)
                    activeEngine = if (item.actionType == "shaka_web" || item.actionType == "jw_web") ENGINE_HYBRID else ENGINE_NATIVE
                }
                pendingConfig = null
                pendingResumePosition = null
            },
            title = { Text(if (resumeConfig.isMovie) "متابعة الفيلم؟" else "متابعة الحلقة؟") },
            text = { Text("وجدنا موضع المشاهدة السابق: ${com.apix.app.PlaybackProgressStore.formatTime(resumePosition)}") },
            confirmButton = {
                TextButton(onClick = {
                    config = resumeConfig.copy(startPositionMs = resumePosition)
                    activeEngine = if (resumeConfig.actionType == "shaka_web" || resumeConfig.actionType == "jw_web") ENGINE_HYBRID else ENGINE_NATIVE
                    pendingConfig = null
                    pendingResumePosition = null
                }) { Text("أكمل من حيث وصلت") }
            },
            dismissButton = {
                TextButton(onClick = {
                    com.apix.app.PlaybackProgressStore.clear(context, resumeConfig.progressKey ?: "")
                    config = resumeConfig.copy(startPositionMs = 0L)
                    activeEngine = if (resumeConfig.actionType == "shaka_web" || resumeConfig.actionType == "jw_web") ENGINE_HYBRID else ENGINE_NATIVE
                    pendingConfig = null
                    pendingResumePosition = null
                }) { Text(if (resumeConfig.isMovie) "ابدأ الفيلم من البداية" else "ابدأ الحلقة من البداية") }
            },
        )
    }
    val active = config
    if (active != null) {
        // A JW <-> Shaka switch keeps the same broad Hybrid engine but requires a fresh
        // WebView/player instance with the selected source's implementation.
        key(currentKey, activeEngine, active.actionType, active.hybridPlayerType) {
            if (activeEngine == ENGINE_HYBRID) {
                com.apix.app.ui.screens.HybridPlayerScreen(
                    config = active,
                    onBack = onBack,
                    onSwitchEngine = { nextConfig, engine ->
                        config = nextConfig
                        activeEngine = if (engine == ENGINE_HYBRID) ENGINE_HYBRID else ENGINE_NATIVE
                    },
                )
            } else {
                PlayerScreen(
                    config = active,
                    onBack = onBack,
                    onSwitchEngine = { nextConfig, engine ->
                        config = nextConfig
                        activeEngine = if (engine == ENGINE_HYBRID) ENGINE_HYBRID else ENGINE_NATIVE
                    },
                )
            }
        }
    } else {
        // Same look as the start-up splash (logo + thin bar), styled by the theme's `ui.loader`.
        com.apix.app.theme.ApixLoadingScreen(status = "جاري جلب مصادر المشاهدة", error = error, onBack = onBack)
    }
}

fun parseMovieConfig(root: JSONObject, context: Context? = null): PlayerConfig {
    fun headers(obj: JSONObject?): Map<String, String> = buildMap {
        obj?.keys()?.forEach { put(it, obj.optString(it)) }
    }
    val common = headers(root.optJSONObject("headers")) + headers(root.optJSONObject("customHeaders"))
    val servers = root.optJSONArray("servers")
    val fallbacks = mutableListOf<FallbackServer>()
    var defaultQualityTracks: List<VideoQuality>? = null

    for (i in 0 until (servers?.length() ?: 0)) {
        val server = servers?.optJSONObject(i) ?: continue
        val serverName = server.optString("name").ifBlank { "سيرفر " + (i + 1) }
        val variants = server.optJSONArray("variants")
        val srvHeaders = if (server.has("headers")) headers(server.optJSONObject("headers")) else common
        val serverQualities = mutableListOf<VideoQuality>()
        val variantDrmJson = HashMap<String, JSONObject?>()
        var primaryUrl: String? = null
        var primaryDrm: JSONObject? = null
        var primaryHeaders: Map<String, String> = srvHeaders

        for (j in 0 until (variants?.length() ?: 0)) {
            val variant = variants?.optJSONObject(j) ?: continue
            val vUrl = variant.optString("url")
            if (vUrl.isBlank()) continue
            val vHeaders = srvHeaders + headers(variant.optJSONObject("headers"))
            val qNum = variant.optInt("quality", 0)
            val qName = variant.optString("name").ifBlank { if (qNum > 0) "${qNum}p" else "Auto" }
            val vDrm = variant.optJSONObject("drm") ?: server.optJSONObject("drm")

            variantDrmJson[vUrl] = vDrm
            serverQualities.add(VideoQuality(
                name = qName,
                url = vUrl,
                quality = qNum,
                headers = vHeaders,
                drm = vDrm?.let { PlayerDrm(it.optString("licenseUrl"), it.optString("scheme"), it.optString("keyId"), it.optString("key")) },
            ))
            if (primaryUrl == null) {
                primaryUrl = vUrl
                primaryDrm = vDrm
                primaryHeaders = vHeaders
            }
        }

        // A worker may return the player's simple single-server JSON (url + headers),
        // or the richer multi-server JSON. Parse both without requiring variants[].
        if (primaryUrl == null) {
            val directServerUrl = server.optString("url")
            if (directServerUrl.isNotBlank()) {
                val directHeaders = srvHeaders
                val directDrm = server.optJSONObject("drm")
                serverQualities.add(VideoQuality(
                    name = "Auto",
                    url = directServerUrl,
                    quality = server.optInt("quality", 0),
                    headers = directHeaders,
                    drm = directDrm?.let { PlayerDrm(it.optString("licenseUrl"), it.optString("scheme"), it.optString("keyId"), it.optString("key")) },
                ))
                primaryUrl = directServerUrl
                primaryDrm = directDrm
                primaryHeaders = directHeaders
            }
        }

        if (primaryUrl != null) {
            val sortedQualities = serverQualities.sortedByDescending { it.quality }
            // "تلقائي" is the default: start every server on the quality Auto picks for this
            // device/connection (never 4K on devices without a 4K decoder) instead of the highest.
            if (sortedQualities.size > 1) {
                val auto = com.apix.app.player.VideoQualityPolicy.pickAuto(context, sortedQualities)
                if (auto != null && auto.url.isNotBlank()) {
                    primaryUrl = auto.url
                    primaryHeaders = auto.headers ?: primaryHeaders
                    if (variantDrmJson.containsKey(auto.url)) primaryDrm = variantDrmJson[auto.url]
                }
            }
            val explicitQualities = sortedQualities.filter { it.quality > 0 }
            if (i == 0 && explicitQualities.size > 1) {
                defaultQualityTracks = explicitQualities
            }
            val serverAudio = server.optJSONArray("audioSources")?.let { arr ->
                (0 until arr.length()).mapNotNull { index ->
                    val row = arr.optJSONObject(index) ?: return@mapNotNull null
                    val audioUrl = row.optString("url").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    AudioSource(row.optString("name").ifBlank { "صوت ${index + 1}" }, audioUrl)
                }
            }
            val serverSubtitles = server.optJSONArray("subtitleTracks")?.let { arr ->
                (0 until arr.length()).mapNotNull { index ->
                    val row = arr.optJSONObject(index) ?: return@mapNotNull null
                    val subtitleUrl = row.optString("url").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    SubtitleTrack(
                        url = subtitleUrl,
                        language = row.optString("language", "und"),
                        label = row.optString("name", "ترجمة"),
                        mimeType = row.optString("mimeType"),
                        headers = headers(row.optJSONObject("headers")),
                        source = row.optString("source", "internal"),
                    )
                }
            }
            fallbacks.add(FallbackServer(
                id = server.optString("id").ifBlank { "srv_" + i },
                name = serverName,
                url = primaryUrl,
                playerType = server.optString("playerType").takeIf { it.isNotBlank() },
                userAgent = primaryHeaders.entries.firstOrNull { it.key.equals("User-Agent", true) }?.value,
                referer = primaryHeaders.entries.firstOrNull { it.key.equals("Referer", true) }?.value,
                cookie = primaryHeaders.entries.firstOrNull { it.key.equals("Cookie", true) }?.value,
                origin = primaryHeaders.entries.firstOrNull { it.key.equals("Origin", true) }?.value,
                customHeaders = primaryHeaders.map { CustomHeader(it.key, it.value) },
                drmKeyId = primaryDrm?.optString("keyId"),
                drmKey = primaryDrm?.optString("key"),
                drmScheme = primaryDrm?.optString("scheme"),
                drmLicenseUrl = primaryDrm?.optString("licenseUrl"),
                drmLicenseHeaders = headers(server.optJSONObject("drmLicenseHeaders")).map { CustomHeader(it.key, it.value) },
                qualities = sortedQualities,
                backupUrl = server.optString("backupUrl").takeIf { it.isNotBlank() },
                subtitleUrl = server.optString("subtitleUrl").takeIf { it.isNotBlank() },
                audioSources = serverAudio,
                subtitleTracks = serverSubtitles,
                forcedAspectRatio = server.optString("forcedAspectRatio").takeIf { it.isNotBlank() },
                lockAspectRatio = if (server.has("lockAspectRatio")) server.optBoolean("lockAspectRatio") else null,
                webViewOrientation = server.optString("webViewOrientation").takeIf { it.isNotBlank() },
                group = server.optString("group").takeIf { it.isNotBlank() },
            ))
        }
    }

    val tracks = root.optJSONArray("subtitleTracks")
    val subtitles = (0 until (tracks?.length() ?: 0)).mapNotNull { i ->
        tracks?.optJSONObject(i)?.let {
            val u = it.optString("url")
            if (u.isBlank()) null
            else SubtitleTrack(
                url = u,
                language = it.optString("language", "und"),
                label = it.optString("name"),
                mimeType = it.optString("mimeType"),
                headers = headers(it.optJSONObject("headers")),
                source = it.optString("source"),
            )
        }
    }
    val allServerSubtitles = fallbacks.flatMap { it.subtitleTracks.orEmpty() }
    val unifiedSubtitles = (subtitles + allServerSubtitles)
        .filter { it.url.isNotBlank() }
        .distinctBy { it.url }

    val fallbacksWithUnifiedSubs = fallbacks.map { fb ->
        val merged = (fb.subtitleTracks.orEmpty() + unifiedSubtitles).distinctBy { it.url }
        fb.copy(subtitleTracks = merged)
    }

    val autoSubUrl = root.optString("subtitleUrl").ifBlank {
        unifiedSubtitles.firstOrNull { it.language.lowercase().startsWith("ar") }?.url
            ?: unifiedSubtitles.firstOrNull()?.url.orEmpty()
    }

    val rootUrl = root.optString("url").ifBlank { fallbacks.firstOrNull()?.url.orEmpty() }
    val actionType = root.optString("actionType").ifBlank { "native" }
    val rootAudioSources = root.optJSONArray("audioSources")?.let { arr ->
        (0 until arr.length()).mapNotNull { index ->
            val row = arr.optJSONObject(index) ?: return@mapNotNull null
            val audioUrl = row.optString("url").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            com.apix.app.data.AudioSource(row.optString("name").ifBlank { "صوت ${index + 1}" }, audioUrl)
        }
    }
    return PlayerConfig(
        url = rootUrl,
        title = root.optString("title"),
        actionType = actionType,
        hybridPlayerType = if (actionType == "jw_web") "jw" else "shaka",
        webViewOrientation = root.optString("webViewOrientation").takeIf { it.isNotBlank() },
        headers = PlayerHeaders(common["User-Agent"], common["Referer"], common["Cookie"], common["Origin"]),
        customHeaders = common,
        drm = root.optJSONObject("drm")?.let { PlayerDrm(it.optString("licenseUrl"), it.optString("scheme"), it.optString("keyId"), it.optString("key")) },
        drmLicenseHeaders = headers(root.optJSONObject("drmLicenseHeaders")),
        fallbackServers = fallbacksWithUnifiedSubs,
        backupUrl = root.optString("backupUrl").takeIf { it.isNotBlank() },
        audioSources = rootAudioSources,
        subtitleUrl = autoSubUrl.ifBlank { root.optString("subtitleUrl").takeIf { it.isNotBlank() } },
        forcedAspectRatio = root.optString("forcedAspectRatio").takeIf { it.isNotBlank() } ?: "fill",
        lockAspectRatio = root.optBoolean("lockAspectRatio", false),
        subtitles = unifiedSubtitles,
        videoQualities = defaultQualityTracks,
        startPositionMs = root.optLong("startPositionMs"),
        useLocalProxy = false
    )
}
