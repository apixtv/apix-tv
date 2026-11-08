package com.apix.app.ui.Home.Movies.engine

import com.apix.app.ui.Home.Movies.data.ExtractorLink
import com.apix.app.ui.Home.Movies.data.ExtractorLinkType
import com.apix.app.ui.Home.Movies.data.newExtractorLink
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import kotlinx.coroutines.CancellationException
import java.util.concurrent.ConcurrentHashMap

/**
 * Compact built-in host resolver. It handles direct media, common HTML/iframe/JSON patterns,
 * packed pages and the Dood pass_md5 handshake. Host-specific handlers are intentionally
 * isolated here so they can be added without changing the JSON workflow engine.
 *
 * DRM keys are not extracted. Protected streams are returned as protected manifests only when
 * the website exposes a normal authorized playback URL; license/key handling stays with Media3.
 */
internal class HostExtractorRegistry(private val http: ProviderHttpSession) {
    private val visited = ConcurrentHashMap.newKeySet<String>()

    suspend fun resolve(
        value: ExtractorValue,
        provider: ProviderRule,
        quality: Int,
        emit: (ExtractorLink) -> Unit,
        depth: Int = 0,
        seen: MutableSet<String> = mutableSetOf(),
    ): Int {
        if (depth > MAX_DEPTH) return 0
        val before = seen.size
        val candidate = value.candidateUrl
            ?: RuleTransforms.httpUrl(value.pageUrl, value.text)?.takeIf { looksLikeUrl(value.text) }
        val candidateOrPage = (candidate ?: value.pageUrl).let(::normalizeKnownEmbedUrl)
        val pageHeaders = value.headers + refererIfMissing(value.headers, value.pageUrl)
        if (isMediaUrl(candidateOrPage)) {
            emitLink(provider, candidateOrPage, pageHeaders, quality, emit, seen)
            return seen.size - before
        }

        var pageUrl = candidateOrPage
        // If a selector returned an iframe/page URL, fetch that URL instead of parsing the URL
        // string itself as HTML. This was a common reason V1 host extraction returned no links.
        var body = if (candidate != null && candidate != value.pageUrl) "" else value.text
        var responseContentType = value.contentType
        if (body.isBlank() && pageUrl.startsWith("http")) {
            val response = try {
                http.request(pageUrl, "GET", pageHeaders)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            if (response != null) {
                pageUrl = response.finalUrl
                responseContentType = response.contentType
                body = response.body
                if (isPlayableContentType(responseContentType)) {
                    emitLink(provider, response.finalUrl, pageHeaders, quality, emit, seen, responseContentType)
                    return seen.size - before
                }
            }
        }
        if (body.isBlank()) return 0
        if (body.length > MAX_PAGE_CHARS) body = body.take(MAX_PAGE_CHARS)
        body = RuleTransforms.unpack(body)

        // Parse JSON source maps before HTML to avoid interpreting JSON strings as markup.
        extractJsonMedia(body, pageUrl).forEach { url ->
            emitLink(provider, url, pageHeaders, quality, emit, seen)
        }

        val document = runCatching { Jsoup.parse(body, pageUrl) }.getOrNull()
        if (document != null) {
            document.select("video[src], video source[src], source[src]")
                .take(MAX_CANDIDATES).forEach { element ->
                    resolveUrl(pageUrl, element.attr("src"))?.takeIf(::isMediaUrl)?.let { url ->
                        emitLink(provider, url, pageHeaders, quality, emit, seen)
                    }
                }
        }

        extractMediaStrings(body, pageUrl).forEach { url ->
            emitLink(provider, url, pageHeaders, quality, emit, seen)
        }

        // Voe-like obfuscated JSON payload. This only decodes public player metadata; it does not
        // derive or extract DRM content keys.
        val voePayload = Regex("""(?s)<script[^>]*type=["']application/json["'][^>]*>\s*\[\s*["']([^"']{40,})["']\s*\]\s*</script>""")
            .find(body)?.groupValues?.getOrNull(1)
        if (!voePayload.isNullOrBlank()) {
            runCatching { RuleTransforms.decode(voePayload, "voe_f7") }.getOrNull()?.let { decoded ->
                extractJsonMedia(decoded, pageUrl).forEach { url ->
                    emitLink(provider, url, pageHeaders, quality, emit, seen)
                }
            }
        }

        // Common base64 payloads in players. Decode only bounded string literals; never evaluate JS.
        BASE64_LITERAL.findAll(body).take(12).forEach { match ->
            val decoded = runCatching { RuleTransforms.decode(match.groupValues[1], "base64url") }.getOrNull()
                ?: return@forEach
            if (decoded.contains("http", true) || decoded.contains("m3u8", true) || decoded.contains("sources", true)) {
                extractJsonMedia(decoded, pageUrl).forEach { url ->
                    emitLink(provider, url, pageHeaders, quality, emit, seen)
                }
                extractMediaStrings(decoded, pageUrl).forEach { url ->
                    emitLink(provider, url, pageHeaders, quality, emit, seen)
                }
            }
        }

        // Host-specific, bounded adapters for common embed URL conventions.
        resolveDoodSuspend(body, pageUrl, pageHeaders, provider,
            quality.takeIf { it > 0 } ?: inferQualityFromText(body), emit, seen)
        extractMixDropUrl(body, pageUrl)?.let { url ->
            emitLink(provider, url, pageHeaders, quality, emit, seen)
        }
        extractUqloadUrl(body, pageUrl)?.let { url ->
            emitLink(provider, url, pageHeaders, quality, emit, seen)
        }

        // Follow embedded players only. Never follow arbitrary links from the page.
        if (depth < MAX_DEPTH && document != null) {
            document.select("iframe[src]").take(MAX_IFRAMES).forEach { frame ->
                val frameUrl = resolveUrl(pageUrl, frame.attr("src")) ?: return@forEach
                if (!frameUrl.startsWith("http")) return@forEach
                val key = normalizeForLoopDetection(frameUrl)
                if (!visited.add(key) || !seen.add("page:$key")) return@forEach
                try {
                    val response = http.request(
                        frameUrl,
                        "GET",
                        pageHeaders,
                        timeoutMs = 18_000,
                    )
                    val innerSeen = mutableSetOf<String>()
                    resolve(
                        ExtractorValue(response.body, response.finalUrl, pageHeaders, response.contentType),
                        provider, quality, emit, depth + 1, innerSeen,
                    )
                    innerSeen.filterNot { it.startsWith("page:") }.forEach(seen::add)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    ProviderDiagnostics.event(provider, "host_iframe", "failed", error.javaClass.simpleName)
                }
            }
        }
        return seen.size - before
    }

    suspend fun resolveDoodSuspend(
        html: String,
        pageUrl: String,
        headers: Map<String, String>,
        provider: ProviderRule,
        quality: Int,
        emit: (ExtractorLink) -> Unit,
        seen: MutableSet<String>,
    ): Int {
        val pass = PASS_MD5.find(html)?.groupValues?.getOrNull(1) ?: return 0
        val endpoint = resolveUrl(pageUrl, pass) ?: return 0
        val token = pass.substringAfterLast('/').takeIf { it.isNotBlank() } ?: return 0
        return try {
            val response = http.request(endpoint, "GET", headers + refererIfMissing(headers, pageUrl), timeoutMs = 15_000)
            val prefix = response.body.trim()
            val randomSuffix = buildString(10) {
                repeat(10) { append(DOOD_ALPHABET.random()) }
            }
            val url = RuleTransforms.httpUrl(pageUrl, prefix + randomSuffix + "?token=" + token) ?: return 0
            emitLink(provider, url, headers + refererIfMissing(headers, pageUrl), quality, emit, seen)
            1
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            0
        }
    }

    /** Normalize common share/embed paths without changing the hosting domain or query token. */
    private fun normalizeKnownEmbedUrl(raw: String): String {
        val uri = runCatching { java.net.URI(raw) }.getOrNull() ?: return raw
        val host = uri.host?.lowercase().orEmpty()
        val path = uri.rawPath.orEmpty()
        val normalizedPath = when {
            host.contains("dood") && Regex("/d/[^/]+", RegexOption.IGNORE_CASE).containsMatchIn(path) ->
                path.replaceFirst(Regex("/d/", RegexOption.IGNORE_CASE), "/e/")
            host.contains("mixdrop") && Regex("/f/[^/]+", RegexOption.IGNORE_CASE).containsMatchIn(path) ->
                path.replaceFirst(Regex("/f/", RegexOption.IGNORE_CASE), "/e/")
            (host.contains("wish") || host.contains("streamwish")) ->
                Regex("^/(?:f|e)/([^/]+)(?:/.*)?$", RegexOption.IGNORE_CASE)
                    .matchEntire(path)?.groupValues?.getOrNull(1)?.let { "/$it" } ?: path
            else -> path
        }
        if (normalizedPath == path || path.isBlank()) return raw
        // Preserve the raw query/fragment byte-for-byte. Rebuilding a multi-argument URI
        // would escape existing percent-encoded path segments a second time (%2F -> %252F).
        val pathStart = raw.indexOf(path)
        if (pathStart < 0) return raw
        return raw.substring(0, pathStart) + normalizedPath + raw.substring(pathStart + path.length)
    }

    /** MixDrop publishes its final media address through the packed `wurl` assignment. */
    private fun extractMixDropUrl(body: String, pageUrl: String): String? {
        val host = runCatching { java.net.URI(pageUrl).host.orEmpty() }.getOrDefault("")
        if (!host.contains("mixdrop", true)) return null
        val unpacked = RuleTransforms.unpack(body)
        val raw = Regex("""(?is)\bwurl\s*=\s*[\"']([^\"']+)[\"']""")
            .find(unpacked)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        if (raw.isBlank()) return null
        val https = when {
            raw.startsWith("//") -> "https:$raw"
            raw.startsWith("http://", true) -> "https:" + raw.removePrefix("http:")
            raw.startsWith("https://", true) -> raw
            else -> "https://$raw"
        }
        return resolveUrl(pageUrl, https)?.takeIf(::isMediaUrl)
    }

    /** Uqload stores its selected source in a small `sources:` player assignment. */
    private fun extractUqloadUrl(body: String, pageUrl: String): String? {
        val host = runCatching { java.net.URI(pageUrl).host.orEmpty() }.getOrDefault("")
        if (!host.contains("uqload", true)) return null
        val raw = Regex("""(?is)\bsources\s*:\s*\[?\s*[\"']([^\"']+)[\"']""")
            .find(body)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        return resolveUrl(pageUrl, raw)?.takeIf(::isMediaUrl)
    }

    private fun extractMediaStrings(body: String, baseUrl: String): List<String> {
        val candidates = linkedSetOf<String>()
        MEDIA_URL.findAll(body).take(MAX_CANDIDATES * 2).forEach { match ->
            val raw = RuleTransforms.unescape(match.groupValues[1]).trim().trimEnd(')', ']', '}', ',', ';')
            resolveUrl(baseUrl, raw)?.takeIf(::isMediaUrl)?.let(candidates::add)
        }
        return candidates.take(MAX_CANDIDATES)
    }

    private fun extractJsonMedia(body: String, baseUrl: String): List<String> {
        val candidates = linkedSetOf<String>()
        val root = runCatching { org.json.JSONTokener(body).nextValue() }.getOrNull() ?: return emptyList()
        fun walk(value: Any?, depth: Int) {
            if (depth > 8 || candidates.size >= MAX_CANDIDATES) return
            when (value) {
                is JSONObject -> {
                    val keys = value.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        val child = value.opt(key)
                        if (key.lowercase() in MEDIA_KEYS && child is String) {
                            resolveUrl(baseUrl, child)?.takeIf(::isMediaUrl)?.let(candidates::add)
                        } else walk(child, depth + 1)
                    }
                }
                is JSONArray -> for (index in 0 until value.length()) walk(value.opt(index), depth + 1)
            }
        }
        walk(root, 0)
        return candidates.toList()
    }

