package com.tiktok.lyrics;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

/**
 * Keeps the screen dressed for the song being played. What the player or file leaves out (album,
 * genre, cover) is asked of Apple's public music search, once per song. Main thread only, apart
 * from that request.
 */
final class Stylist {
    interface Screen {
        void wear(Look look);
    }

    /** What the music search knew about a song. */
    private static final class Found {
        String album = "", genre = "";
        int[] cover;
    }

    private static final int SIDE = 48; // covers are read at this size, plenty for their colours

    /** What is wrong with assets/looks.txt, null when it loaded. */
    String problem;

    private final Screen screen;
    private final List<Look.Entry> catalogue;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final HashMap<String, Found> known = new HashMap<String, Found>();
    private final HashSet<String> asking = new HashSet<String>();
    private volatile String wanted = ""; // the song on screen
    private String artist = "", album = "", genre = "";
    private int[] cover;
    private int coverMark;
    private Look shown;

    Stylist(Context context, Screen screen) {
        this.screen = screen;
        List<Look.Entry> list = new ArrayList<Look.Entry>();
        try {
            Reader in = new InputStreamReader(context.getAssets().open("looks.txt"), "UTF-8");
            try {
                list = Look.parse(in);
            } finally {
                in.close();
            }
        } catch (IOException e) {
            problem = e.getMessage();
        }
        catalogue = list;
    }

    /** Call as often as the song is reported; only a change does anything. art may be null. */
    void song(String artist, String title, String album, String genre, Bitmap art) {
        // video sites put "Artist - Title" in the title and an uploader in the artist field
        String[] split = title.split("\\s+[-\u2013\u2014]\\s+", 2);
        if (split.length == 2 && !Look.knows(catalogue, artist) && Look.knows(catalogue, split[0])) {
            artist = split[0];
            title = split[1];
        }
        String key = Match.cacheKey(artist, title);
        if (art != null && art.getConfig() == Bitmap.Config.HARDWARE) art = art.copy(Bitmap.Config.ARGB_8888, false);
        int mark = art == null ? 0 : mark(art);
        boolean same = key.equals(wanted), newArt = art != null && mark != coverMark;
        if (same && !newArt && album.equals(this.album) && genre.equals(this.genre)) return;
        if (!same) {
            cover = null;
            coverMark = 0;
            newArt = art != null;
        }
        if (newArt) { // players may send the new cover a moment after the new title
            cover = pixels(art);
            coverMark = mark;
        }
        wanted = key;
        this.artist = artist;
        this.album = album;
        this.genre = genre;
        dress();
        if (Match.artist(artist).length() > 0 && !known.containsKey(key)
                && Look.wantsMore(catalogue, artist, album, genre, cover != null))
            ask(key, artist, title, album);
    }

    void close() {
        worker.shutdownNow();
        ui.removeCallbacksAndMessages(null);
    }

    private void dress() {
        Found more = known.get(wanted);
        String a = album.length() > 0 || more == null ? album : more.album;
        String g = genre.length() > 0 || more == null ? genre : more.genre;
        Emotion.genre = g;
        int[] art = cover != null || more == null ? cover : more.cover;
        Look next = Look.pick(catalogue, artist, a, g, art);
        if (shown != null && next.same(shown)) return;
        shown = next;
        screen.wear(next);
    }

    private void ask(final String key, final String artist, final String title, final String album) {
        if (!asking.add(key)) return;
        worker.execute(new Runnable() {
            public void run() {
                Found found = null;
                try {
                    if (key.equals(wanted)) found = lookUp(artist, title, album); // not for a skipped song
                } catch (Exception e) {
                    Log.w("Lyrics", "cover lookup: " + e); // offline or rate limited: ask again next time
                }
                final Found answer = found;
                ui.post(new Runnable() {
                    public void run() {
                        asking.remove(key);
                        if (answer == null) return;
                        known.put(key, answer);
                        if (key.equals(wanted)) dress();
                    }
                });
            }
        });
    }

    private Found lookUp(String artist, String title, String album) throws Exception {
        String term = URLEncoder.encode(Match.lead(artist) + " " + Match.bare(title), "UTF-8");
        String body = new String(
                get("https://itunes.apple.com/search?media=music&entity=song&limit=25&term=" + term), "UTF-8");
        JSONArray results = new JSONObject(body.trim()).getJSONArray("results");
        ArrayList<String[]> records = new ArrayList<String[]>();
        for (int i = 0; i < results.length(); i++) {
            JSONObject o = results.getJSONObject(i);
            records.add(new String[]{o.optString("artistName"), o.optString("trackName"),
                    o.optString("collectionName"), o.optString("collectionArtistName")});
        }
        Found found = new Found();
        int at = Look.best(catalogue, artist, title, album, records);
        if (at < 0) { // not listed, but the artist's genre still holds
            for (int i = 0; found.genre.length() == 0 && i < records.size(); i++)
                if (Match.sameArtist(artist, records.get(i)[0]))
                    found.genre = results.getJSONObject(i).optString("primaryGenreName");
            return found;
        }
        JSONObject o = results.getJSONObject(at);
        found.album = o.optString("collectionName");
        found.genre = o.optString("primaryGenreName");
        try {
            byte[] data = get(o.getString("artworkUrl100"));
            Bitmap art = BitmapFactory.decodeByteArray(data, 0, data.length);
            if (art != null) found.cover = pixels(art);
        } catch (Exception e) {
            Log.w("Lyrics", "cover download: " + e); // album and genre are still good
        }
        return found;
    }

    private static byte[] get(String url) throws IOException {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setRequestProperty("User-Agent", "LyricsCodeApp/1.0");
        h.setConnectTimeout(6000);
        h.setReadTimeout(8000);
        int code = h.getResponseCode();
        if (code != 200) throw new IOException("HTTP " + code);
        InputStream in = h.getInputStream();
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            for (int n; (n = in.read(buf)) > 0; ) {
                out.write(buf, 0, n);
                if (out.size() > 2000000) throw new IOException("answer too large");
            }
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    private static int[] pixels(Bitmap art) {
        int[] out = new int[SIDE * SIDE];
        Bitmap.createScaledBitmap(art, SIDE, SIDE, true).getPixels(out, 0, SIDE, 0, 0, SIDE, SIDE);
        return out;
    }

    /** Tells one cover from another without reading all of it. */
    private static int mark(Bitmap art) {
        int mark = art.getWidth() * 31 + art.getHeight();
        for (int x = 1; x < 8; x += 2)
            for (int y = 1; y < 8; y += 2)
                mark = mark * 31 + art.getPixel(art.getWidth() * x / 8, art.getHeight() * y / 8);
        return mark;
    }
}
