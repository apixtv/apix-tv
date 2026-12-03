package com.apix.app.ui.Home.Movies.data.anime

import com.apix.app.ui.Home.Movies.data.ExtractorLinkType
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.Locale

/**
 * Turns every raw video URL an anime engine discovered into an ordered, de-duplicated
 * server list:
 *  1. The best multi-quality master (most renditions, then highest resolution) becomes the
 *     engine's main server: "مصدر رئيسي N (متعدد الدقة)".
 *  2. Every other multi-quality master becomes "سيرفر متعدد 2", "سيرفر متعدد 3", ...
 *  3. Every single-quality stream becomes "سيرفر دقة 1080", "سيرفر دقة 720", ...
 *  4. Child renditions that belong to an accepted master are dropped, so the same upstream
 *     never appears twice (master + its own 1080p/720p children).
 */
object AnimeStreamClassifier {
    const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

    /** A raw stream URL as reported by an engine, before probing. */
    data class Candidate(
        val url: String,
        val headers: Map<String, String> = emptyMap(),
        val referer: String = "",
        /** Free-form tag (provider / server number) used only for stable ordering and logs. */
        val tag: String = "",
        val dub: Boolean = false,
        /** Quality hint from the provider API or URL (0 = unknown). */
        val hintHeight: Int = 0,
    )

    /** A candidate after its playlist was read. */
    data class Probed(
        val candidate: Candidate,
        /** Absolute URLs of the variant playlists inside a master (empty for media playlists/MP4). */
        val variants: List<String> = emptyList(),
        val heights: List<Int> = emptyList(),
        val reachable: Boolean = true,
    ) {
        val isMulti: Boolean get() = heights.distinct().size >= 2 || variants.distinct().size >= 2
        val maxHeight: Int get() = heights.maxOrNull()?.takeIf { it > 0 } ?: candidate.hintHeight.takeIf { it > 0 }
            ?: parseHeight(candidate.url)
    }

    // ------------------------------------------------------------------ probing

    fun probe(candidate: Candidate, timeoutMs: Int = 6_000): Probed {
        val lower = candidate.url.lowercase(Locale.ROOT)
        if (lower.contains(".mp4") && !lower.contains(".m3u8")) {
            return Probed(candidate, heights = listOfNotNull(parseHeight(candidate.url).takeIf { it > 0 }))
        }
        return try {
            val conn = (URL(candidate.url).openConnection() as HttpURLConnection).apply {
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", candidate.headers["User-Agent"] ?: USER_AGENT)
                candidate.headers.forEach { (k, v) ->
                    if (!k.equals("User-Agent", true) && !k.equals("Range", true) && v.isNotBlank()) setRequestProperty(k, v)
                }
                if (candidate.referer.isNotBlank() && candidate.headers.keys.none { it.equals("Referer", true) }) {
                    setRequestProperty("Referer", candidate.referer)
                }
            }
            try {
                if (conn.responseCode !in 200..299) return Probed(candidate, reachable = false)
                val text = conn.inputStream.bufferedReader().use { reader ->
                    val sb = StringBuilder()
                    val buf = CharArray(8192)
                    while (sb.length < 256_000) {
                        val n = reader.read(buf)
                        if (n < 0) break
                        sb.append(buf, 0, n)
                    }
                    sb.toString()
                }
                parsePlaylist(candidate, conn.url?.toString() ?: candidate.url, text)
            } finally {
                runCatching { conn.disconnect() }
            }
        } catch (t: Throwable) {
            Probed(candidate, reachable = false)
        }
    }

