package com.apix.app

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.view.Gravity
import android.widget.*
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

/**
 * Shows why the app stopped instead of closing silently. Runs in its own ":crash" process so it
 * still opens when the main process is dying. The report is also kept in files/last_crash.txt.
 */
class CrashReportActivity : Activity() {

    companion object {
        private const val EXTRA = "report"

        /** Installed first thing in Application.onCreate (main process only). */
        @JvmStatic fun install(app: Context) {
            val previous = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, error ->
                try {
                    val report = buildReport(app, thread, error)
                    runCatching { File(app.filesDir, "last_crash.txt").writeText(report) }
                    val i = Intent(app, CrashReportActivity::class.java)
                        .putExtra(EXTRA, report)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    app.startActivity(i)
                    Process.killProcess(Process.myPid())
                    System.exit(10)
                } catch (_: Throwable) {
                    previous?.uncaughtException(thread, error)
                }
            }
        }

        private fun buildReport(ctx: Context, thread: Thread, error: Throwable): String {
            val sw = StringWriter(); error.printStackTrace(PrintWriter(sw))
            val version = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull()
            val theme = runCatching { ctx.getSharedPreferences("server_theme", MODE_PRIVATE).getString("themeId", null) }.getOrNull()
            return buildString {
                appendLine("APiX ${version ?: "?"} • Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) • ${Build.MANUFACTURER} ${Build.MODEL}")
                appendLine("Thread: ${thread.name}" + (theme?.let { " • Theme: $it" } ?: ""))
                appendLine()
                append(sw.toString().take(60_000))
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val report = intent.getStringExtra(EXTRA)
            ?: runCatching { File(filesDir, "last_crash.txt").readText() }.getOrDefault("لا يوجد تقرير")
        val pad = (16 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.BLACK); setPadding(pad, pad, pad, pad)
        }
        root.addView(TextView(this).apply {
            text = "توقف التطبيق بسبب خطأ"; setTextColor(Color.WHITE); textSize = 20f; typeface = Typeface.DEFAULT_BOLD
        })
        root.addView(TextView(this).apply {
            text = "انسخ التقرير وأرسله للدعم لمعرفة السبب."; setTextColor(Color.rgb(170, 170, 175)); textSize = 14f
            setPadding(0, pad / 2, 0, pad)
        })
        val scroll = ScrollView(this).apply { setBackgroundColor(Color.rgb(24, 24, 27)); setPadding(pad / 2, pad / 2, pad / 2, pad / 2) }
        scroll.addView(TextView(this).apply {
            text = report; setTextColor(Color.rgb(255, 214, 120)); textSize = 11f; typeface = Typeface.MONOSPACE
            setTextIsSelectable(true); textDirection = TextView.TEXT_DIRECTION_LTR; gravity = Gravity.START
        })
        root.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, pad, 0, 0) }
        val copy = Button(this).apply {
            text = "نسخ التقرير"
            setOnClickListener {
                (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("APiX crash", report))
                Toast.makeText(this@CrashReportActivity, "تم النسخ", Toast.LENGTH_SHORT).show()
            }
        }
        val reopen = Button(this).apply {
            text = "إعادة فتح التطبيق"
            setOnClickListener {
                packageManager.getLaunchIntentForPackage(packageName)?.let { startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) }
                finish(); Process.killProcess(Process.myPid())
            }
        }
        val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        row.addView(copy, lp); row.addView(reopen, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(row)
        setContentView(root)
        reopen.requestFocus()
    }
}
