package com.apix.app.ui.Home.Movies.player

import android.content.Context
import android.content.Intent
import com.apix.app.ui.Home.Movies.data.SubtitleData
import com.apix.app.ui.Home.Movies.data.SubtitleOrigin
import com.apix.app.ui.Home.Movies.data.DrmExtractorLink
import com.apix.app.ui.Home.Movies.data.ExtractorLink
import com.apix.app.ui.Home.Movies.data.ExtractorLinkType
import com.apix.app.data.AudioSource
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.util.Locale

/**
 * Bridge between the extensions (CloudStream links/subtitles) and the ONE APiX
 * player (`com.apix.app.ComposeActivity` + `PlayerEngine`, Media3).
 *
 * Responsibilities:
 *  - reject download-only mirrors (torrent / magnet / file lockers)
 *  - group links into SERVERS (DM, StreamWish, VidHide ...) whose QUALITIES are
 *    variants inside the server — never one "server" per quality
 *  - carry every header (Referer / User-Agent / Cookie / Origin / custom), DRM
 *    keys, external audio tracks and subtitle tracks through to the player
 *  - hand everything over as the StreamConfig JSON the native player speaks
 */
object ApixUnifiedPlayback {

    private fun playerClass(context: Context): Class<*> =
        if (com.apix.app.player.PlayerSelection.useActivity(
                com.apix.app.ui.Home.Movies.engine.MovieGateway(context).config().playerType))
            com.apix.app.PlayerActivity::class.java else com.apix.app.ComposeActivity::class.java

    // ----------------------------------------------------------------- models

    data class Variant(
        val name: String,
        val url: String,
        val quality: Int,
        val type: String,
        val headers: Map<String, String>,
        val drm: DrmExtractorLink?,
    )

    data class Server(
        val id: String,
        val name: String,
        val referer: String?,
        val userAgent: String?,
        val headers: Map<String, String>,
        val variants: MutableList<Variant>,
        val playerType: String = "native",
        val backupUrl: String? = null,
        val subtitleUrl: String? = null,
        val audioSources: List<AudioSource> = emptyList(),
        val forcedAspectRatio: String? = null,
        val lockAspectRatio: Boolean = false,
        /** «مصدر رئيسي N» this server came from (display grouping only). */
        val mainSource: String? = null,
        val webViewOrientation: String? = null,
        val drmLicenseHeaders: Map<String, String> = emptyMap(),
    )

    // --------------------------------------------------------------- grouping

    /** Stable identity of the real source behind a link (never the quality). */
    private fun serverKey(link: ExtractorLink): String {
        val sId = link.sourceId?.trim().orEmpty().lowercase(Locale.ROOT)
        if (sId.startsWith("anime_")) {
            // Classified anime servers carry their own unique id (main / _multi_N / _qH_N).
            if (sId != "anime_aniembed" && sId != "anime_animeembed") return sId
            if (link.source.startsWith("مصدر رئيسي")) return sId
            val isMulti = link.quality == 0 || link.source.contains("متعدد الدقة") || link.name.contains("Auto", ignoreCase = true)
            if (!isMulti) {
                val qTag = if (link.quality > 0) "${link.quality}p" else link.name.trim()
                return "${sId}_secondary_${qTag}_${link.url.hashCode()}"
            }
            return sId
        }
        if (sId.isNotEmpty()) return sId
        val source = link.source.trim()
        if (source.isNotEmpty()) return serverName(source).lowercase(Locale.ROOT)
        val host = runCatching { URI(link.url).host ?: "" }.getOrDefault("")
        if (host.isNotEmpty()) return host.removePrefix("www.").lowercase(Locale.ROOT)
        return stripQuality(link.name).lowercase(Locale.ROOT)
    }

