package com.tiktok.lyrics;

import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Finds a song's music video with YouTube's own search, which needs the user's free API key and
 * allows 100 searches a day. Only videos that may play inside other apps are asked for.
 */
final class YouTubeSearch {
    private static final String API = "https://www.googleapis.com/youtube/v3/";
    // words for some other take on the song, unless the song's own name has them
    private static final String[] OTHER = {"cover", "karaoke", "instrumental", "reaction", "remix", "live",
            "slowed", "reverb", "sped up", "nightcore", "8d", "teaser", "trailer"};
    private static final Pattern TIME = Pattern.compile("PT(?:(\\d+)H)?(?:(\\d+)M)?(?:(\\d+)S)?");

    /** One search result. */
    static final class Video {
        final String id, name, channel;
        float seconds; // 0 if unknown

        Video(String id, String name, String channel, float seconds) {
            this.id = id;
            this.name = name;
            this.channel = channel;
            this.seconds = seconds;
        }
    }

    /** The song's video, or null when the search has none. Throws when YouTube could not be asked. */
    static String find(String title, String artist, float seconds, String key) throws Exception {
        String[] ask = Match.guesses(title, artist).get(0);
        for (String[] g : Match.guesses(title, artist)) // a title may carry the singer itself
            if (Match.lead(ask[1]).length() == 0) ask = g;
        String q = URLEncoder.encode((Match.artist(ask[1]) + " " + Match.bare(ask[0])).trim(), "UTF-8");
        String with = "&key=" + URLEncoder.encode(key, "UTF-8");
        List<Video> found = results(read(API + "search?part=snippet&type=video&videoEmbeddable=true"
                + "&videoSyndicated=true&maxResults=10&q=" + q + with));
        if (found.isEmpty()) return null;
        StringBuilder ids = new StringBuilder();
        for (Video v : found) ids.append(ids.length() > 0 ? "," : "").append(v.id);
        // the lengths take a second call, which hardly counts against the daily allowance
        lengths(found, read(API + "videos?part=contentDetails&id=" + ids + with));
        return pick(found, title, artist, seconds);
    }

    private static String read(String url) throws Exception {
        return new String(Stylist.get(url), "UTF-8");
    }

    private static List<Video> results(String answer) throws JSONException {
        ArrayList<Video> out = new ArrayList<Video>();
        JSONArray items = new JSONObject(answer).optJSONArray("items");
        for (int i = 0; items != null && i < items.length(); i++) {
            JSONObject o = items.getJSONObject(i), id = o.optJSONObject("id"), s = o.optJSONObject("snippet");
            if (id == null || s == null || id.optString("videoId").length() == 0) continue;
            out.add(new Video(id.optString("videoId"), plain(s.optString("title")),
                    plain(s.optString("channelTitle")), 0));
        }
        return out;
    }

    private static void lengths(List<Video> found, String answer) throws JSONException {
        JSONArray items = new JSONObject(answer).optJSONArray("items");
        for (int i = 0; items != null && i < items.length(); i++) {
            JSONObject o = items.getJSONObject(i), d = o.optJSONObject("contentDetails");
            for (Video v : found)
                if (d != null && v.id.equals(o.optString("id"))) v.seconds = duration(d.optString("duration"));
        }
    }

    /** Seconds in a length such as "PT4M29S", 0 if it isn't one. */
    static float duration(String iso) {
        Matcher m = TIME.matcher(iso);
        if (!m.matches()) return 0;
        float all = 0;
        for (int i = 1; i <= 3; i++) all = all * 60 + (m.group(i) == null ? 0 : Integer.parseInt(m.group(i)));
        return all;
    }

    private static String plain(String s) {
        return s.replace("&#39;", "'").replace("&quot;", "\"").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&amp;", "&");
    }

    /** The result that is most likely this song's music video, or null. */
    static String pick(List<Video> found, String title, String artist, float seconds) {
        String best = null;
        double top = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < found.size(); i++) {
            Video v = found.get(i);
            for (String[] g : Match.guesses(title, artist)) {
                double score = score(v, g[0], g[1], seconds) - i; // YouTube's order breaks near ties
                if (score > top) {
                    top = score;
                    best = v.id;
                }
            }
        }
        return best;
    }

    private static double score(Video v, String title, String artist, float seconds) {
        String name = Match.key(v.name), channel = Match.key(v.channel), by = Match.key(Match.lead(artist));
        if (!name.contains(Match.key(Match.bare(title)))) return Double.NEGATIVE_INFINITY;
        if (by.length() > 0 && !name.contains(by) && !channel.contains(by)) return Double.NEGATIVE_INFINITY;
        String said = v.name.toLowerCase(Locale.ROOT), song = (title + " " + artist).toLowerCase(Locale.ROOT);
        for (String word : OTHER) if (has(said, word) && !has(song, word)) return Double.NEGATIVE_INFINITY;
        double score = 0;
        if (v.seconds > 0 && seconds > 0) {
            double over = v.seconds - seconds; // videos often add an intro, but never lose much of the song
            if (over < -30 || over > 120) return Double.NEGATIVE_INFINITY;
            score -= Math.abs(over) / 3;
        }
        if (has(said, "official video") || has(said, "official music video") || has(said, "mv")
                || has(said, "m/v")) score += 30;
        else if (has(said, "official")) score += 10;
        if (has(said, "lyrics") || has(said, "lyric")) score -= 20;
        if (has(said, "audio") || has(said, "visualizer")) score -= 25;
        if (by.length() > 0 && channel.contains(by)) score += 10;
        return score;
    }

    private static boolean has(String text, String word) {
        return Pattern.compile("(?<![\\p{L}\\p{N}])" + Pattern.quote(word) + "(?![\\p{L}\\p{N}])")
                .matcher(text).find();
    }
}
