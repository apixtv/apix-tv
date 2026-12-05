package android.webkit;
import java.io.InputStream;
import java.util.Map;
public class WebResourceResponse {
    private String mimeType, encoding, reason = "OK";
    private int statusCode = 200;
    private Map<String, String> headers;
    private InputStream data;
    public WebResourceResponse(String mimeType, String encoding, InputStream data) { this.mimeType = mimeType; this.encoding = encoding; this.data = data; }
    public WebResourceResponse(String mimeType, String encoding, int statusCode, String reasonPhrase, Map<String, String> headers, InputStream data) {
        this(mimeType, encoding, data); this.statusCode = statusCode; this.reason = reasonPhrase; this.headers = headers;
    }
    public String getMimeType() { return mimeType; }
    public String getEncoding() { return encoding; }
    public int getStatusCode() { return statusCode; }
    public String getReasonPhrase() { return reason; }
    public Map<String, String> getResponseHeaders() { return headers; }
    public InputStream getData() { return data; }
    public void setStatusCodeAndReasonPhrase(int code, String reason) { this.statusCode = code; this.reason = reason; }
    public void setResponseHeaders(Map<String, String> h) { this.headers = h; }
    public void setData(InputStream d) { this.data = d; }
    public void setMimeType(String m) { this.mimeType = m; }
}
