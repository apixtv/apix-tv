package com.apix.app.ui.Home.Movies.data

enum class ExtractorLinkType { VIDEO, M3U8, DASH, TORRENT, MAGNET }

open class ExtractorLink(
    val source: String,
    val name: String,
    val url: String,
    val type: ExtractorLinkType = when {
        url.substringBefore('?').endsWith(".m3u8", true) -> ExtractorLinkType.M3U8
        url.substringBefore('?').endsWith(".mpd", true) -> ExtractorLinkType.DASH
        else -> ExtractorLinkType.VIDEO
    },
) {
    var referer: String = ""
    /** Stable provider/source identity; display name remains in [source]. */
    var sourceId: String? = null
    var quality: Int = 0
    var headers: Map<String, String> = emptyMap()

    /** Per-source playback metadata used by Movie Engine 3. */
    var playerType: String = "native"
    var backupUrl: String? = null
    var subtitleUrl: String? = null
    var audioSources: List<ExtractorAudioSource> = emptyList()
    var forcedAspectRatio: String? = null
    var lockAspectRatio: Boolean = false
    var webViewOrientation: String? = null
    var drmLicenseHeaders: Map<String, String> = emptyMap()
    var sourceSubtitleTracks: List<SubtitleData> = emptyList()
}

/** External audio track carried with one source JSON result. */
data class ExtractorAudioSource(
    val name: String,
    val url: String,
)

class DrmExtractorLink(
    source: String, name: String, url: String,
    type: ExtractorLinkType = when {
        url.substringBefore('?').endsWith(".m3u8", true) -> ExtractorLinkType.M3U8
        url.substringBefore('?').endsWith(".mpd", true) -> ExtractorLinkType.DASH
        else -> ExtractorLinkType.VIDEO
    },
) : ExtractorLink(source, name, url, type) {
    var kid: String? = null
    var key: String? = null
    var licenseUrl: String? = null
    var scheme: String? = null
}

fun newExtractorLink(source: String, name: String, url: String, type: ExtractorLinkType,
    configure: ExtractorLink.() -> Unit = {}): ExtractorLink = ExtractorLink(source, name, url, type).apply(configure)

enum class SubtitleOrigin { URL, EMBEDDED_IN_VIDEO }
data class SubtitleData(
    val originalName: String,
    val nameSuffix: String = "",
    val url: String,
    val origin: SubtitleOrigin = SubtitleOrigin.URL,
    val mimeType: String = "text/vtt",
    val headers: Map<String, String> = emptyMap(),
    val languageCode: String? = null,
    val source: String = "internal",
)