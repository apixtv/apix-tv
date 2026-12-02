package com.apix.app;

import android.util.Log;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.StringReader;
import java.io.StringWriter;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

import fi.iki.elonen.NanoHTTPD;
import okhttp3.ConnectionPool;
import okhttp3.Interceptor;
import okhttp3.OkHttpClient;
import okhttp3.Request;
// تم مسح استيراد Response لتجنب التعارض مع NanoHTTPD
import okhttp3.ResponseBody;

public final class LocalStreamServer extends NanoHTTPD {

    private static final String TAG = "LocalProxy";
    public static final int PORT = 8080;
    public static final String HOST = "127.0.0.1";
    private static final String APP_SALT = "Apix_Enterprise_Salt_2026_"; 

    private static final Pattern HLS_URI_PATTERN = Pattern.compile("URI=['\"]([^'\"]+)['\"]");

    private static class CacheEntry {
        final String url;
        final long expireAt;
        CacheEntry(String url, long expireAt) {
            this.url = url;
            this.expireAt = expireAt;
        }
    }

    private static final ConcurrentHashMap<String, CacheEntry> urlMap = new ConcurrentHashMap<>();
    private static ScheduledExecutorService cleanupExecutor;
    private static final long CACHE_TTL_MS = TimeUnit.HOURS.toMillis(6);

    private static final Interceptor retryInterceptor = chain -> {
        Request request = chain.request();
        okhttp3.Response response = null;
        IOException exception = null;
        int tryCount = 0;
        int maxRetries = 3;

        while (tryCount < maxRetries) {
            try {
                response = chain.proceed(request);
                if (response.isSuccessful() || (response.code() >= 400 && response.code() < 500)) {
                    return response;
                }
                response.close();
            } catch (IOException e) {
                exception = e;
            }
            
            tryCount++;
            if (tryCount < maxRetries) {
                try { Thread.sleep((long) Math.pow(2, tryCount) * 250); } catch (InterruptedException ignored) {}
            }
        }
        if (exception != null) throw exception;
        return chain.proceed(request);
    };

    private static final OkHttpClient httpClient = com.apix.app.security.SecureNetwork.builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .connectionPool(new ConnectionPool(20, 5, TimeUnit.MINUTES))
            .addInterceptor(retryInterceptor)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .build();

    private static LocalStreamServer INSTANCE;
    private static volatile Map<String, String> upstreamHeaders = new HashMap<>();

    private LocalStreamServer() {
        super(HOST, PORT);
        startCleanupTask();
    }

    private void startCleanupTask() {
        if (cleanupExecutor == null || cleanupExecutor.isShutdown()) {
            cleanupExecutor = Executors.newSingleThreadScheduledExecutor();
            cleanupExecutor.scheduleAtFixedRate(() -> {
                long now = System.currentTimeMillis();
                Iterator<Map.Entry<String, CacheEntry>> it = urlMap.entrySet().iterator();
                while (it.hasNext()) {
                    if (now > it.next().getValue().expireAt) {
                        it.remove();
                    }
                }
            }, 5, 5, TimeUnit.MINUTES);
        }
    }

    public static synchronized LocalStreamServer ensureStarted() {
        try {
            if (INSTANCE == null) {
                INSTANCE = new LocalStreamServer();
            }
            if (!INSTANCE.isAlive()) {
                INSTANCE.start(SOCKET_READ_TIMEOUT, true);
                Log.d(TAG, "Enterprise Proxy started on http://" + HOST + ":" + PORT);
            }
        } catch (Exception e) {
            Log.e(TAG, "start failed", e);
        }
        return INSTANCE;
    }

    public static synchronized void shutdownServer() {
        try {
            if (cleanupExecutor != null) cleanupExecutor.shutdownNow();
            if (INSTANCE != null && INSTANCE.isAlive()) INSTANCE.stop();
        } catch (Exception ignored) {}
    }

    // الدالة المفقودة التي سببت خطأ البناء تمت إضافتها هنا
    public static void clearCache() {
        if (urlMap != null) {
            urlMap.clear();
        }
        if (upstreamHeaders != null) {
            upstreamHeaders.clear();
        }
        Log.d(TAG, "Proxy cache completely destroyed!");
    }

