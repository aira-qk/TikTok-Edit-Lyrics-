package com.tiktok.lyrics;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

/** Finds lyrics once and keeps them: memory and disk cache, an urgent lane and a look-ahead lane. */
final class LyricStore {
    interface Listener {
        /**
         * Called on the main thread, more than once if the answer improves; done marks the last call.
         * hit is null when there is nothing to show, failed when LRCLIB could not be asked.
         */
        void lyrics(Lrclib.Hit hit, boolean done, boolean failed);
    }

    /** A song to look up, as a player or a file describes it. */
    static final class Ask {
        final String title, artist, album, key;
        final float seconds; // 0 if unknown

        Ask(String title, String artist, String album, float seconds) {
            this.title = title;
            this.artist = artist;
            this.album = album;
            this.seconds = seconds;
            key = Match.cacheKey(artist, title);
        }
    }

    private static final long MISS_MS = 10 * 60000, FAIL_MS = 30000;
    private static LyricStore shared;

    private final File dir;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService urgent = Executors.newCachedThreadPool(), // a skip never waits for the last song
            ahead = Executors.newSingleThreadExecutor();
    private final HashMap<String, Lrclib.Hit> memory = new HashMap<String, Lrclib.Hit>();
    private final HashMap<String, Long> retryAt = new HashMap<String, Long>(); // look-ahead waits until then
    private final HashMap<String, ArrayList<Listener>> waiting = new HashMap<String, ArrayList<Listener>>();
    private final HashSet<String> queued = new HashSet<String>(), running = new HashSet<String>();
    private final HashMap<String, Ask> asked = new HashMap<String, Ask>(); // what get() last said of a song
    private volatile String wanted = "";

    static synchronized LyricStore of(Context c) {
        if (shared == null) {
            Context app = c.getApplicationContext();
            File dir = new File(app.getFilesDir(), "lyrics"); // for good: Android may empty the cache
            adopt(new File(app.getCacheDir(), "lyrics"), dir);
            shared = new LyricStore(dir);
        }
        return shared;
    }

    /** Brings along what earlier versions saved in the cache folder. */
    static void adopt(File from, File to) {
        File[] old = from.listFiles();
        if (old == null) return;
        to.mkdirs();
        for (File f : old) {
            File kept = new File(to, f.getName());
            if (!kept.exists()) f.renameTo(kept);
        }
    }

    private LyricStore(File dir) {
        this.dir = dir;
        dir.mkdirs();
    }

    /** How good some lyrics text is, on the same scale as a Hit. */
    static int level(String lyrics) {
        if (Song.WORD.matcher(lyrics).find()) return 3;
        if (Song.STAMP.matcher(lyrics).find()) return 2;
        return lyrics.trim().length() > 0 ? 1 : 0;
    }

    /** The song playing or about to: a cached answer comes back before this returns. */
    void get(final Ask ask, Listener listener) {
        wanted = ask.key;
        Lrclib.Hit hit = cached(ask);
        if (hit != null) {
            listener.lyrics(hit, true, false);
            return;
        }
        synchronized (this) {
            ArrayList<Listener> l = waiting.get(ask.key);
            if (l == null) waiting.put(ask.key, l = new ArrayList<Listener>());
            l.add(listener);
            asked.put(ask.key, ask);
        }
        urgent.execute(new Runnable() {
            public void run() { load(ask, true); }
        });
    }

    /** A song that is coming up. */
    void prefetch(final Ask ask) {
        if (ask.title.length() == 0 || cached(ask) != null) return;
        synchronized (this) {
            Long until = retryAt.get(ask.key);
            if (until != null && System.currentTimeMillis() < until) return;
            if (running.contains(ask.key) || !queued.add(ask.key)) return;
        }
        ahead.execute(new Runnable() {
            public void run() { load(ask, false); }
        });
    }

