package com.lagradost.cloudstream3

import android.content.Intent
import androidx.activity.result.ActivityResultLauncher
import androidx.fragment.app.FragmentActivity
import com.lagradost.cloudstream3.utils.Event
import java.io.File

/**
 * APiX compatibility shim.
 * The CloudStream engine expects a MainActivity holding global events.
 * APiX keeps its own native activity/player, so only the shared static
 * surface used by the movies engine is reproduced here.
 */
class MainActivity {
    companion object {
        var activityResultLauncher: ActivityResultLauncher<Intent>? = null
        var lastError: String? = null

        /** Reads the crash file written by ExceptionHandler, mirroring CloudStream. */
        fun setLastError(context: android.content.Context) {
            if (lastError != null) return
            val errorFile = context.filesDir.resolve("last_error")
            lastError = if (errorFile.exists() && errorFile.isFile) {
                val text = errorFile.readText(java.nio.charset.Charset.defaultCharset())
                errorFile.delete()
                text
            } else null
        }

        val afterPluginsLoadedEvent = Event<Boolean>()
        val afterRepositoryLoadedEvent = Event<Boolean>()
        val bookmarksUpdatedEvent = Event<Boolean>()
        val reloadHomeEvent = Event<Boolean>()
        val reloadLibraryEvent = Event<Boolean>()

        private val filesToDelete = mutableListOf<File>()

        fun deleteFileOnExit(file: File) {
            synchronized(filesToDelete) { filesToDelete.add(file) }
            try { file.deleteOnExit() } catch (t: Throwable) { }
        }

        fun cleanupFiles() {
            synchronized(filesToDelete) {
                filesToDelete.forEach { runCatching { it.delete() } }
                filesToDelete.clear()
            }
        }

        /** APiX handles navigation natively; engine deep links are ignored. */
        fun handleAppIntentUrl(
            activity: FragmentActivity?,
            str: String?,
            isWebview: Boolean
        ): Boolean = false
    }
}

fun splitUrlParameters(url: String): Map<String, String> {
    val query = url.substringAfter("?", "").substringBefore("#")
    if (query.isBlank()) return emptyMap()
    return query.split("&").mapNotNull { part ->
        val idx = part.indexOf("=")
        if (idx <= 0) null else part.substring(0, idx) to part.substring(idx + 1)
    }.toMap()
}
