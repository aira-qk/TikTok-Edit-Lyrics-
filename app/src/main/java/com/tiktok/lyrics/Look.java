package com.tiktok.lyrics;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.util.*;

/**
 * The colours and ambient effect worn for a song: hand picked for the albums in assets/looks.txt,
 * else read off the cover, else by genre. No Android classes in here.
 */
final class Look {
    // colour slots, in the order Rig.THEME holds them; 0 to 4 are verse, chorus, bridge, build-up, outro
    static final int BACK = 5, GLOW = 6, KEYWORD = 7, DIM = 8, CURSOR = 9, CHROME = 10, SECOND = 11,
            TYPE = 12, SLOTS = 13;

    static final int NOTES = 0, PETALS = 1, ASH = 2, CONFETTI = 3, CLOUDS = 4, BUBBLES = 5, EMBERS = 6,
            RAIN = 7, STARS = 8, HEARTS = 9, BUTTERFLIES = 10, BARS = 11;
    private static final List<String> EFFECTS = Arrays.asList("notes", "petals", "ash", "confetti", "clouds",
            "bubbles", "embers", "rain", "stars", "hearts", "butterflies", "bars");
    /** How hard the camera kicks on a new word, by effect. */
    private static final float[] PUNCH = {1, 1.1f, 1.3f, 1.4f, 0.9f, 0.8f, 1.6f, 1, 0.7f, 1, 0.8f, 1.8f};

    static final String[] CLASSIC = {"Midnight", "Sunset", "Matrix", "Ice"};
    private static final int[][] CLASSIC_MOODS = {
            {0x40D8E0, 0xFFC040, 0xB58CFF, 0x6EE7A8, 0x7AB8FF},
            {0xFF7A9C, 0xFFB03A, 0xD873FF, 0xFFE066, 0xFF8A65},
            {0x3DFF8B, 0xC6FF3D, 0x00E5B0, 0x9CFF9C, 0x2FD6A0},
            {0x8FD3FF, 0xF0F8FF, 0x9FA8FF, 0xB2F5FF, 0x6FA8FF}};

    final String name; // what it was taken from, empty for the classic palettes
    final int[] colors;
    final int effect;

    private Look(String name, int[] colors, int effect) {
        this.name = name;
        this.colors = colors;
        this.effect = effect;
    }

    float punch() {
        return PUNCH[effect];
    }

    boolean same(Look o) {
        return effect == o.effect && name.equals(o.name) && Arrays.equals(colors, o.colors);
    }

    /** One of the fixed palettes, drawn the way the app always has. */
    static Look classic(int i) {
        int[] c = new int[SLOTS];
        System.arraycopy(CLASSIC_MOODS[i], 0, c, 0, 5);
        c[GLOW] = 0x8020FF;
        c[KEYWORD] = 0xC792EA;
        c[DIM] = 0x8894C0;
        c[CURSOR] = 0xFFD040;
        c[CHROME] = 0xD9A520;
        c[SECOND] = 0x4C9BF0;
        c[TYPE] = 0x50C0A0;
        return new Look("", c, NOTES);
    }

    /** rgb is background, glow, then the verse, chorus, bridge, build-up and outro accents. */
    static Look of(String name, int effect, int... rgb) {
        int[] c = new int[SLOTS];
        System.arraycopy(rgb, 2, c, 0, 5);
        c[BACK] = rgb[0];
        c[GLOW] = rgb[1];
        c[KEYWORD] = mix(c[2], 0xFFFFFF, 0.25f);
        c[DIM] = readable(mix(c[0], 0x8A8F9E, 0.7f));
        c[CURSOR] = mix(c[1], 0xFFFFFF, 0.3f);
        c[CHROME] = c[0];
        c[SECOND] = c[GLOW];
        c[TYPE] = c[4];
        return new Look(name, c, effect);
    }

    // ---- the hand picked list ----

    /** One line of assets/looks.txt. */
    static final class Entry {
        final String artist, album; // comparison keys; album is "*" for anything else by this artist
        final Look look;

        Entry(String artist, String album, Look look) {
            this.artist = artist;
            this.album = album;
            this.look = look;
        }
    }

