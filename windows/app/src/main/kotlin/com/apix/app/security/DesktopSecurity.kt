@file:Suppress("unused", "UNUSED_PARAMETER")
package com.apix.app.security

import android.content.Context
import okhttp3.OkHttpClient
import java.net.URL
import java.net.URLConnection
import java.util.concurrent.TimeUnit

object DeviceIntegrity {
    /** Same hardware-bound id the Windows gate registers with the VIP code. */
    @JvmStatic fun deviceId(context: Context?): String = com.apix.pc.security.HardwareId.get()
}

object SecureNetwork {
    private val base: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }
    @JvmStatic fun builder(): OkHttpClient.Builder = base.newBuilder()
    @JvmStatic fun open(url: URL): URLConnection = url.openConnection()
}

object Enforcement {
    @JvmStatic fun check(context: Context?): Boolean = true
    /** Logout: drop the cached channel bundle so the next login fetches fresh data. */
    @JvmStatic fun wipeChannelCache(context: Context?) { runCatching { com.apix.pc.data.SecureCache.clear() } }
}
