package com.apix.app

import com.apix.app.ui.Home.Movies.data.VidyStreamExtractor
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class VidyStreamExtractorTest {
    /** Shape of the live decoded Vidy payload (569094); URLs replaced by placeholders. */
    private fun payload(withPlaylist: Boolean = true) = JSONObject().apply {
        put("sources", JSONArray().apply {
            listOf("1080p", "720p", "480p", "2160p").forEach { q ->
                put(JSONObject().put("quality", q).put("url", "https://cdn.test/x/index-s$q-v1-a1.m3u8"))
            }
            put(JSONObject().put("quality", "1080p").put("url", "https://cdn.test/x/init.mp4"))
            put(JSONObject().put("quality", "720p").put("url", "https://cdn.test/x/seg-1.m4s"))
        })
        if (withPlaylist) put("playlist", "https://cdn.test/x/master.m3u8")
    }

    @Test fun autoMasterKeptWhenRenditionsAlsoReturned() {
        val parsed = VidyStreamExtractor.parseQualitySources(payload())
        assertEquals(5, parsed.size)
        assertEquals(0, parsed.first().height)
        assertEquals("https://cdn.test/x/master.m3u8", parsed.first().url)
        assertEquals(listOf(2160, 1080, 720, 480), parsed.drop(1).map { it.height })
    }

    @Test fun renditionsWithoutPlaylistStillParsed() {
        val parsed = VidyStreamExtractor.parseQualitySources(payload(withPlaylist = false))
        assertEquals(listOf(2160, 1080, 720, 480), parsed.map { it.height })
    }

    @Test fun initAndMediaSegmentsAreNeverPlaybackLinks() {
        assertFalse(VidyStreamExtractor.isHlsPlaylistUrl("https://cdn.test/x/init.mp4"))
        assertFalse(VidyStreamExtractor.isHlsPlaylistUrl("https://cdn.test/x/seg-1.m4s"))
        assertTrue(VidyStreamExtractor.isHlsPlaylistUrl("https://cdn.test/x/master.m3u8"))
        val urls = VidyStreamExtractor.parseQualitySources(payload()).map { it.url }
        assertTrue(urls.none { it.endsWith(".mp4") || it.endsWith(".m4s") })
    }

    @Test fun apiRequestsCarryAcceptLanguage() {
        // /seed answers 403 without Accept-Language (verified against the live API).
        val headers = VidyStreamExtractor.apiHeaders()
        assertEquals("en-US,en;q=0.9", headers["Accept-Language"])
        assertEquals("https://www.vidy.st", headers["Origin"])
        assertEquals("https://www.vidy.st/", headers["Referer"])
    }
}
