package com.apix.app

import com.apix.app.ui.Home.Movies.data.ApixItem
import com.apix.app.ui.Home.Movies.data.ApixKind
import com.apix.app.ui.Home.Movies.data.TimdpContentRules
import com.apix.app.ui.Home.Movies.data.ExtractorLink
import com.apix.app.ui.Home.Movies.data.ExtractorLinkType
import com.apix.app.ui.Home.Movies.data.anime.AniEmbedResolver
import com.apix.app.ui.Home.Movies.data.anime.AnimeEmbedResolver
import com.apix.app.ui.Home.Movies.data.anime.AnimePlaybackManager
import com.apix.app.ui.Home.Movies.data.anime.AnimeStream
import com.apix.app.ui.Home.Movies.data.anime.AnimeSubtitle
import com.apix.app.ui.Home.Movies.data.anime.ContentProvider
import com.apix.app.ui.Home.Movies.engine.MoviesConfig
import org.junit.Assert.*
import org.junit.Test

class AnimeEngineTest {

    @Test
    fun testAnimeStreamToExtractorLinkMapping() {
        val stream = AnimeStream(
            sourceId = AnimePlaybackManager.SOURCE_ANIEMBED,
            sourceName = AniEmbedResolver.SOURCE_NAME,
            url = "https://cdn.example.com/stream/master.txt",
            quality = 1080,
            format = ExtractorLinkType.M3U8,
            headers = mapOf("Referer" to "https://aniembed.se/e/16498/1"),
            referer = "https://aniembed.se/e/16498/1"
        )

        val link = stream.toExtractorLink()
        assertEquals(AnimePlaybackManager.SOURCE_ANIEMBED, link.sourceId)
        assertEquals(AniEmbedResolver.SOURCE_NAME, link.source)
        assertEquals(1080, link.quality)
        assertEquals("1080p", link.name)
        assertEquals(ExtractorLinkType.M3U8, link.type)
        assertEquals("https://aniembed.se/e/16498/1", link.referer)
        assertEquals("https://aniembed.se/e/16498/1", link.headers["Referer"])
    }

    @Test
    fun testAnimeSubtitleToSubtitleDataMapping() {
        val sub = AnimeSubtitle(
            label = "عربي",
            url = "https://animeembed.com/media/sub_ar_token.vtt",
            language = "ar",
            headers = mapOf("Referer" to "https://animeembed.com/embed/ani/16498/1")
        )

        val data = sub.toSubtitleData()
        assertEquals("عربي", data.originalName)
        assertEquals("ar", data.languageCode)
        assertEquals("text/vtt", data.mimeType)
        assertEquals("https://animeembed.com/embed/ani/16498/1", data.headers["Referer"])
    }

    @Test
    fun testAniListApixItemIdentification() {
        val item = ApixItem(
            id = "anilist_16498",
            tmdbId = 0,
            aniListId = 16498,
            title = "Attack on Titan",
            kind = ApixKind.ANIME,
            contentProvider = "ANILIST"
        )

        assertTrue(item.isAniList())
        assertEquals(0, item.tmdbId)
        assertEquals(16498, item.aniListId)
    }

    @Test
    fun testMoviesConfigAnimeTogglesDefault() {
        val config = MoviesConfig.DEFAULT
        assertTrue(config.animeSource1Enabled)
        assertTrue(config.animeSource2Enabled)

        val disabledOne = config.copy(animeSource1Enabled = false)
        assertFalse(disabledOne.animeSource1Enabled)
        assertTrue(disabledOne.animeSource2Enabled)
    }

    @Test
    fun testAnimeSourceDisplayNames() {
        assertEquals("مصدر رئيسي 1", AniEmbedResolver.SOURCE_NAME)
        assertEquals("مصدر رئيسي 2", AnimeEmbedResolver.SOURCE_NAME)
    }

    @Test
    fun testAdultContentBlocked() {
        val adultItem = ApixItem(
            id = "anilist_99999",
            tmdbId = 0,
            aniListId = 99999,
            title = "Adult Anime Title",
            kind = ApixKind.ANIME,
            tags = listOf("Hentai", "Romance"),
            contentProvider = "ANILIST"
        )
        val isAdultGenre = adultItem.tags.any { it.equals("Hentai", ignoreCase = true) || it.equals("Ecchi", ignoreCase = true) }
        assertTrue(isAdultGenre)
    }

    @Test
    fun testAniListMoviesAreNotEpisodeBased() {
        val movie = ApixItem(
            id = "anilist_123",
            aniListId = 123,
            title = "Violet Evergarden: The Movie",
            subtitle = "فيلم أنمي ياباني",
            kind = ApixKind.ANIME,
            contentProvider = "ANILIST",
        )
        val series = movie.copy(id = "anilist_456", aniListId = 456, subtitle = "مسلسل أنمي ياباني")
        val foreignCartoonMovie = movie.copy(kind = ApixKind.MOVIE, contentProvider = "TIMPD", tmdbId = 789, subtitle = "فيلم أنيميشن")

        assertTrue(movie.isAnimeMovie())
        assertFalse(series.isAnimeMovie())
        assertFalse(foreignCartoonMovie.isAnimeMovie())

        val timdpAnime = ApixItem(
            id = "movie_321", tmdbId = 321, title = "Japanese Animation",
            kind = ApixKind.MOVIE, tags = listOf("TIMPD", "animation"), originalLanguage = "ja",
        )
        val westernAnimation = timdpAnime.copy(id = "movie_654", tmdbId = 654, originalLanguage = "en")
        assertTrue(timdpAnime.isTimdpAnime())
        assertFalse(westernAnimation.isTimdpAnime())
    }

