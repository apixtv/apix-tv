package com.apix.app.ui.Home.Movies.engine

import android.content.Context
import com.apix.app.ui.Home.Movies.data.ApixItem
import com.apix.app.ui.Home.Movies.data.ApixKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

/** Cache and pending individual operations are partitioned by code; never overwrite another device's list. */
class FavoriteStore(private val context: Context, private val gateway: MovieGateway) {
    private val prefs = context.getSharedPreferences("vip_movie_favorites", Context.MODE_PRIVATE)
    private val mutex = Mutex()

    private fun account(): String = context.getSharedPreferences("gate_prefs", 0)
        .getString("bypass_code_used", "").orEmpty().trim().lowercase(java.util.Locale.ROOT)

    private fun key(code: String) = FavoriteIdentity.accountKey(code) ?: "guest_favorites"

    private fun packItem(item: ApixItem): ApixItem {
        val canonical = FavoriteIdentity.canonicalId(item.tmdbId, item.kind.name, item.id)
        val tmdb = FavoriteIdentity.tmdbId(item.tmdbId, item.id)
        return item.copy(
            id = canonical,
            tmdbId = tmdb,
            title = item.title.ifBlank { "" },
            posterUrl = item.posterUrl.ifBlank { "" }
        )
    }

    private fun itemJson(item: ApixItem): JSONObject = JSONObject()
        .put("id", item.id)
        .put("tmdbId", item.tmdbId)
        .put("kind", item.kind.name)
        .put("title", item.title)
        .put("posterUrl", item.posterUrl)
        .put("backdropUrl", item.backdropUrl)
        .put("year", item.year)
        .put("rating", item.rating)
        .put("genre", item.genre)
        .put("tags", JSONArray(item.tags))

    private fun parseItem(raw: JSONObject): ApixItem? {
        val kind = runCatching { ApixKind.valueOf(raw.optString("kind")) }.getOrNull() ?: return null
        val id = raw.optString("id")
        val tmdbId = FavoriteIdentity.tmdbId(raw.optInt("tmdbId"), id)
        val tagsList = mutableListOf<String>()
        raw.optJSONArray("tags")?.let { arr ->
            for (i in 0 until arr.length()) {
                val t = arr.optString(i)
                if (t.isNotBlank()) tagsList.add(t)
            }
        }
        return ApixItem(
            id = id,
            tmdbId = tmdbId,
            title = raw.optString("title"),
            posterUrl = raw.optString("posterUrl"),
            backdropUrl = raw.optString("backdropUrl"),
            year = raw.optString("year"),
            rating = raw.optString("rating", ""),
            genre = raw.optString("genre", ""),
            kind = kind,
            tags = tagsList
        )
    }

    private fun parseItems(raw: String): List<ApixItem> = runCatching {
        val array = JSONArray(raw)
        (0 until array.length()).mapNotNull { i -> array.optJSONObject(i)?.let(::parseItem) }.distinctBy { it.id }
    }.getOrDefault(emptyList())

    private fun read(key: String): List<ApixItem> = parseItems(prefs.getString(key, "[]").orEmpty())

    fun items(): List<ApixItem> {
        val code = account()
        val k = if (code.isNotBlank()) key(code) else "guest_favorites"
        return read(k)
    }

    suspend fun toggle(item: ApixItem) = mutex.withLock {
        val (code, key) = applyLocal(item)
        syncLocked(code, key)
    }

    /** Instant local add/remove; the queued operation is pushed later by [sync]. */
    suspend fun toggleLocal(item: ApixItem) = mutex.withLock { applyLocal(item); Unit }

    private fun applyLocal(item: ApixItem): Pair<String, String> {
        val code = account()
        val key = if (code.isNotBlank()) key(code) else "guest_favorites"
        val entry = packItem(item)
        val current = read(key).toMutableList()
        val existingIndex = current.indexOfFirst { it.id == entry.id }
        val isRemove = existingIndex >= 0
        if (isRemove) {
            current.removeAt(existingIndex)
        } else {
            current.add(0, entry)
        }
        val pending = JSONObject(prefs.getString("pending:$key", "{}").orEmpty())
        pending.put(entry.id, JSONObject().put("action", if (isRemove) "remove" else "add")
            .put("item", itemJson(entry)))
        prefs.edit().putString(key, JSONArray(current.map(::itemJson)).toString())
            .putString("pending:$key", pending.toString()).apply()
        return code to key
    }

