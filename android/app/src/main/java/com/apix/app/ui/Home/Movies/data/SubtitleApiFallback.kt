package com.apix.app.ui.Home.Movies.data

import android.content.Context
import android.net.Uri
import android.util.Log
import com.apix.app.ui.Home.Movies.engine.SubtitleApiSourcesConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request as HttpRequest
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

/**
 * SubDL + Wyzie fallback.
 *
 * Runs only when the normal subtitle engines (internal Vidy/Stremio, Workers, VixSrc and the
 * anime embeds) delivered no Arabic subtitle. The movie gateway holds the API keys, rotates
 * them in panel order when one reaches its daily limit, filters by the languages chosen in
 * the panel and returns at most two subtitles per language per source. The app downloads
 * each file once, unpacks SubDL archives, fixes Arabic Windows-1256 encoding and hands the
 * player a local UTF-8 file, so switching servers never re-downloads (or re-spends quota).
 */
object SubtitleApiFallback {
    private const val TAG = "SubtitleApiFallback"
    const val MAX_PER_LANGUAGE = 2
    private const val MAX_BYTES = 6L * 1024 * 1024

    data class Request(
        val tmdbId: Int,
        val imdbId: String?,
        val isMovie: Boolean,
        val season: Int?,
        val episode: Int?,
        val title: String,
        val year: String,
        val isAnime: Boolean = false,
        /** AniList identity for anime. Wyzie supports this directly. */
        val aniListId: Int = 0,
        /** Episode number within the resolved AniList entry (may be a sequel entry). */
        val aniListEpisode: Int? = null,
        /** Cross-season absolute numbering used by anime subtitle catalogues. */
        val absoluteEpisode: Int? = null,
        /** Explicit opt-in: staged anime-series lookup is enabled only for Android's new route. */
        val animeSeriesPriority: Boolean = false,
        /** IMDb episode mapping produced from the episode's absolute position in Cinemeta. */
        val imdbSeason: Int? = null,
        val imdbEpisode: Int? = null,
    )

    data class Remote(
        val provider: String,
        val language: String,
        val url: String,
        val format: String,
        val release: String,
        val archive: Boolean,
        val episode: Int?,
    )

