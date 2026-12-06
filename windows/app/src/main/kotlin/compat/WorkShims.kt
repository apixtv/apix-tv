@file:Suppress("unused", "UNUSED_PARAMETER")
package androidx.work

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.reflect.KClass

/**
 * Desktop stand-in for WorkManager. Android runs release / new-episode reminders in the
 * background; on Windows they run while the app is open: once shortly after it starts, then
 * on the requested period (at most hourly so a PC session left open still gets the alert).
 */
abstract class CoroutineWorker(val applicationContext: Context, params: WorkerParameters) {
    abstract suspend fun doWork(): Result
    sealed class Result { object Success : Result(); object Retry : Result(); object Failure : Result()
        companion object { fun success(): Result = Success; fun retry(): Result = Retry; fun failure(): Result = Failure } }
}
class WorkerParameters
enum class NetworkType { CONNECTED, NOT_REQUIRED, UNMETERED }
enum class ExistingWorkPolicy { KEEP, REPLACE, APPEND, APPEND_OR_REPLACE }
enum class ExistingPeriodicWorkPolicy { KEEP, REPLACE, UPDATE, CANCEL_AND_REENQUEUE }
class Constraints private constructor() {
    class Builder { fun setRequiredNetworkType(t: NetworkType) = this; fun build() = Constraints() }
}
open class WorkRequest(val worker: KClass<*>? = null, val delayMs: Long = 0L)
class OneTimeWorkRequest(worker: KClass<*>? = null, delayMs: Long = 0L) : WorkRequest(worker, delayMs)
class PeriodicWorkRequest(worker: KClass<*>? = null, val periodMs: Long = TimeUnit.HOURS.toMillis(6), delayMs: Long = 0L) : WorkRequest(worker, delayMs)
class OneTimeWorkRequestBuilderImpl(private val worker: KClass<*>? = null) {
    private var delayMs = 0L
    fun setConstraints(c: Constraints) = this
    fun setInitialDelay(d: Long, u: TimeUnit) = apply { delayMs = u.toMillis(d) }
    fun addTag(t: String) = this
    fun build() = OneTimeWorkRequest(worker, delayMs)
}
class PeriodicWorkRequestBuilderImpl(private val worker: KClass<*>? = null, private val periodMs: Long = TimeUnit.HOURS.toMillis(6)) {
    private var delayMs = 0L
    fun setConstraints(c: Constraints) = this
    fun setInitialDelay(d: Long, u: TimeUnit) = apply { delayMs = u.toMillis(d) }
    fun addTag(t: String) = this
    fun build() = PeriodicWorkRequest(worker, periodMs, delayMs)
}
inline fun <reified W : Any> OneTimeWorkRequestBuilder() = OneTimeWorkRequestBuilderImpl(W::class)
inline fun <reified W : Any> PeriodicWorkRequestBuilder(repeat: Long, unit: TimeUnit) = PeriodicWorkRequestBuilderImpl(W::class, unit.toMillis(repeat))

class WorkManager private constructor() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = ConcurrentHashMap<String, Job>()

    private suspend fun runOnce(req: WorkRequest): Boolean {
        val type = req.worker ?: return true
        return try {
            val ctor = type.java.getConstructor(Context::class.java, WorkerParameters::class.java)
            val worker = ctor.newInstance(android.content.DesktopApp, WorkerParameters()) as CoroutineWorker
            worker.doWork() !is CoroutineWorker.Result.Retry
        } catch (t: Throwable) {
            System.err.println("[WorkManager] ${type.java.simpleName} failed: ${t.message}")
            false
        }
    }

    private fun start(name: String, policyKeep: Boolean, block: suspend CoroutineScope.() -> Unit) {
        val running = jobs[name]
        if (policyKeep && running?.isActive == true) return
        running?.cancel()
        jobs[name] = scope.launch(block = block)
    }

    /** One-off jobs (the midnight catalogue refresh) stay off on desktop: the app reloads on open. */
    fun enqueueUniqueWork(name: String, policy: ExistingWorkPolicy, req: OneTimeWorkRequest) = this

    fun enqueueUniquePeriodicWork(name: String, policy: ExistingPeriodicWorkPolicy, req: PeriodicWorkRequest) = apply {
        start(name, policy == ExistingPeriodicWorkPolicy.KEEP) {
            delay(maxOf(req.delayMs, 15_000L))
            val period = req.periodMs.coerceIn(TimeUnit.MINUTES.toMillis(15), TimeUnit.HOURS.toMillis(1))
            while (isActive) {
                val ok = runOnce(req)
                delay(if (ok) period else TimeUnit.MINUTES.toMillis(15))
            }
        }
    }

    fun cancelUniqueWork(name: String) = apply { jobs.remove(name)?.cancel() }

    companion object { private val inst = WorkManager(); @JvmStatic fun getInstance(c: Context) = inst }
}
