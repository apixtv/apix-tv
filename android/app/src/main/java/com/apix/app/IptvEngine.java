package com.apix.app;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.InetAddress;
import java.net.URLEncoder;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

import okhttp3.Dns;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * Xtream Codes engine. Resolves the IPTV host through DNS-over-HTTPS
 * (Cloudflare then Google, bootstrap by IP) so ISP DNS blocking/poisoning
 * can't hide the server. No SSL pinning on IPTV hosts by design.
 */
public final class IptvEngine {

    public static final String UA = "IPTVSmartersPlayer";

    public static final class Category {
        public String id, name; public boolean sports;
        @Override public String toString() { return (sports ? "⚽ " : "") + name; }
    }
    public static final class Stream {
        public String id, name, icon, categoryId;
        @Override public String toString() { return name; }
    }

    private final String host, user, pass, fmt;
    private final OkHttpClient client;

    private IptvEngine(String host, String user, String pass, String fmt) {
        this.host = host; this.user = user; this.pass = pass;
        this.fmt = "ts".equalsIgnoreCase(fmt) ? "ts" : "m3u8";
        this.client = new OkHttpClient.Builder()
                .dns(DOH)
                .followRedirects(true).followSslRedirects(true)
                .connectTimeout(12, TimeUnit.SECONDS)
                .readTimeout(25, TimeUnit.SECONDS)
                .build();
    }

    /** Builds the engine from the encrypted iptv_prefs, or null if not configured. */
    public static IptvEngine fromPrefs(Context ctx) {
        SharedPreferences sp = ctx.getSharedPreferences(IptvLoginActivity.PREFS, Context.MODE_PRIVATE);
        if (!sp.getBoolean(IptvLoginActivity.KEY_ACTIVE, false)) return null;
        String h = IptvCredStore.getDec(sp, IptvLoginActivity.KEY_HOST);
        String u = IptvCredStore.getDec(sp, IptvLoginActivity.KEY_USER);
        String p = IptvCredStore.getDec(sp, IptvLoginActivity.KEY_PASS);
        if (h == null || h.isEmpty() || u == null || u.isEmpty()) return null;
        while (h.endsWith("/")) h = h.substring(0, h.length() - 1);
        return new IptvEngine(h, u, p, sp.getString(IptvLoginActivity.KEY_LINK_FMT, "m3u8"));
    }

    private String api(String action, String extra) throws Exception {
        String url = host + "/player_api.php?username=" + enc(user) + "&password=" + enc(pass)
                + "&action=" + action + (extra == null ? "" : extra);
        Request req = new Request.Builder().url(url).header("User-Agent", UA).build();
        try (Response r = client.newCall(req).execute()) {
            if (!r.isSuccessful() || r.body() == null) throw new Exception("HTTP " + r.code());
            return r.body().string();
        }
    }

