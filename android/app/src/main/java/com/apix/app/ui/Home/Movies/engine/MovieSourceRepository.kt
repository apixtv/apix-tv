package com.apix.app.ui.Home.Movies.engine

import android.content.Context
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.URI
import java.util.concurrent.TimeUnit

/**
 * Downloads a signed-by-GitHub, declarative source catalog. It never downloads or executes code.
 *
 * Repository contract (root file apix-sources.json):
 * {
 *   "schemaVersion": 1,
 *   "providers": [{ "id": "provider-id", "path": "providers/provider.json" }]
 * }
 *
 * Each provider JSON is an APiX ProviderRule. All extraction runs locally in UniversalExtractor.
 */
class MovieSourceRepository(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("movie_engine_3_sources", Context.MODE_PRIVATE)
    private val gson = Gson()
    private val http = com.apix.app.security.SecureNetwork.builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    suspend fun load(repositoryUrl: String, forceRefresh: Boolean = false): List<ProviderRule> = withContext(Dispatchers.IO) {
        val manifestUrl = toManifestUrl(repositoryUrl)
        val cacheKey = "catalog:" + manifestUrl
        val cachedAt = prefs.getLong(cacheKey + ":at", 0L)
        val cachedJson = prefs.getString(cacheKey, null)
        if (!forceRefresh && !cachedJson.isNullOrBlank() && System.currentTimeMillis() - cachedAt < CACHE_TTL_MS) {
            return@withContext parseProviders(cachedJson, manifestUrl)
        }

        try {
            val manifestText = getText(manifestUrl, MAX_MANIFEST_BYTES)
            val root = JsonParser.parseString(manifestText).asJsonObject
            require(root.get("schemaVersion")?.asInt == 1) { "إصدار فهرس المصادر غير مدعوم" }
            val entries = root.getAsJsonArray("providers") ?: error("فهرس المصادر لا يحتوي providers")
            require(entries.size() <= ProviderRuleValidator.MAX_PROVIDERS) { "عدد المصادر يتجاوز الحد المسموح" }
            val providerJson = JsonObject()
            providerJson.addProperty("schemaVersion", 1)
            val providers = com.google.gson.JsonArray()
            entries.forEach { entry ->
                if (entry.isJsonPrimitive) {
                    val path = entry.asString
                    providers.add(JsonParser.parseString(getText(resolveProviderUrl(manifestUrl, path), MAX_PROVIDER_BYTES)))
                } else if (entry.isJsonObject && entry.asJsonObject.has("path")) {
                    val row = entry.asJsonObject
                    val path = row.get("path").asString
                    val provider = JsonParser.parseString(getText(resolveProviderUrl(manifestUrl, path), MAX_PROVIDER_BYTES)).asJsonObject
                    if (row.has("enabled") && !row.get("enabled").asBoolean) provider.addProperty("enabled", false)
                    if (row.has("id") && !provider.has("id")) provider.add("id", row.get("id"))
                    if (row.has("name") && !provider.has("name")) provider.add("name", row.get("name"))
                    providers.add(provider)
                } else if (entry.isJsonObject) {
                    providers.add(entry)
                }
            }
            providerJson.add("providers", providers)
            val json = providerJson.toString()
            prefs.edit().putString(cacheKey, json).putLong(cacheKey + ":at", System.currentTimeMillis()).apply()
            parseProviders(json, manifestUrl)
        } catch (error: Exception) {
            if (!cachedJson.isNullOrBlank()) return@withContext parseProviders(cachedJson, manifestUrl)
            throw IOException("تعذر تحميل إضافات محرك الأفلام: ${error.message ?: error.javaClass.simpleName}", error)
        }
    }

    private fun parseProviders(json: String, source: String): List<ProviderRule> {
        val root = JsonParser.parseString(json).asJsonObject
        val rows = root.getAsJsonArray("providers") ?: return emptyList()
        return rows.mapNotNull { row ->
            runCatching { gson.fromJson(row, ProviderRule::class.java) }.getOrNull()
        }.filter { provider ->
            provider.enabled && ProviderRuleValidator.validate(provider).isEmpty()
        }.distinctBy { it.id }.take(ProviderRuleValidator.MAX_PROVIDERS)
    }

    private fun getText(url: String, maxBytes: Long): String {
        val request = Request.Builder().url(url).header("Accept", "application/json").build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("GitHub HTTP ${response.code}")
            val body = response.body ?: throw IOException("GitHub returned an empty file")
            if (body.contentLength() > maxBytes) throw IOException("ملف الإضافة أكبر من الحد المسموح")
            val input = body.byteStream()
            val output = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8 * 1024)
            input.use {
                while (true) {
                    val count = it.read(buffer)
                    if (count < 0) break
                    if (output.size().toLong() + count > maxBytes) throw IOException("ملف الإضافة أكبر من الحد المسموح")
                    output.write(buffer, 0, count)
                }
            }
            return output.toByteArray().toString(Charsets.UTF_8)
        }
    }

    private fun toManifestUrl(raw: String): String {
        val uri = URI(raw.trim())
        require(uri.scheme == "https" && uri.userInfo == null && uri.query == null && uri.fragment == null) {
            "ضع رابط مستودع GitHub عام عبر HTTPS"
        }
        val host = uri.host?.lowercase() ?: error("رابط GitHub غير صالح")
        if (host == "raw.githubusercontent.com") {
            val path = uri.path.trimEnd('/')
            return if (path.endsWith(".json")) uri.toString() else "$path/apix-sources.json".let { "https://raw.githubusercontent.com$it" }
        }
        require(host == "github.com") { "المستودع يجب أن يكون على github.com" }
        val parts = uri.path.trim('/').split('/')
        require(parts.size >= 2) { "رابط المستودع يجب أن يحتوي owner/repository" }
        val owner = parts[0]
        val repo = parts[1].removeSuffix(".git")
        val branchAndPath = when {
            parts.size >= 4 && parts[2] == "tree" -> parts.drop(3)
            parts.size >= 4 && parts[2] == "blob" -> parts.drop(3)
            else -> listOf("main")
        }
        val branch = branchAndPath.firstOrNull().orEmpty().ifBlank { "main" }
        val filePath = if (parts.size >= 4 && parts[2] == "blob") branchAndPath.drop(1).joinToString("/")
            else if (parts.size >= 4 && parts[2] == "tree") "apix-sources.json"
            else "apix-sources.json"
        val path = if (filePath.isBlank()) "apix-sources.json" else filePath
        return "https://raw.githubusercontent.com/$owner/$repo/$branch/$path"
    }

    private fun resolveProviderUrl(manifestUrl: String, path: String): String {
        require(path.isNotBlank() && !path.startsWith("/") && !path.contains("..") && !path.contains("\\")) {
            "مسار إضافة غير صالح"
        }
        val base = URI(manifestUrl)
        val resolved = base.resolve(path).normalize()
        require(resolved.scheme == "https" && resolved.host == "raw.githubusercontent.com" &&
            resolved.path.startsWith(base.path.substringBeforeLast('/') + "/")) {
            "رابط الإضافة يجب أن يبقى داخل مستودع GitHub نفسه"
        }
        return resolved.toString()
    }

    private companion object {
        const val CACHE_TTL_MS = 6 * 60 * 60 * 1000L
        const val MAX_MANIFEST_BYTES = 512L * 1024L
        const val MAX_PROVIDER_BYTES = 1024L * 1024L
    }
}
