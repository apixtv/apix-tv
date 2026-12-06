package com.apix.pc.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * Schema mirrors the Supabase `channels` / `sub_channels` rows the Android app
 * reads (see android/app/src/main/java/com/apix/app/RemoteModels.java).
 *
 * Windows channels prefer `windows_stream` / `windows_action_type`, falling
 * back to `web_stream` (which the admin panel ships as the desktop default).
 */
data class StreamSpec(
    val url: String?,
    val userAgent: String?,
    val referer: String?,
    val cookie: String?,
    val origin: String?,
    val customHeaders: Map<String, String>?,
    val drmScheme: String?,
    val drmKeyId: String?,
    val drmKey: String?,
    val drmLicenseUrl: String?,
    val servers: List<ServerOption> = emptyList(),
    val fallbackServers: List<FallbackServer> = emptyList(),
    val backupUrl: String? = null,
    val audioSources: List<AudioSourceOption> = emptyList(),
    val subtitleUrl: String? = null,
    val logoOverlay: LogoOverlay? = null,
) {
    /** Has something the player can open (a link, a server list or fallback servers). */
    val isPlayable: Boolean get() =
        !url.isNullOrBlank() || servers.isNotEmpty() || fallbackServers.isNotEmpty() || !backupUrl.isNullOrBlank()

    companion object {
        /**
         * Accepts both shapes the admin panel has shipped for desktop streams:
         * the Android-style config (`customHeaders` as `[{key,value}]`, flat `drm*` fields,
         * `servers`, `fallbackServers`, `audioSources`, `subtitleUrl`, `logoOverlay`) and the
         * older web shape (`customHeaders` object, nested `drm`).
         */
        fun fromJson(o: JSONObject?): StreamSpec? {
            if (o == null || o.length() == 0) return null
            val h = o.optJSONObject("headers")
            val drm = o.optJSONObject("drm")
            fun hdr(vararg keys: String): String? = keys.firstNotNullOfOrNull { k ->
                h?.optString(k)?.takeIf { it.isNotBlank() } ?: o.optString(k).takeIf { it.isNotBlank() }
            }
            fun str(key: String): String? = o.optString(key).takeIf { it.isNotBlank() && it != "null" }
            return StreamSpec(
                url = str("url"),
                userAgent = hdr("userAgent", "User-Agent", "user-agent"),
                referer = hdr("referer", "referrer", "Referer"),
                cookie = hdr("cookie", "Cookie", "cookies"),
                origin = hdr("origin", "Origin"),
                customHeaders = parseHeaders(o.opt("customHeaders")),
                drmScheme = drm?.optString("scheme")?.takeIf { it.isNotBlank() } ?: str("drmScheme"),
                drmKeyId = drm?.optString("keyId")?.takeIf { it.isNotBlank() } ?: str("drmKeyId"),
                drmKey = drm?.optString("key")?.takeIf { it.isNotBlank() } ?: str("drmKey"),
                drmLicenseUrl = drm?.optString("licenseUrl")?.takeIf { it.isNotBlank() } ?: str("drmLicenseUrl"),
                servers = o.optJSONArray("servers").objects().mapNotNull { s ->
                    val u = s.optString("url").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    ServerOption(s.optString("name").takeIf { it.isNotBlank() }, u)
                },
                fallbackServers = o.optJSONArray("fallbackServers").objects().mapNotNull { f ->
                    val u = f.optString("url").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    FallbackServer(
                        id = f.optString("id").takeIf { it.isNotBlank() },
                        name = f.optString("name").takeIf { it.isNotBlank() },
                        url = u,
                        playerType = f.optString("playerType").takeIf { it.isNotBlank() },
                        userAgent = f.optString("userAgent").takeIf { it.isNotBlank() },
                        referer = f.optString("referer").takeIf { it.isNotBlank() },
                        origin = f.optString("origin").takeIf { it.isNotBlank() },
                        cookie = f.optString("cookie").takeIf { it.isNotBlank() },
                        customHeaders = parseHeaders(f.opt("customHeaders")),
                        drmScheme = f.optString("drmScheme").takeIf { it.isNotBlank() },
                        drmKeyId = f.optString("drmKeyId").takeIf { it.isNotBlank() },
                        drmKey = f.optString("drmKey").takeIf { it.isNotBlank() },
                        drmLicenseUrl = f.optString("drmLicenseUrl").takeIf { it.isNotBlank() },
                    )
                },
                backupUrl = str("backupUrl"),
                audioSources = o.optJSONArray("audioSources").objects().mapNotNull { a ->
                    val u = a.optString("url").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    AudioSourceOption(a.optString("name").takeIf { it.isNotBlank() }, u)
                },
                subtitleUrl = str("subtitleUrl"),
                logoOverlay = o.optJSONObject("logoOverlay")?.let { l ->
                    l.optString("url").takeIf { it.isNotBlank() }?.let { u ->
                        LogoOverlay(
                            url = u,
                            position = l.optString("position").takeIf { it.isNotBlank() },
                            offsetX = l.optInt("offsetX", 0),
                            offsetY = l.optInt("offsetY", 0),
                            width = l.optInt("width", 80),
                            height = l.optInt("height", 40),
                            opacity = l.optDouble("opacity", 1.0).toFloat(),
                        )
                    }
                },
            )
        }

        fun parseHeaders(raw: Any?): Map<String, String>? {
            val out = LinkedHashMap<String, String>()
            when (raw) {
                is JSONObject -> raw.keys().forEach { k -> raw.optString(k).takeIf { it.isNotBlank() }?.let { out[k] = it } }
                is JSONArray -> raw.objects().forEach { h ->
                    val k = h.optString("key").trim()
                    val v = h.optString("value")
                    if (k.isNotEmpty() && v.isNotBlank()) out[k] = v
                }
            }
            return out.takeIf { it.isNotEmpty() }
        }
    }
}

