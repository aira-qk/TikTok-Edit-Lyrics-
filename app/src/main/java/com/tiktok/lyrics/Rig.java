package com.tiktok.lyrics;

import android.graphics.*;
import android.os.SystemClock;

/** Tilted 3D camera plus soft verse / chorus / bridge effects. */
final class Rig {
    /** The colours on screen by Look's slots; the first five are verse, chorus, bridge, build-up, outro. */
    static final int[] THEME = Look.classic(0).colors;

    float kick, wordAt = -1; // the lights' pulse, and when the word being typed began
    float[] heard; // this frame's band levels, null while the sound can't be heard
    Beat.Style style = Beat.style(""); // how this genre's light moves
    private final Beat beat = new Beat();
    int effect = Look.NOTES;  // the worn look's ambient effect
    float punch = 1;          // and how hard it kicks
    // degrees, one per statement, matched to the tilts of the reference video
    private static final float[] ROLLS = {-7, -4, 5, -9, 5.5f, -3, -6, 3};
    private static final float LENS = 1100; // eye distance in 1080-wide units

    float x, y, z = 1.5f, roll, yaw, pitch = 7;
    // x, y, zoom, roll, yaw, pitch; then the feeling's own move on the same six; then the word camera's x and zoom
    private final float[] pos = {0, 0, 1.5f, 0, 0, 7, 0, 0, 0, 0, 0, 0, 0, 0}, vel = new float[14], soft = pos.clone();
    private final Matrix lens = new Matrix();
    private final float[] m = new float[9];
    float energy, bridge, dt;
    private float bump; // the camera's gentler share of the kick
    String caption; // the feeling's own line, outside the chorus
    private long last;
    private boolean cut;

    /** The next frame goes straight to its framing: the page under the camera has been replaced. */
    void cut() {
        cut = true;
        for (int i = 6; i < pos.length; i++) pos[i] = vel[i] = soft[i] = 0; // the last song's feeling and words
    }

    /** Critically damped spring, sub-stepped. */
    private void spring(int i, float goal, float stiffness, float dt) {
        float h = dt / 3, damp = 2 * (float) Math.sqrt(stiffness);
        for (int k = 0; k < 3; k++) {
            vel[i] += (stiffness * (goal - pos[i]) - damp * vel[i]) * h;
            pos[i] += vel[i] * h;
        }
    }

    /** The goal is softened before the spring follows it, so a move starts as gently as it lands. */
    private void glide(int i, float goal, float stiffness, float dt) {
        soft[i] += (goal - soft[i]) * Math.min(1, dt * 9);
        spring(i, soft[i], stiffness, dt);
    }

    /** Adds the feeling's move {x, y, zoom, roll, yaw, pitch}, swinging into it instead of cutting. */
    void act(float[] move) {
        for (int i = 0; i < 6; i++) glide(6 + i, move[i], 20, dt);
        x += pos[6];
        y += pos[7];
        z *= 1 + pos[8];
        roll += pos[9];
        yaw += pos[10];
        pitch += pos[11];
    }

    /** Leans dx across toward the words being sung and comes closer by zoom; zeros ease it back out. */
    void follow(float dx, float zoom) {
        glide(12, dx, 10, dt); // loose enough to trail the voice instead of hopping word to word
        glide(13, zoom, 5, dt);
        x += pos[12];
        z *= 1 + pos[13];
    }

    static float sin(float a) {
        return (float) Math.sin(a);
    }

