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
        // The crash screen runs in its own process and needs none of the startup below.
        val proc = if (android.os.Build.VERSION.SDK_INT >= 28) getProcessName() else ""
        if (proc.endsWith(":crash")) return
        CrashReportActivity.install(this)
        com.apix.app.ui.Home.Movies.data.DashboardRefresh.schedule(applicationContext)
        com.apix.app.security.InterceptionGuard.start(applicationContext)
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
        try { com.apix.app.util.ChannelLogoStore.init(applicationContext) } catch (_: Throwable) {}
        try { RealtimeNotificationManager.start(applicationContext) } catch (_: Throwable) {}
        // Instant, network-free enforcement of a previously cached ban.
        checkCachedBanEarly()
        // Continuously watch for proxy/VPN/Frida turned on AFTER launch.
        registerRuntimeGuard()
    }

    /**
     * Ban state is no longer persisted: every launch asks the server live (see SplashActivity).
     * Only clear leftovers written by older builds so a lifted ban opens the app at once.
     */
    private fun checkCachedBanEarly() {
        try { Enforcement.purgeLegacyBanState(applicationContext) } catch (_: Throwable) {}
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
                com.apix.app.util.DisplayRefresh.apply(activity)
                try { RealtimeNotificationManager.ensureConnected(applicationContext) } catch (_: Throwable) {}
                com.apix.app.security.InterceptionGuard.refresh(applicationContext)
                runRuntimeGuard(activity)
            }
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
                com.apix.app.util.DisplayRefresh.apply(activity)
            }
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
                try { Net.nvpRunGuards() } catch (_: Throwable) {}

                val vpnOn = DeviceIntegrity.isVpnActive(applicationContext)
                if (vpnOn) {
                    val prefs = applicationContext.getSharedPreferences("vpn_cache", MODE_PRIVATE)
                    val blockEnabled = prefs.getBoolean("vpn_block_enabled", false)
                    if (blockEnabled) {
                        val supaUrl = Net.base()
                        val anonKey = Net.anon()
                        if (supaUrl.isNotBlank() && anonKey.isNotBlank()) {
                            try {
                                HandshakeClient.handshake(
                                    applicationContext,
                                    supaUrl,
                                    anonKey,
                                    BuildConfig.VERSION_NAME
                                )
                            } catch (_: Throwable) {}
                        }
                    }
                }
            } catch (_: Throwable) {
            } finally {
                runtimeGuardBusy = false
            }
        }.apply { isDaemon = true }.start()
    }


    override fun newImageLoader(): ImageLoader {
        val okHttp = com.apix.app.security.SecureNetwork.builder()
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