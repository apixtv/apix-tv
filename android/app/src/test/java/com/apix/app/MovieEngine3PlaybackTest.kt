package com.apix.app

import com.apix.app.data.*
import com.apix.app.ui.Home.Movies.data.*
import com.apix.app.ui.Home.Movies.player.ApixUnifiedPlayback
import com.apix.app.ui.Home.Movies.player.parseMovieConfig
import com.apix.app.ui.screens.mergeFallbackConfig
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MovieEngine3PlaybackTest {
    @Test fun distinctSourcesWithSameUrlKeepIndependentHeaders() {
        val first = ExtractorLink("A", "1080p", "https://media.test/master.m3u8").apply {
            sourceId = "a"; headers = mapOf("Cookie" to "source-a"); quality = 1080
        }
        val second = ExtractorLink("B", "1080p", first.url).apply {
            sourceId = "b"; headers = mapOf("Referer" to "https://b.test/"); quality = 1080
        }
        val grouped = ApixUnifiedPlayback.group(listOf(first, second))
        assertEquals(2, grouped.size)
        val json = ApixUnifiedPlayback.buildConfigJson("Example", grouped, emptyList(), "movie:1")
        assertNotNull(json)
        val config = parseMovieConfig(JSONObject(json.orEmpty()))
        val fallback = config.fallbackServers.orEmpty().first { it.id == "b" }
        assertNull(fallback.cookie)
        val next = mergeFallbackConfig(config, fallback)
        assertNull(next.headers?.cookie)
        assertEquals("https://b.test/", next.headers?.referer)
    }
    @Test fun switchKeepsIndependentSubtitlesAndClearsPreviousDrm() {
        val caption = SubtitleTrack(url = "https://subs.test/ar.srt", language = "ar")
        val base = PlayerConfig(url = "https://a.test/video", drm = PlayerDrm(scheme = "widevine"),
            subtitles = listOf(caption), subtitleUrl = caption.url)
        val next = mergeFallbackConfig(base, FallbackServer(url = "https://b.test/video", playerType = "native"))
        assertNull(next.drm)
        assertEquals(listOf(caption), next.subtitles)
        assertEquals(caption.url, next.subtitleUrl)
    }
}