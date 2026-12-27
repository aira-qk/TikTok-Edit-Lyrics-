package com.tiktok.lyrics;

import java.util.*;

/**
 * Wraps one sung line into code rows. Most lines keep to one row; indentation is a rare treat
 * for some of the long ones. No Android classes in here.
 */
final class Wrap {
    static final class Row {
        final StringBuilder text = new StringBuilder();
        final ArrayList<Float> times = new ArrayList<Float>();
        int from, to;              // lyric characters inside text
        int first = -1, last = -1; // lyric words on this row
    }

    // lyric widths in monospace columns
    private static final int FLAT = 26;          // up to here: always one row
    private static final int DEEP = 36;          // up to here: usually still one row
    private static final int MIN = 11, MAX = 15; // piece widths of a deep line

    /** What goes round a word sung on its own. */
    private static final String[][] CALLS = {{"", "();"}, {"self.", "();"}, {"Self::", "();"},
            {"", "!();"}, {"", "().await;"}, {"let _ = ", "();"}, {"", "()?;"}};

    static String id(String s) {
        String r = s.trim().toLowerCase(Locale.US).replaceAll("['\u2019]", "")
                .replaceAll("[^\\p{L}\\p{M}\\p{N}]+", "_").replaceAll("^_+|_+$", "");
        return r.length() == 0 ? "say" : r;
    }

