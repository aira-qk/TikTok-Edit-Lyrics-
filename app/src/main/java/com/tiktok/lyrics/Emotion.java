package com.tiktok.lyrics;

import android.graphics.*;
import java.util.List;
import java.util.Locale;

/** What a song feels like, from its genre, words and pace, and how the camera and light act it out. */
final class Emotion {
    static final int TENDER = 0, JOY = 1, HYPE = 2, SAD = 3, RAGE = 4, DREAM = 5;
    private static final String[] WORDS = {
            " love loving heart kiss hold touch darling yours forever home beautiful ",
            " happy smile sunshine fun laugh good alive summer shine celebrate ",
            " party dance club money drop bounce beat flex ",
            " cry crying tears alone lonely miss gone goodbye hurt broken sorry lost pain leave ",
            " hate fight kill burn scream blood war rage hell die ",
            " dream dreaming sky stars moon sleep float fly ocean night heaven "};
    private static final int[] TINT = {0xFF8FA8, 0xFFD45A, 0xE040FF, 0x3A78E0, 0xFF2A1A, 0x9C7AFF};
    static final String[] FEEL = {"// thinking about someone", "// chair-dancing rn", "// bpm > typing speed",
            "// ...screen's getting blurry", "// this keyboard is in danger", "// staring at the ceiling"};

    static String genre = ""; // set by the Stylist

    private static int word(String s) {
        String w = s.toLowerCase(Locale.US).replaceAll("[^a-z]", "");
        for (int i = 0; w.length() > 1 && i < WORDS.length; i++)
            if (WORDS[i].contains(" " + w + " ")) return i;
        return -1;
    }

    private static boolean has(String g, String... keys) {
        for (String k : keys) if (g.contains(k)) return true;
        return false;
    }

    static int of(String genre, List<LyricView.Line> lines) {
        float[] score = new float[6];
        int words = 0;
        float sung = 1;
        for (LyricView.Line l : lines) {
            if (l.extra) continue; // the code around the lyric says nothing about the song
            String s = l.song ? l.text.substring(l.from, l.to) : l.text.toString();
            for (String w : s.trim().split("\\s+")) {
                words++;
                int e = word(w);
                if (e >= 0) score[e]++;
            }
            sung += l.end - l.start + 0.4f;
        }
        for (int i = 0; i < 6; i++) score[i] = (float) Math.sqrt(score[i]);
        String g = genre.toLowerCase(Locale.US);
        int prior = has(g, "metal", "punk", "hardcore", "grunge") ? RAGE
                : has(g, "hip", "rap", "dance", "electro", "k-pop", "house") ? HYPE
                : has(g, "r&b", "soul", "folk", "acoustic", "jazz", "classical", "country", "songwriter") ? TENDER
                : has(g, "indie", "alternative", "ambient") ? DREAM
                : has(g, "pop", "reggae") ? JOY : -1;
        if (prior >= 0) score[prior] += 2.5f;
        if (words / sung > 3) score[HYPE] += 2;
        score[TENDER] += 0.1f;
        int best = 0;
        for (int i = 1; i < 6; i++) if (score[i] > score[best]) best = i;
        return best;
    }

    /** A move picked per statement, played the way the song feels: {x, y, zoom, roll, yaw, pitch}. */
    static float[] camera(int e, LyricView.Line l, float t) {
        float since = t - l.sa;
        if (since < 0) return new float[6];
        float u = Fx.seconds(), k = LyricView.smooth(since / Math.max(1.6f, l.quiet - l.sa)) - 0.5f;
        float side = l.stmt % 2 == 0 ? 1 : -1, whip = (float) Math.exp(-3 * since);
        float dx = 0, dy = 0, dz = 0, roll = 0, yaw = 0, pitch = 0;
        switch (Math.max(0, l.stmt) % 5) {
            case 0: dz = 0.1f * k; pitch = -10 * k; break;               // dolly zoom
            case 1: yaw = 24 * k * side; dx = -40 * k * side; break;     // sweeping pan
            case 2: pitch = -6; dz = 0.05f * k; break;                  // low angle
            case 3: pitch = 4 - 3 * k; roll = 3 * k * side; break;       // bird's eye
            default: yaw = 28 * whip * side; roll = 8 * whip * side;     // whip pan in
        }
        switch (e) {
            case TENDER: dz += 0.025f * Rig.sin(u * 1.3f); yaw += 4 * Rig.sin(u * 0.6f); break;
            case JOY: yaw += 6 * Rig.sin(u * 0.8f); roll += 3 * Rig.sin(u * 0.5f); break; // easy sway
            case HYPE: yaw += 18 * whip * side; break;
            case SAD: dy += 50 * k; pitch += 3; roll += 3 * side; dz -= 0.07f * k; break; // sinking away
            case RAGE: roll += 7 * side; dz += 0.04f * k; break; // hard tilt, closing in
            default: yaw += 10 * Rig.sin(u * 0.45f); pitch += 3 * Rig.sin(u * 0.33f); roll += 5 * Rig.sin(u * 0.27f);
        }
        float power = l.mood == 1 ? 1.35f : l.mood == 2 ? 0.75f : 1;
        // a chorus swings wider, but never tips the page further towards the bird's or worm's eye
        return new float[]{dx * power, dy * power, dz * power, roll * power, yaw * power, pitch * Math.min(1, power)};
    }

