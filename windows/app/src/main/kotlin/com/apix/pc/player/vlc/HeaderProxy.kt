package com.apix.pc.player.vlc

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * libVLC 3 can only send User-Agent and Referer. Android's player sends every header the
 * panel configures (Origin, Cookie, custom headers) and plays HLS playlists served as
 * `.txt`. This loopback proxy gives VLC the same behaviour: it fetches each request with the
 * stream's full header set, labels playlists as HLS and rewrites every playlist URI so the
 * child playlists, keys and segments go through the proxy too.
 *
 * Bound to 127.0.0.1 only, every session is an unguessable token; nothing is persisted.
 */
object HeaderProxy {
    private val sessions = ConcurrentHashMap<String, Map<String, String>>()
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()
    @Volatile private var server: HttpServer? = null

    private fun port(): Int {
        server?.let { return it.address.port }
        synchronized(this) {
            server?.let { return it.address.port }
            val s = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 64)
            s.executor = Executors.newCachedThreadPool { r -> Thread(r, "apix-proxy").apply { isDaemon = true } }
            s.createContext("/p") { ex -> runCatching { handle(ex) }.onFailure { runCatching { ex.sendResponseHeaders(502, -1); ex.close() } } }
            s.start()
            server = s
            return s.address.port
        }
    }

    /** Starts a session for one playback and returns the URL VLC should open. */
    fun open(url: String, headers: Map<String, String>): String {
        val token = UUID.randomUUID().toString().replace("-", "")
        sessions[token] = headers
        return wrap(token, url)
    }

    fun close(playbackUrl: String?) {
        val token = playbackUrl?.substringAfter("/p/", "")?.substringBefore('?').orEmpty()
        if (token.isNotEmpty()) sessions.remove(token)
    }

    private fun wrap(token: String, target: String): String {
        val enc = Base64.getUrlEncoder().withoutPadding().encodeToString(target.toByteArray())
        return "http://127.0.0.1:${port()}/p/$token?u=$enc"
    }

    private fun handle(ex: HttpExchange) {
        val path = ex.requestURI.path
        val token = path.removePrefix("/p/").substringBefore('/')
        val headers = sessions[token]
        val raw = ex.requestURI.rawQuery?.split('&')?.firstOrNull { it.startsWith("u=") }?.removePrefix("u=")
        if (headers == null || raw == null) { ex.sendResponseHeaders(404, -1); ex.close(); return }
        val target = String(Base64.getUrlDecoder().decode(URLDecoder.decode(raw, "UTF-8")))
        val req = Request.Builder().url(target).apply {
            headers.forEach { (k, v) -> header(k, v) }
            ex.requestHeaders.getFirst("Range")?.let { header("Range", it) }
        }.build()
        client.newCall(req).execute().use { resp ->
            val body = resp.body
            val ctype = resp.header("Content-Type").orEmpty()
            val lower = target.substringBefore('?').lowercase()
            val maybePlaylist = ctype.contains("mpegurl", true) || lower.endsWith(".m3u8") || lower.endsWith(".txt") ||
                lower.endsWith(".m3u") || ctype.startsWith("text/", true) || ctype.contains("json", true)
            if (maybePlaylist && body != null && (body.contentLength() in 0..5_000_000 || body.contentLength() == -1L)) {
                val bytes = body.bytes()
                val text = runCatching { String(bytes, Charsets.UTF_8) }.getOrDefault("")
                if (text.trimStart('\uFEFF', ' ', '\n', '\r').startsWith("#EXTM3U")) {
                    val finalUrl = resp.request.url.toString()
                    val out = rewrite(token, finalUrl, text).toByteArray()
                    ex.responseHeaders.add("Content-Type", "application/vnd.apple.mpegurl")
                    ex.sendResponseHeaders(resp.code, out.size.toLong())
                    ex.responseBody.use { it.write(out) }
                    return
                }
                ex.responseHeaders.add("Content-Type", ctype.ifBlank { "application/octet-stream" })
                ex.sendResponseHeaders(resp.code, if (bytes.isEmpty()) -1 else bytes.size.toLong())
                if (bytes.isNotEmpty()) ex.responseBody.use { it.write(bytes) } else ex.close()
                return
            }
            if (ctype.isNotBlank()) ex.responseHeaders.add("Content-Type", ctype)
            resp.header("Content-Range")?.let { ex.responseHeaders.add("Content-Range", it) }
            resp.header("Accept-Ranges")?.let { ex.responseHeaders.add("Accept-Ranges", it) }
            val len = body?.contentLength() ?: -1L
            ex.sendResponseHeaders(resp.code, if (len >= 0) len else 0)
            ex.responseBody.use { os -> body?.byteStream()?.use { it.copyTo(os, 64 * 1024) } }
        }
    }

    private val uriAttr = Regex("""URI="([^"]+)"""")

    internal fun rewrite(token: String, base: String, playlist: String): String {
        val baseUri = URI(base)
        fun abs(u: String): String = runCatching { baseUri.resolve(u.trim()).toString() }.getOrDefault(u)
        return playlist.lineSequence().joinToString("\n") { line ->
            val t = line.trim()
            when {
                t.isEmpty() -> line
                t.startsWith("#") -> uriAttr.replace(line) { m -> "URI=\"${wrap(token, abs(m.groupValues[1]))}\"" }
                else -> wrap(token, abs(t))
            }
        }
    }

    @Suppress("unused")
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
}
