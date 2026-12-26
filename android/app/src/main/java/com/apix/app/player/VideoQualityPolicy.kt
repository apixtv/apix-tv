package com.apix.app.player

import android.content.Context
import android.media.MediaCodecList
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.util.Log
import com.apix.app.data.VideoQuality
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Device + network aware "تلقائي" quality rules.
 *
 *  - Each high tier (4K = 2160p, 2K = 1440p) gets a real capability verdict for THIS device,
 *    checked once and stored on the device ([supportsTier]):
 *      1. the hardware decoders' own performance data (Android 10+ performance points, or the
 *         measured "achievable frame rates" on older Android) must reach 24 fps at that size;
 *      2. while a 2K/4K picture plays, the player measures dropped frames ([PlaybackJudge]):
 *         a device that drops many frames is marked "unsupported" for that tier for good,
 *         a device that plays it smoothly for 20 s is marked "confirmed".
 *    A tier that is not supported is locked: Auto never reaches it and the quality lists show
 *    a lock with "جهازك لا يدعم هذه الدقة".
 *  - [autoCapHeight] combines that limit with a rough estimate of the current connection.
 *  - [probeFrameRate] reads the HLS manifest of a quality and reports its FPS only.
 */
object VideoQualityPolicy {
    private const val TAG = "VideoQualityPolicy"

    enum class Tier(val width: Int, val height: Int, val key: String, val label: String) {
        UHD(3840, 2160, "uhd", "4K"),
        QHD(2560, 1440, "qhd", "2K"),
    }

    /** Where a stored verdict came from. "played*" verdicts override the decoder check. */
    private enum class Source { PROBE, PLAYED_OK, PLAYED_DROPS }

    private const val PREFS = "apix_video_caps_v3"
    private val verdicts = ConcurrentHashMap<Tier, Boolean>()

    /** Last known 4K verdict without touching the disk; true only once checked and supported. */
    val lastKnown4K: Boolean get() = verdicts[Tier.UHD] ?: false

    fun supports4K(context: Context): Boolean = supportsTier(context, Tier.UHD)
    fun supports2K(context: Context): Boolean = supportsTier(context, Tier.QHD)

    /** Real check for one tier; computed once per device, then read from storage. */
    fun supportsTier(context: Context, tier: Tier): Boolean {
        verdicts[tier]?.let { return it }
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val stored = prefs.getString("${tier.key}_src", null)
        // A decoder-check verdict is redone after a system update; a verdict from real
        // playback (smooth or dropping frames) is kept.
        val sameSystem = prefs.getString("fingerprint", null) == Build.FINGERPRINT
        if (stored != null && prefs.contains(tier.key) && (sameSystem || stored != Source.PROBE.name)) {
            val v = prefs.getBoolean(tier.key, false)
            verdicts[tier] = v
            return v
        }
        val result = runCatching { decoderHandles(tier) }.getOrElse {
            Log.w(TAG, "${tier.label} capability check failed", it); false
        }
        // A decoder that really handles 4K also handles 2K (some vendors list only 4K data).
        val final = if (tier == Tier.QHD && !result) runCatching { decoderHandles(Tier.UHD) }.getOrDefault(false) else result
        store(context, tier, final, Source.PROBE)
        Log.i(TAG, "Device ${tier.label} decode check: $final (model=${Build.MODEL})")
        return final
    }

    private fun store(context: Context, tier: Tier, supported: Boolean, source: Source) {
        verdicts[tier] = supported
        runCatching {
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(tier.key, supported).putString("${tier.key}_src", source.name)
                .putString("fingerprint", Build.FINGERPRINT).apply()
        }
        if (supported && tier == Tier.UHD && source == Source.PLAYED_OK) {
            verdicts[Tier.QHD] = true
            runCatching {
                context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .putBoolean(Tier.QHD.key, true).putString("${Tier.QHD.key}_src", source.name).apply()
            }
        }
        if (!supported && tier == Tier.QHD) {
            verdicts[Tier.UHD] = false
            runCatching {
                context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .putBoolean(Tier.UHD.key, false).putString("${Tier.UHD.key}_src", source.name).apply()
            }
        }
    }