    public static void setHeaders(Map<String, String> headers) {
        upstreamHeaders = headers != null ? headers : new HashMap<>();
    }

    public static boolean shouldBypass(String url) {
        if (url == null) return true;
        String u = url.toLowerCase();
        int q = u.indexOf('?');
        String path = q >= 0 ? u.substring(0, q) : u;
        return path.endsWith(".mp4") || path.endsWith(".mkv");
    }

    private static String storeUrl(String realUrl) {
        if (realUrl == null || realUrl.isEmpty()) return "";
        String id = UUID.nameUUIDFromBytes((APP_SALT + realUrl).getBytes(StandardCharsets.UTF_8)).toString().replace("-", "");
        long expireTime = System.currentTimeMillis() + CACHE_TTL_MS;
        urlMap.put(id, new CacheEntry(realUrl, expireTime));
        return id;
    }

    public static String wrap(String realUrl) {
        if (shouldBypass(realUrl)) return realUrl;
        ensureStarted();
        
        String ext = "";
        String lowerUrl = realUrl.toLowerCase();
        int q = lowerUrl.indexOf('?');
        String path = q >= 0 ? lowerUrl.substring(0, q) : lowerUrl;
        
        if (path.endsWith(".mpd") || lowerUrl.contains("format=mpd")) ext = ".mpd";
        else if (path.endsWith(".m3u8") || path.endsWith(".css") || lowerUrl.contains(".m3u8") || lowerUrl.contains("/playlist") || lowerUrl.contains("vixsrc") || lowerUrl.contains("/hls/") || (lowerUrl.contains("type=video") && lowerUrl.contains("token="))) ext = ".m3u8";
        else if (path.endsWith(".ts")) ext = ".ts";

        // إقناع المشغل أنه يقرأ ملفاً حقيقياً
        return "http://" + HOST + ":" + PORT + "/master/" + storeUrl(realUrl) + ext;
    }

    @Override
    public fi.iki.elonen.NanoHTTPD.Response serve(IHTTPSession session) {
        try {
            Method method = session.getMethod();

            if (Method.OPTIONS.equals(method)) {
                fi.iki.elonen.NanoHTTPD.Response resp = newFixedLengthResponse(fi.iki.elonen.NanoHTTPD.Response.Status.OK, "text/plain", "");
                resp.addHeader("Access-Control-Allow-Origin", "*");
                resp.addHeader("Access-Control-Allow-Methods", "GET, HEAD, OPTIONS");
                return resp;
            }

            String uri = session.getUri();
            
            if (uri.startsWith("/proxy/")) {
                String remainder = uri.substring(7);
                int slashIdx = remainder.indexOf('/');
                if (slashIdx < 0) return newFixedLengthResponse(fi.iki.elonen.NanoHTTPD.Response.Status.BAD_REQUEST, "text/plain", "invalid path");
                
                String id = remainder.substring(0, slashIdx);
                String path = remainder.substring(slashIdx + 1);
                
                CacheEntry entry = urlMap.get(id);
                if (entry == null) return newFixedLengthResponse(fi.iki.elonen.NanoHTTPD.Response.Status.NOT_FOUND, "text/plain", "expired session");

                String baseUrl = entry.url;
                String targetUrl;
                try {
                    targetUrl = inheritQuery(baseUrl, URI.create(baseUrl).resolve(path).toString());
                } catch (Exception e) {
                    targetUrl = baseUrl + (baseUrl.endsWith("/") ? "" : "/") + path;
                }

                if (session.getQueryParameterString() != null && !session.getQueryParameterString().isEmpty()) {
                    targetUrl += (targetUrl.contains("?") ? "&" : "?") + session.getQueryParameterString();
                }

                return servePassthrough(targetUrl, session, method);
            }

            if (uri.startsWith("/exact/")) {
                String remainder = uri.substring(7);
                int slashIdx = remainder.indexOf('/');
                String id = slashIdx >= 0 ? remainder.substring(0, slashIdx) : remainder;
                CacheEntry entry = urlMap.get(id);
                if (entry == null) return newFixedLengthResponse(fi.iki.elonen.NanoHTTPD.Response.Status.NOT_FOUND, "text/plain", "expired session");
                String target = entry.url;
                String low = target.toLowerCase();
                int qq = low.indexOf('?');
                String p = qq >= 0 ? low.substring(0, qq) : low;
                // Nested playlists (variants / audio / subtitles) must be rewritten as well.
                if (p.endsWith(".m3u8") || p.endsWith(".m3u") || p.endsWith(".css")) {
                    return serveManifest(target, session, method);
                }
                return servePassthrough(target, session, method);
            }

            if (uri.startsWith("/master/")) {
                String idWithExt = uri.substring(8);
                int dotIndex = idWithExt.indexOf('.');
                String id = (dotIndex > 0) ? idWithExt.substring(0, dotIndex) : idWithExt;
                
                CacheEntry entry = urlMap.get(id);
                if (entry == null) return newFixedLengthResponse(fi.iki.elonen.NanoHTTPD.Response.Status.NOT_FOUND, "text/plain", "expired id");
                return serveManifest(entry.url, session, method);
            }

            return newFixedLengthResponse(fi.iki.elonen.NanoHTTPD.Response.Status.NOT_FOUND, "text/plain", "not found");
        } catch (Exception e) {
            Log.e(TAG, "serve error", e);
            return newFixedLengthResponse(fi.iki.elonen.NanoHTTPD.Response.Status.INTERNAL_ERROR, "text/plain", "proxy error");
        }
    }

