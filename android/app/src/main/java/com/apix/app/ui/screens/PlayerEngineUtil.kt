package com.apix.app.ui.screens

import com.apix.app.data.FallbackServer
import com.apix.app.data.PlayerConfig
import com.apix.app.data.PlayerDrm
import com.apix.app.data.PlayerHeaders

/**
 * Cross-engine helpers for multi-server fallback support.
 *
 * A fallback server may declare which engine should play it:
 *  - "auto"  -> keep the current engine (no switch)
 *  - "exo"   -> native ExoPlayer  (engine = "native")
 *  - "hybrid"-> Hybrid WebView player (JW)     (engine = "hybrid", hybridPlayerType = "jw")
 *  - "shaka" -> Shaka WebView player           (engine = "hybrid", hybridPlayerType = "shaka")
 */

const val ENGINE_NATIVE = "native"
const val ENGINE_HYBRID = "hybrid"

/** Returns the target engine ("native"/"hybrid") for a fallback playerType, or null for "auto". */
fun engineForPlayerType(pt: String?): String? = when (pt?.lowercase()?.trim()) {
    null, "", "auto" -> null
    "exo", "native" -> ENGINE_NATIVE
    "hybrid", "jw", "jw_web" -> ENGINE_HYBRID
    "shaka", "shaka_web" -> ENGINE_HYBRID
    else -> null
}

/** The hybridPlayerType value ("jw"/"shaka") for a fallback playerType. */
fun hybridTypeForPlayerType(pt: String?): String = when (pt?.lowercase()?.trim()) {
    "jw", "jw_web", "hybrid" -> "jw"
    else -> "shaka"
}

/**
 * Builds a merged [PlayerConfig] for a fallback server, inheriting missing values
 * from [base]. Also stamps [PlayerConfig.hybridPlayerType] when the fallback declares
 * a hybrid/shaka engine so the Hybrid screen loads the right HTML.
 */
fun mergeFallbackConfig(base: PlayerConfig, fb: FallbackServer): PlayerConfig {
    val engine = engineForPlayerType(fb.playerType)
    val isolated = fb.playerType != null
    return base.copy(
        url = fb.url ?: base.url,
        // A single Auto/master HLS entry is not a manually selectable quality. Leave it null
        // so PlayerScreen opens Media3's native selector (video qualities + audio languages).
        videoQualities = fb.qualities.orEmpty()
            .filter { it.quality > 0 }
            .takeIf { it.size > 1 },
        headers = PlayerHeaders(
            userAgent = fb.userAgent ?: if (isolated) null else base.headers?.userAgent,
            referer = fb.referer ?: if (isolated) null else base.headers?.referer,
            cookie = fb.cookie ?: if (isolated) null else base.headers?.cookie,
            origin = fb.origin ?: if (isolated) null else base.headers?.origin
        ),
        customHeaders = fb.customHeaders?.mapNotNull {
            val k = it.key; val v = it.value
            if (k != null && v != null) k to v else null
        }?.toMap() ?: if (isolated) emptyMap() else base.customHeaders,
        drm = run {
            val scheme = fb.drmScheme
            if (scheme.isNullOrEmpty()) { if (isolated) null else base.drm }
            else {
                var kid = fb.drmKeyId
                var key = fb.drmKey
                val combined = fb.drmClearKeyCombined
                if (fb.drmClearKeyMode == "combined" && !combined.isNullOrEmpty()) {
                    val parts = combined.split(":")
                    if (parts.size == 2) { kid = parts[0]; key = parts[1] }
                }
                PlayerDrm(licenseUrl = fb.drmLicenseUrl, scheme = scheme, keyId = kid, key = key)
            }
        },
        drmLicenseHeaders = fb.drmLicenseHeaders?.mapNotNull {
            val k = it.key; val v = it.value
            if (k != null && v != null) k to v else null
        }?.toMap() ?: if (isolated) emptyMap() else base.drmLicenseHeaders,
        hybridPlayerType = if (engine == ENGINE_HYBRID) hybridTypeForPlayerType(fb.playerType) else base.hybridPlayerType,
        actionType = if (engine == null) base.actionType else if (engine == ENGINE_HYBRID) {
            if (hybridTypeForPlayerType(fb.playerType) == "jw") "jw_web" else "shaka_web"
        } else "native",
        backupUrl = fb.backupUrl ?: if (isolated) null else base.backupUrl,
        // Independent captions remain content-scoped across all video source switches.
        subtitleUrl = base.subtitleUrl,
        audioSources = fb.audioSources ?: if (isolated) null else base.audioSources,
        subtitles = (base.subtitles.orEmpty() + fb.subtitleTracks.orEmpty()).distinctBy { it.url }.ifEmpty { null },
        forcedAspectRatio = fb.forcedAspectRatio ?: if (isolated) null else base.forcedAspectRatio,
        lockAspectRatio = fb.lockAspectRatio ?: if (isolated) false else base.lockAspectRatio,
        webViewOrientation = fb.webViewOrientation ?: if (isolated) null else base.webViewOrientation
    )
}
