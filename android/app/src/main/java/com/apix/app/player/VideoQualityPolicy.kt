package com.apix.app.player

import android.app.ActivityManager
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
 *  - [supports4K] checks once whether this device has a hardware video decoder that can
 *    play 3840x2160. Devices without one never get 4K picked automatically (Auto stops at
 *    1080p), but the user can still pick 4K by hand; the quality list then shows a warning.
 *  - [autoCapHeight] combines that limit with a rough estimate of the current connection.
 *  - [probeFrameRate] reads the HLS manifest of a quality and reports its FPS only.
 */
object VideoQualityPolicy {
    private const val TAG = "VideoQualityPolicy"

    @Volatile private var cached4K: Boolean? = null

    /** Last computed value; true until the first check so nothing is capped by mistake. */
    val lastKnown4K: Boolean get() = cached4K ?: true

    fun supports4K(context: Context): Boolean {
        cached4K?.let { return it }
        val result = runCatching { detect4K(context.applicationContext) }.getOrElse {
            Log.w(TAG, "4K capability check failed", it)
            true
        }
        cached4K = result
        Log.i(TAG, "Device 4K hardware decode: $result")
        return result
    }

    private fun detect4K(context: Context): Boolean {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        if (am?.isLowRamDevice == true) return false
        val types = setOf("video/avc", "video/hevc", "video/x-vnd.on2.vp9", "video/av01")
        val list = MediaCodecList(MediaCodecList.REGULAR_CODECS)
        for (info in list.codecInfos) {
            if (info.isEncoder) continue
            val name = info.name.lowercase(Locale.ROOT)
            val software = name.startsWith("omx.google.") || name.startsWith("c2.android.") ||
                name.contains(".sw.") || name.contains("ffmpeg") ||
                (Build.VERSION.SDK_INT >= 29 && info.isSoftwareOnly)
            if (software) continue
            for (type in info.supportedTypes) {
                if (type.lowercase(Locale.ROOT) !in types) continue
                val video = runCatching { info.getCapabilitiesForType(type).videoCapabilities }.getOrNull() ?: continue
                val ok = runCatching { video.areSizeAndRateSupported(3840, 2160, 24.0) }.getOrDefault(false) ||
                    runCatching { video.areSizeAndRateSupported(2160, 3840, 24.0) }.getOrDefault(false)
                if (ok) return true
            }
        }
        return false
    }

    /** Highest height Auto may reach on this device. */
    fun deviceCapHeight(context: Context): Int = if (supports4K(context)) 2160 else 1080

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
        return explicit.firstOrNull { it.quality <= cap } ?: explicit.lastOrNull() ?: qualities.first()
    }

    /** Index into [qualities] that Auto would play. */
    fun pickAutoIndex(context: Context?, qualities: List<VideoQuality>): Int {
        val pick = pickAuto(context, qualities) ?: return 0
        return qualities.indexOf(pick).coerceAtLeast(0)
    }

    fun is4K(height: Int, label: String = ""): Boolean =
        height >= 2000 || label.contains("4K", ignoreCase = true) || label.contains("2160")

    /** Just "تلقائي": the cap (1080p / 4K) still applies, it is simply not spelled out. */
    @Suppress("UNUSED_PARAMETER")
    fun autoLabel(context: Context): String = "تلقائي"

    /** Arabic only: a Latin "4K" inside RTL text was reordered and came out scrambled. */
    const val WARNING_4K = "جهازك لا يدعم فور كي ستواجه تقطعات في المشاهدة"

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
