package com.apix.app;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import java.util.ArrayList;
import java.util.List;

/** Small, bounded local VOD watch-history store. Keeps up to 30 recent items. No media files are stored. */
public final class PlaybackProgressStore {
    private static final String PREFS = "apix_playback_progress";
    private static final String KEY_RECENT = "recent_keys_list";
    private static final String POS = "pos_", DUR = "dur_", TITLE = "title_", MOVIE = "movie_";
    public static final int MAX_ITEMS = 30;
    private static final long MIN_SAVE_MS = 5_000L, END_MARGIN_MS = 45_000L;

    public static final class ProgressRecord {
        public final String key, title;
        public final long positionMs, durationMs;
        public final boolean isMovie;
        public ProgressRecord(String key, String title, long positionMs, long durationMs, boolean isMovie) {
            this.key=key; this.title=title == null ? "" : title;
            this.positionMs=positionMs; this.durationMs=durationMs; this.isMovie=isMovie;
        }
    }
    private PlaybackProgressStore() {}
    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    public static synchronized void save(Context c, String key, long positionMs, long durationMs) {
        save(c,key,"",positionMs,durationMs,false);
    }
    public static synchronized void save(Context c, String key, String title, long positionMs, long durationMs, boolean isMovie) {
        if (c==null || key==null || key.trim().isEmpty() || positionMs<MIN_SAVE_MS) return;
        if (durationMs>0 && positionMs>=durationMs-END_MARGIN_MS) { clear(c,key); return; }
        SharedPreferences sp=prefs(c); List<String> keys=loadKeys(sp); keys.remove(key); keys.add(0,key);
        SharedPreferences.Editor e=sp.edit();
        while(keys.size()>MAX_ITEMS) removeRecord(e,keys.remove(keys.size()-1));
        e.putLong(POS+key,positionMs).putLong(DUR+key,durationMs)
            .putString(TITLE+key,title==null?"":title).putBoolean(MOVIE+key,isMovie);
        saveKeys(e,keys);
        e.commit(); // Synchronous commit to ensure progress survives immediate exit
    }
    public static synchronized ProgressRecord record(Context c,String key) {
        if(c==null||key==null||key.trim().isEmpty()) return null;
        SharedPreferences sp=prefs(c); long pos=sp.getLong(POS+key,0), dur=sp.getLong(DUR+key,0);
        if(pos<MIN_SAVE_MS || (dur>0 && pos>=dur-END_MARGIN_MS)) return null;
        return new ProgressRecord(key,sp.getString(TITLE+key,""),pos,dur,sp.getBoolean(MOVIE+key,false));
    }
    public static long position(Context c,String key) {
        ProgressRecord r=record(c,key); return r==null?0:r.positionMs;
    }
    public static long duration(Context c,String key) { return c==null||key==null?0:prefs(c).getLong(DUR+key,0); }
    public static boolean isWatched(Context c,String key) {
        long d=duration(c,key); return d>0 && position(c,key)>=d-END_MARGIN_MS;
    }
    public static synchronized void clear(Context c,String key) {
        if(c==null||key==null||key.trim().isEmpty()) return;
        SharedPreferences sp=prefs(c); List<String> keys=loadKeys(sp); keys.remove(key);
        SharedPreferences.Editor e=sp.edit(); removeRecord(e,key); saveKeys(e,keys); e.commit();
    }
    private static void removeRecord(SharedPreferences.Editor e,String k) {
        e.remove(POS+k).remove(DUR+k).remove(TITLE+k).remove(MOVIE+k);
    }
    private static List<String> loadKeys(SharedPreferences sp) {
        List<String> out=new ArrayList<>();
        try { JSONArray a=new JSONArray(sp.getString(KEY_RECENT,"[]"));
            for(int i=0;i<a.length();i++){String k=a.optString(i); if(!k.isEmpty()&&!out.contains(k)) out.add(k);} }
        catch(Exception ignored) {}
        // Migrate entries created by earlier app versions that had no recent-key index.
        for (String stored : sp.getAll().keySet()) {
            if (stored.startsWith(POS)) {
                String k = stored.substring(POS.length());
                if (!k.isEmpty() && !out.contains(k)) out.add(k);
            }
        }
        return out;
    }
    private static void saveKeys(SharedPreferences.Editor e,List<String> keys) {
        JSONArray a=new JSONArray(); for(String k:keys)a.put(k); e.putString(KEY_RECENT,a.toString());
    }
    public static String formatTime(long ms) {
        long sec=Math.max(0,ms/1000), h=sec/3600, m=(sec%3600)/60, s=sec%60;
        return h>0?String.format(java.util.Locale.US,"%02d:%02d:%02d",h,m,s):String.format(java.util.Locale.US,"%02d:%02d",m,s);
    }
}
