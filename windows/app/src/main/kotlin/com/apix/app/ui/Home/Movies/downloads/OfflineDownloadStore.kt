package com.apix.app.ui.Home.Movies.downloads

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

enum class DownloadStatus { QUEUED, DOWNLOADING, COMPLETED, FAILED }

/** A subtitle that will be fetched with the video (Arabic first, max 3). */
data class PendingSubtitle(
    val url: String,
    val label: String,
    val language: String,
    val mimeType: String,
    val headers: Map<String, String> = emptyMap(),
)

/** A subtitle file saved next to the video, merged into offline playback. */
data class OfflineSubtitle(
    val label: String,
    val language: String,
    val path: String,
    val mimeType: String,
)

/**
 * One offline movie or episode. Everything lives in the app's private storage
 * (filesDir/apix_downloads/<folder>), so no storage permission is needed and nothing
 * appears in the gallery.
 */
data class OfflineDownload(
    val id: String,
    val itemId: String,
    val tmdbId: Int = 0,
    val title: String,
    val kind: String = "MOVIE",
    val isMovie: Boolean = true,
    val season: Int? = null,
    val episode: Int? = null,
    val episodeTitle: String = "",
    val posterUrl: String = "",
    val backdropUrl: String = "",
    val posterPath: String? = null,
    val qualityLabel: String = "",
    val qualityHeight: Int = 0,
    val sourceUrl: String = "",
    /** "hls" or "file". */
    val sourceType: String = "file",
    /** Absolute media-playlist url chosen inside a master playlist (hls only). */
    val variantUrl: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val progress: Float = 0f,
    val localPath: String? = null,
    val subtitles: List<OfflineSubtitle> = emptyList(),
    val pendingSubtitles: List<PendingSubtitle> = emptyList(),
    val createdAt: Long = System.currentTimeMillis(),
    val completedAt: Long = 0L,
    val error: String? = null,
) {
    val isSeriesEpisode: Boolean get() = !isMovie && episode != null
    val folderName: String get() = id.replace(Regex("[^A-Za-z0-9_.-]"), "_").take(120)
}

object OfflineDownloadStore {
    private const val ROOT = "apix_downloads"
    private const val INDEX = "index.json"

    private val state = MutableStateFlow<List<OfflineDownload>>(emptyList())
    val downloads: StateFlow<List<OfflineDownload>> = state
    @Volatile private var loaded = false

    fun idFor(itemId: String, season: Int?, episode: Int?): String =
        if (season == null && episode == null) itemId else "${itemId}_s${season ?: 0}_e${episode ?: 0}"

    fun rootDir(context: Context): File = File(context.filesDir, ROOT).apply { mkdirs() }
    fun dirFor(context: Context, entry: OfflineDownload): File = File(rootDir(context), entry.folderName).apply { mkdirs() }

