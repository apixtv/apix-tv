package android.webkit;

import org.cef.network.CefCookie;
import org.cef.network.CefCookieManager;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Android CookieManager backed by Chromium's global cookie store (JCEF). */
public class CookieManager {
    private static final CookieManager INSTANCE = new CookieManager();
    public static CookieManager getInstance() { return INSTANCE; }

    private CefCookieManager store() {
        com.apix.pc.player.JcefRuntime.INSTANCE.ensure();
        return CefCookieManager.getGlobalManager();
    }

    public void setAcceptCookie(boolean accept) {}
    public boolean acceptCookie() { return true; }
    public void setAcceptThirdPartyCookies(WebView view, boolean accept) {}
    public void flush() { try { store().flushStore(null); } catch (Throwable ignored) {} }
    public void removeAllCookies(ValueCallback<Boolean> cb) {
        try { store().deleteCookies("", ""); } catch (Throwable ignored) {}
        if (cb != null) cb.onReceiveValue(true);
    }
    public void removeSessionCookies(ValueCallback<Boolean> cb) { if (cb != null) cb.onReceiveValue(true); }

    public void setCookie(String url, String value) {
        try {
            java.net.URI u = new java.net.URI(url);
            String pair = value.split(";", 2)[0];
            int eq = pair.indexOf('=');
            if (eq <= 0) return;
            CefCookie c = new CefCookie(pair.substring(0, eq).trim(), pair.substring(eq + 1).trim(),
                    u.getHost(), "/", u.getScheme().equals("https"), false, null, null, false, null);
            store().setCookie(url, c);
        } catch (Throwable ignored) {}
    }
    public void setCookie(String url, String value, ValueCallback<Boolean> cb) { setCookie(url, value); if (cb != null) cb.onReceiveValue(true); }

    /** "name=value; name2=value2" for the URL, or null when there are none. */
    public String getCookie(String url) {
        if (url == null || url.isEmpty()) return null;
        final List<String> out = new ArrayList<>();
        final CountDownLatch done = new CountDownLatch(1);
        try {
            boolean started = store().visitUrlCookies(url, true, (cookie, count, total, delete) -> {
                synchronized (out) { out.add(cookie.name + "=" + cookie.value); }
                if (count >= total - 1) done.countDown();
                return true;
            });
            if (!started) return null;
            done.await(600, TimeUnit.MILLISECONDS);
        } catch (Throwable ignored) { }
        synchronized (out) { return out.isEmpty() ? null : String.join("; ", out); }
    }
}
