package com.apix.app

import android.os.SystemClock
import java.util.concurrent.atomic.AtomicLong

/**
 * One-shot in-process permission for opening a user-supplied media URL.
 *
 * This is intentionally not an Intent extra: ComposeActivity is exported for
 * deep links, so a caller-controlled boolean extra must never authorize the
 * media-only activation-gate exception. Grants expire quickly if launch fails.
 */
object ExternalPlaybackAccess {
    private const val GRANT_LIFETIME_MS = 15_000L
    private val pendingAt = AtomicLong(0L)

    @JvmStatic
    fun grant() {
        pendingAt.set(SystemClock.elapsedRealtime())
    }

    @JvmStatic
    fun consume(): Boolean {
        val issuedAt = pendingAt.getAndSet(0L)
        if (issuedAt <= 0L) return false
        val age = SystemClock.elapsedRealtime() - issuedAt
        return age in 0L..GRANT_LIFETIME_MS
    }
}
