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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@UnstableApi
public class SanitizingHlsPlaylistParserFactory implements HlsPlaylistParserFactory {

    private static final Pattern INLINE_EXTINF_PATTERN =
            Pattern.compile("^(\s*#EXTINF:[^,]+,)\s*(\S+\.(?:js|ts|m4s|mp4|html|bin|aac|m4a|m3u8)(?:\?\S*)?)$", Pattern.CASE_INSENSITIVE);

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
        if (!m.contains("#EXTM3U") && !m.contains("#EXTINF") && !m.contains("#EXT")) {
            return manifest;
        }

        // Normalize single-line or space-separated manifests (disguised HLS streams)
        if (!m.contains("
") && m.contains("#EXT")) {
            m = m.replaceAll("\s*(#EXT)", "
").trim();
            if (!m.startsWith("#EXTM3U")) {
                m = "#EXTM3U
" + m;
            }
        }

        String[] lines = m.split("\r?\n", -1);
        StringBuilder sb = new StringBuilder(m.length() + 128);
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.isEmpty()) {
                continue;
            }
            // Drop malformed EXT-X-START tags to tolerate broken attributes across Media3 parser versions
            if (line.regionMatches(true, 0, "#EXT-X-START", 0, 12)) {
                continue;
            }

            // Split inline segment URI into its own line if placed right after #EXTINF
            Matcher matcher = INLINE_EXTINF_PATTERN.matcher(line);
            if (matcher.matches()) {
                sb.append(matcher.group(1)).append('
');
                sb.append(matcher.group(2));
            } else {
                sb.append(line);
            }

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
                    sb.append(line).append('
');
                }
            }
            String sanitized = sanitizeManifest(sb.toString());
            ByteArrayInputStream bais = new ByteArrayInputStream(sanitized.getBytes(StandardCharsets.UTF_8));
            return delegate.parse(uri, bais);
        }
    }
}
