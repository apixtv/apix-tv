package com.apix.app;

import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.button.MaterialButton;
import com.google.gson.Gson;

import org.json.JSONObject;

import java.util.HashMap;

/**
 * Front gate screen — manual stream entry + bypass code.
 * Shown before the main app when enabled in dashboard.
 */
public class GateActivity extends AppCompatActivity {

    private static final String PREFS = "gate_prefs";
    private static final String KEY_BYPASS_OK = "bypass_ok";
    private static final String KEY_BYPASS_CODE = "bypass_code_used";

    private EditText nameField, linkField, uaField, refererField, clearKeyField;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        com.apix.app.util.DisplayRefreshRateHelper.resetToSystemDefault(this);
        setContentView(R.layout.activity_gate);
        getWindow().getDecorView().post(() -> com.apix.app.theme.NativeSkin.apply(this));

        nameField = findViewById(R.id.gate_name);
        linkField = findViewById(R.id.gate_link);
        uaField = findViewById(R.id.gate_ua);
        refererField = findViewById(R.id.gate_referer);
        clearKeyField = findViewById(R.id.gate_clearkey);
        TextView subtitleView = findViewById(R.id.gate_subtitle);

        MaterialButton playBtn = findViewById(R.id.gate_play);
        MaterialButton telegramBtn = findViewById(R.id.gate_telegram);
        MaterialButton aboutBtn = findViewById(R.id.gate_about);

        // One-tap play (don't steal focus first)
        playBtn.setFocusable(true);
        playBtn.setFocusableInTouchMode(false);
        playBtn.setOnClickListener(v -> handlePlay());

        // One-tap About (don't steal focus first either)
        aboutBtn.setFocusable(true);
        aboutBtn.setFocusableInTouchMode(false);
        aboutBtn.setOnClickListener(v -> {
            startActivity(new Intent(GateActivity.this, AboutActivity.class));
        });

        MaterialButton iptvBtn = findViewById(R.id.gate_iptv);
        iptvBtn.setOnClickListener(v ->
                startActivity(new Intent(GateActivity.this, IptvLoginActivity.class)));
        MaterialButton m3uBtn = findViewById(R.id.gate_m3u);
        if (m3uBtn != null) {
            m3uBtn.setOnClickListener(v -> showM3uDialog());
        }