    /** goal is {x, y, zoom, column, rest}, see LyricView.target. */
    void update(float[] goal, float t, LyricView.Line l) {
        long now = SystemClock.uptimeMillis();
        dt = Math.min(0.05f, (now - last) / 1000f);
        float u = Fx.seconds();
        last = now;
        int n = l.count(t), first = n - 1;
        while (first > l.from && l.text.charAt(first - 1) != ' ') first--;
        wordAt = n > l.from && !l.extra ? l.times.get(first) : -1; // not the code around or ahead of the lyric
        float age = t - wordAt;
        float pulse = wordAt >= 0 && age >= 0 && age < 1 ? punch * (float) Math.exp(-7 * age) : 0;
        // the lights go by the sound; with nothing to hear they go back to the words
        float light = heard != null ? beat.update(heard, dt, style) : pulse;
        kick += (light - kick) * Math.min(1, dt * 30); // lights stay snappy without a hard cut
        bump += (pulse - bump) * Math.min(1, dt * 8);
        int shot = Math.max(0, l.stmt);
        float column = goal[3], rest = goal[4];
        float held = Math.max(0, Math.min(t - l.sa, 6));
        float base = ROLLS[shot % ROLLS.length];
        // most shots ease back toward level while held, every fourth one keeps leaning
        float turn = base + Math.signum(base) * (shot % 4 == 3 ? 0.7f : -0.8f) * held;
        float side = (shot % 2 == 0 ? -1 : 1) * (3.5f + shot % 3);

        // one slight move per statement, spread over the time it is sung: k runs -0.5 to 0.5
        float since = t - l.sa; // negative during the intro, where none of these moves apply
        float k = since < 0 ? 0 : LyricView.smooth(since / Math.max(1.6f, l.quiet - l.sa)) - 0.5f;
        float dx = 0, dy = 0, dz = 0, dyaw = 0, dpitch = 0, droll = 0;
        switch (shot % 6) {
            case 0: dz = 0.07f * k; break;                    // push in
            case 1: dx = 46 * k; dyaw = 2.5f * k; break;      // slide right
            case 2: dy = 34 * k; dpitch = -3.5f * k; break;   // crane down
            case 3: dz = -0.06f * k; droll = 2.2f * k; break; // pull back
            case 4: dyaw = -6 * k; break;                     // orbit
            default: dx = -46 * k; droll = -1.8f * k; break;  // slide left
        }
        // each fn block is entered with a push and sits at its own tilt
        float arrive = l.opens && since >= 0 ? (float) Math.exp(-1.8f * since) : 0;
        float tilt = 7 + ((l.fn.hashCode() & 0x7fffffff) % 5 - 2) * 1.2f;

        float zoom = goal[2] * (1 + (0.012f * held + dz) * (1 - rest) - 0.07f * arrive)
                * (l.mood == 2 || l.mood == 4 ? 0.94f : 1);
        if (Math.abs(goal[1] - pos[1]) > 1600) { // seek: jump instead of flying across the file
            pos[0] = goal[0];
            pos[1] = soft[1] = goal[1];
            vel[0] = vel[1] = 0;
        }
        float[] goals = {goal[0] + dx, goal[1] + dy, zoom, (turn + droll) * (1 - 0.7f * rest),
                side + dyaw + 1.8f * column, tilt + dpitch};
        if (cut) {
            cut = false;
            for (int i = 0; i < 6; i++) {
                pos[i] = soft[i] = goals[i];
                vel[i] = 0;
            }
        }
        spring(0, goals[0], 16, dt); // not softened: it has to keep up with the typing
        glide(1, goals[1], 20, dt);
        glide(2, goals[2], 9, dt);
        glide(3, goals[3], 6, dt);
        glide(4, goals[4], 5, dt); // the page turns a little as the column advances
        glide(5, goals[5], 5, dt);
        energy += ((l.mood == 1 ? 1 : 0) - energy) * Math.min(1, dt * 2);
        bridge += ((l.mood == 2 ? 1 : 0) - bridge) * Math.min(1, dt * 3);
        // never fully still: a slow float that widens while the song takes a break
        float loose = 1 + 1.5f * rest;
        x = pos[0] + 5 * loose * sin(u * 0.73f);
        y = pos[1] + 4 * loose * sin(u * 1.13f);
        z = pos[2] * (1 + 0.006f * sin(u * 0.9f) + 0.015f * bump);
        roll = pos[3] + 0.35f * sin(u * 1.1f) + 1.3f * rest * sin(u * 0.41f);
        yaw = pos[4] + 0.9f * sin(u * 0.5f) + 4.5f * rest * sin(u * 0.47f);
        pitch = pos[5] + 0.5f * sin(u * 0.37f) + 2.5f * rest * sin(u * 0.33f);
    }

    /** Perspective of a plane tipped by pitch and yaw (degrees), centred on the point the camera holds. */
    Matrix lens(float pitchDegrees, float yawDegrees) {
        // the moves add up; the clamp keeps the bird's and worm's eye views from ever getting steep
        double a = Math.toRadians(Math.max(-3, Math.min(12, pitchDegrees))), b = Math.toRadians(yawDegrees);
        m[0] = (float) Math.cos(b);
        m[1] = (float) (-Math.sin(a) * Math.sin(b));
        m[4] = (float) Math.cos(a);
        m[6] = (float) (Math.sin(b) / LENS);
        m[7] = (float) (Math.sin(a) * Math.cos(b) / LENS);
        m[8] = 1;
        lens.setValues(m);
        return lens;
    }

