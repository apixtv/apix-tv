package com.apix.pc.player

import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI
import java.util.concurrent.TimeUnit

/** One HLS rendition of a multi-quality master playlist. */
data class HlsQuality(val label: String, val height: Int, val bandwidth: Long, val url: String)

/**
 * Reads a master playlist (including `.txt` masters) and lists one entry per real height,
 * highest first — the same list Android's quality dialog shows. Empty for single-quality
 * streams, in which case the dialog only offers "تلقائي".
 */
object HlsQualities {
    private val client = OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(12, TimeUnit.SECONDS).build()
    private val res = Regex("""RESOLUTION=(\d+)x(\d+)""")
    private val bw = Regex("""(?<![A-Z-])BANDWIDTH=(\d+)""")

    fun load(url: String, headers: Map<String, String>): List<HlsQuality> = runCatching {
        if (!url.startsWith("http", true)) return emptyList()
        val req = Request.Builder().url(url).apply { headers.forEach { (k, v) -> header(k, v) } }.build()
        client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) return emptyList()
            val body = r.body ?: return emptyList()
            if (body.contentLength() > 2_000_000) return emptyList()
            parse(r.request.url.toString(), body.string())
        }
    }.getOrDefault(emptyList())

    fun parse(base: String, text: String): List<HlsQuality> {
        if (!text.trimStart('\uFEFF').startsWith("#EXTM3U") || !text.contains("#EXT-X-STREAM-INF")) return emptyList()
        val lines = text.lines()
        val out = ArrayList<HlsQuality>()
        for (i in lines.indices) {
            val l = lines[i]
            if (!l.startsWith("#EXT-X-STREAM-INF")) continue
            val uri = lines.drop(i + 1).firstOrNull { it.isNotBlank() && !it.startsWith("#") }?.trim() ?: continue
            val h = res.find(l)?.groupValues?.get(2)?.toIntOrNull() ?: 0
            val b = bw.find(l)?.groupValues?.get(1)?.toLongOrNull() ?: 0
            val abs = runCatching { URI(base).resolve(uri).toString() }.getOrDefault(uri)
            val label = when {
                h > 0 -> "${h}p" + if (b > 0) " · ${String.format(java.util.Locale.US, "%.1f", b / 1_000_000.0)} Mbps" else ""
                b > 0 -> "${b / 1000} kbps"
                else -> "جودة ${out.size + 1}"
            }
            out += HlsQuality(label, h, b, abs)
        }
        return out.sortedWith(compareByDescending<HlsQuality> { it.height }.thenByDescending { it.bandwidth })
            .distinctBy { if (it.height > 0) "h${it.height}" else it.url }
    }
}
