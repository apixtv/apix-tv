package com.lagradost.cloudstream3.ui.player

import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.utils.SubtitleHelper.fromLanguageToTagIETF

/**
 * Lightweight subtitle model used by the unified APiX player.
 * Replaces the old CloudStream player classes (deleted with Move/Player/)
 * without pulling any ExoPlayer-specific code into the shared module.
 */
enum class SubtitleStatus { IS_ACTIVE, REQUIRES_RELOAD, NOT_FOUND }

enum class SubtitleOrigin { URL, DOWNLOADED_FILE, EMBEDDED_IN_VIDEO }

data class SubtitleData(
    val originalName: String,
    val nameSuffix: String,
    val url: String,
    val origin: SubtitleOrigin,
    val mimeType: String,
    val headers: Map<String, String>,
    val languageCode: String?,
) {
    val name: String = if (nameSuffix.isBlank()) originalName else "$originalName $nameSuffix"

    fun getId(): String =
        if (origin == SubtitleOrigin.EMBEDDED_IN_VIDEO) url else "$url|$name"

    fun matchesLanguageCode(langCode: String): Boolean = getIETF_tag() == langCode

    fun getIETF_tag(): String? =
        fromLanguageToTagIETF(this.languageCode)
            ?: fromLanguageToTagIETF(this.originalName, halfMatch = true)

    /** Keep only Arabic/English tracks in playback pickers. */
    fun isAllowedPlaybackSubtitle(): Boolean {
        val tag = getIETF_tag()?.lowercase() ?: return false
        return tag == "ar" || tag == "en" || tag.startsWith("ar-") || tag.startsWith("en-")
    }

    fun getFixedUrl(): String =
        if (this.url.startsWith("//")) "https:${this.url}" else this.url
}

class PlayerSubtitleHelper {
    private var activeSubtitles: Set<SubtitleData> = emptySet()
    private var allSubtitles: Set<SubtitleData> = emptySet()

    fun getAllSubtitles(): Set<SubtitleData> = allSubtitles
    fun setActiveSubtitles(list: Set<SubtitleData>) { activeSubtitles = list }
    fun setAllSubtitles(list: Set<SubtitleData>) { allSubtitles = list }

    fun subtitleStatus(sub: SubtitleData?): SubtitleStatus = when {
        sub == null -> SubtitleStatus.NOT_FOUND
        activeSubtitles.contains(sub) -> SubtitleStatus.IS_ACTIVE
        allSubtitles.contains(sub) -> SubtitleStatus.REQUIRES_RELOAD
        else -> SubtitleStatus.NOT_FOUND
    }

    companion object {
        private fun String.toSubtitleMimeType(): String = when {
            endsWith("vtt", true) -> "text/vtt"
            endsWith("srt", true) -> "application/x-subrip"
            endsWith("xml", true) || endsWith("ttml", true) -> "application/ttml+xml"
            else -> "application/x-subrip"
        }

        fun getSubtitleData(subtitleFile: SubtitleFile): SubtitleData = SubtitleData(
            originalName = subtitleFile.lang,
            nameSuffix = "",
            url = subtitleFile.url,
            origin = SubtitleOrigin.URL,
            mimeType = subtitleFile.url.toSubtitleMimeType(),
            headers = subtitleFile.headers ?: emptyMap(),
            languageCode = subtitleFile.langTag ?: subtitleFile.lang,
        )
    }
}
