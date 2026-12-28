package com.tiktok.lyrics;

import static org.junit.Assert.*;

import java.util.*;
import org.junit.Test;

/** TEMPORARY probe, not for committing: how often a filler block has no time to be typed. */
public class PageProbeTest {
    private static float weight(String s) {
        float n = 0;
        boolean vowel = false;
        for (char c : s.trim().toLowerCase(Locale.US).toCharArray()) {
            boolean v = "aeiouy".indexOf(c) >= 0;
            if (v && !vowel) n++;
            vowel = v;
        }
        return Math.max(1, n);
    }

    @Test
    public void report() {
        String[] lines = {"paper boats are drifting down the river", "every window glowing in the evening",
                "you were humming something I remember", "all the little streetlights coming over",
                "hold on to the morning when it finds you", "keep it close and carry it home"};
        StringBuilder out = new StringBuilder();
        for (float gap : new float[]{2.6f, 3.5f, 5f, 8f}) {
            int blocks = 0, untypable = 0;
            for (int seed = 0; seed < 20; seed++) {
                int count = 0, size = 0, fns = 0, inside = 0, between = 0, mood = -1;
                float prev = 0, keyed = 0, at = 8;
                for (int i = 0; i < 24; i++, at += gap) {
                    List<String> w = new ArrayList<String>();
                    List<Float> t = new ArrayList<Float>();
                    float syllables = 0, done = 0;
                    for (String part : lines[i % 6].split(" ")) {
                        w.add(w.isEmpty() ? part : " " + part);
                        syllables += weight(part);
                    }
                    float span = Math.max(0.2f, Math.min(gap - 0.15f, 0.4f * syllables + 0.3f));
                    for (String s : w) {
                        t.add(at + span * done / syllables);
                        done += weight(s);
                    }
                    int now = i % 6 >= 4 ? 1 : 0;
                    boolean opens = now != mood || size >= 6;
                    float t0 = t.get(0), lead = Math.max(0.15f, Math.min(0.7f, t0 - prev - 0.05f));
                    List<Wrap.Row> rows = Wrap.layout(w, t, count, t0 - lead);
                    Wrap.Row tail = rows.get(rows.size() - 1);
                    float key = rows.get(0).times.get(0);
                    if (opens) {
                        mood = now;
                        size = 0;
                        if (fns++ > 0) {
                            blocks++;
                            if (Rust.typing(Rust.item(seed, between++), keyed + 0.1f, t0 - 1.05f) == null)
                                untypable++;
                        }
                    } else if (size % 2 == 1) {
                        blocks++;
                        if (Rust.typing(Rust.body(seed, inside++), keyed + 0.1f, key - 0.05f) == null)
                            untypable++;
                    }
                    for (Wrap.Row r : rows) if (r.to > r.from) prev = r.times.get(r.to - 1);
                    keyed = tail.times.get(tail.times.size() - 1);
                    size++;
                    count++;
                }
            }
            out.append(" | line every ").append(gap).append(" s: ").append(untypable).append(" of ")
                    .append(blocks).append(" blocks had no time to be typed");
        }
        // fail(out.toString());
    }
}
