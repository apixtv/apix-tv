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

    @Test fun cinemaOsSourcesGroupInNumberedOrder() {
        val s2 = ExtractorLink("مصدر سيرفري 2", "1080p", "https://media.test/2.m3u8").apply {
            sourceId = "cinemaos_server_2"; quality = 1080
        }
        val s1 = ExtractorLink("مصدر سيرفري 1", "Auto", "https://media.test/1.mpd").apply {
            sourceId = "cinemaos_server_1"; quality = 0
        }
        val p1 = ExtractorLink("سيرفر الأساسي", "1080p", "https://media.test/p1.m3u8").apply {
            sourceId = "p1"; quality = 1080
        }
        val p2 = ExtractorLink("سيرفر الأساسي 2", "1080p", "https://media.test/p2.m3u8").apply {
            sourceId = "p2"; quality = 1080
        }
        val grouped = ApixUnifiedPlayback.group(listOf(s2, p2, s1, p1))
        assertEquals(4, grouped.size)
        assertEquals("سيرفر الأساسي", grouped[0].name)
        assertEquals("سيرفر الأساسي 2", grouped[1].name)
        assertEquals("مصدر سيرفري 1", grouped[2].name)
        assertEquals("مصدر سيرفري 2", grouped[3].name)
    }
}
