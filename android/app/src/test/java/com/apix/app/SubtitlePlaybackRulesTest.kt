package com.apix.app

import com.apix.app.data.FallbackServer
import com.apix.app.data.PlayerConfig
import com.apix.app.data.SubtitleTrack
import com.apix.app.player.*
import com.apix.app.ui.Home.Movies.data.*
import kotlinx.coroutines.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.*
import org.junit.Test

class SubtitlePlaybackRulesTest {
    @Test fun tmdbFallbackIsAcceptedWithoutMetadata() {
        assertEquals("550", SubtitleLookupRules.contentId("", 550))
        assertEquals("550", SubtitleLookupRules.contentId("550"))
        assertEquals("tt0137523", SubtitleLookupRules.contentId("tt0137523", 550))
        assertFalse(SubtitleLookupRules.isImdb("550"))
        assertNull(SubtitleLookupRules.contentId("https://bad.test"))
        assertNull(SubtitleLookupRules.contentId("12345678901"))
    }
    @Test fun vidySearchSupportsMovieAndEpisodeTmdb() {
        assertEquals("550", VidySubtitleExtractor.searchUrl("550")?.toHttpUrl()?.queryParameter("id"))
        val url = VidySubtitleExtractor.searchUrl("1399", 2, 3).orEmpty()
        assertTrue(url.contains("id=1399&season=2&episode=3"))
        assertNull(VidySubtitleExtractor.searchUrl("not-an-id"))
    }
    @Test fun metadataCannotEraseCaptionsOrSwitchVideo() {
        val track = SubtitleTrack("https://subs.test/ar.srt", "ar")
        val active = PlayerConfig(url = "https://active.test/video", subtitles = listOf(track))
        val next = PlaybackUpdates.metadata(active, PlayerConfig(url = "https://new.test/video", subtitles = emptyList()))
        assertEquals(active.url, next.url)
        assertEquals(listOf(track), next.subtitles)
    }
    @Test fun bothPlayerActivityAliasesAreHonored() {
        assertTrue(PlayerSelection.useActivity("engine2"))
        assertTrue(PlayerSelection.useActivity("player_activity"))
        assertFalse(PlayerSelection.useActivity("kt"))
        assertFalse(PlayerSelection.useActivity(null))
    }
    @Test fun activityMetadataKeepsUserSelectedSourceAndHeaders() {
        val active = StreamConfig().apply {
            progressKey = "movie:550"; url = "https://chosen.test/video"
            customHeaders = mapOf("Origin" to "https://chosen.test")
            subtitleTracks = listOf(StreamConfig.SubtitleTrack().apply { url = "https://subs.test/ar.srt" })
        }
        val incoming = StreamConfig().apply { progressKey = "movie:550"; url = "https://first.test/video"; subtitleTracks = emptyList() }
        assertTrue(StreamPlaybackUpdates.sameContent(active, incoming))
        val next = StreamPlaybackUpdates.metadata(active, incoming)
        assertEquals("https://chosen.test/video", next.url)
        assertEquals("https://chosen.test", next.customHeaders["Origin"])
        assertEquals(1, next.subtitleTracks.size)
    }
    @Test fun retryRunsOnceAfterOneSecondAndNeverBlocksVideo() = runBlocking {
        val started = System.nanoTime()
        val calls = java.util.concurrent.atomic.AtomicInteger()
        val result = mutableListOf<String>()
        val scheduler = SubtitleFetchSchedule(this, fetch = {
            if (calls.incrementAndGet() == 1) throw java.io.IOException("temporary")
            listOf("ar")
        }, onResult = { result.add(it) })
        scheduler.start().join()
        scheduler.videoAvailable(); scheduler.videoAvailable()
        assertEquals(1, calls.get())
        coroutineContext[Job]?.children?.toList()?.joinAll()
        assertEquals(2, calls.get())
        assertEquals(listOf("ar"), result)
        assertTrue((System.nanoTime() - started) / 1_000_000 >= 1_000)
    }
    @Test fun initialLateSuccessSuppressesRetryAndFetchesDoNotOverlap() = runBlocking {
        val release = CompletableDeferred<Unit>()
        var calls = 0
        val scheduler = SubtitleFetchSchedule(this, fetch = {
            calls++; release.await(); listOf("ar", "en")
        }, onResult = {})
        val initial = scheduler.start()
        yield(); scheduler.videoAvailable(); delay(1_050)
        assertEquals(1, calls)
        release.complete(Unit); initial.join()
        coroutineContext[Job]?.children?.toList()?.joinAll()
        assertEquals(1, calls)
    }

    @Test fun vixSrcDetectLanguageFiltersOutNonArabicAndEnglish() {
        assertEquals("ar", VixSrcResolver.detectLanguage("ar", "https://vix.test/sub.vtt"))
        assertEquals("ar", VixSrcResolver.detectLanguage("Arabic", "https://vix.test/sub.vtt"))
        assertEquals("ar", VixSrcResolver.detectLanguage(null, "https://vix.test/tracks/ar.vtt"))
        assertEquals("ar", VixSrcResolver.detectLanguage(null, "https://vix.test/sub?lang=ar"))
        assertEquals("en", VixSrcResolver.detectLanguage("en", "https://vix.test/sub.vtt"))
        assertEquals("en", VixSrcResolver.detectLanguage("English", "https://vix.test/sub.vtt"))
        assertEquals("en", VixSrcResolver.detectLanguage(null, "https://vix.test/tracks/en.vtt"))
        assertEquals("und", VixSrcResolver.detectLanguage("fr", "https://vix.test/sub.vtt"))
        assertEquals("und", VixSrcResolver.detectLanguage("es", "https://vix.test/sub.vtt"))
        assertEquals("und", VixSrcResolver.detectLanguage("tr", "https://vix.test/sub.vtt"))
    }

    @Test fun metadataMergesSubtitlesAcrossSourcesIntoFallbackServers() {
        val activeTrack = SubtitleTrack("https://subs.test/vidy-ar.srt", "ar")
        val activeFallback = FallbackServer(id = "srv_1", name = "Server 1", url = "https://s1.test/video")
        val active = PlayerConfig(url = "https://s1.test/video", subtitles = listOf(activeTrack), fallbackServers = listOf(activeFallback))

        val incomingTrack = SubtitleTrack("https://subs.test/cinema-en.vtt", "en")
        val incomingFallback = FallbackServer(id = "srv_2", name = "Server 2", url = "https://s2.test/video")
        val incoming = PlayerConfig(url = "https://s2.test/video", subtitles = listOf(incomingTrack), fallbackServers = listOf(incomingFallback))

        val merged = PlaybackUpdates.metadata(active, incoming)
        val subUrls = merged.subtitles.orEmpty().map { it.url }
        assertEquals(2, subUrls.size)
        assertTrue(subUrls.contains("https://subs.test/vidy-ar.srt"))
        assertTrue(subUrls.contains("https://subs.test/cinema-en.vtt"))

        val fbSubs = merged.fallbackServers?.firstOrNull()?.subtitleTracks.orEmpty().map { it.url }
        assertEquals(2, fbSubs.size)
        assertTrue(fbSubs.contains("https://subs.test/vidy-ar.srt"))
        assertTrue(fbSubs.contains("https://subs.test/cinema-en.vtt"))
    }
}