    private static int columns(String s) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) n += s.charAt(i) >= 0x3040 && s.charAt(i) <= 0x9fff ? 2 : 1;
        return n;
    }

    private static int columns(List<String> w, int a, int b) {
        int n = 0;
        for (int i = a; i < b; i++) n += columns(w.get(i));
        return n;
    }

    /** First word of every piece. Widths vary so the wrapping looks hand typed. */
    private static ArrayList<Integer> breaks(List<String> w, Random r) {
        ArrayList<Integer> out = new ArrayList<Integer>();
        int width = 0, limit = 0;
        for (int i = 0; i < w.size(); i++) {
            int n = columns(w.get(i));
            if (i == 0 || width + n > limit) {
                out.add(i);
                width = 0;
                limit = MIN + r.nextInt(MAX - MIN + 1);
            }
            width += n;
        }
        int k = out.size() - 1; // no lonely short word at the end
        if (k > 0 && columns(w, out.get(k), w.size()) < 5 && columns(w, out.get(k - 1), w.size()) <= MAX + 3)
            out.remove(k);
        return out;
    }

    /** First word of the second row when a line splits into two even halves. */
    private static int middle(List<String> w) {
        int total = columns(w, 0, w.size()), best = 1;
        for (int i = 2; i < w.size(); i++)
            if (Math.abs(total - 2 * columns(w, 0, i)) < Math.abs(total - 2 * columns(w, 0, best))) best = i;
        return best;
    }

    private static String cut(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max).replaceAll("_+$", "");
    }

    /** Appends s, one time per character, never earlier than the character before it. */
    private static void type(Row row, float[] clock, String s, float at, float step) {
        float t = Math.max(at, clock[0]);
        for (int i = 0; i < s.length(); i++) {
            row.text.append(s.charAt(i));
            row.times.add(t);
            clock[0] = t;
            t += step;
        }
    }

    /** Levels 1 2 3 4 3 2 1 ..., so a very long line steps in and then back out. */
    private static String indent(int k, int step) {
        int d = k % 6;
        return "                ".substring(0, step * (d <= 3 ? d + 1 : 7 - d));
    }

    /** Types one row holding words [i0, i1): pad, lead, the words, tail. Nothing before earliest. */
    private static void row(ArrayList<Row> rows, float[] clock, List<String> w, List<Float> at,
                            int i0, int i1, float earliest, String pad, String lead, String tail) {
        Row row = new Row();
        rows.add(row);
        float begin = Math.max(clock[0], earliest);
        type(row, clock, pad, begin, 0); // auto-indent is instant
        type(row, clock, lead, begin, Math.max(0, at.get(i0) - begin) / (lead.length() + 1));
        row.from = row.text.length();
        row.first = i0;
        row.last = i1 - 1;
        for (int i = i0; i < i1; i++) {
            String s = i == i0 ? w.get(i).trim() : w.get(i);
            float next = i + 1 < w.size() ? at.get(i + 1) : at.get(i) + 0.4f;
            // a word is up well before the next is sung, so the screen doesn't trail the voice
            type(row, clock, s, at.get(i),
                    Math.min(0.03f, 0.6f * Math.max(0, next - at.get(i)) / Math.max(1, s.length())));
        }
        boolean more = i1 < w.size();
        if (more && w.get(i1).startsWith(" ")) type(row, clock, " ", clock[0], 0);
        row.to = row.text.length();
        type(row, clock, tail, more ? clock[0] : clock[0] + 0.12f, 0.012f);
    }

    /**
     * w: words, each carrying its leading space. at: when each is sung. n: statement number
     * (also the random seed, so a song wraps the same way every replay). start: first keystroke.
     */
    static ArrayList<Row> layout(List<String> w, List<Float> at, int n, float start) {
        Random r = new Random(n * 2654435761L + 7);
        ArrayList<Row> rows = new ArrayList<Row>();
        float[] clock = {start};
        if (w.size() == 1) { // a one-word line is simply called: word(); and its cousins
            Row row = new Row();
            rows.add(row);
            String name = id(w.get(0));
            String[] around = CALLS[r.nextInt(CALLS.length)];
            String lead = around[0] + (Rust.safe(name).equals(name) ? "" : "_"); // _break(), _24()
            type(row, clock, lead, start, Math.max(0, at.get(0) - start) / (lead.length() + 1));
            row.from = row.text.length();
            type(row, clock, name, at.get(0), Math.min(0.04f, 0.25f / name.length()));
            row.to = row.text.length();
            row.first = row.last = 0;
            type(row, clock, around[1], clock[0] + 0.08f, 0.012f);
            return rows;
        }
        String name = id(w.get(0) + w.get(1));
        if (name.length() > 12) name = cut(id(w.get(0)), 12);
        name = Rust.safe(name);
        String var = "line";
        int best = 2;
        for (String word : w) {
            String v = Rust.safe(id(word));
            if (v.length() > best && v.length() <= 9 && !v.equals(name)) {
                best = v.length();
                var = v;
            }
        }
        String call = name.length() <= 8 ? name : "say"; // short enough for a one-row statement
        String tag = var.length() <= 5 ? var : "line";
        int width = columns(w, 0, w.size());
        boolean keep = width <= FLAT || width <= DEEP && r.nextInt(3) > 0; // stays on its own line
        if (keep) {
            String[][] around = {
                    // the first four are short: long lines get those, so more of the line is in frame
                    {call + "(\"", "\");"}, {"return \"", "\";"}, {"log!(\"", "\");"}, {"send(\"", "\")?;"},
                    {"println!(\"", "\");"}, {"eprintln!(\"", "\");"}, {"format!(\"", "\");"},
                    {"panic!(\"", "\");"}, {"let " + tag + " = \"", "\";"},
                    {"let mut " + tag + " = \"", "\".to_string();"}, {"const HOOK: &str = \"", "\";"},
                    {"static " + tag.toUpperCase(Locale.ROOT) + ": &str = \"", "\";"},
                    {"lyrics.push(\"", "\".into());"}, {"tx.send(\"", "\")?;"},
                    {"write!(out, \"", "\")?;"}, {"assert_eq!(" + tag + ", \"", "\");"}};
            String[] open = around[r.nextInt(width > 18 ? 4 : around.length)];
            row(rows, clock, w, at, 0, w.size(), start, "", open[0], open[1]);
        } else if (width <= DEEP || r.nextInt(4) > 0) { // two statements, flush with each other
            int half = middle(w);
            String[] then = {"print!(\"{" + tag + "} ", "say(" + tag + ", \"", "shout(&" + tag + ", \"",
                    "println!(\"{" + tag + "} "};
            row(rows, clock, w, at, 0, half, start, "", "let " + tag + " = \"", "\";");
            row(rows, clock, w, at, half, w.size(), at.get(half) - 0.14f, "", then[r.nextInt(then.length)],
                    "\");");
        } else { // only now and then does a long line step in
            ArrayList<Integer> b = breaks(w, r);
            boolean chain = r.nextBoolean();
            int step = 2;
            String[][] around = { // concat! and arrays take string pieces, one to a row
                    {name + "(concat!(", "\"));"}, {"println!(\"{}\", concat!(", "\"));"},
                    {"return " + name + "(concat!(", "\"));"}, {"let " + var + " = concat!(", "\");"},
                    {"let " + var + " = [", "\"].concat();"}};
            String[] open = around[r.nextInt(around.length)];
            if (!chain) { // a staircase of string pieces under the opener
                Row head = new Row();
                rows.add(head);
                type(head, clock, open[0], start, Math.max(0, at.get(0) - start) / (open[0].length() + 1));
            }
            for (int k = 0; k < b.size(); k++) {
                int i0 = b.get(k), i1 = k + 1 < b.size() ? b.get(k + 1) : w.size();
                float soon = at.get(i0) - (k == 0 ? 0.06f : 0.14f);
                boolean end = i1 == w.size();
                if (chain) // name("...") followed by .and("...") rows that step in
                    row(rows, clock, w, at, i0, i1, k == 0 ? start : soon, k == 0 ? "" : indent(k - 1, step),
                            k == 0 ? name + "(\"" : ".and(\"", end ? "\");" : "\")");
                else
                    row(rows, clock, w, at, i0, i1, soon, indent(k, step), "\"", end ? open[1] : "\",");
            }
        }
        return rows;
    }
}
