package com.apix.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.okhttp.OkHttpDataSource;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.LoadControl;
import androidx.media3.exoplayer.dash.DashChunkSource;
import androidx.media3.exoplayer.dash.DashMediaSource;
import androidx.media3.exoplayer.dash.DefaultDashChunkSource;
import androidx.media3.exoplayer.hls.HlsMediaSource;
import androidx.media3.exoplayer.hls.DefaultHlsExtractorFactory;
import androidx.media3.extractor.DefaultExtractorsFactory;
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.exoplayer.source.MergingMediaSource;
import androidx.media3.exoplayer.source.SingleSampleMediaSource;
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector;
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy;
import androidx.media3.ui.PlayerView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Resilient ExoPlayer wrapper — the ONE player of the app (live TV + movies +
 * extension links).
 *
 *  - Resolves dynamic JSON wrappers off the main thread.
 *  - Merges userAgent / Referer / Cookie / Origin / customHeaders into the
 *    HTTP DataSource and keeps them across redirects.
 *  - Sideloads external subtitles (SRT / WebVTT / TTML) coming from extensions.
 *  - Supports hot-swapping server / quality without recreating the player.
 *  - Uses an aggressive retry policy (5 silent retries) before surfacing errors.
 *  - Forces APPLICATION_M3U8 MimeType when URL is HLS-disguised.
 */
public class PlayerEngine {

    private static final String DEFAULT_UA =
            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Mobile";

    private final Context context;
    private StreamConfig config;
    private ExoPlayer player;
    private final java.util.concurrent.atomic.AtomicInteger loadVersion = new java.util.concurrent.atomic.AtomicInteger();
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final DefaultLoadErrorHandlingPolicy errorPolicy = new DefaultLoadErrorHandlingPolicy(5);

    public PlayerEngine(Context context, StreamConfig config) {
        this.context = context;
        this.config = config;
    }

