package com.apix.app.ui.Home.Movies.data

import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicBoolean

/** One initial lookup and at most one delayed retry, never blocking the video path. */
class SubtitleFetchSchedule<T>(
    private val scope: CoroutineScope,
    private val fetch: suspend () -> List<T>,
    private val onResult: (T) -> Unit,
) {
    private val mutex = Mutex()
    private val received = AtomicBoolean(false)
    private val retryStarted = AtomicBoolean(false)
    private suspend fun attempt() = mutex.withLock {
        try {
            fetch().forEach { received.set(true); onResult(it) }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { /* Captions must never prevent video playback. */ }
    }
    fun start(): Job = scope.launch { attempt() }
    fun videoAvailable() {
        if (!received.get() && retryStarted.compareAndSet(false, true)) scope.launch {
            delay(1_000L)
            // Wait for any in-flight attempt before retrying: no duplicate HTTP work.
            mutex.withLock { }
            if (!received.get()) attempt()
        }
    }
}
