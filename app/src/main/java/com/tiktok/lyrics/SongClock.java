package com.tiktok.lyrics;

/**
 * Evens out the position a player reports. It comes in steps and wobbles by a few tenths, which
 * showed as words landing late or early, or untyping themselves. No Android classes in here.
 */
final class SongClock {
    static final float SEEK = 0.35f;  // further off than this is a seek, not a wobble
    static final float AHEAD = 0.15f; // never this far past what the player says, as when it stalls
    private float time;
    private long last;
    private boolean started;

    /** source: what the player says now, in seconds; ms: a monotonic clock. */
    float read(float source, long ms, float speed, boolean running) {
        float dt = (ms - last) / 1000f;
        last = ms;
        if (!started || !running || dt < 0 || dt > 0.5f) {
            started = true;
            return time = source;
        }
        float predicted = time + dt * speed;
        float error = source - predicted;
        if (Math.abs(error) > SEEK) return time = source;
        // ease towards the player, never running backwards
        float eased = predicted + error * Math.min(1, dt * 4);
        return time = Math.max(time, Math.min(eased, source + AHEAD));
    }
}
