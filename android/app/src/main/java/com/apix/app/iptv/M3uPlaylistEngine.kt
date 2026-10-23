package com.apix.app.iptv

import android.content.Context
import android.content.Intent
import com.apix.app.ComposeActivity
import com.apix.app.StreamConfig
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import java.util.regex.Pattern
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

data class M3uItem(
    val name: String,
    val url: String,
    val group: String = "عام",
    val logo: String? = null,
    val id: String? = null
)

object M3uPlaylistEngine {

    @Volatile
    var items: List<M3uItem> = emptyList()
        private set

    @Volatile
    var playlistTitle: String = "قائمتي"
        private set

    /** Normalizes user input (code or URL) into a fetchable URL */
    fun normalizeUrl(input: String): String {
        val trimmed = input.trim()
        // If pure digits, treat as fgcode.org shortcut
        if (trimmed.matches(Regex("^\\d{4,8}$"))) {
            return "http://fgcode.org/$trimmed"
        }
        if (!trimmed.startsWith("http://", ignoreCase = true) && !trimmed.startsWith("https://", ignoreCase = true)) {
            return "http://$trimmed"
        }
        return trimmed
    }

    /** Creates a tolerant OkHttpClient supporting self-signed and legacy SSL */
    private fun createTolerantClient(): OkHttpClient {
        val trustAll = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
        }

        val sslContext = SSLContext.getInstance("TLS").apply {
            init(null, arrayOf<TrustManager>(trustAll), SecureRandom())
        }

        return OkHttpClient.Builder()
            .sslSocketFactory(sslContext.socketFactory, trustAll)
            .hostnameVerifier { _, _ -> true }
            .followRedirects(true)
            .followSslRedirects(true)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .build()
    }

    /** Fetches and parses playlist asynchronously */
    suspend fun loadPlaylist(context: Context, title: String, inputUrlOrCode: String): Result<List<M3uItem>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = normalizeUrl(inputUrlOrCode)
                val client = createTolerantClient()
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) APiX/2026")
                    .build()

                val response = client.newCall(request).execute()
                if (!response.isSuccessful) {
                    throw Exception("HTTP " + response.code + ": تعذر الاتصال بمزود القائمة")
                }

                val body = response.body?.string() ?: throw Exception("محتوى القائمة فارغ")
                val parsed = parseM3u(body)
                if (parsed.isEmpty()) {
                    throw Exception("لم يتم العثور على قنوات صالحة في الرابط")
                }

                items = parsed
                playlistTitle = if (title.isNotBlank()) title else "قائمة M3U"
                parsed
            }
        }

    /** Parses M3U / EXTINF text into M3uItem models */
    fun parseM3u(content: String): List<M3uItem> {
        val result = mutableListOf<M3uItem>()
        val lines = content.lines()

        var currentName = ""
        var currentGroup = "عام"
        var currentLogo: String? = null
        var currentId: String? = null

        val namePattern = Pattern.compile(",(.+)$")
        val groupPattern = Pattern.compile("group-title=\"([^\"]+)\"")
        val logoPattern = Pattern.compile("tvg-logo=\"([^\"]+)\"")
        val idPattern = Pattern.compile("tvg-id=\"([^\"]+)\"")

        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue

            if (trimmed.startsWith("#EXTINF", ignoreCase = true)) {
                val groupMatcher = groupPattern.matcher(trimmed)
                currentGroup = if (groupMatcher.find()) groupMatcher.group(1) ?: "عام" else "عام"

                val logoMatcher = logoPattern.matcher(trimmed)
                currentLogo = if (logoMatcher.find()) logoMatcher.group(1) else null

                val idMatcher = idPattern.matcher(trimmed)
                currentId = if (idMatcher.find()) idMatcher.group(1) else null

                val nameMatcher = namePattern.matcher(trimmed)
                currentName = if (nameMatcher.find()) nameMatcher.group(1)?.trim() ?: "قناة" else "قناة"
            } else if (!trimmed.startsWith("#")) {
                if (currentName.isNotEmpty()) {
                    result.add(
                        M3uItem(
                            name = currentName,
                            url = trimmed,
                            group = currentGroup,
                            logo = currentLogo,
                            id = currentId
                        )
                    )
                    currentName = ""
                    currentGroup = "عام"
                    currentLogo = null
                    currentId = null
                }
            }
        }
        return result
    }

    /** Launch stream directly in ComposeActivity */
    
    /** Synchronous helper for Java callers */
    @JvmStatic
    fun loadPlaylistBlocking(context: Context, title: String, inputUrlOrCode: String): Boolean {
        return try {
            val url = normalizeUrl(inputUrlOrCode)
            val client = createTolerantClient()
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) APiX/2026")
                .build()

            val response = client.newCall(request).execute()
            if (!response.isSuccessful) return false
            val body = response.body?.string() ?: return false
            val parsed = parseM3u(body)
            if (parsed.isEmpty()) return false

            items = parsed
            playlistTitle = if (title.isNotBlank()) title else "قائمة M3U"
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun playItem(context: Context, item: M3uItem) {
        val config = StreamConfig().apply {
            url = item.url
            title = item.name
            actionType = "native"
        }
        val json = Gson().toJson(config)
        val intent = Intent(context, ComposeActivity::class.java).apply {
            putExtra("streamConfig", json)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
