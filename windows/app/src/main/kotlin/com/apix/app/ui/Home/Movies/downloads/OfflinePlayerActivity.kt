package com.apix.app.ui.Home.Movies.downloads

import android.content.Context
import com.apix.app.PlaybackProgressStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Windows counterpart of Android OfflinePlayerActivity: a downloaded movie / episode opens in
 * the app's own player (MoviePlayerScreen, VLC) with its saved subtitles, Arabic first, and
 * resumes where it was left. Offline progress stays out of "continue watching".
 */
object OfflinePlayerActivity {
    private val _request = MutableStateFlow<String?>(null)
    /** Player JSON for the shell to open; null when no offline playback is pending. */
    val request: StateFlow<String?> = _request
    @Volatile private var playingId: String? = null

    private fun progressKey(id: String) = "offline:$id"

    fun open(context: Context, entryId: String) {
        val entry = OfflineDownloadStore.get(context, entryId) ?: return
        val path = entry.localPath?.takeIf { File(it).exists() } ?: return
        val subs = JSONArray()
        entry.subtitles.filter { File(it.path).exists() }
            .sortedByDescending { it.language.startsWith("ar", true) }
            .forEachIndexed { i, s ->
                subs.put(JSONObject().put("url", File(s.path).toURI().toString())
                    .put("language", s.language.ifBlank { "ar" })
                    .put("name", s.label.ifBlank { "ترجمة ${i + 1}" })
                    .put("source", "offline"))
            }
        val resume = (OfflineDownloadStore.position(context, entryId)?.first ?: 0L).let { if (it > 5_000) it - 2_000 else 0L }
        val title = if (entry.isSeriesEpisode) "${entry.title} • الموسم ${entry.season ?: 1} • الحلقة ${entry.episode}" else entry.title
        val server = JSONObject().put("id", "offline").put("name", "ملف محفوظ").put("url", File(path).toURI().toString())
        val json = JSONObject()
            .put("title", title)
            .put("actionType", "native")
            .put("isVod", true)
            .put("isMovie", entry.isMovie)
            .put("progressKey", progressKey(entryId))
            .put("startPositionMs", resume)
            .put("servers", JSONArray().put(server))
            .put("subtitleTracks", subs)
        // Start clean so a previous resume point of this key doesn't override the offline one.
        PlaybackProgressStore.clear(context, progressKey(entryId))
        com.apix.app.ui.screens.EpisodeNavigator.clear()
        playingId = entryId
        _request.value = json.toString()
    }

    /** Called by the shell when the player closes: keep the position in the downloads only. */
    fun onClosed(context: Context) {
        val id = playingId ?: return
        playingId = null
        _request.value = null
        val key = progressKey(id)
        val rec = PlaybackProgressStore.record(context, key)
        if (rec != null && rec.durationMs > 0) OfflineDownloadStore.savePosition(context, id, rec.positionMs, rec.durationMs)
        PlaybackProgressStore.clear(context, key)
    }

    val isActive: Boolean get() = playingId != null
}