    private void load(final Ask ask, boolean now) {
        synchronized (this) {
            if (!now) queued.remove(ask.key);
            else if (!ask.key.equals(wanted)) { // skipped past before we got to it
                waiting.remove(ask.key);
                asked.remove(ask.key);
                return;
            }
            if (!running.add(ask.key)) return; // the other lane has it and will answer
        }
        Lrclib.Hit hit = cached(ask);
        boolean failed = false;
        for (int attempt = 1; hit == null; attempt++) {
            try {
                hit = Lrclib.find(ask.title, ask.artist, ask.album, ask.seconds, new Lrclib.Sink() {
                    public void found(Lrclib.Hit better) { tell(ask.key, better, false, false); }
                });
                if (hit != null) keep(latest(ask, hit), hit);
                break;
            } catch (Exception e) {
                Log.w("Lyrics", "lookup " + ask.key + ": " + e);
                failed = !now || attempt == 3 || !ask.key.equals(wanted);
                if (failed) break;
                SystemClock.sleep(Math.max(attempt * 1500L, Lrclib.quietFor()));
            }
        }
        Ask again = null;
        synchronized (this) {
            running.remove(ask.key);
            Ask late = asked.get(ask.key);
            // players often send the running time, or correct it, while the lookup is under way
            if (late != null && late != ask && late.seconds > 0 && hit != null && !fits(hit, late.seconds)
                    && Math.abs(late.seconds - ask.seconds) > Match.SAME_EDIT) {
                again = late;
            } else {
                asked.remove(ask.key);
                if (hit == null) retryAt.put(ask.key, System.currentTimeMillis() + (failed ? FAIL_MS : MISS_MS));
            }
        }
        if (again != null) load(again, true);
        else tell(ask.key, hit, true, failed);
    }

    /**
     * The newest word on the song's length, if the lyrics found go with it. Saving under a length the
     * player has since corrected would have the song searched again on every play.
     */
    private synchronized Ask latest(Ask ask, Lrclib.Hit hit) {
        Ask late = asked.get(ask.key);
        return late != null && late.seconds > 0 && fits(hit, late.seconds) ? late : ask;
    }

    /** Whether these timings were made for a song this long; untimed lyrics fit any. */
    private static boolean fits(Lrclib.Hit hit, float seconds) {
        return hit.level < 2 || seconds <= 0 || hit.seconds <= 0
                || Math.abs(hit.seconds - seconds) <= Match.SAME_EDIT;
    }

    private void tell(String key, final Lrclib.Hit hit, final boolean done, final boolean failed) {
        final ArrayList<Listener> to;
        synchronized (this) {
            ArrayList<Listener> l = done ? waiting.remove(key) : waiting.get(key);
            if (l == null) return;
            to = new ArrayList<Listener>(l);
        }
        ui.post(new Runnable() {
            public void run() {
                for (Listener l : to) l.lyrics(hit, done, failed);
            }
        });
    }

    private synchronized Lrclib.Hit cached(Ask ask) {
        Lrclib.Hit hit = memory.get(ask.key);
        if (hit == null) {
            hit = read(ask.key);
            if (hit != null) memory.put(ask.key, hit);
        }
        // timings made for a different edit of the song are no use
        return hit == null || !fits(hit, ask.seconds) ? null : hit;
    }

    synchronized void keep(Ask ask, Lrclib.Hit hit) {
        Lrclib.Hit kept = new Lrclib.Hit(hit.lyrics, hit.level, ask.seconds > 0 ? ask.seconds : hit.seconds);
        memory.put(ask.key, kept);
        retryAt.remove(ask.key);
        try {
            DataOutputStream out = new DataOutputStream(
                    new BufferedOutputStream(new FileOutputStream(file(ask.key, ".v2"))));
            try {
                byte[] text = kept.lyrics.getBytes("UTF-8");
                out.writeUTF(ask.key);
                out.writeInt(kept.level);
                out.writeFloat(kept.seconds);
                out.writeInt(text.length);
                out.write(text);
            } finally {
                out.close();
            }
        } catch (IOException e) {
            Log.w("Lyrics", "cache write: " + e);
        }
    }

    private File file(String key, String kind) {
        return new File(dir, Integer.toHexString(key.hashCode()) + kind);
    }

    private Lrclib.Hit read(String key) {
        Lrclib.Hit hit = read(file(key, ".v2"), key);
        if (hit != null) return hit;
        // word timings kept by older versions can belong to another edit: look those up again
        hit = read(file(key, ".bin"), key);
        return hit != null && hit.level < 3 ? hit : null;
    }

    private Lrclib.Hit read(File f, String key) {
        if (!f.isFile()) return null;
        try {
            DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(f)));
            try {
                if (!in.readUTF().equals(key)) return null;
                int level = in.readInt();
                float seconds = in.readFloat();
                int length = in.readInt();
                if (length < 0 || length > 1000000) return null;
                byte[] text = new byte[length];
                in.readFully(text);
                return new Lrclib.Hit(new String(text, "UTF-8"), level, seconds);
            } finally {
                in.close();
            }
        } catch (IOException damaged) {
            return null;
        }
    }
}
