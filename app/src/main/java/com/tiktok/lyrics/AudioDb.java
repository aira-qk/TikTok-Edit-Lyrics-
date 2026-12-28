package com.tiktok.lyrics;

import java.net.URLEncoder;
import java.util.HashSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Looks a song's music video up on theaudiodb.com, which lists YouTube links and needs no account. */
final class AudioDb {
    // the site's public key, good for 30 requests a minute
    private static final String SEARCH = "https://www.theaudiodb.com/api/v1/json/123/searchtrack.php?s=";
    private static final Pattern ID = Pattern.compile("(?:youtu\\.be/|[?&]v=|/embed/|/shorts/)([A-Za-z0-9_-]{11})");

    /** The video id in a YouTube link, or null. */
    static String videoId(String link) {
        Matcher m = ID.matcher(link);
        return m.find() ? m.group(1) : null;
    }

    /** The video of the first record in an answer that is this song, or null. */
    static String pick(String answer, String title, String artist, float seconds) throws JSONException {
        JSONArray tracks = new JSONObject(answer).optJSONArray("track"); // null when nothing is listed
        for (int i = 0; tracks != null && i < tracks.length(); i++) {
            JSONObject o = tracks.getJSONObject(i);
            String id = videoId(o.optString("strMusicVid"));
            if (id != null && Match.score(title, artist, seconds, o.optString("strTrack"),
                    o.optString("strArtist"), o.optDouble("intDuration", 0) / 1000, 0) > Double.NEGATIVE_INFINITY)
                return id;
        }
        return null;
    }

    /** The song's video, or null when none is listed. Throws when the site could not be asked. */
    static String find(String title, String artist, float seconds) throws Exception {
        HashSet<String> asked = new HashSet<String>();
        for (String[] g : Match.guesses(title, artist)) {
            // the whole name first: "Ben&Ben" is one band, though it reads like two singers
            for (String by : new String[]{Match.artist(g[1]), Match.lead(g[1])}) {
                if (by.length() == 0) continue; // the search needs a singer
                String query = URLEncoder.encode(by, "UTF-8") + "&t="
                        + URLEncoder.encode(Match.bare(g[0]), "UTF-8");
                if (!asked.add(query)) continue;
                String id = pick(new String(Stylist.get(SEARCH + query), "UTF-8"), g[0], g[1], seconds);
                if (id != null) return id;
            }
        }
        return null;
    }
}
