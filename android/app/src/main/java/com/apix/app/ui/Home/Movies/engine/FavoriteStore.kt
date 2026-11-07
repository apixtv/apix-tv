package com.apix.app.ui.Home.Movies.engine

import android.content.Context
import com.apix.app.ui.Home.Movies.data.ApixItem
import com.apix.app.ui.Home.Movies.data.ApixKind
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/** Cache and pending individual operations are partitioned by code; never overwrite another device's list. */
class FavoriteStore(private val context: Context, private val gateway: MovieGateway) {
    private val prefs = context.getSharedPreferences("vip_movie_favorites", Context.MODE_PRIVATE)
    private val gson = Gson()
    private val mutex = Mutex()
    private fun account(): String = context.getSharedPreferences("gate_prefs", 0)
        .getString("bypass_code_used", "").orEmpty().trim().lowercase(java.util.Locale.ROOT)
    private fun key(code: String) = FavoriteIdentity.accountKey(code) ?: error("حساب VIP مطلوب")
    private fun minimal(item: ApixItem): ApixItem = ApixItem(
        id = FavoriteIdentity.canonicalId(item.tmdbId, item.kind.name, item.id),
        tmdbId = item.tmdbId, title = "", kind = item.kind)
    private fun minimalJson(item: ApixItem): JSONObject = JSONObject()
        .put("id", item.id).put("tmdbId", item.tmdbId).put("kind", item.kind.name)

    fun items(): List<ApixItem> {
        val code = account(); if (code.isBlank()) return emptyList()
        return read(key(code))
    }
    private fun read(key: String): List<ApixItem> = runCatching {
        gson.fromJson<List<ApixItem>>(prefs.getString(key, "[]"), object : TypeToken<List<ApixItem>>() {}.type)
            ?: emptyList()
    }.getOrDefault(emptyList())

    suspend fun toggle(item: ApixItem) = mutex.withLock {
        val code = account()
        require(code.isNotBlank()) { "حساب VIP مطلوب لحفظ المفضلة" }
        val key = key(code)
        val entry = minimal(item)
        val current = read(key).map(::minimal).distinctBy { it.id }.toMutableList()
        val remove = current.removeAll { it.id == entry.id }
        if (!remove) current.add(entry)
        val pending = JSONObject(prefs.getString("pending:$key", "{}").orEmpty())
        pending.put(entry.id, JSONObject().put("action", if (remove) "remove" else "add")
            .put("item", minimalJson(entry)))
        prefs.edit().putString(key, JSONArray(current.map(::minimalJson)).toString())
            .putString("pending:$key", pending.toString()).apply()
        syncLocked(code, key, strict = true)
    }

    suspend fun sync(): List<ApixItem> = mutex.withLock {
        val code = account(); if (code.isBlank()) return@withLock emptyList()
        syncLocked(code, key(code))
    }

    private fun syncLocked(code: String, key: String, strict: Boolean = false): List<ApixItem> {
        try {
            val pending = JSONObject(prefs.getString("pending:$key", "{}").orEmpty())
            pending.keys().asSequence().toList().forEach { id ->
                if (account() != code) return emptyList()
                val op = pending.getJSONObject(id)
                val raw = op.getJSONObject("item")
                val old = gson.fromJson(raw.toString(), ApixItem::class.java)
                val payload = minimalJson(minimal(old))
                val response = gateway.post(JSONObject().put("action", op.getString("action")).put("item", payload))
                check(response.optBoolean("success", false)) { "لم يؤكد السيرفر حفظ المفضلة" }
                pending.remove(id)
                prefs.edit().putString("pending:$key", pending.toString()).apply()
            }
            if (account() != code) return emptyList()
            val response = gateway.post(JSONObject().put("action", "favorites"))
            val items = gson.fromJson<List<ApixItem>>(response.optJSONArray("items")?.toString() ?: "[]",
                object : TypeToken<List<ApixItem>>() {}.type) ?: emptyList()
            val entries = items.map(::minimal).distinctBy { it.id }
            if (account() == code) prefs.edit().putString(key, JSONArray(entries.map(::minimalJson)).toString()).apply()
            return entries
        } catch (e: CancellationException) { throw e
        } catch (e: Exception) { if (strict) throw e; return if (account() == code) read(key) else emptyList() }
    }
}

enum class FavoriteGroup(val title: String) {
    MOVIES("الأفلام"), SERIES("المسلسلات"), ANIMATION("الأنيميشن"), COLLECTIONS("سلاسل الأفلام");
    fun matches(item: ApixItem): Boolean {
        val collection = item.id.startsWith("collection:")
        val animation = item.kind == ApixKind.MOVIE && item.tags.any { it.equals("animation", true) || it.contains("أنمي") || it.contains("كرتون") }
        return when (this) {
            COLLECTIONS -> collection
            SERIES -> !collection && item.kind != ApixKind.MOVIE
            ANIMATION -> !collection && animation
            MOVIES -> !collection && item.kind == ApixKind.MOVIE && !animation
        }
    }
}