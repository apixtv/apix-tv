package com.apix.app;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

public final class AdManager {
    private static final String TAG = "AdManager";
    private static final String PREFS = "ad_prefs";
    private static final String KEY_CUSTOM_ADS = "custom_ads_json";
    private static final String KEY_FORCED_COUNT = "forced_custom_ads_count";
    private static final String KEY_LAST_INDEX = "last_watched_ad_index";
    private static final String KEY_APP_OPEN_DONE = "rewarded_app_open_done";
    private static final String KEY_LOCAL_TRIGGER = "local_ads_trigger";
    private static final String KEY_LOCAL_CHANNEL_LIST = "local_ads_channel_ids";
    private static final String KEY_LOCAL_APP_OPEN_DONE = "local_app_open_done";
    private static final String KEY_LOCAL_FORCE_EXTERNAL = "local_ads_force_external";
    private static final String KEY_NETWORK_FORCE_EXTERNAL = "network_ads_force_external";
    private static final String KEY_APP_OPEN_DONE_AT = "rewarded_app_open_done_at";
    private static final long APP_OPEN_REARM_HOURS = 6L;

    public interface GateCallback { void onAllowed(); }

    private AdManager() {}

    private static boolean isVip(Context ctx) {
        try {
            return new com.apix.app.vip.VipChecker(
                ctx, Net.base(), Net.anon()
            ).isActiveLocally();
        } catch (Throwable t) { return false; }
    }

    public static void refreshCacheAsync(Context context) {
        new Thread(() -> {
            try {
                JSONArray ads = SupabaseDataManager.fetchVisibleCustomAds();
                int forcedCount = SupabaseDataManager.fetchForcedCustomAdsCount();
                JSONObject localCfg = SupabaseDataManager.fetchLocalAdsConfig();
                SharedPreferences sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
                SharedPreferences.Editor ed = sp.edit()
                    .putString(KEY_CUSTOM_ADS, ads.toString())
                    .putInt(KEY_FORCED_COUNT, Math.max(1, forcedCount));
                if (localCfg != null) {
                    ed.putString(KEY_LOCAL_TRIGGER, localCfg.optString("trigger", "app_open"));
                    JSONArray ids = localCfg.optJSONArray("channelIds");
                    ed.putString(KEY_LOCAL_CHANNEL_LIST, ids != null ? ids.toString() : "[]");
                    ed.putBoolean(KEY_LOCAL_FORCE_EXTERNAL, localCfg.optBoolean("forceExternal", false));
                }
                JSONObject adCfg = SupabaseDataManager.fetchAdConfig();
                if (adCfg != null) {
                    ed.putBoolean(KEY_NETWORK_FORCE_EXTERNAL, adCfg.optBoolean("forceExternal", false));
                    ed.putBoolean("ads_enabled", adCfg.optBoolean("adsEnabled", false));
                    ed.putString("ads_gate_mode", adCfg.optString("gateMode", "app_open_each"));
                    // AdMob rewarded preloading removed
                }
                // WebView ads live under their OWN key `web_ads_config` in the
                // dashboard (fields: enabled, externalOnly, skipAfter, url,
                // sellerContactUrl). Read them here so real WebView ads work.
                JSONObject webCfg = SupabaseDataManager.fetchWebAdsConfig();
                if (webCfg != null) {
                    ed.putBoolean("web_ad_enabled",       webCfg.optBoolean("enabled", false));
                    ed.putBoolean("web_ad_external_only", webCfg.optBoolean("externalOnly", true));
                    ed.putString ("web_ad_url",           webCfg.optString("url", ""));
                    ed.putInt    ("web_ad_skip_after",    Math.max(3, webCfg.optInt("skipAfter", 5)));
                    ed.putString ("web_ad_seller_url",    webCfg.optString("sellerContactUrl", ""));
                    // Independent scope toggles (new). Any true triggers the ad
                    // in that context. VIP devices always bypass regardless.
                    ed.putBoolean("web_ad_scope_app_open",         webCfg.optBoolean("scopeAppOpen", false));
                    ed.putBoolean("web_ad_scope_external",         webCfg.optBoolean("scopeExternalLinks", true));
                    ed.putBoolean("web_ad_scope_internal",         webCfg.optBoolean("scopeInternalChannels", false));
                    ed.putBoolean("web_ad_scope_side_only",        webCfg.optBoolean("scopeSideChannelsOnly", false));
                }
                ed.apply();
            } catch (Throwable t) {
                Log.w(TAG, "refreshCacheAsync failed", t);
            }
        }).start();
    }

