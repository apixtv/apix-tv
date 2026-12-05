@file:Suppress("unused", "UNUSED_PARAMETER")
package android.widget

import android.content.Context

/** Toasts are drawn by the desktop shell (see com.apix.desktop.DesktopToast). */
class Toast private constructor(private val text: String, private val long: Boolean) {
    fun show() { com.apix.desktop.DesktopToast.show(text, long) }
    companion object {
        const val LENGTH_SHORT = 0
        const val LENGTH_LONG = 1
        @JvmStatic fun makeText(context: Context?, text: CharSequence?, duration: Int): Toast = Toast(text?.toString().orEmpty(), duration == LENGTH_LONG)
    }
}