    /** Kept for callers that used to confirm 4K from the picture size alone (now a no-op). */
    @Suppress("UNUSED_PARAMETER")
    fun confirm4KPlayback(context: Context) = Unit

    private val MIMES = listOf("video/hevc", "video/avc", "video/x-vnd.on2.vp9", "video/av01")

    /**
     * True when at least one hardware decoder says it can decode [tier] at >= 24 fps, using the
     * device's own performance data, not only "the size is accepted".
     */
    private fun decoderHandles(tier: Tier): Boolean {
        val list = MediaCodecList(MediaCodecList.REGULAR_CODECS)
        for (info in list.codecInfos) {
            if (info.isEncoder) continue
            val name = info.name.lowercase(Locale.ROOT)
            val software = name.startsWith("omx.google.") || name.startsWith("c2.android.") ||
                name.contains("ffmpeg") || name.contains(".sw.") ||
                (Build.VERSION.SDK_INT >= 29 && (info.isSoftwareOnly || !info.isHardwareAccelerated))
            if (software) continue
            for (type in info.supportedTypes) {
                if (type.lowercase(Locale.ROOT) !in MIMES) continue
                val video = runCatching { info.getCapabilitiesForType(type).videoCapabilities }.getOrNull() ?: continue
                if (decoderReaches(video, tier.width, tier.height)) {
                    Log.i(TAG, "${tier.label} ok: decoder=${info.name} type=$type")
                    return true
                }
            }
        }
        return false
    }

    private fun decoderReaches(video: android.media.MediaCodecInfo.VideoCapabilities, w: Int, h: Int): Boolean {
        val sizeOk = runCatching { video.isSizeSupported(w, h) }.getOrDefault(false)
        if (!sizeOk) return false
        // Android 10+: the vendor's guaranteed performance points.
        if (Build.VERSION.SDK_INT >= 29) {
            val points = runCatching { video.supportedPerformancePoints }.getOrNull()
            if (!points.isNullOrEmpty()) {
                val need = android.media.MediaCodecInfo.VideoCapabilities.PerformancePoint(w, h, 24)
                return points.any { it.covers(need) }
            }
        }
        // Android 6+: frame rates measured on this device model (null when the vendor gave none).
        val measured = runCatching { video.getAchievableFrameRatesFor(w, h) }.getOrNull()
        if (measured != null) return measured.upper >= 23.5
        // No performance data at all: the decoder must at least accept the size at 24 fps.
        return runCatching { video.areSizeAndRateSupported(w, h, 24.0) }.getOrDefault(false)
    }

    /** Tier a picture/quality belongs to, or null for 1080p and below. */
    fun tierOf(height: Int, label: String = ""): Tier? = when {
        height >= 2000 || label.contains("4K", true) || label.contains("2160") || label.contains("UHD", true) -> Tier.UHD
        height >= 1300 || label.contains("2K", true) || label.contains("1440") || label.contains("QHD", true) -> Tier.QHD
        else -> null
    }

    /** True when this quality is above what the device can play (shown locked, never auto-picked). */
    fun isLocked(context: Context, height: Int, label: String = ""): Boolean =
        tierOf(height, label)?.let { !supportsTier(context, it) } ?: false

    /** Short note shown under a 2K/4K row: locked or supported on this device. */
    fun tierNote(context: Context, height: Int, label: String = ""): String? {
        val tier = tierOf(height, label) ?: return null
        return if (supportsTier(context, tier)) SUPPORTED_NOTE else LOCKED_NOTE
    }

    const val LOCKED_NOTE = "جهازك لا يدعم هذه الدقة"
    const val SUPPORTED_NOTE = "جهازك يدعم هذه الدقة"