    /** Lines read "artist | album or * | effect | background glow verse chorus bridge build-up outro". */
    static List<Entry> parse(Reader source) throws IOException {
        ArrayList<Entry> out = new ArrayList<Entry>();
        BufferedReader r = new BufferedReader(source);
        int n = 0;
        for (String line; (line = r.readLine()) != null; ) {
            n++;
            line = line.trim();
            if (line.length() == 0 || line.startsWith("#")) continue;
            String[] f = line.split("\\s*\\|\\s*");
            String[] hex = f.length == 4 ? f[3].split("\\s+") : new String[0];
            int effect = f.length == 4 ? EFFECTS.indexOf(f[2]) : -1;
            if (effect < 0 || hex.length != 7)
                throw new IOException("line " + n + " is not: artist | album | effect | 7 colours");
            int[] rgb = new int[7];
            try {
                for (int i = 0; i < 7; i++) rgb[i] = Integer.parseInt(hex[i], 16);
            } catch (NumberFormatException e) {
                throw new IOException("line " + n + " has a colour that is not hex");
            }
            boolean any = f[1].equals("*");
            out.add(new Entry(Match.key(f[0]), any ? "*" : Match.key(Match.bare(f[1])),
                    of(any ? f[0] : f[1], effect, rgb)));
        }
        return out;
    }

    private static boolean by(Entry e, String artist) {
        return e.artist.equals(Match.key(Match.artist(artist))) || e.artist.equals(Match.key(Match.lead(artist)));
    }

    private static boolean titled(Entry e, String album) {
        if (album.length() == 0 || e.album.equals("*")) return false;
        String k = Match.key(Match.bare(album));
        // long album names carry subtitles ("Danger Days: The True Lives..."), short ones must be exact
        return k.equals(e.album) || e.album.length() >= 10 && k.startsWith(e.album);
    }

    static boolean knows(List<Entry> list, String artist) {
        for (Entry e : list) if (by(e, artist)) return true;
        return false;
    }

    /** True when this album has its own hand picked look. */
    static boolean curated(List<Entry> list, String artist, String album) {
        for (Entry e : list) if (by(e, artist) && titled(e, album)) return true;
        return false;
    }

    // ---- choosing ----

    /** The look for a song. album and genre may be empty, cover (ARGB pixels) may be null. */
    static Look pick(List<Entry> list, String artist, String album, String genre, int[] cover) {
        Look any = null;
        for (Entry e : list) {
            if (!by(e, artist)) continue;
            if (titled(e, album)) return e.look;
            if (e.album.equals("*")) any = e.look;
        }
        Look style = genre(genre);
        int effect = any != null ? any.effect : style != null ? style.effect : NOTES;
        String lead = Match.lead(artist);
        String from = album.length() > 0 ? album : lead.length() > 0 ? lead : "cover art";
        Look seen = cover == null ? null : fromCover(from, effect, cover);
        if (seen != null) return seen;
        if (any != null) return any;
        if (style != null) return style;
        return lead.length() > 0 ? seeded(lead) : classic(0);
    }

    /** True while something a look could use is still unknown. */
    static boolean wantsMore(List<Entry> list, String artist, String album, String genre, boolean cover) {
        return !curated(list, artist, album) && (album.length() == 0 || genre.length() == 0 || !cover);
    }

    /**
     * Which store record is this song's own release. Each record is {artist, track, album, album artist};
     * -1 when none of them is the song.
     */
    static int best(List<Entry> list, String artist, String title, String album, List<String[]> records) {
        int best = -1, top = -1;
        String want = Match.key(Match.bare(title));
        for (int i = 0; i < records.size(); i++) {
            String[] r = records.get(i);
            if (!Match.sameArtist(artist, r[0]) || !want.equals(Match.key(Match.bare(r[1])))) continue;
            int rank = album.length() > 0 && Match.key(Match.bare(album)).equals(Match.key(Match.bare(r[2]))) ? 8 : 0;
            if (curated(list, artist, r[2])) rank += 4;
            if (!r[3].equals("Various Artists")) rank += 2;
            if (Match.key(Match.title(title)).equals(Match.key(Match.title(r[1])))) rank += 1;
            if (rank > top) {
                top = rank;
                best = i;
            }
        }
        return best;
    }

