package com.tiktok.lyrics;

import static org.junit.Assert.*;

import java.util.*;
import org.junit.Test;

public class RustTest {
    private static int count(String s, char c) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) == c) n++;
        return n;
    }

    /** How many more brackets a line opens than it closes, ignoring those inside strings. */
    private static int balance(String line) {
        byte[] kinds = Rust.lex(line, 0);
        int open = 0;
        for (int i = 0; i < line.length(); i++)
            if (kinds[i] >= Rust.BRACKET && kinds[i] <= Rust.BRACKET + 2)
                open += "([{".indexOf(line.charAt(i)) >= 0 ? 1 : -1;
        return open;
    }

    /** Every block and header a song can draw on. */
    private static List<String[]> everything() {
        List<String[]> all = new ArrayList<String[]>();
        for (int k = 0; k < 200; k++) {
            all.add(Rust.preamble(k));
            all.add(Rust.body(3, k));
            all.add(Rust.item(3, k));
            all.add(new String[]{Rust.signature(3, k).replace("%n", "hook").replace("%t", "Gold"), "}"});
        }
        return all;
    }

    @Test
    public void everyRustKeywordShowsUp() {
        Set<String> seen = new HashSet<String>();
        for (String[] block : everything())
            for (String line : block) seen.addAll(Arrays.asList(line.split("[^A-Za-z0-9_]+")));
        String keywords = "as async await break const continue crate dyn else enum extern false fn for if impl "
                + "in let loop match mod move mut pub ref return self Self static struct super trait true type "
                + "unsafe use where while union macro_rules";
        for (String k : keywords.split(" ")) assertTrue("never typed: " + k, seen.contains(k));
    }

    @Test
    public void blocksCloseTheirBracketsAndFitTheScreen() {
        for (String[] block : everything()) {
            int open = 0;
            for (String line : block) {
                assertTrue(line, line.length() <= 52);
                assertFalse("comment: " + line, line.contains("//"));
                open += balance(line);
                assertTrue(line, open >= 0);
            }
            assertEquals(Arrays.toString(block), 0, open);
        }
    }

    private static void kind(String line, String part, int want) {
        assertEquals(part + " in " + line, want, Rust.lex(line, 1)[line.indexOf(part)]);
    }

    @Test
    public void coloursLikeAnEditor() {
        kind("let bpm: u16 = track.tempo();", "let", Rust.KEYWORD);
        kind("let bpm: u16 = track.tempo();", "u16", Rust.PRIMITIVE);
        kind("let bpm: u16 = track.tempo();", "tempo", Rust.FUNCTION);
        kind("if x != 0 { return; }", "if", Rust.CONTROL);
        kind("println!(\"{bpm}\");", "println", Rust.MACRO);
        kind("println!(\"{bpm}\");", "bpm", Rust.VARIABLE);
        kind("struct Player<'a> {", "Player", Rust.TYPE);
        kind("struct Player<'a> {", "'a", Rust.LIFETIME);
        kind("let key = 'C';", "'C'", Rust.STRING);
        kind("#[derive(Debug)]", "derive", Rust.ATTRIBUTE);
        kind("Mood::Chorus => gain += 0.25,", "0.25", Rust.NUMBER);
        kind("std::thread::yield_now();", "thread", Rust.MODULE);
        kind("static mut PLAYS: u64 = 0;", "PLAYS", Rust.CONSTANT);
        kind("self.lines.pop()", "lines", Rust.FIELD);
        kind("let total = ms.sum::<u64>();", "sum", Rust.FUNCTION);
        kind("pub(crate) fn hook() {", "hook", Rust.FUNCTION);
    }

    @Test
    public void bracketsChangeColourWithDepth() {
        byte[] k = Rust.lex("f(g(x))", 0);
        assertEquals(Rust.BRACKET, k[1]);
        assertEquals(Rust.BRACKET + 1, k[3]);
        assertEquals(Rust.BRACKET + 1, k[5]);
        assertEquals(Rust.BRACKET, k[6]);
        // a closing line takes the colour its block was opened in
        assertEquals(Rust.lex("if a {", 1)[5], Rust.lex("}", 1)[0]);
        assertEquals(Rust.lex("  if b {", 1)[7], Rust.lex("  }", 1)[2]);
    }

    @Test
    public void typesABlockInsideItsWindowOrNotAtAll() {
        String[] block = {"loop {", "  break;", "}"};
        float[][] at = Rust.typing(block, 2, 6);
        float last = 2;
        for (int r = 0; r < block.length; r++) {
            assertEquals(block[r].length(), at[r].length);
            for (float t : at[r]) {
                assertTrue(t >= last && t <= 6);
                last = t;
            }
        }
        assertEquals(at[1][0], at[1][1], 0); // the indent arrives with the new line
        assertNull(Rust.typing(block, 2, 2.05f));
        assertNull(Rust.typing(block, 5, 4));
    }

    @Test
    public void sungLinesStayInsideValidRust() {
        String[][] lines = {
                {"Break", " my", " heart"},
                {"While", " you", " were", " sleeping", " I", " was", " counting", " all", " the", " stars",
                        " above", " us"},
                {"Self"}, {"24"}, {"Tonight"}};
        for (String[] words : lines) {
            List<Float> at = new ArrayList<Float>();
            StringBuilder lyric = new StringBuilder();
            for (int i = 0; i < words.length; i++) {
                at.add(1 + i * 0.4f);
                lyric.append(words[i]);
            }
            String want = words.length == 1 ? Wrap.id(words[0]) : lyric.toString();
            for (int n = 0; n < 80; n++) {
                StringBuilder sung = new StringBuilder();
                int open = 0;
                for (Wrap.Row row : Wrap.layout(Arrays.asList(words), at, n, 0.5f)) {
                    String s = row.text.toString();
                    assertEquals(s, s.length(), row.times.size());
                    assertEquals(s, 0, count(s, '"') % 2);
                    assertFalse(s, s.matches(".*\\b(let|let mut|fn) (break|self|while|type|loop)\\b.*"));
                    open += balance(s);
                    sung.append(s.substring(row.from, row.to));
                }
                assertEquals(want + " #" + n, 0, open);
                assertEquals(want, sung.toString().trim().replaceAll(" +", " "));
            }
        }
    }
}
