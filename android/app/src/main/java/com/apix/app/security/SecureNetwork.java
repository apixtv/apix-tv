package com.apix.app.security;

import com.apix.app.BuildConfig;
import java.io.IOException;
import java.net.InetAddress;
import java.net.Proxy;
import java.net.URL;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;
import okhttp3.CertificatePinner;
import okhttp3.Dns;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.dnsoverhttps.DnsOverHttps;

/** Shared transport: encrypted DNS, no system proxy, normal TLS and scoped SPKI pins. */
public final class SecureNetwork {
    private SecureNetwork() {}
    private static final OkHttpClient BOOTSTRAP = new OkHttpClient.Builder()
            .proxy(Proxy.NO_PROXY)
            .dns(host -> { throw new UnknownHostException("Unexpected DoH bootstrap host"); })
            .connectTimeout(6, TimeUnit.SECONDS).readTimeout(6, TimeUnit.SECONDS)
            .callTimeout(10, TimeUnit.SECONDS).build();
    private static Dns resolver(String url, String... ips) {
        try {
            InetAddress[] addresses = new InetAddress[ips.length];
            for (int i = 0; i < ips.length; i++) addresses[i] = InetAddress.getByName(ips[i]);
            return new DnsOverHttps.Builder().client(BOOTSTRAP).url(HttpUrl.get(url))
                    .bootstrapDnsHosts(Arrays.asList(addresses)).includeIPv6(true)
                    .resolvePrivateAddresses(true).build();
        } catch (UnknownHostException e) { throw new ExceptionInInitializerError(e); }
    }
    private static final Dns PRIMARY = resolver("https://cloudflare-dns.com/dns-query", "1.1.1.1", "1.0.0.1");
    private static final Dns SECONDARY = resolver("https://dns.google/dns-query", "8.8.8.8", "8.8.4.4");
    public static List<InetAddress> lookup(String host, Dns primary, Dns secondary) throws UnknownHostException {
        // Literal addresses and localhost never leave the device or invoke system DNS.
        if (host.equalsIgnoreCase("localhost")) return Collections.singletonList(InetAddress.getByAddress(new byte[]{127,0,0,1}));
        if (host.matches("[0-9.]+") || host.contains(":")) return Collections.singletonList(InetAddress.getByName(host));
        try { List<InetAddress> result = primary.lookup(host); if (!result.isEmpty()) return result; }
        catch (UnknownHostException ignored) {}
        List<InetAddress> result = secondary.lookup(host);
        if (result.isEmpty()) throw new UnknownHostException("Encrypted DNS returned no addresses");
        return result; // No plaintext DNS fallback.
    }
    public static final Dns DNS = host -> lookup(host, PRIMARY, SECONDARY);
    public static CertificatePinner pins(String workerUrl, String cloudUrl, String csv) {
        CertificatePinner.Builder pins = new CertificatePinner.Builder();
        // Existing WORKER_PINS must never be applied to a cloud, IPTV or CDN host.
        if (csv == null || csv.trim().isEmpty()) return pins.build();
        HttpUrl target = HttpUrl.parse(workerUrl == null ? "" : workerUrl);
        if (target == null || !target.isHttps()) throw new IllegalArgumentException("WORKER_PINS requires HTTPS WORKER_URL");
        for (String raw : csv.split(",")) {
            String pin = raw.trim();
            if (pin.isEmpty()) continue;
            if (pin.matches("[a-fA-F0-9]{64}")) {
                byte[] hash = new byte[32];
                for (int i=0; i<32; i++) hash[i] = (byte) Integer.parseInt(pin.substring(i*2,i*2+2),16);
                pin = java.util.Base64.getEncoder().encodeToString(hash);
            }
            pins.add(target.host(), pin.startsWith("sha256/") ? pin : "sha256/" + pin);
        }
        return pins.build();
    }
    private static final CertificatePinner PINNER = pins(BuildConfig.WORKER_URL, BuildConfig.CLOUD_URL, BuildConfig.WORKER_PINS);
    public static OkHttpClient.Builder builder() {
        return new OkHttpClient.Builder().dns(DNS).proxy(Proxy.NO_PROXY).certificatePinner(PINNER)
                .addInterceptor(chain -> {
                    if (InterceptionGuard.isBlocked()) throw new IOException("Network interception detected");
                    return chain.proceed(chain.request());
                });
    }
    public static SecureUrlConnection open(URL url) throws IOException {
        return new SecureUrlConnection(url, builder().build());
    }
}
