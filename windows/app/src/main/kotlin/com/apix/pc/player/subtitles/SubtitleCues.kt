package com.apix.pc.player.subtitles

import com.apix.pc.data.SubtitleTrack
import okhttp3.OkHttpClient
import okhttp3.Request
import java.nio.charset.Charset
import java.util.concurrent.TimeUnit

data class Cue(val startMs: Long, val endMs: Long, val text: String)

/**
 * Loads and parses SRT / WebVTT subtitles for the in-window renderer. Mirrors Android's
 * decoding: UTF-8 first, then Windows-1256 for legacy Arabic files, HTML tags stripped.
 */
object SubtitleCues {
    private val client = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()
    private val cache = java.util.Collections.synchronizedMap(object : LinkedHashMap<String, List<Cue>>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<Cue>>?) = size > 8
    })

    fun load(track: SubtitleTrack, streamHeaders: Map<String, String>): List<Cue> {
        cache[track.url]?.let { return it }
        if (track.url.startsWith("file:", true)) {
            // Subtitles the user added (imported file / saved link copy) or downloaded offline.
            val cues = parse(decode(java.io.File(java.net.URI(track.url)).readBytes()))
            if (cues.isNotEmpty()) cache[track.url] = cues
            return cues
        }
        val req = Request.Builder().url(track.url).apply {
            (streamHeaders + track.headers).forEach { (k, v) -> header(k, v) }
        }.build()
        val bytes = client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) error("HTTP ${r.code}")
            r.body?.bytes() ?: ByteArray(0)
        }
        val text = decode(bytes)
        val cues = parse(text)
        if (cues.isNotEmpty()) cache[track.url] = cues
        return cues
    }

    fun decode(bytes: ByteArray): String {
        val utf8 = String(bytes, Charsets.UTF_8)
        if (!utf8.contains('\uFFFD')) return utf8.removePrefix("\uFEFF")
        return runCatching { String(bytes, Charset.forName("windows-1256")) }.getOrDefault(utf8)
    }

    private val timeRe = Regex("""(\d{1,2}:)?(\d{1,2}):(\d{2})[.,](\d{1,3})\s*-->\s*(\d{1,2}:)?(\d{1,2}):(\d{2})[.,](\d{1,3})""")
    private val tagRe = Regex("<[^>]+>|\\{\\\\[^}]*\\}")

    fun parse(raw: String): List<Cue> {
        val lines = raw.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        val out = ArrayList<Cue>()
        var i = 0
        while (i < lines.size) {
            val m = timeRe.find(lines[i])
            if (m == null) { i++; continue }
            val g = m.groupValues
            fun ms(h: String, mi: String, s: String, f: String) =
                (h.removeSuffix(":").toLongOrNull() ?: 0) * 3_600_000 + mi.toLong() * 60_000 + s.toLong() * 1000 + f.padEnd(3, '0').take(3).toLong()
            val start = ms(g[1], g[2], g[3], g[4]); val end = ms(g[5], g[6], g[7], g[8])
            i++
            val sb = StringBuilder()
            while (i < lines.size && lines[i].isNotBlank()) {
                if (sb.isNotEmpty()) sb.append('\n')
                sb.append(lines[i].replace(tagRe, "").trim()); i++
            }
            if (sb.isNotBlank()) out += Cue(start, end, sb.toString())
        }
        return out.sortedBy { it.startMs }
    }

    fun at(cues: List<Cue>, timeMs: Long): String? {
        if (cues.isEmpty()) return null
        var lo = 0; var hi = cues.size - 1; var hit = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (cues[mid].startMs <= timeMs) { hit = mid; lo = mid + 1 } else hi = mid - 1
        }
        if (hit < 0) return null
        val parts = ArrayList<String>()
        var j = hit
        while (j >= 0 && hit - j < 4) {
            val c = cues[j]
            if (timeMs in c.startMs until c.endMs) parts.add(0, c.text)
            j--
        }
        return parts.takeIf { it.isNotEmpty() }?.joinToString("\n")
    }
}
