package com.apix.app.security;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import com.apix.app.ui.screens.ErrorActivity;

import java.io.File;

/**
 * Central ban & error enforcement.
 * Replaces silent exits and process kills with local cache purging
 * and a visible, user-friendly diagnostic ErrorActivity with Telegram support.
 */
public final class Enforcement {

    private Enforcement() {}

    private static final String CACHE_PREFS = "supabase_cache";
    private static final String BAN_PREFS   = "ban_cache";

    // Numeric-only incident codes shown on the lockout screen.
    public static final String CODE_GENERIC   = "27000";
    public static final String CODE_VPN       = "27288";
    public static final String CODE_SIGNATURE = "27301";
    public static final String CODE_ENV       = "27415";
    public static final String CODE_PERMA_BAN = "27520";
    public static final String CODE_TEMP_BAN  = "27633";

    /**
     * Ban state is NEVER stored locally. Every launch asks the server again, so lifting a ban on
     * the server opens the app immediately without clearing app data. Kept for source
     * compatibility; always false.
     */
    public static boolean isBannedCached(Context ctx) {
        return false;
    }

    /** Remove any ban verdict persisted by older builds; only the support link is kept. */
    public static void purgeLegacyBanState(Context ctx) {
        try {
            SharedPreferences sp = ctx.getSharedPreferences(BAN_PREFS, Context.MODE_PRIVATE);
            String tg = sp.getString("telegram_url", null);
            sp.edit().clear().apply();
            if (tg != null) sp.edit().putString("telegram_url", tg).apply();
        } catch (Throwable ignored) {}
    }

    /**
     * Only the Telegram support link (panel configuration, not a ban) is remembered so the
     * lockout screen can offer it even when the server is unreachable.
     */
    public static void cacheVerdict(Context ctx, HandshakeClient.Verdict v) {
        if (v == null) return;
        try {
            if (v.telegramUrl != null && !v.telegramUrl.trim().isEmpty()) {
                ctx.getSharedPreferences(BAN_PREFS, Context.MODE_PRIVATE).edit()
                    .putString("telegram_url", v.telegramUrl.trim())
                    .apply();
            }
        } catch (Throwable ignored) {}
    }

    /** Delete every locally stored channel / category / stream cache. */
    public static void wipeChannelCache(Context ctx) {
        try {
            ctx.getSharedPreferences(CACHE_PREFS, Context.MODE_PRIVATE)
                .edit().clear().apply();
        } catch (Throwable ignored) {}
        try { com.apix.app.SecureCacheManager.clear(ctx); } catch (Throwable ignored) {}
        try {
            ctx.getSharedPreferences("_sc_cache", Context.MODE_PRIVATE).edit().clear().apply();
            ctx.getSharedPreferences("_sc_cache_p", Context.MODE_PRIVATE).edit().clear().apply();
        } catch (Throwable ignored) {}
        try {
            deleteRecursive(new File(ctx.getCacheDir(), "apix_image_cache"));
        } catch (Throwable ignored) {}
        try {
            File files = ctx.getFilesDir();
            if (files != null) {
                for (File f : files.listFiles() != null ? files.listFiles() : new File[0]) {
                    String n = f.getName().toLowerCase();
                    // Never delete downloaded plugins / extensions directory
                    if (n.equals("extensions") || n.equals("plugins")) {
                        continue;
                    }
                    if (n.endsWith(".json") || n.contains("channel") || n.contains("cache") || n.contains("_sc_")) {
                        deleteRecursive(f);
                    }
                }
            }
        } catch (Throwable ignored) {}
    }

    private static void deleteRecursive(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] kids = f.listFiles();
            if (kids != null) for (File k : kids) deleteRecursive(k);
        }
        f.delete();
    }

    /**
     * Full enforcement: cache the verdict, purge decrypted/sensitive cache,
     * and transition safely to ErrorActivity instead of an abrupt kill.
     */
    public static void enforce(Context ctx, HandshakeClient.Verdict v) {
        cacheVerdict(ctx, v);
        wipeChannelCache(ctx);

        String code = CODE_GENERIC;
        String reason = "تم رصد تعارض في بيئة التشغيل أو حظر على هذا الجهاز.";
        String tgUrl = (v != null && v.telegramUrl != null && !v.telegramUrl.isEmpty())
                ? v.telegramUrl : "https://t.me/apix_tv";

        if (v != null) {
            if ("TAMPERED_MOD".equals(v.status)) {
                code = CODE_SIGNATURE;
                reason = "تم رصد عدم تطابق في توقيع التطبيق البرمجي (Signature Mismatch).";
            } else if ("VPN_BLOCK".equals(v.status)) {
                code = CODE_VPN;
                reason = "تم رصد اتصال عبر VPN أو بروكسي غير مصرح به.";
            } else if ("ENVIRONMENT_DANGER".equals(v.status)) {
                code = CODE_ENV;
                reason = "تم رصد أدوات تصحيح أو بيئة غير آمنة.";
            } else if ("PERMA_BAN".equals(v.status) || "BANNED".equals(v.status)) {
                code = CODE_PERMA_BAN;
                reason = "تم تطبيق حظر دائم على هذا الجهاز من قبل الإدارة.";
            } else if ("TEMP_BAN".equals(v.status)) {
                code = CODE_TEMP_BAN;
                reason = "تم تطبيق حظر مؤقت على هذا الجهاز. يرجى المحاولة لاحقاً.";
            }
            if (v.reason != null && !v.reason.trim().isEmpty()) {
                reason = v.reason;
            }
        }

        showErrorScreen(ctx, code, reason, tgUrl);
    }

    /** Display the friendly error & diagnostic screen. */
    public static void showErrorScreen(Context ctx, String code, String reason, String tgUrl) {
        try {
            Intent intent = new Intent(ctx, ErrorActivity.class);
            intent.putExtra("error_code", code != null ? code : CODE_GENERIC);
            intent.putExtra("error_reason", reason != null ? reason : "تم رصد تعارض في بيئة التشغيل.");
            intent.putExtra("telegram_url", tgUrl != null ? tgUrl : "https://t.me/apix_tv");
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            ctx.startActivity(intent);
        } catch (Throwable t) {
            try { android.os.Process.killProcess(android.os.Process.myPid()); } catch (Throwable ignored) {}
        }
    }

    /** Visible lockout for an unauthorized VPN detected while the app is already running. */
    public static void vpnLockout(Context ctx, HandshakeClient.Verdict v) {
        wipeChannelCache(ctx);
        String tg = v != null && v.telegramUrl != null && !v.telegramUrl.isEmpty()
                ? v.telegramUrl
                : ctx.getSharedPreferences(BAN_PREFS, Context.MODE_PRIVATE)
                    .getString("telegram_url", "https://t.me/apix_tv");
        showErrorScreen(ctx, CODE_VPN, "تم رصد اتصال VPN غير مصرح به أثناء التشغيل. تم إيقاف البث ومسح الجلسة.", tg);
    }

    /** Safe cache wipe and lockout screen (no process kill, no stored ban). */
    public static void silentExit(Context ctx) {
        wipeChannelCache(ctx);
        SharedPreferences sp = ctx.getSharedPreferences(BAN_PREFS, Context.MODE_PRIVATE);
        String tg = sp.getString("telegram_url", "https://t.me/apix_tv");
        showErrorScreen(ctx, CODE_GENERIC, "تم رصد تعارض في بيئة التشغيل أو حظر على هذا الجهاز.", tg);
    }
}
