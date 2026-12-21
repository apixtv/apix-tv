package com.apix.app.player.subtitles

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import java.io.ByteArrayOutputStream
import java.util.Collections
import java.util.LinkedHashMap

/**
 * Subtitle sidecar source: reads the whole file through the normal (header-aware) data
 * source, converts it to UTF-8 with [SubtitleText] and hands Media3 the clean bytes.
 * The subtitle URL itself is unchanged, so provider headers keep working.
 */
@OptIn(UnstableApi::class)
class Utf8SubtitleDataSource(
    private val upstream: DataSource,
    private val language: String?,
) : DataSource {
    private var data: ByteArray = ByteArray(0)
    private var readPosition = 0
    private var uri: Uri? = null

    override fun addTransferListener(transferListener: TransferListener) = upstream.addTransferListener(transferListener)

    override fun open(dataSpec: DataSpec): Long {
        uri = dataSpec.uri
        val key = dataSpec.uri.toString()
        val bytes = SubtitleTextCache.get(key) ?: run {
            val raw = ByteArrayOutputStream()
            try {
                upstream.open(dataSpec.buildUpon().setPosition(0).setLength(C.LENGTH_UNSET.toLong()).build())
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = upstream.read(buf, 0, buf.size)
                    if (n == C.RESULT_END_OF_INPUT) break
                    raw.write(buf, 0, n)
                }
            } finally { runCatching { upstream.close() } }
            SubtitleText.decode(raw.toByteArray(), language).text.toByteArray(Charsets.UTF_8)
                .also { SubtitleTextCache.put(key, it) }
        }
        data = bytes
        readPosition = dataSpec.position.toInt().coerceIn(0, bytes.size)
        return (bytes.size - readPosition).toLong()
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        val left = data.size - readPosition
        if (left <= 0) return C.RESULT_END_OF_INPUT
        val n = minOf(left, length)
        System.arraycopy(data, readPosition, buffer, offset, n)
        readPosition += n
        return n
    }

    override fun getUri(): Uri? = uri

    override fun close() { readPosition = 0 }

    class Factory(private val upstream: DataSource.Factory, private val language: String?) : DataSource.Factory {
        override fun createDataSource(): DataSource = Utf8SubtitleDataSource(upstream.createDataSource(), language)
    }
}

/** Small in-memory cache of converted subtitle files (keyed by URL). */
object SubtitleTextCache {
    private val map = Collections.synchronizedMap(object : LinkedHashMap<String, ByteArray>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ByteArray>?) = size > 12
    })
    fun get(key: String): ByteArray? = map[key]
    fun put(key: String, value: ByteArray) { map[key] = value }
}