    /** The look for a genre tag, or null when it says nothing. Order matters: "Indie Pop" is indie. */
    static Look genre(String genre) {
        String g = genre.toLowerCase(Locale.ROOT);
        if (has(g, "k-pop", "kpop"))
            return of(genre, CONFETTI, 0x120814, 0x8A1F8A, 0xFF7AD9, 0x7AF0FF, 0xC79BFF, 0xFFE36E, 0xFFE6F7);
        if (has(g, "metal"))
            return of(genre, EMBERS, 0x0C0404, 0x6E0E0E, 0xFF5A46, 0xFF8A2A, 0xC0C4CC, 0xFF6A6A, 0xE8E8EC);
        if (has(g, "punk", "emo", "hardcore"))
            return of(genre, RAIN, 0x0D0308, 0x7A1040, 0xFF5A88, 0xFF5060, 0xB98BFF, 0xFF7A4D, 0xF2E4EA);
        if (has(g, "hip-hop", "hip hop", "rap"))
            return of(genre, BARS, 0x0C0814, 0x4A1E8A, 0xFFC93C, 0xFF8A4D, 0xB38CFF, 0xFFE27A, 0xF4ECD8);
        if (has(g, "r&b", "soul"))
            return of(genre, STARS, 0x100612, 0x6A1E5A, 0xFF9AC1, 0xFFC27A, 0xC39BFF, 0xFF8FA0, 0xFBE8F0);
        if (has(g, "electro", "dance", "house", "techno"))
            return of(genre, BARS, 0x040A14, 0x0A4E9A, 0x22E5FF, 0xFF6ADC, 0x9C8CFF, 0x3DFFB0, 0xDDFBFF);
        if (has(g, "country"))
            return of(genre, PETALS, 0x100A04, 0x7A4A18, 0xF0B45A, 0xFF8F4A, 0xC9B27A, 0xFFD27A, 0xF6E9D2);
        if (has(g, "folk", "acoustic", "songwriter"))
            return of(genre, PETALS, 0x0A0E07, 0x3E5A22, 0xB8D88A, 0xE8B86A, 0x8CCFB0, 0xD8E07A, 0xEFEFDC);
        if (has(g, "jazz", "blues"))
            return of(genre, NOTES, 0x080A14, 0x1E2E6A, 0x8FB4FF, 0xE8C27A, 0xA99BE8, 0x7AD0E0, 0xE8EAF6);
        if (has(g, "classical"))
            return of(genre, NOTES, 0x0C0A06, 0x5A4A22, 0xE8D8A8, 0xFFF0C8, 0xC8B8E0, 0xD8C890, 0xF8F2E4);
        if (has(g, "reggae"))
            return of(genre, NOTES, 0x071006, 0x1E6A22, 0x6EE06A, 0xFFD83D, 0xFF7A60, 0xB8F05A, 0xEEF8DC);
        if (has(g, "indie"))
            return of(genre, STARS, 0x07100F, 0x1E5A5A, 0x7FE0D0, 0xFFB38A, 0xB8A8FF, 0xA8E89A, 0xE6F6F2);
        if (has(g, "alternative", "grunge"))
            return of(genre, RAIN, 0x080A0C, 0x2E4A52, 0x8FD0C8, 0xE8845A, 0xA8B0E8, 0xC8D86A, 0xE4ECEC);
        if (has(g, "rock"))
            return of(genre, EMBERS, 0x100603, 0x7A2A0A, 0xFF8A3D, 0xFF6050, 0xE8B45A, 0xFFB22E, 0xF6E6D8);
        if (has(g, "pop"))
            return of(genre, HEARTS, 0x12060F, 0x8A1E62, 0xFF7AB8, 0xFFA3D1, 0xB99CFF, 0x7FE3FF, 0xFFE6F2);
        return null;
    }

    private static boolean has(String genre, String... words) {
        for (String w : words) if (genre.contains(w)) return true;
        return false;
    }

