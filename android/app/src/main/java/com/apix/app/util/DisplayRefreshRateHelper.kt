package com.apix.app.util

import android.app.Activity
import android.os.Build
import android.view.Surface

object DisplayRefreshRateHelper {
    /**
     * Unlocks maximum refresh rate supported by the current display (e.g. 90Hz, 120Hz, 144Hz)
     * preventing sudden frame rate drops.
     */
    @JvmStatic
    fun unlockMaxRefreshRate(activity: Activity?) {
        if (activity == null) return
        try {
            val window = activity.window ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                @Suppress("DEPRECATION")
                val display = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    activity.display
                } else {
                    activity.windowManager.defaultDisplay
                }
                val modes = display?.supportedModes
                if (!modes.isNullOrEmpty()) {
                    var bestMode = modes[0]
                    var maxRate = bestMode.refreshRate
                    for (mode in modes) {
                        if (mode.refreshRate > maxRate) {
                            maxRate = mode.refreshRate
                            bestMode = mode
                        }
                    }
                    val params = window.attributes
                    params.preferredDisplayModeId = bestMode.modeId
                    window.attributes = params

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        try {
                            window.setFrameRate(maxRate, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT)
                        } catch (_: Throwable) {}
                    }
                }
            }
        } catch (_: Throwable) {}
    }
}