    private fun emitLink(
        provider: ProviderRule,
        url: String,
        headers: Map<String, String>,
        forcedQuality: Int,
        emit: (ExtractorLink) -> Unit,
        seen: MutableSet<String>,
        contentType: String = "",
    ) {
        val normalized = url.replace("&amp;", "&")
        if ((!isMediaUrl(normalized) && !isPlayableContentType(contentType)) || !seen.add(normalized)) return
        val type = when {
            contentType.contains("dash", true) || normalized.substringBefore('?').endsWith(".mpd", true) -> ExtractorLinkType.DASH
            contentType.contains("mpegurl", true) || contentType.contains("m3u8", true) ||
                normalized.substringBefore('?').endsWith(".m3u8", true) || normalized.contains("/playlist/", true) -> ExtractorLinkType.M3U8
            else -> ExtractorLinkType.VIDEO
        }
        val inferred = if (forcedQuality > 0) forcedQuality else inferQuality(normalized)
        emit(newExtractorLink(provider.name.ifBlank { provider.id }, provider.name.ifBlank { provider.id }, normalized, type) {
            this.headers = headers
            this.referer = headers.entries.firstOrNull { it.key.equals("Referer", true) }?.value.orEmpty()
            this.quality = inferred
        })
    }

    private fun isPlayableContentType(contentType: String): Boolean {
        val type = contentType.lowercase()
        if (type.startsWith("audio/")) return false
        return type.startsWith("video/") || type.contains("mpegurl") || type.contains("m3u8") ||
            type.contains("dash") || type.contains("application/vnd.apple.mpegurl")
    }