    /** Highest height Auto may reach on this device. */
    fun deviceCapHeight(context: Context): Int = when {
        supportsTier(context, Tier.UHD) -> 2160
        supportsTier(context, Tier.QHD) -> 1440
        else -> 1080
    }

    /** Width that goes with [deviceCapHeight] (for the track selector's max video size). */
    fun deviceCapSize(context: Context): Pair<Int, Int> = when (deviceCapHeight(context)) {
        2160 -> 3840 to 2160
        1440 -> 2560 to 1440
        else -> 1920 to 1080
    }

    /** Max size from the verdicts already computed this session (no disk / codec access). */
    fun cachedCapSize(): Pair<Int, Int> = when {
        verdicts[Tier.UHD] == true -> 3840 to 2160
        verdicts[Tier.QHD] == true -> 2560 to 1440
        else -> 1920 to 1080
    }

    /**
     * Live verdict from real playback. Feed it the decoder counters every ~2 s while a 2K/4K
     * picture plays; it returns the tier that was just found unsupported (once), so the player
     * can step down at once.
     */
    class PlaybackJudge(private val context: Context) {
        private var tier: Tier? = null
        private var startRendered = -1L
        private var startDropped = 0L
        private var watchedMs = 0L

        fun reset() { tier = null; startRendered = -1L; startDropped = 0L; watchedMs = 0L }

        /** @return the tier to lock now, or null. */
        fun sample(height: Int, rendered: Long, dropped: Long, stepMs: Long, smoothPlaying: Boolean): Tier? {
            val t = VideoQualityPolicy.tierOf(height)
            if (t != tier) { reset(); tier = t }
            if (t == null || !smoothPlaying) return null
            if (startRendered < 0 || rendered < startRendered || dropped < startDropped) {
                startRendered = rendered; startDropped = dropped; watchedMs = 0L; return null
            }
            watchedMs += stepMs
            val r = rendered - startRendered
            val d = dropped - startDropped
            val total = r + d
            if (watchedMs >= 8_000L && d >= 40 && total > 0 && d.toDouble() / total >= 0.15) {
                Log.w(TAG, "${t.label} dropped $d of $total frames in ${watchedMs}ms → locked on this device")
                VideoQualityPolicy.store(context, t, false, Source.PLAYED_DROPS)
                reset()
                return t
            }
            if (watchedMs >= 20_000L && total > 0 && d.toDouble() / total < 0.03) {
                VideoQualityPolicy.store(context, t, true, Source.PLAYED_OK)
                // keep watching: a later heavy scene can still lock it
                startRendered = rendered; startDropped = dropped; watchedMs = 0L
            }
            return null
        }
    }

