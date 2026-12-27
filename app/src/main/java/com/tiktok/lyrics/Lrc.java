package com.tiktok.lyrics;

import java.io.UnsupportedEncodingException;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The text side of .lrc files: reading one, listing its lines, writing one. No Android classes in here. */
final class Lrc {
    private static final Pattern TAG = Pattern.compile("^\\s*\\[[^\\]]*\\]"),
            STAMP = Pattern.compile("\\[\\d+:\\d+(?:[.:]\\d+)?\\]"),
            WORD = Pattern.compile("<\\d+:\\d+(?:[.:]\\d+)?>"),
            VOICE = Pattern.compile("(?i)^v\\d+\\s*:\\s*");

    /** The words of each sung line, with every stamp and tag taken off. */
    static List<String> lines(String lyrics) {
        ArrayList<String> out = new ArrayList<String>();
        for (String raw : lyrics.split("\r\n|\r|\n")) {
            String s = WORD.matcher(raw).replaceAll("").trim();
            for (Matcher m = TAG.matcher(s); m.find(); m = TAG.matcher(s)) s = s.substring(m.end()).trim();
            s = VOICE.matcher(s).replaceFirst("").replaceAll("\\s+", " ").trim();
            if (s.length() > 0) out.add(s);
        }
        return out;
    }

    static boolean timed(String text) {
        return STAMP.matcher(text).find();
    }

    /** Text with lines in it, not a picture or a song picked by mistake. */
    static boolean usable(String text) {
        return text.indexOf('\u0000') < 0 && !lines(text).isEmpty();
    }

    /**
     * What a page holds while LRCLIB is being asked. It is stamped past any song's end, so nothing of
     * it is typed: the screen stays on the intro until the words are there.
     */
    static final String SEARCHING = "[99:00.00]searching lrclib";

    /** One of the app's own stand-in lines, not a song's words. */
    static boolean placeholder(String lyrics) {
        return lyrics.equals(SEARCHING) || lyrics.startsWith("[00:00.50]") && lyrics.indexOf('\n') < 0;
    }

    /** A text file's characters, going by its byte order mark, else UTF-8. */
    static String decode(byte[] b) {
        String set = "UTF-8";
        int skip = 0;
        if (b.length >= 3 && (b[0] & 255) == 0xEF && (b[1] & 255) == 0xBB && (b[2] & 255) == 0xBF) {
            skip = 3;
        } else if (b.length >= 2 && (b[0] & 255) == 0xFF && (b[1] & 255) == 0xFE) {
            set = "UTF-16LE";
            skip = 2;
        } else if (b.length >= 2 && (b[0] & 255) == 0xFE && (b[1] & 255) == 0xFF) {
            set = "UTF-16BE";
            skip = 2;
        }
        try {
            return new String(b, skip, b.length - skip, set);
        } catch (UnsupportedEncodingException e) {
            return "";
        }
    }

    static String stamp(float seconds) {
        long ms = Math.round(Math.max(0, seconds) * 1000.0);
        return String.format(Locale.US, "[%02d:%02d.%03d]", ms / 60000, ms / 1000 % 60, ms % 1000);
    }

    /** Records when each line starts, as the user taps along. */
    static final class Taps {
        private final List<String> lines;
        private final ArrayList<String> text = new ArrayList<String>(); // rows so far, "" for a break
        private final ArrayList<Float> times = new ArrayList<Float>();
        private int next; // the line waiting for its tap

        Taps(List<String> lines) {
            this.lines = lines;
        }

        int done() {
            return next;
        }

        int total() {
            return lines.size();
        }

        /** The line 'ahead' places from the one waiting; null outside the song. */
        String line(int ahead) {
            int i = next + ahead;
            return i >= 0 && i < lines.size() ? lines.get(i) : null;
        }

        boolean tap(float at) {
            if (next >= lines.size()) return false;
            add(lines.get(next++), at);
            return true;
        }

        /** The singing stops here until the next line. */
        boolean pause(float at) {
            if (text.isEmpty() || text.get(text.size() - 1).length() == 0) return false;
            add("", at);
            return true;
        }

        private void add(String s, float at) {
            if (!times.isEmpty()) at = Math.max(at, times.get(times.size() - 1));
            text.add(s);
            times.add(Math.max(0, at));
        }

        boolean undo() {
            if (text.isEmpty()) return false;
            times.remove(times.size() - 1);
            if (text.remove(text.size() - 1).length() > 0) next--;
            return true;
        }

        void clear() {
            text.clear();
            times.clear();
            next = 0;
        }

        String build() {
            StringBuilder out = new StringBuilder();
            for (int i = 0; i < text.size(); i++)
                out.append(stamp(times.get(i))).append(text.get(i)).append('\n');
            return out.toString();
        }
    }
}
