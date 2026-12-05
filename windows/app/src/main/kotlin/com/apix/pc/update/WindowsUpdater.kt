package com.apix.pc.update

import com.apix.pc.data.ApixConfig
import com.apix.pc.data.PayloadCipher
import com.apix.pc.data.SupabaseClient
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Admin panel "تحديث ويندوز" (system_settings.windowsAppUpdate):
 * { isActive, forceUpdate, versionName, message, downloadUrl, fileType: "msi"|"exe", releasedAt }
 * The panel either uploads the installer to the app-builds bucket or stores a direct link.
 */
data class WindowsUpdate(
    val isActive: Boolean,
    val forceUpdate: Boolean,
    val versionName: String,
    val message: String,
    val downloadUrl: String,
    val fileType: String,
) {
    companion object {
        fun fromJson(v: JSONObject?): WindowsUpdate? {
            v ?: return null
            val url = v.optString("downloadUrl").trim()
            if (!v.optBoolean("isActive", false) || url.isBlank()) return null
            val type = v.optString("fileType").lowercase().ifBlank {
                if (url.substringBefore('?').endsWith(".exe", true)) "exe" else "msi"
            }
            return WindowsUpdate(
                isActive = true,
                forceUpdate = v.optBoolean("forceUpdate", false),
                versionName = v.optString("versionName").trim(),
                message = v.optString("message").trim(),
                downloadUrl = url,
                fileType = type,
            )
        }
    }
}

object WindowsUpdater {
    /** Version baked into this build (build.gradle.kts → apix_config.properties). */
    val currentVersion: String get() = ApixConfig.value("APP_VERSION", "1.0.0")

    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    /** Numeric compare of dotted versions ("1.2.10" > "1.2.9"); non-digits are ignored. */
    fun isNewer(remote: String, local: String = currentVersion): Boolean {
        fun parts(v: String) = v.trim().removePrefix("v").split('.', '-', ' ')
            .map { p -> p.filter { it.isDigit() }.toIntOrNull() ?: 0 }
        val r = parts(remote); val l = parts(local)
        for (i in 0 until maxOf(r.size, l.size)) {
            val a = r.getOrElse(i) { 0 }; val b = l.getOrElse(i) { 0 }
            if (a != b) return a > b
        }
        return false
    }

    /** Reads the panel setting from the cached-data bundle when available, else via REST. */
    fun check(bundleSetting: JSONObject? = null): WindowsUpdate? {
        val value = bundleSetting?.optJSONObject("value") ?: fetchSetting()
        val update = WindowsUpdate.fromJson(value) ?: return null
        // Without a version number the panel means "everyone below the latest build": show it
        // only once per release so a non-forced message does not reappear on every launch.
        return if (update.versionName.isBlank() || isNewer(update.versionName)) update else null
    }

    private fun fetchSetting(): JSONObject? = runCatching {
        val req = Request.Builder()
            .url("${SupabaseClient.baseUrl}/rest/v1/system_settings?key=eq.windowsAppUpdate&select=value")
            .header("apikey", SupabaseClient.anonKey)
            .header("Authorization", "Bearer ${SupabaseClient.anonKey}")
            .header("Accept", "application/json")
            .build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) return@runCatching null
            val raw = PayloadCipher.decryptIfNeeded(r.body?.string().orEmpty())
            JSONArray(raw).optJSONObject(0)?.optJSONObject("value")
        }
    }.getOrNull()

    /** True when the link is a file we can install, false for a web page (opened in the browser). */
    fun isDirectInstaller(update: WindowsUpdate): Boolean {
        val path = update.downloadUrl.substringBefore('?').lowercase()
        return path.endsWith(".msi") || path.endsWith(".exe") || path.contains("/storage/v1/object/")
    }

    /** Downloads the installer to %TEMP% reporting 0..1 progress (or -1 when size is unknown). */
    fun download(update: WindowsUpdate, onProgress: (Float) -> Unit): File {
        val dir = File(System.getProperty("java.io.tmpdir"), "APiXTV-update").apply { mkdirs() }
        val safe = update.versionName.ifBlank { "latest" }.replace(Regex("[^\\w.-]"), "_")
        val out = File(dir, "APiX-TV-$safe.${update.fileType}")
        val req = Request.Builder().url(update.downloadUrl).header("User-Agent", "APiX-Windows/$currentVersion").build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw java.io.IOException("فشل تنزيل التحديث (${r.code})")
            val body = r.body ?: throw java.io.IOException("ملف التحديث فارغ")
            val total = body.contentLength()
            val tmp = File(dir, out.name + ".part")
            body.byteStream().use { input ->
                tmp.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        done += n
                        onProgress(if (total > 0) done.toFloat() / total else -1f)
                    }
                }
            }
            if (tmp.length() < 1024) throw java.io.IOException("ملف التحديث غير صالح")
            out.delete(); tmp.renameTo(out)
        }
        return out
    }

    /** Starts the installer (MSI through msiexec, EXE directly); the caller then exits the app. */
    fun launchInstaller(file: File) {
        val cmd = if (file.name.endsWith(".msi", true))
            listOf("msiexec", "/i", file.absolutePath)
        else listOf(file.absolutePath)
        ProcessBuilder(cmd).directory(file.parentFile).start()
    }

    fun openInBrowser(url: String) {
        runCatching { java.awt.Desktop.getDesktop().browse(java.net.URI(url)) }
    }
}
