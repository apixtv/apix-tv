package com.apix.app;

import com.google.gson.annotations.SerializedName;
import java.util.List;
import java.util.Map;

/**
 * Data class representing stream configuration passed from WebView/Compose
 */
public class StreamConfig {
    
    @SerializedName("url")
    public String url;
    
    @SerializedName("title")
    public String title;
    
    @SerializedName("actionType")
    public String actionType;

    @SerializedName("webViewOrientation")
    public String webViewOrientation;
    
    @SerializedName("headers")
    public Headers headers;
    
    @SerializedName("customHeaders")
    public Map<String, String> customHeaders;
    
    @SerializedName("drm")
    public DrmConfig drm;
    
    @SerializedName("drmLicenseHeaders")
    public Map<String, String> drmLicenseHeaders;
    
    @SerializedName("intentUri")
    public String intentUri;
    
    @SerializedName("servers")
    public List<Server> servers;
    
    @SerializedName("backupUrl")
    public String backupUrl;
    
    @SerializedName("audioSources")
    public List<AudioSource> audioSources;
    
    @SerializedName("subtitleUrl")
    public String subtitleUrl;
    
    @SerializedName("hybridPlayerType")
    public String hybridPlayerType; 

    // 🔥 الإضافات الجديدة للميزات المتقدمة لكي لا تفشل عملية البناء
    @SerializedName("dynamicApi")
    public DynamicApi dynamicApi;

    @SerializedName("logoOverlay")
    public LogoOverlay logoOverlay;

    @SerializedName("forcedAspectRatio")
    public String forcedAspectRatio;

    @SerializedName("lockAspectRatio")
    public boolean lockAspectRatio;

    // ===== Unified playback (live + movies/extensions) =====

    /** Sideloaded subtitle tracks (SRT / WebVTT / TTML) coming from extensions. */
    @SerializedName("subtitleTracks")
    public List<SubtitleTrack> subtitleTracks;

    /** Resume position in milliseconds (0 = start from beginning). */
    @SerializedName("startPositionMs")
    public long startPositionMs;

    /** Stable key used to persist watch progress (movies / episodes). */
    @SerializedName("progressKey")
    public String progressKey;

    @SerializedName("isMovie")
    public boolean isMovie;


    /** True for VOD content (movies/series) — enables resume + progress saving. */
    @SerializedName("isVod")
    public boolean isVod;

    /** True while the extension engine is resolving the first playable stream. */
    @SerializedName("waitingForSources")
    public boolean waitingForSources;

    /** Movies area: id of the work being played (resume prompt «تفاصيل العمل»). */
    @SerializedName("workId")
    public String workId;
    
    public static class Headers {
        @SerializedName("User-Agent")
        public String userAgent;
        @SerializedName("Referer")
        public String referer;
        @SerializedName("Cookie")
        public String cookie;
        @SerializedName("Origin")
        public String origin;
    }
    
    public static class DrmConfig {
        @SerializedName("licenseUrl")
        public String licenseUrl;
        @SerializedName("scheme")
        public String scheme;
        @SerializedName("keyId")
        public String keyId;
        @SerializedName("key")
        public String key;
    }
    
    /**
     * A playback server (e.g. "DM", "StreamWish"). A server may expose several
     * quality variants; the server button picks the server, the quality button
     * picks the variant inside the selected server.
     */
    public static class Server {
        @SerializedName("name")
        public String name;
        @SerializedName("url")
        public String url;
        @SerializedName("referer")
        public String referer;
        @SerializedName("userAgent")
        public String userAgent;
        @SerializedName("headers")
        public Map<String, String> headers;
        @SerializedName("variants")
        public List<Variant> variants;

        public boolean hasVariants() { return variants != null && !variants.isEmpty(); }

        /** Best (first) variant url, falling back to the legacy flat url. */
        public String bestUrl() {
            if (hasVariants()) return variants.get(0).url;
            return url;
        }
    }

