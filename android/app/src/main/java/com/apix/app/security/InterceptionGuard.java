package com.apix.app.security;

import android.content.Context;
import android.content.pm.PackageManager;

/** Local reversible block, not a server ban. Installed packages alone are not evidence of capture. */
public final class InterceptionGuard {
    private InterceptionGuard() {}
    public static final String[] PACKAGES = {
        "com.guoshi.httpcanary", "com.guoshi.httpcanary.premium", "com.minhui.networkcapture",
        "jp.co.because.network.analysis", "com.charles.proxy", "com.egorovandreyrm.pcapremote",
        "app.greyshirts.sslcapture", "com.emanuelef.remote_capture"
    };
    private static volatile boolean blocked;
    private static volatile boolean monitoring;
    public static synchronized void start(Context context) {
        if (monitoring) return;
        monitoring = true;
        Context app = context.getApplicationContext();
        refresh(app);
        Thread monitor = new Thread(() -> {
            while (monitoring) {
                try { Thread.sleep(2000); refresh(app); }
                catch (InterruptedException e) { Thread.currentThread().interrupt(); return; }
                catch (RuntimeException ignored) {}
            }
        }, "NetworkInterceptionMonitor");
        monitor.setDaemon(true);
        monitor.start();
    }
    public static boolean shouldBlock(boolean proxy, boolean vpn, boolean captureTool) { return proxy || (vpn && captureTool); }
    public static boolean isBlocked() { return blocked; }
    public static boolean refresh(Context context) {
        boolean tool = false;
        for (String name : PACKAGES) {
            try { context.getPackageManager().getPackageInfo(name, 0); tool = true; break; }
            catch (PackageManager.NameNotFoundException | SecurityException ignored) {}
        }
        blocked = shouldBlock(DeviceIntegrity.isProxyActive(context), DeviceIntegrity.isVpnActive(context), tool);
        return blocked;
    }
}
