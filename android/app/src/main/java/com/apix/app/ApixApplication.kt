package com.apix.app

import android.app.Activity
import android.app.Application
import android.os.Bundle
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import coil.request.CachePolicy
import com.apix.app.security.DeviceIntegrity
import com.apix.app.security.Enforcement
import com.apix.app.security.HandshakeClient
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class ApixApplication : Application(), ImageLoaderFactory {

    @Volatile private var runtimeGuardBusy = false

    override fun onCreate() {
        super.onCreate()
        // Mark TV-Box hardware BEFORE loading libv (sec.cpp reads apix.is_tv
        // via getprop and adjusts its silent-kill policy accordingly).
        try {
            val uiMode = (getSystemService(UI_MODE_SERVICE) as? android.app.UiModeManager)?.currentModeType
            val isTv = uiMode == android.content.res.Configuration.UI_MODE_TYPE_TELEVISION ||
                packageManager.hasSystemFeature("android.software.leanback") ||
                packageManager.hasSystemFeature("android.hardware.type.television")
            System.setProperty("apix.is_tv", if (isTv) "1" else "0")
            try { Net.nvpSetTvMode(isTv) } catch (_: Throwable) {}
        } catch (_: Throwable) {}
        // Bind the smart debug-toast dispatcher BEFORE any guard runs.
        try { com.apix.app.security.TostInfo.init(applicationContext) } catch (_: Throwable) {}
        coil.Coil.setImageLoader(newImageLoader())
        try { RewardedAdHelper.initIfNeeded(applicationContext, null) } catch (_: Throwable) {}
        try { RealtimeNotificationManager.start(applicationContext) } catch (_: Throwable) {}
        // Instant, network-free enforcement of a previously cached ban.
        checkCachedBanEarly()
        // Continuously watch for proxy/VPN/Frida turned on AFTER launch.
        registerRuntimeGuard()
    }

    /**
     * If a ban verdict was cached previously, wipe local data and close
     * silently before any UI is shown. No visible kill screen.
     */
    private fun checkCachedBanEarly() {
        // Debug builds defer cached-ban termination until the handshake/guard
        // pipeline has propagated the control-panel diagnostic toggle.
        // Release remains fail-closed and terminates immediately.
        if (BuildConfig.DEBUG) return
        try {
            if (Enforcement.isBannedCached(applicationContext)) {
                Enforcement.wipeChannelCache(applicationContext)
                Enforcement.silentExit(applicationContext)
            }
        } catch (_: Throwable) {}
    }

    /**
     * Detect sniffing tools (system proxy / VPN / Frida / hooks) that the user
     * may enable AFTER pulling channel data. On detection we ask the server to
     * ban the device, then wipe the cached channels and exit silently — the
     * device is recorded server-side and will never pass the handshake again.
     */
    private fun registerRuntimeGuard() {
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                try { RealtimeNotificationManager.ensureConnected(applicationContext) } catch (_: Throwable) {}
                runRuntimeGuard(activity)
            }
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityStarted(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }

    private fun runRuntimeGuard(activity: Activity) {
        if (activity is SplashActivity) return
        if (runtimeGuardBusy) return

        runtimeGuardBusy = true
        Thread {
            try {
                // Native guard is authoritative. Any detected threat terminates
                // from libv.so and this call does not return.
                Net.nvpRunGuards()

                val vpnOn = DeviceIntegrity.isVpnActive(applicationContext)
                if (vpnOn) {
                    val prefs = applicationContext.getSharedPreferences("vpn_cache", MODE_PRIVATE)
                    val blockEnabled = prefs.getBoolean("vpn_block_enabled", false)
                    if (blockEnabled) {
                        val supaUrl = Net.base()
                        val anonKey = Net.anon()
                        if (supaUrl.isBlank() || anonKey.isBlank()) {
                            Net.nvpTerminate("vpn_config")
                            return@Thread
                        }
                        val verdict = HandshakeClient.handshake(
                            applicationContext,
                            supaUrl,
                            anonKey,
                            BuildConfig.VERSION_NAME
                        )
                        if (!"ACTIVE".equals(verdict.status, ignoreCase = true)) {
                            Net.nvpTerminate("vpn_verdict")
                            return@Thread
                        }
                    }
                }
            } finally {
                runtimeGuardBusy = false
            }
        }.apply { isDaemon = true }.start()
    }


    override fun newImageLoader(): ImageLoader {
        val okHttp = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()

        return ImageLoader.Builder(this)
            .okHttpClient(okHttp)
            .memoryCache {
                MemoryCache.Builder(this).maxSizePercent(0.25).build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("apix_image_cache"))
                    .maxSizeBytes(500L * 1024 * 1024)
                    .build()
            }
            .respectCacheHeaders(false)
            .memoryCachePolicy(CachePolicy.ENABLED)
            .diskCachePolicy(CachePolicy.ENABLED)
            .networkCachePolicy(CachePolicy.ENABLED)
            .crossfade(true)
            .build()
    }
}