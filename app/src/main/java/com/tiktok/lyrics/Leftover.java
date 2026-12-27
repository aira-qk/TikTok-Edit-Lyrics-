package com.tiktok.lyrics;

/**
 * Right after a skip many players already name the new song while still reporting where the old
 * one was. Tells such a report from one about the new song. No Android classes in here.
 */
final class Leftover {
    static final long NEAR = 3000;  // ms: a position this close to the start is always believed
    static final long SLACK = 1500; // ms: how closely a report must carry on from the old song
    static final long SOON = 4000;  // ms: how long after a change a fresh report is still doubted

    private String app, title;
    private long position, at;      // the last report, as the player gave it
    private long reached, seen;     // where that put us, and when
    private long left, leftAt, changed;
    private boolean old;

    /**
     * position and at are the player's own, reached is where they put the song at 'now', all in
     * milliseconds. True while the report is still about the song before.
     */
    boolean report(String app, String title, long position, long at, long reached, long now) {
        boolean repeat = position == this.position && at == this.at;
        if (!app.equals(this.app)) old = false; // another player: nothing to carry over
        else if (!title.equals(this.title)) {
            left = this.reached;
            leftAt = seen;
            changed = now;
            old = reached > NEAR && (repeat || carriesOn(reached, now));
        } else if (old && !repeat) {
            old = now - changed < SOON && reached > NEAR && carriesOn(reached, now);
        }
        this.app = app;
        this.title = title;
        this.position = position;
        this.at = at;
        this.reached = reached;
        seen = now;
        return old;
    }

    /** Whether this is where the song before would have got to by now. */
    private boolean carriesOn(long reached, long now) {
        return reached >= left - SLACK && reached <= left + (now - leftAt) + SLACK;
    }
}
