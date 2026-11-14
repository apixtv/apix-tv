package com.apix.app;
import com.apix.app.security.*;
import org.junit.Test;
import static org.junit.Assert.*;
import java.net.*;
import java.util.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import okhttp3.*;
import okhttp3.mockwebserver.*;

public class NetworkProtectionTest {
    @Test public void encryptedFailoverNeverUsesPlainDns() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        Dns unavailable = h -> { calls.incrementAndGet(); throw new UnknownHostException("offline"); };
        try { SecureNetwork.lookup("media.invalid", unavailable, unavailable); fail("must fail closed"); }
        catch (UnknownHostException expected) { assertEquals(2,calls.get()); }
    }
    @Test public void secondaryEncryptedResolverSucceeds() throws Exception {
        InetAddress ip = InetAddress.getByAddress(new byte[]{1,2,3,4});
        assertEquals(Collections.singletonList(ip), SecureNetwork.lookup("media.test", h -> { throw new UnknownHostException(); }, h -> Collections.singletonList(ip)));
    }
    @Test public void localPlaybackDoesNotQueryDns() throws Exception {
        Dns never = h -> { throw new AssertionError("local DNS leak"); };
        assertEquals("127.0.0.1",SecureNetwork.lookup("localhost",never,never).get(0).getHostAddress());
        assertEquals("127.0.0.1",SecureNetwork.lookup("127.0.0.1",never,never).get(0).getHostAddress());
    }
    @Test public void requestsNeverAdoptSystemProxy() { assertEquals(Proxy.NO_PROXY,SecureNetwork.builder().build().proxy()); }
    @Test public void captureInstallationAloneDoesNotBlock() { assertFalse(InterceptionGuard.shouldBlock(false,false,true)); }
    @Test public void activeCaptureVpnAndProxyBlockReversibly() {
        assertTrue(InterceptionGuard.shouldBlock(false,true,true));
        assertTrue(InterceptionGuard.shouldBlock(true,false,false));
        assertFalse(InterceptionGuard.shouldBlock(false,false,true));
        assertFalse(InterceptionGuard.shouldBlock(false,true,false));
    }
    @Test public void wrongWorkerPinFailsWhileMediaHostIsNotPinned() throws Exception {
        String pin = "sha256/"+Base64.getEncoder().encodeToString(new byte[32]);
        CertificatePinner pinner=SecureNetwork.pins("https://worker.test","https://cloud.test",pin);
        pinner.check("media.test",Collections.emptyList());
        try { pinner.check("worker.test",Collections.emptyList());fail("wrong certificate must be refused"); }
        catch(javax.net.ssl.SSLPeerUnverifiedException expected) {}
    }
    @Test public void adapterPreservesPostBodyHeadersQueryAndRedirects() throws Exception {
        try(MockWebServer server=new MockWebServer()) {
            server.enqueue(new MockResponse().setResponseCode(302).setHeader("Location","/next"));
            server.enqueue(new MockResponse().setBody("ok").setHeader("ETag","abc"));
            server.start();
            HttpURLConnection c=SecureNetwork.open(server.url("/movie?v=signed").url());
            c.setConnectTimeout(3000);c.setReadTimeout(3000);c.setRequestMethod("POST");c.setDoOutput(true);
            c.setRequestProperty("Content-Type","application/json");c.setRequestProperty("Referer","https://provider.test/");
            c.getOutputStream().write("{\"id\":1}".getBytes(StandardCharsets.UTF_8));
            assertEquals(200,c.getResponseCode());assertEquals("abc",c.getHeaderField("ETag"));
            assertEquals("ok",new String(c.getInputStream().readAllBytes(),StandardCharsets.UTF_8));
            RecordedRequest first=server.takeRequest();assertEquals("/movie?v=signed",first.getPath());
            assertEquals("POST",first.getMethod());assertEquals("{\"id\":1}",first.getBody().readUtf8());
            assertEquals("https://provider.test/",first.getHeader("Referer"));assertEquals("GET",server.takeRequest().getMethod());c.disconnect();
        }
    }
}
