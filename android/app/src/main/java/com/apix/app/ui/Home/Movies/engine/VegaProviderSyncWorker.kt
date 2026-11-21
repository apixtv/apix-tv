package com.apix.app.ui.Home.Movies.engine

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/** Keeps the configured public Vega repository installed without waiting for first playback. */
class VegaProviderSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            val snapshot = VegaProviderEngine(applicationContext).prepare()
            Result.success(androidx.work.workDataOf(
                "providers_total" to snapshot.providers.size,
                "providers_enabled" to snapshot.providers.count { !it.disabled },
                "installed_at" to snapshot.installedAt,
            ))
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            if (runAttemptCount < 4) Result.retry() else Result.failure(
                androidx.work.workDataOf("error" to (error.message ?: error.javaClass.simpleName))
            )
        }
    }

    companion object {
        private const val PERIODIC_NAME = "apix-vega-provider-sync"
        private const val INITIAL_NAME = "apix-vega-provider-sync-initial"

        fun schedule(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val periodic = PeriodicWorkRequestBuilder<VegaProviderSyncWorker>(12, TimeUnit.HOURS)
                .setConstraints(constraints)
                .build()
            val manager = WorkManager.getInstance(context.applicationContext)
            manager.enqueueUniquePeriodicWork(PERIODIC_NAME, ExistingPeriodicWorkPolicy.KEEP, periodic)
            val initial = OneTimeWorkRequestBuilder<VegaProviderSyncWorker>()
                .setConstraints(constraints)
                .build()
            manager.enqueueUniqueWork(INITIAL_NAME, ExistingWorkPolicy.KEEP, initial)
        }
    }
}