    private fi.iki.elonen.NanoHTTPD.Response serveManifest(String manifestUrl, IHTTPSession session, Method method) throws Exception {
        Request.Builder reqBuilder = new Request.Builder().url(manifestUrl);
        
        if (session != null && session.getHeaders() != null) {
            Map<String, String> clientHeaders = session.getHeaders();
            String[] passthroughHeaders = {"cookie", "authorization", "origin", "referer", "user-agent"};
            for (String h : passthroughHeaders) {
                if (clientHeaders.containsKey(h)) reqBuilder.header(h, clientHeaders.get(h));
            }
        }
        for (Map.Entry<String, String> e : upstreamHeaders.entrySet()) {
            if (e.getKey() != null && e.getValue() != null) reqBuilder.header(e.getKey(), e.getValue());
        }

        if (Method.HEAD.equals(method)) reqBuilder.head();

        OkHttpClient manifestClient = httpClient.newBuilder()
                .readTimeout(10, TimeUnit.SECONDS)
                .build();

        try (okhttp3.Response response = manifestClient.newCall(reqBuilder.build()).execute()) {
            int code = response.code();
            if (!response.isSuccessful()) {
                return newFixedLengthResponse(fi.iki.elonen.NanoHTTPD.Response.Status.lookup(code) != null ? fi.iki.elonen.NanoHTTPD.Response.Status.lookup(code) : fi.iki.elonen.NanoHTTPD.Response.Status.INTERNAL_ERROR, "text/plain", "upstream error " + code);
            }

            if (Method.HEAD.equals(method)) {
                fi.iki.elonen.NanoHTTPD.Response resp = newFixedLengthResponse(fi.iki.elonen.NanoHTTPD.Response.Status.OK, response.header("Content-Type", "application/octet-stream"), "");
                resp.addHeader("Access-Control-Allow-Origin", "*");
                return resp;
            }

            ResponseBody body = response.body();
            String rawContent = body != null ? body.string() : "";
            String contentType = response.header("Content-Type", "");

            // Servers like tvhub redirect index.m3u8 -> index.m3u8?v=<token>.
            // Use the FINAL url as base so relative children inherit the token.
            String finalUrl = response.request().url().toString();
            if (finalUrl == null || finalUrl.isEmpty()) finalUrl = manifestUrl;

            boolean dash = finalUrl.toLowerCase().contains(".mpd") || contentType.contains("dash");
            String rewritten = dash ? rewriteDash(rawContent, finalUrl) : rewriteHls(rawContent, finalUrl);

            String ct = dash ? "application/dash+xml" : "application/vnd.apple.mpegurl";
            fi.iki.elonen.NanoHTTPD.Response resp = newFixedLengthResponse(fi.iki.elonen.NanoHTTPD.Response.Status.OK, ct, rewritten);
            resp.addHeader("Access-Control-Allow-Origin", "*");
            resp.addHeader("Cache-Control", "no-cache, no-store, must-revalidate");
            return resp;
        }
    }

