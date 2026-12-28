package com.tiktok.lyrics;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.*;
import android.media.MediaMetadataRetriever;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.SystemClock;
import android.provider.OpenableColumns;
import android.view.View;
import java.io.*;
import java.util.*;

public class LyricView extends View {
    static class Line {
        int row, stmt = -1;
        String chip = "", type = "", fn = "", note; // note: an attribute row like #[verse(1)]
        boolean header, close;
        boolean extra;     // real code around the lyric, no part of the song
        float pad = 2 * CW; // how far the row is indented
        String sig = "fn %n() -> %t {"; // how a header row is written
        byte[] kinds;      // what each character of text is, for its colour
        boolean song, opens, last = true; // from a song / in the first statement of a fn / last row of its statement
        int mood; // 0 verse, 1 chorus, 2 bridge, 3 build-up, 4 outro
        StringBuilder text = new StringBuilder();
        ArrayList<Float> times = new ArrayList<Float>();
        ArrayList<Boolean> hl = new ArrayList<Boolean>();
        float start = -1, end, popA, popB;
        float sa, sb; // the whole statement is being typed between these
        float quiet;  // when the voice is done with this statement
        float bright = -1, focus; // brightness and blur on screen now, gliding to what they should be
        int from, to; // where the lyric sits in text
        String[] pop;
        int count(float t) {
            int n = 0;
            while (n < times.size() && times.get(n) <= t) n++;
            return n;
        }
    }

