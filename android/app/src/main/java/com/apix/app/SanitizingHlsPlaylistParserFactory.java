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

/**
 * Compatibility parser for non-standard HLS manifests.
 *
 * Normal, valid HLS playlists are passed to Media3 unchanged. The sanitizer is
 * used only as a recovery attempt when Media3 rejects the original manifest.
 */
@OptIn(markerClass = UnstableApi.class)
public final class SanitizingHlsPlaylistParserFactory implements HlsPlaylistParserFactory {

    private static final Pattern SEGMENT_LINE_PATTERN = Pattern.compile(
            "^(\\s*#EXTINF:[^,]+,)\\s*(\\S+\\.(?:js|ts|m4s|mp4|html|bin|aac|m4a|m3u8)(?:\\?\\S*)?)$",
            Pattern.CASE_INSENSITIVE
    );

    private final DefaultHlsPlaylistParserFactory defaultFactory =
            new DefaultHlsPlaylistParserFactory();

    @Override
    public ParsingLoadable.Parser<HlsPlaylist> createPlaylistParser() {
        return new SanitizingPlaylistParser(defaultFactory.createPlaylistParser());
    }

    @Override
    public ParsingLoadable.Parser<HlsPlaylist> createPlaylistParser(
            HlsMultivariantPlaylist multivariantPlaylist,
            @Nullable HlsMediaPlaylist previousMediaPlaylist) {
        return new SanitizingPlaylistParser(
                defaultFactory.createPlaylistParser(multivariantPlaylist, previousMediaPlaylist)
        );
    }

    public static String sanitize(String manifest) {
        if (manifest == null || manifest.isEmpty()) {
            return manifest;
        }

        String normalized = manifest;
        // Repair a flat response containing tags but no line separators.
        if (!normalized.contains("\n") && normalized.contains("#EXT")) {
            normalized = normalized.replaceAll("\\s*(#EXT)", "\n$1").trim();
            if (!normalized.startsWith("#EXTM3U")) {
                normalized = "#EXTM3U\n" + normalized;
            }
        }

        String[] lines = normalized.split("\\r?\\n");
        StringBuilder result = new StringBuilder(normalized.length() + 256);

        for (String sourceLine : lines) {
            String line = sourceLine.trim();
            if (line.isEmpty()) {
                continue;
            }

            Matcher matcher = SEGMENT_LINE_PATTERN.matcher(line);
            if (matcher.matches()) {
                result.append(matcher.group(1)).append('\n');
                result.append(matcher.group(2)).append('\n');
            } else {
                result.append(line).append('\n');
            }
        }
        return result.toString();
    }

    private static final class SanitizingPlaylistParser
            implements ParsingLoadable.Parser<HlsPlaylist> {

        private final ParsingLoadable.Parser<HlsPlaylist> delegate;

        SanitizingPlaylistParser(ParsingLoadable.Parser<HlsPlaylist> delegate) {
            this.delegate = delegate;
        }

        @Override
        public HlsPlaylist parse(Uri uri, InputStream inputStream) throws IOException {
            // Buffer once so both attempts receive a fresh stream. The old fallback
            // attempted to parse the already-consumed InputStream after a failure.
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int count;
            while ((count = inputStream.read(buffer)) != -1) {
                output.write(buffer, 0, count);
            }

            byte[] originalBytes = output.toByteArray();
            try {
                return delegate.parse(uri, new ByteArrayInputStream(originalBytes));
            } catch (IOException originalError) {
                String originalText = new String(originalBytes, StandardCharsets.UTF_8);
                String sanitizedText = sanitize(originalText);
                if (sanitizedText == null || sanitizedText.equals(originalText)) {
                    throw originalError;
                }

                try {
                    return delegate.parse(
                            uri,
                            new ByteArrayInputStream(sanitizedText.getBytes(StandardCharsets.UTF_8))
                    );
                } catch (IOException sanitizedError) {
                    sanitizedError.addSuppressed(originalError);
                    throw sanitizedError;
                }
            }
        }
    }
}
