package com.tiktok.lyrics;

import java.util.*;

/**
 * The real Rust around the lyrics, and editor colours for any line of it.
 * No Android classes in here.
 */
final class Rust {
    // kinds of text; BRACKET stands for three, picked by how deeply the pair is nested
    static final int SPACE = 0, KEYWORD = 1, CONTROL = 2, SELF = 3, BOOL = 4, PRIMITIVE = 5, TYPE = 6,
            FUNCTION = 7, MACRO = 8, NUMBER = 9, STRING = 10, LIFETIME = 11, ATTRIBUTE = 12, CONSTANT = 13,
            MODULE = 14, VARIABLE = 15, FIELD = 16, BRACKET = 17, OPERATOR = 20, PUNCT = 21;

    /** RGB by kind, after VS Code's dark theme and its bracket pair colours. */
    static final int[] COLORS = {0xD4D4D4, 0x569CD6, 0xC586C0, 0xE06C75, 0xD19A66, 0x4FC1FF, 0x4EC9B0,
            0xDCDCAA, 0xE5C07B, 0xB5CEA8, 0xCE9178, 0xFF9E64, 0xBBB529, 0xF78C6C, 0x98C379, 0x9CDCFE,
            0xC8D3F5, 0xFFD700, 0xDA70D6, 0x179FFF, 0xD4D4D4, 0x8A93A6};

    private static final Set<String> DECLARE = words("as async const crate dyn enum extern fn impl let "
            + "mod move mut pub ref static struct super trait type union unsafe use where");
    private static final Set<String> FLOW = words("await break continue else for if in loop match return while");
    private static final Set<String> PRIMITIVES = words("bool char str i8 i16 i32 i64 i128 isize "
            + "u8 u16 u32 u64 u128 usize f32 f64");
    /** No use as names either, though they are coloured as something else or not at all. */
    private static final Set<String> RESERVED = words("self Self true false abstract become box do final "
            + "gen macro override priv try typeof unsized virtual yield");

    // seconds a key, when real code is typed; quicker than FAST and a block flashes in
    private static final float FAST = 0.02f, SLOW = 0.035f;

    private static Set<String> words(String list) {
        return new HashSet<String>(Arrays.asList(list.split(" ")));
    }

    /** A name Rust accepts, for something that is named after a lyric word. */
    static String safe(String name) {
        if (DECLARE.contains(name) || FLOW.contains(name) || RESERVED.contains(name)) return name + "_";
        return name.length() > 0 && Character.isDigit(name.charAt(0)) ? "_" + name : name;
    }

    // ---- colouring ----

    private static char at(CharSequence s, int i) {
        return i >= 0 && i < s.length() ? s.charAt(i) : 0;
    }

    private static boolean word(char c) {
        return Character.isLetterOrDigit(c) || c == '_';
    }

    /** The kind of every character of one line; depth is how many brackets are open around it. */
    static byte[] lex(CharSequence s, int depth) {
        int n = s.length(), indent = 0;
        while (at(s, indent) == ' ') indent++;
        depth += indent / 2; // blocks step in two columns a level
        for (int i = indent; i < n && ")]}".indexOf(s.charAt(i)) >= 0; i++) depth++;
        byte[] out = new byte[n];
        for (int i = 0, j; i < n; i = j) {
            char c = s.charAt(i);
            j = i + 1;
            int kind = PUNCT;
            if (c == ' ') kind = SPACE;
            else if (c == '"') {
                while (j < n && s.charAt(j) != '"') j += s.charAt(j) == '\\' ? 2 : 1;
                j = Math.min(n, j + 1);
                string(s, out, i, j);
                continue;
            } else if (c == '\'') {
                if (at(s, i + 1) == '\\' || at(s, i + 2) == '\'') { // 'a' or '\n'
                    j = Math.min(n, i + (at(s, i + 1) == '\\' ? 4 : 3));
                    kind = STRING;
                } else { // a lifetime or a loop label: 'a, 'static, 'verse
                    while (word(at(s, j))) j++;
                    kind = LIFETIME;
                }
            } else if (c == '#' && (at(s, j) == '[' || at(s, j) == '!' && at(s, j + 1) == '[')) {
                for (int open = 0; j < n; j++) {
                    char d = s.charAt(j);
                    if (d == '[') open++;
                    else if (d == ']' && --open == 0) { j++; break; }
                }
                boolean quoted = false;
                for (int k = i; k < j; k++) {
                    boolean mark = s.charAt(k) == '"';
                    out[k] = (byte) (quoted || mark ? STRING : ATTRIBUTE);
                    if (mark) quoted = !quoted;
                }
                continue;
            } else if (Character.isDigit(c)) {
                while (word(at(s, j)) || at(s, j) == '.' && Character.isDigit(at(s, j + 1))) j++;
                kind = NUMBER;
            } else if (word(c)) {
                while (word(at(s, j))) j++;
                kind = name(s, i, j);
                if (kind == MACRO) j++; // the ! belongs to the name
            } else if (c == '(' || c == '[' || c == '{') {
                kind = BRACKET + Math.floorMod(depth++, 3);
            } else if (c == ')' || c == ']' || c == '}') {
                kind = BRACKET + Math.floorMod(--depth, 3);
            } else if ("=+-*/%&|^!<>?@".indexOf(c) >= 0
                    || c == '.' && (at(s, j) == '.' || at(s, i - 1) == '.')) {
                kind = OPERATOR;
            }
            for (int k = i; k < j; k++) out[k] = (byte) kind;
        }
        return out;
    }

