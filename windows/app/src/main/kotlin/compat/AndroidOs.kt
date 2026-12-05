@file:Suppress("unused", "UNUSED_PARAMETER")
package android.os

import javax.swing.SwingUtilities

/** Main looper = the Swing/Compose UI thread. */
class Looper private constructor() {
    companion object {
        private val main = Looper()
        @JvmStatic fun getMainLooper(): Looper = main
        @JvmStatic fun myLooper(): Looper? = if (SwingUtilities.isEventDispatchThread()) main else null
    }
    val thread: Thread get() = Thread.currentThread()
}

open class Handler(looper: Looper? = null) {
    private val timer = java.util.Timer("apix-handler", true)
    private val pending = java.util.concurrent.ConcurrentHashMap<Runnable, java.util.TimerTask>()
    fun post(r: Runnable): Boolean { SwingUtilities.invokeLater(r); return true }
    fun postDelayed(r: Runnable, delayMs: Long): Boolean {
        val task = object : java.util.TimerTask() {
            override fun run() { pending.remove(r); SwingUtilities.invokeLater(r) }
        }
        pending[r] = task
        timer.schedule(task, delayMs.coerceAtLeast(0))
        return true
    }
    fun removeCallbacks(r: Runnable) { pending.remove(r)?.cancel() }
    fun removeCallbacksAndMessages(token: Any?) { pending.values.forEach { it.cancel() }; pending.clear() }
}

object Build {
    @JvmField val MANUFACTURER = "Windows"
    @JvmField val MODEL = "PC"
    @JvmField val BRAND = "Windows"
    @JvmField val DEVICE = "pc"
    object VERSION { @JvmField val SDK_INT = 34; @JvmField val RELEASE = "14" }
    object VERSION_CODES { const val LOLLIPOP = 21; const val M = 23; const val N = 24; const val O = 26; const val P = 28; const val Q = 29; const val R = 30; const val S = 31; const val TIRAMISU = 33 }
}

object SystemClock {
    @JvmStatic fun elapsedRealtime(): Long = System.nanoTime() / 1_000_000
    @JvmStatic fun uptimeMillis(): Long = System.nanoTime() / 1_000_000
}

class Bundle
