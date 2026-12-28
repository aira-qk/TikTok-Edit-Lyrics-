package com.tiktok.lyrics;

import org.json.JSONException;
import org.json.JSONObject;

/** The music video's screen: centred, still, and shaped like the video itself. */
final class VideoFrame {
    static final float WIDE = 16f / 9; // YouTube's player, and the guess until a video says otherwise
    static final float ZOOM = 1.2f; // on a wide view, how much bigger the screen is than it used to be

    /**
     * The screen's corners in view pixels, clockwise from the top left, for a video of this shape
     * (width over height). An upright view is filled and what doesn't fit is cut off, tube or not. On a
     * wide one the picture is ZOOM times the size that just fits, so a little of it is cut; a picture
     * tube grows as much from 0.8 of the height, and stays whole.
     */
    static float[] corners(float width, float height, float aspect, boolean tube) {
        float wide = height >= width ? Math.max(width, height * aspect)
                : tube ? Math.min(width * 0.99f, height * 0.8f * ZOOM * aspect)
                : Math.min(width, height * aspect) * ZOOM;
        float tall = wide / aspect, l = (width - wide) / 2, t = (height - tall) / 2;
        return new float[]{l, t, l + wide, t, l + wide, t + tall, l, t + tall};
    }

    /** Width over height in YouTube's oEmbed answer, or 16:9 when it gives nothing usable. */
    static float aspect(String oembed) {
        try {
            JSONObject o = new JSONObject(oembed);
            double a = o.optDouble("width", 0) / o.optDouble("height", 0);
            if (a > 0.3 && a < 4) return (float) a; // also false when there were no numbers
        } catch (JSONException e) {
            // an error page instead of an answer
        }
        return WIDE;
    }
}