    /**
     * HLS children are mapped to their EXACT absolute URL. The local path only carries a
     * harmless file-name hint; the upstream request always uses the stored string verbatim,
     * so tokens and characters such as '+', '~', '---' or '%xx' are never decoded, re-encoded
     * or re-resolved (NanoHTTPD decodes request paths, which turned '+ph' into ' ph' → 404).
     */
    private String encryptUrlAndCreateProxyPath(String absoluteUrl) {
        String noQuery = absoluteUrl;
        int q = noQuery.indexOf('?');
        if (q >= 0) noQuery = noQuery.substring(0, q);
        int hash = noQuery.indexOf('#');
        if (hash >= 0) noQuery = noQuery.substring(0, hash);
        int lastSlash = noQuery.lastIndexOf('/');
        String name = lastSlash >= 0 ? noQuery.substring(lastSlash + 1) : "";
        String hint = name.replaceAll("[^A-Za-z0-9._-]", "");
        if (hint.isEmpty()) hint = "seg";
        String id = storeUrl(absoluteUrl);
        return "http://" + HOST + ":" + PORT + "/exact/" + id + "/" + hint;
    }

    private String rewriteDash(String xmlBody, String manifestUrl) {
        try {
            String baseDir = manifestUrl;
            int q = baseDir.indexOf('?');
            if (q >= 0) baseDir = baseDir.substring(0, q);
            int lastSlash = baseDir.lastIndexOf('/');
            baseDir = lastSlash >= 0 ? baseDir.substring(0, lastSlash + 1) : baseDir + "/";

            String baseId = storeUrl(baseDir);
            String proxyBaseUrl = "http://" + HOST + ":" + PORT + "/proxy/" + baseId + "/";

            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            // حماية التشفير من المسح لحل مشكلة الشاشة السوداء
            factory.setNamespaceAware(true);
            
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            
            DocumentBuilder builder = factory.newDocumentBuilder();
            Document doc = builder.parse(new InputSource(new StringReader(xmlBody)));

            Element root = doc.getDocumentElement();
            
            boolean hasRootBaseUrl = false;
            NodeList rootChildren = root.getChildNodes();
            for (int i = 0; i < rootChildren.getLength(); i++) {
                Node child = rootChildren.item(i);
                if (child.getNodeType() == Node.ELEMENT_NODE && "BaseURL".equals(child.getLocalName())) {
                    child.setTextContent(proxyBaseUrl);
                    hasRootBaseUrl = true;
                    break;
                }
            }
            if (!hasRootBaseUrl) {
                Element localBase = doc.createElement("BaseURL");
                localBase.setTextContent(proxyBaseUrl);
                root.insertBefore(localBase, root.getFirstChild());
            }

            traverseAndRewriteNodes(root);

            Transformer transformer = TransformerFactory.newInstance().newTransformer();
            StringWriter writer = new StringWriter();
            transformer.transform(new DOMSource(doc), new StreamResult(writer));
            return writer.toString();

        } catch (Exception e) {
            Log.e(TAG, "DOM parsing failed, returning raw manifest to avoid crashing", e);
            return xmlBody;
        }
    }

