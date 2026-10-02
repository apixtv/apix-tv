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

    private EditText nameField, hostField, userField, passField;
    private TextView statusView;
    private MaterialButton saveBtn;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_iptv_login);

        nameField = findViewById(R.id.iptv_name);
        hostField = findViewById(R.id.iptv_host);
        userField = findViewById(R.id.iptv_user);
        passField = findViewById(R.id.iptv_pass);
        statusView = findViewById(R.id.iptv_status);
        saveBtn = findViewById(R.id.iptv_save);
        MaterialButton backBtn = findViewById(R.id.iptv_back);

        SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
        nameField.setText(sp.getString(KEY_NAME, ""));
        hostField.setText(sp.getString(KEY_HOST, ""));
        userField.setText(sp.getString(KEY_USER, ""));
        passField.setText(sp.getString(KEY_PASS, ""));

        saveBtn.setOnClickListener(v -> handleSave());
        backBtn.setOnClickListener(v -> finish());
    }

    private void handleSave() {
        String name = nameField.getText().toString().trim();
        String host = normalizeHost(hostField.getText().toString().trim());
        String user = userField.getText().toString().trim();
        String pass = passField.getText().toString().trim();

        if (TextUtils.isEmpty(host) || TextUtils.isEmpty(user) || TextUtils.isEmpty(pass)) {
            Toast.makeText(this, "أكمل الرابط واسم المستخدم وكلمة المرور", Toast.LENGTH_SHORT).show();
            return;
        }
        if (TextUtils.isEmpty(name)) name = "IPTV";
        final String fName = name;

        saveBtn.setEnabled(false);
        showStatus("جارٍ التحقق من السيرفر...");
        new Thread(() -> {
            int result = verify(host, user, pass);
            runOnUiThread(() -> {
                saveBtn.setEnabled(true);
                if (result == 1) {
                    getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                            .putString(KEY_NAME, fName)
                            .putString(KEY_HOST, host)
                            .putString(KEY_USER, user)
                            .putString(KEY_PASS, pass)
                            .putBoolean(KEY_ACTIVE, true)
                            .apply();
                    Toast.makeText(this, "تم حفظ وتفعيل السيرفر", Toast.LENGTH_SHORT).show();
                    finish();
                } else if (result == 0) {
                    showStatus("بيانات الدخول غير صحيحة");
                } else {
                    showStatus("تعذر الاتصال بالسيرفر، تحقق من الرابط");
                }
            });
        }).start();
    }

    /** 1 = ok, 0 = rejected credentials, -1 = network error. */
    private static int verify(String host, String user, String pass) {
        HttpURLConnection c = null;
        try {
            URL url = new URL(host + "/player_api.php?username=" + URLEncoder.encode(user, "UTF-8")
                    + "&password=" + URLEncoder.encode(pass, "UTF-8"));
            c = (HttpURLConnection) url.openConnection();
            c.setConnectTimeout(10000);
            c.setReadTimeout(10000);
            int code = c.getResponseCode();
            if (code != 200) return code == 401 || code == 403 ? 0 : -1;
            java.io.InputStream in = c.getInputStream();
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[4096]; int n;
            while ((n = in.read(buf)) > 0 && out.size() < 65536) out.write(buf, 0, n);
            String body = out.toString("UTF-8");
            return body.contains("\"auth\":1") || body.contains("\"auth\":\"1\"") ? 1 : 0;
        } catch (Exception e) {
            return -1;
        } finally {
            if (c != null) c.disconnect();
        }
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