    suspend fun sync(): List<ApixItem> = mutex.withLock {
        val code = account()
        if (code.isBlank()) {
            return@withLock read("guest_favorites")
        }
        syncLocked(code, key(code))
    }

    private fun syncLocked(code: String, key: String): List<ApixItem> {
        try {
            val pending = JSONObject(prefs.getString("pending:$key", "{}").orEmpty())
            pending.keys().asSequence().toList().forEach { id ->
                if (account() != code) return emptyList()
                val op = pending.getJSONObject(id)
                val raw = op.getJSONObject("item")
                val old = parseItem(raw) ?: error("معرّف المفضلة غير صالح")
                val payload = itemJson(old)
                val response = gateway.post(JSONObject().put("action", op.getString("action")).put("item", payload), code)
                check(response.optBoolean("success", false)) { "لم يؤكد السيرفر حفظ المفضلة" }
                pending.remove(id)
                prefs.edit().putString("pending:$key", pending.toString()).apply()
            }
            if (account() != code) return emptyList()
            val response = gateway.post(JSONObject().put("action", "favorites"), code)
            check(response.has("items")) { "تعذر قراءة المفضلة من السيرفر" }
            val serverItems = parseItems(response.getJSONArray("items").toString())
            // Merge local items with server items so newly added titles/posters aren't lost
            val localItems = read(key)
            val merged = mutableListOf<ApixItem>()
            val seen = mutableSetOf<String>()
            for (s in serverItems) {
                val loc = localItems.firstOrNull { it.id == s.id }
                val itemToUse = if (s.title.isNotBlank()) s else (loc ?: s)
                if (seen.add(itemToUse.id)) merged.add(itemToUse)
            }
            for (l in localItems) {
                if (seen.add(l.id)) merged.add(l)
            }
            if (account() == code) {
                prefs.edit().putString(key, JSONArray(merged.map(::itemJson)).toString()).apply()
            }
            return merged
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("FavoriteStore", "Favorite sync deferred (${e.javaClass.simpleName})")
            return if (account() == code) read(key) else emptyList()
        }
    }
}

enum class FavoriteGroup(val title: String) {
    MOVIES("الأفلام"),
    SERIES("المسلسلات"),
    ANIME("الأنمي"),
    ANIMATION("الأنيميشن"),
    COLLECTIONS("سلاسل الأفلام");

    fun matches(item: ApixItem): Boolean {
        val collection = item.id.startsWith("collection:")
        val isJaKoAnime = isAnimeWork(item)
        val isAnim = isAnimationWork(item)
        return when (this) {
            COLLECTIONS -> collection
            ANIME -> !collection && isJaKoAnime
            ANIMATION -> !collection && !isJaKoAnime && isAnim
            SERIES -> !collection && !isJaKoAnime && !isAnim && item.kind == ApixKind.SERIES
            MOVIES -> !collection && !isJaKoAnime && !isAnim && item.kind == ApixKind.MOVIE
        }
    }

    private fun isAnimeWork(item: ApixItem): Boolean {
        if (item.kind == ApixKind.ANIME) return true
        if (item.isAnime() || item.isTimdpAnime()) return true
        val lang = item.originalLanguage.trim().lowercase(java.util.Locale.ROOT)
        if (lang in setOf("ja", "ko", "zh") && isAnimationWork(item)) return true
        val titleLower = (item.title + " " + item.subtitle).lowercase(java.util.Locale.ROOT)
        return titleLower.contains("أنمي") || titleLower.contains("anime")
    }

    private fun isAnimationWork(item: ApixItem): Boolean {
        if (item.tags.any {
            it.equals("animation", true) || it.contains("أنمي") || it.contains("كرتون") ||
                it.contains("أنميشن") || it.contains("رسوم")
        }) return true
        val g = item.genre.lowercase(java.util.Locale.ROOT)
        if (g.contains("أنميشن") || g.contains("رسوم") || g.contains("animation") || g.contains("كرتون")) return true
        val s = item.subtitle.lowercase(java.util.Locale.ROOT)
        if (s.contains("أنميشن") || s.contains("رسوم") || s.contains("كرتون")) return true
        return false
    }
}
