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
    private fun account(): String {
        val saved = context.getSharedPreferences("gate_prefs", 0)
            .getString("bypass_code_used", "").orEmpty().trim().lowercase()
        return if (saved.isNotBlank()) saved else "local_guest"
    }
    private fun key(code: String) = MessageDigest.getInstance("SHA-256").digest(code.toByteArray())
        .joinToString("") { "%02x".format(it) }

    fun items(): List<ApixItem> {
        val code = account(); if (code.isBlank()) return emptyList()
        return read(key(code))
    }
    private fun read(key: String): List<ApixItem> = runCatching {
        gson.fromJson<List<ApixItem>>(prefs.getString(key, "[]"), object : TypeToken<List<ApixItem>>() {}.type)
            ?: emptyList()
    }.getOrDefault(emptyList())

    suspend fun toggle(item: ApixItem) = mutex.withLock {
        val code = account(); if (code.isBlank()) return@withLock
        val key = key(code)
        val current = read(key).toMutableList()
        val remove = current.removeAll { it.id == item.id }
        if (!remove) current.add(item.copy(playbackUrl = "", seasons = emptyList()))
        val pending = JSONObject(prefs.getString("pending:$key", "{}").orEmpty())
        pending.put(item.id, JSONObject().put("action", if (remove) "remove" else "add")
            .put("item", JSONObject(gson.toJson(item.copy(playbackUrl = "", seasons = emptyList())))))
        prefs.edit().putString(key, gson.toJson(current)).putString("pending:$key", pending.toString()).apply()
        syncLocked(code, key)
    }

    suspend fun sync(): List<ApixItem> = mutex.withLock {
        val code = account(); if (code.isBlank()) return@withLock emptyList()
        syncLocked(code, key(code))
    }

    private fun syncLocked(code: String, key: String): List<ApixItem> {
        if (code == "local_guest") return read(key)
        try {
            val pending = JSONObject(prefs.getString("pending:$key", "{}").orEmpty())
            pending.keys().asSequence().toList().forEach { id ->
                if (account() != code) return emptyList()
                val op = pending.getJSONObject(id)
                gateway.post(JSONObject().put("action", op.getString("action")).put("item", op.getJSONObject("item")))
                pending.remove(id)
                prefs.edit().putString("pending:$key", pending.toString()).apply()
            }
            if (account() != code) return emptyList()
            val response = gateway.post(JSONObject().put("action", "favorites"))
            val items = gson.fromJson<List<ApixItem>>(response.optJSONArray("items")?.toString() ?: "[]",
                object : TypeToken<List<ApixItem>>() {}.type) ?: emptyList()
            if (account() == code) prefs.edit().putString(key, gson.toJson(items)).apply()
            return items
        } catch (e: CancellationException) { throw e
        } catch (_: Exception) { return if (account() == code) read(key) else emptyList() }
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