internal fun JSONArray?.objects(): List<JSONObject> {
    if (this == null) return emptyList()
    return (0 until length()).mapNotNull { optJSONObject(it) }
}

data class ServerOption(val name: String?, val url: String)

data class AudioSourceOption(val name: String?, val url: String)

data class LogoOverlay(
    val url: String,
    val position: String?,
    val offsetX: Int,
    val offsetY: Int,
    val width: Int,
    val height: Int,
    val opacity: Float,
)

/** Full-power alternate, same fields as the primary stream (mirrors Android FallbackServer). */
data class FallbackServer(
    val id: String?,
    val name: String?,
    val url: String,
    val playerType: String?,
    val userAgent: String?,
    val referer: String?,
    val origin: String?,
    val cookie: String?,
    val customHeaders: Map<String, String>?,
    val drmScheme: String?,
    val drmKeyId: String?,
    val drmKey: String?,
    val drmLicenseUrl: String?,
)

/** One subtitle file the player can show (mirrors Android SubtitleTrack). */
data class SubtitleTrack(
    val url: String,
    val language: String = "ar",
    val label: String = "",
    val headers: Map<String, String> = emptyMap(),
    val source: String = "",
)

data class Channel(
    val id: String,
    val name: String,
    val imageUrl: String?,
    val categoryId: String?,
    val sortOrder: Int,
    val hidden: Boolean,
    val actionType: String,
    val externalUrl: String?,
    val sideMenuId: String?,
    val windowsActionType: String?,
    val windowsStream: StreamSpec?,
    val webStream: StreamSpec?,
    /** The panel's Android stream; Windows falls back to it like iOS does (ServerSchemaExporter). */
    val androidStream: StreamSpec? = null,
    val offlineCacheEnabled: Boolean,
    val cacheVersion: Long = 1L,
    val forcedAspectRatio: String? = null,
    val lockAspectRatio: Boolean = false,
    /** Per-channel PIN — when set, prompt the user before opening the player. */
    val pinCode: String? = null
) {
    /**
     * The panel saves an EMPTY Windows stream (`{url:""}`) for channels configured only for
     * Android/web. That empty object used to win over the real link, so the channel opened
     * nothing. Pick the first stream that actually has a link: Windows → Android → web.
     */
    val effectiveStream: StreamSpec? get() =
        listOfNotNull(windowsStream, androidStream, webStream).firstOrNull { it.isPlayable }
    private val usesWindowsStream: Boolean get() = windowsStream?.isPlayable == true
    val effectivePlayer: String get() = if (usesWindowsStream) (windowsActionType ?: "native") else "native"

    companion object {
        fun fromJson(o: JSONObject): Channel {
            val ws = o.optJSONObject("windows_stream")
            return Channel(
                id = o.optString("id"),
                name = o.optString("name"),
                imageUrl = o.optString("image_url").takeIf { it.isNotBlank() },
                categoryId = o.optString("category_id").takeIf { it.isNotBlank() },
                sortOrder = o.optInt("sort_order", 0),
                // Admin panel "hide on Windows only" applies here; Android/iOS flags do not.
                hidden = o.optBoolean("hidden", false) || o.optBoolean("hidden_windows", false),
                actionType = o.optString("action_type", "direct_play"),
                externalUrl = o.optString("external_url").takeIf { it.isNotBlank() },
                sideMenuId = o.optString("side_menu_id").takeIf { it.isNotBlank() },
                windowsActionType = o.optString("windows_action_type").takeIf { it.isNotBlank() },
                windowsStream = StreamSpec.fromJson(ws),
                webStream = StreamSpec.fromJson(o.optJSONObject("web_stream")),
                androidStream = StreamSpec.fromJson(o.optJSONObject("android_stream")),
                offlineCacheEnabled = o.optBoolean("offline_cache_enabled", false),
                cacheVersion = o.optLong("cache_version", 1L),
                forcedAspectRatio = ws?.optString("forcedAspectRatio")?.takeIf { it.isNotBlank() },
                lockAspectRatio = ws?.optBoolean("lockAspectRatio", false) ?: false,
                pinCode = o.optString("pin_code").takeIf { it.isNotBlank() }
            )
        }
    }
}

