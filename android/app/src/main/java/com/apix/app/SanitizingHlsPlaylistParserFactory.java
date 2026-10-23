package com.apix.app;

import android.net.Uri;
import androidx.annotation.Nullable;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist;
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist;
import androidx.media3.exoplayer.hls.playlist.HlsPlaylist;
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser;
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParserFactory;
import androidx.media3.exoplayer.upstream.ParsingLoadable;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

@UnstableApi
public class SanitizingHlsPlaylistParserFactory implements HlsPlaylistParserFactory {

    @Override
    public ParsingLoadable.Parser<HlsPlaylist> createPlaylistParser() {
        return new SanitizingParser(new HlsPlaylistParser());
    }

    @Override
    public ParsingLoadable.Parser<HlsPlaylist> createPlaylistParser(
            HlsMultivariantPlaylist multivariantPlaylist,
            @Nullable HlsMediaPlaylist previousMediaPlaylist) {
        return new SanitizingParser(new HlsPlaylistParser(multivariantPlaylist, previousMediaPlaylist));
    }

    public static String sanitizeManifest(String manifest) {
        if (manifest == null) return null;
        String m = manifest.trim();
        if (!m.contains("#EXTM3U") && !m.contains("#EXTINF")) {
            return manifest;
        }
        // Normalize single-line or space-separated manifests
        if (!m.contains("
") && m.contains("#EXT")) {
            m = m.replaceAll("(?<!
)(#EXT)", "
").trim();
            if (!m.startsWith("#EXTM3U")) {
                m = "#EXTM3U
" + m;
            }
        }
        String[] lines = m.split("?
", -1);
        StringBuilder sb = new StringBuilder(m.length() + 64);
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim();
            // Drop EXT-X-START to tolerate malformed attributes
            if (line.regionMatches(true, 0, "#EXT-X-START", 0, 12)) {
                continue;
            }
            sb.append(line);
            if (i < lines.length - 1) {
                sb.append('
');
            }
        }
        return sb.toString();
    }

    private static class SanitizingParser implements ParsingLoadable.Parser<HlsPlaylist> {
        private final ParsingLoadable.Parser<HlsPlaylist> delegate;

        SanitizingParser(ParsingLoadable.Parser<HlsPlaylist> delegate) {
            this.delegate = delegate;
        }

        @Override
        public HlsPlaylist parse(Uri uri, InputStream inputStream) throws IOException {
            StringBuilder sb = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(inputStream, StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    sb.append(line).append('\n');
                }
            }
            String sanitized = sanitizeManifest(sb.toString());
            ByteArrayInputStream bais = new ByteArrayInputStream(sanitized.getBytes(StandardCharsets.UTF_8));
            return delegate.parse(uri, bais);
        }
    }
}
