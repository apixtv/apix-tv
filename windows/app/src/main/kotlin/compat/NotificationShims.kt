@file:Suppress("unused", "UNUSED_PARAMETER")
package androidx.core.app

import android.content.Context

/** Desktop notifications go through the system tray when available. */
class NotificationCompat {
    class Builder(val context: Context, val channel: String) {
        private var title = ""; private var text = ""
        fun setSmallIcon(i: Int) = this
        fun setContentTitle(t: CharSequence?) = apply { title = t?.toString().orEmpty() }
        fun setContentText(t: CharSequence?) = apply { text = t?.toString().orEmpty() }
        fun setAutoCancel(b: Boolean) = this
        fun setPriority(p: Int) = this
        fun setContentIntent(p: Any?) = this
        fun setStyle(s: Any?) = this
        fun build() = Notification(title, text)
    }
    class BigTextStyle { fun bigText(t: CharSequence?) = this }
    companion object { const val PRIORITY_DEFAULT = 0; const val PRIORITY_HIGH = 1 }
}
class Notification(val title: String, val text: String)
class NotificationManagerCompat private constructor() {
    fun notify(id: Int, n: Notification) { com.apix.desktop.DesktopNotify.show(n.title, n.text) }
    fun areNotificationsEnabled() = true
    companion object { @JvmStatic fun from(c: Context) = NotificationManagerCompat() }
}
