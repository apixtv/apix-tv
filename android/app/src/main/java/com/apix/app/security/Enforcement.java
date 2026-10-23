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

    /** true when the cached verdict marks this device as actively banned. */
    public static boolean isBannedCached(Context ctx) {
        try {
            SharedPreferences sp = ctx.getSharedPreferences(BAN_PREFS, Context.MODE_PRIVATE);
            long lastCheck = sp.getLong("last_check", 0L);
            if (lastCheck == 0L) return false;
            String status = sp.getString("last_status", "ACTIVE");
            if (status == null) return false;
            switch (status) {
                case "BANNED":
                case "PERMA_BAN":
                case "TAMPERED_MOD":
                case "ENVIRONMENT_DANGER":
                    return true;
                case "TEMP_BAN": {
                    String until = sp.getString("ban_until", null);
                    if (until != null && !until.isEmpty()) {
                        try {
                            long u = java.time.Instant.parse(until).toEpochMilli();
                            return System.currentTimeMillis() < u;
                        } catch (Throwable ignored) {}
                    }
                    return System.currentTimeMillis() - lastCheck < 24 * 60 * 60 * 1000L;
                }
                default:
                    return false;
            }
        } catch (Throwable t) {
            return false;
        }
    }

    /** Persist the verdict so future cold-starts enforce without a round-trip. */
    public static void cacheVerdict(Context ctx, HandshakeClient.Verdict v) {
        if (v == null) return;
        try {
            ctx.getSharedPreferences(BAN_PREFS, Context.MODE_PRIVATE).edit()
                .putString("last_status", v.status)
                .putString("ban_until", v.banUntil)
                .putString("ban_reason", v.reason)
                .putString("telegram_url", v.telegramUrl)
                .putLong("last_check", System.currentTimeMillis())
                .apply();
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

        String code = "ERR-849201";
        String reason = "تم رصد تعارض في بيئة التشغيل أو حظر على هذا الجهاز.";
        String tgUrl = (v != null && v.telegramUrl != null && !v.telegramUrl.isEmpty())
                ? v.telegramUrl : "https://t.me/apix_tv";

        if (v != null) {
            if ("TAMPERED_MOD".equals(v.status)) {
                code = "ERR-SIG-901";
                reason = "تم رصد عدم تطابق في توقيع التطبيق البرمجي (Signature Mismatch).";
            } else if ("VPN_BLOCK".equals(v.status)) {
                code = "ERR-VPN-402";
                reason = "تم رصد اتصال عبر VPN أو بروكسي غير مصرح به.";
            } else if ("ENVIRONMENT_DANGER".equals(v.status)) {
                code = "ERR-SEC-503";
                reason = "تم رصد أدوات تصحيح أو بيئة غير آمنة.";
            } else if ("PERMA_BAN".equals(v.status) || "BANNED".equals(v.status)) {
                code = "ERR-BAN-801";
                reason = "تم تطبيق حظر دائم على هذا الجهاز من قبل الإدارة.";
            } else if ("TEMP_BAN".equals(v.status)) {
                code = "ERR-TEMP-301";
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
            intent.putExtra("error_code", code != null ? code : "ERR-849201");
            intent.putExtra("error_reason", reason != null ? reason : "تم رصد تعارض في بيئة التشغيل.");
            intent.putExtra("telegram_url", tgUrl != null ? tgUrl : "https://t.me/apix_tv");
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            ctx.startActivity(intent);
        } catch (Throwable t) {
            try { android.os.Process.killProcess(android.os.Process.myPid()); } catch (Throwable ignored) {}
        }
    }

    /** Replaces silentExit with safe cache wipe and diagnostic redirection. */
    public static void silentExit(Context ctx) {
        wipeChannelCache(ctx);
        SharedPreferences sp = ctx.getSharedPreferences(BAN_PREFS, Context.MODE_PRIVATE);
        String reason = sp.getString("ban_reason", "تم رصد تعارض في بيئة التشغيل أو حظر على هذا الجهاز.");
        String tg = sp.getString("telegram_url", "https://t.me/apix_tv");
        showErrorScreen(ctx, "ERR-849201", reason, tg);
    }
}
