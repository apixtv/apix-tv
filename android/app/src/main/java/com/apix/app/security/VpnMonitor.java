package com.apix.app.security;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import com.apix.app.BuildConfig;

/**
 * Continuous VPN watch while the player screen is visible. Uses ONLY Android's VPN transport
 * signal (never interface names or ports). When a VPN appears, the server is asked (live) for the
 * observed IP and the admin allowlist; an unauthorized VPN stops playback, wipes the session and
 * opens the numeric-code lockout. Debug builds only show a toast and never terminate.
 */
public final class VpnMonitor {
    private static ConnectivityManager.NetworkCallback callback;
    private static Context appCtx;
    private static volatile boolean checking;
    private static int activeCount = 0;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Runnable POLL = new Runnable() {
        @Override public void run() {
            if (appCtx == null) return;
            if (DeviceIntegrity.isVpnActive(appCtx) || DeviceIntegrity.isProxyActive(appCtx)) evaluate();
            MAIN.postDelayed(this, 8000);
        }
    };

    private VpnMonitor() {}

    public static synchronized void start(Context ctx) {
        if (ctx == null) return;
        activeCount++;
        appCtx = ctx.getApplicationContext();
        if (callback != null) {
            if (DeviceIntegrity.isVpnActive(appCtx) || DeviceIntegrity.isProxyActive(appCtx)) evaluate();
            return;
        }
        try {
            ConnectivityManager cm = (ConnectivityManager) appCtx.getSystemService(Context.CONNECTIVITY_SERVICE);
            NetworkRequest req = new NetworkRequest.Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_VPN)
                    .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                    .build();
            callback = new ConnectivityManager.NetworkCallback() {
                @Override public void onAvailable(Network network) { evaluate(); }
            };
            cm.registerNetworkCallback(req, callback);
        } catch (Throwable ignored) {}
        MAIN.removeCallbacks(POLL);
        MAIN.postDelayed(POLL, 3000);
        if (DeviceIntegrity.isVpnActive(appCtx) || DeviceIntegrity.isProxyActive(appCtx)) evaluate();
    }

    public static synchronized void stop() {
        if (activeCount > 0) activeCount--;
        if (activeCount > 0) return;
        MAIN.removeCallbacks(POLL);
        try {
            if (callback != null && appCtx != null) {
                ((ConnectivityManager) appCtx.getSystemService(Context.CONNECTIVITY_SERVICE))
                        .unregisterNetworkCallback(callback);
            }
        } catch (Throwable ignored) {}
        callback = null;
    }

    private static void evaluate() {
        final Context ctx = appCtx;
        if (ctx == null || checking) return;
        checking = true;
        new Thread(() -> {
            try {
                boolean vpnOn = DeviceIntegrity.isVpnActive(ctx);
                boolean proxyOn = DeviceIntegrity.isProxyActive(ctx);
                if (!vpnOn && !proxyOn) return;
                HandshakeClient.Verdict v = HandshakeClient.handshake(
                        ctx, com.apix.app.Net.base(), com.apix.app.Net.anon(),
                        BuildConfig.VERSION_NAME, false);
                if (v == null || "ERROR".equals(v.status)) return; // server unreachable: do not guess
                boolean blocked = "VPN_BLOCK".equals(v.status)
                        || (v.vpnBlockEnabled && !HandshakeClient.isIpAllowed(v.clientIp, v.vpnAllowedCsv));
                if (!blocked) return;
                final HandshakeClient.Verdict verdict = v;
                MAIN.post(() -> {
                    if (BuildConfig.DEBUG) {
                        Toast.makeText(ctx, "DEBUG: VPN غير مصرح به (لن يتم الإغلاق في Debug)", Toast.LENGTH_LONG).show();
                    } else {
                        stop();
                        Enforcement.vpnLockout(ctx, verdict);
                    }
                });
            } catch (Throwable ignored) {
            } finally {
                checking = false;
            }
        }, "VpnMonitor").start();
    }
}
