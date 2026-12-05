package com.apix.app.ui.Home.Movies.data

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.Calendar
import java.util.TimeZone
import java.util.concurrent.TimeUnit

/** Daily refresh boundary in Baghdad civil time, not the device's current timezone. */
object DashboardRefresh {
    private const val WORK_NAME = "apix-tmdb-midnight-refresh"
    private val baghdad: TimeZone get() = TimeZone.getTimeZone("Asia/Baghdad")

    fun isNewDay(cachedAt: Long, now: Long, zone: TimeZone = baghdad): Boolean {
        if (cachedAt <= 0L) return true
        val midnight = Calendar.getInstance(zone).apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        return cachedAt < midnight
    }

    fun delayUntilNextMidnight(now: Long, zone: TimeZone = baghdad): Long {
        val next = Calendar.getInstance(zone).apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            add(Calendar.DAY_OF_YEAR, 1)
        }.timeInMillis
        return (next - now).coerceAtLeast(1L)
    }

    fun schedule(context: Context, now: Long = System.currentTimeMillis(), appendAfterCurrent: Boolean = false) {
        val request = OneTimeWorkRequestBuilder<TmdbCatalogRefreshWorker>()
            .setInitialDelay(delayUntilNextMidnight(now), TimeUnit.MILLISECONDS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        val policy = if (appendAfterCurrent) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.REPLACE
        WorkManager.getInstance(context.applicationContext)
            .enqueueUniqueWork(WORK_NAME, policy, request)
    }
}

class TmdbCatalogRefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        return try {
            ApixRepository(applicationContext).loadCatalog(forceRefresh = true)
            Result.success()
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            Result.retry()
        } finally {
            DashboardRefresh.schedule(applicationContext, appendAfterCurrent = true)
        }
    }
}