    private fun stripQuality(raw: String): String = raw
        .replace(Regex("""(?i)\b(\d{3,4}p|4k|2k|uhd|fhd|hd|sd|auto|hls|dash|mp4)\b"""), "")
        .replace(Regex("""[\-–—|•]+"""), " ")
        .replace(Regex("""\s{2,}"""), " ")
        .trim()

    private fun serverName(raw: String): String {
        val clean = stripQuality(raw).replace(Regex("""\b\d{3,4}\b"""), "").replace("·", "").trim()
        val lower = clean.lowercase(Locale.ROOT)
        if (lower.contains("aniembed") || clean.contains("سيرفر الأنمي 1") || lower.contains("anime_1") || lower.contains("anime1") || clean == "مصدر رئيسي 1") {
            return "مصدر رئيسي 1"
        }
        if (lower.contains("animeembed") || clean.contains("سيرفر الأنمي 2") || lower.contains("anime_2") || lower.contains("anime2") || clean == "مصدر رئيسي 2") {
            return "مصدر رئيسي 2"
        }
        return if (clean in listOf("سيرفر الرئيسي", "السيرفر الرئيسي", "سيرفر الأساسي", "السيرفر الأساسي")) "السيرفر الرئيسي" else clean
    }

    private fun qualityLabel(link: ExtractorLink): String = when {
        link.quality >= 2160 -> "4K"
        link.quality > 0 && link.quality != 400 -> "${link.quality}p"
        else -> stripQuality(link.name).ifBlank { "Auto" }
    }

    private fun typeOf(link: ExtractorLink): String = when (link.type) {
        ExtractorLinkType.M3U8 -> "hls"
        ExtractorLinkType.DASH -> "dash"
        else -> "video"
    }

    /** Groups raw extractor links into servers + quality variants. */
    private fun extractCinemaServerNumber(link: ExtractorLink): Int? {
        val id = link.sourceId.orEmpty()
        if (id.startsWith("cinemaos_server_")) {
            val num = id.removePrefix("cinemaos_server_").toIntOrNull()
            if (num != null) return num
        }
        val isCinema = id.contains("cinemaos", ignoreCase = true) ||
            link.source.contains("مصدر سيرفري") ||
            link.source.contains("CinemaOS", ignoreCase = true)
        if (!isCinema) return null
        val match = Regex("""(?:مصدر\s*سيرفري|سيرفر)\s*(\d+)""").find(link.source)
            ?: Regex("""(?:مصدر\s*سيرفري|سيرفر)\s*(\d+)""").find(link.name)
        return match?.groupValues?.getOrNull(1)?.toIntOrNull()
    }

    /**
     * Movie/series main sources by stable identity: 1 Vidy, 2 VixSrc, 3 VidQueen, 4 CinemaOS.
     * Legacy links without these ids are still recognised by their historical labels.
     */
    fun primarySlot(link: ExtractorLink): Int? {
        val sid = link.sourceId.orEmpty()
        val src = link.source.trim()
        return when {
            sid == "vidy_server1" -> 1
            sid == "vixsrc_server2" -> 2
            sid == "vidqueen_server3" -> 3
            sid.startsWith("cinemaos") || extractCinemaServerNumber(link) != null -> 4
            sid.startsWith("anime_") -> null
            src == "سيرفر الرئيسي" || src == "سيرفر الأساسي" -> 1
            src == "سيرفر الأساسي 2" -> 2
            else -> null
        }
    }

    /**
     * «مصدر رئيسي N» a link belongs to, for the player's two-level server menu. Only the
     * label is derived here; links, ids and names stay exactly as the sources produced them.
     */
    fun mainSourceOf(link: ExtractorLink, display: String = link.source): String? {
        val sid = link.sourceId.orEmpty().lowercase(Locale.ROOT)
        if (sid.startsWith("anime_")) {
            Regex("""مصدر\s*رئيسي\s*(\d+)""").find(display)?.groupValues?.get(1)?.let { return "مصدر رئيسي $it" }
            return when {
                sid.startsWith("anime_aniembed") -> "مصدر رئيسي 1"
                sid.startsWith("anime_animeembed") -> "مصدر رئيسي 2"
                else -> null
            }
        }
        return primarySlot(link)?.let { "مصدر رئيسي $it" }
    }

