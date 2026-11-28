package com.apix.app.player

import com.apix.app.StreamConfig

/** New discoveries cannot overwrite the source selected in PlayerActivity. */
object StreamPlaybackUpdates {
    @JvmStatic fun sameContent(active: StreamConfig, incoming: StreamConfig): Boolean =
        active.progressKey == incoming.progressKey
    @JvmStatic fun metadata(active: StreamConfig, incoming: StreamConfig): StreamConfig {
        active.servers = incoming.servers ?: active.servers
        val mergedTracks = (active.subtitleTracks.orEmpty() + incoming.subtitleTracks.orEmpty())
            .filter { !it.url.isNullOrBlank() }
            .distinctBy { it.url }
        if (mergedTracks.isNotEmpty()) {
            active.subtitleTracks = mergedTracks
        }
        return active
    }
}