    private void traverseAndRewriteNodes(Node node) {
        if (node.getNodeType() == Node.ELEMENT_NODE) {
            Element el = (Element) node;
            String tagName = el.getLocalName() != null ? el.getLocalName() : el.getTagName();

            if (!("BaseURL".equals(tagName) && node.getParentNode() != null && "MPD".equals(node.getParentNode().getLocalName()))) {
                if ("BaseURL".equals(tagName) || "Location".equals(tagName) || "SegmentURL".equals(tagName)) {
                    String content = el.getTextContent().trim();
                    if (content.startsWith("http://") || content.startsWith("https://")) {
                        el.setTextContent(encryptUrlAndCreateProxyPath(content));
                    }
                }
            }

            String[] attrs = {"media", "initialization", "sourceURL", "index", "href"};
            for (String attr : attrs) {
                if (el.hasAttribute(attr)) {
                    String val = el.getAttribute(attr);
                    if (val.startsWith("http://") || val.startsWith("https://")) {
                        el.setAttribute(attr, encryptUrlAndCreateProxyPath(val));
                    }
                } else if (el.hasAttributeNS("http://www.w3.org/1999/xlink", "href")) {
                    String val = el.getAttributeNS("http://www.w3.org/1999/xlink", "href");
                    if (val.startsWith("http://") || val.startsWith("https://")) {
                        el.setAttributeNS("http://www.w3.org/1999/xlink", "href", encryptUrlAndCreateProxyPath(val));
                    }
                }
            }
        }

        NodeList children = node.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            traverseAndRewriteNodes(children.item(i));
        }
    }

    private String rewriteHls(String body, String manifestUrl) {
        String[] lines = body.split("\n", -1);
        StringBuilder out = new StringBuilder(body.length() + 256);
        for (String line : lines) {
            line = line.trim();
            if (line.isEmpty()) { out.append('\n'); continue; }

            if (line.startsWith("#")) {
                // EXT-X-START is optional; malformed attributes (e.g. comma decimal separators
                // or unsupported PRECISE tokens) make some Media3 versions reject the playlist.
                // Drop the hint rather than risk turning a valid live stream into a parse error.
                if (line.regionMatches(true, 0, "#EXT-X-START", 0, 12)) {
                    continue;
                }
                Matcher m = HLS_URI_PATTERN.matcher(line);
                StringBuffer sb = new StringBuffer();
                while (m.find()) {
                    String uri = m.group(1);
                    String abs = resolve(manifestUrl, uri);
                    String proxyPath = encryptUrlAndCreateProxyPath(abs);
                    m.appendReplacement(sb, "URI=\"" + Matcher.quoteReplacement(proxyPath) + "\"");
                }
                m.appendTail(sb);
                out.append(sb.toString()).append('\n');
            } else {
                String abs = resolve(manifestUrl, line);
                out.append(encryptUrlAndCreateProxyPath(abs)).append('\n');
            }
        }
        return out.toString();
    }

    private fi.iki.elonen.NanoHTTPD.Response servePassthrough(String url, IHTTPSession session, Method method) throws Exception {
        Request.Builder reqBuilder = new Request.Builder().url(url);
        
        if (session != null && session.getHeaders() != null) {
            Map<String, String> clientHeaders = session.getHeaders();
            String[] criticalHeaders = {"range", "cookie", "authorization", "origin", "referer", "user-agent", "if-none-match", "if-modified-since"};
            for (String h : criticalHeaders) {
                if (clientHeaders.containsKey(h)) reqBuilder.header(h, clientHeaders.get(h));
            }
        }
        for (Map.Entry<String, String> e : upstreamHeaders.entrySet()) {
            if (e.getKey() != null && e.getValue() != null) reqBuilder.header(e.getKey(), e.getValue());
        }

        if (Method.HEAD.equals(method)) reqBuilder.head();

        okhttp3.Response response = httpClient.newCall(reqBuilder.build()).execute();
        int code = response.code();
        
        if (Method.HEAD.equals(method)) {
            fi.iki.elonen.NanoHTTPD.Response resp = newFixedLengthResponse(fi.iki.elonen.NanoHTTPD.Response.Status.lookup(code) != null ? fi.iki.elonen.NanoHTTPD.Response.Status.lookup(code) : fi.iki.elonen.NanoHTTPD.Response.Status.OK, response.header("Content-Type", "application/octet-stream"), "");
            for (String headerName : response.headers().names()) {
                if (!headerName.equalsIgnoreCase("content-length") && !headerName.equalsIgnoreCase("content-type")) {
                    resp.addHeader(headerName, response.header(headerName));
                }
            }
            resp.addHeader("Access-Control-Allow-Origin", "*");
            response.close();
            return resp;
        }

        ResponseBody body = response.body();
        InputStream upstreamIn = body != null ? body.byteStream() : new ByteArrayInputStream(new byte[0]);
        
        final okhttp3.Response finalResponse = response;
        InputStream safeIn = new FilterInputStream(upstreamIn) {
            @Override
            public void close() throws IOException {
                super.close();
                finalResponse.close();
            }
        };

        String ct = response.header("Content-Type", "application/octet-stream");
        long len = body != null ? body.contentLength() : -1;

        fi.iki.elonen.NanoHTTPD.Response.IStatus status = (code == 206) ? fi.iki.elonen.NanoHTTPD.Response.Status.PARTIAL_CONTENT : fi.iki.elonen.NanoHTTPD.Response.Status.OK;
        if (code >= 400) {
            status = fi.iki.elonen.NanoHTTPD.Response.Status.lookup(code) != null ? fi.iki.elonen.NanoHTTPD.Response.Status.lookup(code) : fi.iki.elonen.NanoHTTPD.Response.Status.INTERNAL_ERROR;
        }

        fi.iki.elonen.NanoHTTPD.Response resp = (len >= 0) 
                ? newFixedLengthResponse(status, ct, safeIn, len) 
                : newChunkedResponse(status, ct, safeIn);

        for (String headerName : response.headers().names()) {
            if (!headerName.equalsIgnoreCase("content-length") && !headerName.equalsIgnoreCase("content-type")) {
                resp.addHeader(headerName, response.header(headerName));
            }
        }
        
        resp.addHeader("Access-Control-Allow-Origin", "*");
        return resp;
    }

    private static String resolve(String base, String ref) {
        if (ref == null || ref.isEmpty()) return base;
        String low = ref.toLowerCase();
        String abs;
        if (low.startsWith("http://") || low.startsWith("https://")) {
            abs = ref;
        } else {
            abs = resolveRaw(base, ref);
        }
        return inheritQuery(base, abs);
    }

    /**
     * RFC 3986 style resolution performed on the raw strings. java.net.URI rejects characters
     * that real CDNs use in paths ('|', '{', spaces...), which previously left the reference
     * relative and produced 404s. Nothing is decoded or re-encoded here.
     */
    static String resolveRaw(String base, String ref) {
        if (ref == null || ref.isEmpty()) return base;
        String low = ref.toLowerCase();
        if (low.startsWith("http://") || low.startsWith("https://")) return ref;
        int schemeEnd = base.indexOf("://");
        if (schemeEnd < 0) return ref;
        if (ref.startsWith("//")) return base.substring(0, schemeEnd + 1) + ref;
        int pathStart = base.indexOf('/', schemeEnd + 3);
        String origin = pathStart >= 0 ? base.substring(0, pathStart) : base;
        if (ref.startsWith("/")) return origin + ref;
        String basePath = pathStart >= 0 ? base.substring(pathStart) : "/";
        int cut = basePath.length();
        int qi = basePath.indexOf('?');
        if (qi >= 0) cut = qi;
        int hi = basePath.indexOf('#');
        if (hi >= 0 && hi < cut) cut = hi;
        basePath = basePath.substring(0, cut);
        if (ref.startsWith("?")) return origin + basePath + ref;
        String dir = basePath.substring(0, basePath.lastIndexOf('/') + 1);
        String refPath = ref;
        String refTail = "";
        int rq = -1;
        for (int i = 0; i < ref.length(); i++) {
            char ch = ref.charAt(i);
            if (ch == '?' || ch == '#') { rq = i; break; }
        }
        if (rq >= 0) { refPath = ref.substring(0, rq); refTail = ref.substring(rq); }
        java.util.ArrayDeque<String> out = new java.util.ArrayDeque<>();
        String[] parts = (dir + refPath).split("/", -1);
        for (int i = 0; i < parts.length; i++) {
            String seg = parts[i];
            boolean last = i == parts.length - 1;
            if (seg.equals(".")) { if (last) out.addLast(""); continue; }
            if (seg.equals("..")) {
                if (out.size() > 1) out.removeLast();
                if (last) out.addLast("");
                continue;
            }
            out.addLast(seg);
        }
        return origin + String.join("/", out) + refTail;
    }

    /**
     * Session-token propagation: if the parent playlist carries a query
     * (?v=token, ?token=..., ?md5=..&expires=..) and the child URL on the
     * SAME host has none, append the parent's query so segments/keys/variants
     * aren't rejected with 403.
     */
    private static String inheritQuery(String base, String child) {
        try {
            if (child.indexOf('?') >= 0) return child;
            URI b = URI.create(base);
            String q = b.getRawQuery();
            if (q == null || q.isEmpty()) return child;
            URI c = URI.create(child);
            if (b.getHost() != null && c.getHost() != null
                    && !b.getHost().equalsIgnoreCase(c.getHost())) return child;
            int hash = child.indexOf('#');
            if (hash >= 0) return child.substring(0, hash) + "?" + q + child.substring(hash);
            return child + "?" + q;
        } catch (Exception e) {
            return child;
        }
    }
}