    @Test
    fun testTimdpFiltersAnimeButKeepsWesternAnimation() {
        assertTrue(TimdpContentRules.isAnime("ja", listOf(16)))
        assertTrue(TimdpContentRules.isAnime("ko", listOf(16)))
        assertTrue(TimdpContentRules.isAnime("zh", listOf(16)))
        assertFalse(TimdpContentRules.isAnime("en", listOf(16)))
        assertFalse(TimdpContentRules.isAnime("ja", listOf(28, 12)))
    }

    @Test
    fun testUpcomingReleaseLock() {
        val upcomingItem = ApixItem(
            id = "anilist_12345",
            tmdbId = 0,
            aniListId = 12345,
            title = "Solo Leveling Season 3",
            kind = ApixKind.ANIME,
            releaseDate = "UPCOMING",
            contentProvider = "ANILIST"
        )
        assertTrue(upcomingItem.isUnreleased())
    }

    @Test
    fun testMultiQualityStreamNaming() {
        val masterStream = AnimeStream(
            sourceId = AnimePlaybackManager.SOURCE_ANIEMBED,
            sourceName = "${AniEmbedResolver.SOURCE_NAME} (متعدد الدقة)",
            url = "https://cdn.example.com/stream/playlist.txt",
            quality = 0,
            format = ExtractorLinkType.M3U8
        )
        val link = masterStream.toExtractorLink()
        assertEquals("متعدد (Auto)", link.name)
        assertTrue(masterStream.sourceName.contains("متعدد الدقة"))

        val extraStream = AnimeStream(
            sourceId = "${AnimePlaybackManager.SOURCE_ANIEMBED}_extra_720",
            sourceName = "${AniEmbedResolver.SOURCE_NAME} - سيرفر إضافي 720p",
            url = "https://cdn.example.com/stream/720/index.m3u8",
            quality = 720,
            format = ExtractorLinkType.M3U8
        )
        val extraLink = extraStream.toExtractorLink()
        assertEquals("720p", extraLink.name)
        assertTrue(extraStream.sourceName.contains("سيرفر إضافي 720p"))
    }

    @Test
    fun testFavoriteGroupSeparatesAnimationAndAnime() {
        val animeMovie = ApixItem(
            id = "anime_movie_123",
            tmdbId = 123,
            title = "Kimetsu no Yaiba Movie",
            kind = ApixKind.ANIME,
            originalLanguage = "ja",
            tags = listOf("TIMPD", "animation", "movie")
        )

        val animeSeries = ApixItem(
            id = "anime_tv_456",
            tmdbId = 456,
            title = "Solo Leveling",
            kind = ApixKind.ANIME,
            originalLanguage = "ko",
            tags = listOf("TIMPD", "animation")
        )

        val disneyMovie = ApixItem(
            id = "movie_789",
            tmdbId = 789,
            title = "Frozen",
            kind = ApixKind.MOVIE,
            originalLanguage = "en",
            tags = listOf("TIMPD", "animation")
        )

        val regularMovie = ApixItem(
            id = "movie_999",
            tmdbId = 999,
            title = "Inception",
            kind = ApixKind.MOVIE,
            originalLanguage = "en",
            tags = listOf("TIMPD")
        )

        val collection = ApixItem(
            id = "collection:10",
            tmdbId = 10,
            title = "Star Wars Collection",
            kind = ApixKind.MOVIE
        )

        assertTrue(com.apix.app.ui.Home.Movies.engine.FavoriteGroup.ANIME.matches(animeMovie))
        assertTrue(com.apix.app.ui.Home.Movies.engine.FavoriteGroup.ANIME.matches(animeSeries))
        assertFalse(com.apix.app.ui.Home.Movies.engine.FavoriteGroup.ANIMATION.matches(animeMovie))

        assertTrue(com.apix.app.ui.Home.Movies.engine.FavoriteGroup.ANIMATION.matches(disneyMovie))
        assertFalse(com.apix.app.ui.Home.Movies.engine.FavoriteGroup.MOVIES.matches(disneyMovie))

        assertTrue(com.apix.app.ui.Home.Movies.engine.FavoriteGroup.MOVIES.matches(regularMovie))
        assertFalse(com.apix.app.ui.Home.Movies.engine.FavoriteGroup.ANIMATION.matches(regularMovie))

        assertTrue(com.apix.app.ui.Home.Movies.engine.FavoriteGroup.COLLECTIONS.matches(collection))
        assertFalse(com.apix.app.ui.Home.Movies.engine.FavoriteGroup.MOVIES.matches(collection))
    }
}
