@file:Suppress("unused", "UNUSED_PARAMETER")
package androidx.work

import android.content.Context
import java.util.concurrent.TimeUnit

/** Background schedules are not used on desktop; the app refreshes while it is open. */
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
open class WorkRequest
class OneTimeWorkRequest : WorkRequest()
class PeriodicWorkRequest : WorkRequest()
class OneTimeWorkRequestBuilderImpl {
    fun setConstraints(c: Constraints) = this
    fun setInitialDelay(d: Long, u: TimeUnit) = this
    fun addTag(t: String) = this
    fun build() = OneTimeWorkRequest()
}
class PeriodicWorkRequestBuilderImpl {
    fun setConstraints(c: Constraints) = this
    fun setInitialDelay(d: Long, u: TimeUnit) = this
    fun addTag(t: String) = this
    fun build() = PeriodicWorkRequest()
}
inline fun <reified W : Any> OneTimeWorkRequestBuilder() = OneTimeWorkRequestBuilderImpl()
inline fun <reified W : Any> PeriodicWorkRequestBuilder(repeat: Long, unit: TimeUnit) = PeriodicWorkRequestBuilderImpl()
class WorkManager private constructor() {
    fun enqueueUniqueWork(name: String, policy: ExistingWorkPolicy, req: OneTimeWorkRequest) = this
    fun enqueueUniquePeriodicWork(name: String, policy: ExistingPeriodicWorkPolicy, req: PeriodicWorkRequest) = this
    fun cancelUniqueWork(name: String) = this
    companion object { private val inst = WorkManager(); @JvmStatic fun getInstance(c: Context) = inst }
}
