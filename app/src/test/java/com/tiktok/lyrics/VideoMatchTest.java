package com.tiktok.lyrics;

import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class VideoMatchTest {
    private static double score(String file, double seconds) {
        return Match.video("Yellow", "Coldplay", 266, file, seconds);
    }

    @Test
    public void takesTheSongsVideoHoweverItIsNamed() {
        assertTrue(score("Coldplay - Yellow (Official Video).mp4", 272) > 0);
        assertTrue(score("Yellow - Coldplay.webm", 266) > 0);
        assertTrue(score("Coldplay - Yellow [yKNxeF4KMsY].mkv", 269) > 0);
        assertTrue(score("Yellow.mp4", 266) > 0);
    }

    @Test
    public void leavesOtherVideosAlone() {
        assertTrue(score("Coldplay - Clocks.mp4", 266) == Double.NEGATIVE_INFINITY);
        assertTrue(score("Yellow.mp4", 40) == Double.NEGATIVE_INFINITY);
        assertTrue(score("VID_20261224_180501.mp4", 266) == Double.NEGATIVE_INFINITY);
    }

    @Test
    public void prefersTheOneThatRunsAsLongAsTheSong() {
        assertTrue(score("Coldplay - Yellow.mp4", 267)
                > score("Coldplay - Yellow (Official Video).mp4", 300));
    }
}
