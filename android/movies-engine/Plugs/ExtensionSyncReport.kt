package com.lagradost.cloudstream3.plugins

import android.util.Log

enum class ExtensionDownloadState { CACHED, DOWNLOADED, FAILED, NOT_STARTED }
enum class ExtensionLoadState { LOADED, FAILED, NOT_STARTED }

data class ExtensionOutcome(
    val repository: String,
    val pluginName: String,
    val download: ExtensionDownloadState,
    val load: ExtensionLoadState,
    val reason: String = "",
)

data class ExtensionSyncReport(
    val repositoriesFetched: Int = 0,
    val repositoriesExpected: Int = 0,
    val expectedPlugins: Int = 0,
    val outcomes: List<ExtensionOutcome> = emptyList(),
    val providerCount: Int = 0,
) {
    val downloadedCount: Int get() = outcomes.count { it.download == ExtensionDownloadState.DOWNLOADED }
    val loadedCount: Int get() = outcomes.count { it.load == ExtensionLoadState.LOADED }
    val complete: Boolean get() = repositoriesFetched == repositoriesExpected &&
        expectedPlugins > 0 && loadedCount == expectedPlugins && outcomes.none {
            it.download == ExtensionDownloadState.FAILED || it.download == ExtensionDownloadState.NOT_STARTED
        }
}

/** Preserve useful stack frames without logging request URLs, tokens or exception messages. */
object ExtensionDiagnostics {
    fun label(value: String): String = if (value.contains("://") || value.contains('?') || value.contains('@'))
        "source-${value.hashCode().toUInt().toString(16)}" else value.take(100).replace(Regex("[\\r\\n]"), " ")

    fun failure(stage: String, name: String, error: Throwable) {
        val trace = StringBuilder("$stage: ${label(name)}\n")
        var current: Throwable? = error
        val seen = mutableSetOf<Throwable>()
        while (current != null && seen.add(current)) {
            trace.append(current.javaClass.name).append('\n')
            current.stackTrace.forEach { trace.append("    at ").append(it).append('\n') }
            current = current.cause
        }
        Log.e("ApixExtensions", trace.toString())
    }
}