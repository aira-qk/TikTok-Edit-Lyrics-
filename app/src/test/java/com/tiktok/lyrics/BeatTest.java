package com.tiktok.lyrics;

import static org.junit.Assert.*;

import org.junit.Test;

public class BeatTest {
    private static final float DT = 1 / 60f;

    /** A kick of three frames twice a second over a quiet bed; returns {brightest on, dimmest before}. */
    private static float[] kicks(String genre) {
        Beat beat = new Beat();
        float[] level = new float[Beat.BANDS];
        float high = 0, low = 99;
        for (int frame = 0; frame < 600; frame++) {
            int at = frame % 30;
            level[Beat.BASS] = at < 3 ? 90 : 12;
            level[Beat.MID] = 15;
            float light = beat.update(level, DT, Beat.style(genre));
            if (frame < 300) continue; // let the averages settle
            if (at < 3) high = Math.max(high, light);
            if (at == 29) low = Math.min(low, light);
        }
        return new float[]{high, low};
    }

    @Test
    public void flashesOnTheKickAndFadesBetween() {
        for (String genre : new String[]{"Hip-Hop/Rap", "Dance", "Pop", "Metal", ""}) {
            float[] light = kicks(genre);
            assertTrue(genre + " on " + light[0], light[0] > 0.8f);
            assertTrue(genre + " between " + light[1], light[1] < light[0] * 0.4f);
        }
    }

    @Test
    public void aSteadySoundDoesNotKeepFlashing() {
        Beat beat = new Beat();
        float[] level = {40, 40, 10};
        float light = 0;
        for (int frame = 0; frame < 300; frame++) light = beat.update(level, DT, Beat.style("Dance"));
        assertTrue("light " + light, light < 0.01f);
    }

    @Test
    public void silenceIsDark() {
        Beat beat = new Beat();
        float[] level = new float[Beat.BANDS];
        for (String genre : new String[]{"Classical", "Rock"})
            for (int frame = 0; frame < 60; frame++)
                assertEquals(0, beat.update(level, DT, Beat.style(genre)), 0);
    }

    @Test
    public void classicalFollowsTheLoudness() {
        Beat beat = new Beat();
        Beat.Style style = Beat.style("Classical");
        float[] level = {10, 60, 10};
        float loud = 0, soft = 0;
        for (int frame = 0; frame < 120; frame++) loud = beat.update(level, DT, style);
        level[Beat.MID] = 20;
        for (int frame = 0; frame < 120; frame++) soft = beat.update(level, DT, style);
        assertTrue(loud + " then " + soft, loud > 0.8f && soft < loud * 0.6f);
    }

    @Test
    public void genresPickTheirStyle() {
        assertSame(Beat.style("Metal"), Beat.style("Death Metal"));
        assertSame(Beat.style("Indie"), Beat.style("Indie Pop"));
        assertNotSame(Beat.style("Indie"), Beat.style("Pop"));
        assertNotSame(Beat.style("Hip-Hop/Rap"), Beat.style("Jazz"));
    }

    @Test
    public void fftBinsLandInTheirBands() {
        byte[] fft = new byte[1024];
        float[] out = new float[Beat.BANDS];
        fft[1] = 100;      // Nyquist, not counted
        fft[2 * 2] = 30;   // 86 Hz
        fft[2 * 2 + 1] = 40;
        fft[2 * 20] = 20;  // 861 Hz
        fft[2 * 200] = 10; // 8.6 kHz
        Beat.bands(fft, 44100, out);
        assertEquals(50, out[Beat.BASS], 0.01f);
        assertEquals(20, out[Beat.MID], 0.01f);
        assertEquals(10, out[Beat.HIGH], 0.01f);
    }
}
