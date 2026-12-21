package com.apix.app.player.subtitles

import android.content.Context
import android.net.Uri
import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.regex.Pattern

object SubtitleShiftHelper {
    private const val TAG = "SubtitleShiftHelper"
    private val rawCache = ConcurrentHashMap<String, String>()

    private val client: OkHttpClient by lazy {
        com.apix.app.security.SecureNetwork.builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .build()
    }

    private val TIMESTAMP_PATTERN = Pattern.compile(
        "(\\d{1,2}:\\d{2}:\\d{2}[,\\.]\\d{3}|\\d{1,2}:\\d{2}[,\\.]\\d{3})\\s*-->\\s*(\\d{1,2}:\\d{2}:\\d{2}[,\\.]\\d{3}|\\d{1,2}:\\d{2}[,\\.]\\d{3})"
    )

    fun getShiftedSubtitleUri(
        context: Context,
        sourceUrl: String,
        headers: Map<String, String>,
        delayMs: Int
    ): Uri {
        if (delayMs == 0 || sourceUrl.isBlank()) {
            return Uri.parse(sourceUrl)
        }

        return try {
            val raw = rawCache[sourceUrl] ?: fetchSubtitleText(sourceUrl, headers)?.also {
                rawCache[sourceUrl] = it
            }

            if (raw.isNullOrBlank()) {
                return Uri.parse(sourceUrl)
            }

            val shifted = shift(raw, delayMs)
            val ext = if (sourceUrl.substringBefore('?').endsWith(".vtt", true) || raw.startsWith("WEBVTT", true)) ".vtt" else ".srt"
            val cacheFile = File(context.cacheDir, "shifted_sub_${Math.abs(sourceUrl.hashCode())}_${delayMs}$ext")
            cacheFile.writeText(shifted, Charsets.UTF_8)
            Uri.fromFile(cacheFile)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to shift subtitles: ${e.message}")
            Uri.parse(sourceUrl)
        }
    }

    private fun fetchSubtitleText(url: String, headers: Map<String, String>): String? {
        return try {
            if (url.startsWith("file://")) {
                val path = Uri.parse(url).path ?: return null
                return SubtitleText.decode(File(path).readBytes()).text
            }
            val builder = Request.Builder().url(url)
            headers.forEach { (k, v) -> builder.header(k, v) }
            client.newCall(builder.build()).execute().use { resp ->
                // Decode the bytes ourselves: body.string() assumes UTF-8 and garbles
                // Windows-1256 Arabic files.
                if (resp.isSuccessful) resp.body?.bytes()?.let { SubtitleText.decode(it).text } else null
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error fetching subtitle for shifting: ${e.message}")
            null
        }
    }

    fun shift(content: String, offsetMs: Int): String {
        val matcher = TIMESTAMP_PATTERN.matcher(content)
        val sb = StringBuffer()
        while (matcher.find()) {
            val t1 = shiftTimestamp(matcher.group(1), offsetMs)
            val t2 = shiftTimestamp(matcher.group(2), offsetMs)
            matcher.appendReplacement(sb, "$t1 --> $t2")
        }
        matcher.appendTail(sb)
        return sb.toString()
    }

    private fun shiftTimestamp(ts: String, offsetMs: Int): String {
        val sep = if (ts.contains(',')) ',' else '.'
        val parts = ts.split(sep)
        val ms = parts.getOrNull(1)?.toIntOrNull() ?: 0
        val hms = parts[0].split(':')
        val totalMs: Long = when (hms.size) {
            3 -> ((hms[0].toIntOrNull() ?: 0) * 3600L + (hms[1].toIntOrNull() ?: 0) * 60L + (hms[2].toIntOrNull() ?: 0)) * 1000L + ms
            2 -> ((hms[0].toIntOrNull() ?: 0) * 60L + (hms[1].toIntOrNull() ?: 0)) * 1000L + ms
            else -> (hms[0].toIntOrNull() ?: 0) * 1000L + ms
        }
        val shifted = (totalMs + offsetMs).coerceAtLeast(0L)
        val secTotal = shifted / 1000L
        val remMs = (shifted % 1000L).toInt()
        val h = (secTotal / 3600L).toInt()
        val m = ((secTotal % 3600L) / 60L).toInt()
        val s = (secTotal % 60L).toInt()
        return if (hms.size == 2 && h == 0) {
            String.format(java.util.Locale.US, "%02d:%02d%c%03d", m, s, sep, remMs)
        } else {
            String.format(java.util.Locale.US, "%02d:%02d:%02d%c%03d", h, m, s, sep, remMs)
        }
    }
}
