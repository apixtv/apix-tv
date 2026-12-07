package com.apix.app.ui.Home.Movies.downloads

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Windows counterpart of Android OfflineDownloadService: the same queue (one download at a
 * time, poster + subtitles first, subtitles found later attached afterwards), running in the
 * app process. Progress shows in the downloads screen instead of a notification.
 */
object OfflineDownloadService {
    private const val TAG = "OfflineDownloadService"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var worker: Job? = null
    @Volatile private var currentJob: Job? = null
    @Volatile private var activeId: String? = null
    private val canceledIds: MutableSet<String> = java.util.Collections.synchronizedSet(mutableSetOf())

    @Synchronized
    private fun start(context: Context) {
        OfflineDownloadStore.ensureLoaded(context)
        if (worker?.isActive != true) worker = scope.launch { runQueue(context) }
    }

    private suspend fun runQueue(context: Context) {
        val engine = OfflineDownloadEngine(context)
        while (true) {
            val next = OfflineDownloadStore.all(context).firstOrNull { it.status == DownloadStatus.QUEUED } ?: break
            activeId = next.id
            val job = scope.launch { runOne(context, engine, next) }
            currentJob = job
            job.join()
            currentJob = null
            activeId = null
        }
    }

    private suspend fun runOne(ctx: Context, engine: OfflineDownloadEngine, start: OfflineDownload) {
        val id = start.id
        val dir = OfflineDownloadStore.dirFor(ctx, start)
        OfflineDownloadStore.update(ctx, id) { it.copy(status = DownloadStatus.DOWNLOADING, error = null) }
        try {
            if (start.posterPath == null || !java.io.File(start.posterPath).exists()) {
                val poster = engine.downloadPoster(start.posterUrl.ifBlank { start.backdropUrl }, dir)
                if (poster != null) OfflineDownloadStore.update(ctx, id) { it.copy(posterPath = poster) }
            }
            if (start.subtitles.isEmpty() && start.pendingSubtitles.isNotEmpty()) {
                val saved = start.pendingSubtitles.take(3).mapIndexedNotNull { i, s -> engine.downloadSubtitle(s, dir, i) }
                OfflineDownloadStore.update(ctx, id) { it.copy(subtitles = saved) }
            }
            val path = engine.download(start, dir) { done, total, fraction ->
                OfflineDownloadStore.update(ctx, id, persistNow = false) {
                    it.copy(downloadedBytes = done, totalBytes = total, progress = fraction.coerceIn(0f, 1f))
                }
            }
            OfflineDownloadStore.update(ctx, id) {
                it.copy(status = DownloadStatus.COMPLETED, localPath = path, progress = 1f,
                    totalBytes = maxOf(it.totalBytes, it.downloadedBytes), completedAt = System.currentTimeMillis(), error = null)
            }
            OfflineDownloadStore.get(ctx, id)?.let { latest ->
                if (latest.pendingSubtitles.size > latest.subtitles.size ||
                    (latest.subtitles.none { it.language == "ar" } && latest.pendingSubtitles.any { it.language == "ar" })) {
                    syncSubtitles(ctx, id)
                }
            }
        } catch (e: CancellationException) {
            if (canceledIds.remove(id)) OfflineDownloadStore.remove(ctx, id)
            else OfflineDownloadStore.update(ctx, id) { it.copy(status = DownloadStatus.FAILED, error = "توقف التحميل") }
        } catch (e: Throwable) {
            Log.w(TAG, "download failed: $id", e)
            val msg = (e as? NotDownloadableException)?.message ?: "فشل التحميل: ${e.message ?: "خطأ في الاتصال"}"
            OfflineDownloadStore.update(ctx, id) { it.copy(status = DownloadStatus.FAILED, error = msg) }
        }
    }

    /** Saves the download's current subtitle picks next to the video (replaces older ones). */
    fun syncSubtitles(context: Context, id: String) {
        val e = OfflineDownloadStore.get(context, id) ?: return
        if (e.pendingSubtitles.isEmpty()) return
        val engine = OfflineDownloadEngine(context)
        val dir = OfflineDownloadStore.dirFor(context, e)
        val saved = e.pendingSubtitles.take(3).mapIndexedNotNull { i, s -> engine.downloadSubtitle(s, dir, i) }
        if (saved.isEmpty()) return
        val gainsArabic = saved.any { it.language == "ar" } && e.subtitles.none { it.language == "ar" }
        if (saved.size >= e.subtitles.size || gainsArabic) {
            OfflineDownloadStore.update(context, id) { it.copy(subtitles = saved) }
        }
    }

    fun enqueue(context: Context, entry: OfflineDownload) {
        OfflineDownloadStore.upsert(context, entry.copy(status = DownloadStatus.QUEUED, error = null))
        start(context)
    }

    fun retry(context: Context, id: String) {
        OfflineDownloadStore.update(context, id) { it.copy(status = DownloadStatus.QUEUED, error = null) }
        start(context)
    }

    fun cancel(context: Context, id: String) {
        canceledIds.add(id)
        if (activeId == id) currentJob?.cancel() else {
            canceledIds.remove(id)
            OfflineDownloadStore.remove(context, id)
        }
    }

    /** Downloads left "downloading" when the app was closed continue on the next launch. */
    fun resumePending(context: Context) {
        OfflineDownloadStore.ensureLoaded(context)
        OfflineDownloadStore.all(context).filter { it.status == DownloadStatus.DOWNLOADING }.forEach { e ->
            OfflineDownloadStore.update(context, e.id) { it.copy(status = DownloadStatus.QUEUED) }
        }
        if (OfflineDownloadStore.all(context).any { it.status == DownloadStatus.QUEUED }) start(context)
    }
}
