package com.apix.app.security;

import android.content.Context;
import android.util.Log;
import com.apix.app.BuildConfig;

import org.json.JSONObject;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Talks to the Supabase device-handshake edge function.
 * Returns ban verdict to the splash screen.
 */
public final class HandshakeClient {

    public static final class Verdict {
        public String status = "ACTIVE";        // ACTIVE / TEMP_BAN / PERMA_BAN / TAMPERED_MOD / ENVIRONMENT_DANGER / VPN_BLOCK / ERROR
        public String banUntil;
        public String reason;
        public String telegramUrl;
        public String message;
        public boolean wipe;                    // server orders local channel-cache wipe
        public String mode = "OK";              // OK / SILENT / MESSAGE — how to enforce the ban
        public String clientIp = "";            // IP observed by the server
        public boolean vpnBlockEnabled;         // control-panel VPN block switch
        public String vpnAllowedCsv = "";       // admin + code allowlist (comma separated)
    }

    /** True when {@code ip} matches an allowlist entry (exact or simple prefix like 10.0.). */
    public static boolean isIpAllowed(String ip, String csv) {
        if (ip == null || ip.isEmpty() || csv == null || csv.isEmpty()) return false;
        for (String e : csv.split(",")) {
            String t = e.trim();
            if (t.isEmpty()) continue;
            if (t.equals(ip)) return true;
            if (t.endsWith("*") && ip.startsWith(t.substring(0, t.length() - 1))) return true;
        }
        return false;
    }

    public static Verdict handshake(Context ctx, String supabaseUrl, String anonKey, String appVersion) {
        return handshake(ctx, supabaseUrl, anonKey, appVersion, true);
    }