data class Category(
    val id: String,
    val name: String,
    val sortOrder: Int,
    val hidden: Boolean,
    val channels: List<Channel>
)

/** Side menu container. Sub-channels behave like Channels with a sideMenuId. */
data class SideMenu(
    val id: String,
    val name: String,
    val sortOrder: Int,
    val pinCode: String?,
    val channels: List<Channel>
) {
    companion object {
        fun fromJson(o: JSONObject): SideMenu = SideMenu(
            id = o.optString("id"),
            name = o.optString("name"),
            sortOrder = o.optInt("sort_order", 0),
            pinCode = o.optString("pin_code").takeIf { it.isNotBlank() },
            channels = emptyList()
        )
    }
}

/** Resolved stream the player consumes. */
data class StreamConfig(
    val url: String,
    val title: String,
    val playerType: String,        // "native" | "shaka_web" | "webview"
    val drmScheme: String?,
    val drmKeyId: String?,
    val drmKey: String?,
    val drmLicenseUrl: String?,
    val userAgent: String?,
    val referer: String?,
    val customHeaders: Map<String, String>?,
    val cookie: String? = null,
    val origin: String? = null,
    val servers: List<ServerOption> = emptyList(),
    val fallbackServers: List<FallbackServer> = emptyList(),
    val backupUrl: String? = null,
    val audioSources: List<AudioSourceOption> = emptyList(),
    val subtitles: List<SubtitleTrack> = emptyList(),
    val logoOverlay: LogoOverlay? = null,
    val forcedAspectRatio: String? = null,
    val lockAspectRatio: Boolean = false,
    /** Channels of the package currently open (in-player channels drawer). */
    val packageChannels: List<Channel> = emptyList(),
    val currentChannelId: String? = null,
    val isLive: Boolean = true,
) {
    /** Every header the stream needs, in the same priority Android uses. */
    fun allHeaders(): Map<String, String> = buildMap {
        userAgent?.takeIf { it.isNotBlank() }?.let { put("User-Agent", it) }
        referer?.takeIf { it.isNotBlank() }?.let { put("Referer", it) }
        origin?.takeIf { it.isNotBlank() }?.let { put("Origin", it) }
        cookie?.takeIf { it.isNotBlank() }?.let { put("Cookie", it) }
        customHeaders?.forEach { (k, v) -> if (k.isNotBlank() && v.isNotBlank()) put(k, v) }
    }

    /** Same merge rules as Android `mergeFallbackConfig`: the fallback's own fields win. */
    fun withFallback(fb: FallbackServer): StreamConfig = copy(
        url = fb.url,
        userAgent = fb.userAgent ?: userAgent,
        referer = fb.referer ?: referer,
        origin = fb.origin ?: origin,
        cookie = fb.cookie ?: cookie,
        customHeaders = fb.customHeaders ?: customHeaders,
        drmScheme = fb.drmScheme,
        drmKeyId = fb.drmKeyId,
        drmKey = fb.drmKey,
        drmLicenseUrl = fb.drmLicenseUrl,
    )

    val needsDrm: Boolean get() = !drmKey.isNullOrBlank() || !drmLicenseUrl.isNullOrBlank() || !drmKeyId.isNullOrBlank()
}
