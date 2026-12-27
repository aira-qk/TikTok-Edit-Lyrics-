package com.tiktok.lyrics;

import java.io.*;
import java.net.*;
import java.util.Locale;
import java.util.regex.*;
import org.json.*;

/** Online lyrics from lrclib.net, preferring word-by-word (Lyricsfile), then LRC, then plain. */
final class Lrclib {
    private static final Pattern FLOW = Pattern.compile(
            "(text|start_ms|end_ms):\\s*('(?:[^']|'')*'|\"(?:\\\\.|[^\"\\\\])*\"|[^,}]*)"),
            BLOCK = Pattern.compile("^(?:- )?(text|start_ms|end_ms):\\s*(.*)$");

    /** One usable answer. */
    static final class Hit {
        final String lyrics;
        final int level;     // 0 instrumental, 1 plain, 2 line synced, 3 word synced
        final float seconds; // length of the song it belongs to, 0 if unknown

        Hit(String lyrics, int level, float seconds) {
            this.lyrics = lyrics;
            this.level = level;
            this.seconds = seconds;
        }
    }

    interface Sink {
        void found(Hit hit);
    }

    private static volatile long quietUntil; // set by the server's Retry-After
    private static long lastSent;

    static long quietFor() {
        return Math.max(0, quietUntil - System.currentTimeMillis());
    }

    /** Requests start at least 250 ms apart and stop while the server asks us to wait. */
    private static synchronized void pace() throws IOException {
        if (quietFor() > 0) throw new IOException("LRCLIB asked us to wait");
        long gap = lastSent + 250 - System.currentTimeMillis();
        if (gap > 0) {
            try {
                Thread.sleep(gap);
            } catch (InterruptedException e) {
                throw new InterruptedIOException();
            }
        }
        lastSent = System.currentTimeMillis();
    }

    /** The response body, or null for "no such track". */
    private static String fetch(String path) throws IOException {
        pace();
        HttpURLConnection h = (HttpURLConnection) new URL("https://lrclib.net/api/" + path).openConnection();
        h.setRequestProperty("User-Agent", "LyricsCodeApp/1.0");
        h.setConnectTimeout(6000);
        h.setReadTimeout(10000);
        int code = h.getResponseCode();
        if (code != 200) {
            InputStream error = h.getErrorStream();
            if (error != null) error.close();
            if (code == 404) return null;
            if (code == 429 || code == 503) {
                int wait = Math.max(1, h.getHeaderFieldInt("Retry-After", 5));
                quietUntil = System.currentTimeMillis() + wait * 1000L + (long) (Math.random() * 500);
            }
            throw new IOException("LRCLIB HTTP " + code);
        }
        // reading to the end and closing the stream keeps the connection open for the next request
        BufferedReader r = new BufferedReader(new InputStreamReader(h.getInputStream(), "UTF-8"));
        StringBuilder b = new StringBuilder();
        for (String s; (s = r.readLine()) != null; ) b.append(s).append('\n');
        r.close();
        return b.toString();
    }

    static JSONArray search(String query) throws Exception {
        String body = fetch("search?" + query);
        return body == null ? new JSONArray() : new JSONArray(body);
    }

    static String enc(String s) throws Exception {
        return URLEncoder.encode(s, "UTF-8");
    }

    private static String field(JSONObject o, String key) {
        return o.isNull(key) ? "" : o.optString(key);
    }

    static int level(JSONObject o) {
        if (field(o, "lyricsfile").contains("words:")) return 3;
        if (field(o, "syncedLyrics").length() > 0) return 2;
        return field(o, "plainLyrics").length() > 0 ? 1 : 0;
    }

    static String lyrics(JSONObject o) {
        int level = level(o);
        if (level == 3) {
            String s = fromFile(field(o, "lyricsfile"));
            if (s.length() > 0) return s;
        }
        String synced = field(o, "syncedLyrics");
        return synced.length() > 0 ? synced : field(o, "plainLyrics");
    }

    /** The best matching record seen so far. */
    private static final class Best {
        private final float seconds;
        private final Sink sink;
        private double top = Double.NEGATIVE_INFINITY;
        private int told = -1;
        Hit hit;

        Best(float seconds, Sink sink) {
            this.seconds = seconds;
            this.sink = sink;
        }

        void offer(JSONArray records, String title, String artist) {
            for (int i = 0; i < records.length(); i++) {
                JSONObject o = records.optJSONObject(i);
                if (o != null) consider(o, title, artist);
            }
            if (hit != null && hit.level > told) {
                told = hit.level;
                sink.found(hit);
            }
        }