    private static void glow(Canvas c, Paint p, float x, float y, float radius, int color, int alpha) {
        Fx.glow(c, x, y, radius, radius, color, alpha);
    }

    /** With clean set, only the bloom around the sung line is drawn. Scanlines are LyricView's job. */
    void effects(Canvas c, Paint p, float w, float h, float t, LyricView.Line l, boolean clean, boolean bars) {
        float u = Fx.seconds(), since = t - l.sa;
        int color = THEME[l.mood];
        float ax = w * 0.5f, ay = h * 0.56f; // where the camera holds the current row
        // burst of light on each beat of the sound
        if (kick > 0.02f) glow(c, p, ax, ay, w * 0.32f, color, (int) (40 * Math.min(1.5f, kick)));
        // chorus: a slow bloom around the sung line
        if (energy > 0.02f) glow(c, p, ax, ay, w * 0.75f, color, (int) (energy * (24 + 8 * sin(u * 1.6f))));
        if (clean) return;
        // floating dust, a little more of it in the chorus
        for (int i = 0; i < 24 + (int) (energy * 16); i++) {
            float speed = 0.015f + (i % 7) * 0.006f + energy * 0.012f;
            float py = 1 - (i * 0.173f + u * speed) % 1;
            float px = (i * 0.618f + 0.02f * (float) Math.sin(u + i)) % 1;
            p.setColor(((30 + (i % 5) * 18) << 24) | color);
            c.drawCircle(px * w, py * h, 1.5f + i % 3 + energy * 1.5f, p);
        }
        // chorus: large soft lights drifting upward
        for (int i = 0; energy > 0.02f && i < 7; i++) {
            float k = (i * 0.37f + u * (0.03f + i % 3 * 0.008f)) % 1;
            glow(c, p, (i * 0.618f + 0.1f) % 1 * w, (1 - k) * h, w * (0.05f + i % 3 * 0.03f), color,
                    (int) (energy * 55 * Math.sin(k * Math.PI)));
        }
        // a tint and one ring when a new fn begins
        if (l.opens && since >= 0 && since < 1.1f) {
            float a = since / 1.1f, in = LyricView.smooth(since / 0.25f);
            c.drawColor(((int) (60 * (1 - a) * in) << 24) | color);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(6);
            p.setColor(((int) (100 * (1 - a) * in) << 24) | color);
            c.drawCircle(ax, ay, w * (0.08f + 0.8f * a * (2 - a)), p);
            p.setStyle(Paint.Style.FILL);
        }
        if (bridge > 0.01f) {       // bridge: a deep wash, and a letterbox that slides in
            c.drawColor((int) (24 * bridge) << 24 | Look.mix(THEME[Look.GLOW], 0, 0.65f));
            if (bars) {
                p.setColor(0xFF000000);
                c.drawRect(0, 0, w, h * 0.09f * bridge, p);
                c.drawRect(0, h * (1 - 0.09f * bridge), w, h, p);
            }
        }
        p.setTextSize(Math.min(w, h) * 0.045f);
        if (effect == Look.NOTES && (l.mood == 0 || l.mood == 4)) // notes float up in verses, fall in the outro
            for (int i = 0; i < 8; i++) {
                float k = (i * 0.31f + u * 0.06f) % 1;
                p.setColor(((int) (130 * Math.sin(k * Math.PI)) << 24) | color);
                c.drawText(i % 2 == 0 ? "\u266a" : "\u266b", (i * 0.618f) % 1 * w, (l.mood == 0 ? 1 - k : k) * h, p);
            }
        if (bridge > 0.01f) {       // bridge: code rain
            p.setColor((int) (102 * bridge) << 24 | color);
            for (int i = 0; i < 36; i++)
                c.drawText("{};()=<>".substring(i % 8, i % 8 + 1), i * 0.618f % 1 * w,
                        (u * (0.08f + i % 5 * 0.02f) + i * 0.137f) % 1 * h, p);
        }
        String feel = caption != null && l.mood != 1 ? caption : t < l.start ? "new file. focus." : new String[]{"coding... humming a little",
                "OK I AM NOT CODING ANYMORE", "...just staring at the cursor", "wait. I know this part",
                "git commit -m \"got distracted\""}[l.mood];
        p.setTextSize(Math.min(w, h) * 0.032f);
        p.setTextAlign(Paint.Align.CENTER);
        p.setColor(0xFF000000 | color);
        c.drawText(feel, w / 2, h * 0.88f, p);
        p.setTextAlign(Paint.Align.LEFT);
    }
}
