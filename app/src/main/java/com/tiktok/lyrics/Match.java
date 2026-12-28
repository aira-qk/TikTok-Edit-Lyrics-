package com.tiktok.lyrics;

import java.text.Normalizer;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns what a player calls a song into LRCLIB queries, and decides whether a record is that song.
 * No Android classes in here.
 */
final class Match {
    private static final Pattern TAG = Pattern.compile("(?i)\\s*[(\\[\u3010][^)\\]\u3011]*"
            + "(?:official|video|audio|lyric|visuali[sz]er|remaster|explicit|\\bm/?v\\b)[^)\\]\u3011]*[)\\]\u3011]");
    private static final Pattern GUEST = Pattern.compile(
            "(?i)\\s*[(\\[]\\s*(?:feat\\.?|ft\\.|featuring|with)\\s[^)\\]]*[)\\]]|\\s+(?:feat\\.|ft\\.|featuring)\\s.*$");
    private static final Pattern TRAIL = Pattern.compile("(?i)\\s+[-\u2013\u2014|]\\s*(?:(?:\\d{4}\\s+)?remaster(?:ed)?"
            + "(?:\\s+\\d{4})?(?:\\s+version)?|official\\b.*|lyrics?(?:\\s+video)?|audio|radio edit|single version)\\s*$");
    private static final Pattern MORE = Pattern.compile(
            "(?i)\\s*(?:,|;|&|\u3001|\\s/\\s|\\sx\\s|\\s\u00d7\\s|\\s(?:feat\\.|ft\\.|featuring)\\s)\\s*");
    private static final Pattern DASH = Pattern.compile("\\s+[-\u2013\u2014]\\s+");
    // greedy, so "Song - Live - Singer" splits right before the singer
    private static final Pattern PACKED = Pattern.compile("^(.*\\S)\\s+[-\u2013\u2014]\\s+(\\S.*)$");
    private static final Pattern BRACKET = Pattern.compile("\\s*[(\\[\u3010][^)\\]\u3011]*[)\\]\u3011]");
    private static final Pattern VERSION = Pattern.compile("(?i)\\s+[-\u2013\u2014]\\s+[^-\u2013\u2014]*"
            + "\\b(?:live|remix|mix|version|edit|remaster(?:ed)?|acoustic|demo|mono|stereo)\\b.*$");

    /** The title without video-site and release noise. */
    static String title(String s) {
        String t = TRAIL.matcher(GUEST.matcher(TAG.matcher(s).replaceAll("")).replaceAll("")).replaceAll("").trim();
        return t.length() > 0 ? t : s.trim();
    }

    /** The title without any version wording at all. */
    static String bare(String s) {
        String b = VERSION.matcher(BRACKET.matcher(title(s)).replaceAll("")).replaceAll("").trim();
        return b.length() > 0 ? b : title(s);
    }

    static String artist(String s) {
        if (s == null) return "";
        String a = s.split("\\s+[\u2022\u00b7]\\s+", 2)[0] // queues often say "Artist \u2022 Album"
                .replaceAll("(?i)\\s*- topic$", "").replaceAll("(?i)vevo$", "").trim();
        return a.equalsIgnoreCase("unknown artist") || a.equalsIgnoreCase("<unknown>") ? "" : a;
    }

    /** The first credited artist. */
    static String lead(String s) {
        return MORE.split(artist(s), 2)[0].trim();
    }

    /** Letters and digits only, lower case, Latin accents removed. */
    static String key(String s) {
        String n = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("[\u0300-\u036f]+", "")
                .toLowerCase(Locale.ROOT);
        String k = n.replaceAll("[^\\p{L}\\p{M}\\p{N}]+", "");
        return k.length() > 0 ? k : n.trim();
    }

    static String cacheKey(String artist, String title) {
        return key(lead(artist)) + "|" + key(title(title));
    }

    /** Whether two running times can belong to one recording; an unknown one (0) fits any. */
    static boolean sameEdit(double a, double b) {
        return a <= 0 || b <= 0 || Math.abs(a - b) <= SAME_EDIT;
    }

