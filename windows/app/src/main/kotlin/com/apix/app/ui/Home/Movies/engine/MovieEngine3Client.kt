package com.apix.app.ui.Home.Movies.engine

import android.util.Log
import com.apix.app.ui.Home.Movies.data.ApixItem
import com.apix.app.ui.Home.Movies.data.ApixKind
import com.apix.app.ui.Home.Movies.data.DrmExtractorLink
import com.apix.app.ui.Home.Movies.data.ExtractorAudioSource
import com.apix.app.ui.Home.Movies.data.ExtractorLink
import com.apix.app.ui.Home.Movies.data.ExtractorLinkType
import com.apix.app.ui.Home.Movies.data.SubtitleData
import com.apix.app.ui.Home.Movies.data.newExtractorLink
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URI
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Movie Engine 3 client.
 *
 * It contacts the configured Workers strictly in order (never in parallel). Each Worker owns
 * its own collection of source adapters and returns one JSON result per source. A Worker may
 * return partial source results and still be considered successful. Failover happens only when
 * that Worker explicitly reports exhaustion/quota exhaustion, or its request fails after the
 * configured retry (maximum two attempts total).
 */
class MovieEngine3Client(private val http: OkHttpClient = com.apix.app.security.SecureNetwork.builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(18, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .retryOnConnectionFailure(false) // retry policy is explicit below
        .build()) {

    data class ResolutionSummary(
        val attemptedWorkers: List<String>,
        val successfulSources: Int,
        val emittedLinks: Int,
        val stoppedBy: String,
    )

    private data class HttpResult(val code: Int, val body: String)


    suspend fun resolve(
        settings: MovieEngine3Config,
        item: ApixItem,
        season: Int?,
        episode: Int?,
        onLink: (ExtractorLink) -> Unit,
        onSub: (SubtitleData) -> Unit,
        onProgress: (String) -> Unit = {},
    ): ResolutionSummary {
        if (!settings.enabled) return ResolutionSummary(emptyList(), 0, 0, "disabled")
        val workers = settings.workers.mapNotNull(::normalizeWorkerUrl).distinct().take(MAX_WORKERS)
        if (workers.isEmpty()) {
            onProgress("محرك الأفلام 3: لا توجد روابط Worker مهيأة")
            return ResolutionSummary(emptyList(), 0, 0, "no_workers")
        }

        val startedAtNanos = System.nanoTime()
        val totalBudgetMs = settings.maxTotalMs.coerceIn(10_000L, 90_000L)
        val attempted = mutableListOf<String>()
        val seenUrls = HashSet<String>()
        val seenSubtitles = HashSet<String>()
        val successfulSourceIds = HashSet<String>()
        var emittedLinks = 0
        val attemptsPerWorker = settings.maxAttemptsPerWorker.coerceIn(1, 2)
        val timeoutMs = settings.timeoutMs.coerceIn(5_000L, 25_000L)
        val payload = buildRequest(item, season, episode)

        fun elapsedMs(): Long = (System.nanoTime() - startedAtNanos) / 1_000_000L
        fun summary(reason: String) = ResolutionSummary(
            attemptedWorkers = attempted.toList(),
            successfulSources = successfulSourceIds.size,
            emittedLinks = emittedLinks,
            stoppedBy = reason,
        )

        for ((workerIndex, workerUrl) in workers.withIndex()) {
            if (elapsedMs() >= totalBudgetMs) {
                onProgress("محرك الأفلام 3: انتهت المهلة الإجمالية، إيقاف البحث")
                return summary(if (emittedLinks > 0) "partial_timeout" else "total_timeout")
            }

            val display = "Worker ${workerIndex + 1}"
            attempted += workerUrl
            onProgress("محرك الأفلام 3: الاتصال بـ $display")
            var shouldMoveNext = false

            for (attempt in 1..attemptsPerWorker) {
                val remainingMs = (totalBudgetMs - elapsedMs()).coerceAtLeast(0L)
                if (remainingMs <= 0L) {
                    onProgress("محرك الأفلام 3: انتهت المهلة الإجمالية، إيقاف البحث")
                    return summary(if (emittedLinks > 0) "partial_timeout" else "total_timeout")
                }
                val callTimeoutMs = minOf(timeoutMs, remainingMs).coerceAtLeast(1_000L)
                onProgress(if (attempt == 1) "$display: إرسال طلب الاستخراج" else "$display: إعادة المحاولة الأخيرة")

                val response = try {
                    withTimeout(callTimeoutMs + 1_000L) { post(workerUrl, payload, callTimeoutMs) }
                } catch (timeout: TimeoutCancellationException) {
                    if (attempt < attemptsPerWorker && elapsedMs() < totalBudgetMs) continue
                    shouldMoveNext = true
                    break
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    Log.w(TAG, "$display request failed (${error.javaClass.simpleName})")
                    if (attempt < attemptsPerWorker && elapsedMs() < totalBudgetMs) continue
                    shouldMoveNext = true
                    break
                }

                val root = runCatching { JSONObject(response.body) }.getOrNull()
                val httpOk = response.code in 200..299

                // A Worker may have produced some source JSON before reaching its quota. Keep
                // those successful results, then move to the next Worker when exhaustion is explicit.
                if (root != null && (httpOk || sourceResults(root).isNotEmpty())) {
                    for (source in sourceResults(root)) {
                        val sourceStatus = source.optString("status", "success").lowercase(Locale.ROOT)
                        if (sourceStatus !in setOf("success", "partial", "ok", "complete")) continue
                        val before = emittedLinks
                        val parsed = parseSource(source, onSub) { subtitleUrl -> seenSubtitles.add(subtitleUrl) }
                        val sourceId = source.optString("sourceId")
                            .ifBlank { source.optString("id") }
                            .ifBlank { source.optString("sourceName", source.optString("name")) }
                        for (link in parsed.first) {
                            val identity = listOf(
                                link.sourceId.orEmpty(), link.source, link.url,
                                link.headers.toSortedMap().entries.joinToString("&") { "${it.key}=${it.value}" },
                                link.playerType,
                                link.name,
                                link.quality,
                                link.type.name,
                                (link as? DrmExtractorLink)?.let { drm ->
                                    listOf(drm.scheme, drm.kid, drm.key, drm.licenseUrl).joinToString(":")
                                }.orEmpty(),
                            ).joinToString("|")
                            if (seenUrls.add(identity)) {
                                emittedLinks++
                                onLink(link)
                            }
                        }
                        if (parsed.first.isNotEmpty()) successfulSourceIds.add(sourceId)
                        if (emittedLinks > before) {
                            onProgress("$display: ${sourceName(source)} – ${emittedLinks - before} رابط")
                        }
                    }
                }

                if (isWorkerExhausted(root, response.code)) {
                    onProgress("$display: انتهت حصة Worker أو ميزانيته، الانتقال إلى Worker التالي")
                    shouldMoveNext = true
                    break
                }

                if (!httpOk || root == null) {
                    val retryable = root == null || response.code in setOf(408, 425, 429) ||
                        response.code >= 500 || root?.optBoolean("retryable", false) == true
                    if (retryable && attempt < attemptsPerWorker && elapsedMs() < totalBudgetMs) continue
                    onProgress("$display: فشل الطلب${if (root == null) " أو استجابة JSON غير صالحة" else " (HTTP ${response.code})"}")
                    shouldMoveNext = true
                    break
                }

                if (!root.optBoolean("ok", false)) {
                    val state = root.optString("status").lowercase(Locale.ROOT)
                    val retryable = root.optBoolean("retryable", false) ||
                        state in setOf("busy", "retry", "temporary_error", "temporarily_unavailable")
                    if (retryable && attempt < attemptsPerWorker && elapsedMs() < totalBudgetMs) continue
                    onProgress("$display: أرجع Worker استجابة فشل")
                    shouldMoveNext = true
                    break
                }

                val state = root.optString("workerStatus", root.optString("status", "complete"))
                    .lowercase(Locale.ROOT)
                if (state in setOf("exhausted", "quota_exhausted", "rate_limited", "budget_exhausted")) {
                    shouldMoveNext = true
                    break
                }

                onProgress(if (emittedLinks > 0) "$display: اكتمل الاستخراج، $emittedLinks رابط" else "$display: اكتمل البحث دون روابط")
                // A valid completed response is authoritative. Failed internal adapters do not
                // trigger another Worker unless the Worker reports quota/execution exhaustion.
                return summary(if (emittedLinks > 0) "complete" else "empty")
            }

            if (!shouldMoveNext && elapsedMs() >= totalBudgetMs) {
                onProgress("محرك الأفلام 3: انتهت المهلة الإجمالية، إيقاف البحث")
                return summary(if (emittedLinks > 0) "partial_timeout" else "total_timeout")
            }
            if (workerIndex == workers.lastIndex) {
                onProgress("محرك الأفلام 3: انتهت جميع Workers المتاحة")
            }
        }

        return summary(if (emittedLinks > 0) "partial_after_failover" else "all_workers_failed")
    }

    private fun buildRequest(item: ApixItem, season: Int?, episode: Int?): JSONObject {
        val kind = when (item.kind) {
            ApixKind.MOVIE -> "movie"
            ApixKind.SERIES -> "series"
            ApixKind.ANIME -> "anime"
        }
        return JSONObject().apply {
            put("schemaVersion", 1)
            put("engine", "apix-movie-engine-3")
            put("type", kind)
            put("kind", kind)
            put("tmdbId", item.tmdbId.takeIf { it > 0 } ?: JSONObject.NULL)
            put("imdbId", item.imdbId.takeIf { it.isNotBlank() } ?: JSONObject.NULL)
            put("aniListId", item.aniListId.takeIf { it > 0 } ?: JSONObject.NULL)
            put("title", item.title)
            put("altTitles", JSONArray(item.altTitles.distinct()))
            put("year", item.year.take(4).toIntOrNull() ?: JSONObject.NULL)
            put("season", if (item.kind == ApixKind.MOVIE) JSONObject.NULL else (season ?: 1))
            put("episode", if (item.kind == ApixKind.MOVIE) JSONObject.NULL else (episode ?: 1))
        }
    }

    private fun sourceResults(root: JSONObject): List<JSONObject> {
        val array = root.optJSONArray("results") ?: root.optJSONArray("sources")
            ?: root.optJSONArray("sourceResults") ?: return emptyList()
        return (0 until array.length()).mapNotNull { array.optJSONObject(it) }
    }

    private fun parseSource(
        source: JSONObject,
        onSub: (SubtitleData) -> Unit,
        shouldEmitSubtitle: (String) -> Boolean,
    ): Pair<List<ExtractorLink>, Int> {
        val config = source.optJSONObject("config") ?: source.optJSONObject("streamConfig")
            ?: source.optJSONObject("payload") ?: source
        val providerName = sourceName(source).ifBlank { config.optString("sourceName") }
            .ifBlank { config.optString("name") }.ifBlank { "مصدر خارجي" }
        val providerId = source.optString("sourceId").ifBlank { source.optString("id") }
            .ifBlank { providerName.lowercase(Locale.ROOT).replace(Regex("[^\\p{L}\\p{N}]+"), "-").trim('-') }
        val rootHeaders = headers(config.optJSONObject("headers")) + headers(config.optJSONObject("customHeaders"))
        val rootDrm = config.optJSONObject("drm")
        val rootPlayerType = normalizePlayerType(config.optString("player", config.optString("playerType", config.optString("actionType", "native"))))
        val rootBackupUrl = config.optString("backupUrl").takeIf(String::isNotBlank)
        val rootSubtitleUrl = config.optString("subtitleUrl").takeIf(String::isNotBlank)
        val rootAudioSources = parseAudioSources(config.optJSONArray("audioSources"))
        val rootAspect = config.optString("forcedAspectRatio").takeIf(String::isNotBlank)
        val rootLockAspect = config.optBoolean("lockAspectRatio", false)
        val rootOrientation = config.optString("webViewOrientation").takeIf(String::isNotBlank)
        val rootDrmHeaders = headers(config.optJSONObject("drmLicenseHeaders"))
        val result = mutableListOf<ExtractorLink>()
        var subtitleCount = 0

        fun addCandidate(
            urlRaw: String,
            sourceLabel: String,
            candidateSourceId: String,
            nameRaw: String,
            qualityRaw: Int,
            typeRaw: String,
            mergedHeaders: Map<String, String>,
            drmObject: JSONObject?,
            metadata: JSONObject?,
        ) {
            val url = safeMediaUrl(urlRaw) ?: return
            val playerType = normalizePlayerType(
                metadata?.optString("player")?.takeIf(String::isNotBlank)
                    ?: metadata?.optString("playerType")?.takeIf(String::isNotBlank)
                    ?: rootPlayerType
            )
            val backupUrl = metadata?.optString("backupUrl")?.takeIf(String::isNotBlank) ?: rootBackupUrl
            val subtitleUrl = metadata?.optString("subtitleUrl")?.takeIf(String::isNotBlank) ?: rootSubtitleUrl
            val audioSources = parseAudioSources(metadata?.optJSONArray("audioSources"))
                .ifEmpty { rootAudioSources }
            val aspect = metadata?.optString("forcedAspectRatio")?.takeIf(String::isNotBlank) ?: rootAspect
            val lockAspect = if (metadata?.has("lockAspectRatio") == true) metadata.optBoolean("lockAspectRatio") else rootLockAspect
            val orientation = metadata?.optString("webViewOrientation")?.takeIf(String::isNotBlank) ?: rootOrientation
            val drmHeaders = rootDrmHeaders + headers(metadata?.optJSONObject("drmLicenseHeaders"))
            val label = nameRaw.ifBlank { qualityLabel(qualityRaw) }
            val type = mediaType(url, typeRaw)
            val drm = parseDrm(sourceLabel, label, url, drmObject, type)
            val link = if (drm != null) drm else newExtractorLink(sourceLabel, label, url, type)
            link.sourceId = candidateSourceId
            link.quality = qualityRaw.takeIf { it > 0 } ?: qualityFromText(label)
            link.headers = mergedHeaders
            link.referer = mergedHeaders.entries.firstOrNull { it.key.equals("Referer", true) }?.value.orEmpty()
            link.playerType = playerType
            link.backupUrl = backupUrl
            link.subtitleUrl = subtitleUrl
            link.audioSources = audioSources
            link.forcedAspectRatio = aspect
            link.lockAspectRatio = lockAspect
            link.webViewOrientation = orientation
            link.drmLicenseHeaders = drmHeaders
            result += link
        }

        fun addSubtitleTracks(owner: JSONObject, inheritedHeaders: Map<String, String>) {
            val ownerSubtitleUrl = owner.optString("subtitleUrl").takeIf(String::isNotBlank)
            if (ownerSubtitleUrl != null && shouldEmitSubtitle(ownerSubtitleUrl)) {
                onSub(SubtitleData("ترجمة", url = ownerSubtitleUrl, mimeType = mimeFromUrl(ownerSubtitleUrl), headers = inheritedHeaders))
                subtitleCount++
            }
            val tracks = owner.optJSONArray("subtitleTracks") ?: return
            for (i in 0 until tracks.length()) {
                val row = tracks.optJSONObject(i) ?: continue
                val url = row.optString("url").takeIf(String::isNotBlank) ?: continue
                if (shouldEmitSubtitle(url)) {
                    onSub(SubtitleData(
                        originalName = row.optString("name").ifBlank { "ترجمة" },
                        url = url,
                        mimeType = row.optString("mimeType").ifBlank { mimeFromUrl(url) },
                        headers = inheritedHeaders + headers(row.optJSONObject("headers")),
                        languageCode = row.optString("language").takeIf(String::isNotBlank),
                    ))
                    subtitleCount++
                }
            }
        }

        val servers = config.optJSONArray("servers")
        if (servers != null && servers.length() > 0) {
            // Each nested playback server becomes its own selectable APiX server. Quality
            // variants belonging to that nested server remain grouped inside that server.
            for (i in 0 until servers.length()) {
                val server = servers.optJSONObject(i) ?: continue
                val serverName = server.optString("name").ifBlank { "سيرفر ${i + 1}" }
                val serverId = server.optString("id").ifBlank { "server-${i + 1}" }
                val candidateId = "$providerId:$serverId"
                val displayName = if (servers.length() == 1) providerName else "$providerName – $serverName"
                val serverHeaders = rootHeaders + headers(server.optJSONObject("headers"))
                val serverDrm = server.optJSONObject("drm") ?: rootDrm
                val variants = server.optJSONArray("variants")
                if (variants != null && variants.length() > 0) {
                    for (j in 0 until variants.length()) {
                        val variant = variants.optJSONObject(j) ?: continue
                        addCandidate(
                            variant.optString("url"), displayName, candidateId,
                            variant.optString("name").ifBlank { serverName },
                            variant.optInt("quality", qualityFromText(serverName)),
                            variant.optString("type"),
                            serverHeaders + headers(variant.optJSONObject("headers")),
                            variant.optJSONObject("drm") ?: serverDrm,
                            server,
                        )
                    }
                } else {
                    addCandidate(
                        server.optString("url"), displayName, candidateId, serverName,
                        server.optInt("quality", qualityFromText(serverName)),
                        server.optString("type", server.optString("mimeType")),
                        serverHeaders, serverDrm, server,
                    )
                }
                addSubtitleTracks(server, serverHeaders)
            }
            // Some sites put a separate default stream beside their mirror list. Use it only
            // when no nested server yielded a playable URL, avoiding duplicate server entries.
            if (result.isEmpty()) {
                val rootUrl = config.optString("url")
                if (rootUrl.isNotBlank()) {
                    addCandidate(rootUrl, providerName, providerId, config.optString("name").ifBlank { "Auto" },
                        config.optInt("quality", 0), config.optString("type", config.optString("mimeType")),
                        rootHeaders, rootDrm, config)
                }
            }
        } else {
            // A root URL is the fallback/master only when there are no explicit variants.
            // If both are present, prefer the variants to avoid showing the same stream twice
            // (once as Auto and once under its actual quality label).
            val variants = config.optJSONArray("variants")
            var addedVariant = false
            for (i in 0 until (variants?.length() ?: 0)) {
                val variant = variants?.optJSONObject(i) ?: continue
                val before = result.size
                addCandidate(
                    variant.optString("url"), providerName, providerId,
                    variant.optString("name"), variant.optInt("quality"), variant.optString("type"),
                    rootHeaders + headers(variant.optJSONObject("headers")),
                    variant.optJSONObject("drm") ?: rootDrm, variant,
                )
                if (result.size > before) addedVariant = true
            }
            val rootUrl = config.optString("url")
            if (!addedVariant && rootUrl.isNotBlank()) {
                addCandidate(rootUrl, providerName, providerId,
                    config.optString("qualityLabel").ifBlank { config.optString("name") }.ifBlank { qualityLabel(config.optInt("quality", 0)) },
                    config.optInt("quality", 0), config.optString("type", config.optString("mimeType")),
                    rootHeaders, rootDrm, config)
            }
        }

        addSubtitleTracks(config, rootHeaders)
        if (result.isEmpty() && servers != null && servers.length() > 0) {
            Log.d(TAG, "source=$providerName returned server objects without a playable URL")
        }
        return result to subtitleCount
    }

    private fun parseDrm(source: String, name: String, url: String, drm: JSONObject?, type: ExtractorLinkType): DrmExtractorLink? {
        if (drm == null) return null
        val kid = drm.optString("keyId").takeIf(String::isNotBlank)
        val key = drm.optString("key").takeIf(String::isNotBlank)
        val license = drm.optString("licenseUrl").takeIf(String::isNotBlank)
        if (kid == null && key == null && license == null) return null
        return DrmExtractorLink(source, name, url, type).apply {
            this.kid = kid
            this.key = key
            this.licenseUrl = license
            this.scheme = drm.optString("scheme").ifBlank { if (license != null && kid == null) "widevine" else "clearkey" }
        }
    }

    private fun parseAudioSources(array: JSONArray?): List<ExtractorAudioSource> =
        (0 until (array?.length() ?: 0)).mapNotNull { i ->
            val row = array?.optJSONObject(i) ?: return@mapNotNull null
            val url = row.optString("url").takeIf(String::isNotBlank) ?: return@mapNotNull null
            ExtractorAudioSource(row.optString("name").ifBlank { "صوت ${i + 1}" }, url)
        }

    private fun headers(obj: JSONObject?): Map<String, String> = buildMap {
        if (obj == null) return@buildMap
        obj.keys().forEach { key ->
            val value = obj.optString(key)
            if (key.isNotBlank() && value.isNotBlank()) put(key, value)
        }
    }

    private fun sourceName(source: JSONObject): String = source.optString("sourceName")
        .ifBlank { source.optString("name") }
        .ifBlank { source.optString("providerName") }

    private fun normalizePlayerType(raw: String): String = when (raw.lowercase(Locale.ROOT).trim()) {
        "native", "exo", "exoplayer" -> "native"
        "jw", "jw_web" -> "jw"
        "hybrid", "shaka", "shaka_web", "webview" -> "shaka"
        else -> "native"
    }

    private fun mediaType(url: String, raw: String): ExtractorLinkType {
        val value = raw.lowercase(Locale.ROOT)
        return when {
            value.contains("dash") || value.contains("mpd") || url.substringBefore('?').endsWith(".mpd", true) -> ExtractorLinkType.DASH
            value.contains("hls") || value.contains("m3u8") || url.substringBefore('?').endsWith(".m3u8", true) -> ExtractorLinkType.M3U8
            else -> ExtractorLinkType.VIDEO
        }
    }

    private fun safeMediaUrl(raw: String): String? = runCatching {
        val value = raw.trim()
        val uri = URI(value)
        if (uri.scheme?.lowercase(Locale.ROOT) !in setOf("http", "https") || uri.host.isNullOrBlank() || uri.userInfo != null) null
        else value
    }.getOrNull()

    private fun qualityFromText(value: String): Int {
        val text = value.lowercase(Locale.ROOT)
        if (Regex("(?i)(?:\\b4k\\b|2160p?|uhd)").containsMatchIn(text)) return 2160
        if (text.contains("fhd") || text.contains("full hd")) return 1080
        val numeric = Regex("(?i)(4320|2160|1440|1080|720|576|540|480|360)\\s*p?")
            .find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()
        if (numeric != null) return numeric
        if (text.contains("hd")) return 720
        if (text.contains("sd")) return 480
        return 0
    }

    private fun qualityLabel(quality: Int): String = when {
        quality >= 2160 -> "4K"
        quality > 0 -> "${quality}p"
        else -> "Auto"
    }

    private fun mimeFromUrl(url: String): String = when {
        url.contains(".vtt", true) -> "text/vtt"
        url.contains(".ass", true) || url.contains(".ssa", true) -> "text/x-ssa"
        url.contains(".ttml", true) || url.contains(".dfxp", true) -> "application/ttml+xml"
        else -> "application/x-subrip"
    }

    private fun isWorkerExhausted(root: JSONObject?, httpCode: Int): Boolean {
        if (httpCode == 429) return true
        if (root == null) return false
        val worker = root.optJSONObject("worker")
        val status = root.optString("workerStatus", root.optString("status", ""))
            .lowercase(Locale.ROOT)
        val workerStatus = worker?.optString("status").orEmpty().lowercase(Locale.ROOT)
        val remaining = when {
            root.has("remainingRequests") -> root.optInt("remainingRequests", -1)
            worker?.has("remainingRequests") == true -> worker.optInt("remainingRequests", -1)
            else -> -1
        }
        return root.optBoolean("exhausted", false) || worker?.optBoolean("exhausted", false) == true ||
            remaining == 0 ||
            status in setOf("exhausted", "quota_exhausted", "rate_limited", "budget_exhausted") ||
            workerStatus in setOf("exhausted", "quota_exhausted", "rate_limited", "budget_exhausted") ||
            root.optString("error").lowercase(Locale.ROOT) in setOf("quota_exhausted", "worker_exhausted", "budget_exhausted")
    }

    private fun normalizeWorkerUrl(raw: String): String? = runCatching {
        val text = raw.trim().trimEnd('/')
        if (text.isBlank()) return null
        val uri = URI(text)
        if (uri.scheme?.lowercase(Locale.ROOT) != "https" || uri.host.isNullOrBlank() || uri.userInfo != null ||
            uri.query != null || uri.fragment != null) return null
        val path = uri.path.orEmpty().trimEnd('/')
        if (path.endsWith("/v1/resolve")) text else "$text/v1/resolve"
    }.getOrNull()

    private suspend fun post(url: String, payload: JSONObject, timeoutMs: Long): HttpResult {
        val body = payload.toString().toRequestBody(JSON_MEDIA_TYPE)
        val request = Request.Builder()
            .url(url)
            .post(body)
            .header("Accept", "application/json")
            .header("Content-Type", "application/json; charset=utf-8")
            .header("X-APiX-Engine", "3")
            .build()
        return suspendCancellableCoroutine { continuation ->
            val call = http.newCall(request)
            call.timeout().timeout(timeoutMs, TimeUnit.MILLISECONDS)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, error: IOException) {
                    if (continuation.isActive) continuation.resumeWithException(error)
                }

                override fun onResponse(call: Call, response: Response) {
                    try {
                        response.use {
                            val bytes = readBounded(response.body?.byteStream() ?: throw IOException("Empty Worker response"), MAX_RESPONSE_BYTES)
                            val text = String(bytes, Charsets.UTF_8)
                            if (continuation.isActive) continuation.resume(HttpResult(response.code, text))
                        }
                    } catch (error: Exception) {
                        if (continuation.isActive) continuation.resumeWithException(error)
                    }
                }
            })
        }
    }

    private fun readBounded(input: java.io.InputStream, limit: Int): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        input.use {
            while (true) {
                val count = it.read(buffer)
                if (count < 0) break
                if (output.size() + count > limit) throw IOException("Worker response too large")
                output.write(buffer, 0, count)
            }
        }
        return output.toByteArray()
    }

    private companion object {
        const val TAG = "APiXMovieEngine3"
        const val MAX_WORKERS = 10
        const val MAX_RESPONSE_BYTES = 4 * 1024 * 1024
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
