package com.apix.app;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.Toast;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.graphics.Color;
import android.view.Gravity;
import androidx.annotation.OptIn;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.media3.common.C;
import androidx.media3.common.TrackGroup;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.TrackSelectionParameters;
import androidx.media3.common.Tracks;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.ui.AspectRatioFrameLayout;
import androidx.media3.ui.PlayerView;
import com.google.gson.Gson;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The one and only APiX player: live TV, movies and extension links.
 *
 * Live behaviour is unchanged. When the config carries servers/variants,
 * subtitles or a progress key (movies & extensions), the extra controls and
 * resume logic light up automatically.
 */
@OptIn(markerClass = UnstableApi.class)
public class PlayerActivity extends AppCompatActivity {

    private PlayerView playerView;
    private PlayerEngine engine;
    private ExternalAudioMixer audioMixer;
    private ImageView logoOverlay;
    private FrameLayout root;
    private View waitingOverlay;

    private StreamConfig config;
    private kotlinx.coroutines.Job movieUpdates;
    private boolean firstMovieSource;
    private String pendingResumeKey;
    private String lastMoviePayload;
    private int serverIndex = 0;
    private int variantIndex = 0;

    private final Handler progressHandler = new Handler(Looper.getMainLooper());
    private Runnable progressTicker;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        com.apix.app.util.DisplayRefreshRateHelper.resetToSystemDefault(this);

        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            android.view.WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(lp);
        }
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(getWindow(), false);

        // Block screen recording / casting from capturing protected streams.
        getWindow().setFlags(
                WindowManager.LayoutParams.FLAG_SECURE,
                WindowManager.LayoutParams.FLAG_SECURE);
        setContentView(R.layout.activity_player);
        hideSystemUi();

        root = findViewById(R.id.player_root);
        playerView = findViewById(R.id.playerView);
        logoOverlay = findViewById(R.id.logo_overlay);

        if (getIntent().getBooleanExtra("closeWaitingPlayer", false)) {
            finish();
            return;
        }
        String json = getIntent().getStringExtra("streamConfig");

        if (json == null) {
            Toast.makeText(this, "No config", Toast.LENGTH_LONG).show();
            finish();
            return;
        }

        config = new Gson().fromJson(json, StreamConfig.class);
        if (config != null && config.workId != null) lastWorkId = config.workId;
        if (config == null) { finish(); return; }
        firstMovieSource = config.url != null && !config.url.trim().isEmpty() && !config.waitingForSources;

        StreamAnalyzer.analyze(config);

        // VOD resume: honour a stored position when the caller didn't supply one.
        if (config.isVod && config.startPositionMs <= 0 && config.progressKey != null) {
            config.startPositionMs = PlaybackProgressStore.position(this, config.progressKey);
        }

        // If the caller passed servers/variants but no flat url, start with the
        // first (best) one.
        if ((config.url == null || config.url.isEmpty()) && config.hasServers()) {
            StreamConfig.Server s = config.servers.get(0);
            config.url = s.bestUrl();
            applyServerHeaders(s, s.hasVariants() ? s.variants.get(0) : null);
        }

        engine = new PlayerEngine(this, config);
        engine.build(playerView);
        if (config.waitingForSources || config.url == null || config.url.trim().isEmpty()) {
            showWaitingOverlay(config.title);
        }

        // Panel-driven aspect ratio enforcement — applied AFTER engine.build()
        // so it overrides the layout default (app:resize_mode="fit").
        applyAspectRatio(config);

        // Wire up the resize button to cycle modes (or hide if panel locked).
        setupResizeButton(config);
        setupBackButton();
        setupServerButton();
        setupQualityButton();
        setupSubtitleButton();
        startProgressTicker();
        if (getIntent().getBooleanExtra("moviePlayback", false)) {
            movieUpdates = com.apix.app.player.MoviePlayerUpdates.observe(this::applyMovieUpdate);
        }

        // External audio source: keep main video playing MUTED while a headless
        // ExoPlayer plays the external audio source (m3u8/mp3/etc.) in sync.
        if (config.hasAudioSources()) {
            String externalUrl = config.audioSources.get(0).url;
            if (externalUrl != null && !externalUrl.isEmpty() && engine.getPlayer() != null) {
                audioMixer = new ExternalAudioMixer(this);
                audioMixer.attach(engine.getPlayer(), externalUrl);
            }
        }

        // Smart Logo Overlay (panel-supplied URL + percent coords)
        if (config.logoOverlay != null && config.logoOverlay.url != null
                && !config.logoOverlay.url.isEmpty()) {
            renderLogoOverlay(config.logoOverlay);
        }
    }

    @Override
    protected void onNewIntent(android.content.Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent.getBooleanExtra("closeWaitingPlayer", false)) {
            finish();
            return;
        }
        String json = intent.getStringExtra("streamConfig");
        if (json == null || json.trim().isEmpty()) return;
        try {
            StreamConfig updated = new Gson().fromJson(json, StreamConfig.class);
            if (updated == null) return;
            config = updated;
            if (engine != null) engine.updateConfig(updated);
            setupResizeButton(config);
            setupServerButton();
            setupQualityButton();
            setupSubtitleButton();
            if (config.waitingForSources || config.url == null || config.url.trim().isEmpty()) {
                showWaitingOverlay(config.title);
            } else {
                hideWaitingOverlay();
            }
        } catch (Throwable error) {
            android.util.Log.e("PlayerActivity", "Could not update waiting player configuration", error);
        }
    }

    private void applyMovieUpdate(String json) {
        if (isFinishing() || isDestroyed() || json.equals(lastMoviePayload)) return;
        lastMoviePayload = json;
        try {
            org.json.JSONObject rootJson = new org.json.JSONObject(json);
            if (rootJson.has("sourceError")) {
                hideWaitingOverlay();
                Toast.makeText(this, rootJson.optString("sourceError"), Toast.LENGTH_LONG).show();
                return;
            }
            StreamConfig incoming = new Gson().fromJson(json, StreamConfig.class);
            if (incoming == null) return;
            if (incoming.waitingForSources && incoming.workId != null) lastWorkId = incoming.workId;
            boolean same = com.apix.app.player.StreamPlaybackUpdates.sameContent(config, incoming);
            if (!same) { saveProgress(); firstMovieSource = false; }
            if (incoming.waitingForSources) {
                if (!same) {
                    config = incoming;
                    engine.getPlayer().stop();
                    engine.getPlayer().clearMediaItems();
                    showWaitingOverlay(incoming.title);
                }
                return;
            }
            if (incoming.url == null || incoming.url.trim().isEmpty()) return;
            if (firstMovieSource && same) {
                String oldSubs = new Gson().toJson(config.subtitleTracks);
                config = com.apix.app.player.StreamPlaybackUpdates.metadata(config, incoming);
                boolean captionsChanged = !oldSubs.equals(new Gson().toJson(config.subtitleTracks));
                engine.updateMetadata(config, captionsChanged);
            } else {
                // Offer an explicit resume/restart choice when returning to saved VOD progress.
                long savedPosition = incoming.isVod && incoming.progressKey != null
                        ? PlaybackProgressStore.position(this, incoming.progressKey) : 0L;
                if (pendingResumeKey != null && pendingResumeKey.equals(incoming.progressKey)) return;
                if (savedPosition > 0L && !incoming.progressKey.equals(pendingResumeKey)) {
                    pendingResumeKey = incoming.progressKey;
                    showResumeChoice(incoming, savedPosition);
                    return;
                }
                applyResolvedMovieConfig(incoming);
            }
            hideWaitingOverlay();
            setupServerButton(); setupQualityButton(); setupSubtitleButton();
        } catch (Exception error) {
            android.util.Log.w("PlayerActivity", "Movie update rejected", error);
        }
    }

    /** Work of the current request, from the waiting payload (sources do not carry it). */
    private String lastWorkId;

    private void showResumeChoice(StreamConfig incoming, long savedPosition) {
        String kind = incoming.isMovie ? "الفيلم" : "الحلقة";
        String text = "وجدنا موضع المشاهدة السابق: " + PlaybackProgressStore.formatTime(savedPosition);
        new android.app.AlertDialog.Builder(this)
                .setTitle("متابعة " + kind + "؟")
                .setMessage(text)
                .setPositiveButton("أكمل من حيث وصلت", (dialog, which) -> {
                    incoming.startPositionMs = savedPosition;
                    pendingResumeKey = null;
                    applyResolvedMovieConfig(incoming);
                    hideWaitingOverlay();
                    setupServerButton(); setupQualityButton(); setupSubtitleButton();
                })
                .setNegativeButton("ابدأ من البداية", (dialog, which) -> {
                    PlaybackProgressStore.clear(this, incoming.progressKey);
                    incoming.startPositionMs = 0L;
                    pendingResumeKey = null;
                    applyResolvedMovieConfig(incoming);
                    hideWaitingOverlay();
                    setupServerButton(); setupQualityButton(); setupSubtitleButton();
                })
                .setNeutralButton("المزيد", (dialog, which) -> showResumeMore(incoming, savedPosition))
                .setOnCancelListener(dialog -> {
                    // Back = start from the beginning but keep the saved position (same as the
                    // Compose player), so the viewer is never left on a frozen screen.
                    incoming.startPositionMs = 0L;
                    pendingResumeKey = null;
                    applyResolvedMovieConfig(incoming);
                    hideWaitingOverlay();
                    setupServerButton(); setupQualityButton(); setupSubtitleButton();
                })
                .show();
    }

    /** «المزيد» of the resume prompt: work details, server choice, leave the player. */
    private void showResumeMore(StreamConfig incoming, long savedPosition) {
        final String workId = lastWorkId;
        java.util.List<String> labels = new java.util.ArrayList<>();
        java.util.List<Runnable> runs = new java.util.ArrayList<>();
        if (workId != null && !workId.isEmpty()) {
            labels.add("تفاصيل العمل");
            runs.add(() -> {
                com.apix.app.ui.Home.Movies.player.ApixUnifiedPlayback.INSTANCE.getDetailsRequest().setValue(workId);
                finish();
            });
        }
        labels.add("اختيار السيرفر");
        runs.add(() -> {
            // Plays from the saved position, then opens the server list on the loaded sources.
            incoming.startPositionMs = savedPosition;
            pendingResumeKey = null;
            applyResolvedMovieConfig(incoming);
            hideWaitingOverlay();
            setupServerButton(); setupQualityButton(); setupSubtitleButton();
            showServerDialog();
        });
        labels.add("رجوع");
        runs.add(this::finish);
        new android.app.AlertDialog.Builder(this)
                .setTitle("المزيد")
                .setItems(labels.toArray(new String[0]), (d, which) -> runs.get(which).run())
                .setOnCancelListener(d -> showResumeChoice(incoming, savedPosition))
                .show();
    }

    private void applyResolvedMovieConfig(StreamConfig incoming) {
        config = incoming;
        engine.updateConfig(config);
        firstMovieSource = true;
        if (progressTicker != null) progressHandler.removeCallbacks(progressTicker);
        startProgressTicker();
    }

    private void showWaitingOverlay(String title) {
        hideWaitingOverlay();
        android.widget.LinearLayout panel = new android.widget.LinearLayout(this);
        panel.setOrientation(android.widget.LinearLayout.VERTICAL);
        panel.setGravity(Gravity.CENTER);
        panel.setPadding(dp(24), dp(20), dp(24), dp(20));
        panel.setBackgroundColor(Color.BLACK);
        ProgressBar progress = new ProgressBar(this);
        panel.addView(progress, new android.widget.LinearLayout.LayoutParams(dp(42), dp(42)));
        TextView titleView = new TextView(this);
        titleView.setText(title == null || title.trim().isEmpty() ? "APiX TV" : title);
        titleView.setTextColor(Color.WHITE);
        titleView.setTextSize(17);
        titleView.setGravity(Gravity.CENTER);
        android.widget.LinearLayout.LayoutParams titleParams = new android.widget.LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
        titleParams.topMargin = dp(18);
        panel.addView(titleView, titleParams);
        TextView status = new TextView(this);
        status.setText("جارٍ البحث عن مصادر المشاهدة…");
        status.setTextColor(Color.WHITE);
        status.setTextSize(13);
        status.setGravity(Gravity.CENTER);
        android.widget.LinearLayout.LayoutParams statusParams = new android.widget.LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
        statusParams.topMargin = dp(8);
        panel.addView(status, statusParams);
        waitingOverlay = panel;
        root.addView(waitingOverlay, new FrameLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER));
    }

    private void hideWaitingOverlay() {
        if (waitingOverlay != null && waitingOverlay.getParent() instanceof android.view.ViewGroup) {
            ((android.view.ViewGroup) waitingOverlay.getParent()).removeView(waitingOverlay);
        }
        waitingOverlay = null;
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    // ================= server / quality =====================================

    private void setupBackButton() {
        View back = playerView.findViewById(R.id.exo_back);
        if (back != null) back.setOnClickListener(v -> finish());
    }

    private void setupServerButton() {
        View btn = playerView.findViewById(R.id.exo_server);
        if (btn == null) return;
        boolean multi = config != null && config.servers != null && config.servers.size() > 1;
        btn.setVisibility(multi ? View.VISIBLE : View.GONE);
        if (!multi) return;
        btn.setOnClickListener(v -> showServerDialog());
    }

    private void setupQualityButton() {
        View btn = playerView.findViewById(R.id.exo_settings);
        if (btn == null) return;
        btn.setVisibility(View.VISIBLE);
        btn.setOnClickListener(v -> showQualityDialog());
    }

    private void showServerDialog() {
        if (config == null || !config.hasServers()) return;
        final List<StreamConfig.Server> servers = config.servers;
        String[] names = new String[servers.size()];
        for (int i = 0; i < servers.size(); i++) {
            StreamConfig.Server s = servers.get(i);
            String label = s.name != null && !s.name.isEmpty() ? s.name : ("سيرفر " + (i + 1));
            int count = s.hasVariants() ? s.variants.size() : 1;
            names[i] = count > 1 ? (label + "  •  " + count + " جودات") : label;
        }
        androidx.appcompat.app.AlertDialog serverDlg = new AlertDialog.Builder(this)
                .setTitle("اختيار السيرفر")
                .setSingleChoiceItems(names, serverIndex, (d, which) -> {
                    d.dismiss();
                    selectServer(which, 0);
                })
                .setNegativeButton("إلغاء", null)
                .create();
        serverDlg.setOnDismissListener(d -> hideSystemUi());
        serverDlg.show();
    }

    private void showQualityDialog() {
        StreamConfig.Server server = currentServer();
        if (server != null && server.hasVariants() && server.variants.size() > 1) {
            final List<StreamConfig.Variant> variants = server.variants;
            String[] names = new String[variants.size()];
            for (int i = 0; i < variants.size(); i++) names[i] = variants.get(i).label();
            androidx.appcompat.app.AlertDialog qualityDlg = new AlertDialog.Builder(this)
                    .setTitle("الجودة")
                    .setSingleChoiceItems(names, variantIndex, (d, which) -> {
                        d.dismiss();
                        selectServer(serverIndex, which);
                    })
                    .setNegativeButton("إلغاء", null)
                    .create();
            qualityDlg.setOnDismissListener(d -> hideSystemUi());
            qualityDlg.show();
            return;
        }
        // Single-url server (or live): fall back to the real manifest variants.
        showManifestTrackDialog();
    }

    /** HLS/DASH internal variants + audio tracks, straight from the manifest. */
    private void showManifestTrackDialog() {
        if (engine == null || engine.getPlayer() == null) return;
        Tracks tracks = engine.getPlayer().getCurrentTracks();
        final List<String> labels = new ArrayList<>();
        final List<TrackSelectionOverride> overrides = new ArrayList<>();
        labels.add("تلقائي (Auto)");
        overrides.add(null);
        for (Tracks.Group group : tracks.getGroups()) {
            if (group.getType() != C.TRACK_TYPE_VIDEO && group.getType() != C.TRACK_TYPE_AUDIO) continue;
            TrackGroup tg = group.getMediaTrackGroup();
            for (int i = 0; i < tg.length; i++) {
                if (!group.isTrackSupported(i)) continue;
                androidx.media3.common.Format f = tg.getFormat(i);
                String label;
                if (group.getType() == C.TRACK_TYPE_VIDEO) {
                    label = (f.height > 0 ? f.height + "p" : "فيديو")
                            + (f.bitrate > 0 ? "  •  " + (f.bitrate / 1000) + "kbps" : "");
                } else {
                    label = "صوت: " + (f.label != null ? f.label
                            : (f.language != null ? f.language : "المسار " + (i + 1)));
                }
                labels.add(label);
                overrides.add(new TrackSelectionOverride(tg, i));
            }
        }
        if (labels.size() <= 1) {
            Toast.makeText(this, "لا توجد جودات إضافية", Toast.LENGTH_SHORT).show();
            return;
        }
        androidx.appcompat.app.AlertDialog manifestDlg = new AlertDialog.Builder(this)
                .setTitle("الجودة / الصوت")
                .setItems(labels.toArray(new String[0]), (d, which) -> {
                    TrackSelectionParameters.Builder b =
                            engine.getPlayer().getTrackSelectionParameters().buildUpon();
                    if (which == 0) {
                        b.clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                         .clearOverridesOfType(C.TRACK_TYPE_AUDIO);
                    } else {
                        TrackSelectionOverride o = overrides.get(which);
                        if (o != null) b.setOverrideForType(o);
                    }
                    engine.getPlayer().setTrackSelectionParameters(b.build());
                })
                .setNegativeButton("إلغاء", null)
                .create();
        manifestDlg.setOnDismissListener(d -> hideSystemUi());
        manifestDlg.show();
    }

    private StreamConfig.Server currentServer() {
        if (config == null || !config.hasServers()) return null;
        if (serverIndex < 0 || serverIndex >= config.servers.size()) return null;
        return config.servers.get(serverIndex);
    }

    private void selectServer(int sIndex, int vIndex) {
        if (config == null || !config.hasServers()) return;
        if (sIndex < 0 || sIndex >= config.servers.size()) return;
        StreamConfig.Server s = config.servers.get(sIndex);
        StreamConfig.Variant v = null;
        if (s.hasVariants()) {
            if (vIndex < 0 || vIndex >= s.variants.size()) vIndex = 0;
            v = s.variants.get(vIndex);
        }
        serverIndex = sIndex;
        variantIndex = vIndex;

        String url = v != null ? v.url : s.url;
        if (url == null || url.isEmpty()) return;
        config.url = url;
        if (v != null && v.drm != null) config.drm = v.drm;
        Map<String, String> headers = applyServerHeaders(s, v);

        Toast.makeText(this,
                (s.name != null ? s.name : "سيرفر") + (v != null ? " • " + v.label() : ""),
                Toast.LENGTH_SHORT).show();
        engine.switchTo(url, headers, s.userAgent);
    }

    /** Pushes server/variant headers into the config and returns them merged. */
    private Map<String, String> applyServerHeaders(StreamConfig.Server s, StreamConfig.Variant v) {
        Map<String, String> headers = new HashMap<>();
        if (s != null) {
            if (s.headers != null) headers.putAll(s.headers);
            if (s.referer != null && !s.referer.isEmpty()) headers.put("Referer", s.referer);
            if (s.userAgent != null && !s.userAgent.isEmpty()) {
                if (config.headers == null) config.headers = new StreamConfig.Headers();
                config.headers.userAgent = s.userAgent;
            }
        }
        if (v != null && v.headers != null) headers.putAll(v.headers);
        return headers;
    }

    // ================= subtitles ============================================

    private void setupSubtitleButton() {
        View btn = playerView.findViewById(R.id.exo_subtitle);
        if (btn == null) return;
        btn.setVisibility(View.VISIBLE);
        btn.setOnClickListener(v -> showSubtitleDialog());
    }

    private void showSubtitleDialog() {
        if (engine == null || engine.getPlayer() == null) return;
        Tracks tracks = engine.getPlayer().getCurrentTracks();
        final List<String> labels = new ArrayList<>();
        final List<TrackSelectionOverride> overrides = new ArrayList<>();
        labels.add("إيقاف الترجمة");
        overrides.add(null);
        for (Tracks.Group group : tracks.getGroups()) {
            if (group.getType() != C.TRACK_TYPE_TEXT) continue;
            TrackGroup tg = group.getMediaTrackGroup();
            for (int i = 0; i < tg.length; i++) {
                if (!group.isTrackSupported(i)) continue;
                androidx.media3.common.Format f = tg.getFormat(i);
                String name = f.label != null ? f.label
                        : (f.language != null ? f.language : "ترجمة " + (labels.size()));
                labels.add(name);
                overrides.add(new TrackSelectionOverride(tg, i));
            }
        }
        if (labels.size() <= 1) {
            Toast.makeText(this, "لا توجد ترجمات متاحة", Toast.LENGTH_SHORT).show();
            return;
        }
        androidx.appcompat.app.AlertDialog subDlg = new AlertDialog.Builder(this)
                .setTitle("الترجمة")
                .setItems(labels.toArray(new String[0]), (d, which) -> {
                    TrackSelectionParameters.Builder b =
                            engine.getPlayer().getTrackSelectionParameters().buildUpon();
                    b.clearOverridesOfType(C.TRACK_TYPE_TEXT);
                    if (which == 0) {
                        b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true);
                    } else {
                        b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false);
                        TrackSelectionOverride o = overrides.get(which);
                        if (o != null) b.setOverrideForType(o);
                    }
                    engine.getPlayer().setTrackSelectionParameters(b.build());
                })
                .setNegativeButton("إلغاء", null)
                .create();
        subDlg.setOnDismissListener(d -> hideSystemUi());
        subDlg.show();
    }

    // ================= progress =============================================

    private void startProgressTicker() {
        if (config == null || !config.isVod || config.progressKey == null) return;
        progressTicker = new Runnable() {
            @Override public void run() {
                saveProgress();
                progressHandler.postDelayed(this, 10_000L);
            }
        };
        progressHandler.postDelayed(progressTicker, 10_000L);
    }

    private void saveProgress() {
        try {
            if (config == null || !config.isVod || config.progressKey == null) return;
            if (engine == null || engine.getPlayer() == null) return;
            long pos = engine.getPlayer().getCurrentPosition();
            long dur = engine.getPlayer().getDuration();
            if (dur == C.TIME_UNSET) dur = 0L;
            PlaybackProgressStore.save(this, config.progressKey, pos, dur);
        } catch (Throwable ignored) {}
    }

    @Override
    protected void onResume() {
        super.onResume();
        hideSystemUi();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            hideSystemUi();
        }
    }

    private void hideSystemUi() {
        androidx.core.view.WindowInsetsControllerCompat controller =
                androidx.core.view.WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        if (controller != null) {
            controller.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars());
            controller.setSystemBarsBehavior(
                    androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        saveProgress();
    }

    // ================= existing behaviour (unchanged) =======================

    private void applyAspectRatio(StreamConfig config) {
        if (config == null) return;
        int mode = resolveResizeMode(config.forcedAspectRatio);
        if (mode >= 0) {
            playerView.setResizeMode(mode);
        }
    }

    /**
     * Wires the on-screen resize button.
     *  - If the panel set lockAspectRatio = true, the button is hidden.
     *  - Otherwise clicking cycles: FIT → FILL → ZOOM → FIXED_WIDTH (16:9)
     *    → FIXED_HEIGHT (4:3) → back to FIT, with a Toast label.
     */
    private void setupResizeButton(StreamConfig config) {
        View resizeBtn = playerView.findViewById(R.id.exo_resize);
        if (resizeBtn == null) return;

        if (config != null && config.lockAspectRatio) {
            resizeBtn.setVisibility(View.GONE);
            return;
        }
        resizeBtn.setVisibility(View.VISIBLE);

        resizeBtn.setOnClickListener(v -> {
            int next = nextResizeMode(playerView.getResizeMode());
            playerView.setResizeMode(next);
            Toast.makeText(PlayerActivity.this, resizeModeLabel(next), Toast.LENGTH_SHORT).show();
        });
    }

    private int nextResizeMode(int current) {
        switch (current) {
            case AspectRatioFrameLayout.RESIZE_MODE_FIT:          return AspectRatioFrameLayout.RESIZE_MODE_FILL;
            case AspectRatioFrameLayout.RESIZE_MODE_FILL:         return AspectRatioFrameLayout.RESIZE_MODE_ZOOM;
            case AspectRatioFrameLayout.RESIZE_MODE_ZOOM:         return AspectRatioFrameLayout.RESIZE_MODE_FIXED_WIDTH;
            case AspectRatioFrameLayout.RESIZE_MODE_FIXED_WIDTH:  return AspectRatioFrameLayout.RESIZE_MODE_FIXED_HEIGHT;
            case AspectRatioFrameLayout.RESIZE_MODE_FIXED_HEIGHT:
            default:                                              return AspectRatioFrameLayout.RESIZE_MODE_FIT;
        }
    }

    private String resizeModeLabel(int mode) {
        switch (mode) {
            case AspectRatioFrameLayout.RESIZE_MODE_FIT:          return "ملائم (Fit)";
            case AspectRatioFrameLayout.RESIZE_MODE_FILL:         return "تمدد (Stretch)";
            case AspectRatioFrameLayout.RESIZE_MODE_ZOOM:         return "تكبير (Zoom)";
            case AspectRatioFrameLayout.RESIZE_MODE_FIXED_WIDTH:  return "16:9";
            case AspectRatioFrameLayout.RESIZE_MODE_FIXED_HEIGHT: return "4:3";
            default:                                              return "";
        }
    }

    private int resolveResizeMode(String forced) {
        if (forced == null) return -1;
        switch (forced.toLowerCase()) {
            case "original":
            case "fit": return AspectRatioFrameLayout.RESIZE_MODE_FIT;
            case "stretch":
            case "fill": return AspectRatioFrameLayout.RESIZE_MODE_FILL;
            case "zoom":
            case "crop": return AspectRatioFrameLayout.RESIZE_MODE_ZOOM;
            case "16:9": return AspectRatioFrameLayout.RESIZE_MODE_FIXED_WIDTH;
            case "4:3": return AspectRatioFrameLayout.RESIZE_MODE_FIXED_HEIGHT;
            case "fixed_width": return AspectRatioFrameLayout.RESIZE_MODE_FIXED_WIDTH;
            case "fixed_height": return AspectRatioFrameLayout.RESIZE_MODE_FIXED_HEIGHT;
            default: return -1;
        }
    }

    /** Loads logo and positions it on top of PlayerView using percent x/y/width. */
    private void renderLogoOverlay(StreamConfig.LogoOverlay l) {
        new Thread(() -> {
            try {
                URL u = new URL(l.url);
                HttpURLConnection conn = (HttpURLConnection) com.apix.app.security.SecureNetwork.open(u);
                conn.setConnectTimeout(8000);
                conn.setReadTimeout(8000);
                InputStream is = conn.getInputStream();
                final Bitmap bmp = BitmapFactory.decodeStream(is);
                is.close();
                if (bmp == null) return;
                runOnUiThread(() -> {
                    logoOverlay.setImageBitmap(bmp);
                    logoOverlay.setAlpha(l.opacity > 0 ? l.opacity : 1.0f);

                    // Convert percent → px after layout pass.
                    root.post(() -> {
                        int rw = root.getWidth(), rh = root.getHeight();
                        // x/y/width are 0..100 percent. height auto from aspect ratio.
                        int wPct = l.width > 0 ? l.width : 12;     // default 12% wide
                        int xPct = clampPct(l.offsetX);
                        int yPct = clampPct(l.offsetY);

                        int wPx = (rw * wPct) / 100;
                        int hPx = (int) (wPx * ((float) bmp.getHeight() / Math.max(1, bmp.getWidth())));

                        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(wPx, hPx);
                        lp.leftMargin = (rw * xPct) / 100;
                        lp.topMargin = (rh * yPct) / 100;
                        // Honor `position` keyword if set (top-left/top-right/...)
                        lp.gravity = resolveGravity(l.position);
                        if (lp.gravity != android.view.Gravity.NO_GRAVITY) {
                            // For named positions, ignore offsets and let gravity do the work.
                            lp.leftMargin = (rw * xPct) / 100;
                            lp.topMargin = (rh * yPct) / 100;
                        }
                        logoOverlay.setLayoutParams(lp);
                        logoOverlay.setVisibility(View.VISIBLE);
                    });
                });
            } catch (Exception ignored) {}
        }).start();
    }

    private static int clampPct(int v) { return Math.max(0, Math.min(100, v)); }

    private static int resolveGravity(String pos) {
        if (pos == null) return android.view.Gravity.NO_GRAVITY;
        switch (pos.toLowerCase()) {
            case "top-left":     return android.view.Gravity.TOP | android.view.Gravity.START;
            case "top-right":    return android.view.Gravity.TOP | android.view.Gravity.END;
            case "bottom-left":  return android.view.Gravity.BOTTOM | android.view.Gravity.START;
            case "bottom-right": return android.view.Gravity.BOTTOM | android.view.Gravity.END;
            default: return android.view.Gravity.NO_GRAVITY;
        }
    }

    @Override
    protected void onDestroy() {
        saveProgress();
        if (movieUpdates != null) movieUpdates.cancel(null);
        if (getIntent().getBooleanExtra("moviePlayback", false)) {
            com.apix.app.ui.Home.Movies.player.ApixUnifiedPlayback.INSTANCE.cancel();
            com.apix.app.ui.screens.EpisodeNavigator.INSTANCE.clear();
        }
        if (progressTicker != null) progressHandler.removeCallbacks(progressTicker);
        super.onDestroy();
        if (audioMixer != null) audioMixer.release();
        if (engine != null && engine.getPlayer() != null) {
            engine.release();
        }
    }
}
