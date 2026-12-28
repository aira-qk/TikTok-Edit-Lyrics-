package com.tiktok.lyrics;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadataRetriever;
import java.io.*;
import java.util.*;
import java.util.regex.*;

/** Reads lyrics embedded in an audio file and turns them into word-by-word code lines. */
final class Song {
    static final Pattern STAMP = Pattern.compile("\\[(\\d+):(\\d+(?:[.:]\\d+)?)\\]"),
            WORD = Pattern.compile("<(\\d+):(\\d+(?:[.:]\\d+)?)>"),
            OFFSET = Pattern.compile("\\[offset:\\s*\\+?(-?\\d+)");

    String lyrics = "", title = "track", artist = "unknown artist";
    String album = "", genre = "";
    Bitmap cover; // a small copy of the embedded artwork, for its colours
    float seconds;
    boolean live; // lines taken one at a time from the player, so repeats say nothing about choruses yet

    /** Singer tags ("v1:", "[v2]", bare "v1") that some synced lyrics put before each line. */
    private static final Pattern VOICE = Pattern.compile(
            "(?i)^((?:<[\\d:.]+>\\s*)*)(?:\\[v\\d+\\]|v\\d+\\s*:|v1(?=[\\s<]))\\s*");
    /** Return type and name of a section, by mood. */
    private static final String[] TYPES = {"Cyan", "Gold", "Violet", "Mint", "Blue"};
    private static final String[] PARTS = {"verse", "chorus", "bridge", "pre-chorus", "outro"};

    /** Rough sung length of a word: vowel groups, plus a breath after punctuation. */
    private static float weight(String s) {
        float n = 0;
        boolean vowel = false;
        for (char c : s.trim().toLowerCase(Locale.US).toCharArray()) {
            boolean v = "aeiouy\u00e0\u00e1\u00e8\u00e9\u00ec\u00ed\u00f2\u00f3\u00f9\u00fa".indexOf(c) >= 0;
            if (v && !vowel || cjk(c)) n++;
            vowel = v;
        }
        return Math.max(1, n) + (s.matches(".*[,.;!?]$") ? 0.7f : 0);
    }

    private static int[] moods(List<Row> rows) {
        String[] keys = new String[rows.size()];
        HashMap<String, Integer> seen = new HashMap<String, Integer>();
        for (int i = 0; i < keys.length; i++) {
            keys[i] = rows.get(i).body.replaceAll("<[^>]*>", "").toLowerCase(Locale.US)
                    .replaceAll("[^\\p{L}\\p{N}]+", "");
            seen.put(keys[i], seen.containsKey(keys[i]) ? seen.get(keys[i]) + 1 : 1);
        }
        int[] moods = new int[keys.length];
        int last = -1, choruses = 0;
        for (int i = 0; i < keys.length; i++)
            if (keys[i].length() > 6 && seen.get(keys[i]) > 1) { moods[i] = 1; last = i; }
        for (int i = 0; i <= last; i++) {
            if (moods[i] == 1 && (i == 0 || moods[i - 1] != 1)) choruses++;
            else if (moods[i] == 0 && choruses >= 2) moods[i] = 2;
        }
        for (int i = 1; i < keys.length; i++) // 3: the two lines building up to a chorus
            if (moods[i] == 1 && moods[i - 1] == 0)
                for (int j = i - 1; j >= Math.max(1, i - 2) && moods[j] == 0; j--) moods[j] = 3;
        for (int i = last + 1; last >= 0 && i < keys.length; i++) moods[i] = 4; // outro
        return moods;
    }
    private final ArrayList<String> found = new ArrayList<String>();
    private boolean untimed; // no time stamps at all, so every timing is a guess
    private RandomAccessFile f;

