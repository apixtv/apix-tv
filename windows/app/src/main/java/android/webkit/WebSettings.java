package android.webkit;
public class WebSettings {
    public static final int LOAD_DEFAULT = -1, LOAD_NORMAL = 0, LOAD_CACHE_ELSE_NETWORK = 1, LOAD_NO_CACHE = 2, LOAD_CACHE_ONLY = 3;
    public static final int MIXED_CONTENT_ALWAYS_ALLOW = 0, MIXED_CONTENT_NEVER_ALLOW = 1, MIXED_CONTENT_COMPATIBILITY_MODE = 2;
    public static final String DESKTOP_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/127.0.0.0 Safari/537.36";
    public static String getDefaultUserAgent(android.content.Context context) { return DESKTOP_UA; }

    private String userAgent = DESKTOP_UA;
    private boolean js = true, dom = true, db = true, images = true, blockImages = false, gesture = false, fileAccess = false, contentAccess = false, wide = true, overview = true, zoom = false, multiWin = false, jsWindows = false;
    private int cacheMode = LOAD_DEFAULT, mixed = MIXED_CONTENT_NEVER_ALLOW;

    public String getUserAgentString() { return userAgent; }
    public void setUserAgentString(String ua) { userAgent = (ua == null || ua.isEmpty()) ? DESKTOP_UA : ua; }
    public boolean getJavaScriptEnabled() { return js; }
    public void setJavaScriptEnabled(boolean v) { js = v; }
    public boolean getDomStorageEnabled() { return dom; }
    public void setDomStorageEnabled(boolean v) { dom = v; }
    public boolean getDatabaseEnabled() { return db; }
    public void setDatabaseEnabled(boolean v) { db = v; }
    public boolean getLoadsImagesAutomatically() { return images; }
    public void setLoadsImagesAutomatically(boolean v) { images = v; }
    public boolean getBlockNetworkImage() { return blockImages; }
    public void setBlockNetworkImage(boolean v) { blockImages = v; }
    public boolean getMediaPlaybackRequiresUserGesture() { return gesture; }
    public void setMediaPlaybackRequiresUserGesture(boolean v) { gesture = v; }
    public boolean getAllowFileAccess() { return fileAccess; }
    public void setAllowFileAccess(boolean v) { fileAccess = v; }
    public boolean getAllowContentAccess() { return contentAccess; }
    public void setAllowContentAccess(boolean v) { contentAccess = v; }
    public boolean getUseWideViewPort() { return wide; }
    public void setUseWideViewPort(boolean v) { wide = v; }
    public boolean getLoadWithOverviewMode() { return overview; }
    public void setLoadWithOverviewMode(boolean v) { overview = v; }
    public boolean getBuiltInZoomControls() { return zoom; }
    public void setBuiltInZoomControls(boolean v) { zoom = v; }
    public boolean getDisplayZoomControls() { return false; }
    public void setDisplayZoomControls(boolean v) {}
    public void setSupportMultipleWindows(boolean v) { multiWin = v; }
    public boolean supportMultipleWindows() { return multiWin; }
    public boolean getJavaScriptCanOpenWindowsAutomatically() { return jsWindows; }
    public void setJavaScriptCanOpenWindowsAutomatically(boolean v) { jsWindows = v; }
    public int getCacheMode() { return cacheMode; }
    public void setCacheMode(int v) { cacheMode = v; }
    public int getMixedContentMode() { return mixed; }
    public void setMixedContentMode(int v) { mixed = v; }
    public void setSafeBrowsingEnabled(boolean v) {}
    public void setOffscreenPreRaster(boolean v) {}
    public void setSupportZoom(boolean v) {}
    public void setGeolocationEnabled(boolean v) {}
    public void setAllowFileAccessFromFileURLs(boolean v) {}
    public void setAllowUniversalAccessFromFileURLs(boolean v) {}
}
