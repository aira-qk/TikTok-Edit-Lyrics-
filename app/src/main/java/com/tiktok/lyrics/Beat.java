package com.tiktok.lyrics;

import java.util.Locale;

/** Turns the loudness of bass, mids and highs into the pulse of the lights. No Android classes in here. */
final class Beat {
    static final int BASS = 0, MID = 1, HIGH = 2, BANDS = 3;
    private static final float FLOOR = 6; // band levels under this are noise; an FFT byte runs to 128

    /** How a genre wants the light to move. */
    static final class Style {
        final float bass, mid, high; // how much a jump in each band counts
        final float jump;            // how far over its recent average a band must rise to be a hit
        final float decay;           // how fast a hit fades, per second
        final float gap;             // least seconds between hits
        final float strength;        // brightness of a full hit; 1 is what a typed word used to give
        final float swell;           // share that breathes with the loudness instead of hitting

        Style(float bass, float mid, float high, float jump, float decay, float gap, float strength,
                float swell) {
            this.bass = bass;
            this.mid = mid;
            this.high = high;
            this.jump = jump;
            this.decay = decay;
            this.gap = gap;
            this.strength = strength;
            this.swell = swell;
        }
    }

    //                                        bass   mid   high  jump  decay  gap  strength swell
    private static final Style KPOP = new Style(1,    .7f,  .4f,  .3f,  8,    .14f, 1.4f,  .15f),
            METAL = new Style(.8f,  1,    .4f,  .22f, 12,   .09f, 1.5f,  .2f),
            PUNK = new Style(.7f,   1,    .4f,  .25f, 10,   .11f, 1.35f, .2f),
            HIPHOP = new Style(1,   .35f, 0,    .35f, 4.5f, .2f,  1.6f,  .1f),
            RNB = new Style(1,      .5f,  0,    .3f,  3.5f, .25f, 1,     .35f),
            DANCE = new Style(1,    .2f,  0,    .25f, 7,    .28f, 1.7f,  0),
            COUNTRY = new Style(.8f, 1,   .2f,  .3f,  5,    .2f,  .9f,   .35f),
            FOLK = new Style(.6f,   1,    .2f,  .35f, 3.5f, .25f, .8f,   .6f),
            JAZZ = new Style(.8f,   .6f,  .5f,  .35f, 4,    .18f, .8f,   .5f),
            CLASSICAL = new Style(1, 1,   1,    9,    3,    1,    1,     1),
            REGGAE = new Style(1,   .8f,  0,    .3f,  4.5f, .25f, 1.1f,  .15f),
            INDIE = new Style(.9f,  .8f,  .2f,  .3f,  5,    .18f, 1,     .3f),
            ROCK = new Style(.8f,   1,    .2f,  .28f, 7,    .16f, 1.3f,  .2f),
            POP = new Style(1,      .6f,  .2f,  .3f,  6,    .18f, 1.2f,  .2f),
            ANY = new Style(1,      .6f,  .2f,  .3f,  6,    .16f, 1.15f, .2f);

    /** The style for a genre tag. Same order as Look.genre, so "Indie Pop" is indie. */
    static Style style(String genre) {
        String g = genre.toLowerCase(Locale.ROOT);
        if (has(g, "k-pop", "kpop")) return KPOP;
        if (has(g, "metal")) return METAL;
        if (has(g, "punk", "emo", "hardcore")) return PUNK;
        if (has(g, "hip-hop", "hip hop", "rap")) return HIPHOP;
        if (has(g, "r&b", "soul")) return RNB;
        if (has(g, "electro", "dance", "house", "techno", "edm", "trance", "dubstep")) return DANCE;
        if (has(g, "country")) return COUNTRY;
        if (has(g, "folk", "acoustic", "songwriter")) return FOLK;
        if (has(g, "jazz", "blues")) return JAZZ;
        if (has(g, "classical", "ambient", "soundtrack")) return CLASSICAL;
        if (has(g, "reggae")) return REGGAE;
        if (has(g, "indie")) return INDIE;
        if (has(g, "alternative", "grunge", "rock")) return ROCK;
        if (has(g, "pop")) return POP;
        return ANY;
    }

    private static boolean has(String genre, String... words) {
        for (String w : words) if (genre.contains(w)) return true;
        return false;
    }

    /**
     * Sums Android's FFT bytes (DC, Nyquist, then real and imaginary pairs) into the three bands.
     * sampleRate is in Hz.
     */
    static void bands(byte[] fft, int sampleRate, float[] out) {
        float bass = 0, mid = 0, high = 0;
        for (int k = 1; k < fft.length / 2; k++) {
            float hz = (float) k * sampleRate / fft.length, re = fft[2 * k], im = fft[2 * k + 1];
            float power = re * re + im * im;
            if (hz < 180) bass += power;
            else if (hz < 4000) mid += power;
            else if (hz < 12000) high += power;
        }
        out[BASS] = (float) Math.sqrt(bass);
        out[MID] = (float) Math.sqrt(mid);
        out[HIGH] = (float) Math.sqrt(high);
    }

    private final float[] average = new float[BANDS], last = new float[BANDS];
    private float hit, breath, loudest, since = 10;

    /** Takes this frame's band levels and gives the light, from 0 to about the style's strength. */
    float update(float[] level, float dt, Style s) {
        float rise = 0, total = 0;
        for (int i = 0; i < BANDS; i++) {
            float now = level[i], weight = i == BASS ? s.bass : i == MID ? s.mid : s.high;
            if (now > FLOOR && now > last[i] * 1.1f)
                rise = Math.max(rise, weight * (now / (average[i] + FLOOR) - 1));
            last[i] = now;
            average[i] += (now - average[i]) * Math.min(1, dt * 2);
            total += now * now;
        }
        total = (float) Math.sqrt(total);
        since += dt;
        hit *= (float) Math.exp(-s.decay * dt);
        if (rise > s.jump && since >= s.gap) {
            hit = Math.max(hit, Math.min(1, 0.55f + rise - s.jump));
            since = 0;
        }
        // loudness against the loudest the song has been lately
        loudest = Math.max(total, loudest * (float) Math.exp(-dt / 6));
        float loud = total > FLOOR ? total / loudest : 0;
        loud *= loud;
        breath += (loud - breath) * Math.min(1, dt * (loud > breath ? 8 : 2.5f));
        return s.strength * (hit * (1 - s.swell) + breath * s.swell);
    }
}
