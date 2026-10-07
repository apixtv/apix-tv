package com.apix.app;

import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import java.util.ArrayList;
import java.util.List;

/** IPTV browser: packages (categories, sports first) on one side, channels on the other. TV-remote friendly. */
public class IptvChannelsActivity extends AppCompatActivity {

    private IptvEngine engine;
    private final List<IptvEngine.Category> cats = new ArrayList<>();
    private final List<IptvEngine.Stream> streams = new ArrayList<>();
    private ArrayAdapter<IptvEngine.Category> catAdapter;
    private ArrayAdapter<IptvEngine.Stream> streamAdapter;
    private TextView status;
    private int requestId = 0;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        engine = IptvEngine.fromPrefs(this);
        if (engine == null) {
            Toast.makeText(this, "فعّل سيرفر IPTV أولاً", Toast.LENGTH_SHORT).show();
            startActivity(new Intent(this, IptvLoginActivity.class));
            finish();
            return;
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#050505"));
        root.setPadding(24, 24, 24, 24);

        EditText search = new EditText(this);
        search.setHint("ابحث داخل سيرفر IPTV...");
        search.setTextColor(Color.WHITE);
        search.setHintTextColor(Color.parseColor("#7C6B50"));
        search.setSingleLine(true);
        root.addView(search, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        status = new TextView(this);
        status.setTextColor(Color.parseColor("#FFD700"));
        status.setGravity(Gravity.CENTER);
        root.addView(status);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        root.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        ListView catList = new ListView(this);
        ListView streamList = new ListView(this);
        catList.setBackgroundColor(Color.parseColor("#15100B"));
        row.addView(catList, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        row.addView(streamList, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 2f));
        setContentView(root);

        catAdapter = new WhiteAdapter<>(cats);
        streamAdapter = new WhiteAdapter<>(streams);
        catList.setAdapter(catAdapter);
        streamList.setAdapter(streamAdapter);

        catList.setOnItemClickListener((p, v, pos, id) -> loadStreams(cats.get(pos)));
        streamList.setOnItemClickListener((p, v, pos, id) -> play(streams.get(pos)));

        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int c, int d) {}
            public void onTextChanged(CharSequence s, int a, int c, int d) {}
            public void afterTextChanged(Editable e) {
                String q = e.toString();
                if (q.trim().length() >= 2) doSearch(q);
            }
        });

        loadCategories();
    }

    private void loadCategories() {
        status.setText("جارٍ جلب الباقات...");
        new Thread(() -> {
            try {
                List<IptvEngine.Category> list = engine.liveCategories();
                runOnUiThread(() -> {
                    cats.clear(); cats.addAll(list); catAdapter.notifyDataSetChanged();
                    status.setText(list.size() + " باقة");
                    if (!list.isEmpty()) loadStreams(list.get(0));
                });
            } catch (Exception e) {
                runOnUiThread(() -> status.setText("تعذر الاتصال بالسيرفر: " + e.getMessage()));
            }
        }).start();
    }

    private void loadStreams(IptvEngine.Category c) {
        final int rid = ++requestId;
        status.setText("جارٍ تحميل " + c.name + "...");
        new Thread(() -> {
            try {
                List<IptvEngine.Stream> list = engine.liveStreams(c.id);
                runOnUiThread(() -> show(rid, list, c.name));
            } catch (Exception e) {
                runOnUiThread(() -> status.setText("فشل التحميل: " + e.getMessage()));
            }
        }).start();
    }

    private void doSearch(String q) {
        final int rid = ++requestId;
        new Thread(() -> {
            try {
                List<IptvEngine.Stream> list = engine.search(q);
                runOnUiThread(() -> show(rid, list, "نتائج البحث"));
            } catch (Exception ignored) {}
        }).start();
    }

    private void show(int rid, List<IptvEngine.Stream> list, String label) {
        if (rid != requestId) return;
        streams.clear(); streams.addAll(list); streamAdapter.notifyDataSetChanged();
        status.setText(label + " — " + list.size() + " قناة");
    }

    private void play(IptvEngine.Stream s) {
        // توجيه التشغيل إلى المشغل الموحد الأصلي ComposeActivity بدلاً من المشغل القديم
        Intent i = new Intent(this, ComposeActivity.class);
        i.putExtra("streamConfig", engine.playerConfigJson(s));
        startActivity(i);
    }

    private class WhiteAdapter<T> extends ArrayAdapter<T> {
        WhiteAdapter(List<T> data) { super(IptvChannelsActivity.this, android.R.layout.simple_list_item_1, data); }
        @Override public View getView(int pos, View cv, ViewGroup parent) {
            View v = super.getView(pos, cv, parent);
            TextView t = v.findViewById(android.R.id.text1);
            t.setTextColor(Color.WHITE);
            t.setTextSize(16);
            return v;
        }
    }
}