    private fun inferQualityFromText(text: String): Int = QUALITY.find(text)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0

    private fun inferQuality(url: String): Int {
        val match = QUALITY.find(url) ?: return 0
        return match.groupValues[1].toIntOrNull() ?: 0
    }

    private fun resolveUrl(base: String, value: String): String? = RuleTransforms.httpUrl(base, value)

    private fun refererIfMissing(headers: Map<String, String>, referer: String): Map<String, String> =
        if (referer.isBlank() || headers.keys.any { it.equals("Referer", true) }) headers else headers + ("Referer" to referer)

    private fun looksLikeUrl(value: String): Boolean {
        val candidate = value.trim()
        if (candidate.isEmpty() || candidate.any(Char::isWhitespace)) return false
        if (candidate.startsWith("http://", true) || candidate.startsWith("https://", true) || candidate.startsWith("//")) return true
        if (candidate.startsWith("/") || candidate.startsWith("./") || candidate.startsWith("../")) return true
        // Relative paths from JSON/regex decoders are valid when they contain a path separator.
        return '/' in candidate && !candidate.contains(':')
    }

    private fun isMediaUrl(url: String): Boolean {
        // Do not surface obvious audio-only HLS renditions as selectable video qualities.
        if (AUDIO_ONLY_PLAYLIST.containsMatchIn(url)) return false
        return MEDIA_EXTENSION.containsMatchIn(url) || url.contains("/playlist/", true) ||
            url.contains("manifest", true) || url.contains("rendition=", true)
    }

