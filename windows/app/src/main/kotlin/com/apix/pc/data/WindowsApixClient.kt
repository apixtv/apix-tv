package com.apix.pc.data

import com.apix.pc.security.HardwareId
import com.apix.pc.security.WindowsVault
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.util.Locale
import java.util.concurrent.TimeUnit

data class TvMediaItem(
    val id: String, val title: String, val originalTitle: String, val kind: String,
    val tmdbId: Int, val imdbId: String, val aniListId: Int,
    val poster: String, val backdrop: String, val overview: String,
    val year: String, val rating: String, val raw: JSONObject = JSONObject()
)
data class TvSubtitleTrack(val name: String, val language: String, val url: String, val mimeType: String,
                           val headers: Map<String, String> = emptyMap())
data class TvResolvedSource(val label: String, val stream: StreamConfig, val quality: Int,
                            val subtitles: List<TvSubtitleTrack>)
data class TvMovieConfig(val enabled: Boolean, val timpdEnabled: Boolean, val movieWorkers: List<String>,
                         val subtitleWorkers: List<String>, val subtitleInternal: Boolean, val subtitleWorkerEnabled: Boolean,
                         val subtitleLanguages: List<String>, val subtitleMaxPerLanguage: Int)

class WindowsApixClient {
    private val http = OkHttpClient.Builder().connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS).writeTimeout(15, TimeUnit.SECONDS).followRedirects(true).build()
    private val jsonType = "application/json; charset=utf-8".toMediaType()
    private val baseUrl get() = ApixConfig.baseUrl.trimEnd('/')
    private val anonKey get() = ApixConfig.anonKey
    private val deviceId get() = HardwareId.get()
    @Volatile private var cachedConfig: TvMovieConfig? = null

    fun verifyVip(code: String, model: String = "Windows Desktop"): JSONObject {
        require(baseUrl.isNotBlank()) { "WORKER_URL / CLOUD_URL غير موجود في إعدادات البناء" }
        val req = JSONObject().put("code", code.trim()).put("device_id", deviceId).put("model", model)
        val result = postFunction("/functions/v1/verify-access-code", req)
        if (!result.optBoolean("success", false)) throw IllegalStateException(
            result.optString("message").ifBlank { when (result.optString("error")) {
                "MAX_DEVICES_REACHED" -> "وصل الحساب إلى الحد الأقصى للأجهزة"
                "DEVICE_BANNED" -> "هذا الجهاز محظور من الحساب"
                "EXPIRED" -> "انتهت صلاحية الاشتراك"
                "ACCOUNT_DISABLED" -> "الحساب معطّل"
                else -> "كود VIP غير صحيح أو تعذّر التحقق"
            } }
        )
        WindowsVault.put("vip_code", code.trim())
        return result
    }

    fun vipAccount(): JSONObject = postMovieGateway(JSONObject().put("action", "account"), true)
    fun vipFavorites(): JSONArray = postMovieGateway(JSONObject().put("action", "favorites"), true).optJSONArray("items") ?: JSONArray()

    fun setFavorite(item: TvMediaItem, add: Boolean) {
        val kind = when (item.kind.lowercase(Locale.ROOT)) {
            "movie" -> "MOVIE"
            "anime" -> "ANIME"
            else -> "SERIES"
        }
        val value = JSONObject().put("id", item.id).put("title", item.title).put("kind", kind)
            .put("poster", item.poster).put("year", item.year).put("tmdbId", item.tmdbId)
            .put("aniListId", item.aniListId)
        postMovieGateway(JSONObject().put("action", if (add) "add" else "remove").put("item", value), true)
    }

    fun config(force: Boolean = false): TvMovieConfig {
        if (!force) cachedConfig?.let { return it }
        val reply = postMovieGateway(JSONObject().put("action", "config"), false)
        val root = reply.optJSONObject("config") ?: reply
        val movie = root.optJSONObject("movieEngine3")
        val subs = root.optJSONObject("subtitleEngines")
        val worker = subs?.optJSONObject("worker")
        val languages = (subs?.optJSONArray("requiredLanguages") ?: JSONArray()).strings()
            .map(::normalizeLanguage).filter { it in setOf("ar", "en") }.distinct().ifEmpty { listOf("ar", "en") }
        return TvMovieConfig(
            root.optBoolean("enabled", true), root.optBoolean("timpdEnabled", true),
            (movie?.optJSONArray("workers") ?: JSONArray()).strings(),
            (worker?.optJSONArray("urls") ?: JSONArray()).strings(),
            subs?.optJSONObject("internal")?.optBoolean("enabled", true) ?: true,
            worker?.optBoolean("enabled", false) ?: false,
            languages, (subs?.optInt("maxPerLanguage", 20) ?: 20).coerceIn(1, 40)
        ).also { cachedConfig = it }
    }

    fun trending(kind: String): List<TvMediaItem> = metadata(
        if (kind == "movie") "/3/discover/movie?sort_by=popularity.desc&page=1"
        else "/3/discover/tv?sort_by=popularity.desc&page=1"
    ).optJSONArray("results").toMediaItems(kind)

    fun search(query: String, kind: String = "all"): List<TvMediaItem> {
        val term = java.net.URLEncoder.encode(query.trim(), Charsets.UTF_8.name())
        val rows = metadata("/3/search/multi?query=$term&page=1").optJSONArray("results").toMediaItems("all")
        return if (kind == "all") rows else rows.filter { it.kind == kind }
    }

    fun popularAnime(): List<TvMediaItem> {
        val query = """
            query {
              Page(page: 1, perPage: 24) {
                media(type: ANIME, format_in: [TV, TV_SHORT, ONA, OVA, MOVIE], sort: POPULARITY_DESC, isAdult: false) {
                  id format title { romaji english native } coverImage { extraLarge large } bannerImage
                  description(asHtml: false) averageScore startDate { year }
                }
              }
            }
        """.trimIndent()
        val request = Request.Builder().url("https://graphql.anilist.co")
            .post(JSONObject().put("query", query).toString().toRequestBody(jsonType))
            .header("Accept", "application/json").build()
        val text = http.newCall(request).execute().use { r ->
            if (!r.isSuccessful) throw java.io.IOException("AniList HTTP ${r.code}")
            r.body?.string().orEmpty()
        }
        val rows = JSONObject(text).optJSONObject("data")?.optJSONObject("Page")?.optJSONArray("media") ?: JSONArray()
        return (0 until rows.length()).mapNotNull { i ->
            val row = rows.optJSONObject(i) ?: return@mapNotNull null
            val titles = row.optJSONObject("title")
            val title = titles?.optString("english").orEmpty().ifBlank { titles?.optString("romaji").orEmpty() }
            val id = row.optInt("id")
            if (title.isBlank() || id <= 0) return@mapNotNull null
            val cover = row.optJSONObject("coverImage")
            TvMediaItem("anilist:$id", title, titles?.optString("native").orEmpty(),
                if (row.optString("format") == "MOVIE") "movie" else "anime", 0, "", id,
                cover?.optString("extraLarge").orEmpty().ifBlank { cover?.optString("large").orEmpty() },
                row.optString("bannerImage"), cleanHtml(row.optString("description")),
                row.optJSONObject("startDate")?.optInt("year", 0)?.takeIf { it > 0 }?.toString().orEmpty(),
                row.optInt("averageScore").takeIf { it > 0 }?.let { "%.1f".format(Locale.US, it / 10.0) }.orEmpty(), row)
        }
    }

    fun seasons(item: TvMediaItem): List<Pair<Int, String>> {
        if (item.tmdbId <= 0 || item.kind == "movie" || item.kind == "anime") return emptyList()
        val arr = metadata("/3/tv/${item.tmdbId}").optJSONArray("seasons") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val row = arr.optJSONObject(i) ?: return@mapNotNull null
            val no = row.optInt("season_number")
            if (no <= 0) null else no to row.optString("name").ifBlank { "الموسم $no" }
        }
    }

    fun resolveSources(item: TvMediaItem, season: Int? = null, episode: Int? = null): List<TvResolvedSource> {
        val content = resolveAnimeTmdb(item)
        val cfg = config()
        if (!cfg.enabled) return emptyList()
        val workers = cfg.movieWorkers.mapNotNull(::normalizeWorker).distinct().take(10)
        if (workers.isEmpty()) return emptyList()
        val kind = if (content.kind == "movie") "movie" else if (content.kind == "anime") "anime" else "series"
        val imdbId = resolveImdbId(content)
        val payload = JSONObject().apply {
            put("schemaVersion", 1); put("engine", "apix-movie-engine-3")
            put("type", kind); put("kind", kind)
            put("tmdbId", content.tmdbId.takeIf { it > 0 } ?: JSONObject.NULL)
            put("imdbId", imdbId.ifBlank { JSONObject.NULL })
            put("aniListId", content.aniListId.takeIf { it > 0 } ?: JSONObject.NULL)
            put("title", content.title); put("altTitles", JSONArray().put(content.originalTitle).put(content.title))
            put("year", content.year.toIntOrNull() ?: JSONObject.NULL)
            put("season", if (kind == "movie") JSONObject.NULL else season ?: 1)
            put("episode", if (kind == "movie") JSONObject.NULL else episode ?: 1)
        }
        val result = mutableListOf<TvResolvedSource>()
        val seen = mutableSetOf<String>()
        for (worker in workers) {
            var moveNext = false
            for (attempt in 1..2) {
                val request = Request.Builder().url(worker).post(payload.toString().toRequestBody(jsonType))
                    .header("Accept", "application/json")
                    .header("Content-Type", "application/json; charset=utf-8")
                    .header("X-APiX-Engine", "3").build()
                val response = try {
                    http.newCall(request).execute().use { r ->
                        val raw = r.body?.string().orEmpty()
                        val root = runCatching { JSONObject(PayloadCipher.decryptIfNeeded(raw)) }.getOrNull()
                        Triple(r.code, r.isSuccessful, root)
                    }
                } catch (_: Exception) {
                    if (attempt < 2) continue
                    moveNext = true
                    break
                }
                val root = response.third
                if (root != null) parseEngineResponse(root, result, seen)
                if (workerExhausted(root, response.first)) {
                    moveNext = true
                    break
                }
                val status = root?.optString("workerStatus", root.optString("status", "complete"))
                    ?.lowercase(Locale.ROOT).orEmpty()
                if (!response.second || root == null ||
                    status in setOf("error", "failed", "busy", "retry", "temporary_error", "temporarily_unavailable")) {
                    val retryable = root == null || response.first in setOf(408, 425, 429) ||
                        response.first >= 500 || root?.optBoolean("retryable", false) == true ||
                        status in setOf("busy", "retry", "temporary_error", "temporarily_unavailable")
                    if (retryable && attempt < 2) continue
                    moveNext = true
                    break
                }
                // Engine 3 treats a valid 2xx response as authoritative, even when no source was found.
                return result
            }
            if (!moveNext && result.isNotEmpty()) return result
        }
        return result
    }

    private fun workerExhausted(root: JSONObject?, httpCode: Int): Boolean {
        if (httpCode == 429) return true
        if (root == null) return false
        val worker = root.optJSONObject("worker")
        val status = root.optString("workerStatus", root.optString("status", "")).lowercase(Locale.ROOT)
        val workerStatus = worker?.optString("status").orEmpty().lowercase(Locale.ROOT)
        val remaining = when {
            root.has("remainingRequests") -> root.optInt("remainingRequests", -1)
            worker?.has("remainingRequests") == true -> worker.optInt("remainingRequests", -1)
            else -> -1
        }
        return root.optBoolean("exhausted", false) || worker?.optBoolean("exhausted", false) == true ||
            remaining == 0 || status in setOf("exhausted", "quota_exhausted", "rate_limited", "budget_exhausted") ||
            workerStatus in setOf("exhausted", "quota_exhausted", "rate_limited", "budget_exhausted") ||
            root.optString("error").lowercase(Locale.ROOT) in setOf("quota_exhausted", "worker_exhausted", "budget_exhausted")
    }

    fun subtitles(item: TvMediaItem, season: Int?, episode: Int?, absoluteEpisode: Int? = null,
                  aniListEpisode: Int? = null): List<TvSubtitleTrack> {
        val content = resolveAnimeTmdb(item)
        val cfg = config()
        // Paid subtitle fallback must remain available even when free Workers are disabled.
        val freeWorkers = if (cfg.subtitleWorkerEnabled) cfg.subtitleWorkers else emptyList()
        val anime = content.kind == "anime" && content.aniListId > 0
        val imdbId = resolveImdbId(content)
        val imdbNumber = if (anime && imdbId.startsWith("tt") && (absoluteEpisode ?: 0) > 0)
            mapImdbEpisode(imdbId, absoluteEpisode!!) else null
        val stages = mutableListOf<JSONObject>()
        if (content.tmdbId > 0) stages += JSONObject().put("id", content.tmdbId).put("season", season ?: 1).put("episode", episode ?: 1)
        if (imdbId.startsWith("tt")) stages += JSONObject().put("id", imdbId)
            .put("season", imdbNumber?.first ?: season ?: 1).put("episode", imdbNumber?.second ?: episode ?: 1)
        if (anime) stages += JSONObject().put("anilist", content.aniListId).put("aniListEpisode", aniListEpisode ?: episode ?: 1)
            .put("season", season ?: 1).put("episode", episode ?: 1)
        if (stages.isEmpty()) stages += JSONObject().put("title", content.title).put("season", season ?: 1).put("episode", episode ?: 1)
        val found = linkedMapOf<String, TvSubtitleTrack>()
        for (stage in stages) {
            var hasArabic = false
            for (rawWorker in freeWorkers) {
                val worker = normalizeSubtitleWorker(rawWorker) ?: continue
                val url = worker.toHttpUrlOrNull()?.newBuilder()
                    ?.addQueryParameter("type", if (content.kind == "movie") "movie" else "series")
                    ?.addQueryParameter("languages", cfg.subtitleLanguages.joinToString(","))
                    ?.addQueryParameter("maxPerLanguage", cfg.subtitleMaxPerLanguage.toString())
                    ?.apply {
                        if (stage.has("id")) {
                            val id = stage.optString("id")
                            addQueryParameter("imdbId", id).addQueryParameter("id", id)
                            if (id.startsWith("tt")) addQueryParameter("imdb", id) else addQueryParameter("tmdbId", id)
                        }
                        if (stage.has("anilist")) {
                            addQueryParameter("aniListId", stage.optString("anilist"))
                            addQueryParameter("aniListEpisode", stage.optString("aniListEpisode"))
                        }
                        if (content.kind != "movie") {
                            addQueryParameter("season", stage.optString("season", "1"))
                                .addQueryParameter("episode", stage.optString("episode", "1"))
                        }
                    }?.build() ?: continue
                val tracks = runCatching {
                    val req = Request.Builder().url(url).header("Accept", "application/json").get().build()
                    http.newCall(req).execute().use { r ->
                        if (!r.isSuccessful) return@use emptyList()
                        val root = JSONObject(PayloadCipher.decryptIfNeeded(r.body?.string().orEmpty()))
                        val rows = root.optJSONArray("subtitles") ?: JSONArray()
                        (0 until rows.length()).mapNotNull { i ->
                            val row = rows.optJSONObject(i) ?: return@mapNotNull null
                            val subUrl = row.optString("url").takeIf(String::isNotBlank) ?: return@mapNotNull null
                            val lang = normalizeLanguage(row.optString("language", row.optString("lang")))
                            TvSubtitleTrack(row.optString("name", row.optString("label")).ifBlank { lang.uppercase() },
                                lang, subUrl, row.optString("mimeType").ifBlank { mime(subUrl) }, headers(row.optJSONObject("headers")))
                        }
                    }
                }.getOrDefault(emptyList())
                tracks.forEach { found.putIfAbsent("${it.language}|${it.url}", it) }
                hasArabic = found.values.any { it.language == "ar" }
                if (hasArabic) break
            }
            if (hasArabic) break
        }
        if (found.values.none { it.language == "ar" } && (content.tmdbId > 0 || content.aniListId > 0)) {
            runCatching {
                val isMovie = content.kind == "movie"
                val body = JSONObject().put("action", "subtitle_fallback")
                    .put("type", if (isMovie) "movie" else "tv")
                    .put("tmdbId", content.tmdbId).put("imdbId", imdbId).put("title", content.title)
                    .put("year", content.year.take(4))
                    .put("isAnime", anime).put("animeSeriesPriority", anime).put("aniListId", content.aniListId)
                if (!isMovie) body.put("season", season ?: 1).put("episode", episode ?: 1)
                    .put("aniListEpisode", aniListEpisode ?: episode ?: 1).put("absoluteEpisode", absoluteEpisode ?: 0)
                if (anime && imdbNumber != null) {
                    body.put("imdbSeason", imdbNumber.first).put("imdbEpisode", imdbNumber.second)
                }
                val reply = postMovieGateway(body, false)
                val rows = reply.optJSONArray("subtitles") ?: JSONArray()
                for (i in 0 until rows.length()) {
                    val row = rows.optJSONObject(i) ?: continue
                    val subUrl = row.optString("url").takeIf(String::isNotBlank) ?: continue
                    val lang = normalizeLanguage(row.optString("language"))
                    found.putIfAbsent("${lang}|${subUrl}", TvSubtitleTrack(row.optString("release").ifBlank { lang.uppercase() },
                        lang, subUrl, mime(subUrl)))
                }
            }
        }
        return found.values.toList()
    }

    private fun parseEngineResponse(root: JSONObject, out: MutableList<TvResolvedSource>, seen: MutableSet<String>) {
        val rows = root.optJSONArray("results") ?: root.optJSONArray("sources") ?: root.optJSONArray("sourceResults") ?: JSONArray()
        for (i in 0 until rows.length()) {
            val source = rows.optJSONObject(i) ?: continue
            if (source.optString("status", "success").lowercase() !in setOf("success", "partial", "ok", "complete")) continue
            val cfg = source.optJSONObject("config") ?: source.optJSONObject("streamConfig") ?: source.optJSONObject("payload") ?: source
            val name = source.optString("sourceName").ifBlank { source.optString("name") }.ifBlank { "مصدر ${i + 1}" }
            val headers = headers(cfg.optJSONObject("headers")) + headers(cfg.optJSONObject("customHeaders"))
            val drm = cfg.optJSONObject("drm")
            val servers = cfg.optJSONArray("servers")
            if (servers != null && servers.length() > 0) {
                for (j in 0 until servers.length()) {
                    val server = servers.optJSONObject(j) ?: continue
                    addServer(server, cfg, "$name – ${server.optString("name").ifBlank { "سيرفر ${j + 1}" }}", headers, drm, out, seen)
                }
            } else {
                val variants = cfg.optJSONArray("variants")
                if (variants != null && variants.length() > 0) {
                    for (j in 0 until variants.length()) {
                        val v = variants.optJSONObject(j) ?: continue
                        addStream(v.optString("url"), v.optString("name").ifBlank { name }, v.optInt("quality"), cfg,
                            headers + headers(v.optJSONObject("headers")), drm ?: v.optJSONObject("drm"), out, seen)
                    }
                } else addStream(cfg.optString("url"), name, cfg.optInt("quality"), cfg, headers, drm, out, seen)
            }
        }
    }

    private fun addServer(server: JSONObject, root: JSONObject, label: String, baseHeaders: Map<String, String>,
                          rootDrm: JSONObject?, out: MutableList<TvResolvedSource>, seen: MutableSet<String>) {
        val h = baseHeaders + headers(server.optJSONObject("headers"))
        val drm = server.optJSONObject("drm") ?: rootDrm
        val variants = server.optJSONArray("variants")
        if (variants != null && variants.length() > 0) {
            for (i in 0 until variants.length()) {
                val v = variants.optJSONObject(i) ?: continue
                addStream(v.optString("url"), v.optString("name").ifBlank { label }, v.optInt("quality"), root,
                    h + headers(v.optJSONObject("headers")), drm ?: v.optJSONObject("drm"), out, seen)
            }
        } else addStream(server.optString("url"), label, server.optInt("quality"), root, h, drm, out, seen)
    }

    private fun addStream(raw: String, label: String, quality: Int, owner: JSONObject, headerMap: Map<String, String>,
                          drm: JSONObject?, out: MutableList<TvResolvedSource>, seen: MutableSet<String>) {
        if (!safeUrl(raw) || !seen.add("$raw|$headerMap")) return
        val rows = owner.optJSONArray("subtitleTracks") ?: JSONArray()
        val tracks = (0 until rows.length()).mapNotNull { i ->
            val row = rows.optJSONObject(i) ?: return@mapNotNull null
            val url = row.optString("url").takeIf(String::isNotBlank) ?: return@mapNotNull null
            TvSubtitleTrack(row.optString("name").ifBlank { "ترجمة" }, normalizeLanguage(row.optString("language")),
                url, row.optString("mimeType").ifBlank { mime(url) }, headerMap + headers(row.optJSONObject("headers")))
        }.toMutableList()
        owner.optString("subtitleUrl").takeIf(String::isNotBlank)?.let { tracks += TvSubtitleTrack("ترجمة", "ar", it, mime(it), headerMap) }
        val player = owner.optString("player").lowercase()
        val stream = StreamConfig(raw, label, if (player in setOf("shaka", "webview", "shaka_web", "hybrid", "jw")) "shaka_web" else "native",
            drm?.optString("scheme"), drm?.optString("keyId"), drm?.optString("key"), drm?.optString("licenseUrl"),
            headerMap.entries.firstOrNull { it.key.equals("User-Agent", true) }?.value,
            headerMap.entries.firstOrNull { it.key.equals("Referer", true) }?.value, headerMap,
            owner.optString("subtitleUrl").takeIf(String::isNotBlank))
        out += TvResolvedSource(label, stream, quality, tracks)
    }

    private fun resolveAnimeTmdb(item: TvMediaItem): TvMediaItem {
        if (item.kind != "anime" || item.tmdbId > 0) return item
        val query = java.net.URLEncoder.encode(item.title, Charsets.UTF_8.name())
        val results = runCatching { metadata("/3/search/multi?query=$query&page=1").optJSONArray("results") }
            .getOrNull() ?: return item
        val year = item.year.toIntOrNull()
        val match = (0 until results.length()).mapNotNull { results.optJSONObject(it) }
            .filter { row ->
                row.optString("media_type") == "tv" &&
                    (row.optJSONArray("genre_ids")?.let { genres ->
                        (0 until genres.length()).any { genres.optInt(it) == 16 }
                    } ?: true)
            }
            .sortedWith(compareByDescending<JSONObject> { row ->
                year != null && row.optString("first_air_date").take(4).toIntOrNull() == year
            }.thenByDescending { it.optDouble("popularity", 0.0) })
            .firstOrNull() ?: return item
        return item.copy(tmdbId = match.optInt("id"))
    }

    private fun resolveImdbId(item: TvMediaItem): String {
        if (item.imdbId.startsWith("tt")) return item.imdbId
        if (item.tmdbId <= 0 || item.kind == "anime") return ""
        val type = if (item.kind == "movie") "movie" else "tv"
        return runCatching { metadata("/3/$type/${item.tmdbId}/external_ids").optString("imdb_id") }
            .getOrNull()?.takeIf { it.startsWith("tt") }.orEmpty()
    }

    private fun metadata(path: String) =
        postMovieGateway(JSONObject().put("action", "metadata").put("path", path).put("language", "en-US"), false)
            .optJSONObject("metadata") ?: JSONObject()

    private fun postMovieGateway(body: JSONObject, requireVip: Boolean): JSONObject {
        val code = WindowsVault.get("vip_code").orEmpty()
        if (requireVip && code.isBlank()) error("سجّل دخول VIP أولاً")
        val payload = JSONObject(body.toString()).put("device_id", deviceId).put("code", code)
        val request = Request.Builder().url("$baseUrl/functions/v1/movie-gateway")
            .post(payload.toString().toRequestBody(jsonType)).header("apikey", anonKey)
            .header("Authorization", "Bearer $anonKey").header("x-device-id", deviceId)
            .header("Accept", "application/json").build()
        return http.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            val parsed = runCatching { JSONObject(PayloadCipher.decryptIfNeeded(raw)) }.getOrElse { JSONObject() }
            if (!response.isSuccessful) throw java.io.IOException(parsed.optString("message").ifBlank {
                parsed.optString("error").ifBlank { "Movie Gateway HTTP ${response.code}" }
            })
            parsed
        }
    }

    private fun postFunction(path: String, body: JSONObject): JSONObject {
        val request = Request.Builder().url("$baseUrl$path").post(body.toString().toRequestBody(jsonType))
            .header("apikey", anonKey).header("Authorization", "Bearer $anonKey")
            .header("Accept", "application/json").build()
        return http.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            val parsed = runCatching { JSONObject(PayloadCipher.decryptIfNeeded(raw)) }.getOrElse { JSONObject() }
            if (!response.isSuccessful) throw java.io.IOException(parsed.optString("message").ifBlank {
                parsed.optString("error").ifBlank { "VIP HTTP ${response.code}" }
            })
            parsed
        }
    }

    private fun mapImdbEpisode(imdbId: String, absolute: Int): Pair<Int, Int>? = runCatching {
        val req = Request.Builder().url("https://v3-cinemeta.strem.io/meta/series/$imdbId.json").get().build()
        val raw = http.newCall(req).execute().use { r -> if (!r.isSuccessful) return null else r.body?.string().orEmpty() }
        val videos = JSONObject(raw).optJSONObject("meta")?.optJSONArray("videos") ?: return null
        val pairs = sortedSetOf(compareBy<Pair<Int, Int>>({ it.first }, { it.second }))
        for (i in 0 until videos.length()) {
            val row = videos.optJSONObject(i) ?: continue
            val s = row.optInt("season", 0); val e = row.optInt("episode", 0)
            if (s > 0 && e > 0) pairs += s to e
        }
        pairs.toList().getOrNull(absolute - 1)
    }.getOrNull()

    private fun JSONArray.strings() = (0 until length()).mapNotNull { optString(it).takeIf(String::isNotBlank) }
    private fun JSONArray?.toMediaItems(kindFilter: String): List<TvMediaItem> {
        val rows = this ?: return emptyList()
        return (0 until rows.length()).mapNotNull { i ->
            val row = rows.optJSONObject(i) ?: return@mapNotNull null
            val kind = row.optString("media_type").ifBlank { kindFilter }
            if (kind !in setOf("movie", "tv")) return@mapNotNull null
            val id = row.optInt("id"); val name = row.optString("title").ifBlank { row.optString("name") }
            if (id <= 0 || name.isBlank()) return@mapNotNull null
            val date = row.optString("release_date").ifBlank { row.optString("first_air_date") }
            TvMediaItem("$kind:$id", name, row.optString("original_title").ifBlank { row.optString("original_name") },
                kind, id, row.optString("imdb_id"), 0, image(row.optString("poster_path"), "w500"),
                image(row.optString("backdrop_path"), "w1280"), row.optString("overview"), date.take(4),
                row.optDouble("vote_average").takeIf { it > 0 }?.let { "%.1f".format(Locale.US, it) }.orEmpty(), row)
        }.distinctBy { it.id }
    }
    private fun image(path: String, size: String) = if (path.startsWith("/")) "https://image.tmdb.org/t/p/$size$path" else path
    private fun cleanHtml(value: String) = value.replace(Regex("<[^>]+>"), " ").replace("&lt;", "<")
        .replace("&gt;", ">").replace("&amp;", "&").replace(Regex("\\s+"), " ").trim()
    private fun normalizeLanguage(raw: String): String = when (raw.lowercase(Locale.ROOT).substringBefore('-')) {
        "ar", "ara", "arabic" -> "ar"; "en", "eng", "english" -> "en"
        else -> raw.lowercase(Locale.ROOT).substringBefore('-').ifBlank { "und" }
    }
    private fun mime(url: String) = when {
        url.contains(".vtt", true) -> "text/vtt"
        url.contains(".ass", true) || url.contains(".ssa", true) -> "text/x-ssa"
        else -> "application/x-subrip"
    }
    private fun headers(obj: JSONObject?): Map<String, String> = buildMap {
        obj?.keys()?.forEach { k -> obj.optString(k).takeIf(String::isNotBlank)?.let { put(k, it) } }
    }
    private fun safeUrl(raw: String) = runCatching {
        val u = URI(raw); u.scheme?.lowercase() in setOf("http", "https") && !u.host.isNullOrBlank() && u.userInfo == null
    }.getOrDefault(false)
    private fun normalizeWorker(raw: String): String? = runCatching {
        val clean = raw.trim().trimEnd('/'); val uri = URI(clean)
        if (uri.scheme != "https" || uri.host.isNullOrBlank() || uri.userInfo != null) return null
        if (uri.path.orEmpty().trimEnd('/').endsWith("/v1/resolve")) clean else "$clean/v1/resolve"
    }.getOrNull()
    private fun normalizeSubtitleWorker(raw: String): String? = runCatching {
        val uri = URI(raw.trim().trimEnd('/'))
        if (uri.scheme != "https" || uri.host.isNullOrBlank() || uri.userInfo != null) return null
        val full = uri.toString().trimEnd('/')
        if (uri.path.orEmpty().trimEnd('/').endsWith("/v1/subtitles")) full else "$full/v1/subtitles"
    }.getOrNull()
}
