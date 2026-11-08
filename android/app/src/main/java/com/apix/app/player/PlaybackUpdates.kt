package com.apix.app.player

import com.apix.app.data.PlayerConfig

/** Catalog discoveries are metadata, not an instruction to reload the active source. */
object PlaybackUpdates {
    fun sourceIdentity(config: PlayerConfig): PlayerConfig = config.copy(
        fallbackServers = null, servers = null, subtitles = null, subtitleUrl = null,
        audioSources = null, packageChannels = null, logoOverlay = null, videoQualities = null,
    )
    fun metadata(active: PlayerConfig, incoming: PlayerConfig): PlayerConfig = active.copy(
        fallbackServers = incoming.fallbackServers, servers = incoming.servers,
        subtitles = incoming.subtitles ?: active.subtitles,
        subtitleUrl = incoming.subtitleUrl ?: active.subtitleUrl,
        audioSources = incoming.audioSources, packageChannels = incoming.packageChannels,
        logoOverlay = incoming.logoOverlay,
        videoQualities = incoming.fallbackServers?.firstOrNull { server ->
            server.url == active.url || server.qualities.orEmpty().any { it.url == active.url }
        }?.qualities ?: active.videoQualities ?: incoming.videoQualities,
    )
}