    public ExoPlayer build(PlayerView view) {
        // Larger buffers help on flaky mobile connections.
        LoadControl loadControl = new DefaultLoadControl.Builder()
                .setBufferDurationsMs(30_000, 120_000, 2_500, 5_000)
                .setPrioritizeTimeOverSizeThresholds(true)
                .build();

        DefaultRenderersFactory renderersFactory = new DefaultRenderersFactory(context)
                .setEnableDecoderFallback(true);

        DataSource.Factory boot = baseDataSourceFactory(buildHeaderMap(config, null), null);
        DefaultMediaSourceFactory mediaFactory = new DefaultMediaSourceFactory(boot)
                .setLoadErrorHandlingPolicy(errorPolicy);

        player = new ExoPlayer.Builder(context)
                .setRenderersFactory(renderersFactory)
                .setTrackSelector(new DefaultTrackSelector(context))
                .setMediaSourceFactory(mediaFactory)
                .setLoadControl(loadControl)
                .build();

        player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon()
                .setPreferredTextLanguage("ar").setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).build());
        attachErrorListener();
        view.setPlayer(player);
        new RetryManager().attach(player, config);

        if (config != null && config.url != null && !config.url.trim().isEmpty()) {
            load(config.url, null, null, config.startPositionMs);
        }

        return player;
    }

    /**
     * Load (or hot-swap to) a URL, keeping every header/UA/DRM/subtitle rule
     * of the current config. Used by the server & quality pickers.
     */
    /** Update metadata and load the first real source after the waiting player was opened. */
    public void updateConfig(StreamConfig updated) {
        if (updated == null) return;
        this.config = updated;
        if (updated.url != null && !updated.url.trim().isEmpty()) {
            load(updated.url, null, null, updated.startPositionMs);
        }
    }

    public void updateMetadata(StreamConfig updated, boolean captionsChanged) {
        this.config = updated;
        if (captionsChanged && player != null && updated.url != null) {
            boolean playing = player.getPlayWhenReady();
            load(updated.url, null, null, player.getCurrentPosition(), playing);
        }
    }
    public void release() {
        loadVersion.incrementAndGet();
        io.shutdownNow();
        if (player != null) { player.release(); player = null; }
    }

    public void load(final String rawUrl,
                     final Map<String, String> extraHeaders,
                     final String uaOverride,
                     final long startPositionMs) {
        load(rawUrl, extraHeaders, uaOverride, startPositionMs, true);
    }
    private void load(final String rawUrl, final Map<String, String> extraHeaders,
                      final String uaOverride, final long startPositionMs, final boolean playing) {
        final int version = loadVersion.incrementAndGet();
        io.execute(() -> {
            if (version != loadVersion.get()) return;
            DynamicStreamResolver.Resolved r = DynamicStreamResolver.resolve(rawUrl);
            Map<String, String> merged = buildHeaderMap(config, r);
            if (extraHeaders != null) {
                for (Map.Entry<String, String> e : extraHeaders.entrySet()) {
                    if (notEmpty(e.getKey()) && e.getValue() != null) merged.put(e.getKey(), e.getValue());
                }
            }
            String ua = notEmpty(uaOverride) ? uaOverride : pickUserAgent(config, r);

            // ONE shared HTTP factory so manifest + chunks carry the same headers.
            DataSource.Factory sharedFactory = baseDataSourceFactory(merged, ua);

            MediaItem mediaItem = MediaSourceBuilder.build(config, r.url, r.forceHls);
            MediaSource source = buildMediaSource(mediaItem, r.url, r.forceHls, sharedFactory, errorPolicy);
            source = attachExternalSubtitles(source, sharedFactory);

            final MediaSource finalSource = source;
            new Handler(Looper.getMainLooper()).post(() -> {
                try {
                    if (player == null || finalSource == null || version != loadVersion.get()) return;
                    player.setMediaSource(finalSource);
                    player.prepare();
                    if (startPositionMs > 0) player.seekTo(startPositionMs);
                    player.setPlayWhenReady(playing);
                } catch (Exception e) {
                    showError("init failed", e.getMessage());
                }
            });
        });
    }

    /** Switch to another server/quality, resuming at the current position. */
    public void switchTo(String url, Map<String, String> headers, String userAgent) {
        long pos = player != null ? player.getCurrentPosition() : 0L;
        boolean vod = config != null && config.isVod;
        load(url, headers, userAgent, vod ? pos : 0L);
    }

    /**
     * Merge sideloaded subtitle tracks into the media source. Needed because we
     * build HLS/DASH sources directly (DefaultMediaSourceFactory is bypassed).
     */
    private MediaSource attachExternalSubtitles(MediaSource video, DataSource.Factory factory) {
        if (video == null || config == null || !config.hasSubtitleTracks()) return video;
        List<MediaSource> all = new ArrayList<>();
        all.add(video);
        for (StreamConfig.SubtitleTrack t : config.subtitleTracks) {
            if (t == null || !notEmpty(t.url)) continue;
            try {
                DataSource.Factory subFactory = factory;
                if (t.headers != null && !t.headers.isEmpty()) {
                    subFactory = baseDataSourceFactory(t.headers, null);
                }
                // Local sidecar files (subtitles unpacked from an archive) need the file:// scheme;
                // DefaultDataSource keeps HTTP(S) on the same OkHttp factory.
                subFactory = new androidx.media3.datasource.DefaultDataSource.Factory(context, subFactory);
                MediaItem.SubtitleConfiguration cfg =
                        new MediaItem.SubtitleConfiguration.Builder(Uri.parse(t.url))
                                .setMimeType(subtitleMime(t))
                                .setLanguage(notEmpty(t.language) ? t.language : null)
                                .setLabel(notEmpty(t.name) ? t.name : t.language)
                                .setSelectionFlags("ar".equals(t.language) || "ara".equals(t.language) ? C.SELECTION_FLAG_DEFAULT : 0)
                                .build();
                all.add(new SingleSampleMediaSource.Factory(subFactory)
                        .setLoadErrorHandlingPolicy(errorPolicy)
                        .createMediaSource(cfg, C.TIME_UNSET));
            } catch (Throwable ignored) {}
        }
        if (all.size() == 1) return video;
        return new MergingMediaSource(all.toArray(new MediaSource[0]));
    }

    private static String subtitleMime(StreamConfig.SubtitleTrack t) {
        if (notEmpty(t.mimeType)) return t.mimeType;
        String u = t.url != null ? t.url.toLowerCase() : "";
        if (u.contains(".vtt")) return MimeTypes.TEXT_VTT;
        if (u.contains(".ttml") || u.contains(".dfxp") || u.contains(".xml")) return MimeTypes.APPLICATION_TTML;
        if (u.contains(".ass") || u.contains(".ssa")) return MimeTypes.TEXT_SSA;
        return MimeTypes.APPLICATION_SUBRIP;
    }

    /**
     * Build a typed MediaSource bound to the supplied DataSource.Factory.
     * For DASH this guarantees both the manifest loader AND chunk loader
     * share the same factory (so Referer/UA stick to every request).
     */
    private MediaSource buildMediaSource(
            MediaItem mediaItem,
            String resolvedUrl,
            boolean forceHls,
            DataSource.Factory factory,
            DefaultLoadErrorHandlingPolicy errorPolicy) {
        if (mediaItem == null) return null;
        String lower = resolvedUrl != null ? resolvedUrl.toLowerCase() : "";
        String pathOnly = lower.split("[?#]", 2)[0];
        boolean isDash = lower.contains(".mpd");
        boolean isHls = forceHls || pathOnly.endsWith(".css") || lower.contains(".m3u8") || lower.contains("#hls") || lower.contains("/hls/")
                || lower.contains("master.txt") || lower.contains("playlist.txt") || lower.endsWith(".txt") || lower.contains(".txt?")
                || lower.contains("/media/") || lower.contains("aniembed") || lower.contains("animeembed")
                || (mediaItem.localConfiguration != null && MimeTypes.APPLICATION_M3U8.equals(mediaItem.localConfiguration.mimeType));

        if (isDash) {
            DashChunkSource.Factory chunkFactory = new DefaultDashChunkSource.Factory(factory);
            return new DashMediaSource.Factory(chunkFactory, /* manifestDataSourceFactory= */ factory)
                    .setLoadErrorHandlingPolicy(errorPolicy)
                    .createMediaSource(mediaItem);
        }
        DefaultExtractorsFactory extractorsFactory = new DefaultExtractorsFactory()
                .setTsExtractorFlags(
                        DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES |
                        DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS);

        if (isHls) {
            DefaultHlsExtractorFactory hlsExtractorFactory = new DefaultHlsExtractorFactory(
                    DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES |
                    DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS,
                    true);
            return new HlsMediaSource.Factory(factory)
                    .setExtractorFactory(hlsExtractorFactory)
                    .setPlaylistParserFactory(new SanitizingHlsPlaylistParserFactory())
                    .setAllowChunklessPreparation(false)
                    .setLoadErrorHandlingPolicy(errorPolicy)
                    .createMediaSource(mediaItem);
        }
        // Fallback: progressive / generic — DefaultMediaSourceFactory route.
        DefaultMediaSourceFactory generic = new DefaultMediaSourceFactory(factory, extractorsFactory)
                .setLoadErrorHandlingPolicy(errorPolicy);
        return generic.createMediaSource(mediaItem);
    }

    public ExoPlayer getPlayer() { return player; }

    // ---- helpers ----------------------------------------------------------

    private DataSource.Factory baseDataSourceFactory(Map<String, String> headers, String ua) {
        OkHttpDataSource.Factory f = new OkHttpDataSource.Factory(
                com.apix.app.security.SecureNetwork.builder()
                    .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
                    .readTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
                    .followRedirects(true).followSslRedirects(true).build())
                .setUserAgent(ua != null ? ua : DEFAULT_UA);
        if (headers != null && !headers.isEmpty()) {
            f.setDefaultRequestProperties(headers);
        }
        return f;
    }

    private static String pickUserAgent(StreamConfig c, DynamicStreamResolver.Resolved r) {
        if (r != null && r.userAgent != null && !r.userAgent.isEmpty()) return r.userAgent;
        if (c != null && c.headers != null && c.headers.userAgent != null
                && !c.headers.userAgent.isEmpty()) return c.headers.userAgent;
        if (c != null && c.customHeaders != null) {
            for (Map.Entry<String, String> entry : c.customHeaders.entrySet()) {
                if ("User-Agent".equalsIgnoreCase(entry.getKey()) && notEmpty(entry.getValue())) return entry.getValue();
            }
        }
        String sourceUrl = r != null && notEmpty(r.url) ? r.url : (c != null ? c.url : null);
        if (isMajedCssHlsUrl(sourceUrl)) {
            return "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/145.0.0.0 Mobile Safari/537.36";
        }
        return null;
    }

    private static Map<String, String> buildHeaderMap(StreamConfig c, DynamicStreamResolver.Resolved r) {
        Map<String, String> m = new HashMap<>();
        if (c != null) {
            if (c.headers != null) {
                if (notEmpty(c.headers.referer))  m.put("Referer", c.headers.referer);
                if (notEmpty(c.headers.cookie))   m.put("Cookie",  c.headers.cookie);
                if (notEmpty(c.headers.origin))   m.put("Origin",  c.headers.origin);
            }
            if (c.customHeaders != null) {
                for (Map.Entry<String, String> e : c.customHeaders.entrySet()) {
                    if (notEmpty(e.getKey()) && e.getValue() != null) m.put(e.getKey(), e.getValue());
                }
            }
            // Legacy "url|key:val|key2:val2" tail.
            if (c.url != null && c.url.contains("|")) {
                String[] parts = c.url.split("\\|");
                for (int i = 1; i < parts.length; i++) {
                    DynamicStreamResolver.parseEncodedHeaders(parts[i], m);
                }
            }
        }
        if (r != null) {
            if (notEmpty(r.referer)) m.put("Referer", r.referer);
            if (r.headers != null) m.putAll(r.headers);
        }
        String sourceUrl = r != null && notEmpty(r.url) ? r.url : (c != null ? c.url : null);
        if (isMajedCssHlsUrl(sourceUrl) && !hasHeaderIgnoreCase(m, "Referer")) {
            m.put("Referer", "https://player.majedfiles.site");
        }
        return m;
    }

    private static boolean hasHeaderIgnoreCase(Map<String, String> headers, String name) {
        for (String key : headers.keySet()) {
            if (key != null && key.equalsIgnoreCase(name)) return true;
        }
        return false;
    }

    private static boolean isMajedCssHlsUrl(String url) {
        if (url == null) return false;
        try {
            Uri uri = Uri.parse(url);
            String host = uri.getHost();
            String path = uri.getPath();
            return host != null && host.equalsIgnoreCase("smarter.majedfiles.site")
                    && path != null && path.toLowerCase().endsWith(".css");
        } catch (Exception ignored) {
            return false;
        }
    }

    private static boolean notEmpty(String s) { return s != null && !s.isEmpty(); }

    private void attachErrorListener() {
        player.addListener(new Player.Listener() {
            @Override
            public void onPlayerError(PlaybackException error) {
                String cause = (error.getCause() != null) ? error.getCause().getMessage() : "—";
                showError(error.getErrorCodeName(), cause);
            }
        });
    }

    private void showError(String code, String detail) {
        new Handler(Looper.getMainLooper()).post(() -> {
            if (context instanceof Activity && !((Activity) context).isFinishing()) {
                new AlertDialog.Builder(context)
                        .setTitle("⚠️ توقف المشغل")
                        .setMessage("نوع الخطأ:\n" + code + "\n\nالتفاصيل:\n" + detail)
                        .setPositiveButton("حسناً", null)
                        .setCancelable(false)
                        .show();
            }
        });
    }
}