    /** Pure parser, unit-tested. */
    fun parsePlaylist(candidate: Candidate, baseUrl: String, text: String): Probed {
        // Not a playlist at all (a segment, an HTML error page...): never offer it as a server.
        if (!text.trimStart().startsWith("#EXTM3U")) return Probed(candidate, reachable = false)
        val lines = text.lines().map { it.trim() }
        val variants = mutableListOf<String>()
        val heights = mutableListOf<Int>()
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            if (line.startsWith("#EXT-X-STREAM-INF", ignoreCase = true)) {
                val res = Regex("""RESOLUTION=\d+x(\d+)""", RegexOption.IGNORE_CASE).find(line)
                    ?.groupValues?.get(1)?.toIntOrNull() ?: 0
                var j = i + 1
                while (j < lines.size && (lines[j].isBlank() || lines[j].startsWith("#"))) j++
                if (j < lines.size) {
                    variants += absolutize(baseUrl, lines[j])
                    heights += if (res > 0) res else parseHeight(lines[j])
                }
                i = j
            }
            i++
        }
        return Probed(candidate, variants = variants, heights = heights)
    }

    // --------------------------------------------------------------- classify

    /**
     * Pure classification, unit-tested. [engineIndex] is 1 or 2 and names the main server
     * ("مصدر رئيسي 1"). Unreachable candidates are dropped when at least one is reachable.
     */
    fun classify(
        engineIndex: Int,
        baseSourceId: String,
        probed: List<Probed>,
    ): List<AnimeStream> {
        val usable = probed.filter { it.reachable }.ifEmpty {
            // Probing can fail for header-locked CDNs; keep only URLs that clearly are playlists.
            probed.filter { looksLikePlaylist(it.candidate.url) }
        }
        if (usable.isEmpty()) return emptyList()

        // Drop exact duplicates and children of other candidates' masters.
        val childUrls = usable.flatMap { it.variants }.map { normalize(it) }.toSet()
        val seen = HashSet<String>()
        val unique = usable.filter { p ->
            val key = normalize(p.candidate.url)
            val isChildOfOther = p.variants.isEmpty() && key in childUrls
            !isChildOfOther && seen.add(key)
        }
        // Two masters that expose the very same renditions are the same server.
        val seenRenditionSets = HashSet<String>()
        val distinct = unique.filter { p ->
            if (p.variants.isEmpty()) true
            else seenRenditionSets.add(p.variants.map { normalize(it) }.sorted().joinToString("|"))
        }

        val multis = distinct.filter { it.isMulti }
            .sortedWith(compareByDescending<Probed> { it.heights.distinct().size }
                .thenByDescending { it.maxHeight }
                .thenBy { it.candidate.dub })
        val singles = distinct.filterNot { it.isMulti }
            .sortedWith(compareBy<Probed> { it.candidate.dub }.thenByDescending { it.maxHeight })

        val main = multis.firstOrNull() ?: singles.firstOrNull() ?: return emptyList()
        val out = ArrayList<AnimeStream>()
        val mainName = "مصدر رئيسي $engineIndex"
        out += main.toStream(
            id = baseSourceId,
            name = if (main.isMulti) "$mainName (متعدد الدقة)"
                else "$mainName${main.maxHeight.takeIf { it > 0 }?.let { " (${it}p)" }.orEmpty()}",
            quality = if (main.isMulti) 0 else main.maxHeight,
        )
        var multiNo = 2
        multis.filter { it !== main }.forEach { p ->
            out += p.toStream(
                id = "${baseSourceId}_multi_$multiNo",
                name = "$mainName - سيرفر متعدد $multiNo${if (p.candidate.dub) " (مدبلج)" else ""}",
                quality = 0,
            )
            multiNo++
        }
        val usedSingleNames = HashMap<String, Int>()
        singles.filter { it !== main }.forEach { p ->
            val h = p.maxHeight
            val base = if (h > 0) "سيرفر دقة $h" else "سيرفر إضافي"
            val dubTag = if (p.candidate.dub) " (مدبلج)" else ""
            val count = (usedSingleNames[base + dubTag] ?: 0) + 1
            usedSingleNames[base + dubTag] = count
            val suffix = if (count > 1) " $count" else ""
            out += p.toStream(
                id = "${baseSourceId}_q${h}_${out.size}",
                name = "$mainName - $base$suffix$dubTag",
                quality = h,
            )
        }
        return out
    }

    private fun Probed.toStream(id: String, name: String, quality: Int): AnimeStream {
        val lower = candidate.url.lowercase(Locale.ROOT)
        val type = if (lower.contains(".mp4") && !lower.contains(".m3u8")) ExtractorLinkType.VIDEO else ExtractorLinkType.M3U8
        val headers = LinkedHashMap(candidate.headers)
        if (headers.keys.none { it.equals("User-Agent", true) }) headers["User-Agent"] = USER_AGENT
        if (candidate.referer.isNotBlank() && headers.keys.none { it.equals("Referer", true) }) headers["Referer"] = candidate.referer
        return AnimeStream(
            sourceId = id,
            sourceName = name,
            url = candidate.url,
            quality = quality,
            format = type,
            headers = headers,
            referer = headers.entries.firstOrNull { it.key.equals("Referer", true) }?.value ?: candidate.referer,
        )
    }

    fun looksLikePlaylist(url: String): Boolean {
        val l = url.lowercase(Locale.ROOT).substringBefore('?')
        return l.endsWith(".m3u8") || l.endsWith(".txt") || l.contains("master") || l.contains("playlist")
    }

    fun parseHeight(url: String): Int {
        Regex("""(?i)(?:^|[/_\-.=])(2160|1440|1080|720|576|480|360|240)p?(?:[/_\-.]|$)""").find(url)
            ?.groupValues?.get(1)?.toIntOrNull()?.let { return it }
        return 0
    }

    fun absolutize(base: String, ref: String): String = runCatching {
        if (ref.startsWith("http://") || ref.startsWith("https://")) ref else URI(base).resolve(ref).toString()
    }.getOrDefault(ref)

    private fun normalize(url: String): String = url.substringBefore('#').trim().lowercase(Locale.ROOT)
}
