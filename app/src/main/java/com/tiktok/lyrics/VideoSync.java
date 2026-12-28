package com.tiktok.lyrics;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * How the music video is kept with the song. A video often opens with a scene, or stops for one, that
 * the song on its own doesn't have. SponsorBlock's users mark those parts, so they can be jumped.
 */
final class VideoSync {
    private static final float SAME = 3; // seconds: lengths this close are the same recording

    /** The parts of a video that aren't the song. */
    static final class Cuts {
        static final Cuts NONE = new Cuts(new float[0][], 0);
        private final float[][] parts; // {from, to} in video seconds, in order
        private final float whole;     // the video's length when they were marked, 0 if unknown

        private Cuts(float[][] parts, float whole) {
            this.parts = parts;
            this.whole = whole;
        }

        /** Where the video should be at this moment of a song that runs for length seconds, 0 if unknown. */
        float at(float song, float length) {
            // a song as long as the whole video is the video's own sound: nothing is missing from it
            if (whole > 0 && length > 0 && Math.abs(length - whole) <= SAME) return song;
            float video = song;
            for (float[] part : parts) if (video >= part[0]) video += Math.max(0, part[1] - Math.max(part[0], 0));
            return video;
        }
    }

    /** Reads SponsorBlock's answer about one video; no cuts when it says nothing usable. */
    static Cuts cuts(String answer) {
        ArrayList<float[]> found = new ArrayList<float[]>();
        float whole = 0;
        try {
            JSONArray all = new JSONArray(answer);
            for (int i = 0; i < all.length(); i++) {
                JSONObject o = all.getJSONObject(i);
                JSONArray part = o.optJSONArray("segment");
                if (!"music_offtopic".equals(o.optString("category"))
                        || !"skip".equals(o.optString("actionType", "skip")) || part == null) continue;
                float from = (float) part.optDouble(0, -1), to = (float) part.optDouble(1, -1);
                if (from >= 0 && to > from) found.add(new float[]{from, to});
                if (whole <= 0) whole = (float) o.optDouble("videoDuration", 0);
            }
        } catch (JSONException e) {
            return Cuts.NONE; // an error page instead of a list
        }
        float[][] sorted = found.toArray(new float[0][]);
        Arrays.sort(sorted, new Comparator<float[]>() {
            public int compare(float[] a, float[] b) { return Float.compare(a[0], b[0]); }
        });
        ArrayList<float[]> apart = new ArrayList<float[]>(); // overlapping marks count once
        for (float[] part : sorted) {
            float[] last = apart.isEmpty() ? null : apart.get(apart.size() - 1);
            if (last != null && part[0] <= last[1]) last[1] = Math.max(last[1], part[1]);
            else apart.add(part);
        }
        return new Cuts(apart.toArray(new float[0][]), whole);
    }

    /** The playback speed that closes a gap; ahead is how far the video leads the song, in ms. */
    static float speed(int ahead) {
        if (Math.abs(ahead) < 60) return 1;
        return 1 - Math.max(-0.15f, Math.min(0.15f, ahead / 2000f));
    }
}