    /** One quality inside a server (4K / 1080p / 720p ...). */
    public static class Variant {
        @SerializedName("name")
        public String name;
        @SerializedName("url")
        public String url;
        @SerializedName("quality")
        public int quality;
        /** "hls" | "dash" | "video" */
        @SerializedName("type")
        public String type;
        @SerializedName("headers")
        public Map<String, String> headers;
        @SerializedName("drm")
        public DrmConfig drm;

        public String label() {
            if (name != null && !name.isEmpty()) return name;
            if (quality > 0) return quality + "p";
            return "Auto";
        }
    }

    /** External subtitle track. */
    public static class SubtitleTrack {
        @SerializedName("name")
        public String name;
        @SerializedName("url")
        public String url;
        @SerializedName("language")
        public String language;
        @SerializedName("mimeType")
        public String mimeType;
        @SerializedName("headers")
        public Map<String, String> headers;
        @SerializedName("source")
        public String source;
    }
    
    public static class AudioSource {
        @SerializedName("name")
        public String name;
        @SerializedName("url")
        public String url;
    }

    // 🔥 كلاسات الميزات الجديدة (API الديناميكي واللوجو)
    public static class DynamicApi {
        @SerializedName("enabled")
        public boolean enabled;
        @SerializedName("endpoint")
        public String endpoint;
        @SerializedName("channelIdParam")
        public String channelIdParam;
        @SerializedName("method")
        public String method;
        @SerializedName("headers")
        public Map<String, String> headers;
        @SerializedName("source")
        public String source;
    }

    public static class LogoOverlay {
        @SerializedName("url")
        public String url;
        @SerializedName("position")
        public String position;
        @SerializedName("offsetX")
        public int offsetX;
        @SerializedName("offsetY")
        public int offsetY;
        @SerializedName("width")
        public int width;
        @SerializedName("height")
        public int height;
        @SerializedName("opacity")
        public float opacity;
    }
    
    public String getUserAgent() { return headers != null && headers.userAgent != null ? headers.userAgent : ""; }
    public String getReferer() { return headers != null && headers.referer != null ? headers.referer : ""; }
    public String getCookie() { return headers != null && headers.cookie != null ? headers.cookie : ""; }
    public String getOrigin() { return headers != null && headers.origin != null ? headers.origin : ""; }
    
    public boolean hasDrm() {
        return drm != null && ((drm.licenseUrl != null && !drm.licenseUrl.isEmpty()) || 
               (drm.keyId != null && !drm.keyId.isEmpty()) ||
               (drm.key != null && !drm.key.isEmpty()));
    }
    
    public boolean hasHeaders() {
        return headers != null && (
            (headers.userAgent != null && !headers.userAgent.isEmpty()) ||
            (headers.referer != null && !headers.referer.isEmpty()) ||
            (headers.cookie != null && !headers.cookie.isEmpty()) ||
            (headers.origin != null && !headers.origin.isEmpty()));
    }
    
    public boolean hasCustomHeaders() {
        return customHeaders != null && !customHeaders.isEmpty();
    }
    
    public boolean hasDrmLicenseHeaders() {
        return drmLicenseHeaders != null && !drmLicenseHeaders.isEmpty();
    }
    
    public boolean hasAudioSources() {
        return audioSources != null && !audioSources.isEmpty();
    }
    
    public boolean hasServers() { return servers != null && !servers.isEmpty(); }
    public boolean hasSubtitleTracks() { return subtitleTracks != null && !subtitleTracks.isEmpty(); }
    public boolean isNativeAction() { return actionType == null || actionType.isEmpty() || "native".equals(actionType); }
    public boolean isWebViewAction() { return "webview".equals(actionType); }
    public boolean isHybridAction() { return "shaka_web".equals(actionType) || "jw_web".equals(actionType); }
    public boolean isIntentAction() { return "intent".equals(actionType); }
}
