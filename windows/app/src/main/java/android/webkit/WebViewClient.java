package android.webkit;
import android.graphics.Bitmap;
public class WebViewClient {
    public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
        return shouldOverrideUrlLoading(view, request == null ? null : request.getUrl().toString());
    }
    @Deprecated public boolean shouldOverrideUrlLoading(WebView view, String url) { return false; }
    public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
        return shouldInterceptRequest(view, request == null ? null : request.getUrl().toString());
    }
    @Deprecated public WebResourceResponse shouldInterceptRequest(WebView view, String url) { return null; }
    public void onPageStarted(WebView view, String url, Bitmap favicon) {}
    public void onPageFinished(WebView view, String url) {}
    public void onLoadResource(WebView view, String url) {}
    public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {}
    @Deprecated public void onReceivedError(WebView view, int errorCode, String description, String failingUrl) {}
    public void onReceivedHttpError(WebView view, WebResourceRequest request, WebResourceResponse errorResponse) {}
    public void onReceivedSslError(WebView view, Object handler, Object error) {}
}
