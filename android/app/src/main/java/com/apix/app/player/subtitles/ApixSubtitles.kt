package com.apix.app.player.subtitles

import android.content.Context
import android.net.Uri
import com.apix.app.data.PlayerConfig
import com.apix.app.data.SubtitleTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/** Downloads a subtitle, converts Windows-1256 / UTF-16 / UTF-8 to clean UTF-8 and caches it locally. */
object ApixSubtitles {

    fun sortArabicFirst(list: List<SubtitleTrack>): List<SubtitleTrack> =
        list.sortedByDescending { it.language.startsWith("ar", true) || it.label.contains("عرب") || it.label.contains("arab", true) }

    suspend fun decodeToUtf8File(ctx: Context, url: String, cfg: PlayerConfig?, headers: Map<String, String> = emptyMap()): String? = withContext(Dispatchers.IO) {
        try {
            val bytes = if (url.startsWith("http")) {
                val c = com.apix.app.security.SecureNetwork.open(URL(url)) as HttpURLConnection
                c.connectTimeout = 10000; c.readTimeout = 15000
                cfg?.headers?.userAgent?.let { c.setRequestProperty("User-Agent", it) }
                cfg?.headers?.referer?.let { c.setRequestProperty("Referer", it) }
                cfg?.customHeaders?.forEach { (key, value) -> c.setRequestProperty(key, value) }
                headers.forEach { (key, value) -> c.setRequestProperty(key, value) }
                try { c.inputStream.use { it.readBytes() } } finally { c.disconnect() }
            } else File(Uri.parse(url).path ?: url).readBytes()
            val text = decode(bytes)
            val isSrt = !text.trimStart().startsWith("WEBVTT")
            val out = File(ctx.cacheDir, "sub_${url.hashCode()}.${if (isSrt) "srt" else "vtt"}")
            out.writeText(text, Charsets.UTF_8)
            Uri.fromFile(out).toString()
        } catch (_: Throwable) { null }
    }

    fun decode(b: ByteArray): String {
        if (b.size >= 3 && b[0] == 0xEF.toByte() && b[1] == 0xBB.toByte() && b[2] == 0xBF.toByte())
            return String(b, 3, b.size - 3, Charsets.UTF_8)
        if (b.size >= 2 && b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte()) return String(b, Charsets.UTF_16LE).trimStart('\uFEFF')
        if (b.size >= 2 && b[0] == 0xFE.toByte() && b[1] == 0xFF.toByte()) return String(b, Charsets.UTF_16BE).trimStart('\uFEFF')
        return try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(b)).toString()
        } catch (_: CharacterCodingException) {
            String(b, Charset.forName("windows-1256"))
        }
    }
}
