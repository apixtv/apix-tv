package com.apix.app

import com.apix.app.ui.Home.Movies.data.anime.AnimeEpisodeMapper
import com.apix.app.ui.Home.Movies.data.anime.AnimeStreamClassifier
import com.apix.app.ui.Home.Movies.data.anime.AnimeStreamClassifier.Candidate
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AnimeServerClassifierTest {

    private val multiText = """
        #EXTM3U
        #EXT-X-STREAM-INF:BANDWIDTH=5000000,RESOLUTION=1920x1080
        1080/index.m3u8
        #EXT-X-STREAM-INF:BANDWIDTH=2500000,RESOLUTION=1280x720
        720/index.m3u8
        #EXT-X-STREAM-INF:BANDWIDTH=900000,RESOLUTION=854x480
        480/index.m3u8
    """.trimIndent()

    private val twoText = """
        #EXTM3U
        #EXT-X-STREAM-INF:BANDWIDTH=5000000,RESOLUTION=1920x1080
        a/1080.m3u8
        #EXT-X-STREAM-INF:BANDWIDTH=2500000,RESOLUTION=1280x720
        a/720.m3u8
    """.trimIndent()

    private val singleMaster = """
        #EXTM3U
        #EXT-X-STREAM-INF:BANDWIDTH=1793705,RESOLUTION=1920x1080
        1080p/nut-1.txt
    """.trimIndent()

    private fun probe(url: String, text: String, dub: Boolean = false) =
        AnimeStreamClassifier.parsePlaylist(Candidate(url = url, dub = dub), url, text)

    @Test
    fun bestMultiIsMainOthersAreNamedAndChildrenDropped() {
        val m1 = probe("https://a.example/x/master.m3u8", multiText)
        val m2 = probe("https://b.example/y/playlist.txt", twoText)
        val single = probe("https://c.example/z/master.m3u8", singleMaster)
        // child rendition of m1, reported separately by the page
        val child = AnimeStreamClassifier.Probed(Candidate(url = "https://a.example/x/720/index.m3u8"))

        val out = AnimeStreamClassifier.classify(1, "anime_aniembed", listOf(single, child, m2, m1))

        assertEquals(3, out.size)
        assertEquals("anime_aniembed", out[0].sourceId)
        assertEquals("مصدر رئيسي 1 (متعدد الدقة)", out[0].sourceName)
        assertEquals("https://a.example/x/master.m3u8", out[0].url)
        assertEquals(0, out[0].quality)
        assertEquals("مصدر رئيسي 1 - سيرفر متعدد 2", out[1].sourceName)
        assertEquals("مصدر رئيسي 1 - سيرفر دقة 1080", out[2].sourceName)
        assertEquals(1080, out[2].quality)
        assertTrue(out.none { it.url.endsWith("720/index.m3u8") })
    }

    @Test
    fun singleQualityOnlyStillGivesAMainServer() {
        val s1 = probe("https://n.example/s/deeznuts.txt", singleMaster)
        val out = AnimeStreamClassifier.classify(2, "anime_animeembed", listOf(s1))
        assertEquals(1, out.size)
        assertEquals("anime_animeembed", out[0].sourceId)
        assertEquals("مصدر رئيسي 2 (1080p)", out[0].sourceName)
    }

    @Test
    fun segmentsAndErrorPagesAreNeverServers() {
        val seg = AnimeStreamClassifier.parsePlaylist(Candidate(url = "https://x/media/abc"), "https://x/media/abc", "\u0047binary")
        val good = probe("https://x/master.m3u8", multiText)
        val out = AnimeStreamClassifier.classify(1, "anime_aniembed", listOf(seg, good))
        assertEquals(1, out.size)
    }

    // ------------------------------------------------------------ AniList mapping

    @Test
    fun absoluteEpisodeFromTmdbSeasons() {
        val seasons = listOf(
            AnimeEpisodeMapper.TmdbSeason(0, 10),
            AnimeEpisodeMapper.TmdbSeason(1, 26),
            AnimeEpisodeMapper.TmdbSeason(2, 18),
            AnimeEpisodeMapper.TmdbSeason(3, 11),
        )
        assertEquals(25, AnimeEpisodeMapper.absoluteEpisode(seasons, 1, 25))
        assertEquals(47, AnimeEpisodeMapper.absoluteEpisode(seasons, 3, 3))
        // TMDB already numbering absolutely inside a season
        assertEquals(1180, AnimeEpisodeMapper.absoluteEpisode(listOf(AnimeEpisodeMapper.TmdbSeason(1, 61), AnimeEpisodeMapper.TmdbSeason(22, 120)), 22, 1180))
    }

    private fun node(id: Int, format: String, eps: Int?, year: Int, vararg rel: Pair<String, JSONObject>): JSONObject {
        val edges = org.json.JSONArray()
        rel.forEach { (type, n) -> edges.put(JSONObject().put("relationType", type).put("node", n)) }
        return JSONObject().put("id", id).put("format", format).put("type", "ANIME")
            .put("episodes", eps ?: JSONObject.NULL)
            .put("startDate", JSONObject().put("year", year).put("month", 1))
            .put("relations", JSONObject().put("edges", edges))
    }

    @Test
    fun soloLevelingTmdbS1E25MapsToAniListSeason2Episode13() = runBlocking {
        val s2Stub = node(176496, "TV", 13, 2025)
        val s1 = node(151807, "TV", 12, 2024, "SEQUEL" to s2Stub)
        val s2 = node(176496, "TV", 13, 2025, "PREQUEL" to node(151807, "TV", 12, 2024), "SEQUEL" to node(213846, "MOVIE", 1, 2026))
        val db = mapOf(151807 to s1, 176496 to s2)
        val r = AnimeEpisodeMapper.mapAbsolute(s1, 25) { db[it] }
        assertEquals(176496 to 13, r)
    }

    @Test
    fun onePieceIgnoresOneEpisodeOnaPrequel() = runBlocking {
        val ona = node(167404, "ONA", 1, 1998)
        val op = node(21, "TV", null, 1999, "PREQUEL" to ona)
        val db = mapOf(21 to op, 167404 to node(167404, "ONA", 1, 1998, "SEQUEL" to node(21, "TV", null, 1999)))
        val r = AnimeEpisodeMapper.mapAbsolute(op, 1180) { db[it] }
        assertEquals(21 to 1180, r)
    }

    @Test
    fun movieBetweenSeasonsIsStepThroughNotCounted() = runBlocking {
        val tv2 = node(129874, "TV", 7, 2021, "SEQUEL" to node(142329, "TV", 11, 2021))
        val movie = node(112151, "MOVIE", 1, 2020, "SEQUEL" to node(129874, "TV", 7, 2021))
        val tv1 = node(101922, "TV", 26, 2019, "SEQUEL" to node(112151, "MOVIE", 1, 2020))
        val tv3 = node(142329, "TV", 11, 2021)
        val db = mapOf(101922 to tv1, 112151 to movie, 129874 to tv2, 142329 to tv3)
        assertEquals(142329 to 4, AnimeEpisodeMapper.mapAbsolute(tv1, 37) { db[it] })
    }

    @Test
    fun scoringPrefersMatchingTitleYearAndFormat() {
        val hints = AnimeEpisodeMapper.TmdbHints(titles = listOf("Solo Leveling"), year = 2024)
        fun m(id: Int, title: String, fmt: String, year: Int) = JSONObject().put("id", id).put("format", fmt)
            .put("title", JSONObject().put("english", title).put("romaji", title))
            .put("startDate", JSONObject().put("year", year))
        val best = AnimeEpisodeMapper.best(listOf(
            m(176496, "Solo Leveling Season 2 -Arise from the Shadow-", "TV", 2025),
            m(184694, "Solo Leveling -ReAwakening-", "MOVIE", 2024),
            m(151807, "Solo Leveling", "TV", 2024),
        ), hints)
        assertEquals(151807, best?.optInt("id"))
    }
}
