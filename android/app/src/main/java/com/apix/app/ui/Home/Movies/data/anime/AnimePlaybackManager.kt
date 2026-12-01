package com.apix.app.ui.Home.Movies.data.anime

import android.content.Context
import android.util.Log
import com.apix.app.ui.Home.Movies.data.ExtractorAudioSource
import com.apix.app.ui.Home.Movies.data.ExtractorLink
import com.apix.app.ui.Home.Movies.data.SubtitleData
import com.apix.app.ui.Home.Movies.engine.MoviesConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import java.util.concurrent.ConcurrentHashMap

/**
 * Manager for anime playback resolution.
 * Coordinates AniEmbed (Source 1) and AnimeEmbed (Source 2) in parallel,
 * respecting runtime configuration toggles, deduplicating streams and subtitles,
 * and reporting progressive results to playback sessions.
 */
object AnimePlaybackManager {
    private const val TAG = "AnimePlaybackManager"

    const val SOURCE_ANIEMBED = AniEmbedResolver.SOURCE_ID
    const val SOURCE_ANIMEEMBED = AnimeEmbedResolver.SOURCE_ID

    /**
     * Resolves all available anime sources in parallel.
     */
    suspend fun resolveAnimeStreams(
        context: Context,
        aniListId: Int,
        episode: Int,
        config: MoviesConfig = MoviesConfig.DEFAULT,
        onStreamAvailable: ((ExtractorLink) -> Unit)? = null,
        onSubtitleAvailable: ((SubtitleData) -> Unit)? = null,
    ): Pair<List<ExtractorLink>, List<SubtitleData>> = supervisorScope {
        val collectedStreams = ConcurrentHashMap<String, ExtractorLink>()
        val collectedSubs = ConcurrentHashMap<String, SubtitleData>()

        val s1Enabled = config.animeSource1Enabled
        val s2Enabled = config.animeSource2Enabled

        Log.d(TAG, "Starting anime resolution for AniList ID $aniListId ep $episode (S1=$s1Enabled, S2=$s2Enabled)")

        val job1 = if (s1Enabled) {
            async(Dispatchers.Main) {
                try {
                    AniEmbedResolver.resolve(
                        context = context,
                        aniListId = aniListId,
                        episode = episode,
                        onStreamFound = { s ->
                            val link = s.toExtractorLink()
                            if (collectedStreams.putIfAbsent(s.url, link) == null) {
                                onStreamAvailable?.invoke(link)
                            }
                        },
                        onSubFound = { sub ->
                            val data = sub.toSubtitleData()
                            if (collectedSubs.putIfAbsent(sub.url, data) == null) {
                                onSubtitleAvailable?.invoke(data)
                            }
                        }
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    Log.w(TAG, "Source 1 (AniEmbed) failed: ${e.message}")
                    AnimeResolveResult()
                }
            }
        } else null

        val job2 = if (s2Enabled) {
            async(Dispatchers.Main) {
                try {
                    AnimeEmbedResolver.resolve(
                        context = context,
                        aniListId = aniListId,
                        episode = episode,
                        onStreamFound = { s ->
                            val link = s.toExtractorLink()
                            if (collectedStreams.putIfAbsent(s.url, link) == null) {
                                onStreamAvailable?.invoke(link)
                            }
                        },
                        onSubFound = { sub ->
                            val data = sub.toSubtitleData()
                            if (collectedSubs.putIfAbsent(sub.url, data) == null) {
                                onSubtitleAvailable?.invoke(data)
                            }
                        }
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    Log.w(TAG, "Source 2 (AnimeEmbed) failed: ${e.message}")
                    AnimeResolveResult()
                }
            }
        } else null

        val res1 = job1?.await() ?: AnimeResolveResult()
        val res2 = job2?.await() ?: AnimeResolveResult()

        // Combine and deduplicate
        val allStreams = (res1.streams + res2.streams).map { it.toExtractorLink() }
        allStreams.forEach { link ->
            collectedStreams.putIfAbsent(link.url, link)
        }

        val allSubs = (res1.subtitles + res2.subtitles).map { it.toSubtitleData() }
        allSubs.forEach { sub ->
            collectedSubs.putIfAbsent(sub.url, sub)
        }

        Pair(collectedStreams.values.toList(), collectedSubs.values.toList())
    }
}
