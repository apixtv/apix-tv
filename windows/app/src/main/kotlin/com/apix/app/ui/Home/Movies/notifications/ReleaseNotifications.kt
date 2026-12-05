package com.apix.app.ui.Home.Movies.notifications

import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.*
import com.apix.app.NotificationService
import com.apix.app.ui.Home.Movies.data.ApixItem
import com.apix.app.ui.Home.Movies.data.ApixKind
import com.apix.app.ui.Home.Movies.data.ReleaseDates
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** Per-account reminders for unreleased movies/series: notify once the release date arrives. */
object ReleaseNotifications {
    private fun prefs(context: Context) = context.getSharedPreferences(
        "apix_release_follow_${SeriesNotifications.account(context)}", Context.MODE_PRIVATE)
    fun entries(context: Context): JSONObject =
        runCatching { JSONObject(prefs(context).getString("items", "{}").orEmpty()) }.getOrDefault(JSONObject())
    fun followed(context: Context): Set<String> = entries(context).keys().asSequence().toSet()
    fun save(context: Context, items: JSONObject) { prefs(context).edit().putString("items", items.toString()).apply() }
    fun key(item: ApixItem): String = (if (item.kind == ApixKind.MOVIE) "movie:" else "tv:") + item.tmdbId

    fun set(context: Context, item: ApixItem, enabled: Boolean) {
        if (item.tmdbId <= 0) return
        val items = entries(context)
        if (enabled) items.put(key(item), JSONObject().put("title", item.title).put("route", item.id)
            .put("date", item.releaseDate).put("movie", item.kind == ApixKind.MOVIE))
        else items.remove(key(item))
        save(context, items)
        schedule(context)
    }

    fun schedule(context: Context) {
        val manager = WorkManager.getInstance(context)
        val name = "apix-release-reminders"
        if (followed(context).isEmpty()) { manager.cancelUniqueWork(name); return }
        val request = PeriodicWorkRequestBuilder<ReleaseNotificationWorker>(6, TimeUnit.HOURS).build()
        manager.enqueueUniquePeriodicWork(name, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    /** Keys whose release date has arrived (pure rule, unit-testable). */
    fun due(entries: Map<String, String>, today: String): List<String> =
        entries.filter { (_, date) -> date.length >= 10 && date <= today }.keys.toList()
}

class ReleaseNotificationWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val entries = ReleaseNotifications.entries(ctx)
        val dates = entries.keys().asSequence().associateWith { entries.optJSONObject(it)?.optString("date").orEmpty() }
        val due = ReleaseNotifications.due(dates, ReleaseDates.today())
        if (due.isEmpty()) return Result.success()
        NotificationService.createNotificationChannel(ctx)
        val manager = NotificationManagerCompat.from(ctx)
        val latest = ReleaseNotifications.entries(ctx)
        for (key in due) {
            val entry = entries.optJSONObject(key) ?: continue
            val kindText = if (entry.optBoolean("movie", true)) "الفيلم" else "المسلسل"
            if (manager.areNotificationsEnabled()) {
                val n = NotificationCompat.Builder(ctx, "app_notifications")
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentTitle("${entry.optString("title")} نزل الآن!")
                    .setContentText("$kindText متاح الآن، يمكنك مشاهدته")
                    .setAutoCancel(true).build()
                try { manager.notify(key.hashCode(), n) } catch (_: SecurityException) {}
            }
            latest.remove(key)
        }
        ReleaseNotifications.save(ctx, latest)
        ReleaseNotifications.schedule(ctx)
        return Result.success()
    }
}
