package android.webkit;
public class WebChromeClient {
    public void onPermissionRequest(PermissionRequest request) { request.deny(); }
    public void onGeolocationPermissionsShowPrompt(String origin, GeolocationPermissions.Callback callback) { if (callback != null) callback.invoke(origin, false, false); }
    public boolean onConsoleMessage(ConsoleMessage message) { return false; }
    public void onProgressChanged(WebView view, int newProgress) {}
    public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture, Object resultMsg) { return false; }
}
