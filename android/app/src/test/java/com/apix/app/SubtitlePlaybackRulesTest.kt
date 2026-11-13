package com.apix.app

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
}
