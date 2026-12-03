package com.apix.app.util

import android.app.Activity
import android.os.Build
import android.view.Display

/**
 * Phones with an "automatic / adaptive" refresh rate often drop the app to 60 Hz (or lower)
 * while scrolling, which shows up as small stutters that disappear when the user forces the
 * highest rate in system settings. Ask the system for the highest refresh rate available at
 * the current resolution for every window of the app; the user's battery-saver / system
 * limits still win, so this never forces a mode the device does not allow.
 */
object DisplayRefresh {
    fun apply(activity: Activity) {
        try {
            val window = activity.window ?: return
            val display: Display = (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) activity.display else null)
                ?: @Suppress("DEPRECATION") activity.windowManager.defaultDisplay
                ?: return
            val current = display.mode
            val best = display.supportedModes
                .filter { it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight }
                .maxByOrNull { it.refreshRate } ?: return
            val attrs = window.attributes
            if (attrs.preferredDisplayModeId == best.modeId && attrs.preferredRefreshRate == best.refreshRate) return
            attrs.preferredDisplayModeId = best.modeId
            attrs.preferredRefreshRate = best.refreshRate
            window.attributes = attrs
        } catch (_: Throwable) {
        }
    }
}
