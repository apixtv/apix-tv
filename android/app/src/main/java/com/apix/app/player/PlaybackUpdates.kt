package com.apix.app.player

import com.apix.app.data.PlayerConfig

/** Catalog discoveries are metadata, not an instruction to reload the active source. */
object PlaybackUpdates {
    fun sourceIdentity(config: PlayerConfig): PlayerConfig = config.copy(
        fallbackServers = null, servers = null, subtitles = null, subtitleUrl = null,
        audioSources = null, packageChannels = null, logoOverlay = null, videoQualities = null,
    )
    fun metadata(active: PlayerConfig, incoming: PlayerConfig): PlayerConfig {
        val combinedSubtitles = (active.subtitles.orEmpty() + incoming.subtitles.orEmpty()).distinctBy { it.url }
        val effectiveFallbacks = (incoming.fallbackServers ?: active.fallbackServers)?.map { fb ->
            val mergedSubs = (fb.subtitleTracks.orEmpty() + combinedSubtitles).distinctBy { it.url }
            fb.copy(subtitleTracks = mergedSubs)
        }
        return active.copy(
            fallbackServers = effectiveFallbacks,
            servers = incoming.servers ?: active.servers,
            subtitles = combinedSubtitles.ifEmpty { null },
        subtitleUrl = incoming.subtitleUrl ?: active.subtitleUrl,
        audioSources = incoming.audioSources, packageChannels = incoming.packageChannels,
        logoOverlay = incoming.logoOverlay,
        videoQualities = run {
            val matchingServer = incoming.fallbackServers?.firstOrNull { server ->
                server.url == active.url || server.qualities.orEmpty().any { it.url == active.url }
            }
            val matchingExplicit = matchingServer?.qualities.orEmpty().filter { it.quality > 0 }
            val activeExplicit = active.videoQualities.orEmpty().filter { it.quality > 0 }
            val incomingExplicit = incoming.videoQualities.orEmpty().filter { it.quality > 0 }
            when {
                matchingExplicit.size > 1 -> matchingExplicit
                matchingServer != null && matchingServer.qualities.orEmpty().any { it.quality <= 0 } -> null
                activeExplicit.size > 1 -> activeExplicit
                incomingExplicit.size > 1 -> incomingExplicit
                else -> null
            }
        },
    )
}
}