    @Synchronized
    fun ensureLoaded(context: Context) {
        if (loaded) return
        loaded = true
        val file = File(rootDir(context), INDEX)
        val list = runCatching {
            val arr = JSONArray(file.readText())
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(::fromJson) }
        }.getOrDefault(emptyList())
        // A download interrupted by the app being closed is shown as failed (can be retried).
        state.value = list.map {
            if (it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.QUEUED)
                it.copy(status = DownloadStatus.FAILED, error = it.error ?: "توقف التحميل، اضغط مطولاً لإعادة المحاولة")
            else it
        }
    }

    fun all(context: Context): List<OfflineDownload> { ensureLoaded(context); return state.value }
    fun get(context: Context, id: String): OfflineDownload? = all(context).firstOrNull { it.id == id }

    @Synchronized
    fun upsert(context: Context, entry: OfflineDownload) {
        ensureLoaded(context)
        val next = state.value.filterNot { it.id == entry.id }.toMutableList()
        next.add(0, entry)
        state.value = next
        persist(context)
    }

    @Synchronized
    fun update(context: Context, id: String, persistNow: Boolean = true, block: (OfflineDownload) -> OfflineDownload) {
        ensureLoaded(context)
        state.value = state.value.map { if (it.id == id) block(it) else it }
        if (persistNow) persist(context)
    }

    /** Deletes the video, its subtitles and poster. */
    @Synchronized
    fun remove(context: Context, id: String) {
        ensureLoaded(context)
        val entry = state.value.firstOrNull { it.id == id }
        state.value = state.value.filterNot { it.id == id }
        persist(context)
        if (entry != null) runCatching { File(rootDir(context), entry.folderName).deleteRecursively() }
        context.getSharedPreferences(PROGRESS_PREFS, Context.MODE_PRIVATE).edit().remove(id).apply()
    }

    @Synchronized
    private fun persist(context: Context) {
        runCatching {
            val arr = JSONArray()
            state.value.forEach { arr.put(toJson(it)) }
            val dir = rootDir(context)
            val tmp = File(dir, "$INDEX.tmp")
            tmp.writeText(arr.toString())
            val target = File(dir, INDEX)
            if (!tmp.renameTo(target)) { target.writeText(arr.toString()); tmp.delete() }
        }
    }

    // ------------------------------------------------------------ offline resume position
    const val PROGRESS_PREFS = "apix_offline_progress"
    fun savePosition(context: Context, id: String, positionMs: Long, durationMs: Long) {
        val p = context.getSharedPreferences(PROGRESS_PREFS, Context.MODE_PRIVATE)
        if (durationMs > 0 && positionMs > durationMs - 15_000) p.edit().remove(id).apply()
        else p.edit().putString(id, "$positionMs/$durationMs").apply()
    }
    fun position(context: Context, id: String): Pair<Long, Long>? {
        val raw = context.getSharedPreferences(PROGRESS_PREFS, Context.MODE_PRIVATE).getString(id, null) ?: return null
        val a = raw.substringBefore('/').toLongOrNull() ?: return null
        val b = raw.substringAfter('/').toLongOrNull() ?: 0L
        return a to b
    }

    // ------------------------------------------------------------------- json
    private fun mapJson(map: Map<String, String>) = JSONObject().apply { map.forEach { (k, v) -> put(k, v) } }
    private fun jsonMap(o: JSONObject?): Map<String, String> = buildMap { o?.keys()?.forEach { put(it, o.optString(it)) } }

    private fun toJson(e: OfflineDownload) = JSONObject().apply {
        put("id", e.id); put("itemId", e.itemId); put("tmdbId", e.tmdbId); put("title", e.title)
        put("kind", e.kind); put("isMovie", e.isMovie)
        e.season?.let { put("season", it) }; e.episode?.let { put("episode", it) }
        put("episodeTitle", e.episodeTitle); put("posterUrl", e.posterUrl); put("backdropUrl", e.backdropUrl)
        e.posterPath?.let { put("posterPath", it) }
        put("qualityLabel", e.qualityLabel); put("qualityHeight", e.qualityHeight)
        put("sourceUrl", e.sourceUrl); put("sourceType", e.sourceType)
        e.variantUrl?.let { put("variantUrl", it) }
        put("headers", mapJson(e.headers)); put("status", e.status.name)
        put("downloadedBytes", e.downloadedBytes); put("totalBytes", e.totalBytes); put("progress", e.progress.toDouble())
        e.localPath?.let { put("localPath", it) }
        put("subtitles", JSONArray().apply { e.subtitles.forEach { s ->
            put(JSONObject().put("label", s.label).put("language", s.language).put("path", s.path).put("mimeType", s.mimeType))
        } })
        put("pendingSubtitles", JSONArray().apply { e.pendingSubtitles.forEach { s ->
            put(JSONObject().put("url", s.url).put("label", s.label).put("language", s.language)
                .put("mimeType", s.mimeType).put("headers", mapJson(s.headers)))
        } })
        put("createdAt", e.createdAt); put("completedAt", e.completedAt)
        e.error?.let { put("error", it) }
    }

    private fun fromJson(o: JSONObject): OfflineDownload? {
        val id = o.optString("id").takeIf { it.isNotBlank() } ?: return null
        val subs = o.optJSONArray("subtitles")
        val pending = o.optJSONArray("pendingSubtitles")
        return OfflineDownload(
            id = id,
            itemId = o.optString("itemId"),
            tmdbId = o.optInt("tmdbId"),
            title = o.optString("title"),
            kind = o.optString("kind", "MOVIE"),
            isMovie = o.optBoolean("isMovie", true),
            season = if (o.has("season")) o.optInt("season") else null,
            episode = if (o.has("episode")) o.optInt("episode") else null,
            episodeTitle = o.optString("episodeTitle"),
            posterUrl = o.optString("posterUrl"),
            backdropUrl = o.optString("backdropUrl"),
            posterPath = o.optString("posterPath").takeIf { it.isNotBlank() },
            qualityLabel = o.optString("qualityLabel"),
            qualityHeight = o.optInt("qualityHeight"),
            sourceUrl = o.optString("sourceUrl"),
            sourceType = o.optString("sourceType", "file"),
            variantUrl = o.optString("variantUrl").takeIf { it.isNotBlank() },
            headers = jsonMap(o.optJSONObject("headers")),
            status = runCatching { DownloadStatus.valueOf(o.optString("status")) }.getOrDefault(DownloadStatus.FAILED),
            downloadedBytes = o.optLong("downloadedBytes"),
            totalBytes = o.optLong("totalBytes"),
            progress = o.optDouble("progress", 0.0).toFloat(),
            localPath = o.optString("localPath").takeIf { it.isNotBlank() },
            subtitles = (0 until (subs?.length() ?: 0)).mapNotNull { i ->
                val s = subs?.optJSONObject(i) ?: return@mapNotNull null
                OfflineSubtitle(s.optString("label"), s.optString("language"), s.optString("path"), s.optString("mimeType"))
            },
            pendingSubtitles = (0 until (pending?.length() ?: 0)).mapNotNull { i ->
                val s = pending?.optJSONObject(i) ?: return@mapNotNull null
                PendingSubtitle(s.optString("url"), s.optString("label"), s.optString("language"),
                    s.optString("mimeType"), jsonMap(s.optJSONObject("headers")))
            },
            createdAt = o.optLong("createdAt"),
            completedAt = o.optLong("completedAt"),
            error = o.optString("error").takeIf { it.isNotBlank() },
        )
    }

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0) return "0 MB"
        val mb = bytes / (1024.0 * 1024.0)
        return if (mb >= 1024) String.format(java.util.Locale.US, "%.2f GB", mb / 1024.0)
        else String.format(java.util.Locale.US, "%.0f MB", mb)
    }
}