    fun group(links: List<ExtractorLink>): List<Server> {
        val servers = LinkedHashMap<String, Server>()
        val seenUrls = HashSet<String>()

        val linkComparator = compareBy<ExtractorLink> { link ->
            val src = link.source
            val sid = link.sourceId.orEmpty()
            val isS1Main = sid == "anime_aniembed"
            val isS2Main = sid == "anime_animeembed"
            when {
                isS1Main -> 0
                isS2Main -> 1
                sid.startsWith("anime_aniembed_multi") -> 2
                sid.startsWith("anime_animeembed_multi") -> 3
                sid.startsWith("anime_aniembed") -> 4
                sid.startsWith("anime_animeembed") -> 5
                sid.startsWith("anime_") -> 6
                else -> primarySlot(link)?.let { 6 + it } ?: 11
            }
        }.thenBy { link ->
            extractCinemaServerNumber(link) ?: Int.MAX_VALUE
        }.thenBy { link ->
            // Keep the classifier's own order: سيرفر متعدد 2 before 3, then the single-quality servers.
            val sid = link.sourceId.orEmpty()
            if (sid.startsWith("anime_")) sid.substringAfterLast('_').toIntOrNull() ?: 0 else 0
        }.thenByDescending { link ->
            ApixLinkPolicy.score(link)
        }

        links.asSequence()
            .filterNot { ApixLinkPolicy.isDownloadOnly(it) }
            .filter { it.url.isNotBlank() }
            .sortedWith(linkComparator)
            .forEach { link ->
                val key = serverKey(link)
                val dedupeKey = listOf(
                    key, link.url,
                    link.headers.toSortedMap().entries.joinToString("&") { "${it.key}=${it.value}" },
                    link.playerType,
                    (link as? DrmExtractorLink)?.let { drm -> listOf(drm.scheme, drm.kid, drm.key, drm.licenseUrl).joinToString(":") }.orEmpty(),
                ).joinToString("|")
                if (!seenUrls.add(dedupeKey)) return@forEach
                // Preserve names supplied by identified sources (CinemaOS / Movie Engine 3).
                // Anime resolvers already provide the required public labels for their stable source IDs.
                // Normalize only unidentified legacy links.
                val display = if (link.sourceId?.startsWith("anime_") == true && link.source.trim().startsWith("مصدر رئيسي")) {
                    // Classified by AnimeStreamClassifier: "مصدر رئيسي 1 (متعدد الدقة)", "... سيرفر متعدد 2", "... سيرفر دقة 1080".
                    link.source.trim()
                } else if (link.sourceId?.startsWith("anime_") == true) {
                    val sId = link.sourceId!!.lowercase(Locale.ROOT)
                    val baseName = if (sId.contains("aniembed")) "مصدر رئيسي 1" else "مصدر رئيسي 2"
                    val isMulti = link.quality == 0 || link.source.contains("متعدد الدقة") || link.name.contains("Auto", ignoreCase = true)
                    if (isMulti) {
                        "$baseName (متعدد الدقة)"
                    } else {
                        val qTag = if (link.quality > 0) "${link.quality}p" else link.name.trim()
                        "$baseName - سيرفر ثانوي $qTag"
                    }
                } else if (link.sourceId == "vidy_server1" || link.sourceId == "vixsrc_server2") {
                    // Keep the historical public names of servers 1 and 2.
                    serverName(link.source.ifBlank { link.name }).ifBlank { link.name }
                } else if (!link.sourceId.isNullOrBlank()) {
                    link.source.trim().ifBlank { link.name }
                } else {
                    serverName(link.source.ifBlank { link.name }).ifBlank { link.name }
                }
                val server = servers.getOrPut(key) {
                    Server(
                        id = link.sourceId?.takeIf { it.isNotBlank() } ?: key,
                        name = display,
                        mainSource = mainSourceOf(link, display),
                        referer = link.referer.takeIf { it.isNotBlank() },
                        userAgent = link.headers["User-Agent"] ?: link.headers["user-agent"],
                        headers = link.headers,
                        variants = mutableListOf(),
                        playerType = link.playerType,
                        backupUrl = link.backupUrl,
                        subtitleUrl = link.subtitleUrl,
                        audioSources = link.audioSources.map { AudioSource(name = it.name, url = it.url) },
                        forcedAspectRatio = link.forcedAspectRatio,
                        lockAspectRatio = link.lockAspectRatio,
                        webViewOrientation = link.webViewOrientation,
                        drmLicenseHeaders = link.drmLicenseHeaders,
                    )
                }
                // never let the same quality show twice inside one server
                val label = qualityLabel(link)
                if (server.variants.none { it.name == label && it.url == link.url }) {
                    server.variants.add(
                        Variant(
                            name = label,
                            url = link.url,
                            quality = link.quality,
                            type = typeOf(link),
                            headers = link.headers,
                            drm = link as? DrmExtractorLink,
                        )
                    )
                }
            }

        servers.values.forEach { s -> s.variants.sortByDescending { it.quality } }
        return servers.values.filter { it.variants.isNotEmpty() }
    }

