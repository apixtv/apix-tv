package com.apix.app.ui.Home.Movies.engine

import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

/** Per-provider guard against accidental or malicious recursive/loop-heavy JSON workflows. */
internal class ProviderBudget(
    private val maxSteps: Int = 160,
    private val maxRequests: Int = 80,
) {
    private val steps = AtomicInteger(0)
    private val requests = AtomicInteger(0)

    fun consumeStep() {
        if (steps.incrementAndGet() > maxSteps) throw IOException("Provider workflow step budget exceeded")
    }

    fun consumeRequest() {
        if (requests.incrementAndGet() > maxRequests) throw IOException("Provider HTTP request budget exceeded")
    }

    fun stepCount(): Int = steps.get()
    fun requestCount(): Int = requests.get()
}
