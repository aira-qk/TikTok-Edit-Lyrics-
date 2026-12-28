package com.tiktok.lyrics;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class VideoFrameTest {
    private static void screen(float width, float height, float aspect, boolean tube,
            float l, float t, float r, float b) {
        assertArrayEquals(new float[]{l, t, r, t, r, b, l, b},
                VideoFrame.corners(width, height, aspect, tube), 0.5f);
    }

    @Test
    public void anUprightScreenIsFilledTubeOrNot() {
        screen(1080, 2400, 16f / 9, false, -1593.3f, 0, 2673.3f, 2400);
        screen(1080, 2400, 16f / 9, true, -1593.3f, 0, 2673.3f, 2400);
        screen(1080, 2400, 9f / 20, false, 0, 0, 1080, 2400);
    }

    @Test
    public void aWideScreenGoesAFifthBeyondJustFitting() {
        screen(2400, 1080, 16f / 9, false, 48, -108, 2352, 1188);
        screen(2400, 1080, 4f / 3, false, 336, -108, 2064, 1188);
        screen(2400, 1080, 2.4f, false, -240, -60, 2640, 1140);
    }

    @Test
    public void theWideTubeIsAFifthBiggerAndStaysWhole() {
        screen(2400, 1080, 16f / 9, true, 278.4f, 21.6f, 2121.6f, 1058.4f);
    }

    @Test
    public void readsTheShapeYouTubeGives() {
        assertEquals(4f / 3, VideoFrame.aspect("{\"width\":1920,\"height\":1440}"), 0.001f);
        assertEquals(9f / 16, VideoFrame.aspect("{\"width\":1080,\"height\":1920}"), 0.001f);
        assertEquals(VideoFrame.WIDE, VideoFrame.aspect("{}"), 0.001f);
        assertEquals(VideoFrame.WIDE, VideoFrame.aspect("Not Found"), 0.001f);
    }
}