    /** {song, singer} when the artist field reads "Song - Singer", else null. */
    static String[] packed(String s) {
        Matcher m = PACKED.matcher(artist(s));
        return m.matches() ? new String[]{m.group(1), m.group(2)} : null;
    }

    /**
     * Tells a new lyric line from a new song, for players that write the line being sung into the title
     * and keep "Song - Singer" in the artist field.
     */
    static final class Feed {
        private String record = "", title = "", writing = "";

        /** True once the title has changed under this record, which makes the title a lyric line. */
        boolean line(String record, String title) {
            if (record.equals(this.record) && !title.equals(this.title)) writing = record;
            this.record = record;
            this.title = title;
            return record.equals(writing);
        }
    }

    /** {title, artist} pairs to search for, most literal first. */
    static List<String[]> guesses(String title, String artist) {
        ArrayList<String[]> out = new ArrayList<String[]>();
        String[] named = packed(artist); // the title may then be a lyric line, so this goes first
        if (named != null) add(out, title(named[0]), named[1]);
        add(out, title(title), artist(artist));
        add(out, title(title), lead(artist));
        String[] split = DASH.split(title(title), 2); // "Artist - Title", as video sites name things
        if (split.length == 2) add(out, split[1], split[0]);
        add(out, bare(title), lead(artist));
        return out;
    }

    private static void add(List<String[]> out, String title, String artist) {
        for (String[] g : out) if (g[0].equals(title) && g[1].equals(artist)) return;
        out.add(new String[]{title, artist});
    }

    static boolean sameArtist(String a, String b) {
        String x = key(lead(a)), y = key(lead(b));
        if (x.length() == 0 || y.length() == 0) return false;
        return x.equals(y) || x.length() >= 3 && key(artist(b)).contains(x)
                || y.length() >= 3 && key(artist(a)).contains(y);
    }

    static final double SAME_EDIT = 4; // seconds two lengths may differ and still be one recording

    /**
     * Higher is better; negative infinity means "not this song". level: 1 plain, 2 line, 3 word synced.
     * A matching title is never enough alone when the artist is known: the artist or the length must agree.
     */
    static double score(String title, String artist, float seconds,
                        String gotTitle, String gotArtist, double gotSeconds, int level) {
        boolean exact = key(title(title)).equals(key(title(gotTitle)));
        if (!exact && !key(bare(title)).equals(key(bare(gotTitle)))) return Double.NEGATIVE_INFINITY;
        boolean known = artist(artist).length() > 0, by = sameArtist(artist, gotArtist);
        double off = seconds > 0 && gotSeconds > 0 ? Math.abs(gotSeconds - seconds) : -1;
        if (!by && (known ? off < 0 || off > 2 : !exact)) return Double.NEGATIVE_INFINITY;
        // word timing is only worth more than line timing when it was made for a song this long
        int worth = level == 3 && off > SAME_EDIT ? 2 : level;
        return (exact ? 40 : 10) + (by ? 40 : 0) + worth * 10 - (off < 0 ? 0 : Math.min(off, 60));
    }

    /**
     * How well a video file fits a song, judged by its name and length the way a lyrics record is;
     * negative infinity means "not this song".
     */
    static double video(String title, String artist, float seconds, String file, double fileSeconds) {
        String[] named = fromFileName(file); // reads "Artist - Title", but some put the title first
        double best = Double.NEGATIVE_INFINITY;
        for (String[] g : guesses(title, artist)) {
            best = Math.max(best, score(g[0], g[1], seconds, named[0], named[1], fileSeconds, 0));
            if (named[1].length() > 0)
                best = Math.max(best, score(g[0], g[1], seconds, named[1], named[0], fileSeconds, 0));
        }
        return best;
    }

    /** {title, artist} guessed from a file name such as "03. Artist - Title.mp3". */
    static String[] fromFileName(String name) {
        String n = name.replaceAll("\\.[A-Za-z0-9]{2,4}$", "").replaceAll("^\\d{1,3}\\s*[.)_-]\\s*", "")
                .replace('_', ' ').trim();
        String[] p = DASH.split(n, 2);
        return p.length == 2 ? new String[]{p[1].trim(), p[0].trim()} : new String[]{n, ""};
    }
}
