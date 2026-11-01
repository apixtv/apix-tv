package com.apix.app.util

import android.app.Activity
import android.os.Build

object DisplayRefreshRateHelper {
    /**
     * Restores the system default display mode (preferredDisplayModeId = 0) so the
     * platform and the decoder match the natural frame rate of the stream.
     * Forcing 90/120Hz caused live-stream stutter. Kept under the old name for
     * binary compatibility with existing call sites.
     */
    @JvmStatic
    fun unlockMaxRefreshRate(activity: Activity?) = resetToSystemDefault(activity)

    @JvmStatic
    fun resetToSystemDefault(activity: Activity?) {
        if (activity == null) return
        try {
            val window = activity.window ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val params = window.attributes
                if (params.preferredDisplayModeId != 0 || params.preferredRefreshRate != 0f) {
                    params.preferredDisplayModeId = 0
                    params.preferredRefreshRate = 0f
                    window.attributes = params
                }
            }
        } catch (_: Throwable) {}
    }
}