        // Fetch gate config from Supabase
        new Thread(() -> {
            try {
                JSONObject cfg = SupabaseDataManager.fetchGateConfig();
                String telegramUrl = cfg != null ? cfg.optString("telegramUrl", "https://t.me/apix_tv") : "https://t.me/apix_tv";
                String title = cfg != null ? cfg.optString("title", "") : "";
                String subtitle = cfg != null ? cfg.optString("subtitle", "") : "";
                runOnUiThread(() -> {
                    if (!TextUtils.isEmpty(title)) ((android.widget.TextView) findViewById(R.id.gate_title)).setText(title);
                    if (!TextUtils.isEmpty(subtitle)) ((android.widget.TextView) findViewById(R.id.gate_subtitle)).setText(subtitle);
                    subtitleView.setVisibility(View.VISIBLE);
                    telegramBtn.setOnClickListener(v -> {
                        try {
                            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(telegramUrl)));
                        } catch (Exception ignored) {}
                    });
                });
            } catch (Exception ignored) {}
        }).start();
    }


    private void showM3uDialog() {
        // The original live page owns import progress, groups, search and playback.
        startActivity(new Intent(this, ComposeActivity.class).putExtra("import_m3u", true));
    }

    private void handlePlay() {
        String input = linkField.getText().toString().trim();
        String name = nameField.getText().toString().trim();

        // Check if this is a bypass code (no link, just digits/text in link or name field)
        // The user said: code goes in any field they choose. We accept it from the link field.
        if (!TextUtils.isEmpty(input) && isLikelyCode(input)) {
            verifyBypassCode(input);
            return;
        }
        // Also accept code from name field as fallback
        if (TextUtils.isEmpty(input) && !TextUtils.isEmpty(name) && isLikelyCode(name)) {
            verifyBypassCode(name);
            return;
        }

        if (TextUtils.isEmpty(input)) {
            android.widget.Toast.makeText(this, "أدخل رابط أو كود الدخول", android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        if (!isHttpMediaUrl(input)) {
            android.widget.Toast.makeText(this, "أدخل رابط فيديو يبدأ بـ http:// أو https:// أو كود تفعيل صحيح", android.widget.Toast.LENGTH_LONG).show();
            return;
        }

        // HTTP/HTTPS URLs are media playback requests only; they do not enter code verification.
        // Build StreamConfig and pass to ComposeActivity
        StreamConfig stream = new StreamConfig();
        stream.url = input;
        stream.title = TextUtils.isEmpty(name) ? "بث يدوي" : name;
        stream.actionType = "native";

        StreamConfig.Headers h = new StreamConfig.Headers();
        h.userAgent = nullIfEmpty(uaField.getText().toString().trim());
        h.referer = nullIfEmpty(refererField.getText().toString().trim());
        stream.headers = h;

        // ClearKey
        String clearKey = clearKeyField.getText().toString().trim();
        if (!TextUtils.isEmpty(clearKey) && clearKey.contains(":")) {
            String[] parts = clearKey.split(":", 2);
            StreamConfig.DrmConfig drm = new StreamConfig.DrmConfig();
            drm.scheme = "clearkey";
            drm.keyId = parts[0].trim();
            drm.key = parts[1].trim();
            stream.drm = drm;
            // Auto-detect dash
            if (input.toLowerCase().contains(".mpd")) stream.actionType = "native";
        }

        String json = new Gson().toJson(stream);
        Intent it = new Intent(this, ComposeActivity.class);
        it.putExtra("streamConfig", json);
        ExternalPlaybackAccess.grant();
        startActivity(it);
        // Keep GateActivity in the back stack so Back returns here to edit the URL.
    }

    private static boolean isHttpMediaUrl(String value) {
        try {
            Uri uri = Uri.parse(value);
            String scheme = uri.getScheme();
            return !TextUtils.isEmpty(uri.getHost())
                    && ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme));
        } catch (Throwable ignored) {
            return false;
        }
    }

    private void verifyBypassCode(String rawCode) {
        final String code = rawCode.trim();

        android.app.ProgressDialog progress = new android.app.ProgressDialog(this);
        progress.setMessage("جاري الاتصال بالسيرفر وفحص الأجهزة المسجلة...");
        progress.setCancelable(false);
        progress.show();

        new Thread(() -> {
            try {
                String deviceId = com.apix.app.security.DeviceIntegrity.deviceId(this);
                String model = android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL;
                JSONObject result = SupabaseDataManager.verifyAccessCode(this, code, deviceId, model);

                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    try { progress.dismiss(); } catch (Throwable ignored) {}

                    if (result != null && result.optBoolean("success", false)) {
                        String username = result.optString("username", "");
                        int count = result.optInt("device_count", 1);
                        int max = result.optInt("max_devices", 1);
                        String welcomeMsg = !TextUtils.isEmpty(username)
                            ? "أهلاً بك " + username + " (" + count + " / " + max + ")"
                            : "تم التحقق بنجاح";
                        android.widget.Toast.makeText(this, welcomeMsg, android.widget.Toast.LENGTH_LONG).show();

                        String expiresAt = result.optString("expires_at", "");
                        String telegramUrl = result.optString("telegram", "https://t.me/apix_tv");
                        SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
                        sp.edit()
                            .putBoolean(KEY_BYPASS_OK, true)
                            .putString(KEY_BYPASS_CODE, code)
                            .putString("vip_username", username)
                            .putString("vip_expires_at", expiresAt)
                            .putString("vip_telegram", telegramUrl)
                            .putInt("vip_device_count", result.has("device_count") ? count : -1)
                            .putInt("vip_max_devices", result.has("max_devices") ? max : -1)
                            .putLong("bypass_at", System.currentTimeMillis())
                            .commit();
                        goToMain();
                    } else {
                        String err = result != null ? result.optString("error", "UNKNOWN") : "UNKNOWN";
                        String msg = result != null ? result.optString("message", "كود غير صحيح") : "تعذر الاتصال بالسيرفر";
                        String telegram = result != null ? result.optString("telegram", "https://t.me/apix_tv") : "https://t.me/apix_tv";

                        if ("MAX_DEVICES_REACHED".equals(err)) {
                            showLimitReachedDialog("اكتمل الحد الأقصى للأجهزة", msg, telegram);
                        } else if ("DEVICE_BANNED".equals(err)) {
                            showLimitReachedDialog("تم حظر هذا الجهاز", msg, telegram);
                        } else if ("EXPIRED".equals(err) || "ACCOUNT_DISABLED".equals(err)) {
                            showLimitReachedDialog("حالة الاشتراك", msg, telegram);
                        } else {
                            android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_SHORT).show();
                        }
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    try { progress.dismiss(); } catch (Throwable ignored) {}
                    android.widget.Toast.makeText(this, "تعذر الاتصال بالسيرفر: " + e.getMessage(), android.widget.Toast.LENGTH_SHORT).show();
                });
            }
        }).start();
    }

    private void showLimitReachedDialog(String title, String message, String telegramUrl) {
        new android.app.AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(message)
            .setCancelable(false)
            .setPositiveButton("التواصل مع المدير (Telegram)", (d, w) -> {
                try {
                    Intent it = new Intent(Intent.ACTION_VIEW, Uri.parse(telegramUrl));
                    startActivity(it);
                } catch (Throwable t) {
                    android.widget.Toast.makeText(this, "الرابط: " + telegramUrl, android.widget.Toast.LENGTH_LONG).show();
                }
            })
            .setNegativeButton("إلغاء", null)
            .show();
    }

    private void goToMain() {
        // A successful dashboard bypass opens the new Home hub.
        // Manual stream entry still goes directly to ComposeActivity above.
        if (isFinishing() || isDestroyed()) return;
        try {
            android.content.SharedPreferences dispSp = getSharedPreferences("apix_display", MODE_PRIVATE);
            String mode = dispSp.getString("app_display_mode", dispSp.getString("mode", "hybrid"));
            Class<?> target = "live".equals(mode) ? ComposeActivity.class
                    : "movies".equals(mode) ? com.apix.app.ui.Home.Movies.ApixLauncherActivity.class
                    : HomeComposeActivity.class;
            Intent it = new Intent(this, target);
            it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(it);
        } catch (Throwable t) {
            // Fallback: never close the app — open the live screen directly.
            startActivity(new Intent(this, ComposeActivity.class));
        }
        finish();
    }

    private static boolean isLikelyCode(String s) {
        // No URL scheme and short → treat as code
        if (s.startsWith("http://") || s.startsWith("https://")) return false;
        return s.length() <= 16 && !s.contains(".") && !s.contains("/");
    }

    private static String nullIfEmpty(String s) {
        return TextUtils.isEmpty(s) ? null : s;
    }

    /** Has the user already entered the correct bypass code before? */
    public static boolean isBypassed(android.content.Context ctx) {
        return ctx.getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(KEY_BYPASS_OK, false);
    }

    /** SHA-256 hex of the trimmed, lower-cased code (matches get_public_gate_config's bypassHash). */
    private static String codeHash(String code) {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] h = md.digest(code.trim().toLowerCase(java.util.Locale.ROOT).getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder(h.length * 2);
            for (byte b : h) sb.append(String.format(java.util.Locale.ROOT, "%02x", b & 0xff));
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    /** Re-validate the saved code against the dashboard's current master-code hash / VIP list. */
    public static void revalidateBypass(android.content.Context ctx, String currentHash) {
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, MODE_PRIVATE);
        String stored = sp.getString(KEY_BYPASS_CODE, null);
        if (stored == null) return;

        // If master code matches
        if (!TextUtils.isEmpty(currentHash) && currentHash.equalsIgnoreCase(codeHash(stored))) {
            return;
        }

        // Check if device is still authorized for this VIP code
        try {
            String deviceId = com.apix.app.security.DeviceIntegrity.deviceId(ctx);
            JSONObject res = SupabaseDataManager.checkVipDeviceStatus(stored, deviceId);
            if (res != null && !res.optBoolean("valid", false)) {
                // Admin removed device or banned it -> revoke access immediately!
                sp.edit().remove(KEY_BYPASS_OK).remove(KEY_BYPASS_CODE).remove("vip_username").apply();
            }
        } catch (Throwable t) {
            // Keep until next online check
        }
    }
}