    static final float CW = 24, RH = 72, X = 120;
    final ArrayList<Line> rows = new ArrayList<Line>(), typed = new ArrayList<Line>();
    final ArrayList<String> term = new ArrayList<String>();
    String file = "", handle = "", credits = "";
    float length = 37.5f;
    final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG | Paint.LINEAR_TEXT_FLAG);
    private final TextCache cache;
    private Shader vignette;
    // seconds the drawn time runs ahead: a frame is seen a moment after it is drawn
    private static final float LEAD = 0.03f, TURN_MS = 600;
    private static final float[] BLUR = {0, 1.6f, 3}; // by how long ago a row was sung
    private final SongClock clock = new SongClock();
    private float held = -1;  // where the old page stands still while the next file loads
    private long heldAt;
    private Bitmap ghost;     // the last picture of a replaced page, dissolving over the new one
    private long ghostFrom;   // when it began to dissolve, 0 until a frame has shown it
    private final Paint veil = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final RectF whole = new RectF();
    private String pageName = "", pageLyrics = "";
    private boolean pageLive, painted, unfelt = true;
    private float drawn;      // the song time of the last frame
    private final Matrix page = new Matrix(); // the camera's view of the plane the code lies on
    boolean hud; // frame rate meter
    boolean clean; // effects off: pure black without particles or flashes; bloom, scanlines and colours stay
    boolean letters; // lyrics are typed a letter at a time, following the word being sung
    private long lastFrame;
    private float frameSum, worst, scrubAt = -1;
    private int frames;
    private String meter = "measuring...";
    private boolean scrubbing;
    MediaPlayer player;
    Runnable sounding; // the file player has just started
    long base = SystemClock.uptimeMillis();
    float pausedAt = -1, offset;
    private String tuned; // the song the offset is saved under; null when it isn't saved
    android.media.session.PlaybackState state; // set while following another app
    final Rig rig = new Rig();
    final Ear ear; // hears the sound the lights move to
    private String styledFor; // the genre rig.style was picked for
    private boolean toldDeaf;
    boolean immersive = true; // the song's feeling drives the camera and light
    boolean wordCam; // the camera also leans gently toward the word or phrase being sung
    MusicVideo video; // the song's music video, which plays behind the page
    // how much the background covers a music video: higher keeps the video fainter
    private static final int VEIL = 0xA6;
    private float band; // the current-row highlight, gliding after the row
    private final float[] panel = new float[8]; // the video screen's corners, in view pixels
    private final android.graphics.Path around = new android.graphics.Path();
    boolean crt; // the video is shown on the face of a picture tube
    private final Matrix tube = new Matrix(); // puts a -1..1 square on the video's screen
    private final android.graphics.Path face = new android.graphics.Path();
    boolean card = true; // a see-through dark panel under the code, so the words stand out
    private static final int CARD = 0x66000000; // its colour: a higher first pair is darker
    private static final float CARD_LEFT = 28, CARD_MARGIN = 44; // its near edge, and the room past the longest row
    private float cardRight = -1, cardBottom; // its far edges, gliding; negative: place it at once
    Gear gear; // shows the progress as a ring
    private int feeling;
    private String feltGenre;
    MediaPlayer.OnCompletionListener done;
    int loads;
    int chosen = -1;   // the load whose lyrics were picked by hand
    boolean searching; // the current file's lyrics are still being looked up
    Song song;         // what the page was written from, null while it shows the opening script
    final Mine mine;   // lyrics the user imported or tapped out
    private static final int LYRICS_WAIT_MS = 4000;

    /** Told when a picked file has been read, so the screen can be dressed for it. */
    interface Opened {
        void song(Song song);
    }

    Opened opened;
    private static final float FADE_MS = 900;
    private Look look = Look.classic(0); // what the colours are fading to
    private final int[] fadeFrom = Look.classic(0).colors;
    private long fadeStart;

    /** Crossfades to another look; its effect takes over at once. */
    void wear(Look next) {
        System.arraycopy(Rig.THEME, 0, fadeFrom, 0, Look.SLOTS);
        look = next;
        fadeStart = SystemClock.uptimeMillis();
        rig.effect = next.effect;
        rig.punch = next.punch();
        invalidate();
    }

    /** Moves Rig.THEME along the crossfade; true while it is still moving. */
    private boolean fade() {
        float k = smooth((SystemClock.uptimeMillis() - fadeStart) / FADE_MS);
        for (int i = 0; i < Look.SLOTS; i++) Rig.THEME[i] = mix(fadeFrom[i], look.colors[i], k);
        return k < 1;
    }

    /** Between the background and the dim text colour, for the quieter parts of the page. */
    private static int shade(float k) {
        return mix(Rig.THEME[Look.BACK], Rig.THEME[Look.DIM], k);
    }

    void stop() {
        if (pausedAt < 0) toggle();
        pausedAt = 0;
        if (player != null) player.seekTo(0);
        invalidate();
    }

    public LyricView(Context c) {
        super(c);
        ear = new Ear(c);
        Typeface face = Typeface.MONOSPACE;
        try { face = Typeface.createFromAsset(c.getAssets(), "font.ttf"); } catch (Exception e) { }
        p.setTypeface(Typeface.create(face, Typeface.BOLD));
        cache = new TextCache(p.getTypeface());
        mine = new Mine(new File(c.getFilesDir(), "mine"));
        load(c);
    }

    public LyricView(Context c, android.util.AttributeSet a) { this(c); pausedAt = 14; } // TEMP-PREVIEW

    @Override
    protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        vignette = new RadialGradient(w * 0.5f, h * 0.55f, Math.max(1, Math.max(w, h) * 0.6f),
                new int[]{0, 0x22000000, 0xEE000000}, new float[]{0, 0.45f, 1}, Shader.TileMode.CLAMP);
        ghost = null; // it was drawn for the other shape of the screen
    }

    /** Bottom strip: -2 if the touch is elsewhere, -1 while dragging, else the chosen fraction. */
    float scrub(android.view.MotionEvent e) {
        int a = e.getActionMasked();
        // a hidden bar takes no touches, like the hidden gear: the first tap only brings both back
        if (a == android.view.MotionEvent.ACTION_DOWN)
            scrubbing = e.getY() > getHeight() * 0.92f && (gear == null || gear.getVisibility() == VISIBLE);
        if (!scrubbing) return -2;
        float f = clamp((e.getX() - 24) / (getWidth() - 48));
        boolean up = a == android.view.MotionEvent.ACTION_UP;
        scrubAt = up || a == android.view.MotionEvent.ACTION_CANCEL ? -1 : f;
        invalidate();
        return up ? f : -1;
    }

    void seek(float s) {
        held = -1;
        if (player != null) player.seekTo((int) (s * 1000));
        if (pausedAt >= 0) pausedAt = s;
        else base = SystemClock.uptimeMillis() - (long) (s * 1000);
        invalidate();
    }

    void load(Context c) {
        ArrayList<String[]> chunks = new ArrayList<String[]>();
        Line cur = null, head = null;
        real(Rust.preamble(0), new Line(), 0, 0, 0, true, false); // the demo opens on a file in progress
        add(new Line());
        try {
            BufferedReader r = new BufferedReader(new InputStreamReader(c.getAssets().open("script.txt"), "UTF-8"));
            for (String s; (s = r.readLine()) != null; ) {
                int sp = s.indexOf(' ');
                if (s.startsWith("#") || sp < 0) continue;
                String k = s.substring(0, sp), v = s.substring(sp + 1);
                if (k.equals("file")) file = v;
                else if (k.equals("handle")) handle = v;
                else if (k.equals("credits")) credits = v;
                else if (k.equals("length")) length = Float.parseFloat(v.trim());
                else if (k.equals("term")) term.add(v);
                else if (k.equals("fn")) {
                    finish(cur, chunks);
                    cur = null;
                    if (head != null) { closer(head); add(new Line()); }
                    String[] a = v.trim().split(" ");
                    head = new Line();
                    head.header = true;
                    head.mood = a[0].equals("gold") ? 1 : 0;
                    head.fn = a[1];
                    head.type = a[2];
                    add(head);
                } else if (k.equals("line")) {
                    finish(cur, chunks);
                    cur = new Line();
                    cur.chip = v;
                    cur.mood = head.mood;
                    cur.fn = head.fn;
                    add(cur);
                    typed.add(cur);
                } else if (k.equals("popup")) {
                    String[] a = v.split(" ", 3);
                    cur.popA = Float.parseFloat(a[0]);
                    cur.popB = Float.parseFloat(a[1]);
                    cur.pop = a[2].split("\\|");
                } else chunks.add(new String[]{k, v});
            }
            r.close();
            finish(cur, chunks);
            closer(head);
        } catch (Exception e) {
            throw new RuntimeException("Check assets/script.txt: " + e);
        }
        for (int i = 0; i < typed.size(); i++) {
            Line l = typed.get(i);
            l.stmt = i;
            l.sa = l.start;
            l.sb = l.end;
            l.quiet = l.end + 1.2f; // script.txt has no end times, so allow for a held last word
            l.opens = i == 0 || !typed.get(i - 1).fn.equals(l.fn);
        }
        for (Line l : rows) {
            if (!l.header) continue;
            for (Line t : typed) if (t.fn.equals(l.fn)) { l.start = t.start - 0.3f; break; }
        }
    }

    void add(Line l) {
        l.row = rows.size();
        rows.add(l);
    }

    void closer(Line head) {
        Line l = new Line();
        l.close = true;
        l.mood = head.mood;
        l.fn = head.fn;
        l.start = typed.get(typed.size() - 1).end;
        add(l);
    }

    /**
     * Real code around the lyric, taking its mood, fn and statement from like. The cursor types it
     * so that it ends at 'end'. Without time for that it is left out, so that rows never pop into a
     * running song; only the 'opening' block may simply be there from the start. True if written.
     */
    boolean real(String[] block, Line like, float pad, float from, float end, boolean opening, boolean follow) {
        float[][] at = Rust.typing(block, from, end);
        if (at == null && !opening) return false;
        for (int r = 0; r < block.length; r++) {
            Line l = new Line();
            if (block[r].length() > 0) {
                l.extra = true;
                l.last = false;
                l.mood = like.mood;
                l.fn = like.fn;
                l.stmt = like.stmt;
                l.sa = l.sb = l.quiet = like.sa;
                l.pad = pad;
                l.text.append(block[r]);
                for (int i = 0; i < block[r].length(); i++) {
                    l.times.add(at == null ? 0 : at[r][i]);
                    l.hl.add(false);
                }
                l.start = l.times.get(0);
                l.end = l.times.get(l.times.size() - 1);
                if (follow && at != null) typed.add(l); // the camera goes where the typing is
            }
            add(l);
        }
        return true;
    }

    void finish(Line l, ArrayList<String[]> chunks) {
        if (l == null) return;
        boolean mark = false;
        for (int i = 0; i < chunks.size(); i++) {
            float t = Float.parseFloat(chunks.get(i)[0]);
            String s = chunks.get(i)[1];
            float next = i + 1 < chunks.size() ? Float.parseFloat(chunks.get(i + 1)[0]) : t + 1;
            float step = Math.min(0.07f, (next - t) / Math.max(1, s.length()));
            for (char ch : s.toCharArray()) {
                if (ch == '^') { mark = !mark; continue; }
                l.text.append(ch);
                l.times.add(t);
                l.hl.add(mark);
                t += step;
            }
        }
        l.start = l.times.get(0);
        l.end = l.times.get(l.times.size() - 1);
        chunks.clear();
    }

    /** Where the song is, in seconds. */
    float now() {
        long ms = SystemClock.elapsedRealtime();
        if (state != null) {
            boolean playing = state.getState() == android.media.session.PlaybackState.STATE_PLAYING;
            float pos = state.getPosition() / 1000f;
            if (playing) pos += (ms - state.getLastPositionUpdateTime()) * state.getPlaybackSpeed() / 1000f;
            return clock.read(pos, ms, state.getPlaybackSpeed(), playing);
        }
        if (held >= 0) return held;
        if (pausedAt >= 0) return pausedAt;
        if (player != null)
            return clock.read(player.getCurrentPosition() / 1000f, ms, 1, player.isPlaying());
        return (SystemClock.uptimeMillis() - base) / 1000f % (length + 1);
    }

    void toggle() {
        if (pausedAt < 0) {
            pausedAt = now();
            if (player != null) player.pause();
        } else {
            base = SystemClock.uptimeMillis() - (long) (pausedAt * 1000);
            pausedAt = -1;
            if (player != null) { player.start(); if (sounding != null) sounding.run(); }
        }
        invalidate();
    }

    void restart() {
        held = -1;
        base = SystemClock.uptimeMillis();
        pausedAt = -1;
        if (player != null) { player.seekTo(0); player.start(); if (sounding != null) sounding.run(); }
        invalidate();
    }

    /** Brings back the sync nudge saved for this song; one never nudged starts at zero. */
    void tune(String artist, String title) {
        // "track" stands in for a file with nothing to name it by
        tuned = title.equals("track") ? null : Match.cacheKey(artist, title);
        offset = tuned == null ? 0 : offsets().getFloat(tuned, 0);
    }

    /** Between songs: no nudge, and nothing to save one under. */
    void untune() {
        tuned = null;
        offset = 0;
    }

    /** Moves the lyrics against the sound and remembers it for this song. */
    void nudge(float by) {
        offset = Math.round((offset + by) * 10) / 10f; // whole tenths, so it returns to exactly zero
        if (tuned != null) offsets().edit().putFloat(tuned, offset).apply();
    }

    /** New timings are absolute, so a nudge made for the old ones goes. */
    void resync() {
        offset = 0;
        if (tuned != null) offsets().edit().remove(tuned).apply();
    }

    private SharedPreferences offsets() {
        return getContext().getSharedPreferences("offsets", Context.MODE_PRIVATE);
    }

    void audio(final Uri uri) {
        // the old page stops where it is: without the player its clock would jump somewhere else
        float here = now() + offset;
        release();
        untune();
        if (held < 0) heldAt = SystemClock.uptimeMillis();
        held = Math.max(0, here);
        invalidate();
        final int ticket = ++loads;
        new Thread(new Runnable() {
            public void run() {
                try {
                    final File copy = new File(getContext().getCacheDir(), "track" + ticket % 4);
                    InputStream in = getContext().getContentResolver().openInputStream(uri);
                    OutputStream out = new FileOutputStream(copy);
                    byte[] buf = new byte[65536];
                    for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
                    in.close();
                    out.close();
                    final Song song = Song.read(copy);
                    if (song.title.equals("track")) { // untagged: go by the file name
                        String[] guess = Match.fromFileName(fileName(uri));
                        if (guess[0].length() > 0) song.title = guess[0];
                        if (guess[1].length() > 0 && song.artist.equals("unknown artist")) song.artist = guess[1];
                    }
                    post(new Runnable() {
                        public void run() {
                            if (ticket != loads) return;
                            if (opened != null) opened.song(song);
                            prepare(ticket, copy, song);
                        }
                    });
                } catch (Exception e) {
                    final String why = "Couldn't open that file: " + e.getMessage();
                    post(new Runnable() {
                        public void run() {
                            if (ticket == loads) giveUp();
                            say(why);
                        }
                    });
                }
            }
        }).start();
    }

    /** Nothing is loading any more: the clock goes back to whatever is playing. */
    void unhold() {
        held = -1;
        invalidate();
    }

    /** The picked file isn't going to play: the old page stays, paused where it stopped. */
    private void giveUp() {
        if (held >= 0) pausedAt = held;
        unhold();
    }

    String fileName(Uri uri) {
        try {
            Cursor c = getContext().getContentResolver()
                    .query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null);
            if (c != null) {
                try {
                    if (c.moveToFirst() && c.getString(0) != null) return c.getString(0);
                } finally {
                    c.close();
                }
            }
        } catch (RuntimeException ignored) {
        }
        return "";
    }

    /** What to search for a picked file, read without copying it; null when there is nothing to go by. */
    LyricStore.Ask tags(Uri uri) {
        String title = null, artist = null;
        float seconds = 0;
        MediaMetadataRetriever m = new MediaMetadataRetriever();
        try {
            m.setDataSource(getContext(), uri);
            title = m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE);
            artist = m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST);
            String d = m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            if (d != null) seconds = Float.parseFloat(d) / 1000;
        } catch (RuntimeException ignored) {
        }
        try { m.release(); } catch (Exception ignored) { }
        if (title == null) {
            String[] guess = Match.fromFileName(fileName(uri));
            title = guess[0];
            if (artist == null) artist = guess[1];
        }
        return title.length() == 0 ? null : new LyricStore.Ask(title, artist == null ? "" : artist, "", seconds);
    }

    /** Holds playback a few seconds at most, so timed lyrics are there from the first note. */
    private void prepare(final int ticket, final File copy, final Song song) {
        final boolean[] started = {false};
        final Runnable start = new Runnable() {
            public void run() {
                if (started[0] || ticket != loads) return;
                started[0] = true;
                play(copy, song);
            }
        };
        String own = song.title.equals("track") ? null : mine.load(Match.cacheKey(song.artist, song.title));
        if (own != null) { // imported or tapped out by the user: nothing outranks it
            song.lyrics = own;
            searching = false;
            start.run();
            return;
        }
        int have = LyricStore.level(song.lyrics);
        searching = have < 3 && !song.title.equals("track");
        if (searching) {
            LyricStore.Ask ask = new LyricStore.Ask(song.title, song.artist, "", song.seconds);
            LyricStore.of(getContext()).get(ask, new LyricStore.Listener() {
                public void lyrics(Lrclib.Hit hit, boolean done, boolean failed) {
                    if (ticket != loads) return;
                    boolean better = ticket != chosen && hit != null
                            && hit.level > LyricStore.level(song.lyrics);
                    if (better) song.lyrics = hit.lyrics;
                    if (done) searching = false;
                    if (!started[0]) {
                        if (done || LyricStore.level(song.lyrics) >= 2) start.run();
                    } else if (player != null && ticket != chosen
                            && (better || done && song.lyrics.length() == 0)) {
                        song.fill(LyricView.this, player.getDuration() / 1000f);
                        if (song.lyrics.length() == 0)
                            say(failed ? "Couldn't reach LRCLIB" : "No lyrics found. Try Search.");
                    }
                }
            });
        }
        if (!searching || have >= 2) start.run();
        else if (!started[0]) {
            say("Getting lyrics\u2026");
            postDelayed(start, LYRICS_WAIT_MS);
        }
    }

    void say(String s) {
        android.widget.Toast.makeText(getContext(), s, android.widget.Toast.LENGTH_LONG).show();
    }

    void play(File copy, Song song) {
        release();
        player = MediaPlayer.create(getContext(), Uri.fromFile(copy));
        if (player == null) {
            giveUp();
            say("This phone can't play that format");
            return;
        }
        player.setOnCompletionListener(done);
        tune(song.artist, song.title);
        if (chosen != loads) { // a hand-picked result stays on screen
            Song shown = song;
            if (song.lyrics.length() == 0 && searching) {
                shown = new Song();
                shown.title = song.title;
                shown.artist = song.artist;
                shown.lyrics = Lrc.SEARCHING;
            } else if (song.lyrics.length() == 0) say("No lyrics found. Try Search.");
            shown.fill(this, player.getDuration() / 1000f);
        }
        restart();
    }

    /** Letter by letter or word by word. The song's page is rewritten where it stands. */
    void typing(boolean letters) {
        this.letters = letters;
        if (song != null) song.fill(this, length);
        invalidate();
    }

    float width(Line l, int n) {
        p.setTextSize(40);
        return p.measureText(l.text, 0, n);
    }

    /** Gives the lights this frame's sound, to be read in the manner of the genre. */
    private void listen() {
        boolean playing = playing();
        // another app's music is only in the phone's whole output, a picked file has its own session
        rig.heard = ear.hear(state != null ? 0 : player != null ? player.getAudioSessionId() : -1, playing);
        if (!Emotion.genre.equals(styledFor)) rig.style = Beat.style(styledFor = Emotion.genre);
        if (playing && rig.heard == null && ear.problem != null && !toldDeaf && hasWindowFocus()) {
            toldDeaf = true;
            say(ear.problem);
        }
    }

    void release() {
        if (player != null) player.release();
        player = null;
    }

    static float clamp(float v) { return Math.max(0, Math.min(1, v)); }

    static float smooth(float v) {
        v = clamp(v);
        return v * v * (3 - 2 * v);
    }

    Line active(float t) {
        Line a = typed.get(0);
        for (Line l : typed) if (l.start <= t) a = l;
        return a;
    }

    void text(Canvas c, String s, float x, float y, float size, int color, float glow) {
        p.setTextSize(size); // callers measure and draw with this paint afterwards
        p.setColor(color);
        if (glow > 0) cache.draw(c, s, x, y, size, color, glow, 1e6f);
        cache.draw(c, s, x, y, size, color, 0, 1e6f);
    }

    void box(Canvas c, float l, float t, float r, float b, int fill, int stroke) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(fill);
        c.drawRoundRect(l, t, r, b, 8, 8, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2);
        p.setColor(stroke);
        c.drawRoundRect(l, t, r, b, 8, 8, p);
        p.setStyle(Paint.Style.FILL);
    }

    static int mix(int a, int b, float k) {
        return Look.mix(a, b, k);
    }

    /** A colour for every character of a line of Rust; the theme keeps its say over control flow. */
    private int[] syntax(byte[] kinds) {
        int[] out = new int[kinds.length];
        int col = Rust.COLORS[Rust.PUNCT];
        for (int i = 0; i < out.length; i++) {
            if (kinds[i] == Rust.CONTROL) col = Rig.THEME[Look.KEYWORD];
            else if (kinds[i] != Rust.SPACE) col = Rust.COLORS[kinds[i]];
            out[i] = col; // a space keeps the colour before it, so it doesn't split a run
        }
        return out;
    }

    /** RGB syntax color for each character of the row; [from, to), the lyric itself, stays pale. */
    int[] colors(Line l) {
        if (l.kinds == null || l.kinds.length != l.text.length()) l.kinds = Rust.lex(l.text, l.pad > 0 ? 1 : 0);
        int[] out = syntax(l.kinds);
        int pale = mix(Rig.THEME[l.mood], 0xF5F5F5, 0.55f);
        for (int i = l.from; i < Math.min(l.to, out.length); i++) out[i] = pale;
        return out;
    }

    void code(Canvas c, Line l, int n, float y, int alpha, float glow, float blur) {
        // colored over the whole row, so each run is rasterised once and then revealed as it is typed
        String s = l.text.toString();
        int[] col = colors(l);
        // draw by runs so every script (CJK, accents, etc.) keeps its own glyph widths
        for (int i = 0, j; i < n; i = j) {
            for (j = i + 1; j < s.length() && col[j] == col[i] && l.hl.get(j).equals(l.hl.get(i)); j++) { }
            float x = X + l.pad + width(l, i), end = X + l.pad + width(l, Math.min(j, n));
            if (l.hl.get(i)) {
                p.setColor((alpha / 4) << 24 | Rig.THEME[l.mood]);
                c.drawRoundRect(x - 3, y - 36, end + 3, y + 10, 9, 9, p);
            }
            String run = s.substring(i, j);
            int argb = Math.min(alpha, 255) << 24 | col[i];
            if (blur > 0) cache.draw(c, run, x, y, 40, argb, blur, end - x);
            else {
                if (glow > 0) cache.draw(c, run, x, y, 40, argb, glow, end - x);
                cache.draw(c, run, x, y, 40, argb, 0, end - x);
            }
        }
    }

    // seconds: a break only counts when the voice stays away this long, anything shorter stays close
    static final float BREAK = 4.5f, BEAT = 0.8f, RETURN = 1.6f;

    /** Where the camera wants to be: {x, y, zoom, column (-1 to 1), rest (0 to 1 inside a real break)}. */
    float[] target(float t) {
        Line l = active(t);
        if (l.song && t < typed.get(0).start) { // intro: the file header, drifting down and in until the voice
            p.setTextSize(22);
            float right = Math.max(182 + (file.length() + 2 + handle.length()) * 15.6f,
                    70 + p.measureText(credits));
            float in = smooth(t / typed.get(0).start);
            float z = Math.min(1.5f, 900 / (right - 60)) * (1 + 0.08f * in);
            return new float[]{(60 + right) / 2, 40 + 115 / z + 40 * in, z, 0, 0};
        }
        Line next = null;
        for (Line r : typed) if (r.start > t && (next == null || r.start < next.start)) next = r;
        // every timing is known up front, so only pull away when the next line really is far off
        float rest = 0;
        boolean pause = next != null && next.stmt != l.stmt && next.sa - l.quiet >= BREAK;
        if (pause) rest = smooth((t - l.quiet - BEAT) / 2) * smooth(next.sa - 0.6f - t);
        Line aim = pause && t > next.sa - RETURN ? next : l; // head back before the typing starts
        float wide = 0;
        for (Line r : typed) if (r.stmt == aim.stmt && !r.extra) wide = Math.max(wide, width(r, r.text.length()));
        float z = Math.max(1f, Math.min(2f, 1080 / (wide + 218)));
        float left = -10, cursor = X + aim.pad + width(aim, aim.count(t)); // room for the line numbers
        float mid = left + 540 / z;
        // lean with the column being typed, and pan further only when the cursor would leave the frame
        float column = Math.max(-1, Math.min(1, (cursor - mid) / 270));
        float x = Math.max(mid + 20 * column, cursor - 460 / z), y = 180 + aim.row * RH;
        if (rest > 0) { // a real break: ease out, then keep wandering up and down the block
            float w = Math.max(0, t - l.quiet - BEAT);
            int up = 0;
            while (l.row - up > 0 && !rows.get(l.row - up).header) up++;
            float climb = Math.min(up, 6) * RH * 0.5f * (1 - (float) Math.cos(w * 0.5f));
            x += (20 + 540 / 1.3f + 60 * Rig.sin(w * 0.55f) - x) * rest;
            y += (180 + l.row * RH - 100 - climb - y) * rest;
            z += (1.2f + 0.12f * (float) Math.exp(-w / 4) + 0.025f * Rig.sin(w * 0.8f) - z) * rest;
        }
        return new float[]{x, y, z, column, rest};
    }

    // how far the word camera leans toward the words, how much closer it comes, and how many
    // seconds of singing it frames together, so that quick words move it as one phrase
    private static final float LEAN = 0.6f, CLOSER = 0.18f, PHRASE = 0.9f;

    /** The word camera's {x, zoom} on top of target()'s goal. The zoom holds between words. */
    private float[] wordShot(Line l, float t, float[] goal) {
        if (!wordCam || t < typed.get(0).start) return new float[2]; // the intro keeps its own framing
        float near = 1 - goal[4]; // a real break in the song belongs to the wide shot
        int n = l.count(t), end = l.to > l.from ? Math.min(l.to, l.text.length()) : l.text.length();
        if (l.extra || n <= l.from || end <= l.from) return new float[]{0, CLOSER * near};
        int b = Math.min(n, end), a = b - 1;
        while (a > l.from && l.times.get(a - 1) > t - PHRASE) a--;
        // out to whole words; the limit is for scripts written without spaces
        for (int i = 0; i < 12 && a > l.from && l.text.charAt(a - 1) != ' '; i++) a--;
        for (int i = 0; i < 12 && b < end && l.text.charAt(b) != ' '; i++) b++;
        float middle = X + l.pad + (width(l, a) + width(l, b)) / 2;
        return new float[]{(middle - goal[0]) * LEAN * near, CLOSER * near};
    }

    /**
     * Called before a page is written. The same song with the same words (or one more line heard
     * live) is rewritten in place and gets the old rows back for keep(); anything else dissolves in.
     */
    List<Line> turnTo(String name, String lyrics, boolean live) {
        boolean song = name.equals(pageName);
        boolean same = song && (live ? pageLive : !pageLive && lyrics.equals(pageLyrics));
        if (!same) turn(!song);
        pageName = name;
        pageLyrics = lyrics;
        pageLive = live;
        return same ? new ArrayList<Line>(rows) : new ArrayList<Line>();
    }

    /** Rows that were already on screen go on looking as they did. */
    void keep(List<Line> old) {
        for (int i = 0; i < Math.min(old.size(), rows.size()); i++) {
            Line was = old.get(i), l = rows.get(i);
            if (!l.text.toString().equals(was.text.toString())) continue;
            l.bright = was.bright;
            l.focus = was.focus;
        }
    }

    /**
     * Keeps a picture of the page about to be replaced. For another song the camera cuts to the new
     * one; new words for the same song only dissolve, and the camera glides to them.
     */
    private void turn(boolean cut) {
        if (painted && getWidth() > 1 && getHeight() > 1 && (ghost == null || ghostFrom > 0)) {
            Bitmap picture = Bitmap.createBitmap(getWidth() / 2, getHeight() / 2, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(picture);
            c.scale(0.5f, 0.5f);
            paint(c, drawn);
            dissolve(c); // a turn during a turn starts from what is on screen
            ghost = picture;
            ghostFrom = 0;
        }
        if (cut) rig.cut();
        unfelt = true;
        band = -10 * RH;
        cardRight = -1;
        invalidate();
    }

    /** A row that isn't written yet at this moment. */
    private static boolean ahead(Line l, float t, Line act) {
        return t < l.start || l.start < 0 && l.row > act.row;
    }

    /** How far right a row reaches once it is written out. */
    private float reach(Line l) {
        if (l.close) return X + CW;
        p.setTextSize(40);
        if (l.note != null) return X + p.measureText(l.note);
        if (l.header) return X + (l.sig.length() + l.fn.length() + l.type.length() - 4) * CW;
        float end = X + l.pad + width(l, l.text.length());
        if (l.last && l.stmt % 3 == 0) end += (l.chip.length() + 2) * CW + 24; // the tag after a sung row
        return end;
    }

    /**
     * Draws the card on the code's plane: from the tabs down to the last written row on screen, and
     * as wide as the longest one. True while its edges are still moving.
     */
    private boolean drawCard(Canvas c, float t, float o, float head, float low, Line act) {
        // the tabs and credits are the narrowest it gets
        float right = Math.max(182 + (file.length() + 2 + handle.length()) * 15.6f,
                70 + credits.length() * 13.2f);
        float bottom = head + 130;
        for (Line l : rows) {
            float y = 190 + l.row * RH;
            if (o == 0 && ahead(l, t, act) || y < head + 150 || y > low) continue;
            right = Math.max(right, reach(l));
            bottom = Math.max(bottom, y);
        }
        if (o > 0) bottom = Math.max(bottom, 190 + rows.size() * RH + 86 + term.size() * 36); // terminal
        float k = cardRight < 0 || pausedAt >= 0 ? 1 : 1 - (float) Math.exp(-8 * rig.dt);
        cardRight += (right - cardRight) * k;
        cardBottom += (bottom - cardBottom) * k;
        p.setColor(CARD);
        if (card) c.drawRoundRect(CARD_LEFT, head - 64, cardRight + CARD_MARGIN, cardBottom + 96, 32, 32, p);
        return Math.abs(right - cardRight) > 1 || Math.abs(bottom - cardBottom) > 1;
    }

    /**
     * Where the video's screen lies. It goes by the view and the video's shape alone, so neither a new
     * line nor the camera moves or resizes it.
     */
    private void place() {
        System.arraycopy(VideoFrame.corners(getWidth(), getHeight(), video.aspect(), crt), 0, panel, 0, 8);
        tube.setPolyToPoly(new float[]{-1, -1, 1, -1, 1, 1, -1, 1}, 0, panel, 0, 4);
    }

    private void dissolve(Canvas c) {
        if (ghost == null) return;
        long ms = SystemClock.uptimeMillis();
        if (ghostFrom == 0) ghostFrom = ms; // timed from the first frame, not from the capture
        float k = smooth((ms - ghostFrom) / TURN_MS);
        if (k >= 1) {
            ghost = null;
            return;
        }
        veil.setAlpha((int) (255 * (1 - k)));
        whole.set(0, 0, getWidth(), getHeight());
        c.drawBitmap(ghost, null, whole, veil);
    }

    /** The picture tube is only worn sideways: an upright screen goes to the video whole. */
    private boolean tubed() {
        return crt && getWidth() > getHeight();
    }

    // a followed player pauses on its own side, which pausedAt never sees
    private boolean playing() {
        return state != null
                ? state.getState() == android.media.session.PlaybackState.STATE_PLAYING : pausedAt < 0;
    }

    /** How large one unit of the 1080 x 1920 page is on this screen. */
    private float fit() {
        return getWidth() > getHeight() ? getHeight() / 1080f
                : Math.min(getWidth() / 1080f, getHeight() / 1920f);
    }

    @Override
    protected void onDraw(Canvas c) {
        float t = now() + offset + LEAD;
        paint(c, t);
        painted = true;
        drawn = t;
        dissolve(c);
        if (video != null) { // it keeps the song's own time, and holds still while the camera moves
            video.sync(song, now(), held < 0 && playing());
            video.lay(panel, tubed() ? tube : null);
        }
    }

    private void paint(Canvas c, float t) {
        boolean fading = fade();
        // over a video the background turns into a veil, so the words stay in front
        // with the card on, the video shows through more, since the card already shades the words
        if (video != null) place();
        boolean filmed = video != null && video.showing(), tubed = tubed();
        int cover = filmed ? (card ? 0x66 : VEIL) : 0xFF;
        c.drawColor(cover << 24 | (clean ? 0 : Rig.THEME[Look.BACK]));
        if (filmed) { // nothing of the video shows outside its screen
            if (tubed) Crt.outline(face, tube);
            else {
                face.rewind();
                face.moveTo(panel[0], panel[1]);
                for (int i = 2; i < 8; i += 2) face.lineTo(panel[i], panel[i + 1]);
                face.close();
            }
            around.rewind();
            around.setFillType(android.graphics.Path.FillType.EVEN_ODD);
            around.addRect(0, 0, getWidth(), getHeight(), android.graphics.Path.Direction.CW);
            around.addPath(face);
            p.setColor(0xFF000000 | (clean ? 0 : Rig.THEME[Look.BACK]));
            c.drawPath(around, p);
            if (tubed) Crt.glass(c, face, tube, fit());
        }
        boolean wide = getWidth() > getHeight();
        float fit = fit();
        cache.density = Math.max(1.2f, Math.min(3, fit * 2));
        long frame = System.nanoTime();
        float ms = (frame - lastFrame) / 1e6f;
        lastFrame = frame;
        if (ms < 500) {
            frameSum += ms;
            worst = Math.max(worst, ms);
            if (++frames > 0 && frameSum >= 1000) {
                meter = String.format(Locale.US, "%.0f fps \u00b7 worst %.0f ms", frames * 1000 / frameSum, worst);
                frameSum = worst = 0;
                frames = 0;
            }
        }
        if (!clean) Fx.backdrop(c, getWidth(), getHeight(), Rig.THEME[active(t).mood], Rig.THEME[Look.GLOW], rig.kick);
        if (immersive && !clean)
            Emotion.behind(c, p, feeling, active(t), t, getWidth(), getHeight(), rig.kick);
        c.save();
        c.translate((getWidth() - 1080 * fit) / 2, (getHeight() - 1920 * fit) / 2);
        c.scale(fit, fit);
        if (!wide) c.clipRect(0, 0, 1080, 1920);

        Line act = active(t);
        listen();
        float[] goal = target(t);
        rig.update(goal, t, act);
        if (unfelt || !Emotion.genre.equals(feltGenre)) { // once a page, so a new line can't change it
            unfelt = false;
            feltGenre = Emotion.genre;
            feeling = Emotion.of(feltGenre, typed);
        }
        rig.caption = immersive ? Emotion.FEEL[feeling] : null;
        rig.act(immersive ? Emotion.camera(feeling, act, t) : new float[6]);
        float[] shot = wordShot(act, t, goal);
        rig.follow(shot[0], shot[1]);
        Line fin = typed.get(typed.size() - 1);
        // the closing overview waits for the voice to finish, but starts early enough to be seen
        float from = Math.max(fin.end + 0.5f, Math.min(fin.quiet + 1, length - 3.5f));
        // while lines are still to come, the last one on the page isn't the end of the song
        if (pageLive || Lrc.placeholder(pageLyrics)) from = Math.max(from, length - 3.5f);
        float o = smooth((t - from) / 1.8f), w = Math.max(0, t - from);
        // it keeps travelling: glides down onto the terminal, eases further out and orbits
        float far = 0.74f + 0.1f * (float) Math.exp(-w / 6) + 0.012f * Rig.sin(w * 0.8f);
        float bottom = Math.max(500, rows.size() * RH - 140);
        float farY = bottom - 260 * (float) Math.exp(-w / 4.5f) + 14 * Rig.sin(w * 0.6f);
        float z = rig.z + (far - rig.z) * o;
        float ox = rig.x + (600 + 40 * Rig.sin(w * 0.45f) - rig.x) * o;
        float oy = rig.y + (farY - rig.y) * o;
        // the plane the code lies on: tilt, roll, zoom and pan. The scanlines are laid on it too.
        page.reset();
        page.preTranslate(540, 1920 * (0.56f - 0.06f * o));
        page.preConcat(rig.lens(rig.pitch + (5 + 2.5f * Rig.sin(w * 0.31f) - rig.pitch) * o,
                rig.yaw + (4.5f * Rig.sin(w * 0.45f) - rig.yaw) * o));
        page.preRotate(rig.roll + (1.6f * Rig.sin(w * 0.37f) - rig.roll) * o);
        page.preScale(z, z);
        page.preTranslate(-ox, -oy);
        c.concat(page);
        // the header stays in view while long songs scroll
        float head = Math.max(0, oy - (wide ? 655 : 1920 * 0.56f) / z + 30);
        boolean sliding = card && drawCard(c, t, o, head, oy + 1500 / z, act); // under all the code

        // tabs, credits, breadcrumb
        c.save();
        c.translate(0, head);
        float w1 = (file.length() + 2) * 15.6f + 40;
        int chrome = Rig.THEME[Look.CHROME], second = Rig.THEME[Look.SECOND];
        box(c, 60, 0, 60 + w1, 56, 0xFF000000 | mix(0, chrome, 0.11f), 0xFF000000 | mix(0, chrome, 0.26f));
        p.setColor(0xFF000000 | chrome);
        c.drawRect(60, 0, 60 + w1, 4, p);
        text(c, "● " + file, 80, 37, 26, 0xFF000000 | mix(chrome, 0xFFFFFF, 0.65f), 6);
        box(c, 70 + w1, 0, 110 + w1 + handle.length() * 15.6f + 32, 56,
                0xFF000000 | mix(0, second, 0.12f), 0xFF000000 | mix(0, second, 0.32f));
        text(c, "● " + handle, 90 + w1, 37, 26, 0xFF000000 | mix(second, 0xFFFFFF, 0.5f), 0);
        text(c, credits, 70, -20, 22, 0xFF000000 | mix(0, chrome, 0.65f), 0);
        text(c, "src › " + file + " › fn " + act.fn, 70, 100, 22, 0xFF000000 | shade(0.68f), 0);
        if (look.name.length() > 0) // which album or genre the colours came from
            text(c, "#![theme = \"" + look.name + "\"]", 70, 130, 22, 0xFF000000 | shade(0.68f), 0);
        c.restore();

        // the highlight glides to the new row; it snaps after a seek or while paused
        float row = 190 + act.row * RH;
        if (Math.abs(row - band) > 4 * RH || pausedAt >= 0) band = row;
        else band += (row - band) * Math.min(1, rig.dt * 14);
        if (o < 1 && t >= act.start) {
            p.setColor((int) (38 * (1 - o)) << 24 | Rig.THEME[act.mood]);
            // as long as the card under the code; with the card off it runs past both sides of the screen
            float left = card ? CARD_LEFT : -2000, right = card ? cardRight + CARD_MARGIN : 3000;
            c.drawRect(left, band - 48, right, band + 22, p);
        }
        float glide = 1 - (float) Math.exp(-8 * rig.dt);
        boolean settling = sliding;
        for (Line l : rows) {
            float y = 190 + l.row * RH;
            if (o == 0 && ahead(l, t, act)) {
                l.bright = -1; // not there yet; it comes in fresh
                continue;
            }
            if (y < head + 150 || y > oy + 1500 / z) continue;
            boolean code = !l.header && !l.close && l.note == null && l.start >= 0;
            boolean on = l == act && o == 0, current = code && !l.extra && l.stmt == act.stmt && o == 0;
            int tint = Rig.THEME[l.mood];
            // statements since this row was sung; code typed ahead of a line doesn't age the one before
            int behind = code ? (t < act.sa ? act.stmt - 1 : act.stmt) - l.stmt : 0;
            float in = o > 0 ? 1 : smooth((t - l.start) / 0.3f);
            float lit = code && behind == 0 ? 255 : l.fn.equals(act.fn) ? 185 : 110;
            // the real code stays a step quieter than the words, and goes soft a statement later
            if (l.extra) lit = on ? 235 : behind <= 1 ? 200 : 140;
            // rows already sung drift out of focus: 0 sharp, 1 soft, 2 softer
            float focus = o > 0 ? 0 : Math.max(0, Math.min(2, l.extra ? behind - 1 : behind));
            if (l.bright < 0 || pausedAt >= 0) {
                l.bright = lit;
                l.focus = focus;
            } else { // a new line changes how rows should look: they glide there instead of switching
                l.bright += (lit - l.bright) * glide;
                l.focus += (focus - l.focus) * glide;
                settling |= Math.abs(lit - l.bright) > 1 || Math.abs(focus - l.focus) > 0.02f;
            }
            // filler code fades in as it is typed; sung rows show each letter at once
            int alpha = (int) ((l.bright + (170 - l.bright) * clamp(o * 2)) * (code && !l.extra ? 1 : in));
            if (current) {
                p.setColor(0x55000000 | Rig.THEME[Look.DIM]);
                c.drawRect(X - 16, y - 48, X - 14, y + 22, p);
            }
            if (l.note != null) {
                text(c, l.note, X, y, 40, (alpha << 24) | Rust.COLORS[Rust.ATTRIBUTE], 0);
            } else if (l.header) {
                // a themed page names the return type after the colour it is drawn in
                String type = look.name.length() > 0 ? Look.colorName(look.colors[l.mood]) : l.type;
                header(c, l.sig.replace("%n", l.fn).replace("%t", type), tint, y, alpha);
            } else if (l.close) {
                text(c, "}", X, y, 40, (alpha << 24) | Rust.COLORS[Rust.BRACKET], 0);
            } else if (code) {
                int n = o > 0 ? l.text.length() : l.count(t);
                float x0 = X + l.pad, end = x0 + width(l, n);
                if (current && l.song && l.to > l.from && n > l.from) { // highlight the words being sung
                    float a = x0 + width(l, l.from), b = x0 + width(l, Math.min(n, l.to));
                    boolean chorus = l.mood == 1;
                    p.setColor((chorus ? 0x50 : 0x2C) << 24 | tint);
                    c.drawRoundRect(a - 5, y - 38, b + 5, y + 12, 9, 9, p);
                    int bloom = chorus ? 170 + (int) (60 * Math.sin(t * 2.4f)) : 90;
                    cache.draw(c, l.text.substring(l.from, Math.min(n, l.to)), a, y, 40, bloom << 24 | tint,
                            chorus ? 26 : 16, 1e6f);
                }
                // between two focus levels both are drawn, one fading into the other
                int sharp = (int) l.focus;
                float part = l.focus - sharp;
                float shine = !l.extra && behind <= 1 && o == 0 ? 10 : 0;
                if (part < 0.02f) code(c, l, n, y, alpha, shine, BLUR[sharp]);
                else {
                    code(c, l, n, y, (int) (alpha * (1 - part)), shine, BLUR[sharp]);
                    code(c, l, n, y, (int) (alpha * part), 0, BLUR[sharp + 1]);
                }
                if (on) {
                    // ghost closing characters: what the editor has already put after the cursor
                    String full = l.text.toString();
                    int rest = full.length() - (full.endsWith("\");") ? 3 : full.endsWith(");") ? 2 : 0);
                    boolean ghost = n < rest && full.substring(0, n).indexOf('(') >= 0;
                    if (l.song) { // a sung row knows where its string closes
                        rest = l.to;
                        ghost = n >= l.from && n < l.to && l.to < full.length() && full.charAt(l.to) == '"';
                    }
                    if (ghost)
                        text(c, full.substring(rest), end + 14, y, 40, 0x55000000 | Rig.THEME[Look.DIM], 0);
                    if (t < l.end || (int) (t * 2.5f) % 2 == 0) {
                        p.setColor(0xFF000000 | Rig.THEME[Look.CURSOR]);
                        p.setShadowLayer(14, 0, 0, 0xFF000000 | Rig.THEME[Look.CURSOR]);
                        c.drawRect(end + 4, y - 36, end + 10, y + 10, p);
                        p.clearShadowLayer();
                    }
                    // reflection, with the effects on or off
                    c.save();
                    c.scale(1, -1, 0, y + 20);
                    code(c, l, n, y, 40, 0, 0);
                    c.restore();
                }
                boolean sung = l.last && n == l.text.length();
                if (sung && l.stmt % 3 == 0)
                    text(c, "\u2039" + l.chip + "\u203a", end + 24, y, 40, (alpha / 2) << 24 | tint, 0);
                if (on && sung && t > l.end + 0.2f) {
                    p.setTextSize(22);
                    float left = Math.max(x0 + 80, end - 140);
                    box(c, left, y + 44, left + p.measureText(l.chip) + 28, y + 82,
                            0xE0000000 | mix(0, Rig.THEME[Look.SECOND], 0.12f), 0);
                    text(c, l.chip, left + 14, y + 70, 22, 0xFF000000 | tint, 0);
                }
                if (on && l.pop != null && t >= l.popA && t < l.popB)
                    popup(c, l, Math.max(x0, Math.min(end - 120, rig.x + 520 / rig.z - 400)), y + 30);
            }
            lineNumber(c, l, y, on, tint, in);
        }
        if (o > 0) terminal(c, 190 + rows.size() * RH + 30, (int) (255 * o));
        c.restore();

        // black bars would cover part of a music video, so they are left off while one shows
        rig.effects(c, p, getWidth(), getHeight(), t, act, clean, !filmed);
        // scanlines on the code's own plane, so they tilt, roll, zoom and scroll with the camera
        c.save();
        c.translate((getWidth() - 1080 * fit) / 2, (getHeight() - 1920 * fit) / 2);
        c.scale(fit, fit);
        c.concat(page);
        Fx.scanlines(c, ox, oy, 1.5f * (float) Math.hypot(getWidth(), getHeight()) / (fit * z), clean);
        c.restore();
        if (!clean) Fx.ambient(c, p, getWidth(), getHeight(), rig.effect, Rig.THEME, act.mood, rig.kick);
        if (immersive && !clean) Emotion.front(c, p, feeling, getWidth(), getHeight(), rig.kick, !filmed);
        // vignette and fades
        p.setShader(vignette);
        p.setColor(filmed ? 0x55000000 : 0xFF000000); // the alpha sets its strength: light over a video
        c.drawRect(0, 0, getWidth(), getHeight(), p);
        p.setShader(null);
        // progress: a ring on the gear and a bar along the bottom, which fade in and out together
        float at = scrubAt >= 0 ? scrubAt : clamp(now() / length), low = getHeight() * 0.97f;
        float hx = 24 + (getWidth() - 48) * at;
        int shine = Rig.THEME[act.mood];
        float solid = 1;
        if (gear != null) {
            gear.progress(at, shine);
            if (scrubAt < 0) solid = gear.getAlpha();
        }
        if (solid > 0.01f) {
            p.setColor((int) (48 * solid) << 24 | 0xFFFFFF);
            c.drawRect(24, low, getWidth() - 24, low + 5, p);
            p.setColor((int) (255 * solid) << 24 | shine);
            c.drawRect(24, low, hx, low + 5, p);
            Fx.glow(c, hx, low + 2, 30, 30, shine, (int) (230 * solid));
        }
        if (hud) {
            p.setTextSize(30);
            p.setColor(0xFFFFFFFF);
            c.drawText(meter, 24, 60, p);
        }
        float dark = Math.max(1 - clamp(t / 0.5f), clamp((t - length + 0.8f) / 0.6f));
        c.drawColor((int) (255 * dark) << 24);
        long waited = SystemClock.uptimeMillis() - heldAt;
        if (held >= 0) c.drawColor((int) (150 * smooth(waited / 400f)) << 24); // the next one is loading
        if (pausedAt < 0 || fading || settling || ghost != null || held >= 0 && waited < 400)
            postInvalidateOnAnimation();
    }

    /** Part of the page, so it moves with the camera: faint, and right-aligned close to the code. */
    private void lineNumber(Canvas c, Line l, float y, boolean on, int tint, float in) {
        String number = (l.row < 9 ? "0" : "") + (l.row + 1);
        p.setTextSize(24);
        int alpha = (int) ((on ? 230 : 140) * in);
        text(c, number, 96 - p.measureText(number), y, 24, alpha << 24 | (on ? tint : shade(0.8f)), 0);
    }

    /** A fn signature: coloured like the code, its name and return type in the section's colour. */
    private void header(Canvas c, String s, int tint, float y, int alpha) {
        byte[] kinds = Rust.lex(s, 0);
        int[] col = syntax(kinds);
        int arrow = s.indexOf("->");
        for (int i = 0; i < col.length; i++) {
            if (kinds[i] == Rust.FUNCTION) col[i] = tint;
            else if (kinds[i] == Rust.TYPE && i > arrow) col[i] = mix(tint, Rig.THEME[Look.TYPE], 0.4f);
        }
        p.setTextSize(40);
        for (int i = 0, j; i < col.length; i = j) {
            for (j = i + 1; j < col.length && col[j] == col[i]; j++) { }
            text(c, s.substring(i, j), X + p.measureText(s, 0, i), y, 40, (alpha << 24) | col[i], 0);
        }
    }

    void popup(Canvas c, Line l, float x, float y) {
        int tint = Rig.THEME[l.mood];
        box(c, x, y, x + 400, y + 16 + l.pop.length * 40,
                0xF2000000 | mix(0, Rig.THEME[Look.SECOND], 0.12f), 0);
        for (int i = 0; i < l.pop.length; i++) {
            float ry = y + 36 + i * 40;
            if (i == 0) {
                p.setColor(0xFF000000 | tint);
                c.drawRoundRect(x + 3, y + 6, x + 397, y + 46, 6, 6, p);
            }
            int col = i == 0 ? 0xFF081018 : 0xFF000000 | mix(Rig.THEME[Look.DIM], 0xFFFFFF, 0.15f);
            text(c, l.pop[i], x + 16, ry, 24, col, 0);
            String kind = i == 0 ? "Tab ↵" : l.pop[i].endsWith("()") ? "fn" : "&str";
            text(c, kind, x + 300, ry, 22, col, 0);
        }
    }

    void terminal(Canvas c, float y, int alpha) {
        String[] tabs = {"PROBLEMS", "OUTPUT", "TERMINAL", "DEBUG CONSOLE"};
        float x = 60;
        for (String s : tabs) {
            boolean sel = s.equals("TERMINAL");
            text(c, s, x, y, 22,
                    (alpha << 24) | (sel ? mix(Rig.THEME[Look.DIM], 0xFFFFFF, 0.75f) : shade(0.75f)), 0);
            if (sel) c.drawRect(x, y + 10, x + s.length() * 13.2f, y + 13, p);
            x += s.length() * 13.2f + 40;
        }
        for (int i = 0; i < term.size(); i++) {
            String s = term.get(i);
            int col = s.contains("[gold]") ? Rig.THEME[1] : s.contains("[cyan]") ? Rig.THEME[0]
                    : i == 0 ? mix(Rig.THEME[Look.CHROME], 0xFFFFFF, 0.5f) : mix(Rig.THEME[Look.TYPE], 0, 0.2f);
            text(c, s, 60, y + 56 + i * 36, 22, (alpha << 24) | col, 4);
        }
    }
}
