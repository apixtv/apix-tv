package android.webkit;

import android.net.Uri;
import org.cef.CefApp;
import org.cef.CefClient;
import org.cef.browser.CefBrowser;
import org.cef.browser.CefFrame;
import org.cef.browser.CefMessageRouter;
import org.cef.callback.CefCallback;
import org.cef.callback.CefQueryCallback;
import org.cef.handler.*;
import org.cef.misc.BoolRef;
import org.cef.misc.IntRef;
import org.cef.misc.StringRef;
import org.cef.network.CefRequest;
import org.cef.network.CefResponse;
import org.json.JSONArray;
import org.json.JSONObject;

import javax.swing.*;
import java.awt.*;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.util.*;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * android.webkit.WebView on top of JCEF (Chromium), so the Android extractors (CinemaOS, anime
 * embeds, VixSrc, Cloudflare page sessions) run unchanged on Windows. Each WebView is a real
 * Chromium browser hosted in an invisible off-screen window: requests are observed and can be
 * intercepted exactly like WebViewClient.shouldInterceptRequest, JavaScript results come back
 * through evaluateJavascript, and @JavascriptInterface objects are exposed to the page.
 */
public class WebView extends android.view.View {
    private static final String QUERY_FN = "apixWvQuery", CANCEL_FN = "apixWvQueryCancel";
    private static JFrame host;

    private final WebSettings settings = new WebSettings();
    private WebViewClient client = new WebViewClient();
    private WebChromeClient chrome = new WebChromeClient();
    private final Map<String, Object> jsObjects = new ConcurrentHashMap<>();
    private final Map<Long, ValueCallback<String>> pendingEval = new ConcurrentHashMap<>();
    private final AtomicLong evalIds = new AtomicLong();
    private final Map<String, Map<String, String>> navHeaders = new ConcurrentHashMap<>();
    private volatile CefClient cef;
    private volatile CefBrowser browser;
    private volatile String currentUrl;
    private volatile boolean destroyed;

    public WebView(android.content.Context context) { }

    public WebSettings getSettings() { return settings; }
    public void setWebViewClient(WebViewClient c) { client = c == null ? new WebViewClient() : c; }
    public WebViewClient getWebViewClient() { return client; }
    public void setWebChromeClient(WebChromeClient c) { chrome = c == null ? new WebChromeClient() : c; }
    public WebChromeClient getWebChromeClient() { return chrome; }
    public String getUrl() { return currentUrl; }
    public String getOriginalUrl() { return currentUrl; }
    public String getTitle() { return ""; }
    public void removeAllViews() {}
    public void clearCache(boolean all) {}
    public void clearHistory() {}
    public void onPause() {} public void onResume() {} public void pauseTimers() {} public void resumeTimers() {}
    public static void setWebContentsDebuggingEnabled(boolean v) {}

    public void addJavascriptInterface(Object obj, String name) { jsObjects.put(name, obj); }
    public void removeJavascriptInterface(String name) { jsObjects.remove(name); }

