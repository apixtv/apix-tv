package com.apix.app.ui.Home.Movies.player

import android.content.Context
import com.apix.app.data.*
import org.json.JSONObject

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
            ))
            if (primaryUrl == null) {
                primaryUrl = vUrl
                primaryDrm = vDrm
                primaryHeaders = vHeaders
            }
        }

        if (primaryUrl != null) {
            val sortedQualities = serverQualities.sortedByDescending { it.quality }
            if (defaultQualityTracks == null) {
                defaultQualityTracks = sortedQualities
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
            SubtitleTrack(it.optString("url"), it.optString("language", "und"), it.optString("name"), it.optString("mimeType"), headers(it.optJSONObject("headers")))
        }
    }

    val rootUrl = root.optString("url").ifBlank { fallbacks.firstOrNull()?.url.orEmpty() }
    return PlayerConfig(
        url = rootUrl,
        title = root.optString("title"),
        actionType = "native",
        headers = PlayerHeaders(common["User-Agent"], common["Referer"], common["Cookie"], common["Origin"]),
        customHeaders = common,
        fallbackServers = fallbacks,
        subtitles = subtitles,
        videoQualities = defaultQualityTracks,
        startPositionMs = root.optLong("startPositionMs"),
        useLocalProxy = false
    )
}
