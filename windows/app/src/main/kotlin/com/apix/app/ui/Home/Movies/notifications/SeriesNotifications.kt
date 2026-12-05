package com.apix.app.ui.Home.Movies.notifications

import android.content.Context
import androidx.work.*
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.apix.app.ui.Home.Movies.data.ApixItem
import com.apix.app.ui.Home.Movies.data.ApixKind
import com.apix.app.ui.Home.Movies.engine.MovieGateway
import com.apix.app.notification.SmartNotificationManager
import com.apix.app.NotificationService
import org.json.JSONObject
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object SeriesNotifications {
    internal fun account(context: Context): String {
        val code = context.getSharedPreferences("gate_prefs", Context.MODE_PRIVATE)
            .getString("bypass_code_used", "").orEmpty().trim().lowercase(java.util.Locale.ROOT)
        return MessageDigest.getInstance("SHA-256").digest(code.toByteArray()).joinToString("") { "%02x".format(it) }
    }
    private fun prefs(context: Context) = context.getSharedPreferences("apix_series_follow_${account(context)}", Context.MODE_PRIVATE)
    fun entries(context: Context): JSONObject = runCatching { JSONObject(prefs(context).getString("items", "{}").orEmpty()) }.getOrDefault(JSONObject())
    fun followed(context: Context): Set<Int> = entries(context).keys().asSequence().mapNotNull { it.toIntOrNull() }.toSet()
    fun save(context: Context, items: JSONObject) { prefs(context).edit().putString("items", items.toString()).apply() }
    fun set(context: Context, item: ApixItem, enabled: Boolean) {
        if (item.kind == ApixKind.MOVIE || item.tmdbId <= 0) return
        val items = entries(context)
        if (enabled) {
            val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
            val last = item.seasons.flatMap { it.episodes }.filter { !it.isLocked && it.airDate.isNotBlank() && it.airDate <= today }
                .maxWithOrNull(compareBy({ it.season }, { it.number }))
            items.put(item.tmdbId.toString(), JSONObject().put("title", item.title).put("route", item.id)
                .put("last", last?.let { "${it.season}:${it.number}" }.orEmpty()))
        } else items.remove(item.tmdbId.toString())
        save(context, items)
        schedule(context)
    }
    fun schedule(context: Context) {
        val manager = WorkManager.getInstance(context)
        val name = "apix-series-episodes"
        if (followed(context).isEmpty()) { manager.cancelUniqueWork(name); return }
        val request = PeriodicWorkRequestBuilder<SeriesNotificationWorker>(6, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        manager.enqueueUniquePeriodicWork(name, ExistingPeriodicWorkPolicy.KEEP, request)
    }
}

class SeriesNotificationWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            if (!SmartNotificationManager.isEpisodeNotificationsEnabled(applicationContext)) return@withContext Result.success()
            val gateway = MovieGateway(applicationContext)
            gateway.refreshConfig()
            if (!gateway.config().timpdEnabled) return@withContext Result.retry()
            val account = SeriesNotifications.account(applicationContext)
            val entries = SeriesNotifications.entries(applicationContext)
            var failed = false
            for (id in entries.keys().asSequence().toList()) {
                val follow = entries.optJSONObject(id) ?: continue
                val metadata = runCatching { gateway.post(JSONObject().put("action", "metadata").put("path", "/3/tv/$id").put("language", "en-US")).getJSONObject("metadata") }.getOrNull()
                if (metadata == null) { failed = true; continue }
                val episode = metadata.optJSONObject("last_episode_to_air") ?: continue
                val date = episode.optString("air_date")
                val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
                if (date.isBlank() || date > today) continue
                val season = episode.optInt("season_number", -1)
                val number = episode.optInt("episode_number", -1)
                if (season < 0 || number <= 0) continue
                val current = "$season:$number"
                if (account != SeriesNotifications.account(applicationContext)) return@withContext Result.success()
                val snapshot = SeriesNotifications.entries(applicationContext).optJSONObject(id) ?: continue
                if (EpisodeReleasePolicy.isNew(snapshot.optString("last"), current)) {
                    SmartNotificationManager.notifyNewEpisode(applicationContext, follow.optString("title"), follow.optString("route"), number)
                    NotificationService.createNotificationChannel(applicationContext)
                    val manager = NotificationManagerCompat.from(applicationContext)
                    if (manager.areNotificationsEnabled()) {
                        val notification = NotificationCompat.Builder(applicationContext, "app_notifications")
                            .setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle("حلقة جديدة متوفرة!")
                            .setContentText("${follow.optString("title")} • S${season}E${number}").setAutoCancel(true).build()
                        try { manager.notify(id.toInt(), notification) } catch (_: SecurityException) {}
                    }
                }
                // Re-read before saving: disabling a follow while checking must not restore it.
                val latest = SeriesNotifications.entries(applicationContext)
                latest.optJSONObject(id)?.let { it.put("last", current); SeriesNotifications.save(applicationContext, latest) }
            }
            if (failed) Result.retry() else Result.success()
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: Exception) { Result.retry() }
    }
}