    private static int name(CharSequence s, int i, int j) {
        String w = s.subSequence(i, j).toString();
        if (at(s, j) == '!' && at(s, j + 1) != '=') return MACRO;
        if (FLOW.contains(w)) return CONTROL;
        if (DECLARE.contains(w)) return KEYWORD;
        if (w.equals("self") || w.equals("Self")) return SELF;
        if (w.equals("true") || w.equals("false")) return BOOL;
        if (PRIMITIVES.contains(w)) return PRIMITIVE;
        if (i >= 3 && s.subSequence(i - 3, i).toString().equals("fn ")) return FUNCTION;
        if (w.length() > 1 && w.equals(w.toUpperCase(Locale.ROOT)) && !w.equals(w.toLowerCase(Locale.ROOT)))
            return CONSTANT;
        if (Character.isUpperCase(w.charAt(0))) return TYPE;
        boolean path = at(s, j) == ':' && at(s, j + 1) == ':';
        if (at(s, j) == '(' || path && at(s, j + 2) == '<') return FUNCTION; // also sum::<u64>()
        if (path) return MODULE;
        return at(s, i - 1) == '.' && at(s, i - 2) != '.' ? FIELD : VARIABLE;
    }

    /** A string literal; the {name} and {:?} holes in it are coloured like what they print. */
    private static void string(CharSequence s, byte[] out, int i, int j) {
        boolean hole = false;
        for (int k = i; k < j; k++) {
            if (s.charAt(k) == '{') hole = true;
            out[k] = (byte) (hole ? VARIABLE : STRING);
            if (s.charAt(k) == '}') hole = false;
        }
    }

    // ---- the code itself ----

    /** Top of the file, written while the intro plays. */
    private static final String[][] PREAMBLES = {
            {"#![allow(dead_code)]", "use std::collections::VecDeque;", "use std::sync::{Arc, Mutex};", "",
                    "pub const BPM: u16 = 128;", "static mut PLAYS: u64 = 0;", "",
                    "enum Mood { Verse, Chorus, Bridge }"},
            {"extern crate serde;", "use serde::{Deserialize, Serialize};", "", "mod audio;",
                    "use crate::audio::Mixer as Deck;", "", "type Lyrics<'a> = Vec<&'a str>;"},
            {"use std::{fmt, rc::Rc};", "use std::future::Future;", "", "const MAX_GAIN: f32 = 11.0;", "",
                    "pub trait Sing: Send + Sync {", "  fn sing(&self) -> bool { true }", "}"},
    };

    /** Statements typed inside a fn, between sung lines. */
    private static final String[][] BODIES = {
            {"let mut queue = VecDeque::with_capacity(8);"},
            {"let bpm: u16 = track.tempo().unwrap_or(BPM);"},
            {"if let Some(next) = queue.pop_front() {", "  deck.load(&next)?;", "}"},
            {"while let Ok(beat) = rx.recv() {", "  mixer.tick(beat as f32);", "}"},
            {"match mood {", "  Mood::Chorus => gain += 0.25,", "  Mood::Bridge if bpm > 90 => fade(),",
                    "  _ => {}", "}"},
            {"for (i, s) in buf.iter_mut().enumerate() {", "  *s = wave(i) * MAX_GAIN;", "}"},
            {"loop {", "  if !deck.is_playing() { break; }", "  std::thread::yield_now();", "}"},
            {"let drum: Box<dyn Beat> = Box::new(Kick);"},
            {"let plays = Arc::new(Mutex::new(0_u64));"},
            {"std::thread::spawn(move || tx.send(bpm));"},
            {"let hooks: Vec<_> = words", "  .iter()", "  .filter(|w| w.len() > 3)", "  .collect();"},
            {"unsafe { PLAYS += 1; }"},
            {"let chorus = &lines[4..=7];", "assert!(chorus.len() == 4, \"short\");"},
            {"println!(\"bpm = {bpm:>3}, live = {}\", true);"},
            {"let Some(key) = song.key() else {", "  return None;", "};"},
            {"let ref mut vibe = state.vibe;"},
            {"let ms = beats.iter().map(|&b| b as u64);", "let total = ms.sum::<u64>();"},
            {"'verse: for line in &lyrics {", "  if line.is_empty() { continue 'verse; }", "  deck.cue(line);",
                    "}"},
            {"let task = async move { fetch(id).await };"},
            {"let body = client.get(url).send().await?;"},
            {"let key: char = 'C';", "let sharp = matches!(key, 'C' | 'F');"},
            {"let tone = match n {", "  0..=9 => \"low\",", "  _ => \"high\",", "};"},
            {"if let v @ 100.. = score {", "  flex(v);", "}"},
            {"let gain = (vol as f32).clamp(0.0, MAX_GAIN);"},
            {"let mut seen = HashMap::<&str, u32>::new();", "*seen.entry(word).or_insert(0) += 1;"},
            {"let muted = false;", "let loud = volume > 0.8 && !muted;"},
            {"let (left, right) = samples.split_at(mid);"},
            {"if let Err(err) = deck.sync() {", "  eprintln!(\"warning: {err:?}\");", "}"},
            {"let mut buf = vec![0.0_f32; 1024];", "dbg!(buf.len());"},
            {"let n = u8::try_from(len).map_err(Error::from)?;"},
            {"let fx = |x: f64| -> f64 { x.sin() * 0.5 };"},
            {"let cur = unsafe { *ptr.add(1) };"},
            {"mixer.set(Self::DEFAULT, super::MASTER);"},
            {"static HITS: AtomicUsize = AtomicUsize::new(0);", "HITS.fetch_add(1, Ordering::Relaxed);"},
    };