    /** A steady look of their own for an artist nothing else is known about. */
    private static Look seeded(String artist) {
        float h = (Match.key(artist).hashCode() & 0x7fffffff) % 360;
        return of(artist, NOTES, hsv(h, 0.7f, 0.07f), hsv(h + 20, 0.85f, 0.55f), readable(hsv(h, 0.65f, 1)),
                readable(hsv(h + 40, 0.7f, 1)), readable(hsv(h + 300, 0.5f, 1)), readable(hsv(h + 20, 0.8f, 1)),
                mix(hsv(h, 0.6f, 1), 0xFFFFFF, 0.7f));
    }

    // ---- colours from a cover ----

    private static final int HUES = 24;

    /** The cover's own colours, lifted until they read on a dark screen. null for an empty picture. */
    static Look fromCover(String name, int effect, int[] pixels) {
        float[] w = new float[HUES], r = new float[HUES], g = new float[HUES], b = new float[HUES];
        int seen = 0, coloured = 0;
        long greyR = 0, greyG = 0, greyB = 0;
        for (int px : pixels) {
            if (px >>> 24 < 128) continue;
            seen++;
            int red = px >> 16 & 255, green = px >> 8 & 255, blue = px & 255;
            int max = Math.max(red, Math.max(green, blue)), min = Math.min(red, Math.min(green, blue));
            if (max < 46 || (max - min) * 100 < max * 28) { // too dark or too grey to name a colour
                greyR += red;
                greyG += green;
                greyB += blue;
                continue;
            }
            coloured++;
            int bin = (int) (hue(px) / (360 / HUES)) % HUES;
            float weight = (float) (max - min) / max * (0.35f + 0.65f * max / 255);
            w[bin] += weight;
            r[bin] += red * weight;
            g[bin] += green * weight;
            b[bin] += blue * weight;
        }
        if (seen == 0) return null;
        if (coloured * 100 < seen * 8) { // black and white art stays black and white
            int grey = seen - coloured;
            int tone = (int) (greyR / grey) << 16 | (int) (greyG / grey) << 8 | (int) (greyB / grey);
            return of(name, effect, 0x060606, mix(tone, 0x50505A, 0.5f), mix(0xE6E6E6, tone, 0.15f), 0xFFFFFF,
                    mix(0xB6BAC4, tone, 0.12f), mix(0xD4D4DA, tone, 0.15f), mix(0xC6CAD6, tone, 0.1f));
        }
        int first = strongest(w, -1, -1, 0);
        float floor = score(w, first) * 0.12f; // a second colour has to be more than a speck
        int second = strongest(w, first, -1, floor);
        int third = strongest(w, first, second, floor);
        int main = average(first, w, r, g, b);
        float h = hue(main);
        int verse = vivid(main);
        int chorus = second < 0 ? readable(mix(verse, 0xFFFFFF, 0.35f)) : vivid(average(second, w, r, g, b));
        int bridge = third < 0 ? readable(hsv(h + 330, 0.55f, 1)) : vivid(average(third, w, r, g, b));
        return of(name, effect, hsv(h, 0.75f, 0.075f), hsv(h, 0.85f, 0.5f), verse, chorus, bridge,
                readable(mix(verse, chorus, 0.5f)), readable(mix(verse, 0xFFFFFF, 0.55f)));
    }

    private static float score(float[] w, int i) {
        return w[i] + 0.5f * (w[(i + HUES - 1) % HUES] + w[(i + 1) % HUES]);
    }

    /** The heaviest hue at least 45 degrees from both others, or -1 if none weighs more than floor. */
    private static int strongest(float[] w, int not1, int not2, float floor) {
        int best = -1;
        for (int i = 0; i < HUES; i++) {
            if (near(i, not1) || near(i, not2) || score(w, i) <= floor) continue;
            floor = score(w, i);
            best = i;
        }
        return best;
    }

    private static boolean near(int a, int b) {
        int d = Math.abs(a - b);
        return b >= 0 && Math.min(d, HUES - d) < 3;
    }