    public List<Category> liveCategories() throws Exception {
        JSONArray arr = new JSONArray(api("get_live_categories", null));
        List<Category> sports = new ArrayList<>(), rest = new ArrayList<>();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            Category c = new Category();
            c.id = o.optString("category_id");
            c.name = o.optString("category_name", "?").trim();
            c.sports = isSports(c.name);
            (c.sports ? sports : rest).add(c);
        }
        Collections.sort(sports, (a, b) -> a.name.compareToIgnoreCase(b.name));
        Collections.sort(rest, (a, b) -> a.name.compareToIgnoreCase(b.name));
        sports.addAll(rest);
        return sports;
    }

    /** Lazy: only the selected category is fetched. */
    public List<Stream> liveStreams(String categoryId) throws Exception {
        String extra = categoryId == null ? null : "&category_id=" + enc(categoryId);
        JSONArray arr = new JSONArray(api("get_live_streams", extra));
        List<Stream> out = new ArrayList<>();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            Stream s = new Stream();
            s.id = o.optString("stream_id");
            s.name = o.optString("name", "?").trim();
            s.icon = o.optString("stream_icon", "");
            s.categoryId = o.optString("category_id");
            out.add(s);
        }
        return out;
    }

    /** In-server search across all live streams (cached after first call). */
    private List<Stream> all;
    public List<Stream> search(String q) throws Exception {
        if (all == null) all = liveStreams(null);
        String n = q.toLowerCase(Locale.ROOT).trim();
        List<Stream> out = new ArrayList<>();
        for (Stream s : all) if (s.name.toLowerCase(Locale.ROOT).contains(n)) out.add(s);
        return out;
    }

    public String streamUrl(Stream s) {
        return host + "/live/" + user + "/" + pass + "/" + s.id + "." + fmt;
    }

    /** JSON for PlayerActivity's "streamConfig" extra. */
    public String playerConfigJson(Stream s) {
        try {
            JSONObject j = new JSONObject();
            j.put("url", streamUrl(s));
            j.put("title", s.name);
            j.put("actionType", "native");
            JSONObject h = new JSONObject();
            h.put("User-Agent", UA);
            j.put("customHeaders", h);
            return j.toString();
        } catch (Exception e) { return "{}"; }
    }

    static boolean isSports(String n) {
        String l = n.toLowerCase(Locale.ROOT);
        return l.contains("sport") || l.contains("bein") || l.contains("ssc") || l.contains("ad sport")
                || l.contains("رياض") || l.contains("كرة") || l.contains("football") || l.contains("dazn")
                || l.contains("espn") || l.contains("alkass") || l.contains("الكأس");
    }

    private static String enc(String s) {
        try { return URLEncoder.encode(s == null ? "" : s, "UTF-8"); } catch (Exception e) { return s; }
    }

    // ───────── DNS-over-HTTPS shield ─────────
    private static final ConcurrentHashMap<String, List<InetAddress>> DNS_CACHE = new ConcurrentHashMap<>();

    private static final OkHttpClient DOH_CLIENT = new OkHttpClient.Builder()
            .dns(hostname -> {
                // bootstrap DoH endpoints by fixed IP so the ISP resolver is never used
                if (hostname.equals("cloudflare-dns.com"))
                    return java.util.Arrays.asList(InetAddress.getByName("1.1.1.1"), InetAddress.getByName("1.0.0.1"));
                if (hostname.equals("dns.google"))
                    return java.util.Arrays.asList(InetAddress.getByName("8.8.8.8"), InetAddress.getByName("8.8.4.4"));
                return Dns.SYSTEM.lookup(hostname);
            })
            .connectTimeout(6, TimeUnit.SECONDS).readTimeout(6, TimeUnit.SECONDS)
            .build();

    public static final Dns DOH = hostname -> {
        List<InetAddress> c = DNS_CACHE.get(hostname);
        if (c != null) return c;
        if (hostname.matches("[0-9.]+") || hostname.contains(":")) return Dns.SYSTEM.lookup(hostname);
        String[] eps = {"https://cloudflare-dns.com/dns-query", "https://dns.google/resolve"};
        for (String ep : eps) {
            try {
                Request r = new Request.Builder()
                        .url(ep + "?name=" + hostname + "&type=A")
                        .header("Accept", "application/dns-json").build();
                try (Response resp = DOH_CLIENT.newCall(r).execute()) {
                    if (!resp.isSuccessful() || resp.body() == null) continue;
                    JSONArray ans = new JSONObject(resp.body().string()).optJSONArray("Answer");
                    if (ans == null) continue;
                    List<InetAddress> out = new ArrayList<>();
                    for (int i = 0; i < ans.length(); i++) {
                        JSONObject a = ans.getJSONObject(i);
                        if (a.optInt("type") == 1) out.add(InetAddress.getByName(a.getString("data")));
                    }
                    if (!out.isEmpty()) { DNS_CACHE.put(hostname, out); return out; }
                }
            } catch (Exception ignored) {}
        }
        try { return Dns.SYSTEM.lookup(hostname); }
        catch (UnknownHostException e) { throw e; }
    };
}
