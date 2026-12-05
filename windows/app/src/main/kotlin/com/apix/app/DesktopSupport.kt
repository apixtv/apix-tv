@file:Suppress("unused", "UNUSED_PARAMETER")
package com.apix.app

import android.content.Context

/** Values the shared movie engines read from Android's BuildConfig, taken from the Windows config. */
object BuildConfig {
    @JvmField val WORKER_URL: String = com.apix.pc.data.ApixConfig.baseUrl
    @JvmField val CLOUD_URL: String = com.apix.pc.data.ApixConfig.value("CLOUD_URL")
    @JvmField val DEBUG: Boolean = false
    @JvmField val VERSION_NAME: String = System.getProperty("jpackage.app-version") ?: "2.0"
}

object Net {
    /** Certificate pins are enforced by the native Android layer; the desktop TLS stack verifies the chain. */
    @JvmStatic fun verifyPins(connection: java.net.URLConnection) {}
}

object PayloadCipher {
    @JvmStatic fun decryptEnvelope(json: String): String = com.apix.pc.data.PayloadCipher.decryptEnvelope(json)
}

object NotificationService {
    @JvmStatic fun createNotificationChannel(context: Context) {}
}

/** Android activities referenced by shared code. On desktop the shell handles navigation. */
class ComposeActivity
class PlayerActivity
class GateActivity
