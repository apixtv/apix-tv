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
        com.apix.app.util.DisplayRefreshRateHelper.unlockMaxRefreshRate(this);
        setContentView(R.layout.activity_gate);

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
        android.widget.LinearLayout dialogLayout = new android.widget.LinearLayout(this);
        dialogLayout.setOrientation(android.widget.LinearLayout.VERTICAL);
        dialogLayout.setPadding(40, 20, 40, 20);

        final EditText nameInput = new EditText(this);
        nameInput.setHint("اسم القائمة (اختياري)");
        dialogLayout.addView(nameInput);

        final EditText urlInput = new EditText(this);
        urlInput.setHint("رابط M3U أو كود FGCode (مثال: 232425)");
        dialogLayout.addView(urlInput);

        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("تشغيل قائمة M3U / FGCode")
                .setView(dialogLayout)
                .setPositiveButton("تحميل وتشغيل", (d, w) -> {
                    String urlOrCode = urlInput.getText().toString().trim();
                    String title = nameInput.getText().toString().trim();
                    if (urlOrCode.isEmpty()) {
                        android.widget.Toast.makeText(this, "يرجى إدخال الرابط أو الكود", android.widget.Toast.LENGTH_SHORT).show();
                        return;
                    }
                    android.widget.Toast.makeText(this, "جارٍ جلب القائمة...", android.widget.Toast.LENGTH_SHORT).show();
                    new Thread(() -> {
                        boolean ok = com.apix.app.iptv.M3uPlaylistEngine.loadPlaylistBlocking(this, title, urlOrCode);
                        runOnUiThread(() -> {
                            if (ok) {
                                startActivity(new Intent(GateActivity.this, com.apix.app.iptv.M3uChannelsActivity.class));
                            } else {
                                android.widget.Toast.makeText(this, "فشل جلب القائمة، تحقق من الرابط أو الكود", android.widget.Toast.LENGTH_LONG).show();
                            }
                        });
                    }).start();
                })
                .setNegativeButton("إلغاء", null)
                .show();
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
        startActivity(it);
        finish();
    }

    private void verifyBypassCode(String code) {
        new Thread(() -> {
            try {
                JSONObject cfg = SupabaseDataManager.fetchGateConfig();
                String expected = cfg != null ? cfg.optString("bypassCode", "") : "";
                if (!TextUtils.isEmpty(expected) && expected.equals(code)) {
                    SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
                    sp.edit()
                        .putBoolean(KEY_BYPASS_OK, true)
                        .putString(KEY_BYPASS_CODE, code)
                        .putLong("bypass_at", System.currentTimeMillis())
                        .commit(); // synchronous: Splash must see the flag on next launch
                    runOnUiThread(this::goToMain);
                } else {
                    runOnUiThread(() -> android.widget.Toast.makeText(this, "كود غير صحيح", android.widget.Toast.LENGTH_SHORT).show());
                }
            } catch (Exception e) {
                runOnUiThread(() -> android.widget.Toast.makeText(this, "تعذر التحقق", android.widget.Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    private void goToMain() {
        // A successful dashboard bypass opens the new Home hub.
        // Manual stream entry still goes directly to ComposeActivity above.
        if (isFinishing() || isDestroyed()) return;
        try {
            android.content.SharedPreferences dispSp = getSharedPreferences("apix_display", MODE_PRIVATE);
            String mode = dispSp.getString("app_display_mode", dispSp.getString("mode", "hybrid"));
            Class<?> target = "live".equals(mode) ? ComposeActivity.class
                    : "movies".equals(mode) ? com.lagradost.cloudstream3.apix.ApixLauncherActivity.class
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

    /** Re-validate bypass code against current dashboard value. */
    public static void revalidateBypass(android.content.Context ctx, String currentCode) {
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, MODE_PRIVATE);
        String stored = sp.getString(KEY_BYPASS_CODE, null);
        if (stored == null || !stored.equals(currentCode)) {
            sp.edit().remove(KEY_BYPASS_OK).remove(KEY_BYPASS_CODE).apply();
        }
    }
}
