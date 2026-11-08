package com.apix.app.ui.Home.Movies.engine

import android.util.Log
import java.net.URI

/** Safe diagnostic record: never contains query strings, cookies, authorization or response bodies. */
data class ProviderRunReport(
    val providerId: String,
    val providerName: String,
    val status: Status,
    val stepsCompleted: Int,
    val emittedLinks: Int,
    val elapsedMs: Long,
    val error: String = "",
) {
    enum class Status { SUCCESS, PARTIAL, FAILED, SKIPPED }
}

internal object ProviderDiagnostics {
    private const val TAG = "APiXExtractor"
    private val secretValue = Regex("""(?i)(token|key|cookie|authorization|signature|sig|expires)=([^&\s]+)""")
    private val bearer = Regex("""(?i)Bearer\s+[A-Za-z0-9._~+/=-]+""")

    fun event(provider: ProviderRule, step: String, status: String, detail: String = "") {
        Log.d(TAG, "provider=${safeToken(provider.id)} step=${safeToken(step)} status=$status ${redact(detail).take(180)}")
    }

    fun failure(provider: ProviderRule, error: Throwable) {
        // Exception messages often contain full signed URLs. Log the type, not the raw message.
        Log.w(TAG, "provider=${safeToken(provider.id)} failed: ${error.javaClass.simpleName}: ${redact(error.message.orEmpty()).take(120)}")
    }

    fun redact(value: String): String = bearer.replace(
        secretValue.replace(value) { match -> "${match.groupValues[1]}=<redacted>" },
        "Bearer <redacted>",
    ).replace(Regex("""https?://[^\s]+"""), "<url>")

    private fun safeToken(value: String): String = value.replace(Regex("[^A-Za-z0-9_.-]"), "_").take(64)

    fun safeHost(url: String): String = runCatching { URI(url).host.orEmpty() }.getOrDefault("")
}