    /** Whole items typed between two fns. */
    private static final String[][] ITEMS = {
            {"struct Player<'a> {", "  queue: VecDeque<&'a str>,", "  volume: f32,", "}"},
            {"impl Default for Player<'_> {", "  fn default() -> Self {",
                    "    Self { queue: VecDeque::new(), volume: 0.8 }", "  }", "}"},
            {"pub trait Beat: Send {", "  fn hit(&self) -> f32;", "}"},
            {"impl<T> Sing for T", "where", "  T: Beat,", "{", "  fn sing(&self) -> bool { self.hit() > 0.0 }",
                    "}"},
            {"macro_rules! hum {", "  ($n:expr) => { println!(\"{}\", $n) };", "}"},
            {"union Sample { int: i16, raw: u16 }"},
            {"extern \"C\" {", "  fn abs(x: i32) -> i32;", "}"},
            {"#[cfg(test)]", "mod tests {", "  use super::*;", "  #[test]",
                    "  fn on_beat() { assert_eq!(BPM, 128); }", "}"},
            {"#[derive(Debug, Clone, PartialEq)]", "enum SongError {", "  NotFound,", "  Silent { secs: u32 },",
                    "}"},
            {"pub(crate) async fn fetch(id: u32) {", "  let url = format!(\"/lyrics/{id}\");",
                    "  http::get(&url).await.ok();", "}"},
            {"type Result<T> = std::result::Result<T, SongError>;"},
            {"impl Iterator for Verse {", "  type Item = &'static str;",
                    "  fn next(&mut self) -> Option<Self::Item> {", "    self.lines.pop()", "  }", "}"},
            {"#[repr(C)]", "pub struct Frame { left: i16, right: i16 }"},
            {"impl fmt::Display for Mood {", "  fn fmt(&self, f: &mut Formatter) -> fmt::Result {",
                    "    write!(f, \"{self:?}\")", "  }", "}"},
    };

    /** How a fn block opens: %n is its name, %t its return type. */
    private static final String[] SIGNATURES = {
            "fn %n() -> %t {",
            "pub fn %n(&mut self) -> %t {",
            "async fn %n() -> %t {",
            "unsafe fn %n() -> %t {",
            "pub fn %n<'a>(s: &'a str) -> %t {",
            "const fn %n() -> %t {",
            "pub(crate) fn %n(&self) -> %t {",
            "pub async fn %n() -> %t {",
    };

    static String[] preamble(int seed) {
        return PREAMBLES[Math.floorMod(seed, PREAMBLES.length)];
    }

    /** The k-th pick of a song. 101 is prime, so all of a list is used before any comes round again. */
    private static int pick(int seed, int k, int size) {
        return (Math.floorMod(seed, size) + k * 101) % size;
    }

    static String[] body(int seed, int k) {
        return BODIES[pick(seed, k, BODIES.length)];
    }

    static String[] item(int seed, int k) {
        return ITEMS[pick(seed, k, ITEMS.length)];
    }

    static String signature(int seed, int k) {
        return SIGNATURES[pick(seed, k, SIGNATURES.length)];
    }

    // ---- typing it ----

    private static int keys(String[] block) {
        int n = 0;
        for (String s : block) n += s.trim().length() + 2; // two for Enter
        return n;
    }

    /** How long a block takes at an easy pace. */
    static float slowest(String[] block) {
        return keys(block) * SLOW;
    }

    /**
     * When each key of a block lands, the last one just before end. null when the time since
     * 'from' is too short for any typist: the block is then simply there.
     */
    static float[][] typing(String[] block, float from, float end) {
        int keys = keys(block);
        float step = Math.min(SLOW, (end - from) / keys);
        if (step < FAST) return null;
        float[][] at = new float[block.length][];
        float clock = end - step * keys;
        for (int row = 0; row < block.length; row++) {
            String s = block[row];
            at[row] = new float[s.length()];
            int indent = 0;
            while (indent < s.length() && s.charAt(indent) == ' ') indent++;
            for (int i = 0; i < s.length(); i++) {
                if (i >= indent) clock += step; // the editor indents by itself
                at[row][i] = clock;
            }
            clock += 2 * step;
        }
        return at;
    }
}
