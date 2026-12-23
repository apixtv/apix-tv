package com.apix.app;

import android.content.SharedPreferences;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.button.MaterialButton;

import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;

/** IPTV (Xtream Codes) server login: stores credentials in "iptv_prefs" after a basic check. */
public class IptvLoginActivity extends AppCompatActivity {

    public static final String PREFS = "iptv_prefs";
    public static final String KEY_NAME = "name";
    public static final String KEY_HOST = "host";
    public static final String KEY_USER = "username";
    public static final String KEY_PASS = "password";
    public static final String KEY_ACTIVE = "active";
    public static final String KEY_EXP_DATE = "iptv_expiry_date";
    public static final String KEY_EXP_DAYS = "iptv_expiry_days";
    public static final String KEY_MAX_CONN = "iptv_max_conn";
    public static final String KEY_ACTIVE_CONN = "iptv_active_conn";
    public static final String KEY_LINK_FMT = "iptv_link_format"; // "m3u8" or "ts"

    private EditText nameField, hostField, userField, passField;
    private TextView statusView;
    private MaterialButton saveBtn;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_iptv_login);
        getWindow().getDecorView().post(() -> com.apix.app.theme.NativeSkin.apply(this));

        nameField = findViewById(R.id.iptv_name);
        hostField = findViewById(R.id.iptv_host);
        userField = findViewById(R.id.iptv_user);
        passField = findViewById(R.id.iptv_pass);
        statusView = findViewById(R.id.iptv_status);
        saveBtn = findViewById(R.id.iptv_save);
        MaterialButton backBtn = findViewById(R.id.iptv_back);

        SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
        nameField.setText(sp.getString(KEY_NAME, ""));
        hostField.setText(IptvCredStore.getDec(sp, KEY_HOST));
        userField.setText(IptvCredStore.getDec(sp, KEY_USER));
        passField.setText(IptvCredStore.getDec(sp, KEY_PASS));

        saveBtn.setOnClickListener(v -> handleSave());
        backBtn.setOnClickListener(v -> finish());
    }

    private void handleSave() {
        String name = nameField.getText().toString().trim();
        final String hostInput = normalizeHost(hostField.getText().toString().trim());
        String user = userField.getText().toString().trim();
        String pass = passField.getText().toString().trim();

        if (TextUtils.isEmpty(hostInput) || TextUtils.isEmpty(user) || TextUtils.isEmpty(pass)) {
            Toast.makeText(this, "أكمل الرابط واسم المستخدم وكلمة المرور", Toast.LENGTH_SHORT).show();
            return;
        }
        if (TextUtils.isEmpty(name)) name = "IPTV";
        final String fName = name;

        saveBtn.setEnabled(false);
        showStatus("جارٍ التحقق من السيرفر...");
        final String rawHost = hostField.getText().toString().trim();
        new Thread(() -> {
            final String host = resolveServerCode(rawHost, hostInput);
            VerifyResult result = verify(host, user, pass);
            runOnUiThread(() -> {
                saveBtn.setEnabled(true);
                if (result.ok == 1) {
                    SharedPreferences.Editor ed = getSharedPreferences(PREFS, MODE_PRIVATE).edit();
                    ed.putString(KEY_NAME, fName);
                    IptvCredStore.putEnc(ed, KEY_HOST, host);
                    IptvCredStore.putEnc(ed, KEY_USER, user);
                    IptvCredStore.putEnc(ed, KEY_PASS, pass);
                    ed.putBoolean(KEY_ACTIVE, true);
                    ed.putString("iptv_mode", "iptv");
                    ed.putString(KEY_EXP_DATE, result.expDate == null ? "" : result.expDate);
                    ed.putLong(KEY_EXP_DAYS, result.daysLeft);
                    ed.putInt(KEY_MAX_CONN, result.maxConn);
                    ed.putInt(KEY_ACTIVE_CONN, result.activeConn);
                    // Preserve user-chosen link format if set, default to m3u8
                    if (!getSharedPreferences(PREFS, MODE_PRIVATE).contains(KEY_LINK_FMT)) {
                        ed.putString(KEY_LINK_FMT, "m3u8");
                    }
                    ed.apply();
                    StringBuilder msg = new StringBuilder("تم حفظ وتفعيل السيرفر");
                    if (result.daysLeft >= 0 && result.daysLeft < 7) {
                        msg.append(" — تنبيه: ينتهي الاشتراك خلال ")
                           .append(result.daysLeft).append(" يوم");
                    }
                    if (result.maxConn > 0 && result.activeConn >= result.maxConn) {
                        msg.append(" — جميع الاتصالات مستخدمة الآن");
                    }
                    Toast.makeText(this, msg.toString(), Toast.LENGTH_LONG).show();
                    // Same original UI: open the 3-tile home (Live / Movies / Settings).
                    android.content.Intent home = new android.content.Intent(this, HomeComposeActivity.class);
                    home.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK | android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK);
                    startActivity(home);
                    finish();
                } else if (result.ok == 0) {
                    showStatus("بيانات الدخول غير صحيحة");
                } else {
                    showStatus("تعذر الاتصال بالسيرفر، تحقق من الرابط");
                }
            });
        }).start();
    }

    private static final class VerifyResult {
        int ok;                 // 1 ok, 0 rejected, -1 network
        String expDate;         // formatted yyyy-MM-dd or null
        long daysLeft = -1;     // -1 unknown / unlimited
        int maxConn = 0;        // 0 unknown / unlimited
        int activeConn = 0;
    }

    /** Xtream Codes player_api.php probe + subscription details. */
    private static VerifyResult verify(String host, String user, String pass) {
        VerifyResult r = new VerifyResult();
        HttpURLConnection c = null;
        try {
            URL url = new URL(host + "/player_api.php?username=" + URLEncoder.encode(user, "UTF-8")
                    + "&password=" + URLEncoder.encode(pass, "UTF-8"));
            c = (HttpURLConnection) com.apix.app.security.SecureNetwork.open(url);
            c.setConnectTimeout(10000);
            c.setReadTimeout(10000);
            c.setRequestProperty("User-Agent", "IPTVSmartersPlayer");
            int code = c.getResponseCode();
            if (code != 200) { r.ok = (code == 401 || code == 403) ? 0 : -1; return r; }
            java.io.InputStream in = c.getInputStream();
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[4096]; int n;
            while ((n = in.read(buf)) > 0 && out.size() < 262144) out.write(buf, 0, n);
            String body = out.toString("UTF-8");
            boolean ok = body.contains("\"auth\":1") || body.contains("\"auth\":\"1\"");
            if (!ok) { r.ok = 0; return r; }
            r.ok = 1;
            // Lightweight extraction (avoids pulling a JSON dep):
            String exp = extract(body, "\"exp_date\":");
            if (exp != null && !"null".equalsIgnoreCase(exp) && !exp.isEmpty()) {
                try {
                    long ts = Long.parseLong(exp.replace("\"", ""));
                    java.util.Date d = new java.util.Date(ts * 1000L);
                    r.expDate = new java.text.SimpleDateFormat("yyyy-MM-dd",
                            java.util.Locale.US).format(d);
                    r.daysLeft = Math.max(0,
                            (ts * 1000L - System.currentTimeMillis()) / 86_400_000L);
                } catch (NumberFormatException ignore) {}
            }
            String mx = extract(body, "\"max_connections\":");
            if (mx != null && !"null".equalsIgnoreCase(mx) &&
                    !"\"unlimited\"".equalsIgnoreCase(mx)) {
                try { r.maxConn = Integer.parseInt(mx.replace("\"", "")); }
                catch (NumberFormatException ignore) {}
            }
            String ac = extract(body, "\"active_cons\":");
            if (ac != null && !"null".equalsIgnoreCase(ac)) {
                try { r.activeConn = Integer.parseInt(ac.replace("\"", "")); }
                catch (NumberFormatException ignore) {}
            }
            return r;
        } catch (Exception e) {
            r.ok = -1; return r;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    /** Grab the raw token following `key` up to the next comma or closing brace. */
    private static String extract(String body, String key) {
        int i = body.indexOf(key);
        if (i < 0) return null;
        int start = i + key.length();
        int end = start;
        while (end < body.length()) {
            char ch = body.charAt(end);
            if (ch == ',' || ch == '}' || ch == '\n') break;
            end++;
        }
        return body.substring(start, end).trim();
    }

    /**
     * Server code alias: if the user typed a short code (e.g. "1", "VIP1") instead
     * of a URL, look it up in the panel's gateConfig.iptvServers so the real
     * server address never has to be shared with subscribers.
     */
    private static String resolveServerCode(String raw, String fallback) {
        if (raw == null || raw.contains(".") || raw.contains(":") || raw.contains("/")) return fallback;
        try {
            org.json.JSONObject cfg = SupabaseDataManager.fetchGateConfig();
            org.json.JSONArray arr = cfg != null ? cfg.optJSONArray("iptvServers") : null;
            if (arr == null) return fallback;
            for (int i = 0; i < arr.length(); i++) {
                org.json.JSONObject s = arr.optJSONObject(i);
                if (s == null || !s.optBoolean("enabled", true)) continue;
                if (raw.equalsIgnoreCase(s.optString("code"))) {
                    String url = s.optString("url", "");
                    if (!url.isEmpty()) return normalizeHost(url);
                }
            }
        } catch (Exception ignored) {}
        return fallback;
    }

    private static String normalizeHost(String h) {
        if (TextUtils.isEmpty(h)) return h;
        if (!h.startsWith("http://") && !h.startsWith("https://")) h = "http://" + h;
        while (h.endsWith("/")) h = h.substring(0, h.length() - 1);
        return h;
    }

    private void showStatus(String msg) {
        statusView.setText(msg);
        statusView.setVisibility(View.VISIBLE);
    }

    public static boolean isActive(android.content.Context ctx) {
        return ctx.getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(KEY_ACTIVE, false);
    }
}