    /** Rough cap from the connection's estimated downstream bandwidth. */
    fun networkCapHeight(context: Context): Int {
        val kbps = runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val caps = cm.getNetworkCapabilities(cm.activeNetwork)
            caps?.linkDownstreamBandwidthKbps ?: 0
        }.getOrDefault(0)
        return when {
            kbps <= 0 -> 2160 // unknown: let the device cap decide
            kbps >= 25_000 -> 2160
            kbps >= 8_000 -> 1080
            kbps >= 4_000 -> 720
            kbps >= 1_500 -> 480
            else -> 360
        }
    }

    fun autoCapHeight(context: Context): Int = minOf(deviceCapHeight(context), networkCapHeight(context))

    /**
     * Picks the variant Auto starts with. An adaptive (quality 0) stream is preferred because
     * the player then switches by itself (capped by the track selector); otherwise the best
     * fixed quality that fits the device and the connection.
     */
    fun pickAuto(context: Context?, qualities: List<VideoQuality>): VideoQuality? {
        if (qualities.isEmpty()) return null
        qualities.firstOrNull { it.quality <= 0 }?.let { return it }
        val cap = if (context != null) autoCapHeight(context) else 2160
        val explicit = qualities.filter { it.quality > 0 }.sortedByDescending { it.quality }
        val allowed = if (context != null) explicit.filter { !isLocked(context, it.quality, it.name) } else explicit
        return allowed.firstOrNull { it.quality <= cap } ?: allowed.lastOrNull() ?: explicit.lastOrNull() ?: qualities.first()
    }

    /** Index into [qualities] that Auto would play. */
    fun pickAutoIndex(context: Context?, qualities: List<VideoQuality>): Int {
        val pick = pickAuto(context, qualities) ?: return 0
        return qualities.indexOf(pick).coerceAtLeast(0)
    }

    fun is4K(height: Int, label: String = ""): Boolean = tierOf(height, label) == Tier.UHD

    /** Just "تلقائي": the cap (1080p / 4K) still applies, it is simply not spelled out. */
    @Suppress("UNUSED_PARAMETER")
    fun autoLabel(context: Context): String = "تلقائي"

    /** Kept for old callers; the lists now show [LOCKED_NOTE] with a lock instead. */
    const val WARNING_4K = LOCKED_NOTE

    // ------------------------------------------------------------------ FPS probe

    private val fpsCache = ConcurrentHashMap<String, Float>()
    private val client by lazy {
        com.apix.app.security.SecureNetwork.builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .followRedirects(true).followSslRedirects(true)
            .build()
    }

    /**
     * Frame rate of one quality, read from its HLS manifest (FRAME-RATE attribute).
     * Returns null for progressive files or manifests that do not declare it.
     */
    fun probeFrameRate(url: String, headers: Map<String, String>, height: Int): Float? {
        val key = "$height|$url"
        fpsCache[key]?.let { return it.takeIf { v -> v > 0f } }
        val result = runCatching {
            val builder = okhttp3.Request.Builder().url(url)
            headers.forEach { (k, v) -> if (k.isNotBlank() && v.isNotBlank()) builder.header(k, v) }
            if (headers.keys.none { it.equals("User-Agent", true) }) builder.header("User-Agent", DEFAULT_UA)
            client.newCall(builder.build()).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val body = response.body ?: return@use null
                val text = body.source().let { src ->
                    src.request(65_536)
                    src.buffer.clone().readUtf8()
                }
                if (!text.contains("#EXTM3U")) return@use null
                frameRateFromManifest(text, height)
            }
        }.getOrNull()
        fpsCache[key] = result ?: 0f
        return result
    }

    fun frameRateFromManifest(text: String, height: Int): Float? {
        val rows = text.lines().filter { it.startsWith("#EXT-X-STREAM-INF", ignoreCase = true) }
        if (rows.isEmpty()) return null
        fun attr(row: String, name: String) = Regex("""(?i)$name=([^,]+)""").find(row)?.groupValues?.get(1)?.trim('"')
        val parsed = rows.map { row ->
            val h = attr(row, "RESOLUTION")?.substringAfter('x')?.toIntOrNull() ?: 0
            val fps = attr(row, "FRAME-RATE")?.toFloatOrNull() ?: 0f
            h to fps
        }
        val exact = if (height > 0) parsed.filter { it.first == height && it.second > 0f } else emptyList()
        val best = exact.maxByOrNull { it.second } ?: parsed.filter { it.second > 0f }.maxByOrNull { it.first }
        return best?.second?.takeIf { it > 0f }
    }

    fun formatFps(fps: Float?): String? {
        if (fps == null || fps <= 0f) return null
        val rounded = if (kotlin.math.abs(fps - Math.round(fps)) < 0.05f) Math.round(fps).toString()
        else String.format(Locale.US, "%.2f", fps).trimEnd('0').trimEnd('.')
        return "$rounded FPS"
    }

    private const val DEFAULT_UA =
        "Mozilla/5.0 (Linux; Android 12; Pixel 6) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
}
