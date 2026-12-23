package com.apix.app.theme

import android.content.Context
import android.util.Log
import com.apix.app.BuildConfig
import com.apix.app.Net
import com.apix.app.SupabaseDataManager
import com.apix.theme.core.ThemeImportResult
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Applies the theme chosen in the admin panel (system_settings.appTheme):
 *  { active: "classic" | themeId, themes: [{ themeId, sha256, bytes, storagePath, url, ... }] }
 *
 * Runs on the splash thread before the first screen. Downloads only when the server package
 * changed (by sha256), verifies the hash, then imports it through the engine's full validator.
 * Offline or any failure keeps whatever is installed; a package that crashed or failed is never
 * retried until the admin uploads a different one.
 */
object ServerThemeSync {
    interface Listener {
        fun onDownloadStart(name: String)
        fun onProgress(percent: Int)
        fun onDone()
    }

    private const val TAG = "ServerThemeSync"
    private const val PREFS = "server_theme"
    private const val MAX_BYTES = 64L * 1024 * 1024

    @JvmStatic
    fun sync(context: Context, listener: Listener?) {
        val ctx = context.applicationContext
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val repo = AndroidThemeEngine.repository(ctx)

        // A theme that crashed while drawing is marked bad for this exact package.
        AndroidThemeEngine.recoveredFrom?.let { crashed ->
            if (crashed == prefs.getString("themeId", null)) prefs.edit().putString("badSha", prefs.getString("sha", null)).apply()
        }

        val cfg = try { SupabaseDataManager.fetchSettingValue("appTheme") } catch (e: Exception) {
            Log.w(TAG, "appTheme unavailable, keeping current design", e); return
        }
        val activeId = cfg.optString("active", "classic").ifBlank { "classic" }
        val entry = cfg.optJSONArray("themes")?.let { arr ->
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.firstOrNull { it.optString("themeId") == activeId }
        }
        if (activeId == "classic" || entry == null) {
            if (repo.activeId() != null) { repo.restoreClassic(); AndroidThemeEngine.refresh(ctx) }
            return
        }

        val sha = entry.optString("sha256").lowercase()
        if (sha.length != 64) { Log.w(TAG, "theme entry without sha256"); return }
        if (sha == prefs.getString("badSha", null)) {
            if (repo.activeId() == activeId) { repo.restoreClassic(); AndroidThemeEngine.refresh(ctx) }
            return
        }

        // Already have this exact package: just make sure it is the active one.
        if (sha == prefs.getString("sha", null) && repo.load(activeId) != null) {
            if (repo.activeId() != activeId) repo.activate(activeId)
            AndroidThemeEngine.refresh(ctx)
            return
        }

        listener?.onDownloadStart(entry.optString("name", activeId))
        val tmp = File(ctx.cacheDir, "server-theme-${System.nanoTime()}.zip")
        try {
            val ok = candidateUrls(entry).any { url -> runCatching { download(url, tmp, sha, entry.optLong("bytes", 0), listener) }.onFailure {
                Log.w(TAG, "download failed: $url", it)
            }.getOrDefault(false) }
            if (!ok) return // network trouble: try again next launch
            when (val r = repo.importZip(tmp)) {
                is ThemeImportResult.Installed -> {
                    repo.activate(r.theme.themeId).onSuccess {
                        prefs.edit().putString("sha", sha).putString("themeId", r.theme.themeId).apply()
                    }.onFailure { e ->
                        Log.w(TAG, "activate failed", e); prefs.edit().putString("badSha", sha).apply()
                    }
                }
                is ThemeImportResult.Rejected -> {
                    Log.w(TAG, "server theme rejected: ${r.code} ${r.issues.take(10)}")
                    prefs.edit().putString("badSha", sha).apply()
                }
            }
            AndroidThemeEngine.refresh(ctx)
        } finally {
            tmp.delete()
            listener?.onDone()
        }
    }

    private fun candidateUrls(entry: org.json.JSONObject): List<String> = buildList {
        val path = entry.optString("storagePath")
        // Through the Worker gateway first when the app uses one (hides the storage origin).
        if (BuildConfig.WORKER_URL.isNotBlank() && path.startsWith("themes/")) add(Net.base() + "/apk/" + path)
        entry.optString("url").takeIf { it.startsWith("https://") }?.let(::add)
    }

    private fun download(url: String, out: File, sha: String, expected: Long, listener: Listener?): Boolean {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000; readTimeout = 20_000; instanceFollowRedirects = true
        }
        try {
            if (conn.responseCode !in 200..299) throw IllegalStateException("HTTP ${conn.responseCode}")
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: expected
            if (total > MAX_BYTES) throw IllegalStateException("package too large")
            val md = MessageDigest.getInstance("SHA-256")
            var read = 0L; var lastPct = -1
            conn.inputStream.use { input -> out.outputStream().use { o ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf); if (n < 0) break
                    read += n; if (read > MAX_BYTES) throw IllegalStateException("package too large")
                    md.update(buf, 0, n); o.write(buf, 0, n)
                    if (total > 0) { val p = (read * 100 / total).toInt().coerceIn(0, 99); if (p != lastPct) { lastPct = p; listener?.onProgress(p) } }
                }
            } }
            val got = md.digest().joinToString("") { "%02x".format(it) }
            if (got != sha) throw SecurityException("sha256 mismatch")
            return true
        } finally { conn.disconnect() }
    }
}
