package com.apix.app.util

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Keeps live-channel logos (images only, never stream links) inside the app's private
 * no-backup storage. The folder is not exposed to MediaStore, so logos never appear in
 * the gallery/studio. Each logo file is named after a hash of its URL: when the dashboard
 * changes a channel's image URL the new picture is downloaded and the file of the old URL,
 * no longer used by any channel, is deleted.
 */
object ChannelLogoStore {
    private const val TAG = "ChannelLogoStore"
    private const val DIR = "channel_logos"
    private val known = ConcurrentHashMap.newKeySet<String>()
    private val mutex = Mutex()
    @Volatile private var dir: File? = null

    private val http by lazy {
        com.apix.app.security.SecureNetwork.builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    fun init(context: Context) {
        if (dir != null) return
        val d = File(context.applicationContext.noBackupFilesDir, DIR)
        if (!d.exists()) d.mkdirs()
        runCatching { File(d, ".nomedia").createNewFile() }
        d.listFiles()?.forEach { if (it.name.endsWith(".img")) known.add(it.name) }
        dir = d
    }

    private fun nameFor(url: String): String {
        val md = MessageDigest.getInstance("SHA-1").digest(url.trim().toByteArray())
        return md.joinToString("") { "%02x".format(it) } + ".img"
    }

    /** Image model for Coil: the local file when stored, otherwise the remote URL. */
    fun model(context: Context, url: String?): Any? {
        if (url.isNullOrBlank()) return null
        init(context)
        val d = dir ?: return url
        val name = nameFor(url)
        return if (known.contains(name)) File(d, name) else url
    }

    /**
     * Downloads missing logos for [urls] and deletes stored logos whose URL is no longer
     * used. [urls] must be the complete set of logos currently referenced by the app.
     */
    suspend fun sync(context: Context, urls: Collection<String>) = withContext(Dispatchers.IO) {
        init(context)
        val d = dir ?: return@withContext
        mutex.withLock {
            val wanted = urls.map { it.trim() }.filter { it.startsWith("http", ignoreCase = true) }.distinct()
            val wantedNames = HashSet<String>()
            for (url in wanted) {
                val name = nameFor(url)
                wantedNames.add(name)
                if (known.contains(name) && File(d, name).length() > 0) continue
                download(url, File(d, name))
            }
            // Remove logos of URLs that changed or channels that were removed.
            d.listFiles()?.forEach { f ->
                if (f.name.endsWith(".img") && f.name !in wantedNames) {
                    if (f.delete()) known.remove(f.name)
                }
            }
        }
    }

    private fun download(url: String, target: File) {
        val tmp = File(target.parentFile, target.name + ".tmp")
        try {
            val req = Request.Builder().url(url).header("User-Agent", "APiX/1.0").build()
            http.newCall(req).execute().use { resp ->
                val body = resp.body ?: return
                val type = resp.header("Content-Type").orEmpty()
                if (!resp.isSuccessful || (type.isNotEmpty() && !type.startsWith("image", true) && !type.contains("octet", true))) return
                tmp.outputStream().use { out -> body.byteStream().copyTo(out) }
            }
            if (tmp.length() > 0 && tmp.renameTo(target)) known.add(target.name)
        } catch (e: Exception) {
            Log.w(TAG, "logo download failed: ${e.message}")
        } finally {
            if (tmp.exists()) tmp.delete()
        }
    }
}
