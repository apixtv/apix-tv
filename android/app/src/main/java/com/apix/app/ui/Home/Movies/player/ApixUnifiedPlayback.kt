package com.apix.app.ui.Home.Movies.player

import android.content.Context
import android.content.Intent
import com.apix.app.ui.Home.Movies.data.SubtitleData
import com.apix.app.ui.Home.Movies.data.SubtitleOrigin
import com.apix.app.ui.Home.Movies.data.DrmExtractorLink
import com.apix.app.ui.Home.Movies.data.ExtractorLink
import com.apix.app.ui.Home.Movies.data.ExtractorLinkType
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

    private const val PLAYER_CLASS = "com.apix.app.ComposeActivity"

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
        val name: String,
        val referer: String?,
        val userAgent: String?,
        val headers: Map<String, String>,
        val variants: MutableList<Variant>,
    )

    // --------------------------------------------------------------- grouping

    /** Stable identity of the real source behind a link (never the quality). */
    private fun serverKey(link: ExtractorLink): String {
        val source = link.source.trim()
        if (source.isNotEmpty()) return serverName(source).lowercase(Locale.ROOT)
        // fall back to the hostname, quality words stripped from the name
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
    fun group(links: List<ExtractorLink>): List<Server> {
        val servers = LinkedHashMap<String, Server>()
        val seenUrls = HashSet<String>()

        links.asSequence()
            .filterNot { ApixLinkPolicy.isDownloadOnly(it) }
            .filter { it.url.isNotBlank() }
            .sortedWith(compareBy<ExtractorLink> { when (it.source) { "سيرفر الرئيسي" -> 0; "سيرفر الأساسي" -> 0; "سيرفر الأساسي 2" -> 1; else -> 2 } }.thenByDescending { ApixLinkPolicy.score(it) })
            .forEach { link ->
                if (!seenUrls.add(link.url)) return@forEach
                val key = serverKey(link)
                val display = serverName(link.source.ifBlank { link.name }).ifBlank { link.name }
                val server = servers.getOrPut(key) {
                    Server(
                        name = display,
                        referer = link.referer.takeIf { it.isNotBlank() },
                        userAgent = link.headers["User-Agent"] ?: link.headers["user-agent"],
                        headers = link.headers,
                        variants = mutableListOf(),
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
            put("scheme", if (!license.isNullOrBlank() && kid.isNullOrBlank()) "widevine" else "clearkey")
            if (!license.isNullOrBlank()) put("licenseUrl", license)
            if (!kid.isNullOrBlank()) put("keyId", kid)
            if (!key.isNullOrBlank()) put("key", key)
        }
    }

    private fun subtitleLabel(sub: SubtitleData): String {
        val code = sub.languageCode.orEmpty().substringBefore('-').lowercase(Locale.ROOT)
        val raw = sub.originalName.lowercase(Locale.ROOT)
        val base = when {
            code == "ar" || code == "ara" || raw.contains("عرب") || raw.contains("arab") -> "عربي"
            code == "en" || code == "eng" || raw.contains("english") -> "انكليزي"
            else -> sub.originalName.takeIf { it.isNotBlank() } ?: "ترجمة إضافية"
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
    ): String? {
        if (servers.isEmpty()) return null
        val firstWithVariant = servers.firstOrNull { it.variants.isNotEmpty() } ?: servers.first()
        val firstVariant = firstWithVariant.variants.firstOrNull() ?: return null

        val root = JSONObject()
        root.put("title", title)
        val fallbackUrl = servers.firstOrNull { it.variants.isNotEmpty() }?.variants?.firstOrNull()?.url ?: firstVariant.url
        root.put("url", fallbackUrl)
        root.put("actionType", "native")
        root.put("isVod", true)
        if (!progressKey.isNullOrBlank()) root.put("progressKey", progressKey)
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

        // servers + variants
        val serversJson = JSONArray()
        servers.forEach { s ->
            val so = JSONObject()
            so.put("name", s.name)
            so.put("url", s.variants.first().url)
            s.referer?.let { so.put("referer", it) }
            s.userAgent?.let { so.put("userAgent", it) }
            if (s.headers.isNotEmpty()) so.put("headers", headersJson(s.headers))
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

        // subtitles — Arabic first so the player can auto-pick one
        val subs = subtitles
            .filter { it.url.isNotBlank() && it.origin != SubtitleOrigin.EMBEDDED_IN_VIDEO }
            .distinctBy { it.url }
            .sortedByDescending { if (ApixLinkPolicy.isArabic(it)) 1 else 0 }
        if (subs.isNotEmpty()) {
            val arr = JSONArray()
            subs.forEach { s ->
                val o = JSONObject()
                o.put("name", subtitleLabel(s))
                o.put("url", s.url)
                s.languageCode?.let { o.put("language", it) }
                o.put("mimeType", subtitleMime(s))
                if (s.headers.isNotEmpty()) o.put("headers", headersJson(s.headers))
                arr.put(o)
            }
            root.put("subtitleTracks", arr)
        }

        return root.toString()
    }

    private val updates = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    val streamUpdates: kotlinx.coroutines.flow.StateFlow<String?> = updates
    @Volatile var activeKey: String? = null
        private set
    @Volatile var onCancel: (() -> Unit)? = null
    fun cancel() { onCancel?.invoke(); onCancel = null; activeKey = null; updates.value = null }

    fun launchWaiting(context: Context, title: String, progressKey: String?): Boolean {
        activeKey = progressKey
        val json = JSONObject().put("title", title).put("actionType", "native")
            .put("isVod", true).put("waitingForSources", true).put("progressKey", progressKey).toString()
        updates.value = json
        return runCatching {
            context.startActivity(Intent(context, com.apix.app.ComposeActivity::class.java)
                .putExtra("streamConfig", json).putExtra("moviePlayback", true))
            true
        }.getOrDefault(false)
    }
    /** Switch to another episode inside the already-open player (no new screen). */
    fun switchWaiting(title: String, progressKey: String?) {
        activeKey = progressKey
        updates.value = JSONObject().put("title", title).put("actionType", "native")
            .put("isVod", true).put("waitingForSources", true).put("progressKey", progressKey).toString()
    }
    fun closeWaiting(context: Context): Boolean {
        updates.value = JSONObject().put("sourceError", "لم يتم العثور على مصدر مشاهدة متاح").toString()
        return true
    }
    fun launch(context: Context, title: String, links: List<ExtractorLink>, subtitles: List<SubtitleData>,
        progressKey: String? = null): Boolean {
        if (progressKey != activeKey) return false
        val json = buildConfigJson(title, group(links), subtitles, progressKey) ?: return false
        updates.value = json
        return true
    }
}
