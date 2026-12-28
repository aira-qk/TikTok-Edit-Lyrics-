package com.tiktok.lyrics;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.util.Arrays;

import org.junit.Test;

public class VideoSearchTest {
    private static YouTubeSearch.Video video(String id, String name, String channel, float seconds) {
        return new YouTubeSearch.Video(id, name, channel, seconds);
    }

    private static String pick(YouTubeSearch.Video... found) {
        return YouTubeSearch.pick(Arrays.asList(found), "Yellow", "Coldplay", 266);
    }

    @Test
    public void prefersTheOfficialVideo() {
        assertEquals("mv", pick(video("lyrics", "Coldplay - Yellow (Lyrics)", "Words", 266),
                video("audio", "Yellow (Audio)", "Coldplay", 266),
                video("mv", "Coldplay - Yellow (Official Video)", "Coldplay", 272)));
    }

    @Test
    public void leavesOtherTakesAlone() {
        assertNull(pick(video("a", "Yellow - Coldplay (cover)", "Someone", 266),
                video("b", "Coldplay - Yellow (Live in Madrid)", "Coldplay", 270),
                video("c", "Coldplay - Yellow 1 hour", "Loops", 3600),
                video("d", "Coldplay - Clocks (Official Video)", "Coldplay", 266),
                video("e", "Yellow", "Someone else", 266)));
    }

    @Test
    public void readsLengthsAndLinks() {
        assertEquals(269, YouTubeSearch.duration("PT4M29S"), 0);
        assertEquals(3600, YouTubeSearch.duration("PT1H"), 0);
        assertEquals("yKNxeF4KMsY", AudioDb.videoId("https://youtu.be/yKNxeF4KMsY?si=abc"));
        assertEquals("yKNxeF4KMsY", AudioDb.videoId("https://www.youtube.com/watch?v=yKNxeF4KMsY"));
        assertNull(AudioDb.videoId("https://example.com/yellow"));
    }
}
