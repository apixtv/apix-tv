package com.apix.app.ui.Home.Movies.player

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.apix.app.data.*
import com.apix.app.ui.Home.Movies.engine.MovieGateway
import com.apix.app.ui.screens.PlayerScreen
import org.json.JSONObject

@Composable
fun MoviePlaybackScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    val raw by ApixUnifiedPlayback.streamUpdates.collectAsState()
    val parsed = remember(raw) { raw?.let { runCatching { JSONObject(it) }.getOrNull() } }
    var config by remember { mutableStateOf<PlayerConfig?>(null) }
    LaunchedEffect(raw) {
        val root = parsed ?: return@LaunchedEffect
        if (root.optString("url").isBlank()) return@LaunchedEffect
        val next = parseMovieConfig(root)
        // Keep current URL and playback position while later providers populate the server drawer.
        config = config?.copy(fallbackServers = next.fallbackServers, subtitles = next.subtitles) ?: next
    }
    fun close() { ApixUnifiedPlayback.cancel(); onClose() }
    BackHandler { close() }
    val active = config
    if (active != null) {
        val moviesConfig = remember { MovieGateway(context).config() }
        if (moviesConfig.playerType.equals("engine2", ignoreCase = true)) {
            LaunchedEffect(active.url) {
                val streamConfigJson = raw ?: return@LaunchedEffect
                context.startActivity(
                    Intent(context, com.apix.app.PlayerActivity::class.java).apply {
                        putExtra("streamConfig", streamConfigJson)
                    }
                )
                close()
            }
        } else {
            PlayerScreen(config = active, onBack = { close() })
        }
    } else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(parsed?.optString("title").orEmpty())
            if (parsed?.has("sourceError") == true) Text(parsed.optString("sourceError"))
            else CircularProgressIndicator()
            TextButton(onClick = { close() }) { Text("رجوع") }
        }
    }
}

fun parseMovieConfig(root: JSONObject): PlayerConfig {
    fun headers(obj: JSONObject?): Map<String, String> = buildMap {
        obj?.keys()?.forEach { put(it, obj.optString(it)) }
    }
    val common = headers(root.optJSONObject("headers")) + headers(root.optJSONObject("customHeaders"))
    val servers = root.optJSONArray("servers")
    val fallbacks = buildList {
        for (i in 0 until (servers?.length() ?: 0)) {
            val server = servers?.optJSONObject(i) ?: continue
            val variants = server.optJSONArray("variants")
            for (j in 0 until (variants?.length() ?: 0)) {
                val variant = variants?.optJSONObject(j) ?: continue
                val h = common + headers(server.optJSONObject("headers")) + headers(variant.optJSONObject("headers"))
                val drm = variant.optJSONObject("drm")
                add(FallbackServer(name = server.optString("name") + " · " + variant.optString("name"),
                    url = variant.optString("url"), userAgent = h["User-Agent"], referer = h["Referer"],
                    cookie = h["Cookie"], origin = h["Origin"], customHeaders = h.map { CustomHeader(it.key, it.value) },
                    drmKeyId = drm?.optString("keyId"), drmKey = drm?.optString("key"),
                    drmScheme = drm?.optString("scheme"), drmLicenseUrl = drm?.optString("licenseUrl")))
            }
        }
    }
    val tracks = root.optJSONArray("subtitleTracks")
    val subtitles = (0 until (tracks?.length() ?: 0)).mapNotNull { i ->
        tracks?.optJSONObject(i)?.let { SubtitleTrack(it.optString("url"), it.optString("language", "ar"), it.optString("name")) }
    }
    return PlayerConfig(url = root.optString("url"), title = root.optString("title"), actionType = "native",
        headers = PlayerHeaders(common["User-Agent"], common["Referer"], common["Cookie"], common["Origin"]),
        customHeaders = common, fallbackServers = fallbacks, subtitles = subtitles,
        startPositionMs = root.optLong("startPositionMs"), useLocalProxy = false)
}
