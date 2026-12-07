package com.apix.app.ui.Home.Movies.downloads

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Foreground service that runs queued downloads one at a time and keeps one notification
 * per item: size, a progress bar and the percentage while downloading, then the same
 * notification switches to "اكتمل التحميل".
 */
class OfflineDownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var worker: Job? = null
    @Volatile private var currentJob: Job? = null
    @Volatile private var activeId: String? = null
    private val canceledIds: MutableSet<String> = java.util.Collections.synchronizedSet(mutableSetOf())
    private var isForeground = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel(this)
        OfflineDownloadStore.ensureLoaded(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL -> {
                val id = intent.getStringExtra(EXTRA_ID)
                if (id != null) {
                    canceledIds.add(id)
                    if (activeId == id) currentJob?.cancel() else {
                        OfflineDownloadStore.remove(this, id)
                        NotificationManagerCompat.from(this).cancel(notificationId(id))
                    }
                }
            }
        }
        // Must enter foreground promptly after startForegroundService().
        val pending = OfflineDownloadStore.all(this).firstOrNull { it.status == DownloadStatus.QUEUED }
        if (!isForeground) {
            val first = pending ?: OfflineDownloadStore.all(this).firstOrNull { it.id == activeId }
            goForeground(first?.let { notificationId(it.id) } ?: SUMMARY_ID, first?.let { progressNotification(it) } ?: idleNotification())
        }
        if (worker?.isActive != true) worker = scope.launch { runQueue() }
        else if (pending == null && activeId == null) stopSelfSafely()
        return START_NOT_STICKY
    }

    private suspend fun runQueue() {
        val engine = OfflineDownloadEngine(applicationContext)
        while (true) {
            val next = OfflineDownloadStore.all(this).firstOrNull { it.status == DownloadStatus.QUEUED } ?: break
            activeId = next.id
            goForeground(notificationId(next.id), progressNotification(next))
            val job = scope.launch { runOne(engine, next) }
            currentJob = job
            job.join()
            currentJob = null
            activeId = null
        }
        stopSelfSafely()
    }

    private suspend fun runOne(engine: OfflineDownloadEngine, start: OfflineDownload) {
        val ctx = applicationContext
        val id = start.id
        val dir = OfflineDownloadStore.dirFor(ctx, start)
        OfflineDownloadStore.update(ctx, id) { it.copy(status = DownloadStatus.DOWNLOADING, error = null) }
        try {
            // Poster + subtitles first (small) so the library looks right offline straight away.
            if (start.posterPath == null || !java.io.File(start.posterPath).exists()) {
                val poster = engine.downloadPoster(start.posterUrl.ifBlank { start.backdropUrl }, dir)
                if (poster != null) OfflineDownloadStore.update(ctx, id) { it.copy(posterPath = poster) }
            }
            if (start.subtitles.isEmpty() && start.pendingSubtitles.isNotEmpty()) {
                val saved = start.pendingSubtitles.take(3).mapIndexedNotNull { i, s -> engine.downloadSubtitle(s, dir, i) }
                OfflineDownloadStore.update(ctx, id) { it.copy(subtitles = saved) }
            }
            var lastNotify = 0L
            val path = engine.download(start, dir) { done, total, fraction ->
                OfflineDownloadStore.update(ctx, id, persistNow = false) {
                    it.copy(downloadedBytes = done, totalBytes = total, progress = fraction.coerceIn(0f, 1f))
                }
                val now = System.currentTimeMillis()
                if (now - lastNotify > 900) {
                    lastNotify = now
                    OfflineDownloadStore.get(ctx, id)?.let { postNotification(notificationId(id), progressNotification(it)) }
                }
            }
            OfflineDownloadStore.update(ctx, id) {
                it.copy(status = DownloadStatus.COMPLETED, localPath = path, progress = 1f,
                    totalBytes = maxOf(it.totalBytes, it.downloadedBytes), completedAt = System.currentTimeMillis(), error = null)
            }
            val done = OfflineDownloadStore.get(ctx, id)
            detachForeground()
            if (done != null) postNotification(notificationId(id), completedNotification(done))
        } catch (e: CancellationException) {
            detachForeground()
            NotificationManagerCompat.from(ctx).cancel(notificationId(id))
            if (canceledIds.remove(id)) OfflineDownloadStore.remove(ctx, id)
            else OfflineDownloadStore.update(ctx, id) { it.copy(status = DownloadStatus.FAILED, error = "توقف التحميل") }
        } catch (e: Throwable) {
            Log.w(TAG, "download failed: $id", e)
            val msg = (e as? NotDownloadableException)?.message ?: "فشل التحميل: ${e.message ?: "خطأ في الاتصال"}"
            OfflineDownloadStore.update(ctx, id) { it.copy(status = DownloadStatus.FAILED, error = msg) }
            detachForeground()
            OfflineDownloadStore.get(ctx, id)?.let { postNotification(notificationId(id), failedNotification(it)) }
        }
    }

    // ------------------------------------------------------------ notifications

    private fun goForeground(id: Int, notification: android.app.Notification) {
        runCatching {
            ServiceCompat.startForeground(this, id, notification,
                if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0)
            isForeground = true
        }.onFailure { Log.w(TAG, "startForeground failed", it) }
    }

    private fun detachForeground() {
        if (!isForeground) return
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_DETACH) }
        isForeground = false
    }

    private fun stopSelfSafely() {
        detachForeground()
        stopSelf()
    }

    private fun postNotification(id: Int, n: android.app.Notification) {
        runCatching { NotificationManagerCompat.from(this).notify(id, n) }
    }

    private fun titleOf(e: OfflineDownload): String =
        if (e.isSeriesEpisode) "${e.title} • م${e.season ?: 1} ح${e.episode}" else e.title

    private fun openIntent(): PendingIntent {
        val intent = Intent(this, com.apix.app.ui.Home.Movies.ApixLauncherActivity::class.java)
            .putExtra(EXTRA_OPEN_DOWNLOADS, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(this, 7001, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun progressNotification(e: OfflineDownload): android.app.Notification {
        val pct = (e.progress * 100).toInt().coerceIn(0, 100)
        val sizeText = when {
            e.totalBytes > 0 -> "${OfflineDownloadStore.formatBytes(e.downloadedBytes)} من ${OfflineDownloadStore.formatBytes(e.totalBytes)}"
            e.downloadedBytes > 0 -> OfflineDownloadStore.formatBytes(e.downloadedBytes)
            else -> "جاري التحضير…"
        }
        val cancel = PendingIntent.getService(this, notificationId(e.id),
            Intent(this, OfflineDownloadService::class.java).setAction(ACTION_CANCEL).putExtra(EXTRA_ID, e.id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("جاري تحميل ${titleOf(e)}")
            .setContentText("$sizeText • $pct%")
            .setSubText(e.qualityLabel.ifBlank { null })
            .setProgress(100, pct, e.progress <= 0f && e.downloadedBytes == 0L)
            .setOngoing(true).setOnlyAlertOnce(true).setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setContentIntent(openIntent())
            .addAction(0, "إلغاء", cancel)
            .build()
    }

    private fun completedNotification(e: OfflineDownload): android.app.Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("اكتمل التحميل ✓")
            .setContentText("${titleOf(e)} • ${OfflineDownloadStore.formatBytes(e.totalBytes)} • 100%")
            .setSubText(e.qualityLabel.ifBlank { null })
            .setProgress(0, 0, false)
            .setOngoing(false).setAutoCancel(true).setOnlyAlertOnce(true)
            .setContentIntent(openIntent())
            .build()

    private fun failedNotification(e: OfflineDownload): android.app.Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle("تعذر تحميل ${titleOf(e)}")
            .setContentText(e.error ?: "فشل التحميل")
            .setProgress(0, 0, false)
            .setOngoing(false).setAutoCancel(true)
            .setContentIntent(openIntent())
            .build()

    private fun idleNotification(): android.app.Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("التحميلات")
            .setContentText("جاري التحضير…")
            .setSilent(true)
            .build()

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "OfflineDownloadService"
        const val CHANNEL_ID = "apix_downloads"
        const val ACTION_START = "com.apix.app.downloads.START"
        const val ACTION_CANCEL = "com.apix.app.downloads.CANCEL"
        const val EXTRA_ID = "download_id"
        const val EXTRA_OPEN_DOWNLOADS = "open_downloads"
        private const val SUMMARY_ID = 77_000

        fun notificationId(id: String) = 77_001 + (id.hashCode() and 0x0fff_ffff) % 100_000

        fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT < 26) return
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) != null) return
            nm.createNotificationChannel(NotificationChannel(CHANNEL_ID, "التحميلات", NotificationManager.IMPORTANCE_LOW).apply {
                description = "تقدم تحميل الأفلام والحلقات"
                setShowBadge(false)
            })
        }

        /** Queues a download and starts the service. */
        fun enqueue(context: Context, entry: OfflineDownload) {
            OfflineDownloadStore.upsert(context, entry.copy(status = DownloadStatus.QUEUED, error = null))
            start(context)
        }

        fun retry(context: Context, id: String) {
            OfflineDownloadStore.update(context, id) { it.copy(status = DownloadStatus.QUEUED, error = null) }
            start(context)
        }

        fun cancel(context: Context, id: String) {
            runCatching {
                context.startService(Intent(context, OfflineDownloadService::class.java).setAction(ACTION_CANCEL).putExtra(EXTRA_ID, id))
            }.onFailure { OfflineDownloadStore.remove(context, id) }
        }

        private fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, OfflineDownloadService::class.java).setAction(ACTION_START))
        }
    }
}
