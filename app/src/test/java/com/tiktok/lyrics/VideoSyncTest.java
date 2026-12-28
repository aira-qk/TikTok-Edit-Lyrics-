package com.tiktok.lyrics;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class VideoSyncTest {
    // what SponsorBlock answered for a 282 second video, cut down to the fields that are read
    private static final String MARKED = "[{\"category\":\"music_offtopic\",\"actionType\":\"skip\","
            + "\"segment\":[249.38,281.521],\"videoDuration\":281.521},"
            + "{\"category\":\"music_offtopic\",\"actionType\":\"skip\","
            + "\"segment\":[0,21.808434],\"videoDuration\":282}]";

    @Test
    public void jumpsTheSceneBeforeTheSong() {
        VideoSync.Cuts cuts = VideoSync.cuts(MARKED);
        assertEquals(21.8f, cuts.at(0, 228), 0.05f);
        assertEquals(121.8f, cuts.at(100, 228), 0.05f);
        assertEquals(121.8f, cuts.at(100, 0), 0.05f); // the song's length may not be known
    }

    @Test
    public void jumpsASceneInTheMiddleOnceTheSongGetsThere() {
        VideoSync.Cuts cuts = VideoSync.cuts("[{\"category\":\"music_offtopic\",\"segment\":[60,70]},"
                + "{\"category\":\"music_offtopic\",\"segment\":[65,80]}]");
        assertEquals(59, cuts.at(59, 200), 0.001f);
        assertEquals(80, cuts.at(60, 200), 0.001f);
        assertEquals(120, cuts.at(100, 200), 0.001f);
    }

    @Test
    public void leavesTheVideosOwnSoundAlone() {
        assertEquals(100, VideoSync.cuts(MARKED).at(100, 282), 0.001f);
    }

    @Test
    public void hasNoCutsWithoutAUsableAnswer() {
        assertEquals(10, VideoSync.cuts("Not Found").at(10, 200), 0.001f);
        assertEquals(10, VideoSync.cuts("[]").at(10, 200), 0.001f);
        assertEquals(10, VideoSync.Cuts.NONE.at(10, 200), 0.001f);
    }

    @Test
    public void slowsAVideoThatLeadsAndHurriesOneThatTrails() {
        assertEquals(1, VideoSync.speed(30), 0.001f);
        assertEquals(0.9f, VideoSync.speed(200), 0.001f);
        assertEquals(1.1f, VideoSync.speed(-200), 0.001f);
        assertEquals(0.85f, VideoSync.speed(900), 0.001f);
        assertEquals(1.15f, VideoSync.speed(-900), 0.001f);
    }
}