    static Song read(File file) throws IOException {
        Song s = new Song();
        MediaMetadataRetriever m = new MediaMetadataRetriever();
        try {
            m.setDataSource(file.getPath());
            String t = m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE);
            String a = m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST);
            if (t != null) s.title = t;
            if (a != null) s.artist = a;
            String d = m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            if (d != null) s.seconds = Float.parseFloat(d) / 1000;
            String al = m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM);
            String g = m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE);
            if (al != null) s.album = al;
            if (g != null) s.genre = g;
            byte[] art = m.getEmbeddedPicture();
            if (art != null) s.cover = thumbnail(art);
        } catch (RuntimeException ignored) {
        }
        try { m.release(); } catch (Exception ignored) { }
        s.f = new RandomAccessFile(file, "r");
        try {
            s.scan();
        } catch (RuntimeException ignored) {
            // damaged tag: keep whatever was found
        } finally {
            s.f.close();
        }
        int best = 0;
        for (String x : s.found) {
            int score = x.trim().length() + (STAMP.matcher(x).find() ? 10000000 : 0)
                    + (WORD.matcher(x).find() ? 20000000 : 0);
            if (score > best) { best = score; s.lyrics = x; }
        }
        return s;
    }

    /** Embedded artwork decoded small: only its colours are wanted. */
    private static Bitmap thumbnail(byte[] art) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(art, 0, art.length, o);
        o.inSampleSize = Math.max(1, Math.min(o.outWidth, o.outHeight) / 96);
        o.inJustDecodeBounds = false;
        return BitmapFactory.decodeByteArray(art, 0, art.length, o);
    }

    private byte[] bytes(long pos, long len) throws IOException {
        int n = (int) Math.max(0, Math.min(Math.min(len, f.length() - pos), 16000000));
        byte[] b = new byte[n];
        f.seek(pos);
        f.readFully(b);
        return b;
    }

    private static String str(byte[] b, int from, int len, String set) throws IOException {
        return from >= b.length ? "" : new String(b, from, Math.max(0, Math.min(len, b.length - from)), set);
    }

    private static String latin(byte[] b, int from, int len) throws IOException {
        return str(b, from, len, "ISO-8859-1");
    }

    private static int be(byte[] b, int o, int len) {
        int v = 0;
        for (int i = 0; i < len; i++) v = v << 8 | (b[o + i] & 255);
        return v;
    }

    private static int le(byte[] b, int o) {
        return Integer.reverseBytes(be(b, o, 4));
    }

    private static int safe(byte[] b, int o) {
        return (b[o] & 127) << 21 | (b[o + 1] & 127) << 14 | (b[o + 2] & 127) << 7 | (b[o + 3] & 127);
    }

    private void scan() throws IOException {
        long start = id3(0);
        byte[] h = bytes(start, 12);
        String magic = latin(h, 0, 4);
        if (magic.equals("fLaC")) flac(start + 4);
        else if (magic.equals("OggS")) ogg();
        else if (magic.equals("RIFF")) chunks(false);
        else if (magic.equals("FORM")) chunks(true);
        else if (latin(h, 4, 4).equals("ftyp")) atoms(0, f.length());
        ape();
    }

    private long id3(long pos) throws IOException {
        byte[] h = bytes(pos, 10);
        if (h.length < 10 || !latin(h, 0, 3).equals("ID3")) return pos;
        int ver = h[3], flags = h[5], size = safe(h, 6);
        byte[] b = bytes(pos + 10, size);
        if ((flags & 128) != 0 && ver < 4) b = unsync(b);
        int i = 0;
        if ((flags & 64) != 0 && ver > 2) i = ver == 4 ? safe(b, 0) : be(b, 0, 4) + 4;
        int head = ver == 2 ? 6 : 10, idLen = ver == 2 ? 3 : 4;
        while (i + head <= b.length && b[i] != 0) {
            String id = latin(b, i, idLen);
            int n = ver == 2 ? be(b, i + 3, 3) : ver == 4 ? safe(b, i + 4) : be(b, i + 4, 4);
            if (n <= 0 || n > b.length - i - head) break;
            byte[] d = Arrays.copyOfRange(b, i + head, i + head + n);
            if (ver == 4 && (b[i + 9] & 2) != 0) d = unsync(d);
            if (ver == 4 && (b[i + 9] & 1) != 0) d = Arrays.copyOfRange(d, 4, d.length);
            frame(id, d);
            i += head + n;
        }
        return pos + 10 + size;
    }

    private static byte[] unsync(byte[] b) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        for (int i = 0; i < b.length; i++)
            if (!(i > 0 && b[i] == 0 && b[i - 1] == -1)) o.write(b[i]);
        return o.toByteArray();
    }

    /** Index of the string terminator at or after from. */
    private static int end(byte[] d, int from, boolean wide) {
        for (int i = from; i + (wide ? 1 : 0) < d.length; i += wide ? 2 : 1)
            if (d[i] == 0 && (!wide || d[i + 1] == 0)) return i;
        return d.length;
    }

    private void frame(String id, byte[] d) throws IOException {
        boolean uslt = id.equals("USLT") || id.equals("ULT"), sylt = id.equals("SYLT") || id.equals("SLT");
        boolean txxx = id.equals("TXXX") || id.equals("TXX");
        if (!(uslt || sylt || txxx) || d.length < 5) return;
        int enc = d[0];
        boolean wide = enc == 1 || enc == 2;
        int t = wide ? 2 : 1;
        String set = enc == 1 ? "UTF-16" : enc == 2 ? "UTF-16BE" : enc == 3 ? "UTF-8" : "ISO-8859-1";
        int from = txxx ? 1 : sylt ? 6 : 4;
        int z = end(d, from, wide), i = z + t;
        if (uslt) found.add(str(d, i, d.length, set));
        else if (txxx) {
            if (str(d, from, z - from, set).toUpperCase(Locale.US).contains("LYRIC"))
                found.add(str(d, i, d.length, set));
        } else if (d[4] == 2) { // millisecond timestamps
            ArrayList<String> words = new ArrayList<String>();
            ArrayList<Integer> times = new ArrayList<Integer>();
            boolean breaks = false, spaces = false;
            while (i < d.length) {
                int e = end(d, i, wide);
                if (e + t + 4 > d.length) break;
                String w = str(d, i, e - i, set);
                words.add(w);
                times.add(be(d, e + t, 4));
                breaks |= w.contains("\n");
                String core = w.replace("\n", "");
                spaces |= core.startsWith(" ") || core.endsWith(" ");
                i = e + t + 4;
            }
            StringBuilder out = new StringBuilder();
            for (int k = 0; k < words.size(); k++) {
                int ms = times.get(k);
                String stamp = String.format(Locale.US, "%d:%06.3f", ms / 60000, ms % 60000 / 1000f);
                if (!breaks || k == 0 || words.get(k).startsWith("\n") || words.get(k - 1).endsWith("\n"))
                    out.append("\n[").append(stamp).append(']');
                out.append('<').append(stamp).append('>').append(words.get(k).replace("\n", ""));
                if (!spaces) out.append(' ');
            }
            found.add(out.toString());
        }
    }

    private void vorbis(byte[] b, int i) throws IOException {
        i += 4 + le(b, i);
        int count = le(b, i);
        i += 4;
        for (int k = 0; k < count && i + 4 <= b.length; k++) {
            int n = le(b, i);
            i += 4;
            if (n < 0 || n > b.length - i) break;
            if (n < 300000) {
                String s = str(b, i, n, "UTF-8");
                int eq = s.indexOf('=');
                if (eq > 0 && s.substring(0, eq).toUpperCase(Locale.US).contains("LYRIC"))
                    found.add(s.substring(eq + 1));
            }
            i += n;
        }
    }

    private void flac(long pos) throws IOException {
        while (pos + 4 <= f.length()) {
            byte[] h = bytes(pos, 4);
            int n = be(h, 1, 3);
            if ((h[0] & 127) == 4) vorbis(bytes(pos + 4, n), 0);
            if ((h[0] & 128) != 0) break;
            pos += 4 + n;
        }
    }

    private void ogg() throws IOException {
        ByteArrayOutputStream packet = new ByteArrayOutputStream();
        long pos = 0;
        int packets = 0;
        while (pos + 27 <= f.length() && packets < 2) {
            byte[] h = bytes(pos, 27);
            if (!latin(h, 0, 4).equals("OggS")) break;
            byte[] table = bytes(pos + 27, h[26] & 255);
            pos += 27 + table.length;
            for (byte v : table) {
                packet.write(bytes(pos, v & 255));
                pos += v & 255;
                if ((v & 255) < 255) {
                    byte[] p = packet.toByteArray();
                    packet.reset();
                    if (++packets == 2) {
                        if (latin(p, 0, 8).equals("OpusTags")) vorbis(p, 8);
                        else if (p.length > 7 && p[0] == 3) vorbis(p, 7);
                        break;
                    }
                }
            }
        }
    }

    private void atoms(long pos, long stop) throws IOException {
        while (pos + 8 <= stop) {
            byte[] h = bytes(pos, 16);
            long n = be(h, 0, 4) & 0xffffffffL;
            int head = 8;
            if (n == 1) { n = (long) be(h, 8, 4) << 32 | (be(h, 12, 4) & 0xffffffffL); head = 16; }
            else if (n == 0) n = stop - pos;
            if (n < head) break;
            String id = latin(h, 4, 4);
            long next = Math.min(stop, pos + n);
            if (id.equals("moov") || id.equals("udta") || id.equals("ilst")) atoms(pos + head, next);
            else if (id.equals("meta")) atoms(pos + head + 4, next);
            else if (id.equals("\u00a9lyr") || id.equals("----")) item(id, bytes(pos + head, next - pos - head));
            pos += n;
        }
    }

    private void item(String id, byte[] b) throws IOException {
        boolean wanted = !id.equals("----");
        for (int i = 0, n; i + 8 <= b.length; i += n) {
            n = be(b, i, 4);
            if (n < 8 || n > b.length - i) break;
            String k = latin(b, i + 4, 4);
            if (k.equals("name")) wanted = str(b, i + 12, n - 12, "UTF-8").toUpperCase(Locale.US).contains("LYRIC");
            if (k.equals("data") && n > 16 && wanted) found.add(str(b, i + 16, n - 16, "UTF-8"));
        }
    }

    /** WAV and AIFF keep an ID3 tag in a chunk. */
    private void chunks(boolean big) throws IOException {
        long pos = 12;
        while (pos + 8 <= f.length()) {
            byte[] h = bytes(pos, 8);
            long n = (big ? be(h, 4, 4) : le(h, 4)) & 0xffffffffL;
            if (latin(h, 0, 4).equalsIgnoreCase("id3 ")) id3(pos + 8);
            pos += 8 + n + (n & 1);
        }
    }

    private void ape() throws IOException {
        long stop = f.length();
        if (stop > 128 && latin(bytes(stop - 128, 3), 0, 3).equals("TAG")) stop -= 128;
        if (stop < 32) return;
        byte[] h = bytes(stop - 32, 32);
        if (!latin(h, 0, 8).equals("APETAGEX")) return;
        int size = le(h, 12), count = le(h, 16);
        byte[] b = bytes(stop - size, size - 32);
        for (int k = 0, i = 0; k < count && i + 8 < b.length; k++) {
            int n = le(b, i), z = end(b, i + 8, false);
            String key = latin(b, i + 8, z - i - 8);
            i = z + 1;
            if (n < 0 || n > b.length - i) break;
            if (key.toUpperCase(Locale.US).contains("LYRIC")) found.add(str(b, i, n, "UTF-8"));
            i += n;
        }
    }

    static final class Row implements Comparable<Row> {
        final float at, shift;
        final String body;
        Row(float at, float shift, String body) { this.at = at; this.shift = shift; this.body = body; }
        public int compareTo(Row o) { return Float.compare(at, o.at); }
    }

    private static float sec(Matcher m) {
        return Integer.parseInt(m.group(1)) * 60 + Float.parseFloat(m.group(2).replace(':', '.'));
    }

    private ArrayList<Row> rows(float duration) {
        Matcher o = OFFSET.matcher(lyrics);
        float off = o.find() ? Integer.parseInt(o.group(1)) / 1000f : 0;
        ArrayList<Row> rows = new ArrayList<Row>();
        ArrayList<String> plain = new ArrayList<String>();
        for (String line : lyrics.split("\r\n|\r|\n")) {
            Matcher m = STAMP.matcher(line);
            ArrayList<Float> at = new ArrayList<Float>();
            int pos = 0;
            while (m.find(pos) && line.substring(pos, m.start()).trim().length() == 0) {
                at.add(sec(m));
                pos = m.end();
            }
            String body = VOICE.matcher(line.substring(pos).trim()).replaceFirst("$1").trim();
            for (float t : at) rows.add(new Row(Math.max(0, t - off), t - at.get(0) - off, body));
            if (at.isEmpty() && body.length() > 0 && !body.startsWith("[")) plain.add(body);
        }
        untimed = rows.isEmpty();
        if (untimed) { // untimed lyrics: spread over the song
            float lead = Math.min(10, duration * 0.08f);
            float slot = (duration - lead - 4) / Math.max(1, plain.size());
            for (int i = 0; i < plain.size(); i++) rows.add(new Row(lead + i * slot, 0, plain.get(i)));
        }
        Collections.sort(rows);
        return rows;
    }

    private static boolean add(List<String> w, List<Float> t, String seg, float at, boolean space) {
        space |= seg.startsWith(" ");
        if (seg.trim().length() == 0) return space;
        for (String part : seg.trim().split("\\s+")) {
            w.add(space && !w.isEmpty() ? " " + part : part);
            t.add(at);
            space = true;
        }
        return seg.endsWith(" ");
    }

    /** A stamped line with no words: the singing stops here. */
    private static boolean blank(String body) {
        return body.replaceAll("<[^>]*>", "").trim().length() == 0;
    }

    static final float PACE = 0.4f, LIVE_PACE = 0.2f; // seconds a syllable takes to sing

    private static float syllables(String body) {
        float n = 0;
        for (String part : body.trim().split("\\s+")) n += weight(part);
        return n;
    }

    /**
     * How long this song's singer gives a syllable, for lyrics that only time whole lines: read off
     * the lines that run into the next one. A fixed guess lags on fast songs and rushes slow ones.
     */
    static float pace(List<Row> rows) {
        ArrayList<Float> seen = new ArrayList<Float>();
        for (int i = 0; i + 1 < rows.size(); i++) {
            float gap = rows.get(i + 1).at - rows.get(i).at;
            if (blank(rows.get(i).body) || gap <= 0.5f || gap >= 8) continue;
            float n = syllables(rows.get(i).body);
            if (n >= 4) seen.add(gap / n);
        }
        if (seen.size() < 6) return PACE;
        Collections.sort(seen);
        // from the quicker third: the rest have a breath or a break after the words
        return Math.max(0.22f, Math.min(0.55f, seen.get(seen.size() / 3) * 0.9f));
    }

    /** Splits a row into timed words and returns when the voice is done with it. */
    private static float words(Row r, float next, float pace, List<String> w, List<Float> t) {
        Matcher m = WORD.matcher(r.body);
        if (m.find()) {
            float at = r.at;
            int from = 0;
            boolean space = false;
            do {
                space = add(w, t, r.body.substring(from, m.start()), at, space);
                at = sec(m) + r.shift;
                from = m.end();
            } while (m.find());
            String tail = r.body.substring(from);
            add(w, t, tail, at, space);
            if (tail.trim().length() == 0) // a closing stamp says exactly where the last word ends
                return t.isEmpty() ? at : Math.max(at, t.get(t.size() - 1) + 0.3f);
            return Math.min(next, at + 0.6f * weight(tail) + 1);
        }
        int total = 0;
        for (String part : r.body.split("\\s+")) {
            boolean first = true;
            for (int i = 0, j; i < part.length(); i = j) {
                j = i + 1; // Chinese and Japanese go one character at a time
                if (!cjk(part.charAt(i))) while (j < part.length() && !cjk(part.charAt(j))) j++;
                w.add((first && !w.isEmpty() ? " " : "") + part.substring(i, j));
                total += j - i;
                first = false;
            }
        }
        float syllables = 0;
        for (String s : w) syllables += weight(s);
        // squeezed when the next line comes sooner
        float span = Math.max(0.2f, Math.min(next - r.at - 0.15f, pace * syllables + 0.3f));
        float done = 0;
        for (String s : w) {
            t.add(r.at + span * done / syllables);
            done += weight(s);
        }
        // the typing above is brisk; a singer may hold on much longer, so guess the end generously
        return Math.min(next, r.at + 0.6f * syllables + 1);
    }

    private static boolean cjk(char c) { return c >= 0x3040 && c <= 0x9fff; }

    /** How far ahead of the voice a word typed letter by letter starts: one letter isn't read yet. */
    static final float EARLY = 0.05f;

    /**
     * Times for typing letter by letter: puts when each word starts into on, and into spans how long
     * its letters take. t is when each word is sung, said when the voice is done with the last one.
     */
    static void spell(List<String> w, List<Float> t, float said, float pace,
                      List<Float> on, List<Float> spans) {
        float free = 0; // when the word before is all typed
        for (int i = 0, j; i < w.size(); i = j) {
            float all = 0;
            // words that came under one stamp share its time
            for (j = i; j < w.size() && t.get(j).equals(t.get(i)); j++) all += weight(w.get(j));
            float next = j < w.size() ? t.get(j) : said;
            // time well beyond the length of the words is a pause, not singing
            float sung = Math.max(0, Math.min(next - t.get(i), pace * all * 1.25f + 0.1f));
            float at = t.get(i);
            for (int k = i; k < j; k++) {
                float share = sung * weight(w.get(k)) / all;
                float begin = Math.max(free, at - EARLY);
                on.add(begin);
                spans.add(0.8f * share); // all there a little before the voice moves on
                free = begin + 0.8f * share;
                at += share;
            }
        }
    }

    private static String id(String s) {
        String r = s.trim().toLowerCase(Locale.US).replaceAll("['\u2019]", "")
                .replaceAll("[^\\p{L}\\p{M}\\p{N}]+", "_").replaceAll("^_+|_+$", "");
        return r.length() == 0 ? "say" : r;
    }

    void fill(LyricView v, float duration) {
        v.song = this;
        ArrayList<Row> rows = rows(duration);
        boolean sung = false;
        for (Row r : rows) sung |= r.body.replaceAll("<[^>]*>", "").trim().length() > 0;
        if (!sung) {
            rows.clear();
            // "Song - Singer" in the artist field means the title is itself a line of the lyrics
            String only = Match.packed(artist) != null && !blank(title) ? title : "no embedded lyrics found";
            rows.add(new Row(0.5f, 0, only));
        }
        // one more line heard live, or the same words again, is redrawn in place; the rest dissolves in
        List<LyricView.Line> old = v.turnTo(title + '\n' + artist, lyrics, live);
        // live lines are only heard as they start, so their words have to be quick
        float pace = live ? LIVE_PACE : untimed ? PACE : pace(rows);
        v.rows.clear();
        v.typed.clear();
        v.term.clear();
        v.length = duration;
        v.file = id(title) + ".rs";
        v.credits = artist + " \u00b7 " + title;
        v.term.add("~/" + v.handle.replace("@ ", "") + " $ cargo run");
        v.term.add("  [gold] " + title + " - " + artist);
        v.term.add("  exit 0");
        LyricView.Line head = null;
        int count = 0, size = 0, verses = 0, fns = 0, inside = 0, between = 0;
        int seed = (title + '|' + artist).hashCode(); // each song has its own code, the same every replay
        float prev = 0, keyed = 0;                    // keyed: when the last lyric key lands
        v.term.add("  warning: song lyrics found in source");
        int[] moods = live ? new int[rows.size()] : moods(rows);
        for (int i = 0; i < rows.size(); i++) {
            ArrayList<String> w = new ArrayList<String>();
            ArrayList<Float> t = new ArrayList<Float>();
            float after = i + 1 < rows.size() ? rows.get(i + 1).at : duration;
            float quiet = words(rows.get(i), after, pace, w, t);
            float said = quiet; // the voice's own end, before a break is read into it
            int n = w.size();
            if (n == 0) continue;
            // an empty stamped line marks the real end; guessed timing never counts as a break
            if (i + 1 < rows.size() && (untimed || blank(rows.get(i + 1).body))) quiet = after;
            for (int k = 0; k < n; k++) w.set(k, w.get(k).replace('"', '\''));
            int mood = moods[i];
            boolean opens = head == null || mood != head.mood || size >= 6;
            float t0 = t.get(0), lead = Math.max(0.15f, Math.min(0.7f, t0 - prev - 0.05f));
            // one sung line becomes several short, indented rows
            List<Float> on = t, spans = null;
            if (v.letters) { // each word's letters are spread over the time it is sung
                on = new ArrayList<Float>();
                spans = new ArrayList<Float>();
                spell(w, t, said, pace, on, spans);
            }
            ArrayList<Wrap.Row> wrapped = Wrap.layout(w, on, spans, count, t0 - lead);
            Wrap.Row tail = wrapped.get(wrapped.size() - 1);
            float key = wrapped.get(0).times.get(0); // its first keystroke
            // the real code above it counts as the same statement, as far as the camera knows
            LyricView.Line like = new LyricView.Line();
            like.mood = mood;
            like.stmt = count;
            like.sa = key;
            if (opens) {
                if (head != null) { v.closer(head); v.add(new LyricView.Line()); }
                head = new LyricView.Line();
                head.header = true;
                head.mood = mood;
                String name = Wrap.id(n > 1 ? w.get(0) + w.get(1) : w.get(0));
                head.fn = Rust.safe(name.length() > 16 ? name.substring(0, 16) : name);
                head.sig = Rust.signature(seed, fns);
                head.type = TYPES[mood];
                head.start = t0 - 1f;
                like.fn = head.fn;
                boolean written = true;
                if (fns++ == 0) { // the top of the file, written while the intro plays
                    String[] top = Rust.preamble(seed);
                    like.stmt = -1;
                    v.real(top, like, 0, 0.3f, Math.min(key - 0.3f, 0.3f + Rust.slowest(top)), true, false);
                } else { // a whole struct, impl or trait between two fns
                    // lines heard live are already past, so nothing around them can be typed
                    written = !live && v.real(Rust.item(seed, between++), like, 0, keyed + 0.1f,
                            head.start - 0.05f, false, true);
                }
                if (written) v.add(new LyricView.Line()); // the blank row under it
                LyricView.Line note = new LyricView.Line();
                note.mood = mood;
                note.fn = head.fn;
                note.start = head.start;
                note.note = mood == 0 ? "#[verse(" + ++verses + ")]" : "#[" + PARTS[mood].replace('-', '_') + "]";
                v.add(note);
                v.add(head);
                size = 0;
            } else if (size % 2 == 1 && !live) { // every other line, a few statements of the program itself
                like.fn = head.fn;
                v.real(Rust.body(seed, inside++), like, 2 * LyricView.CW, keyed + 0.1f, key - 0.05f, false,
                        true);
            }
            boolean popup = count % 5 == 4 && n >= 3 && t.get(2) - t.get(1) > 0.4f;
            for (Wrap.Row r : wrapped) {
                LyricView.Line l = new LyricView.Line();
                l.song = true;
                l.mood = mood;
                l.chip = artist;
                l.fn = head.fn;
                l.stmt = count;
                l.opens = size == 0;
                l.last = r == tail;
                l.text.append(r.text);
                l.times.addAll(r.times);
                while (l.hl.size() < l.times.size()) l.hl.add(false);
                l.from = r.from;
                l.to = r.to;
                l.start = r.times.get(0);
                l.end = r.times.get(r.times.size() - 1);
                l.sa = wrapped.get(0).times.get(0);
                l.sb = tail.times.get(tail.times.size() - 1);
                l.quiet = Math.max(quiet, l.sb);
                if (popup && r.first <= 1 && r.last >= 1) {
                    l.popA = t.get(1);
                    l.popB = t.get(2);
                    l.pop = new String[]{w.get(2).trim(), id(w.get(n - 1)), id(w.get(0)) + "()"};
                }
                if (r.to > r.from) prev = r.times.get(r.to - 1);
                v.add(l);
                v.typed.add(l);
            }
            keyed = tail.times.get(tail.times.size() - 1);
            size++;
            count++;
        }
        v.closer(head);
        v.keep(old);
    }
}