    private static int average(int i, float[] w, float[] r, float[] g, float[] b) {
        float sum = 0, red = 0, green = 0, blue = 0;
        for (int d = HUES - 1; d <= HUES + 1; d++) {
            int j = (i + d) % HUES;
            sum += w[j];
            red += r[j];
            green += g[j];
            blue += b[j];
        }
        return (int) (red / sum) << 16 | (int) (green / sum) << 8 | (int) (blue / sum);
    }

    /** The same hue, bright enough to type in. */
    private static int vivid(int rgb) {
        int red = rgb >> 16 & 255, green = rgb >> 8 & 255, blue = rgb & 255;
        int max = Math.max(red, Math.max(green, blue)), min = Math.min(red, Math.min(green, blue));
        float s = max == 0 ? 0 : (float) (max - min) / max;
        return readable(hsv(hue(rgb), Math.max(0.4f, Math.min(0.85f, s)), Math.max(0.92f, max / 255f)));
    }

    // ---- colour arithmetic ----

    static int mix(int a, int b, float k) {
        int out = 0;
        for (int s = 0; s <= 16; s += 8)
            out |= (int) ((a >> s & 255) * (1 - k) + (b >> s & 255) * k) << s;
        return out;
    }

    static float hue(int rgb) {
        int r = rgb >> 16 & 255, g = rgb >> 8 & 255, b = rgb & 255;
        int max = Math.max(r, Math.max(g, b)), d = max - Math.min(r, Math.min(g, b));
        if (d == 0) return 0;
        float h = max == r ? (float) (g - b) / d : max == g ? 2 + (float) (b - r) / d : 4 + (float) (r - g) / d;
        return (h * 60 + 360) % 360;
    }

    static int hsv(float hue, float s, float v) {
        float h = (hue % 360 + 360) % 360 / 60;
        float c = v * s, x = c * (1 - Math.abs(h % 2 - 1)), m = v - c;
        float r = h < 1 || h >= 5 ? c : h < 2 || h >= 4 ? x : 0;
        float g = h >= 1 && h < 3 ? c : h < 4 ? x : 0;
        float b = h >= 3 && h < 5 ? c : h >= 2 ? x : 0;
        return (int) ((r + m) * 255 + 0.5f) << 16 | (int) ((g + m) * 255 + 0.5f) << 8 | (int) ((b + m) * 255 + 0.5f);
    }

    /** WCAG relative luminance, 0 to 1. */
    static double luminance(int rgb) {
        return 0.2126 * linear(rgb >> 16) + 0.7152 * linear(rgb >> 8) + 0.0722 * linear(rgb);
    }

    private static double linear(int channel) {
        double c = (channel & 255) / 255.0;
        return c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    /** Lightened until it reads as small text on the near-black backgrounds. */
    static int readable(int rgb) {
        for (int i = 0; i < 16 && luminance(rgb) < 0.22; i++) rgb = mix(rgb, 0xFFFFFF, 0.1f);
        return rgb;
    }

    /** A short type name for a colour, for the "-> Crimson" in a fn header. */
    static String colorName(int rgb) {
        int red = rgb >> 16 & 255, green = rgb >> 8 & 255, blue = rgb & 255;
        int max = Math.max(red, Math.max(green, blue)), min = Math.min(red, Math.min(green, blue));
        if ((max - min) * 100 < max * 18) return max > 225 ? "White" : max > 150 ? "Silver" : "Grey";
        float h = hue(rgb);
        boolean soft = (max - min) * 100 < max * 55;
        if (h >= 345 || h < 12) return soft ? "Rose" : h >= 345 && h < 356 ? "Crimson" : "Red";
        if (h < 40) return soft ? "Peach" : "Orange";
        if (h < 65) return soft ? "Cream" : "Gold";
        if (h < 90) return "Lime";
        if (h < 155) return soft ? "Mint" : "Green";
        if (h < 195) return "Cyan";
        if (h < 225) return soft ? "Sky" : "Azure";
        if (h < 260) return "Blue";
        if (h < 295) return "Violet";
        return soft ? "Pink" : "Magenta";
    }
}