    /**
     * @param nativeVpnGate when false the native VPN gate in nvp.cpp is NOT invoked; the caller
     *                      reads {@link Verdict#clientIp}/{@link Verdict#vpnAllowedCsv} and decides
     *                      itself (used by the continuous monitor to show the lockout screen).
     */
    public static Verdict handshake(Context ctx, String supabaseUrl, String anonKey, String appVersion,
                                    boolean nativeVpnGate) {
        Verdict v = new Verdict();

        try {
            String deviceId = DeviceIntegrity.deviceId(ctx);
            String sig = BuildConfig.DEBUG ? null : DeviceIntegrity.signatureHash(ctx);
            String dex = BuildConfig.DEBUG ? null : DeviceIntegrity.dexChecksum(ctx);
            boolean fresh = DeviceIntegrity.consumeFreshInstall(ctx);

            JSONObject body = new JSONObject();
            body.put("device_id", deviceId);
            if (!BuildConfig.DEBUG) {
                if (sig != null) body.put("signature_hash", sig);
                if (dex != null) body.put("dex_checksum", dex);
            }
            if (appVersion != null) body.put("app_version", appVersion);
            body.put("is_fresh_install", fresh);

            try {
                body.put("vpn_active", DeviceIntegrity.isVpnActive(ctx));
            } catch (Throwable ignored) {}

            URL url = new URL(supabaseUrl + "/functions/v1/device-handshake");
            HttpURLConnection c = (HttpURLConnection) com.apix.app.security.SecureNetwork.open(url);
            c.setRequestMethod("POST");
            c.setRequestProperty("Content-Type", "application/json");
            c.setRequestProperty("Authorization", "Bearer " + anonKey);
            c.setRequestProperty("apikey", anonKey);
            c.setDoOutput(true);
            c.setConnectTimeout(8000);
            c.setReadTimeout(8000);

            try (OutputStream os = c.getOutputStream()) {
                os.write(body.toString().getBytes("UTF-8"));
            }

            com.apix.app.Net.verifyPins(c);

            int code = c.getResponseCode();
            java.io.InputStream is =
                    (code >= 200 && code < 300)
                            ? c.getInputStream()
                            : c.getErrorStream();

            java.io.ByteArrayOutputStream baos =
                    new java.io.ByteArrayOutputStream();

            byte[] buf = new byte[2048];
            int n;

            while ((n = is.read(buf)) > 0) {
                baos.write(buf, 0, n);
            }

            String resp = baos.toString("UTF-8");
            JSONObject jo = new JSONObject(resp);

            // If response is the AES-GCM envelope { iv, data }, decrypt it.
            if (code >= 200 && code < 300 && jo.has("iv") && jo.has("data")) {
                try {
                    String plain =
                            com.apix.app.PayloadCipher.decryptEnvelope(resp);
                    jo = new JSONObject(plain);

                } catch (Throwable dec) {
                    Log.w("HS", "envelope decrypt failed", dec);

                    // Don't trust the encrypted envelope as-is — treat as ERROR.
                    v.status = "ERROR";
                    return v;
                }
            }

            // If the (decrypted) JSON doesn't carry a status, treat as ERROR
            // rather than silently passing through with the default "ACTIVE".
            if (!jo.has("status")) {
                Log.w(
                        "HS",
                        "missing status in handshake response: " + resp
                );

                v.status = "ERROR";
                return v;
            }

            v.status = jo.optString("status", "ERROR");
            v.banUntil = jo.optString("ban_until", null);
            v.reason = jo.optString("ban_reason", null);
            v.telegramUrl = jo.optString("telegram_url", null);
            v.message = jo.optString("message", null);
            v.wipe = jo.optBoolean("wipe", false);
            v.mode = jo.optString("mode", "OK");

            // Read control-panel security settings from the root response or
            // the common nested `settings` object.
            JSONObject settings = jo.optJSONObject("settings");
            boolean vpnBlockEnabled = jo.optBoolean(
                    "vpn_block_enabled",
                    settings != null && settings.optBoolean("vpn_block_enabled", false)
            );

            String allowedIps = null;
            Object allowedRaw = jo.opt("vpn_allowed_ips");
            if (allowedRaw == null && settings != null) {
                allowedRaw = settings.opt("vpn_allowed_ips");
            }
            if (allowedRaw instanceof org.json.JSONArray) {
                allowedIps = allowedRaw.toString();
            } else if (allowedRaw instanceof String) {
                allowedIps = ((String) allowedRaw).trim();
            } else {
                String single = jo.optString("vpn_allowed_ip", "");
                if (single.isEmpty() && settings != null) {
                    single = settings.optString("vpn_allowed_ip", "");
                }
                if (!single.isEmpty()) allowedIps = single;
            }

            v.vpnBlockEnabled = vpnBlockEnabled;
            if (allowedIps != null) {
                v.vpnAllowedCsv = allowedIps.replace("[", "").replace("]", "")
                        .replace("\"", "").replace(" ", "");
            }
            String observedIp = jo.optString("client_ip", "");
            if (observedIp.isEmpty()) observedIp = jo.optString("clientIp", "");
            if (observedIp.isEmpty() && settings != null) {
                observedIp = settings.optString("client_ip", "");
                if (observedIp.isEmpty()) observedIp = settings.optString("clientIp", "");
            }
            v.clientIp = observedIp;

            try {
                android.content.SharedPreferences.Editor vpnEdit =
                        ctx.getSharedPreferences("vpn_cache", Context.MODE_PRIVATE).edit();
                vpnEdit.putBoolean("vpn_block_enabled", vpnBlockEnabled);
                if (allowedIps != null) vpnEdit.putString("vpn_allowed_ips", allowedIps);
                vpnEdit.apply();
            } catch (Throwable ignored) {}

            // Propagate the admin debug-toast toggle to TostInfo (native + java).
            try {
                boolean hasDebugFlag = jo.has("debug_kill_toasts") || jo.has("debugKillToasts")
                        || (settings != null && (settings.has("debug_kill_toasts") || settings.has("debugKillToasts")));
                if (hasDebugFlag) {
                    boolean debugToasts = jo.has("debug_kill_toasts")
                            ? jo.optBoolean("debug_kill_toasts", false)
                            : jo.optBoolean("debugKillToasts", false);
                    if (settings != null) {
                        if (settings.has("debug_kill_toasts")) {
                            debugToasts = settings.optBoolean("debug_kill_toasts", debugToasts);
                        } else if (settings.has("debugKillToasts")) {
                            debugToasts = settings.optBoolean("debugKillToasts", debugToasts);
                        }
                    }
                    com.apix.app.security.TostInfo.setDebugEnabled(ctx, debugToasts);
                }
            } catch (Throwable ignored) {}

            // Native VPN gate — enforced in nvp.cpp after the server supplies
            // the observed IP and allow-list.
            try {
                boolean vpnUp = nativeVpnGate
                        && DeviceIntegrity.isVpnActive(ctx);

                if (vpnUp) {
                    android.content.SharedPreferences sp =
                            ctx.getSharedPreferences(
                                    "vpn_cache",
                                    Context.MODE_PRIVATE
                            );

                    if (sp.getBoolean(
                            "vpn_block_enabled",
                            false
                    )) {
                        String allowed =
                                sp.getString(
                                        "vpn_allowed_ips",
                                        "[]"
                                );

                        String csv =
                                allowed
                                        .replace("[", "")
                                        .replace("]", "")
                                        .replace("\"", "")
                                        .replace(" ", "");

                        String ip = jo.optString("client_ip", "");
                        if (ip.isEmpty()) ip = jo.optString("clientIp", "");
                        if (ip.isEmpty() && settings != null) {
                            ip = settings.optString("client_ip", "");
                            if (ip.isEmpty()) ip = settings.optString("clientIp", "");
                        }

                        com.apix.app.Net.nvpCheckVpn(
                                true,
                                ip,
                                csv
                        );
                    }
                }

            } catch (Throwable t) {
                Log.w(
                        "HS",
                        "VPN enforcement failed",
                        t
                );
            }

            Log.i(
                    "HS",
                    "verdict=" + v.status + " device=" + deviceId
            );

        } catch (Throwable t) {
            Log.w(
                    "HS",
                    "handshake error",
                    t
            );

            v.status = "ERROR"; // fail-open on network errors
        }

        return v;
    }

    private HandshakeClient() {}
}