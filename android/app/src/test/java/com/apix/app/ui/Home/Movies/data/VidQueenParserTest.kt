package com.apix.app.ui.Home.Movies.data

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class VidQueenParserTest {
    private val p = VidQueenParser

    @Test fun embedPathsForMovieAndEpisode() {
        assertEquals("https://vidqueen.st/embed/movie/569094", p.embedUrl(569094, null, null))
        assertEquals("https://vidqueen.st/embed/tv/1399/1/1", p.embedUrl(1399, 1, 1))
        assertEquals("https://vidqueen.st/embed/tv/1399/2/5", p.embedUrl(1399, 2, 5))
        assertNull(p.embedUrl(0, null, null))
        assertNull(p.embedUrl(1399, 1, null))
        assertNull(p.embedUrl(1399, 0, 1))
    }

    @Test fun apiResponseUrlsRecognised() {
        assertTrue(p.isApiResponseUrl("https://q.vidgold.vip/movie?id=569094&mode=json&sources=s4&sw=1"))
        assertTrue(p.isApiResponseUrl("https://q.vidgold.vip/tv?id=1399&season=1&episode=1&mode=json&sources=s4&sw=1&vgp=abc.def"))
        assertFalse(p.isApiResponseUrl("https://q.vidgold.vip/tmdb/3/movie/569094"))
        assertFalse(p.isApiResponseUrl("https://q.vidgold.vip/vd/v1/abc/langs?peek=1"))
        assertFalse(p.isApiResponseUrl("https://evil.test/movie?mode=json"))
        assertEquals("s4", p.sourceCode("https://q.vidgold.vip/movie?id=1&mode=json&sources=s4"))
        assertEquals("https://q.vidgold.vip/movie?id=1&mode=json&vh=1&sources=s2",
            p.withSourceCode("https://q.vidgold.vip/movie?id=1&mode=json&sources=s4&vh=1", "s2"))
    }

    @Test fun urlClassification() {
        assertEquals(VidQueenParser.UrlKind.HLS, p.classify("https://cdn2.ngcloud.app/movie/abc/index.m3u8"))
        assertEquals(VidQueenParser.UrlKind.HLS, p.classify("https://media.punkflix.net/s/x/index.m3u8?t=1&s=2"))
        assertEquals(VidQueenParser.UrlKind.DASH, p.classify("https://cdn.test/a/manifest.mpd"))
        assertEquals(VidQueenParser.UrlKind.INIT_SEGMENT, p.classify("https://cdn.test/a/init.mp4"))
        assertEquals(VidQueenParser.UrlKind.MEDIA_SEGMENT, p.classify("https://cdn.test/a/chunk-12.m4s"))
        assertEquals(VidQueenParser.UrlKind.MEDIA_SEGMENT, p.classify("https://v3.infinix.st/api"))
        assertEquals(VidQueenParser.UrlKind.THUMBNAIL_VTT, p.classify("https://eruzei.com/thumbnail/x/thumbnail.vtt"))
        assertEquals(VidQueenParser.UrlKind.SUBTITLE, p.classify("https://cache.vdrk.site/v1/vtt/movie/569094/Arabic.vtt"))
    }

    /** Shape of the live s4 (Obsidian) response; URLs replaced by placeholders. */
    private fun obsidian(metaId: Int = 569094) = JSONObject()
        .put("meta", JSONObject().put("id", metaId))
        .put("subtitles", JSONArray())
        .put("source", JSONObject()
            .put("source", "s4").put("label", "Obsidian").put("h", 804)
            .put("url", "https://cdn2.ngcloud.app/movie/TOKEN/")
            .put("qualities", JSONArray()
                .put(JSONObject().put("quality", "Auto").put("codec", "h264").put("type", "hls")
                    .put("url", "https://cdn2.ngcloud.app/movie/TOKEN/index.m3u8"))
                .put(JSONObject().put("quality", "1080p").put("type", "hls")
                    .put("url", "https://cdn.test/movie/init.mp4"))
                .put(JSONObject().put("quality", "720p").put("type", "hls")
                    .put("url", "https://cdn.test/movie/seg-3.m4s"))))

    @Test fun obsidianSourceParsedAndSegmentsRejected() {
        val parsed = p.parseResponse(obsidian(), 569094)!!
        assertEquals(1, parsed.sources.size)
        val s = parsed.sources.single()
        assertEquals("Obsidian", s.label)
        assertEquals(0, s.quality)
        assertEquals(VidQueenParser.UrlKind.HLS, s.kind)
        assertTrue(s.url.endsWith("index.m3u8"))
    }

    @Test fun bloodstoneInlineManifestCountedButNeverEmittedAsUrl() {
        val root = JSONObject().put("source", JSONObject().put("label", "Bloodstone")
            .put("manifest", "#EXTM3U\n#EXT-X-VERSION:3\n#EXTINF:6,\nhttps://cdn.test/a.ts\n")
            .put("url", "https://v3.infinix.st/api"))
        val parsed = p.parseResponse(root, 569094)!!
        assertTrue(parsed.sources.isEmpty())
        assertEquals(1, parsed.inlineManifestCount)
    }

    @Test fun responseWithoutSourceIgnoredAndForeignTitleRejected() {
        val empty = p.parseResponse(JSONObject("""{"meta":null,"source":null,"subtitles":[]}"""), 569094)!!
        assertTrue(empty.sources.isEmpty() && empty.subtitles.isEmpty())
        assertNull(p.parseResponse(obsidian(metaId = 1234), 569094))
    }

    @Test fun allSubtitlesKeptWithEveryArabicCopy() {
        val subs = JSONArray()
        fun add(label: String, file: String, source: String = "v1") =
            subs.put(JSONObject().put("label", label).put("file", file).put("type", "vtt").put("source", source))
        add("Arabic", "https://cache.vdrk.site/v1/vtt/movie/569094/Arabic.vtt")
        add("Arabic2", "https://cache.vdrk.site/v1/vtt/movie/569094/Arabic2.vtt")
        add("Arabic3", "https://cache.vdrk.site/v1/vtt/movie/569094/Arabic3.vtt")
        add("Arabic4", "https://cache.vdrk.site/v1/vtt/movie/569094/Arabic4.vtt")
        add("Arabic - العربية", "https://cache.vdrk.site/v3/movie/569094/Arabic - العربية.vtt", "v2")
        add("Arabic", "https://cache.vdrk.site/v1/vtt/movie/569094/Arabic.vtt") // same file → dropped
        add("English", "https://cache.vdrk.site/v1/vtt/movie/569094/English.vtt")
        add("Albanian Hi2", "https://cache.vdrk.site/v1/vtt/movie/569094/Albanian Hi2.vtt")
        add("Preview", "https://eruzei.com/thumbnail/abc/thumbnail.vtt")
        val parsed = p.parseSubtitles(subs)
        assertEquals(7, parsed.size)
        val arabic = parsed.filter { it.languageCode == "ar" }
        assertEquals(listOf("Arabic", "Arabic2", "Arabic3", "Arabic4", "Arabic - العربية"), arabic.map { it.label })
        assertTrue(parsed.all { it.mimeType == "text/vtt" })
        assertTrue(parsed.none { it.url.contains("thumbnail") })
        assertTrue(parsed.none { it.url.contains(' ') })
        assertEquals("en", parsed.first { it.label == "English" }.languageCode)
        assertEquals("sq", parsed.first { it.label == "Albanian Hi2" }.languageCode)
    }

    @Test fun manifestTextRecognised() {
        assertTrue(p.isHlsText("\uFEFF#EXTM3U\n#EXT-X-VERSION:3"))
        assertFalse(p.isHlsText("WEBVTT\n\n00:00:01.000 --> 00:00:02.000\nمرحبا"))
    }
}
