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
import com.apix.app.ui.Home.Movies.data.VegaExtensionDownloadNotification
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/** Installs every repository configured in Movie Engine 3 and reports one generic notification. */
class VegaProviderSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        var downloadStarted = false
        try {
            val configured = MovieGateway(applicationContext).refreshConfigIfStale().movieEngine3
            val configuredUrls = (configured.sourceRepositories + configured.sourceRepositoryUrl)
                .map { it.trim() }.filter { it.isNotBlank() }.distinct()
            if (!configured.enabled || configuredUrls.isEmpty()) {
                return@withContext Result.success(androidx.work.workDataOf("disabled" to true))
            }
            val results = VegaProviderEngine(applicationContext).prepareAll { stage ->
                if (stage.contains("تنزيل حزمة مصادر Vega")) {
                    downloadStarted = true
                    VegaExtensionDownloadNotification.downloading(applicationContext)
                }
            }
            val successful = results.mapNotNull { it.snapshot }
            val failures = results.filter { it.snapshot == null }
            if (failures.isNotEmpty()) {
                VegaExtensionDownloadNotification.failed(applicationContext)
                if (runAttemptCount < 4) return@withContext Result.retry()
            } else if (downloadStarted) {
                VegaExtensionDownloadNotification.completed(applicationContext)
            }
            if (successful.isEmpty()) {
                return@withContext Result.failure(
                    androidx.work.workDataOf(
                        "error" to results.mapNotNull { it.error }.joinToString(" | ").take(1000),
                        "repositories_total" to results.size,
                    )
                )
            }
            val providers = successful.flatMap { it.providers }
            Result.success(androidx.work.workDataOf(
                "repositories_total" to results.size,
                "repositories_installed" to successful.size,
                "providers_total" to providers.size,
                "providers_enabled" to providers.count { !it.disabled },
                "installed_at" to successful.maxOf { it.installedAt },
                "repository_errors" to failures.size,
            ))
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            VegaExtensionDownloadNotification.failed(applicationContext)
            if (runAttemptCount < 4) Result.retry() else Result.failure(
                androidx.work.workDataOf("error" to (error.message ?: error.javaClass.simpleName).take(1000))
            )
        }
    }

    companion object {
        private const val PERIODIC_NAME = "apix-vega-provider-sync"
        private const val INITIAL_NAME = "apix-vega-provider-sync-initial"

        fun schedule(context: Context, restartInitial: Boolean = false) {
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
            manager.enqueueUniqueWork(
                INITIAL_NAME,
                if (restartInitial) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
                initial,
            )
        }
    }
}
