package com.apix.app;

import android.util.Log;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * Smart Stream Resolver.
 * Resolves JSON/API wrapper URLs while preserving the first playable URL found.
 * Nested subtitle, logo, poster or thumbnail URLs must never replace the stream URL.
 */
public final class DynamicStreamResolver {

    private static final String TAG = "DynRes";
    private static final int TIMEOUT_MS = 7000;
    private static final int MAX_ATTEMPTS = 4;
    private static final long[] BACKOFF_MS = { 0L, 400L, 900L, 1700L };
    private static final String DEFAULT_UA =
            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Mobile";

    // Specific media keys rank ahead of generic "url"/"src" keys, which are
    // frequently also used for poster, logo, thumbnail and subtitle resources.
    private static final String[] URL_KEYS = {
            "stream_url", "streamUrl", "play_url", "playUrl", "manifestUrl",
            "mediaUrl", "videoUrl", "hls", "dash", "stream", "manifest",
            "media", "file", "video", "source", "src", "link", "url"
    };
    private static final String[] UA_KEYS = { "userAgent", "user_agent", "User-Agent", "ua" };
    private static final String[] REF_KEYS = { "Referer", "referer", "referrer", "Referrer" };
    private static final String[] HDR_KEYS = { "otherHeaders", "headers", "extraHeaders", "requestHeaders" };

    public static class Resolved {
        public String url;
        public String userAgent;
        public String referer;
        public Map<String, String> headers = new HashMap<>();
        public boolean forceHls;
        public boolean resolved;
        private int selectedUrlRank = Integer.MAX_VALUE;
    }

    private static final class UrlCandidate {
        final String key;
        final String value;
        final int rank;

        UrlCandidate(String key, String value, int rank) {
            this.key = key;
            this.value = value;
            this.rank = rank;
        }
    }

    private DynamicStreamResolver() {}

    public static Resolved resolve(String rawUrl) {
        Resolved out = new Resolved();
        if (rawUrl == null || rawUrl.isEmpty()) {
            out.url = "";
            return out;
        }

        String workingUrl = rawUrl.contains("|") ? rawUrl.split("\\|", 2)[0] : rawUrl;
        out.url = workingUrl;
        if (looksLikeHls(workingUrl)) out.forceHls = true;
        if (!shouldProbe(workingUrl)) return out;

        for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
            if (attempt > 0) {
                try {
                    Thread.sleep(BACKOFF_MS[attempt]);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    return out;
                }
            }
            try {
                if (probeOnce(workingUrl, out)) {
                    out.resolved = true;
                    return out;
                }
            } catch (Exception e) {
                Log.w(TAG, "attempt " + (attempt + 1) + " failed: " + e.getMessage());
            }
        }

