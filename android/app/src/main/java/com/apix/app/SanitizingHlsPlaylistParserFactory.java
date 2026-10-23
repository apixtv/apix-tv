package com.apix.app;

import android.net.Uri;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.hls.playlist.DefaultHlsPlaylistParserFactory;
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist;
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist;
import androidx.media3.exoplayer.hls.playlist.HlsPlaylist;
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParserFactory;
import androidx.media3.exoplayer.upstream.ParsingLoadable;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@OptIn(markerClass = UnstableApi.class)
public class SanitizingHlsPlaylistParserFactory implements HlsPlaylistParserFactory {

    private static final Pattern SEGMENT_LINE_PATTERN =
            Pattern.compile("^(\\s*#EXTINF:[^,]+,)\\s*(\\S+\\.(?:js|ts|m4s|mp4|html|bin|aac|m4a|m3u8)(?:\\?\\S*)?)$", Pattern.CASE_INSENSITIVE);

    private final DefaultHlsPlaylistParserFactory defaultFactory = new DefaultHlsPlaylistParserFactory();

    @Override
    public ParsingLoadable.Parser<HlsPlaylist> createPlaylistParser() {
        return new SanitizingPlaylistParser(defaultFactory.createPlaylistParser());
    }

    @Override
    public ParsingLoadable.Parser<HlsPlaylist> createPlaylistParser(
            HlsMultivariantPlaylist multivariantPlaylist,
            @Nullable HlsMediaPlaylist previousMediaPlaylist) {
        return new SanitizingPlaylistParser(
                defaultFactory.createPlaylistParser(multivariantPlaylist, previousMediaPlaylist));
    }

    public static String sanitize(String manifest) {
        if (manifest == null || manifest.isEmpty()) {
            return manifest;
        }

        String m = manifest;
        // Fix playlists that come as a single flat string without line breaks
        if (!m.contains("\n") && m.contains("#EXT")) {
            m = m.replaceAll("\\s*(#EXT)", "\n$1").trim();
            if (!m.startsWith("#EXTM3U")) {
                m = "#EXTM3U\n" + m;
            }
        }

        String[] lines = m.split("\\r?\\n");
        StringBuilder sb = new StringBuilder(m.length() + 256);

        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.isEmpty()) {
                continue;
            }

            Matcher matcher = SEGMENT_LINE_PATTERN.matcher(line);
            if (matcher.find()) {
                sb.append(matcher.group(1)).append('\n');
                sb.append(matcher.group(2)).append('\n');
            } else {
                sb.append(line).append('\n');
            }
        }
        return sb.toString();
    }

    private static final class SanitizingPlaylistParser implements ParsingLoadable.Parser<HlsPlaylist> {
        private final ParsingLoadable.Parser<HlsPlaylist> delegate;

        public SanitizingPlaylistParser(ParsingLoadable.Parser<HlsPlaylist> delegate) {
            this.delegate = delegate;
        }

        @Override
        public HlsPlaylist parse(Uri uri, InputStream inputStream) throws IOException {
            try {
                ByteArrayOutputStream baos = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                int bytesRead;
                while ((bytesRead = inputStream.read(buffer)) != -1) {
                    baos.write(buffer, 0, bytesRead);
                }

                String rawManifest = new String(baos.toByteArray(), StandardCharsets.UTF_8);
                String cleanManifest = sanitize(rawManifest);

                ByteArrayInputStream sanitizedInput =
                        new ByteArrayInputStream(cleanManifest.getBytes(StandardCharsets.UTF_8));

                return delegate.parse(uri, sanitizedInput);
            } catch (Exception e) {
                return delegate.parse(uri, inputStream);
            }
        }
    }
}
