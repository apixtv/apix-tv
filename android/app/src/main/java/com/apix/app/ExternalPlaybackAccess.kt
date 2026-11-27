package com.apix.app

import java.util.concurrent.atomic.AtomicBoolean

/**
 * One-shot in-process permission for opening a user-supplied media URL.
 *
 * This is intentionally not an Intent extra: ComposeActivity is exported for
 * deep links, so a caller-controlled boolean extra must never authorize the
 * media-only activation-gate exception.
 */
object ExternalPlaybackAccess {
    private val pending = AtomicBoolean(false)

    @JvmStatic
    fun grant() {
        pending.set(true)
    }

    @JvmStatic
    fun consume(): Boolean = pending.getAndSet(false)
}
