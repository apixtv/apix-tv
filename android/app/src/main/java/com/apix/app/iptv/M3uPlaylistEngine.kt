package com.apix.app.iptv

import android.content.Context
import android.content.Intent
import com.apix.app.ComposeActivity
import com.apix.app.IptvCredStore
import com.apix.app.StreamConfig
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

object M3uPlaylistEngine {
    private val client = com.apix.app.security.SecureNetwork.builder().followRedirects(true).followSslRedirects(true)
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS)
        .callTimeout(40, TimeUnit.SECONDS).build()
    private val storeLock = Any()
    private val gson = Gson()
    @Volatile var items: List<M3uItem> = emptyList()
        private set
    @Volatile var playlistTitle: String = "قائمتي"
        private set

    fun normalizeUrl(input: String): String {
        val value = input.trim()
        require(value.isNotBlank()) { "أدخل الرابط أو الكود" }
        if (value.matches(Regex("^\\d{4,8}$"))) return "http://fgcode.org/$value"
        return if (value.startsWith("http://", true) || value.startsWith("https://", true)) value else "http://$value"
    }

    fun parseM3u(content: String): List<M3uItem> = M3uParser.parse(content)

    private suspend fun fetch(url: String): String = suspendCancellableCoroutine { continuation ->
        val call = client.newCall(Request.Builder().url(url)
            .header("User-Agent", "APiX/2026").build())
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resumeWithException(IOException("تعذر الاتصال بمزود القائمة"))
            }
            override fun onResponse(call: Call, response: Response) {
                response.use {
                    try {
                        check(it.isSuccessful) { "HTTP ${it.code}: تعذر جلب القائمة" }
                        val text = it.body?.string() ?: throw IOException("محتوى القائمة فارغ")
                        if (continuation.isActive) continuation.resume(text)
                    } catch (e: Exception) {
                        if (continuation.isActive) continuation.resumeWithException(e)
                    }
                }
            }
        })
    }

    suspend fun loadPlaylist(context: Context, title: String, inputUrlOrCode: String): Result<List<M3uItem>> =
        withContext(Dispatchers.IO) {
            try {
                val url = normalizeUrl(inputUrlOrCode)
                val parsed = parseM3u(fetch(url))
                currentCoroutineContext().ensureActive()
                require(parsed.isNotEmpty()) { "لم يتم العثور على قنوات صالحة في القائمة" }
                val playlist = M3uPlaylist(M3uLiveSource.identity(url), title.trim().ifBlank { "قائمة M3U" }, parsed)
                val jobContext = currentCoroutineContext()
                synchronized(storeLock) {
                    jobContext.ensureActive()
                    val saved = readPlaylists(context).filterNot { it.key == playlist.key } + playlist
                    val rawJson = gson.toJson(saved)
                    val encrypted = runCatching { IptvCredStore.encrypt(rawJson) }.getOrNull()
                    val toStore = if (encrypted != null && encrypted.startsWith("v1:")) encrypted else rawJson
                    jobContext.ensureActive()
                    val prefs = context.getSharedPreferences("m3u_prefs", Context.MODE_PRIVATE)
                    check(prefs.edit().putString("playlists", toStore).putString("active_live_source_id", playlist.key).commit()) { "تعذر حفظ القائمة" }
                    items = parsed
                    playlistTitle = playlist.title
                }
                Result.success(parsed)
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) {
                Result.failure(IllegalStateException(when {
                    e.message?.startsWith("HTTP ") == true -> e.message
                    e.message in listOf("لم يتم العثور على قنوات صالحة في القائمة", "تعذر حفظ القائمة بأمان", "تعذر حفظ القائمة") -> e.message
                    else -> "تعذر تحميل القائمة؛ تحقق من الرابط أو الكود والاتصال"
                }))
            }
        }

    fun readPlaylists(context: Context): List<M3uPlaylist> = synchronized(storeLock) {
        val stored = context.getSharedPreferences("m3u_prefs", Context.MODE_PRIVATE).getString("playlists", null)
            ?: return@synchronized emptyList()
        val text = if (stored.startsWith("v1:")) {
            runCatching { IptvCredStore.decrypt(stored) }.getOrNull() ?: stored
        } else {
            stored
        }
        try {
            val type = object : TypeToken<List<M3uPlaylist>>() {}.type
            gson.fromJson<List<M3uPlaylist>>(text, type) ?: emptyList()
        } catch (_: Exception) { emptyList() }
    }

    fun playItem(context: Context, item: M3uItem) {
        val config = StreamConfig().apply {
            url = item.url
            title = item.name
            actionType = "native"
            customHeaders = item.headers
        }
        context.startActivity(Intent(context, ComposeActivity::class.java)
            .putExtra("streamConfig", gson.toJson(config)))
    }
}