    // ------------------------------------------------------------------- json

    private fun headersJson(headers: Map<String, String>): JSONObject {
        val o = JSONObject()
        headers.forEach { (k, v) -> if (k.isNotBlank()) o.put(k, v) }
        return o
    }

    private fun drmJson(drm: DrmExtractorLink): JSONObject? {
        val kid = drm.kid
        val key = drm.key
        val license = drm.licenseUrl
        if (kid.isNullOrBlank() && key.isNullOrBlank() && license.isNullOrBlank()) return null
        return JSONObject().apply {
            put("scheme", drm.scheme?.takeIf { it.isNotBlank() }
                ?: if (!license.isNullOrBlank() && kid.isNullOrBlank()) "widevine" else "clearkey")
            if (!license.isNullOrBlank()) put("licenseUrl", license)
            if (!kid.isNullOrBlank()) put("keyId", kid)
            if (!key.isNullOrBlank()) put("key", key)
        }
    }

    private fun actionTypeFor(playerType: String): String = when (playerType.lowercase(Locale.ROOT)) {
        "jw", "jw_web" -> "jw_web"
        "shaka", "shaka_web", "hybrid", "webview" -> "shaka_web"
        else -> "native"
    }

    private fun audioJson(sources: List<AudioSource>): JSONArray = JSONArray().apply {
        sources.forEach { source ->
            val url = source.url.orEmpty()
            if (url.isNotBlank()) put(JSONObject().put("name", source.name.orEmpty()).put("url", url))
        }
    }

    private fun subtitleLabel(sub: SubtitleData): String {
        val code = sub.languageCode.orEmpty().substringBefore('-').lowercase(Locale.ROOT)
        val raw = sub.originalName.lowercase(Locale.ROOT)
        val base = when {
            code == "ar" || code == "ara" || raw.contains("عرب") || raw.contains("arab") -> "عربي"
            code == "en" || code == "eng" || raw.contains("english") -> "انكليزي"
            // Every other language keeps its real name («الفرنسية»، «السويدية»…).
            else -> com.apix.app.player.subtitles.SubtitleLanguages.displayName(sub.languageCode, sub.originalName)
        }
        val suffix = sub.nameSuffix.trim()
        return if (suffix.isBlank()) base else "$base $suffix"
    }

