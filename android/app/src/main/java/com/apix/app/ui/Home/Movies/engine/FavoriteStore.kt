package com.apix.app.ui.Home.Movies.engine

import android.content.Context
import com.apix.app.ui.Home.Movies.data.ApixItem
import com.apix.app.ui.Home.Movies.data.ApixKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/** Cache and pending individual operations are partitioned by code; never overwrite another device's list. */
class FavoriteStore(private val context: Context, private val gateway: MovieGateway) {
    private val prefs = context.getSharedPreferences("vip_movie_favorites", Context.MODE_PRIVATE)
    private val mutex = Mutex()
    private fun account(): String = context.getSharedPreferences("gate_prefs", 0)
        .getString("bypass_code_used", "").orEmpty().trim().lowercase(java.util.Locale.ROOT)
    private fun key(code: String) = FavoriteIdentity.accountKey(code) ?: "guest_favorites"
    private fun minimal(item: ApixItem): ApixItem = ApixItem(
        id = FavoriteIdentity.canonicalId(item.tmdbId, item.kind.name, item.id),
        tmdbId = FavoriteIdentity.tmdbId(item.tmdbId, item.id), title = "", kind = item.kind)
    private fun minimalJson(item: ApixItem): JSONObject = JSONObject()
        .put("id", item.id).put("tmdbId", item.tmdbId).put("kind", item.kind.name)

    fun items(): List<ApixItem> {
        val code = account()
        val k = if (code.isNotBlank()) key(code) else "guest_favorites"
        return read(k)
    }
    private fun parseItem(raw: JSONObject): ApixItem? {
        val kind = runCatching { ApixKind.valueOf(raw.optString("kind")) }.getOrNull() ?: return null
        val id = raw.optString("id")
        val tmdbId = FavoriteIdentity.tmdbId(raw.optInt("tmdbId"), id)
        return runCatching { minimal(ApixItem(id = id, tmdbId = tmdbId, title = "", kind = kind)) }.getOrNull()
    }
    private fun parseItems(raw: String): List<ApixItem> = runCatching {
        val array = JSONArray(raw)
        (0 until array.length()).mapNotNull { i -> array.optJSONObject(i)?.let(::parseItem) }.distinctBy { it.id }
    }.getOrDefault(emptyList())
    private fun read(key: String): List<ApixItem> = parseItems(prefs.getString(key, "[]").orEmpty())

    suspend fun toggle(item: ApixItem) = mutex.withLock {
        val (code, key) = applyLocal(item)
        syncLocked(code, key)
    }

    /** Instant local add/remove; the queued operation is pushed later by [sync]. */
    suspend fun toggleLocal(item: ApixItem) = mutex.withLock { applyLocal(item); Unit }

    private fun applyLocal(item: ApixItem): Pair<String, String> {
        val code = account()
        val key = if (code.isNotBlank()) key(code) else "guest_favorites"
        val entry = minimal(item)
        val current = read(key).map(::minimal).distinctBy { it.id }.toMutableList()
        val remove = current.removeAll { it.id == entry.id }
        if (!remove) current.add(entry)
        val pending = JSONObject(prefs.getString("pending:$key", "{}").orEmpty())
        pending.put(entry.id, JSONObject().put("action", if (remove) "remove" else "add")
            .put("item", minimalJson(entry)))
        prefs.edit().putString(key, JSONArray(current.map(::minimalJson)).toString())
            .putString("pending:$key", pending.toString()).apply()
        return code to key
    }

    suspend fun sync(): List<ApixItem> = mutex.withLock {
        val code = account()
        if (code.isBlank()) {
            return@withLock read("guest_favorites").map(::minimal).distinctBy { it.id }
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
                val payload = minimalJson(old)
                val response = gateway.post(JSONObject().put("action", op.getString("action")).put("item", payload), code)
                check(response.optBoolean("success", false)) { "لم يؤكد السيرفر حفظ المفضلة" }
                pending.remove(id)
                prefs.edit().putString("pending:$key", pending.toString()).apply()
            }
            if (account() != code) return emptyList()
            val response = gateway.post(JSONObject().put("action", "favorites"), code)
            check(response.has("items")) { "تعذر قراءة المفضلة من السيرفر" }
            val entries = parseItems(response.getJSONArray("items").toString())
            if (account() == code) prefs.edit().putString(key, JSONArray(entries.map(::minimalJson)).toString()).apply()
            return entries
        } catch (e: CancellationException) { throw e
        } catch (e: Exception) { android.util.Log.w("FavoriteStore", "Favorite sync deferred (${e.javaClass.simpleName})"); return if (account() == code) read(key) else emptyList() }
    }
}

enum class FavoriteGroup(val title: String) {
    MOVIES("الأفلام"), SERIES("المسلسلات"), ANIME("الأنمي"), ANIMATION("الأنيميشن"), COLLECTIONS("سلاسل الأفلام");
    fun matches(item: ApixItem): Boolean {
        val collection = item.id.startsWith("collection:")
        val animation = item.kind == ApixKind.MOVIE && animation(item)
        return when (this) {
            COLLECTIONS -> collection
            SERIES -> !collection && item.kind == ApixKind.SERIES && !animation(item)
            ANIME -> !collection && (item.kind == ApixKind.ANIME || (item.kind == ApixKind.SERIES && animation(item)))
            ANIMATION -> !collection && animation
            MOVIES -> !collection && item.kind == ApixKind.MOVIE && !animation
        }
    }
    private fun animation(item: ApixItem): Boolean = item.tags.any {
        it.equals("animation", true) || it.contains("أنمي") || it.contains("كرتون") || it.contains("أنميشن") || it.contains("رسوم")
    }
}
