package com.apix.app

import com.apix.app.ui.Home.Movies.data.SubtitleApiFallback
import com.apix.app.ui.Home.Movies.data.SubtitleData
import com.apix.app.ui.Home.Movies.data.anime.AnimeSubtitleLanguage
import com.apix.app.ui.Home.Movies.engine.SubtitleApiSourceConfig
import com.apix.app.ui.Home.Movies.engine.SubtitleApiSourcesConfig
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.charset.Charset
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class SubtitleApiFallbackTest {
    private val enabled = SubtitleApiSourcesConfig(
        wyzie = SubtitleApiSourceConfig(enabled = true, hasKeys = true, languages = listOf("ar")),
        subdl = SubtitleApiSourceConfig(enabled = true, hasKeys = true, languages = listOf("ar", "en")),
    )
    private fun sub(lang: String, name: String = lang) = SubtitleData(originalName = name, url = "https://s.test/$lang.srt", languageCode = lang)

    @Test fun arabicFromNormalEngineSkipsApiSources() {
        assertFalse(SubtitleApiFallback.shouldRun(enabled, listOf(sub("en"), sub("ar"))))
        assertFalse(SubtitleApiFallback.shouldRun(enabled, listOf(sub("", "Arabic"))))
        assertFalse(SubtitleApiFallback.shouldRun(enabled, listOf(sub("ara"))))
    }

    @Test fun missingArabicRunsFallbackOnlyWhenPanelEnabledIt() {
        assertTrue(SubtitleApiFallback.shouldRun(enabled, listOf(sub("en"))))
        assertTrue(SubtitleApiFallback.shouldRun(enabled, emptyList()))
        assertFalse(SubtitleApiFallback.shouldRun(null, emptyList()))
        val noKeys = SubtitleApiSourcesConfig(wyzie = SubtitleApiSourceConfig(enabled = true, hasKeys = false, languages = listOf("ar")))
        assertFalse(SubtitleApiFallback.shouldRun(noKeys, emptyList()))
        val noLangs = SubtitleApiSourcesConfig(subdl = SubtitleApiSourceConfig(enabled = true, hasKeys = true, languages = emptyList()))
        assertFalse(SubtitleApiFallback.shouldRun(noLangs, emptyList()))
    }

    @Test fun responseIsCappedAtTwoPerLanguagePerSource() {
        val arr = JSONArray()
        repeat(4) { arr.put(JSONObject().put("provider", "subdl").put("language", "ar").put("url", "https://dl.subdl.com/$it.zip").put("archive", true)) }
        repeat(3) { arr.put(JSONObject().put("provider", "wyzie").put("language", "ar").put("url", "https://sub.wyzie.io/c/$it")) }
        arr.put(JSONObject().put("provider", "wyzie").put("language", "ar").put("url", "http://insecure.test/x"))
        arr.put(JSONObject().put("provider", "other").put("language", "ar").put("url", "https://x.test/y"))
        val parsed = SubtitleApiFallback.parseResponse(JSONObject().put("subtitles", arr))
        assertEquals(2, parsed.count { it.provider == "subdl" })
        assertEquals(2, parsed.count { it.provider == "wyzie" })
        assertTrue(parsed.first { it.provider == "subdl" }.archive)
    }

    @Test fun requestCarriesEpisodeIdentityAndNeverKeys() {
        val tv = SubtitleApiFallback.requestJson(SubtitleApiFallback.Request(1429, "tt2560140", false, 2, 5, "Attack on Titan", "2013"))!!
        assertEquals("subtitle_fallback", tv.getString("action"))
        assertEquals("tv", tv.getString("type"))
        assertEquals(2, tv.getInt("season")); assertEquals(5, tv.getInt("episode"))
        assertFalse(tv.has("key")); assertFalse(tv.has("api_key"))
        val movie = SubtitleApiFallback.requestJson(SubtitleApiFallback.Request(372058, null, true, null, null, "Your Name", "2016"))!!
        assertEquals("movie", movie.getString("type")); assertFalse(movie.has("season"))
        assertNull(SubtitleApiFallback.requestJson(SubtitleApiFallback.Request(1, null, false, null, null, "", "")))
        assertNull(SubtitleApiFallback.requestJson(SubtitleApiFallback.Request(0, null, true, null, null, "", "")))
    }

    @Test fun animeRequestCarriesAniListAndAbsoluteEpisodeNumbers() {
        val anime = SubtitleApiFallback.Request(
            tmdbId = 1429,
            imdbId = "tt2560140",
            isMovie = false,
            season = 2,
            episode = 8,
            title = "Example Anime",
            year = "2024",
            isAnime = true,
            aniListId = 21,
            aniListEpisode = 5,
            absoluteEpisode = 56,
            imdbSeason = 2,
            imdbEpisode = 13,
            animeSeriesPriority = true,
        )
        val body = SubtitleApiFallback.requestJson(anime)!!
        assertTrue(body.getBoolean("isAnime"))
        assertEquals(21, body.getInt("aniListId"))
        assertEquals(5, body.getInt("aniListEpisode"))
        assertEquals(56, body.getInt("absoluteEpisode"))
        assertEquals(2, body.getInt("imdbSeason"))
        assertEquals(13, body.getInt("imdbEpisode"))
        assertTrue(body.getBoolean("animeSeriesPriority"))
        assertEquals(2, body.getInt("season"))
        assertEquals(8, body.getInt("episode"))
        assertFalse(body.has("api_key"))
    }

    @Test fun windows1256ArabicIsDecoded() {
        val text = "1\n00:00:01,000 --> 00:00:02,000\nمرحبا بك\n"
        val raw = text.toByteArray(Charset.forName("windows-1256"))
        assertEquals(text, SubtitleApiFallback.decode(raw))
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + text.toByteArray(Charsets.UTF_8)
        assertEquals(text, SubtitleApiFallback.decode(bom))
    }

    @Test fun archivePicksRequestedEpisode() {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            listOf("Show.S01E04.srt" to "four", "Show.S01E05.srt" to "five", "readme.txt" to "x").forEach { (n, c) ->
                z.putNextEntry(ZipEntry(n)); z.write(c.toByteArray()); z.closeEntry()
            }
        }
        val zip = out.toByteArray()
        assertTrue(SubtitleApiFallback.isZip(zip))
        assertEquals("Show.S01E05.srt", SubtitleApiFallback.pickArchiveEntry(zip, 5)?.first)
        assertNull(SubtitleApiFallback.pickArchiveEntry(zip, 9))
        assertTrue(SubtitleApiFallback.matchesEpisode("[Sub] Naruto - 05 [1080p].ass", 5))
        assertFalse(SubtitleApiFallback.matchesEpisode("Show.S01E15.srt", 5))
    }

    @Test fun animeTrackLanguageUsesWholeTokens() {
        assertEquals("ar", AnimeSubtitleLanguage.detect("ar", ""))
        assertEquals("ar", AnimeSubtitleLanguage.detect("", "ar-SA"))
        assertEquals("ar", AnimeSubtitleLanguage.detect(null, "العربية"))
        assertEquals("ar", AnimeSubtitleLanguage.detect(null, "Arabic (Saudi)"))
        assertEquals("en", AnimeSubtitleLanguage.detect(null, "English"))
        // Used to be tagged Arabic by substring checks.
        assertEquals("other", AnimeSubtitleLanguage.detect(null, null, "https://cdn.test/archive/paradise.vtt"))
        assertEquals("other", AnimeSubtitleLanguage.detect(null, ""))
        assertEquals("ar", AnimeSubtitleLanguage.detect(null, null, "https://cdn.test/subs/ep5_ara.vtt"))
    }
}