    private fun subtitleMime(sub: SubtitleData): String {
        val u = sub.url.lowercase(Locale.ROOT)
        return when {
            sub.mimeType.isNotBlank() -> sub.mimeType
            u.contains(".vtt") -> "text/vtt"
            u.contains(".ttml") || u.contains(".dfxp") -> "application/ttml+xml"
            u.contains(".ass") || u.contains(".ssa") -> "text/x-ssa"
            else -> "application/x-subrip"
        }
    }

    /** Builds the StreamConfig JSON understood by the native APiX player. */
    fun buildConfigJson(
        title: String,
        servers: List<Server>,
        subtitles: List<SubtitleData>,
        progressKey: String?,
        startPositionMs: Long = 0L,
        isMovie: Boolean = false,
    ): String? {
        if (servers.isEmpty()) return null
        val firstWithVariant = servers.firstOrNull { it.variants.isNotEmpty() } ?: servers.first()
        val firstVariant = firstWithVariant.variants.firstOrNull() ?: return null

        val root = JSONObject()
        root.put("title", title)
        val fallbackUrl = servers.firstOrNull { it.variants.isNotEmpty() }?.variants?.firstOrNull()?.url ?: firstVariant.url
        root.put("url", fallbackUrl)
        root.put("actionType", actionTypeFor(firstWithVariant.playerType))
        root.put("isVod", true)
        firstWithVariant.webViewOrientation?.let { root.put("webViewOrientation", it) }
        firstWithVariant.backupUrl?.let { root.put("backupUrl", it) }
        firstWithVariant.subtitleUrl?.let { root.put("subtitleUrl", it) }
        firstWithVariant.forcedAspectRatio?.let { root.put("forcedAspectRatio", it) }
        if (firstWithVariant.lockAspectRatio) root.put("lockAspectRatio", true)
        if (firstWithVariant.audioSources.isNotEmpty()) root.put("audioSources", audioJson(firstWithVariant.audioSources))
        if (firstWithVariant.drmLicenseHeaders.isNotEmpty()) root.put("drmLicenseHeaders", headersJson(firstWithVariant.drmLicenseHeaders))
        if (!progressKey.isNullOrBlank()) root.put("progressKey", progressKey)
        root.put("isMovie", isMovie)
        if (startPositionMs > 0) root.put("startPositionMs", startPositionMs)

        // top level headers = the ones of the initially selected source
        JSONObject().apply {
            firstWithVariant.userAgent?.let { put("User-Agent", it) }
            firstWithVariant.referer?.let { put("Referer", it) }
            firstWithVariant.headers["Cookie"]?.let { put("Cookie", it) }
            firstWithVariant.headers["Origin"]?.let { put("Origin", it) }
            if (length() > 0) root.put("headers", this)
        }
        if (firstVariant.headers.isNotEmpty()) {
            root.put("customHeaders", headersJson(firstVariant.headers))
        }
        firstVariant.drm?.let { drmJson(it)?.let { j -> root.put("drm", j) } }

        // subtitles — Arabic first so the player can auto-pick one
        val subs = subtitles
            .filter { it.url.isNotBlank() && it.origin != SubtitleOrigin.EMBEDDED_IN_VIDEO }
            .distinctBy { it.url }
            .sortedByDescending { if (ApixLinkPolicy.isArabic(it)) 1 else 0 }
        val subsArray = if (subs.isNotEmpty()) {
            val arr = JSONArray()
            subs.forEach { s ->
                val o = JSONObject()
                o.put("name", subtitleLabel(s))
                o.put("url", s.url)
                s.languageCode?.let { o.put("language", it) }
                o.put("mimeType", subtitleMime(s))
                o.put("source", s.source)
                if (s.headers.isNotEmpty()) o.put("headers", headersJson(s.headers))
                arr.put(o)
            }
            arr
        } else null

        // servers + variants
        val serversJson = JSONArray()
        servers.forEach { s ->
            val so = JSONObject()
            so.put("id", s.id)
            so.put("name", s.name)
            s.mainSource?.let { so.put("group", it) }
            so.put("url", s.variants.first().url)
            so.put("playerType", s.playerType)
            s.referer?.let { so.put("referer", it) }
            s.userAgent?.let { so.put("userAgent", it) }
            s.backupUrl?.let { so.put("backupUrl", it) }
            s.subtitleUrl?.let { so.put("subtitleUrl", it) }
            s.forcedAspectRatio?.let { so.put("forcedAspectRatio", it) }
            so.put("lockAspectRatio", s.lockAspectRatio)
            s.webViewOrientation?.let { so.put("webViewOrientation", it) }
            if (s.headers.isNotEmpty()) so.put("headers", headersJson(s.headers))
            if (s.audioSources.isNotEmpty()) so.put("audioSources", audioJson(s.audioSources))
            if (s.drmLicenseHeaders.isNotEmpty()) so.put("drmLicenseHeaders", headersJson(s.drmLicenseHeaders))
            if (subsArray != null) so.put("subtitleTracks", subsArray)
            val vs = JSONArray()
            s.variants.forEach { v ->
                val vo = JSONObject()
                vo.put("name", v.name)
                vo.put("url", v.url)
                vo.put("quality", v.quality)
                vo.put("type", v.type)
                if (v.headers.isNotEmpty()) vo.put("headers", headersJson(v.headers))
                v.drm?.let { drmJson(it)?.let { j -> vo.put("drm", j) } }
                vs.put(vo)
            }
            so.put("variants", vs)
            serversJson.put(so)
        }
        root.put("servers", serversJson)

        if (subsArray != null) {
            root.put("subtitleTracks", subsArray)
        }

        return root.toString()
    }

