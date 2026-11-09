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
import com.apix.app.ui.screens.PlayerScreen
import com.apix.app.player.PlaybackUpdates

@Composable
fun MoviePlaybackScreen(initialJson: String? = null, onBack: () -> Unit) {
    val update by ApixUnifiedPlayback.streamUpdates.collectAsState()
    var config by remember { mutableStateOf<PlayerConfig?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var currentKey by remember { mutableStateOf<String?>(null) }
    BackHandler { onBack() }
    DisposableEffect(Unit) { onDispose { ApixUnifiedPlayback.cancel(); com.apix.app.ui.screens.EpisodeNavigator.clear() } }
    LaunchedEffect(update, initialJson) {
        val payload = update ?: initialJson ?: return@LaunchedEffect
        runCatching {
            val root = JSONObject(payload)
            val key = root.optString("progressKey").takeIf { it.isNotBlank() && it != "null" }
            if (key != null && key != currentKey) {
                // A different episode was requested from inside the player: start fresh.
                if (currentKey != null) config = null
                currentKey = key
            }
            when {
                root.has("sourceError") -> error = root.optString("sourceError")
                root.optBoolean("waitingForSources") -> Unit
                else -> {
                    val incoming = parseMovieConfig(root)
                    require(incoming.url.isNotBlank()) { "لم يتم العثور على مصدر مشاهدة متاح" }
                    val active = config
                    config = if (active == null) incoming else PlaybackUpdates.metadata(active, incoming)
                    error = null
                }
            }
        }.onFailure { error = it.message ?: "تعذر فتح المشغل" }
    }
    val active = config
    if (active != null) {
        key(currentKey) { PlayerScreen(config = active, onBack = onBack) }
    } else {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (error == null) CircularProgressIndicator()
                Text(error ?: "جاري جلب مصادر المشاهدة")
                TextButton(onClick = onBack) { Text("رجوع") }
            }
        }
    }
}

fun parseMovieConfig(root: JSONObject): PlayerConfig {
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
        val srvHeaders = common + headers(server.optJSONObject("headers"))
        val serverQualities = mutableListOf<VideoQuality>()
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
            val vDrm = variant.optJSONObject("drm")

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

        if (primaryUrl != null) {
            val sortedQualities = serverQualities.sortedByDescending { it.quality }
            val explicitQualities = sortedQualities.filter { it.quality > 0 }
            if (defaultQualityTracks == null && explicitQualities.size > 1) {
                // Explicit per-quality source links get the custom quality list. A single Auto
                // HLS master must stay adaptive so Media3 can expose both video qualities and
                // alternate audio tracks from its manifest.
                defaultQualityTracks = explicitQualities
            }
            fallbacks.add(FallbackServer(
                id = server.optString("id").ifBlank { "srv_" + i },
                name = serverName,
                url = primaryUrl,
                userAgent = primaryHeaders["User-Agent"],
                referer = primaryHeaders["Referer"],
                cookie = primaryHeaders["Cookie"],
                origin = primaryHeaders["Origin"],
                customHeaders = primaryHeaders.map { CustomHeader(it.key, it.value) },
                drmKeyId = primaryDrm?.optString("keyId"),
                drmKey = primaryDrm?.optString("key"),
                drmScheme = primaryDrm?.optString("scheme"),
                drmLicenseUrl = primaryDrm?.optString("licenseUrl"),
                qualities = sortedQualities,
            ))
        }
    }

    val tracks = root.optJSONArray("subtitleTracks")
    val subtitles = (0 until (tracks?.length() ?: 0)).mapNotNull { i ->
        tracks?.optJSONObject(i)?.let {
            val u = it.optString("url")
            if (u.isBlank()) null
            else SubtitleTrack(u, it.optString("language", "und"), it.optString("name"), it.optString("mimeType"), headers(it.optJSONObject("headers")))
        }
    }
    val autoSubUrl = root.optString("subtitleUrl").ifBlank {
        subtitles.firstOrNull { it.language.lowercase().startsWith("ar") }?.url
            ?: subtitles.firstOrNull()?.url.orEmpty()
    }

    val rootUrl = root.optString("url").ifBlank { fallbacks.firstOrNull()?.url.orEmpty() }
    return PlayerConfig(
        url = rootUrl,
        title = root.optString("title"),
        actionType = "native",
        headers = PlayerHeaders(common["User-Agent"], common["Referer"], common["Cookie"], common["Origin"]),
        customHeaders = common,
        drm = root.optJSONObject("drm")?.let { PlayerDrm(it.optString("licenseUrl"), it.optString("scheme"), it.optString("keyId"), it.optString("key")) },
        fallbackServers = fallbacks,
        subtitleUrl = autoSubUrl.ifBlank { null },
        subtitles = subtitles,
        videoQualities = defaultQualityTracks,
        startPositionMs = root.optLong("startPositionMs"),
        useLocalProxy = false
    )
}