    // ── App Open Gate ─────────────────────────────────────────────────
    public static void maybeRunAppOpenGate(Activity activity, GateCallback callback) {
        new com.apix.app.vip.VipChecker(activity, Net.base(), Net.anon()).check((active, expiresAt) -> {
            if (active) activity.runOnUiThread(callback::onAllowed);
            else maybeRunAppOpenGateResolved(activity, callback);
        });
    }

    private static void maybeRunAppOpenGateResolved(Activity activity, GateCallback callback) {

        new Thread(() -> {
            // جلب config في الخلفية — لا NetworkOnMainThreadException
            JSONObject freshConfig = null;
            try { freshConfig = SupabaseDataManager.fetchAdConfig(); } catch (Throwable ignored) {}
            final JSONObject fConfig = freshConfig;

            activity.runOnUiThread(() -> {
                SharedPreferences sp = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE);

                // حفظ config الجديد إذا وُجد
                if (fConfig != null) {
                    sp.edit()
                      .putBoolean("ads_enabled", fConfig.optBoolean("adsEnabled", false))
                      .putString("ads_gate_mode", fConfig.optString("gateMode", "app_open_each"))
                      .putString("ads_unit_id", fConfig.optString("rewardedAdUnitId",
                          fConfig.optString("admobRewardedId", "")))
                      .apply();
                }

                // قراءة القيم (من الكاش أو الجديد)
                boolean adsOn = sp.getBoolean("ads_enabled", false);
                String gateMode = sp.getString("ads_gate_mode", "app_open_each");
                String unitId = sp.getString("ads_unit_id", "");

                // إعادة ضبط Rewarded بعد 6 ساعات
                long doneAt = sp.getLong(KEY_APP_OPEN_DONE_AT, 0L);
                if (doneAt > 0L && System.currentTimeMillis() - doneAt > APP_OPEN_REARM_HOURS * 3600_000L) {
                    sp.edit().putBoolean(KEY_APP_OPEN_DONE, false).remove(KEY_APP_OPEN_DONE_AT).apply();
                }

                // إعادة ضبط إعلانات الويب بعد 6 ساعات
                long localDoneAt = sp.getLong("local_app_open_done_at", 0L);
                if (localDoneAt > 0L && System.currentTimeMillis() - localDoneAt > APP_OPEN_REARM_HOURS * 3600_000L) {
                    sp.edit().putBoolean(KEY_LOCAL_APP_OPEN_DONE, false)
                              .remove("local_app_open_done_at").apply();
                }

                Log.d(TAG, "OPEN_GATE: adsOn=" + adsOn + " gateMode=" + gateMode
                    + " unitId=" + (unitId.isEmpty() ? "EMPTY" : "SET")
                    + " appOpenDone=" + sp.getBoolean(KEY_APP_OPEN_DONE, false));

                final String webAdUrl    = getWebAdUrl(fConfig, sp);
                final int    webAdSkip   = getWebAdSkipAfter(fConfig, sp);
                final String sellerUrl   = getSellerUrl(fConfig, sp);

                Runnable afterAll = () -> maybeShowWebAd(activity, sp, "app_open", callback);

                // AdMob stripped: route exclusively through local custom ads then Web Ads (CPM)
                String trigger = sp.getString(KEY_LOCAL_TRIGGER, "app_open");
                boolean localOnAppOpen = "app_open".equalsIgnoreCase(trigger)
                    || "both".equalsIgnoreCase(trigger);
                if (localOnAppOpen && !sp.getBoolean(KEY_LOCAL_APP_OPEN_DONE, false)) {
                    showSequentialAds(activity, () -> {
                        sp.edit()
                          .putBoolean(KEY_LOCAL_APP_OPEN_DONE, true)
                          .putLong("local_app_open_done_at", System.currentTimeMillis())
                          .apply();
                        afterAll.run();
                    });
                } else {
                    afterAll.run();
                }
            });
        }).start();
    }

    // ── Unlock Gate (عند فتح قناة) ────────────────────────────────────
    public static void maybeRunUnlockGate(Activity activity, String channelId, GateCallback callback) {
        maybeRunUnlockGate(activity, channelId, false, callback);
    }

    /** @param isSub true when the opened item is a sub-channel wired to the player. */
    private static volatile long lastVipRefreshAt = 0L;

    public static void maybeRunUnlockGate(Activity activity, String channelId, boolean isSub, GateCallback callback) {
        // Opening a channel must be instant: decide from the encrypted local VIP cache and the
        // ad settings already stored on the device, and refresh the VIP verdict in the
        // background (at most once a minute) so the next tap uses the newest server answer.
        com.apix.app.vip.VipChecker checker = new com.apix.app.vip.VipChecker(activity, Net.base(), Net.anon());
        boolean localVip = checker.isActiveLocally() || isVip(activity);
        long now = System.currentTimeMillis();
        if (now - lastVipRefreshAt > 60_000L) {
            lastVipRefreshAt = now;
            try { checker.check((active, expiresAt) -> { }); } catch (Throwable ignored) { }
        }
        maybeRunUnlockGateResolved(activity, channelId, isSub, localVip, callback);
    }

    private static void maybeRunUnlockGateResolved(Activity activity, String channelId, boolean isSub,
                                                    boolean vip, GateCallback callback) {
        // No network here: the ad settings are synced to SharedPreferences at app start.
        Runnable decide = () -> {
            SharedPreferences sp = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE);

            // The CPM WebView ad respects independent scope toggles
            // (app_open / external / internal / side) AND is fully
            // bypassed for VIP-activated devices — enforced inside maybeShowWebAd.
            final GateCallback webThenDone = () -> {
                if (isSub) maybeShowWebAd(activity, sp, "side", callback);
                else       maybeShowWebAd(activity, sp, "internal", callback);
            };

            if (vip) { webThenDone.onAllowed(); return; }

            String trigger = sp.getString(KEY_LOCAL_TRIGGER, "app_open");
            boolean localOnChannel = "on_channel".equalsIgnoreCase(trigger)
                || "both".equalsIgnoreCase(trigger);
            boolean localFires = localOnChannel && isLocalAdAllowedForChannel(sp, channelId);

            if (localFires) {
                showSequentialAds(activity, webThenDone::onAllowed);
            } else {
                webThenDone.onAllowed();
            }
        };
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) decide.run();
        else activity.runOnUiThread(decide);
    }


    // ── External Gate (روابط خارجية) ──────────────────────────────────
    public static void maybeRunExternalGate(Activity activity, GateCallback callback) {
        new com.apix.app.vip.VipChecker(activity, Net.base(), Net.anon()).check((active, expiresAt) -> {
            if (active) activity.runOnUiThread(callback::onAllowed);
            else maybeRunExternalGateResolved(activity, callback);
        });
    }

    private static void maybeRunExternalGateResolved(Activity activity, GateCallback callback) {

        new Thread(() -> {
            JSONObject freshConfig = null;
            try { freshConfig = SupabaseDataManager.fetchAdConfig(); } catch (Throwable ignored) {}
            final JSONObject fConfig = freshConfig;

            activity.runOnUiThread(() -> {
                SharedPreferences sp = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
                // On external links the WebView ad (externalOnly) runs last.
                final GateCallback webThenDone = () -> maybeShowWebAd(activity, sp, "external", callback);

                boolean localOn = sp.getBoolean(KEY_LOCAL_FORCE_EXTERNAL, false);

                // AdMob stripped: route exclusively through local custom ads then Web Ads
                if (localOn) {
                    showSequentialAds(activity, webThenDone::onAllowed);
                } else {
                    webThenDone.onAllowed();
                }
            });
        }).start();
    }

    private static boolean isLocalAdAllowedForChannel(SharedPreferences sp, String channelId) {
        try {
            String raw = sp.getString(KEY_LOCAL_CHANNEL_LIST, "[]");
            JSONArray arr = new JSONArray(raw);
            if (arr.length() == 0) return true;
            if (channelId == null) return false;
            for (int i = 0; i < arr.length(); i++) {
                if (channelId.equals(arr.optString(i))) return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private static boolean isRewardedGateEnabled(JSONObject config, String mode) {
        if (config == null) return false;
        return config.optBoolean("adsEnabled", false)
            && mode.equalsIgnoreCase(config.optString("gateMode", "app_open_once"));
    }
// ── استخراج إعدادات WebAd من config ─────────────────────────────
    private static String getWebAdUrl(JSONObject config, SharedPreferences sp) {
        if (config != null) {
            String u = config.optString("webAdUrl", "");
            if (!u.isEmpty()) return u;
        }
        return sp.getString("web_ad_url", "");
    }

    private static int getWebAdSkipAfter(JSONObject config, SharedPreferences sp) {
        if (config != null && config.has("webAdSkipAfter"))
            return Math.max(3, config.optInt("webAdSkipAfter", 8));
        return Math.max(3, sp.getInt("web_ad_skip_after", 8));
    }

    private static String getSellerUrl(JSONObject config, SharedPreferences sp) {
        if (config != null) {
            String u = config.optString("sellerUrl", "");
            if (!u.isEmpty()) return u;
        }
        return sp.getString("web_ad_seller_url", "");
    }

    /** True when a real WebView ad is configured (enabled + has URL). */
    private static boolean webAdEnabled(SharedPreferences sp) {
        return sp.getBoolean("web_ad_enabled", false)
            && !sp.getString("web_ad_url", "").trim().isEmpty();
    }

    /**
     * Shows the real WebView ad (from `web_ads_config`) when scope allows.
     * Scopes: "app_open" | "external" | "internal" | "side".
     * VIP devices ALWAYS bypass regardless of scope (product rule).
     * Legacy `externalOnly` toggle is still honored for backwards compatibility
     * when no new scope flags are set at all.
     */
    private static void maybeShowWebAd(Activity activity, SharedPreferences sp, boolean isExternal, GateCallback done) {
        maybeShowWebAd(activity, sp, isExternal ? "external" : "app_open", done);
    }

    private static void maybeShowWebAd(Activity activity, SharedPreferences sp, String scope, GateCallback done) {
        // Hard VIP bypass — activated devices never see the CPM ad.
        if (isVip(activity)) { done.onAllowed(); return; }
        if (!webAdEnabled(sp)) { done.onAllowed(); return; }
        if (!isScopeAllowed(sp, scope)) { done.onAllowed(); return; }
        String url = sp.getString("web_ad_url", "");
        int skip = Math.max(3, sp.getInt("web_ad_skip_after", 5));
        String seller = sp.getString("web_ad_seller_url", "");
        showWebAd(activity, url, skip, seller, done::onAllowed);
    }

    private static boolean isScopeAllowed(SharedPreferences sp, String scope) {
        boolean hasAny = sp.contains("web_ad_scope_app_open")
                || sp.contains("web_ad_scope_external")
                || sp.contains("web_ad_scope_internal")
                || sp.contains("web_ad_scope_side_only");
        // Legacy fallback: only external gate fires the ad when externalOnly=true.
        if (!hasAny) {
            boolean externalOnly = sp.getBoolean("web_ad_external_only", true);
            if ("external".equals(scope)) return true;
            return !externalOnly; // when externalOnly=false, allow everywhere
        }
        boolean sideOnly = sp.getBoolean("web_ad_scope_side_only", false);
        switch (scope) {
            case "app_open": return sp.getBoolean("web_ad_scope_app_open", false);
            case "external": return sp.getBoolean("web_ad_scope_external", true);
            case "internal": return sp.getBoolean("web_ad_scope_internal", false) && !sideOnly;
            case "side":     return sp.getBoolean("web_ad_scope_internal", false)
                                  || sideOnly;
            default:         return false;
        }
    }
    
    private static boolean isLockedChannel(JSONObject config, String channelId) {
        if (config == null || channelId == null) return false;
        JSONArray ids = config.optJSONArray("lockedChannelIds");
        if (ids == null) return false;
        for (int i = 0; i < ids.length(); i++) {
            if (channelId.equals(ids.optString(i))) return true;
        }
        return false;
    }

    public static void showSequentialAds(Activity activity, GateCallback callback) {
        if (isVip(activity)) { callback.onAllowed(); return; }
        SharedPreferences sp = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String raw = sp.getString(KEY_CUSTOM_ADS, "[]");
        int forcedCount = Math.max(1, sp.getInt(KEY_FORCED_COUNT, 1));
        int lastIndex = Math.max(0, sp.getInt(KEY_LAST_INDEX, 0));
        try {
            JSONArray array = new JSONArray(raw);
            if (array.length() == 0) { callback.onAllowed(); return; }
            List<String> urls = new ArrayList<>();
            for (int i = 0; i < forcedCount; i++) {
                int idx = (lastIndex + i) % array.length();
                urls.add(array.getJSONObject(idx).optString("video_url", ""));
            }
            sp.edit().putInt(KEY_LAST_INDEX, (lastIndex + urls.size()) % array.length()).apply();
            Intent intent = new Intent(activity, WebViewActivity.class);
            intent.putExtra("sequential_ad_urls", new JSONArray(urls).toString());
            intent.putExtra("url", "about:blank");
            intent.putExtra("title", "الإعلانات");
            SequentialAdBridge.registerCallback(callback);
            activity.startActivity(intent);
        } catch (Exception e) {
            Log.w(TAG, "showSequentialAds failed", e);
            callback.onAllowed();
        }
    }

    public static void handleUpdateInstall(Activity activity, String url, boolean internalInstall) {
        if (internalInstall) { UpdateInstaller.downloadAndInstall(activity, url); }
        else {
            try { activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); }
            catch (Exception ignored) {}
        }
    }

    // ── Bridge للـ SequentialAds (فيديو m3u8) ────────────────────────
    public static final class SequentialAdBridge {
        private static GateCallback pending;
        private SequentialAdBridge() {}
        public static void registerCallback(GateCallback cb) { pending = cb; }
        public static void complete() {
            if (pending != null) { GateCallback cb = pending; pending = null; cb.onAllowed(); }
        }
    }

    // ── Bridge للـ WebAd (صفحة ويب مع عداد) ─────────────────────────
    public static final class WebAdBridge {
        private static GateCallback pending;
        private WebAdBridge() {}
        public static void register(GateCallback cb) { pending = cb; }
        public static void complete() {
            if (pending != null) { GateCallback cb = pending; pending = null; cb.onAllowed(); }
        }
    }

    // ── عرض إعلان الويب + callback عند التخطي ─────────────────────────
    private static void showWebAd(Activity activity, String url, int skipAfter,
                                   String sellerUrl, GateCallback callback) {
        if (url == null || url.isEmpty()) { callback.onAllowed(); return; }
        WebAdBridge.register(callback);
        WebAdActivity.launchIfEnabled(activity, url, skipAfter, sellerUrl);
    }
}