    /** Behind the code: a wash of the feeling's colour. */
    static void behind(Canvas c, Paint p, int e, LyricView.Line l, float t, float w, float h, float kick) {
        float u = Fx.seconds();
        Fx.glow(c, w * (0.5f + 0.35f * Rig.sin(u * 0.4f)), h * (e == SAD ? 0.05f : 0.5f), w * 0.9f, h * 0.55f,
                TINT[e], (int) (40 + 40 * kick));
        int end = Math.min(l.count(t), l.to);
        if (!l.song || end <= l.from) return;
        int first = end - 1;
        while (first > l.from && l.text.charAt(first - 1) != ' ') first--;
        String s = l.text.substring(first, end).trim();
        float age = t - l.times.get(first);
        if (s.length() == 0 || age < 0 || age > 1.4f) return;
        if (age < 0.35f && word(s) >= 0) // a soft flash when a feeling word lands
            Fx.glow(c, w / 2, h / 2, w, h * 0.6f, TINT[e], (int) (110 * (1 - age / 0.35f)));
    }

    /** In front: the feeling's own particles and cinema bars. */
    static void front(Canvas c, Paint p, int e, float w, float h, float kick, boolean bars) {
        float u = Fx.seconds(), s = Math.min(w, h);
        int tint = TINT[e];
        p.setStrokeWidth(s * 0.004f);
        for (int i = 0; i < 28; i++) {
            float a = i * 0.618f % 1, b = i * 0.755f % 1, move = (b + u * (0.05f + 0.06f * a)) % 1;
            p.setColor(0x80000000 | tint);
            if (e == SAD) c.drawRect(a * w, move * h, a * w + s * 0.003f, move * h + s * 0.04f, p);
            else if (e == TENDER) Fx.glow(c, a * w, (1 - move) * h, s * 0.03f, s * 0.03f, tint, 70);
            else if (e == JOY) c.drawCircle(a * w, (1 - move) * h, s * 0.006f * (1 + kick), p);
            else if (e == DREAM)
                Fx.glow(c, (a + u * 0.01f) % 1 * w, b * h, s * 0.07f, s * 0.07f, tint, (int) (35 + 30 * Rig.sin(u + i)));
            else if (e == HYPE && kick > 0.15f) { // speed lines on each word
                float x = (float) Math.cos(i * 2.4f), y = Rig.sin(i * 2.4f);
                float near = s * (0.55f + 0.3f * a), far = near + s * 0.4f * kick;
                c.drawLine(w / 2 + near * x, h / 2 + near * y, w / 2 + far * x, h / 2 + far * y, p);
            } else if (e == RAGE && kick > 0.25f && i < 7) { // glitch slices
                float y = h * ((b + (int) (u * 12) * 0.37f) % 1);
                c.drawRect(a * w * 0.5f, y, a * w * 0.5f + w * 0.5f, y + s * 0.007f, p);
            }
        }
        if (e == HYPE || e == RAGE) {
            int other = e == HYPE ? 0x22E5FF : 0xFF7A1A;
            Fx.glow(c, 0, h / 2, w * 0.4f, h * 0.5f, tint, (int) (100 * kick));
            Fx.glow(c, w, h / 2, w * 0.4f, h * 0.5f, other, (int) (100 * kick));
        }
        if (!bars) return;
        float bar = h * (w > h ? 0.07f : 0.045f);
        p.setColor(0xFF000000);
        c.drawRect(0, 0, w, bar, p);
        c.drawRect(0, h - bar, w, h, p);
    }
}
