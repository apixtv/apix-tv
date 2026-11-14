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
 * Compatibility parser for non-standard or malformed HLS manifests.
 *
 * Normal, valid HLS playlists are passed to Media3 unchanged. The sanitizer is
 * used as a recovery attempt when Media3 rejects the original manifest (e.g.
 * malformed #EXT-X-START tags missing a TIME-OFFSET value), or to preserve URL query
 * tokens (such as ?v=... session tokens) on relative child playlists and media segments.
 */
@OptIn(markerClass = UnstableApi.class)
public final class SanitizingHlsPlaylistParserFactory implements HlsPlaylistParserFactory {

    private static final Pattern SEGMENT_LINE_PATTERN = Pattern.compile(
            "^(\\s*#EXTINF:[^,]+,)\\s*(\\S+\\.(?:js|ts|m4s|mp4|html|bin|aac|m4a|m3u8)(?:\\?\\S*)?)$",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern REGEX_TIME_OFFSET = Pattern.compile(
            "TIME-OFFSET=(-?[\\d\\.]+)\\b"
    );

    private static final Pattern URI_ATTR_PATTERN = Pattern.compile(
            "URI=\"([^\"]+)\""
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
        return sanitize(manifest, null);
    }

    public static String sanitize(String manifest, @Nullable Uri uri) {
        if (manifest == null || manifest.isEmpty()) {
            return manifest;
        }

        String normalized = manifest;
        // Strip UTF-8 byte order mark if present
        if (normalized.startsWith("\uFEFF")) {
            normalized = normalized.substring(1);
        }

        // Repair a flat response containing tags but no line separators.
        if (!normalized.contains("\n") && normalized.contains("#EXT")) {
            normalized = normalized.replaceAll("\\s*(#EXT)", "\n$1").trim();
            if (!normalized.startsWith("#EXTM3U")) {
                normalized = "#EXTM3U\n" + normalized;
            }
        }

        String query = (uri != null) ? uri.getQuery() : null;

        String[] lines = normalized.split("\\r?\\n");
        StringBuilder result = new StringBuilder(normalized.length() + 512);

        for (String sourceLine : lines) {
            String line = sourceLine.trim();
            if (line.isEmpty()) {
                continue;
            }

            // 1. Drop malformed #EXT-X-START tags.
            // RFC 8216 requires TIME-OFFSET=<decimal-number>. When a server sends
            // "#EXT-X-START:TIME-OFFSET" without a numeric value, ExoPlayer throws
            // ParserException ("Couldn't match TIME-OFFSET=(-?[\\d\\.]+)\\b").
            // For live streams, start offset is non-essential; dropping it starts safely at live edge.
            if (line.startsWith("#EXT-X-START")) {
                if (!REGEX_TIME_OFFSET.matcher(line).find()) {
                    continue;
                }
            }

            // 2. Fix segment lines where #EXTINF: is concatenated on the same line as the URL
            Matcher segmentMatcher = SEGMENT_LINE_PATTERN.matcher(line);
            if (segmentMatcher.matches()) {
                String extInf = segmentMatcher.group(1);
                String segUrl = segmentMatcher.group(2);
                if (query != null && !query.isEmpty() && !segUrl.contains("://")) {
                    segUrl = appendQuery(segUrl, query);
                }
                result.append(extInf).append('\n');
                result.append(segUrl).append('\n');
                continue;
            }

            // 3. For tags that carry embedded URI attributes (e.g. #EXT-X-MEDIA, #EXT-X-KEY),
            // preserve query tokens on relative paths.
            if (query != null && !query.isEmpty() && line.startsWith("#") && line.contains("URI=\"")) {
                line = appendQueryToUriAttributes(line, query);
            }

            // 4. Forward query parameters (e.g. session tokens ?v=...) to relative playlist / segment URLs
            if (!line.startsWith("#") && query != null && !query.isEmpty() && !line.contains("://")) {
                line = appendQuery(line, query);
            }

            result.append(line).append('\n');
        }
        return result.toString();
    }

    private static String appendQueryToUriAttributes(String line, String query) {
        Matcher matcher = URI_ATTR_PATTERN.matcher(line);
        StringBuffer sb = new StringBuffer(line.length() + 64);
        while (matcher.find()) {
            String target = matcher.group(1);
            if (target != null && !target.contains("://")) {
                String updated = appendQuery(target, query);
                matcher.appendReplacement(sb, "URI=\"" + Matcher.quoteReplacement(updated) + "\"");
            } else {
                matcher.appendReplacement(sb, matcher.group(0));
            }
        }
        matcher.appendTail(sb);
        return sb.toString();
    }

    private static String appendQuery(String url, String query) {
        if (query == null || query.isEmpty()) return url;
        if (url.contains("?")) {
            if (!url.contains(query)) {
                return url + "&" + query;
            }
            return url;
        } else {
            return url + "?" + query;
        }
    }

    private static final class SanitizingPlaylistParser
            implements ParsingLoadable.Parser<HlsPlaylist> {

        private final ParsingLoadable.Parser<HlsPlaylist> delegate;

        SanitizingPlaylistParser(ParsingLoadable.Parser<HlsPlaylist> delegate) {
            this.delegate = delegate;
        }

        @Override
        public HlsPlaylist parse(Uri uri, InputStream inputStream) throws IOException {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int count;
            while ((count = inputStream.read(buffer)) != -1) {
                output.write(buffer, 0, count);
            }

            byte[] originalBytes = output.toByteArray();
            String originalText = new String(originalBytes, StandardCharsets.UTF_8);

            // Pre-check for known fatal syntax bugs or missing session query tokens
            boolean hasMalformedStart = originalText.contains("#EXT-X-START")
                    && !REGEX_TIME_OFFSET.matcher(originalText).find();
            String query = (uri != null) ? uri.getQuery() : null;
            boolean needsTokenPropagation = query != null && !query.isEmpty()
                    && originalText.contains("\n") && !originalText.contains(query);

            if (hasMalformedStart || needsTokenPropagation) {
                String sanitizedText = sanitize(originalText, uri);
                if (sanitizedText != null && !sanitizedText.equals(originalText)) {
                    try {
                        return delegate.parse(
                                uri,
                                new ByteArrayInputStream(sanitizedText.getBytes(StandardCharsets.UTF_8))
                        );
                    } catch (IOException ignored) {
                        // Fall back to standard delegate attempt below
                    }
                }
            }

            try {
                return delegate.parse(uri, new ByteArrayInputStream(originalBytes));
            } catch (IOException originalError) {
                String sanitizedText = sanitize(originalText, uri);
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
