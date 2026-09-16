package com.apix.app;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Watch-progress storage for VOD content (movies / episodes).
 *
 * Replaces the Movie Engine's DataStoreHelper position tracking with a tiny
 * SharedPreferences store owned by the unified APiX player. Live streams never
 * write here.
 */
public final class PlaybackProgressStore {

    private static final String PREFS = "apix_playback_progress";
    private static final String POS = "pos_";
    private static final String DUR = "dur_";
    /** Below this we treat it as "not really started". */
    private static final long MIN_SAVE_MS = 20_000L;
    /** Within this of the end we treat it as "watched" and restart next time. */
    private static final long END_MARGIN_MS = 90_000L;

    private PlaybackProgressStore() {}

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static void save(Context c, String key, long positionMs, long durationMs) {
        if (c == null || key == null || key.isEmpty()) return;
        if (positionMs < MIN_SAVE_MS) return;
        if (durationMs > 0 && positionMs > durationMs - END_MARGIN_MS) {
            clear(c, key);
            return;
        }
        prefs(c).edit()
                .putLong(POS + key, positionMs)
                .putLong(DUR + key, durationMs)
                .apply();
    }

    public static long position(Context c, String key) {
        if (c == null || key == null || key.isEmpty()) return 0L;
        return prefs(c).getLong(POS + key, 0L);
    }

    public static long duration(Context c, String key) {
        if (c == null || key == null || key.isEmpty()) return 0L;
        return prefs(c).getLong(DUR + key, 0L);
    }

    public static boolean isWatched(Context c, String key) {
        long d = duration(c, key);
        return d > 0 && position(c, key) >= d - END_MARGIN_MS;
    }

    public static void clear(Context c, String key) {
        if (c == null || key == null || key.isEmpty()) return;
        prefs(c).edit().remove(POS + key).remove(DUR + key).apply();
    }
}
