package com.apix.desktop

import android.content.Context
import android.content.DesktopApp
import android.content.res.Configuration
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.staticCompositionLocalOf

/** Desktop replacements for androidx.compose.ui.platform.LocalContext / LocalConfiguration. */
val LocalContext = staticCompositionLocalOf<Context> { DesktopApp }
val LocalConfiguration = compositionLocalOf { Configuration() }

/** Toast queue shown by the Windows shell. */
object DesktopToast {
    val message = mutableStateOf<Pair<String, Long>?>(null)
    fun show(text: String, long: Boolean) {
        if (text.isBlank()) return
        val until = System.currentTimeMillis() + if (long) 3500 else 2000
        javax.swing.SwingUtilities.invokeLater { message.value = text to until }
    }
}

/** Back stack for androidx.activity.compose.BackHandler (Escape / Backspace / mouse back). */
object DesktopBack {
    class Entry(val enabled: () -> Boolean, val onBack: () -> Unit)
    private val stack = ArrayList<Entry>()
    @Synchronized fun push(e: Entry) { stack += e }
    @Synchronized fun remove(e: Entry) { stack -= e }
    /** Returns true when some screen consumed the back press. */
    fun dispatch(): Boolean {
        val target = synchronized(this) { stack.lastOrNull { it.enabled() } } ?: return false
        target.onBack(); return true
    }
}

object DesktopNotify {
    fun show(title: String, text: String) {
        runCatching {
            if (!java.awt.SystemTray.isSupported()) return
            val tray = java.awt.SystemTray.getSystemTray()
            val icon = tray.trayIcons.firstOrNull() ?: java.awt.TrayIcon(
                java.awt.image.BufferedImage(16, 16, java.awt.image.BufferedImage.TYPE_INT_ARGB), "APiX"
            ).also { it.isImageAutoSize = true; tray.add(it) }
            icon.displayMessage(title, text, java.awt.TrayIcon.MessageType.INFO)
        }
    }
}