    private val updates = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    val streamUpdates: kotlinx.coroutines.flow.StateFlow<String?> = updates
    @Volatile var activeKey: String? = null
        private set
    @Volatile var onCancel: (() -> Unit)? = null
    fun cancel() { onCancel?.invoke(); onCancel = null; activeKey = null; updates.value = null }

    /**
     * «تفاصيل العمل» from the player's resume prompt: the movies screen behind the player opens
     * this work's details page when it comes back to the front.
     */
    val detailsRequest = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    fun launchWaiting(context: Context, title: String, progressKey: String?, isMovie: Boolean = false, workId: String? = null, workTitle: String? = null): Boolean {
        activeKey = progressKey
        val json = JSONObject().put("title", title).put("actionType", "native")
            .put("isVod", true).put("waitingForSources", true).put("progressKey", progressKey)
            .put("isMovie", isMovie).put("workId", workId).put("workTitle", workTitle).toString()
        updates.value = json
        return runCatching {
            context.startActivity(Intent(context, playerClass(context))
                .putExtra("streamConfig", json).putExtra("moviePlayback", true))
            true
        }.getOrDefault(false)
    }
    /** Switch to another episode inside the already-open player (no new screen). */
    fun switchWaiting(title: String, progressKey: String?, isMovie: Boolean = false, workId: String? = null, workTitle: String? = null) {
        activeKey = progressKey
        updates.value = JSONObject().put("title", title).put("actionType", "native")
            .put("isVod", true).put("waitingForSources", true).put("progressKey", progressKey)
            .put("isMovie", isMovie).put("workId", workId).put("workTitle", workTitle).toString()
    }
    fun closeWaiting(context: Context): Boolean {
        updates.value = JSONObject().put("sourceError", "لم يتم العثور على مصدر مشاهدة متاح").toString()
        return true
    }
    fun launch(context: Context, title: String, links: List<ExtractorLink>, subtitles: List<SubtitleData>,
        progressKey: String? = null, isMovie: Boolean = false): Boolean {
        if (progressKey != activeKey) return false
        // Keep the destination selected at launchWaiting; later discoveries only publish metadata.
        val json = buildConfigJson(title, group(links), subtitles, progressKey, isMovie = isMovie) ?: return false
        updates.value = json
        return true
    }
}
