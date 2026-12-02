package com.apix.app.ui.Home.Movies.data.anime

import androidx.compose.runtime.Immutable
import com.apix.app.ui.Home.Movies.data.ExtractorAudioSource
import com.apix.app.ui.Home.Movies.data.ExtractorLink
import com.apix.app.ui.Home.Movies.data.ExtractorLinkType
import com.apix.app.ui.Home.Movies.data.SubtitleData
import com.apix.app.ui.Home.Movies.data.SubtitleOrigin

/** Explicit content source identity. */
enum class ContentProvider {
    TMDB,
    TIMPD,
    ANILIST
}

/** Individual video stream extracted from an anime source. */
@Immutable
data class AnimeStream(
    val sourceId: String,
    val sourceName: String,
    val url: String,
    val quality: Int = 0,
    val format: ExtractorLinkType = ExtractorLinkType.M3U8,
    val headers: Map<String, String> = emptyMap(),
    val referer: String = "",
    val playerType: String = "native",
) {
    fun toExtractorLink(audioSources: List<ExtractorAudioSource> = emptyList()): ExtractorLink {
        val link = ExtractorLink(
            source = sourceName,
            name = if (quality > 0) "${quality}p" else "متعدد (Auto)",
            url = url,
            type = format
        )
        link.sourceId = sourceId
        link.referer = referer
        link.quality = quality
        link.headers = headers
        link.playerType = playerType
        link.audioSources = audioSources
        return link
    }
}

/** Subtitle track extracted from an anime embed. */
@Immutable
data class AnimeSubtitle(
    val label: String,
    val url: String,
    val language: String = "ar",
    val headers: Map<String, String> = emptyMap(),
    val mimeType: String = "text/vtt",
    val source: String = "anime",
) {
    fun toSubtitleData(): SubtitleData {
        return SubtitleData(
            originalName = label,
            url = url,
            origin = SubtitleOrigin.URL,
            mimeType = mimeType,
            headers = headers,
            languageCode = language,
            source = source
        )
    }
}

/** External separate audio track. */
@Immutable
data class AnimeAudio(
    val name: String,
    val url: String,
) {
    fun toExtractorAudioSource(): ExtractorAudioSource = ExtractorAudioSource(name = name, url = url)
}

/** Aggregated result from resolving an anime episode. */
data class AnimeResolveResult(
    val streams: List<AnimeStream> = emptyList(),
    val subtitles: List<AnimeSubtitle> = emptyList(),
    val audios: List<AnimeAudio> = emptyList(),
)
