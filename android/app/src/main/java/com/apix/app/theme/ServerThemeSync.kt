package com.apix.app.theme

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.util.Log
import android.widget.Toast
import com.apix.app.BuildConfig
import com.apix.app.Net
import com.apix.app.SupabaseDataManager
import com.apix.theme.core.ThemeImportResult
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CountDownLatch

/**
 * Applies the theme chosen in the admin panel (system_settings.appTheme):
 *  { active: "classic" | themeId, themes: [{ themeId, sha256, bytes, storagePath, url, ... }] }
 *
 * Runs on the splash thread before the first screen. The package is downloaded once and kept on
 * the device; it is downloaded again only when the admin uploads a different file (new sha256).
 * Every failure is recorded with its exact reason and shown on the splash as
 * "فشل تطبيق الثيم" with a copy button, instead of silently falling back to Classic.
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

    /** Splash entry point: sync, then show the failure report (if any) and wait for the user. */
    @JvmStatic
    fun syncAndReport(activity: Activity, listener: Listener?) {
        while (true) {
            try { sync(activity, listener) } catch (t: Throwable) {
                Log.e(TAG, "theme sync crashed", t)
                fail(activity, "SYNC_CRASH", "خطأ غير متوقع أثناء تجهيز الثيم", currentSha(activity), currentId(activity), "", t)
            }
            val report = takeFailure(activity) ?: return
            if (activity.isFinishing) return
            val latch = CountDownLatch(1)
            var retry = false
            activity.runOnUiThread {
                runCatching {
                    val dlg = AlertDialog.Builder(activity, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
                        .setTitle("فشل تطبيق الثيم")
                        .setMessage(report)
                        .setCancelable(false)
                        .setPositiveButton("متابعة بالتصميم الحالي") { _, _ -> latch.countDown() }
                        .setNegativeButton("إعادة المحاولة") { _, _ -> retry = true; latch.countDown() }
                        .setNeutralButton("نسخ السبب", null)
                        .create()
                    dlg.setOnShowListener {
                        dlg.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                            val cm = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("APiX theme failure", report))
                            Toast.makeText(activity, "تم نسخ السبب", Toast.LENGTH_SHORT).show()
                        }
                        dlg.getButton(AlertDialog.BUTTON_POSITIVE).requestFocus()
                    }
                    dlg.show()
                }.onFailure { latch.countDown() }
            }
            runCatching { latch.await() }
            if (!retry) return
            allowRetry(activity)
        }
    }

    @JvmStatic
    fun sync(context: Context, listener: Listener?) {
        val ctx = context.applicationContext
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val repo = AndroidThemeEngine.repository(ctx)

        // A theme that crashed while drawing is marked bad for this exact package.
        AndroidThemeEngine.recoveredFrom?.let { crashed ->
            AndroidThemeEngine.recoveredFrom = null
            if (repo.activeId() == crashed) {
                // Only some screens crashed: they were switched to classic, the theme stays.
                Log.w(TAG, "theme $crashed: screens ${repo.disabledScreens(crashed)} crashed while drawing and use the classic design")
            } else if (crashed == prefs.getString("themeId", null)) {
                val sha = prefs.getString("sha", null)
                prefs.edit().putString("badSha", sha).apply()
                val crash = runCatching { File(ctx.filesDir, "last_crash.txt").readText().take(4000) }.getOrDefault("")
                fail(ctx, "RENDER_CRASH", "الثيم توقف أثناء رسم الواجهة في التشغيل السابق، فرجع التطبيق للتصميم الحالي", sha, crashed,
                    if (crash.isBlank()) "لا يوجد تقرير انهيار محفوظ (قد يكون التطبيق أُغلق قبل اكتمال أول إطار)." else crash)
            }
        }

        val cfg = try { SupabaseDataManager.fetchSettingValue("appTheme") } catch (e: Exception) {
            Log.w(TAG, "appTheme unavailable, keeping current design", e); return // offline: keep the stored theme
        }
        rememberVisibility(ctx, cfg)
        val adminActive = cfg.optString("active", "classic").ifBlank { "classic" }
        // A theme the viewer picked from the «الثيمات» button wins while the admin shows the
        // button and that theme is still on the server; otherwise the admin's choice applies.
        val choice = prefs.getString(KEY_CHOICE, null)
        val activeId = if (cfg.optBoolean(KEY_SHOW, false) && choice != null &&
            (choice == "classic" || entries(cfg).any { it.optString("themeId") == choice })) choice else adminActive
        val entry = cfg.optJSONArray("themes")?.let { arr ->
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.firstOrNull { it.optString("themeId") == activeId }
        }
        if (activeId == "classic") {
            if (repo.activeId() != null) { repo.restoreClassic(); AndroidThemeEngine.refresh(ctx) }
            clearFailure(prefs); return
        }
        if (entry == null) {
            fail(ctx, "NOT_IN_PANEL", "الثيم المفعّل في اللوحة غير موجود في قائمة الثيمات المرفوعة", null, activeId, cfg.toString().take(1500))
            return
        }

        val sha = entry.optString("sha256").lowercase()
        if (sha.length != 64) { fail(ctx, "NO_SHA256", "إدخال الثيم في اللوحة بلا بصمة sha256 صحيحة", sha, activeId, entry.toString().take(1500)); return }
        if (sha == prefs.getString("badSha", null)) {
            if (repo.activeId() == activeId) { repo.restoreClassic(); AndroidThemeEngine.refresh(ctx) }
            fail(ctx, "BLOCKED", "هذه النسخة من الثيم فشلت سابقاً على هذا الجهاز ولن تُطبّق حتى ترفع نسخة جديدة أو تضغط إعادة المحاولة", sha, activeId,
                prefs.getString("failText", null)?.take(3000) ?: "")
            return
        }

        // Already stored on the device: no download, just make sure it is the active one.
        if (sha == prefs.getString("sha", null) && repo.load(activeId) != null) {
            if (repo.activeId() != activeId) repo.activate(activeId)
            AndroidThemeEngine.refresh(ctx)
            verifyActive(ctx, repo, activeId, sha)
            return
        }

        listener?.onDownloadStart(entry.optString("name", activeId))
        val tmp = File(ctx.cacheDir, "server-theme-${System.nanoTime()}.zip")
        try {
            val errors = mutableListOf<String>()
            val ok = candidateUrls(entry).any { url ->
                runCatching { download(url, tmp, sha, entry.optLong("bytes", 0), listener) }
                    .onFailure { Log.w(TAG, "download failed: $url", it); errors += "$url\n  → $it" }
                    .getOrDefault(false)
            }
            if (!ok) {
                // Not marked bad: the download is tried again on the next launch.
                fail(ctx, "DOWNLOAD_FAILED", "تعذّر تنزيل ملف الثيم من السيرفر", sha, activeId,
                    if (errors.isEmpty()) "لا يوجد رابط تنزيل صالح في إدخال الثيم" else errors.joinToString("\n"))
                return
            }
            when (val r = repo.importZip(tmp)) {
                is ThemeImportResult.Installed -> {
                    if (r.theme.themeId != activeId) {
                        prefs.edit().putString("badSha", sha).apply()
                        fail(ctx, "ID_MISMATCH", "معرّف الثيم داخل الملف لا يطابق المعرّف في اللوحة", sha, activeId, "في الملف: ${r.theme.themeId}")
                        return
                    }
                    repo.activate(r.theme.themeId).onSuccess {
                        prefs.edit().putString("sha", sha).putString("themeId", r.theme.themeId).apply()
                    }.onFailure { e ->
                        prefs.edit().putString("badSha", sha).apply()
                        fail(ctx, "ACTIVATE_FAILED", "تم تنزيل الثيم لكن تفعيله فشل", sha, activeId, (repo.lastLoadError ?: "") , e)
                        return
                    }
                }
                is ThemeImportResult.Rejected -> {
                    prefs.edit().putString("badSha", sha).apply()
                    fail(ctx, "REJECTED_${r.code}", "محرك الثيمات رفض الملف بعد الفحص", sha, activeId,
                        r.issues.take(30).joinToString("\n") { it.toString() })
                    return
                }
            }
            AndroidThemeEngine.refresh(ctx)
            verifyActive(ctx, repo, activeId, sha)
        } finally {
            tmp.delete()
            listener?.onDone()
        }
    }

    // ── «الثيمات» button (runtime catalogue for viewers) ──

    private const val KEY_CHOICE = "userChoice"
    private const val KEY_SHOW = "showThemes"

    /** One theme the admin uploaded, as the viewer's picker shows it. */
    data class CatalogTheme(val themeId: String, val name: String, val version: String, val previewUrl: String?, val entry: org.json.JSONObject)
    data class Catalog(val show: Boolean, val themes: List<CatalogTheme>)

    private fun entries(cfg: org.json.JSONObject): List<org.json.JSONObject> =
        cfg.optJSONArray("themes")?.let { arr -> (0 until arr.length()).mapNotNull { arr.optJSONObject(it) } }.orEmpty()

    private fun rememberVisibility(ctx: Context, cfg: org.json.JSONObject) {
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_SHOW, cfg.optBoolean(KEY_SHOW, false)).apply()
    }

    /** Last known admin switch «إظهار الثيمات» (offline / before the first fetch). Default hidden. */
    @JvmStatic
    fun cachedShowThemes(ctx: Context): Boolean =
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_SHOW, false)

    /** Reads system_settings.appTheme now (network; call off the main thread). */
    @JvmStatic
    fun fetchCatalog(ctx: Context): Catalog {
        val cfg = SupabaseDataManager.fetchSettingValue("appTheme")
        rememberVisibility(ctx, cfg)
        val themes = entries(cfg).mapNotNull { e ->
            val id = e.optString("themeId").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val preview = e.optString("previewUrl").takeIf { it.startsWith("https://") }
            CatalogTheme(id, e.optString("name").ifBlank { id }, e.optString("version"), preview, e)
        }
        return Catalog(cfg.optBoolean(KEY_SHOW, false), themes)
    }

    /** The viewer's choice: back to the app's own design (kept across launches). */
    @JvmStatic
    fun chooseClassic(ctx: Context) {
        val app = ctx.applicationContext
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_CHOICE, "classic").apply()
        val repo = AndroidThemeEngine.repository(app)
        if (repo.activeId() != null) repo.restoreClassic()
        AndroidThemeEngine.refresh(app)
    }

    /**
     * Downloads (when needed), checks and activates [theme] through the same path as the admin
     * theme: sha256 of the download, ZIP structure, checksums, signature and runtime/contract
     * validation by the engine. Any failure leaves the current design active and returns why.
     * Blocking; call off the main thread.
     */
    @JvmStatic
    fun installAndActivate(ctx: Context, theme: CatalogTheme, listener: Listener?): Result<Unit> {
        val app = ctx.applicationContext
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val repo = AndroidThemeEngine.repository(app)
        val sha = theme.entry.optString("sha256").lowercase()
        if (sha.length != 64) return Result.failure(IllegalStateException("الثيم بلا بصمة sha256 صحيحة في اللوحة"))
        fun activateStored(): Result<Unit> = repo.activate(theme.themeId).map {
            prefs.edit().putString("sha", sha).putString("themeId", theme.themeId).putString(KEY_CHOICE, theme.themeId)
                .remove("badSha").apply()
            AndroidThemeEngine.refresh(app)
        }
        if (sha == prefs.getString("sha", null) && prefs.getString("themeId", null) == theme.themeId && repo.load(theme.themeId) != null)
            return activateStored()
        listener?.onDownloadStart(theme.name)
        val tmp = File(app.cacheDir, "picked-theme-${System.nanoTime()}.zip")
        try {
            val errors = mutableListOf<String>()
            val ok = candidateUrls(theme.entry).any { url ->
                runCatching { download(url, tmp, sha, theme.entry.optLong("bytes", 0), listener) }
                    .onFailure { errors += it.message ?: it.javaClass.simpleName }.getOrDefault(false)
            }
            if (!ok) return Result.failure(IllegalStateException("تعذّر تنزيل الثيم: " + errors.joinToString(" · ").ifBlank { "لا يوجد رابط صالح" }))
            return when (val r = repo.importZip(tmp)) {
                is ThemeImportResult.Installed ->
                    if (r.theme.themeId != theme.themeId) Result.failure(IllegalStateException("معرّف الثيم داخل الملف لا يطابق اللوحة"))
                    else activateStored()
                is ThemeImportResult.Rejected ->
                    Result.failure(IllegalStateException("رفض المحرك الثيم بعد الفحص (${r.code}): " + r.issues.take(3).joinToString(" · ") { it.message }))
            }
        } catch (t: Throwable) {
            return Result.failure(t)
        } finally {
            tmp.delete()
            listener?.onDone()
        }
    }

    private fun verifyActive(ctx: Context, repo: com.apix.theme.core.ThemeRepository, activeId: String, sha: String) {
        val now = AndroidThemeEngine.active
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        when {
            now == null || now.manifest.themeId != activeId -> fail(ctx, "NOT_ACTIVE", "الثيم مخزّن على الجهاز لكن التطبيق لم يستطع تحميله", sha, activeId,
                "activeId على الجهاز: ${repo.activeId()}\n${repo.lastLoadError ?: ""}")
            "app.home" !in now.screens -> fail(ctx, "NO_HOME_SCREEN", "الثيم لا يحتوي شاشة app.home فبقيت الرئيسية بالتصميم الحالي", sha, activeId,
                "الشاشات: ${now.screens.keys}")
            else -> clearFailure(prefs)
        }
    }

    // ── Failure report ──

    private fun currentSha(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("sha", null)
    private fun currentId(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("themeId", null)

    private fun fail(ctx: Context, code: String, reason: String, sha: String?, themeId: String?, details: String, t: Throwable? = null) {
        Log.w(TAG, "theme failure $code: $reason\n$details", t)
        val prefs = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val key = "$code|$sha"
        if (code == "BLOCKED" && prefs.getString("failKey", null)?.endsWith("|$sha") == true) return // already reported
        val text = buildString {
            append("السبب: ").append(reason).append('\n')
            append("الرمز: ").append(code).append('\n')
            append("الثيم: ").append(themeId ?: "-").append('\n')
            append("sha256: ").append(sha ?: "-").append('\n')
            append("التطبيق: ").append(BuildConfig.VERSION_NAME).append(" (").append(BuildConfig.VERSION_CODE).append(") ").append(BuildConfig.BUILD_TYPE).append('\n')
            append("الجهاز: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append(" · Android ").append(Build.VERSION.RELEASE).append(" (SDK ").append(Build.VERSION.SDK_INT).append(")\n")
            append("الوقت: ").append(SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())).append('\n')
            if (details.isNotBlank()) append("\nالتفاصيل:\n").append(details.take(6000)).append('\n')
            if (t != null) append("\nالخطأ:\n").append(Log.getStackTraceString(t).take(6000))
        }
        prefs.edit().putString("failKey", key).putString("failText", text).apply()
    }

    /** The failure to show now, once per failure (same code + package). */
    private fun takeFailure(ctx: Context): String? {
        val prefs = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val key = prefs.getString("failKey", null) ?: return null
        if (key == prefs.getString("failShown", null)) return null
        prefs.edit().putString("failShown", key).apply()
        return prefs.getString("failText", null)
    }

    private fun clearFailure(prefs: android.content.SharedPreferences) {
        prefs.edit().remove("failKey").remove("failText").remove("failShown").apply()
    }

    /** "إعادة المحاولة": forget the bad mark and download the package again. */
    private fun allowRetry(ctx: Context) {
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .remove("badSha").remove("sha").remove("failShown").remove("failKey").apply()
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
            if (got != sha) throw SecurityException("sha256 mismatch: got $got ($read bytes)")
            return true
        } finally { conn.disconnect() }
    }
}