    public void loadUrl(String url) { loadUrl(url, null); }
    public void loadUrl(String url, Map<String, String> headers) {
        if (destroyed || url == null) return;
        if (headers != null && !headers.isEmpty()) navHeaders.put(url, new HashMap<>(headers));
        currentUrl = url;
        if (browser == null) create(url); else browser.loadURL(url);
    }
    public void loadDataWithBaseURL(String base, String data, String mime, String enc, String history) {
        String b64 = Base64.getEncoder().encodeToString(data.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        loadUrl("data:" + (mime == null ? "text/html" : mime) + ";charset=utf-8;base64," + b64);
    }
    public void loadData(String data, String mime, String enc) { loadDataWithBaseURL(null, data, mime, enc, null); }
    public void reload() { if (browser != null) browser.reload(); }
    public void stopLoading() { if (browser != null) browser.stopLoad(); }

    public void evaluateJavascript(String script, ValueCallback<String> callback) {
        CefBrowser b = browser;
        if (b == null || destroyed) { if (callback != null) SwingUtilities.invokeLater(() -> callback.onReceiveValue("null")); return; }
        String js;
        if (callback == null) js = script;
        else {
            long id = evalIds.incrementAndGet();
            pendingEval.put(id, callback);
            js = "(function(){var __r;try{__r=(0,eval)(" + JSONObject.quote(script) + ");}catch(e){__r=null;}" +
                 "var __s;try{__s=(__r===undefined)?'null':JSON.stringify(__r);}catch(e){__s='null';}" +
                 "if(__s===undefined)__s='null';" +
                 "try{window." + QUERY_FN + "({request:JSON.stringify({t:'eval',id:" + id + ",v:__s}),onSuccess:function(){},onFailure:function(){}});}catch(e){}})();";
            // Never leave a caller hanging if the page navigates away mid-evaluation.
            new android.os.Handler(null).postDelayed(() -> {
                ValueCallback<String> cb = pendingEval.remove(id);
                if (cb != null) cb.onReceiveValue("null");
            }, 8000);
        }
        b.executeJavaScript(js, b.getURL(), 0);
    }

    public void destroy() {
        if (destroyed) return;
        destroyed = true;
        final CefBrowser b = browser; final CefClient c = cef;
        browser = null; cef = null;
        for (ValueCallback<String> cb : pendingEval.values()) cb.onReceiveValue("null");
        pendingEval.clear();
        SwingUtilities.invokeLater(() -> {
            try {
                if (b != null) { b.stopLoad(); Component ui = b.getUIComponent(); if (host != null && ui != null) host.getContentPane().remove(ui); b.close(true); }
            } catch (Throwable ignored) {}
            try { if (c != null) c.dispose(); } catch (Throwable ignored) {}
        });
    }

    // ── JCEF plumbing ──────────────────────────────────────────────────────────

    private static synchronized JFrame host() {
        if (host == null) {
            host = new JFrame("APiX engine");
            host.setUndecorated(true);
            host.setType(Window.Type.UTILITY);
            host.setFocusableWindowState(false);
            host.setAutoRequestFocus(false);
            host.getContentPane().setLayout(null);
            host.setBounds(-32000, -32000, 1280, 720);
            host.setVisible(true);
        }
        return host;
    }

    private void create(String url) {
        CefApp app = com.apix.pc.player.JcefRuntime.INSTANCE.ensure();
        cef = app.createClient();
        installHandlers(cef);
        browser = cef.createBrowser(url, false, false);
        final CefBrowser b = browser;
        Runnable attach = () -> {
            JFrame h = host();
            Component ui = b.getUIComponent();
            ui.setBounds(0, 0, 1280, 720);
            h.getContentPane().add(ui);
            h.getContentPane().validate();
        };
        if (SwingUtilities.isEventDispatchThread()) attach.run(); else SwingUtilities.invokeLater(attach);
    }

    private void ui(Runnable r) { if (!destroyed) SwingUtilities.invokeLater(() -> { if (!destroyed) r.run(); }); }

    private String bridgeScript() {
        StringBuilder sb = new StringBuilder("(function(){function __q(o){try{window." + QUERY_FN +
                "({request:JSON.stringify(o),onSuccess:function(){},onFailure:function(){}});}catch(e){}}");
        for (Map.Entry<String, Object> e : jsObjects.entrySet()) {
            sb.append("if(!window['").append(e.getKey()).append("'])window['").append(e.getKey()).append("']={");
            boolean first = true;
            for (Method m : e.getValue().getClass().getMethods()) {
                if (!m.isAnnotationPresent(JavascriptInterface.class)) continue;
                if (!first) sb.append(','); first = false;
                sb.append(m.getName()).append(":function(){__q({t:'js',o:'").append(e.getKey())
                  .append("',m:'").append(m.getName()).append("',a:Array.prototype.slice.call(arguments).map(function(x){return x==null?null:String(x);})});}");
            }
            sb.append("};");
        }
        return sb.append("})();").toString();
    }

    private void injectBridge(CefFrame frame) {
        if (jsObjects.isEmpty() || frame == null) return;
        try { frame.executeJavaScript(bridgeScript(), frame.getURL(), 0); } catch (Throwable ignored) {}
    }

    private void onQuery(String request) {
        try {
            JSONObject o = new JSONObject(request);
            if ("eval".equals(o.optString("t"))) {
                ValueCallback<String> cb = pendingEval.remove(o.optLong("id"));
                String v = o.optString("v", "null");
                if (cb != null) ui(() -> cb.onReceiveValue(v));
            } else if ("js".equals(o.optString("t"))) {
                Object target = jsObjects.get(o.optString("o"));
                if (target == null) return;
                JSONArray a = o.optJSONArray("a");
                for (Method m : target.getClass().getMethods()) {
                    if (!m.getName().equals(o.optString("m")) || !m.isAnnotationPresent(JavascriptInterface.class)) continue;
                    Class<?>[] types = m.getParameterTypes();
                    Object[] args = new Object[types.length];
                    for (int i = 0; i < types.length; i++) {
                        Object raw = (a != null && i < a.length() && !a.isNull(i)) ? a.optString(i) : null;
                        args[i] = convert(raw == null ? null : raw.toString(), types[i]);
                    }
                    m.setAccessible(true);
                    m.invoke(target, args); // Android also calls these on a background thread
                    break;
                }
            }
        } catch (Throwable t) { android.util.Log.w("WebView", "bridge: " + t.getMessage()); }
    }

    private static Object convert(String raw, Class<?> type) {
        if (type == String.class) return raw;
        if (type == int.class || type == Integer.class) { try { return Integer.parseInt(raw); } catch (Exception e) { return 0; } }
        if (type == long.class || type == Long.class) { try { return Long.parseLong(raw); } catch (Exception e) { return 0L; } }
        if (type == boolean.class || type == Boolean.class) return "true".equalsIgnoreCase(raw);
        if (type == double.class || type == Double.class) { try { return Double.parseDouble(raw); } catch (Exception e) { return 0d; } }
        return raw;
    }

    private WebResourceRequest wrap(CefRequest req, boolean redirect, boolean gesture) {
        final String url = req.getURL();
        final boolean main = req.getResourceType() == CefRequest.ResourceType.RT_MAIN_FRAME;
        final String method = req.getMethod();
        final Map<String, String> headers = new HashMap<>();
        try { req.getHeaderMap(headers); } catch (Throwable ignored) {}
        return new WebResourceRequest() {
            public Uri getUrl() { return Uri.parse(url); }
            public boolean isForMainFrame() { return main; }
            public boolean isRedirect() { return redirect; }
            public boolean hasGesture() { return gesture; }
            public String getMethod() { return method; }
            public Map<String, String> getRequestHeaders() { return headers; }
        };
    }

    private void installHandlers(CefClient c) {
        CefMessageRouter router = CefMessageRouter.create(new CefMessageRouter.CefMessageRouterConfig(QUERY_FN, CANCEL_FN));
        router.addHandler(new CefMessageRouterHandlerAdapter() {
            @Override public boolean onQuery(CefBrowser b, CefFrame f, long id, String request, boolean persistent, CefQueryCallback cb) {
                if (request != null) WebView.this.onQuery(request);
                if (cb != null) cb.success("");
                return true;
            }
        }, true);
        c.addMessageRouter(router);

        c.addLifeSpanHandler(new CefLifeSpanHandlerAdapter() {
            // Pop-ups / new windows are never opened (ads), same as setSupportMultipleWindows(false).
            @Override public boolean onBeforePopup(CefBrowser b, CefFrame f, String url, String target) { return true; }
        });

        c.addLoadHandler(new CefLoadHandlerAdapter() {
            @Override public void onLoadStart(CefBrowser b, CefFrame frame, CefRequest.TransitionType t) {
                injectBridge(frame);
                if (frame != null && frame.isMain()) {
                    final String u = frame.getURL(); currentUrl = u;
                    ui(() -> client.onPageStarted(WebView.this, u, null));
                }
            }
            @Override public void onLoadEnd(CefBrowser b, CefFrame frame, int status) {
                injectBridge(frame);
                if (frame != null && frame.isMain()) {
                    final String u = frame.getURL(); currentUrl = u;
                    ui(() -> { client.onPageFinished(WebView.this, u); chrome.onProgressChanged(WebView.this, 100); });
                }
            }
            @Override public void onLoadError(CefBrowser b, CefFrame frame, CefLoadHandler.ErrorCode code, String text, String failedUrl) {
                if (code == CefLoadHandler.ErrorCode.ERR_ABORTED) return;
                final boolean main = frame != null && frame.isMain();
                final WebResourceRequest r = new WebResourceRequest() {
                    public Uri getUrl() { return Uri.parse(failedUrl); }
                    public boolean isForMainFrame() { return main; }
                    public boolean isRedirect() { return false; }
                    public boolean hasGesture() { return false; }
                    public String getMethod() { return "GET"; }
                    public Map<String, String> getRequestHeaders() { return Collections.emptyMap(); }
                };
                final int c2 = code == null ? -1 : code.getCode();
                ui(() -> {
                    client.onReceivedError(WebView.this, r, new WebResourceError(c2, text == null ? "" : text));
                    if (main) client.onReceivedError(WebView.this, c2, text, failedUrl);
                });
            }
        });

        c.addDisplayHandler(new CefDisplayHandlerAdapter() {
            @Override public boolean onConsoleMessage(CefBrowser b, org.cef.CefSettings.LogSeverity level, String message, String source, int line) {
                return chrome.onConsoleMessage(new ConsoleMessage(message));
            }
        });

        final CefResourceRequestHandlerAdapter resources = new CefResourceRequestHandlerAdapter() {
            @Override public boolean onBeforeResourceLoad(CefBrowser b, CefFrame f, CefRequest req) {
                String url = req.getURL();
                if (url == null || !(url.startsWith("http://") || url.startsWith("https://"))) return false;
                String ua = settings.getUserAgentString();
                if (ua != null && !ua.isEmpty()) req.setHeaderByName("User-Agent", ua, true);
                Map<String, String> extra = navHeaders.get(url);
                if (extra != null) for (Map.Entry<String, String> e : extra.entrySet()) req.setHeaderByName(e.getKey(), e.getValue(), true);
                if (settings.getBlockNetworkImage() && req.getResourceType() == CefRequest.ResourceType.RT_IMAGE) return true;
                return false;
            }
            @Override public CefResourceHandler getResourceHandler(CefBrowser b, CefFrame f, CefRequest req) {
                String url = req.getURL();
                if (url == null || !(url.startsWith("http://") || url.startsWith("https://"))) return null;
                WebResourceResponse res;
                try { res = client.shouldInterceptRequest(WebView.this, wrap(req, false, false)); }
                catch (Throwable t) { return null; }
                return res == null ? null : new ServedResponse(res);
            }
            @Override public boolean onResourceResponse(CefBrowser b, CefFrame f, CefRequest req, CefResponse response) {
                if (response != null && response.getStatus() >= 400) {
                    final WebResourceRequest r = wrap(req, false, false);
                    final WebResourceResponse er = new WebResourceResponse(response.getMimeType(), "UTF-8", response.getStatus(),
                            response.getStatusText() == null ? "" : response.getStatusText(), Collections.emptyMap(), null);
                    ui(() -> client.onReceivedHttpError(WebView.this, r, er));
                }
                return false;
            }
        };

        c.addRequestHandler(new CefRequestHandlerAdapter() {
            @Override public boolean onBeforeBrowse(CefBrowser b, CefFrame f, CefRequest req, boolean gesture, boolean redirect) {
                String url = req.getURL();
                if (url == null || url.startsWith("about:") || url.startsWith("data:")) return false;
                if (f != null && !f.isMain()) return false; // sub-frames load like Android iframes
                try { return client.shouldOverrideUrlLoading(WebView.this, wrap(req, redirect, gesture)); }
                catch (Throwable t) { return false; }
            }
            @Override public boolean onOpenURLFromTab(CefBrowser b, CefFrame f, String url, boolean gesture) { return true; }
            @Override public CefResourceRequestHandler getResourceRequestHandler(CefBrowser b, CefFrame f, CefRequest req,
                    boolean nav, boolean download, String initiator, BoolRef disable) { return resources; }
        });
    }

    /** Serves a WebResourceResponse returned from shouldInterceptRequest. */
    private static final class ServedResponse extends CefResourceHandlerAdapter {
        private final WebResourceResponse res;
        private InputStream in;
        ServedResponse(WebResourceResponse res) { this.res = res; this.in = res.getData(); }
        @Override public boolean processRequest(CefRequest request, CefCallback callback) { callback.Continue(); return true; }
        @Override public void getResponseHeaders(CefResponse response, IntRef length, StringRef redirect) {
            response.setStatus(res.getStatusCode());
            response.setStatusText(res.getReasonPhrase() == null ? "OK" : res.getReasonPhrase());
            response.setMimeType(res.getMimeType() == null ? "text/plain" : res.getMimeType());
            Map<String, String> h = new HashMap<>();
            if (res.getResponseHeaders() != null) h.putAll(res.getResponseHeaders());
            h.putIfAbsent("Access-Control-Allow-Origin", "*");
            response.setHeaderMap(h);
            length.set(-1);
        }
        @Override public boolean readResponse(byte[] out, int toRead, IntRef read, CefCallback callback) {
            try {
                if (in == null) { read.set(0); return false; }
                int n = in.read(out, 0, toRead);
                if (n <= 0) { in.close(); read.set(0); return false; }
                read.set(n); return true;
            } catch (Exception e) { read.set(0); return false; }
        }
        @Override public void cancel() { try { if (in != null) in.close(); } catch (Exception ignored) {} }
    }
}
