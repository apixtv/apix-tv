package com.apix.app.ui.Home.Movies.downloads

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.net.URI
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream
import kotlin.coroutines.coroutineContext

/** Thrown for streams that must not be downloaded (DRM, live). */
class NotDownloadableException(message: String) : IOException(message)

/**
 * Saves one movie/episode into private app storage.
 *  - progressive files (mp4/mkv/webm): single GET with Range resume;
 *  - HLS: the chosen media playlist (+ separate audio rendition when the master uses one) is
 *    copied locally with its segments, init sections and AES-128 keys, then rewritten to
 *    point at the local files so Media3 plays it offline.
 * DRM-protected streams (SAMPLE-AES / Widevine / FairPlay key formats) are refused, never bypassed.
 */
class OfflineDownloadEngine(private val context: Context) {
    private val tag = "OfflineDownload"

    private val client: OkHttpClient = com.apix.app.security.SecureNetwork.builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true).followSslRedirects(true)
        .retryOnConnectionFailure(true)
        .build()

    /** Progress callback: (downloadedBytes, estimatedTotalBytes, fraction 0..1). */
    fun interface Progress { fun onProgress(done: Long, total: Long, fraction: Float) }

    suspend fun download(entry: OfflineDownload, dir: File, progress: Progress): String = withContext(Dispatchers.IO) {
        if (entry.sourceType == "hls") downloadHls(entry, dir, progress)
        else downloadFile(entry, dir, progress)
    }

    // -------------------------------------------------------------- progressive

    private suspend fun downloadFile(entry: OfflineDownload, dir: File, progress: Progress): String {
        val ext = guessExtension(entry.sourceUrl)
        val target = File(dir, "video.$ext")
        val part = File(dir, "video.$ext.part")
        if (target.exists() && target.length() > 0) return target.absolutePath
        var existing = if (part.exists()) part.length() else 0L
        val builder = request(entry.sourceUrl, entry.headers)
        if (existing > 0) builder.header("Range", "bytes=$existing-")
        client.newCall(builder.build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val type = response.header("Content-Type").orEmpty().lowercase()
            if (type.contains("mpegurl")) throw IOException("هذا المصدر بث HLS وليس ملفاً")
            if (type.contains("text/html") || type.contains("application/json")) throw NotDownloadableException("هذا المصدر صفحة ويب وليس ملف فيديو قابل للتحميل")
            if (response.code != 206) { existing = 0L; part.delete() }
            val body = response.body ?: throw IOException("Empty body")
            val length = body.contentLength()
            val total = if (length > 0) existing + length else 0L
            var done = existing
            var lastReport = 0L
            java.io.FileOutputStream(part, existing > 0).use { out ->
                body.byteStream().use { input ->
                    val buf = ByteArray(128 * 1024)
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        val now = System.currentTimeMillis()
                        if (now - lastReport > 700) {
                            lastReport = now
                            progress.onProgress(done, total, if (total > 0) done.toFloat() / total else 0f)
                        }
                    }
                }
            }
            if (total > 0 && done < total) throw IOException("انقطع الاتصال قبل اكتمال الملف")
            progress.onProgress(done, if (total > 0) total else done, 1f)
        }
        if (!part.renameTo(target)) throw IOException("تعذر حفظ الملف")
        return target.absolutePath
    }

    // ---------------------------------------------------------------------- HLS

    private data class Segment(val url: String, val file: String)

    private suspend fun downloadHls(entry: OfflineDownload, dir: File, progress: Progress): String {
        val sourceText = fetchText(entry.sourceUrl, entry.headers)
        if (!sourceText.contains("#EXTM3U")) throw IOException("ملف التشغيل غير صالح")

        var videoUrl = entry.sourceUrl
        var videoText = sourceText
        var audioUrl: String? = null
        var streamInf: String? = null
        if (isMaster(sourceText)) {
            val variants = parseVariants(sourceText, entry.sourceUrl)
            if (variants.isEmpty()) throw IOException("لا توجد دقات في ملف التشغيل")
            val chosen = entry.variantUrl?.let { v -> variants.firstOrNull { it.url == v } }
                ?: variants.filter { entry.qualityHeight > 0 && it.height == entry.qualityHeight }.maxByOrNull { it.bandwidth }
                ?: variants.filter { entry.qualityHeight <= 0 || it.height <= entry.qualityHeight }.maxByOrNull { it.height * 10_000L + it.bandwidth / 1000 }
                ?: variants.minByOrNull { it.height }!!
            videoUrl = chosen.url
            streamInf = chosen.infLine
            audioUrl = chosen.audioGroup?.let { group -> pickAudio(sourceText, entry.sourceUrl, group) }
            videoText = fetchText(videoUrl, entry.headers)
        }
        checkDownloadable(videoText)

        val videoSegments = mutableListOf<Segment>()
        val videoLocal = rewriteMediaPlaylist(videoText, videoUrl, "v", entry.headers, dir, videoSegments)
        val audioSegments = mutableListOf<Segment>()
        var audioLocal: String? = null
        if (audioUrl != null) {
            val audioText = fetchText(audioUrl, entry.headers)
            checkDownloadable(audioText)
            audioLocal = rewriteMediaPlaylist(audioText, audioUrl, "a", entry.headers, dir, audioSegments)
        }

        val all = (videoSegments + audioSegments).distinctBy { it.file }
        if (all.isEmpty()) throw IOException("لا توجد مقاطع للتحميل")
        val doneCount = AtomicInteger(0)
        val doneBytes = AtomicLong(0)
        val lastReport = AtomicLong(0)
        // Already saved segments (resume after a retry).
        all.forEach { s -> File(dir, s.file).takeIf { it.exists() && it.length() > 0 }?.let { doneCount.incrementAndGet(); doneBytes.addAndGet(it.length()) } }
        val gate = Semaphore(4)
        coroutineScope {
            all.map { seg ->
                async {
                    val out = File(dir, seg.file)
                    if (out.exists() && out.length() > 0) return@async
                    gate.withPermit {
                        coroutineContext.ensureActive()
                        val size = fetchToFile(seg.url, entry.headers, out)
                        val c = doneCount.incrementAndGet()
                        val b = doneBytes.addAndGet(size)
                        val now = System.currentTimeMillis()
                        if (now - lastReport.get() > 700 || c == all.size) {
                            lastReport.set(now)
                            val estimate = if (c > 0) (b.toDouble() / c * all.size).toLong() else 0L
                            progress.onProgress(b, estimate, c.toFloat() / all.size)
                        }
                    }
                }
            }.awaitAll()
        }

        File(dir, "video.m3u8").writeText(videoLocal)
        if (audioLocal == null) return File(dir, "video.m3u8").absolutePath
        File(dir, "audio.m3u8").writeText(audioLocal)
        val inf = (streamInf ?: "#EXT-X-STREAM-INF:BANDWIDTH=2000000")
            .replace(Regex("""(?i),?AUDIO="[^"]*""""), "")
            .replace(Regex("""(?i),?SUBTITLES="[^"]*""""), "")
            .replace(Regex("""(?i),?CLOSED-CAPTIONS=("[^"]*"|NONE)"""), "")
        val master = buildString {
            appendLine("#EXTM3U")
            appendLine("#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"aud\",NAME=\"Audio\",DEFAULT=YES,AUTOSELECT=YES,URI=\"audio.m3u8\"")
            appendLine("$inf,AUDIO=\"aud\"")
            appendLine("video.m3u8")
        }
        File(dir, "master.m3u8").writeText(master)
        return File(dir, "master.m3u8").absolutePath
    }

    private fun isMaster(text: String) = text.contains("#EXT-X-STREAM-INF", ignoreCase = true)

    data class Variant(val url: String, val height: Int, val bandwidth: Long, val fps: Float, val audioGroup: String?, val infLine: String)

    private fun attr(line: String, name: String): String? =
        Regex("""(?i)(?:^|[:,])$name=("([^"]*)"|[^,]*)""").find(line)?.let { m ->
            m.groupValues[2].ifEmpty { m.groupValues[1].trim('"') }
        }

    fun parseVariants(text: String, baseUrl: String): List<Variant> {
        val lines = text.lines().map { it.trim() }
        val out = mutableListOf<Variant>()
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            if (line.startsWith("#EXT-X-STREAM-INF", ignoreCase = true)) {
                var j = i + 1
                while (j < lines.size && (lines[j].isEmpty() || lines[j].startsWith("#"))) j++
                if (j < lines.size) {
                    out += Variant(
                        url = resolve(baseUrl, lines[j]),
                        height = attr(line, "RESOLUTION")?.substringAfter('x')?.toIntOrNull() ?: 0,
                        bandwidth = attr(line, "BANDWIDTH")?.toLongOrNull() ?: 0L,
                        fps = attr(line, "FRAME-RATE")?.toFloatOrNull() ?: 0f,
                        audioGroup = attr(line, "AUDIO"),
                        infLine = line,
                    )
                }
                i = j
            }
            i++
        }
        return out
    }

    /**
     * Reads an HLS url for the download screen: the qualities of a master playlist, an empty
     * list for a single media playlist, null when it cannot be read or is DRM protected.
     */
    fun probeHls(url: String, headers: Map<String, String>): List<Variant>? = runCatching {
        val text = fetchText(url, headers)
        if (!text.contains("#EXTM3U")) return null
        val drm = text.lines().any { l ->
            (l.startsWith("#EXT-X-SESSION-KEY", true) || l.startsWith("#EXT-X-KEY", true)) &&
                (attr(l, "METHOD")?.uppercase().let { it != null && it != "NONE" && it != "AES-128" } ||
                    attr(l, "KEYFORMAT")?.lowercase().let { !it.isNullOrEmpty() && it != "identity" })
        }
        if (drm) return null
        if (isMaster(text)) parseVariants(text, url) else emptyList()
    }.getOrNull()

    private fun pickAudio(master: String, baseUrl: String, group: String): String? {
        val rows = master.lines().map { it.trim() }.filter {
            it.startsWith("#EXT-X-MEDIA", true) && attr(it, "TYPE").equals("AUDIO", true) &&
                attr(it, "GROUP-ID") == group && !attr(it, "URI").isNullOrBlank()
        }
        if (rows.isEmpty()) return null
        val best = rows.firstOrNull { attr(it, "LANGUAGE")?.startsWith("ar", true) == true }
            ?: rows.firstOrNull { attr(it, "DEFAULT").equals("YES", true) }
            ?: rows.first()
        return resolve(baseUrl, attr(best, "URI")!!)
    }

    private fun checkDownloadable(media: String) {
        if (!media.contains("#EXT-X-ENDLIST", ignoreCase = true))
            throw NotDownloadableException("هذا بث مباشر ولا يمكن تحميله")
        media.lines().filter { it.startsWith("#EXT-X-KEY", true) || it.startsWith("#EXT-X-SESSION-KEY", true) }.forEach { k ->
            val method = attr(k, "METHOD")?.uppercase().orEmpty()
            val format = attr(k, "KEYFORMAT")?.lowercase().orEmpty()
            if (method == "NONE") return@forEach
            if (method != "AES-128" || (format.isNotEmpty() && format != "identity"))
                throw NotDownloadableException("هذا المصدر محمي (DRM) ولا يمكن تحميله")
        }
    }

    /** Rewrites a media playlist to local file names and collects every file to fetch. */
    private suspend fun rewriteMediaPlaylist(
        text: String, baseUrl: String, prefix: String, headers: Map<String, String>, dir: File, segments: MutableList<Segment>,
    ): String {
        val byUrl = HashMap<String, String>()
        var index = 0
        var keyIndex = 0
        val hasMap = text.contains("#EXT-X-MAP", true)
        val out = StringBuilder()
        for (raw in text.lines()) {
            val line = raw.trim()
            when {
                line.isEmpty() -> continue
                line.startsWith("#EXT-X-KEY", true) -> {
                    val uri = attr(line, "URI")
                    if (uri.isNullOrBlank() || attr(line, "METHOD").equals("NONE", true)) { out.appendLine(line); continue }
                    val name = "${prefix}_key_${keyIndex++}.bin"
                    val keyFile = File(dir, name)
                    if (!keyFile.exists() || keyFile.length() == 0L) fetchToFile(resolve(baseUrl, uri), headers, keyFile)
                    out.appendLine(line.replace(Regex("""(?i)URI="[^"]*""""), "URI=\"$name\""))
                }
                line.startsWith("#EXT-X-MAP", true) -> {
                    val uri = attr(line, "URI")
                    if (uri.isNullOrBlank()) { out.appendLine(line); continue }
                    val abs = resolve(baseUrl, uri)
                    val name = byUrl.getOrPut(abs) { "${prefix}_init_${index++}.${extFor(abs, "mp4")}" }
                    segments += Segment(abs, name)
                    out.appendLine(line.replace(Regex("""(?i)URI="[^"]*""""), "URI=\"$name\""))
                }
                line.startsWith("#") -> out.appendLine(line)
                else -> {
                    val abs = resolve(baseUrl, line)
                    val name = byUrl.getOrPut(abs) {
                        "${prefix}_${(index++).toString().padStart(5, '0')}.${extFor(abs, if (hasMap) "m4s" else "ts")}"
                    }
                    if (segments.none { it.file == name }) segments += Segment(abs, name)
                    out.appendLine(name)
                }
            }
        }
        return out.toString()
    }

    // ----------------------------------------------------------------- helpers

    private fun request(url: String, headers: Map<String, String>): Request.Builder {
        val b = Request.Builder().url(url)
        headers.forEach { (k, v) -> if (k.isNotBlank() && v.isNotBlank() && !k.equals("Range", true)) runCatching { b.header(k, v) } }
        if (headers.keys.none { it.equals("User-Agent", true) }) b.header("User-Agent", UA)
        return b
    }

    private fun fetchText(url: String, headers: Map<String, String>): String =
        client.newCall(request(url, headers).build()).execute().use { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            r.body?.string().orEmpty().trimStart('\uFEFF')
        }

    private suspend fun fetchToFile(url: String, headers: Map<String, String>, out: File): Long {
        var attempt = 0
        while (true) {
            coroutineContext.ensureActive()
            try {
                val tmp = File(out.parentFile, out.name + ".part")
                client.newCall(request(url, headers).build()).execute().use { r ->
                    if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                    r.body?.byteStream()?.use { input -> tmp.outputStream().use { input.copyTo(it, 64 * 1024) } }
                        ?: throw IOException("Empty segment")
                }
                if (tmp.length() == 0L) throw IOException("Empty segment")
                if (!tmp.renameTo(out)) throw IOException("rename failed")
                return out.length()
            } catch (e: IOException) {
                if (++attempt >= 4) throw e
                Log.w(tag, "segment retry $attempt: ${e.message}")
                kotlinx.coroutines.delay(1_000L * attempt)
            }
        }
    }

    // ---------------------------------------------------------------- subtitles

    /** Downloads one subtitle, unpacks gzip/zip, converts it to UTF-8 and saves it. */
    fun downloadSubtitle(sub: PendingSubtitle, dir: File, index: Int): OfflineSubtitle? = runCatching {
        val bytes = if (sub.url.startsWith("file:") || sub.url.startsWith("/")) {
            // Subtitles already cached locally by the subtitle engines.
            File(android.net.Uri.parse(sub.url).path ?: sub.url).readBytes()
        } else client.newCall(request(sub.url, sub.headers).build()).execute().use { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            r.body?.bytes() ?: ByteArray(0)
        }
        val raw = unpack(bytes)
        val text = com.apix.app.player.subtitles.ApixSubtitles.decode(raw).trimStart('\uFEFF')
        if (text.isBlank() || !(text.contains("-->") || text.contains("[Script Info]", true) || text.contains("Dialogue:"))) return null
        val (ext, mime) = when {
            text.trimStart().startsWith("WEBVTT") -> "vtt" to "text/vtt"
            text.contains("[Script Info]", true) -> "ass" to "text/x-ssa"
            else -> "srt" to "application/x-subrip"
        }
        val file = File(dir, "sub_${index}.$ext")
        file.writeText(text, Charsets.UTF_8)
        OfflineSubtitle(label = sub.label, language = sub.language, path = file.absolutePath, mimeType = mime)
    }.onFailure { Log.w(tag, "subtitle failed: ${it.message}") }.getOrNull()

    private fun unpack(bytes: ByteArray): ByteArray {
        if (bytes.size > 2 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte())
            return runCatching { GZIPInputStream(ByteArrayInputStream(bytes)).use { it.readBytes() } }.getOrDefault(bytes)
        if (bytes.size > 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) {
            return runCatching {
                ZipInputStream(ByteArrayInputStream(bytes)).use { zin ->
                    var e = zin.nextEntry
                    var picked: ByteArray? = null
                    while (e != null) {
                        val n = e.name.lowercase()
                        if (!e.isDirectory && (n.endsWith(".srt") || n.endsWith(".vtt") || n.endsWith(".ass") || n.endsWith(".ssa"))) {
                            picked = zin.readBytes(); break
                        }
                        e = zin.nextEntry
                    }
                    picked ?: bytes
                }
            }.getOrDefault(bytes)
        }
        return bytes
    }

    fun downloadPoster(url: String, dir: File): String? {
        if (url.isBlank()) return null
        return runCatching {
            val f = File(dir, "poster.jpg")
            client.newCall(request(url, emptyMap()).build()).execute().use { r ->
                if (!r.isSuccessful) return null
                r.body?.byteStream()?.use { input -> f.outputStream().use { input.copyTo(it) } }
            }
            f.takeIf { it.length() > 0 }?.absolutePath
        }.getOrNull()
    }

    companion object {
        private const val UA = "Mozilla/5.0 (Linux; Android 12; Pixel 6) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

        fun resolve(base: String, ref: String): String = runCatching { URI(base).resolve(ref.trim()).toString() }.getOrElse {
            if (ref.startsWith("http")) ref else base.substringBeforeLast('/') + "/" + ref.trimStart('/')
        }

        private val mediaExt = setOf("ts", "m4s", "mp4", "m4a", "m4v", "aac", "mp3", "cmfv", "cmfa", "webm")
        fun extFor(url: String, fallback: String): String {
            val path = url.substringBefore('?').substringBefore('#').substringAfterLast('/')
            val ext = path.substringAfterLast('.', "").lowercase()
            return if (ext in mediaExt) ext else fallback
        }

        fun guessExtension(url: String): String {
            val ext = url.substringBefore('?').substringAfterLast('/').substringAfterLast('.', "").lowercase()
            return if (ext in setOf("mp4", "mkv", "webm", "mov", "m4v")) ext else "mp4"
        }
    }
}
