package com.apix.app;

import android.app.Activity;
import android.content.Context;
import android.util.Log;

/**
 * Safe no-op stub for Rewarded ads after complete AdMob removal.
 * Prevents any runtime or compile errors from legacy calls without bundling Google Play Ads.
 */
public final class RewardedAdHelper {

    private static final String TAG = "RewardedAdHelper";

    public interface Callback {
        /** Called whether the user actually earned the reward, or the ad failed silently. */
        void onFinished(boolean rewarded);
    }

    private RewardedAdHelper() {}

    public static void initIfNeeded(Context ctx, Runnable onReady) {
        if (onReady != null) {
            try { onReady.run(); } catch (Throwable ignored) {}
        }
    }

    public static void initIfNeeded(Context ctx) {
        initIfNeeded(ctx, null);
    }

    public static void preload(Context ctx, String unitId) {
        // No-op: Google Ads SDK completely stripped
    }

    public static void showOrSkip(final Activity activity, final String unitId, final Callback cb) {
        if (cb != null) {
            if (activity != null) {
                activity.runOnUiThread(() -> cb.onFinished(false));
            } else {
                cb.onFinished(false);
            }
        }
    }
}
