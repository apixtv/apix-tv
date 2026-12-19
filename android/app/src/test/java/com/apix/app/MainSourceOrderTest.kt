package com.apix.app

import com.apix.app.player.PlaybackUpdates
import com.apix.app.ui.Home.Movies.data.*
import com.apix.app.ui.Home.Movies.player.ApixUnifiedPlayback
import com.apix.app.ui.Home.Movies.player.parseMovieConfig
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MainSourceOrderTest {
    private fun vidy(q: Int, u: String) = ExtractorLink("سيرفر الرئيسي", if (q == 0) "Auto" else "سيرفر الرئيسي", u, ExtractorLinkType.M3U8)
        .apply { sourceId = VidyStreamExtractor.SOURCE_ID; quality = q }
    private val vixsrc = ExtractorLink("سيرفر الأساسي 2", "Auto", "https://vix.test/master.m3u8", ExtractorLinkType.M3U8)
        .apply { sourceId = "vixsrc_server2"; quality = 0 }
    private fun queen(q: Int, u: String) = ExtractorLink(VidQueenWebViewExtractor.SOURCE_NAME, if (q == 0) "Auto" else "${q}p", u, ExtractorLinkType.M3U8)
        .apply { sourceId = VidQueenWebViewExtractor.SOURCE_ID; quality = q }
    private val cinema = ExtractorLink("سيرفر الأساسي 4", "Auto", "https://cos.test/1.m3u8", ExtractorLinkType.M3U8)
        .apply { sourceId = "cinemaos_server_1"; quality = 1080 }

    @Test fun fourMainSourcesInFixedOrder() {
        val grouped = ApixUnifiedPlayback.group(listOf(
            cinema, queen(0, "https://q.test/index.m3u8"), vixsrc,
            vidy(1080, "https://vidy.test/1080.m3u8"), vidy(0, "https://vidy.test/master.m3u8"),
        ))
        assertEquals(listOf("vidy_server1", "vixsrc_server2", "vidqueen_server3", "cinemaos_server_1"), grouped.map { it.id })
        assertEquals("السيرفر الرئيسي", grouped[0].name)
        assertEquals("سيرفر الأساسي 2", grouped[1].name)
        assertEquals("سيرفر الأساسي 3", grouped[2].name)
        assertEquals("سيرفر الأساسي 4", grouped[3].name)
        assertEquals(listOf(1, 2, 3, 4), listOf(vidy(0, "x"), vixsrc, queen(0, "y"), cinema).map { ApixUnifiedPlayback.primarySlot(it) })
    }

    @Test fun legacyLabelsStillMapToServersOneAndTwo() {
        assertEquals(1, ApixUnifiedPlayback.primarySlot(ExtractorLink("سيرفر الرئيسي", "x", "https://a.test/a.m3u8")))
        assertEquals(2, ApixUnifiedPlayback.primarySlot(ExtractorLink("سيرفر الأساسي 2", "x", "https://a.test/b.m3u8")))
        assertNull(ApixUnifiedPlayback.primarySlot(ExtractorLink("مصدر رئيسي 1", "x", "https://a.test/c.m3u8").apply { sourceId = "anime_aniembed" }))
    }

    @Test fun vidQueenQualitiesStayOneServer() {
        val grouped = ApixUnifiedPlayback.group(listOf(queen(0, "https://q.test/a.m3u8"), queen(1080, "https://q.test/b.m3u8")))
        assertEquals(1, grouped.size)
        assertEquals(2, grouped.single().variants.size)
    }

    @Test fun lateSourceIsAddedWithoutReloadingTheActiveStream() {
        val first = listOf(vidy(0, "https://vidy.test/master.m3u8"), vidy(1080, "https://vidy.test/1080.m3u8"))
        val activeJson = ApixUnifiedPlayback.buildConfigJson("T", ApixUnifiedPlayback.group(first), emptyList(), "movie:1")!!
        val active = parseMovieConfig(JSONObject(activeJson))
        val laterJson = ApixUnifiedPlayback.buildConfigJson("T",
            ApixUnifiedPlayback.group(first + queen(0, "https://q.test/index.m3u8") + cinema), emptyList(), "movie:1")!!
        val next = PlaybackUpdates.metadata(active, parseMovieConfig(JSONObject(laterJson)))
        assertEquals(active.url, next.url)
        val ids = next.fallbackServers.orEmpty().map { it.id }
        assertTrue(ids.contains("vidqueen_server3"))
        assertTrue(ids.contains("cinemaos_server_1"))
    }
}