    private val client: OkHttpClient by lazy {
        com.apix.app.security.SecureNetwork.builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true).followSslRedirects(true)
            .build()
    }

    fun isArabic(sub: SubtitleData): Boolean {
        val code = sub.languageCode.orEmpty().lowercase(Locale.ROOT).substringBefore('-').substringBefore('_')
        if (code == "ar" || code == "ara" || code == "arabic") return true
        val name = sub.originalName.lowercase(Locale.ROOT)
        return name.contains("arabic") || name.contains("عرب")
    }

    fun hasArabic(subs: Collection<SubtitleData>): Boolean = subs.any(::isArabic)

    /** Fallback runs only when the panel enabled a source and no Arabic subtitle exists yet. */
    fun shouldRun(config: SubtitleApiSourcesConfig?, current: Collection<SubtitleData>): Boolean =
        config?.anyEnabled() == true && !hasArabic(current)

    fun requestJson(req: Request): JSONObject? {
        if (req.tmdbId <= 0 && req.imdbId.isNullOrBlank() && req.title.isBlank()) return null
        if (!req.isMovie && ((req.season ?: 0) <= 0 || (req.episode ?: 0) <= 0)) return null
        return JSONObject().apply {
            put("action", "subtitle_fallback")
            put("type", if (req.isMovie) "movie" else "tv")
            if (req.tmdbId > 0) put("tmdbId", req.tmdbId)
            req.imdbId?.takeIf { Regex("^tt\\d{5,10}$").matches(it) }?.let { put("imdbId", it) }
            if (req.title.isNotBlank()) put("title", req.title.take(200))
            if (Regex("^\\d{4}$").matches(req.year)) put("year", req.year)
            if (req.isAnime) put("isAnime", true)
            if (req.animeSeriesPriority && req.isAnime && !req.isMovie) put("animeSeriesPriority", true)
            if (req.aniListId > 0) put("aniListId", req.aniListId)
            if (!req.isMovie) {
                put("season", req.season)
                put("episode", req.episode)
                req.aniListEpisode?.takeIf { it > 0 }?.let { put("aniListEpisode", it) }
                req.absoluteEpisode?.takeIf { it > 0 }?.let { put("absoluteEpisode", it) }
                if (req.isAnime) {
                    req.imdbSeason?.takeIf { it > 0 }?.let { put("imdbSeason", it) }
                    req.imdbEpisode?.takeIf { it > 0 }?.let { put("imdbEpisode", it) }
                }
            }
        }
    }

    /** Parses the gateway reply; also re-applies the two-per-language-per-source cap. */
    fun parseResponse(json: JSONObject?): List<Remote> {
        val arr = json?.optJSONArray("subtitles") ?: return emptyList()
        val out = mutableListOf<Remote>()
        val counts = HashMap<String, Int>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val url = o.optString("url")
            val provider = o.optString("provider").lowercase(Locale.ROOT)
            val lang = o.optString("language").lowercase(Locale.ROOT)
            if (!url.startsWith("https://") || provider !in setOf("wyzie", "subdl") || lang.length != 2) continue
            val key = "$provider|$lang"
            val n = counts[key] ?: 0
            if (n >= MAX_PER_LANGUAGE) continue
            counts[key] = n + 1
            out += Remote(
                provider = provider,
                language = lang,
                url = url,
                format = o.optString("format", "srt").lowercase(Locale.ROOT),
                release = o.optString("release"),
                archive = o.optBoolean("archive", false),
                episode = o.optInt("episode", 0).takeIf { it > 0 },
            )
        }
        return out
    }

    suspend fun fetch(
        context: Context,
        req: Request,
        post: (JSONObject) -> JSONObject,
    ): List<SubtitleData> = withContext(Dispatchers.IO) {
        val body = requestJson(req) ?: return@withContext emptyList()
        val reply = runCatching { post(body) }
            .onFailure { Log.w(TAG, "Fallback gateway request failed: ${it.javaClass.simpleName}: ${it.message}") }
            .getOrNull()
        val rawCount = reply?.optJSONArray("subtitles")?.length() ?: 0
        val remote = parseResponse(reply)
        Log.i(TAG, "Lookup reply: anime=${req.isAnime}, aniList=${req.aniListId > 0}, S${req.season ?: 0}E${req.episode ?: 0}, absolute=${req.absoluteEpisode ?: 0}, rows=$rawCount, accepted=${remote.size}")
        if (remote.isEmpty()) return@withContext emptyList()
        val materialized = coroutineScope {
            remote.map { r ->
                async {
                    runCatching { materialize(context, r) }
                        .onFailure { Log.w(TAG, "${r.provider} subtitle file processing failed: ${it.javaClass.simpleName}") }
                        .getOrNull()
                }
            }.awaitAll()
        }.filterNotNull()
        Log.i(TAG, "Lookup materialized ${materialized.size}/${remote.size} subtitle files")
        materialized
    }

    /** Downloads one subtitle, unpacks it if needed and returns a local UTF-8 track. */
    private fun materialize(context: Context, r: Remote): SubtitleData? {
        val dir = File(context.cacheDir, "api_subtitles").apply { mkdirs() }
        val id = sha1(r.url)
        dir.listFiles { f -> f.name.startsWith(id) }?.firstOrNull()?.takeIf { it.length() > 0 }?.let {
            return toSubtitle(r, it)
        }
        val bytes = download(r.url) ?: return null
        val (name, raw) = if (isZip(bytes)) {
            pickArchiveEntry(bytes, r.episode) ?: run {
                Log.w(TAG, "${r.provider} archive has no matching episode file (episode=${r.episode ?: 0})")
                return null
            }
        } else {
            ("subtitle.${r.format.ifBlank { "srt" }}" to bytes)
        }
        val ext = extensionOf(name, raw)
        val text = decode(raw)
        if (text.isBlank()) {
            Log.w(TAG, "${r.provider} subtitle file decoded to empty text")
            return null
        }
        val file = File(dir, "$id.$ext")
        file.writeText(text, Charsets.UTF_8)
        trimCache(dir)
        return toSubtitle(r, file)
    }

    private fun toSubtitle(r: Remote, file: File): SubtitleData {
        val ext = file.extension.lowercase(Locale.ROOT)
        val providerName = if (r.provider == "subdl") "SubDL" else "Wyzie"
        return SubtitleData(
            originalName = if (r.language == "ar") "عربي" else r.language.uppercase(Locale.ROOT),
            nameSuffix = providerName,
            url = Uri.fromFile(file).toString(),
            mimeType = mimeFor(ext),
            languageCode = r.language,
            source = "api:${r.provider}",
        )
    }

    private fun download(url: String): ByteArray? {
        val request = HttpRequest.Builder().url(url).header("Accept", "*/*").build()
        client.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) {
                Log.w(TAG, "Subtitle file download returned HTTP ${resp.code}")
                return null
            }
            val body = resp.body ?: return null
            if (body.contentLength() > MAX_BYTES) return null
            val bytes = body.byteStream().use { it.readNBytesCompat(MAX_BYTES) }
            return bytes.takeIf { it.isNotEmpty() }
        }
    }

    private fun java.io.InputStream.readNBytesCompat(limit: Long): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0L
        while (true) {
            val n = read(buf)
            if (n < 0) break
            total += n
            if (total > limit) return ByteArray(0)
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    fun isZip(bytes: ByteArray): Boolean =
        bytes.size > 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()

    private val SUB_EXT = setOf("srt", "vtt", "ass", "ssa")

    /**
     * Picks the subtitle file inside a SubDL archive: the requested episode first
     * (S01E05 / E05 / - 05 / x05), else the largest subtitle file.
     */
    fun pickArchiveEntry(zip: ByteArray, episode: Int?): Pair<String, ByteArray>? {
        val entries = mutableListOf<Pair<String, ByteArray>>()
        ZipInputStream(ByteArrayInputStream(zip)).use { zin ->
            var total = 0L
            while (true) {
                val e = zin.nextEntry ?: break
                if (e.isDirectory) continue
                val name = e.name.substringAfterLast('/')
                if (name.substringAfterLast('.', "").lowercase(Locale.ROOT) !in SUB_EXT) continue
                val data = zin.readNBytesCompat(MAX_BYTES)
                total += data.size
                if (total > MAX_BYTES * 3) break
                if (data.isNotEmpty()) entries += name to data
            }
        }
        if (entries.isEmpty()) return null
        if (episode != null && episode > 0) {
            entries.firstOrNull { matchesEpisode(it.first, episode) }?.let { return it }
            if (entries.size > 1) return null // season pack without this episode: wrong file is worse than none
        }
        return entries.maxByOrNull { it.second.size }
    }

    fun matchesEpisode(name: String, episode: Int): Boolean {
        val n = name.lowercase(Locale.ROOT)
        val patterns = listOf(
            Regex("""s\d{1,2}[ ._-]?e0*$episode(?!\d)"""),
            Regex("""(?<![a-z\d])e0*$episode(?!\d)"""),
            Regex("""\d{1,2}x0*$episode(?!\d)"""),
            Regex("""(?:ep|episode|الحلقة)[ ._-]*0*$episode(?!\d)"""),
            Regex("""[ ._-]-[ ._-]0*$episode(?!\d)"""),
        )
        return patterns.any { it.containsMatchIn(n) }
    }

    /** UTF-8 (with/without BOM), UTF-16, else Windows-1256 for Arabic SRTs. */
    fun decode(raw: ByteArray): String {
        if (raw.size >= 2 && raw[0] == 0xFF.toByte() && raw[1] == 0xFE.toByte()) return String(raw, Charsets.UTF_16LE).removePrefix("\uFEFF")
        if (raw.size >= 2 && raw[0] == 0xFE.toByte() && raw[1] == 0xFF.toByte()) return String(raw, Charsets.UTF_16BE).removePrefix("\uFEFF")
        val utf8 = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return try {
            utf8.decode(ByteBuffer.wrap(raw)).toString().removePrefix("\uFEFF")
        } catch (_: CharacterCodingException) {
            String(raw, Charset.forName("windows-1256"))
        }
    }

    private fun extensionOf(name: String, raw: ByteArray): String {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (ext in SUB_EXT) return if (ext == "ssa") "ass" else ext
        val head = String(raw, 0, minOf(raw.size, 64), Charsets.ISO_8859_1)
        return when {
            head.trimStart('\uFEFF', ' ', '\n', '\r').startsWith("WEBVTT") -> "vtt"
            head.contains("[Script Info]") -> "ass"
            else -> "srt"
        }
    }

    fun mimeFor(ext: String): String = when (ext.lowercase(Locale.ROOT)) {
        "vtt" -> "text/vtt"
        "ass", "ssa" -> "text/x-ssa"
        else -> "application/x-subrip"
    }

    private fun sha1(value: String): String =
        MessageDigest.getInstance("SHA-1").digest(value.toByteArray()).joinToString("") { "%02x".format(it) }.take(24)

    private fun trimCache(dir: File) {
        val files = dir.listFiles()?.sortedByDescending { it.lastModified() } ?: return
        files.drop(60).forEach { it.delete() }
    }
}