    private fun normalizeForLoopDetection(url: String): String = url.substringBefore('#').substringBefore('?')

    companion object {
        private const val MAX_DEPTH = 3
        private const val MAX_IFRAMES = 5
        private const val MAX_CANDIDATES = 30
        private const val MAX_PAGE_CHARS = 1_500_000
        // Master manifests and complete video files only. Audio-only files and transport
        // fragments (.ts/.m4s) must never appear as independent movie quality options.
        private val MEDIA_EXTENSION = Regex("(?i)(\\.(m3u8|mpd|mp4|m4v|mkv|webm|mov|avi|flv))(?:[?#&]|$)")
        private val MEDIA_URL = Regex("""(?i)["'`](https?:[/\\]{2}[^"'`\s<>]+|//[^"'`\s<>]+)["'`]""")
        private val QUALITY = Regex("(?i)(?:^|[^0-9])(4320|2160|1440|1080|720|576|540|480|360|240)p?(?:[^0-9]|$)")
        private val AUDIO_ONLY_PLAYLIST = Regex("(?i)(?:^|[/_.-])(?:audio|aac|mp3|ac3|eac3|commentary)(?:[_-]?\\d*)?(?:\\.m3u8)?(?:[?#]|$)")
        private val BASE64_LITERAL = Regex("(?i)atob\\(\\s*[\"']([A-Za-z0-9_+/-]{24,8192}={0,2})[\"']\\s*\\)")
        private val PASS_MD5 = Regex("(?i)[\"']?(/pass_md5/[A-Za-z0-9_/-]+)[\"']?")
        private const val DOOD_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"
        private val MEDIA_KEYS = setOf("file", "src", "url", "link", "hls", "dash", "stream", "playlist", "m3u8", "mpd", "source")
    }
}
