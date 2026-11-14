package com.apix.app.security;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import okhttp3.Headers;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/** Compatibility adapter; pin validation occurs before any HTTP headers/body are sent. */
public final class SecureUrlConnection extends HttpURLConnection {
    private final OkHttpClient client;
    private final Headers.Builder requestHeaders = new Headers.Builder();
    private final ByteArrayOutputStream output = new ByteArrayOutputStream();
    private Response response;
    private okhttp3.Call call;
    SecureUrlConnection(URL url, OkHttpClient client) { super(url); this.client = client; }
    @Override public synchronized void connect() throws IOException {
        if (response != null) return;
        String verb = method;
        if (doOutput && verb.equals("GET")) verb = "POST";
        RequestBody body = null;
        if (doOutput || verb.equals("POST") || verb.equals("PUT") || verb.equals("PATCH")) {
            body = RequestBody.create(output.toByteArray(), MediaType.parse(requestHeaders.get("Content-Type") == null
                    ? "application/octet-stream" : requestHeaders.get("Content-Type")));
        }
        OkHttpClient configured = client.newBuilder()
                .connectTimeout(getConnectTimeout(), TimeUnit.MILLISECONDS)
                .readTimeout(getReadTimeout(), TimeUnit.MILLISECONDS)
                .followRedirects(getInstanceFollowRedirects()).followSslRedirects(getInstanceFollowRedirects()).build();
        Request request = new Request.Builder().url(url).headers(requestHeaders.build()).method(verb, body).build();
        call = configured.newCall(request);
        response = call.execute();
        connected = true; responseCode = response.code(); responseMessage = response.message();
    }
    @Override public boolean usingProxy() { return false; }
    @Override public synchronized void disconnect() {
        if (call != null) call.cancel();
        if (response != null) response.close();
        response = null; connected = false;
    }
    @Override public void setRequestProperty(String name, String value) { if (connected) throw new IllegalStateException("Already connected"); requestHeaders.set(name,value); }
    @Override public void addRequestProperty(String name, String value) { if (connected) throw new IllegalStateException("Already connected"); requestHeaders.add(name,value); }
    @Override public String getRequestProperty(String name) { return requestHeaders.get(name); }
    @Override public Map<String,List<String>> getRequestProperties() { return requestHeaders.build().toMultimap(); }
    @Override public OutputStream getOutputStream() throws IOException {
        if (connected) throw new IOException("Already connected");
        if (!doOutput) throw new java.net.ProtocolException("doOutput is false");
        return output;
    }
    @Override public int getResponseCode() throws IOException { connect(); return responseCode; }
    @Override public String getResponseMessage() throws IOException { connect(); return responseMessage; }
    @Override public InputStream getInputStream() throws IOException {
        connect(); if (responseCode >= 400) throw new java.io.FileNotFoundException("HTTP " + responseCode);
        if (response.body() == null) return new java.io.ByteArrayInputStream(new byte[0]);
        return response.body().byteStream();
    }
    @Override public InputStream getErrorStream() {
        try { connect(); return responseCode >= 400 && response.body() != null ? response.body().byteStream() : null; }
        catch (IOException ignored) { return null; }
    }
    @Override public String getHeaderField(String name) { try { connect(); return name == null ? "HTTP/1.1 " + responseCode + " " + responseMessage : response.header(name); } catch (IOException ignored) { return null; } }
    @Override public Map<String,List<String>> getHeaderFields() { try { connect(); return response.headers().toMultimap(); } catch (IOException ignored) { return java.util.Collections.emptyMap(); } }
    @Override public String getHeaderField(int n) { try { connect(); return n == 0 ? getHeaderField(null) : n <= response.headers().size() ? response.headers().value(n-1) : null; } catch (IOException ignored) { return null; } }
    @Override public String getHeaderFieldKey(int n) { try { connect(); return n > 0 && n <= response.headers().size() ? response.headers().name(n-1) : null; } catch (IOException ignored) { return null; } }
    @Override public long getContentLengthLong() { try { connect(); return response.body() == null ? -1 : response.body().contentLength(); } catch (IOException ignored) { return -1; } }
    @Override public int getContentLength() { long n=getContentLengthLong(); return n > Integer.MAX_VALUE ? -1 : (int)n; }
}
