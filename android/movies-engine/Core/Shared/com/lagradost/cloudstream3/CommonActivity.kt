package com.lagradost.cloudstream3

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.annotation.StringRes
import com.lagradost.cloudstream3.utils.UiText
import java.lang.ref.WeakReference

/** APiX: lightweight activity holder + toast helper for the plugin engine. */
object CommonActivity {
    private var _activity: WeakReference<Activity>? = null
    val activity: Activity? get() = _activity?.get()

    fun setActivityInstance(newActivity: Activity?) {
        _activity = WeakReference(newActivity)
    }

    private fun post(text: String?, duration: Int?) {
        if (text.isNullOrBlank()) return
        val ctx = activity ?: CloudStreamApp.context ?: return
        Handler(Looper.getMainLooper()).post {
            try {
                Toast.makeText(ctx, text.trim(), duration ?: Toast.LENGTH_SHORT).show()
            } catch (_: Exception) {
            }
        }
    }

    fun showToast(message: String?, duration: Int? = null) = post(message, duration)

    fun showToast(@StringRes message: Int, duration: Int? = null) {
        val ctx = activity ?: CloudStreamApp.context ?: return
        post(ctx.getString(message), duration)
    }

    fun showToastText(message: UiText?, duration: Int? = null) {
        val ctx = activity ?: CloudStreamApp.context ?: return
        post(message?.asStringNull(ctx), duration)
    }
}
