package com.apix.app.ui.Home.Movies.data

import android.content.Context
import androidx.compose.runtime.Immutable
import org.json.JSONArray
import org.json.JSONObject

/**
 * "آخر ما تم مشاهدته": local, on-device only watch history (never sent to the server).
 * One entry per work (a movie, or a series/anime with its latest episode). Keeps the newest
 * [MAX_ITEMS]; adding a new one beyond that drops the oldest.
 */
@Immutable
data class WatchHistoryEntry(
    val item: ApixItem,
    val season: Int? = null,
    val episode: Int? = null,
    val progressKey: String = "",
    val updatedAt: Long = 0L,
    /** 0f..1f from the local playback-progress store; null when unknown (finished or not started). */
    val progress: Float? = null,
) {
    val id: String get() = item.id
    val isEpisode: Boolean get() = episode != null && episode > 0
}

object WatchHistoryStore {
    const val MAX_ITEMS = 30
    private const val PREFS = "apix_watch_history"
    private const val KEY = "entries"

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun progressKey(itemId: String, season: Int?, episode: Int?) = "${itemId}_s${season ?: 0}_e${episode ?: 0}"

    @Synchronized
    fun record(c: Context, item: ApixItem, season: Int?, episode: Int?) {
        if (item.id.isBlank() || item.id.startsWith("collection:")) return
        val current = readRaw(c).filterNot { it.item.id == item.id }.toMutableList()
        current.add(0, WatchHistoryEntry(
            item = item, season = season?.takeIf { it > 0 }, episode = episode?.takeIf { it > 0 },
            progressKey = progressKey(item.id, season, episode), updatedAt = System.currentTimeMillis(),
        ))
        write(c, current.take(MAX_ITEMS))
    }

    @Synchronized
    fun remove(c: Context, itemId: String) = write(c, readRaw(c).filterNot { it.item.id == itemId })

    @Synchronized
    fun clear(c: Context) { prefs(c).edit().remove(KEY).commit() }

    /** Entries newest first, with live progress from [com.apix.app.PlaybackProgressStore]. */
    fun entries(c: Context): List<WatchHistoryEntry> = readRaw(c).map { e ->
        val rec = com.apix.app.PlaybackProgressStore.record(c, e.progressKey)
        when {
            rec != null && rec.durationMs > 0 -> e.copy(progress = (rec.positionMs.toFloat() / rec.durationMs).coerceIn(0f, 1f))
            else -> e
        }
    }

    private fun readRaw(c: Context): List<WatchHistoryEntry> = runCatching {
        val arr = JSONArray(prefs(c).getString(KEY, "[]").orEmpty())
        (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let(::parse) }
    }.getOrDefault(emptyList())

    private fun write(c: Context, list: List<WatchHistoryEntry>) {
        val arr = JSONArray()
        list.take(MAX_ITEMS).forEach { arr.put(toJson(it)) }
        prefs(c).edit().putString(KEY, arr.toString()).commit()
    }

    private fun toJson(e: WatchHistoryEntry): JSONObject {
        val i = e.item
        return JSONObject()
            .put("season", e.season ?: 0).put("episode", e.episode ?: 0)
            .put("progressKey", e.progressKey).put("updatedAt", e.updatedAt)
            .put("item", JSONObject()
                .put("id", i.id).put("tmdbId", i.tmdbId).put("title", i.title)
                .put("altTitles", JSONArray(i.altTitles)).put("subtitle", i.subtitle)
                .put("overview", i.overview.take(400)).put("posterUrl", i.posterUrl)
                .put("backdropUrl", i.backdropUrl).put("year", i.year).put("rating", i.rating)
                .put("genre", i.genre).put("studioId", i.studioId).put("kind", i.kind.name)
                .put("tags", JSONArray(i.tags)).put("originalLanguage", i.originalLanguage)
                .put("originalTitle", i.originalTitle).put("imdbId", i.imdbId)
                .put("aniListId", i.aniListId).put("contentProvider", i.contentProvider)
                .put("releaseDate", i.releaseDate)
                // Season numbers + their AniList ids only (no episode lists) — anime playback
                // needs the per-season AniList id to resume the exact same entry.
                .put("seasons", JSONArray().apply {
                    i.seasons.forEach { s -> put(JSONObject().put("number", s.number).put("title", s.title).put("aniListId", s.aniListId ?: 0)) }
                }))
    }

    private fun strings(a: JSONArray?): List<String> =
        a?.let { arr -> (0 until arr.length()).map { arr.optString(it) }.filter { it.isNotBlank() } }.orEmpty()

    private fun parse(o: JSONObject): WatchHistoryEntry? {
        val r = o.optJSONObject("item") ?: return null
        val kind = runCatching { ApixKind.valueOf(r.optString("kind")) }.getOrNull() ?: return null
        val id = r.optString("id").ifBlank { return null }
        val seasons = r.optJSONArray("seasons")?.let { arr ->
            (0 until arr.length()).mapNotNull { k ->
                arr.optJSONObject(k)?.let { s -> ApixSeason(number = s.optInt("number"), title = s.optString("title"), aniListId = s.optInt("aniListId").takeIf { it > 0 }) }
            }
        }.orEmpty()
        val item = ApixItem(
            id = id, tmdbId = r.optInt("tmdbId"), title = r.optString("title"),
            altTitles = strings(r.optJSONArray("altTitles")), subtitle = r.optString("subtitle"),
            overview = r.optString("overview"), posterUrl = r.optString("posterUrl"),
            backdropUrl = r.optString("backdropUrl"), year = r.optString("year"),
            rating = r.optString("rating"), genre = r.optString("genre"), studioId = r.optString("studioId"),
            kind = kind, tags = strings(r.optJSONArray("tags")), seasons = seasons,
            originalLanguage = r.optString("originalLanguage"), originalTitle = r.optString("originalTitle"),
            imdbId = r.optString("imdbId"), aniListId = r.optInt("aniListId"),
            contentProvider = r.optString("contentProvider"), releaseDate = r.optString("releaseDate"),
        )
        return WatchHistoryEntry(
            item = item, season = o.optInt("season").takeIf { it > 0 }, episode = o.optInt("episode").takeIf { it > 0 },
            progressKey = o.optString("progressKey"), updatedAt = o.optLong("updatedAt"),
        )
    }
}