        private void consider(JSONObject o, String title, String artist) {
            int level = level(o);
            if (level == 0 && !o.optBoolean("instrumental")) return;
            double length = o.optDouble("duration", 0);
            double score = Match.score(title, artist, seconds,
                    field(o, "trackName"), field(o, "artistName"), length, level);
            if (!(score > top)) return;
            String text = level == 0 ? "[00:00.50]instrumental" : lyrics(o);
            String plain = field(o, "plainLyrics");
            // timings made for a much longer or shorter edit would be visibly wrong
            if (level >= 2 && seconds > 0 && Math.abs(length - seconds) > 20 && plain.length() > 0) {
                text = plain;
                level = 1;
            }
            top = score;
            hit = new Hit(text, level, (float) length);
        }
    }

    /**
     * Looks a song up, cheapest request first, calling sink whenever the answer improves. Returns null
     * when LRCLIB has no matching song and throws when it could not be asked.
     */
    static Hit find(String title, String artist, String album, float seconds, Sink sink) throws Exception {
        Best best = new Best(seconds, sink);
        try {
            String name = Match.artist(artist);
            // a single record, so the quickest answer when the metadata is exact; with "Song - Singer"
            // in the artist field the title can be a lyric line, which must not be asked for as a song
            if (name.length() > 0 && Match.packed(artist) == null) {
                String body = fetch("get?track_name=" + enc(Match.title(title)) + "&artist_name=" + enc(name)
                        + (album.length() > 0 ? "&album_name=" + enc(album) : "")
                        + (seconds >= 1 && seconds <= 3600 ? "&duration=" + Math.round(seconds) : ""));
                if (body != null) best.offer(new JSONArray().put(new JSONObject(body)), title, artist);
            }
            for (String[] g : Match.guesses(title, artist)) {
                if (best.hit != null && best.hit.level == 3) break;
                best.offer(search("track_name=" + enc(g[0])
                        + (g[1].length() > 0 ? "&artist_name=" + enc(g[1]) : "")), g[0], g[1]);
                if (best.hit != null) break;
            }
            if (best.hit == null)
                best.offer(search("q=" + enc(Match.title(title) + " " + Match.lead(artist))), title, artist);
        } catch (Exception e) {
            if (best.hit == null) throw e;
        }
        return best.hit;
    }

    /** Lyricsfile YAML to enhanced LRC. */
    static String fromFile(String yaml) {
        StringBuilder out = new StringBuilder(), words = new StringBuilder();
        String line = "", word = "";
        long start = -1, stop = -1;
        boolean inLines = false, inWords = false;
        int depth = -1;
        for (String raw : (yaml + "\n- end").split("\r?\n")) {
            String s = raw.trim();
            if (!inLines) {
                inLines = raw.startsWith("lines:");
                continue;
            }
            if (s.length() == 0) continue;
            int indent = raw.indexOf(s.charAt(0));
            if (indent == 0 && !s.startsWith("-")) break;
            if (s.startsWith("- ")) {
                if (depth < 0) depth = indent;
                if (indent == depth) {
                    if (start >= 0) {
                        record(out, start, stop, words, line);
                        out.append('\n');
                    }
                    words.setLength(0);
                    start = stop = -1;
                    inWords = false;
                }
            }
            if (s.startsWith("words:")) inWords = true;
            Matcher m = (s.contains("{") ? FLOW : BLOCK).matcher(s);
            while (m.find()) {
                String v = m.group(2).trim();
                if (v.length() > 1 && v.startsWith("'")) v = v.substring(1, v.length() - 1).replace("''", "'");
                else if (v.length() > 1 && v.startsWith("\""))
                    v = v.substring(1, v.length() - 1).replace("\\\"", "\"").replace("\\\\", "\\");
                if (m.group(1).equals("text")) {
                    if (inWords) word = v;
                    else line = v;
                } else if (m.group(1).equals("end_ms")) { // optional: where the line or word stops
                    if (v.matches("\\d+")) stop = Math.max(stop, Long.parseLong(v));
                } else if (inWords) words.append('<').append(stamp(Long.parseLong(v))).append('>').append(word);
                else start = Long.parseLong(v);
            }
        }
        // the last record is flushed by the sentinel unless a top-level key ended the list
        if (start >= 0) record(out, start, stop, words, line);
        return out.toString();
    }

    /** One LRC row. A word-timed row gets a closing stamp when the end is known. */
    private static void record(StringBuilder out, long start, long stop, CharSequence words, String line) {
        out.append('[').append(stamp(start)).append(']');
        if (words.length() == 0) out.append(line);
        else {
            out.append(words);
            if (stop > start) out.append('<').append(stamp(stop)).append('>');
        }
    }

    private static String stamp(long ms) {
        return String.format(Locale.US, "%d:%06.3f", ms / 60000, ms % 60000 / 1000f);
    }
}