        Log.w(TAG, "all " + MAX_ATTEMPTS + " resolver attempts failed for: " + workingUrl);
        return out;
    }

    private static boolean probeOnce(String url, Resolved out) throws Exception {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) com.apix.app.security.SecureNetwork.open(new URL(url));
            conn.setConnectTimeout(TIMEOUT_MS);
            conn.setReadTimeout(TIMEOUT_MS);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", DEFAULT_UA);
            conn.setRequestProperty("Accept", "application/json,text/plain,*/*");

            int code = conn.getResponseCode();
            if (code < 200 || code >= 400) return false;

            String contentType = conn.getContentType();
            boolean jsonHinted = contentType != null &&
                    contentType.toLowerCase().contains("json");

            String body = readBoundedBody(conn.getInputStream(), 128 * 1024);
            if (body == null || body.isEmpty()) return false;

            String trimmed = body.trim();
            if (trimmed.startsWith("#EXTM3U") || trimmed.contains("#EXT-X-STREAM-INF") || trimmed.contains("#EXT-X-TARGETDURATION")) {
                out.forceHls = true;
                return true;
            }
            if (!jsonHinted && !(trimmed.startsWith("{") || trimmed.startsWith("["))) {
                return false;
            }

            JsonElement element = JsonParser.parseString(trimmed);
            boolean[] urlFound = { false };
            return walkAndExtract(element, out, 0, urlFound, null);
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /** Walk all nodes for headers, but only the first valid URL may become the stream URL. */
    private static boolean walkAndExtract(
            JsonElement element,
            Resolved out,
            int depth,
            boolean[] urlFound,
            String parentKey) {
        if (element == null || depth > 8) return false;
        boolean found = false;

        if (element.isJsonObject()) {
            JsonObject object = element.getAsJsonObject();
            UrlCandidate candidate = findUrlCandidate(object);
            if (!isNonStreamContainer(parentKey) && candidate != null &&
                    looksLikeStreamUrl(candidate.value) && candidate.rank < out.selectedUrlRank) {
                out.url = candidate.value;
                out.selectedUrlRank = candidate.rank;
                out.forceHls = looksLikeHls(candidate.value);
                urlFound[0] = true;
                found = true;
            }

            String userAgent = firstNonEmpty(object, UA_KEYS);
            if (userAgent != null && out.userAgent == null) out.userAgent = userAgent;
            String referer = firstNonEmpty(object, REF_KEYS);
            if (referer != null && out.referer == null) out.referer = referer;

            JsonElement headersElement = pickElement(object, HDR_KEYS);
            if (headersElement != null) extractHeaders(headersElement, out.headers);

            for (Map.Entry<String, JsonElement> entry : object.entrySet()) {
                if (walkAndExtract(entry.getValue(), out, depth + 1, urlFound, entry.getKey())) {
                    found = true;
                }
            }
        } else if (element.isJsonArray()) {
            JsonArray array = element.getAsJsonArray();
            for (JsonElement child : array) {
                if (walkAndExtract(child, out, depth + 1, urlFound, parentKey)) {
                    found = true;
                }
            }
        }
        return found || urlFound[0];
    }

    private static void extractHeaders(JsonElement element, Map<String, String> headers) {
        if (element.isJsonPrimitive()) {
            parseEncodedHeaders(element.getAsString(), headers);
        } else if (element.isJsonObject()) {
            for (Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) {
                if (entry.getValue().isJsonPrimitive()) {
                    if (!headers.containsKey(entry.getKey())) {
                        headers.put(entry.getKey(), entry.getValue().getAsString());
                    }
                }
            }
        } else if (element.isJsonArray()) {
            for (JsonElement child : element.getAsJsonArray()) {
                if (child.isJsonObject()) extractHeaders(child, headers);
            }
        }
    }

    private static boolean isNonStreamContainer(String key) {
        if (key == null) return false;
        String lower = key.toLowerCase();
        return lower.contains("subtitle") || lower.contains("caption") ||
                lower.contains("poster") || lower.contains("thumbnail") ||
                lower.contains("thumb") || lower.contains("logo") ||
                lower.contains("image") || lower.contains("avatar") ||
                lower.contains("cover") || lower.contains("icon") ||
                lower.contains("preview");
    }

    private static boolean looksLikeStreamUrl(String value) {
        if (value == null || value.length() < 8) return false;
        String lower = value.toLowerCase();
        return lower.startsWith("http://") || lower.startsWith("https://");
    }

    private static boolean shouldProbe(String url) {
        if (url == null) return false;
        String lower = url.toLowerCase();
        int queryIndex = lower.indexOf('?');
        int hashIndex = lower.indexOf('#');
        int cutIndex = -1;
        if (queryIndex != -1 && hashIndex != -1) cutIndex = Math.min(queryIndex, hashIndex);
        else if (queryIndex != -1) cutIndex = queryIndex;
        else if (hashIndex != -1) cutIndex = hashIndex;

        String pathOnly = cutIndex != -1 ? lower.substring(0, cutIndex) : lower;
        if (pathOnly.endsWith(".m3u8") || pathOnly.endsWith(".css") || lower.contains(".m3u8") ||
                pathOnly.endsWith(".txt") || lower.contains(".txt?")) return false;
        if (pathOnly.endsWith(".mpd") || lower.contains(".mpd")) return false;
        if (pathOnly.endsWith(".ts") || lower.contains(".ts?") ||
                lower.contains(".ts&") || pathOnly.endsWith(".mp4") ||
                pathOnly.endsWith(".m4s") || pathOnly.endsWith(".aac")) return false;
        return true;
    }

    private static boolean looksLikeHls(String url) {
        if (url == null) return false;
        String lower = url.toLowerCase();
        String pathOnly = lower.split("[?#]", 2)[0];
        return pathOnly.endsWith(".css") || lower.contains(".m3u8") || lower.contains("#hls") || lower.contains("/hls/")
                || lower.contains("master.txt") || lower.contains("playlist.txt") || lower.contains(".txt")
                || lower.contains("/media/") || lower.contains("aniembed") || lower.contains("animeembed");
    }

    private static String readBoundedBody(InputStream input, int maxChars) throws Exception {
        BufferedReader reader = new BufferedReader(
                new InputStreamReader(input, StandardCharsets.UTF_8));
        StringBuilder builder = new StringBuilder();
        char[] buffer = new char[2048];
        int total = 0;
        int count;
        while ((count = reader.read(buffer)) > 0) {
            int remaining = maxChars - total;
            if (remaining <= 0) break;
            int appendCount = Math.min(count, remaining);
            builder.append(buffer, 0, appendCount);
            total += appendCount;
            if (total >= maxChars) break;
        }
        return builder.toString();
    }

    private static UrlCandidate findUrlCandidate(JsonObject object) {
        for (int i = 0; i < URL_KEYS.length; i++) {
            String key = URL_KEYS[i];
            if (!object.has(key) || object.get(key).isJsonNull()) continue;
            JsonElement value = object.get(key);
            if (value.isJsonPrimitive()) {
                String text = value.getAsString();
                if (text != null && !text.isEmpty()) {
                    return new UrlCandidate(key, text, i);
                }
            }
        }
        return null;
    }

    private static String firstNonEmpty(JsonObject object, String... keys) {
        for (String key : keys) {
            if (!object.has(key) || object.get(key).isJsonNull()) continue;
            JsonElement value = object.get(key);
            if (value.isJsonPrimitive()) {
                String stringValue = value.getAsString();
                if (stringValue != null && !stringValue.isEmpty()) return stringValue;
            }
        }
        return null;
    }

    private static JsonElement pickElement(JsonObject object, String... keys) {
        for (String key : keys) {
            if (object.has(key) && !object.get(key).isJsonNull()) return object.get(key);
        }
        return null;
    }

    static void parseEncodedHeaders(String raw, Map<String, String> out) {
        if (raw == null || raw.isEmpty()) return;
        String[] pairs = raw.contains("|") ? raw.split("\\|") : raw.split("&");
        for (String pair : pairs) {
            if (pair == null || pair.isEmpty()) continue;
            int separator = pair.indexOf(':');
            if (separator < 0) separator = pair.indexOf('=');
            if (separator <= 0 || separator >= pair.length() - 1) continue;
            String key = pair.substring(0, separator).trim();
            String value = pair.substring(separator + 1).trim();
            if (!key.isEmpty() && !out.containsKey(key)) out.put(key, value);
        }
    }
}
