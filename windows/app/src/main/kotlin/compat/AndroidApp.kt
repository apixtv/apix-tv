@file:Suppress("unused", "UNUSED_PARAMETER")
package android.app

import android.content.Context

open class Application : Context()
open class Activity : Context() {
    open val isFinishing: Boolean get() = false
    open val isDestroyed: Boolean get() = false
    open fun finish() {}
    open fun runOnUiThread(r: Runnable) { javax.swing.SwingUtilities.invokeLater(r) }
}
