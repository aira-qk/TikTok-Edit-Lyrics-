package com.tiktok.lyrics;

/**
 * Some players rename a song while it plays, its title, its artist or both, as when the singing
 * starts. The running time stays and the song is well under way, which tells that from a skip. No
 * Android classes in here.
 */
final class Rename {
    static final long SAME = 500; // ms: running times this close belong to one recording

    private String app = "", title = "", artist = "";   // as the player last said
    private String keptTitle = "", keptArtist = "";     // what the song goes on being called
    private long length, changed;
    private boolean renamed;

    /**
     * artist and title are what the player says now, length its running time (0 if unknown) and
     * reached where it is in the song, both in milliseconds. Returns the title to go by; artist()
     * then gives the artist that goes with it.
     */
    String title(String app, String artist, String title, long length, long reached, long now) {
        boolean recording = app.equals(this.app) && length > 0 && Math.abs(length - this.length) <= SAME
                && (keptArtist.length() > 0 || artist.length() == 0); // one filling in is worth having
        boolean other = !title.equals(this.title) || !artist.equals(this.artist);
        if (!recording || other && reached <= Leftover.NEAR) {
            keep(title, artist);
        } else if (other) {
            renamed = true;
            changed = now;
        } else if (renamed && reached <= Leftover.NEAR && now - changed < Leftover.SOON) {
            keep(title, artist); // the position has only now caught up with a skip: it was another song
        }
        this.app = app;
        this.title = title;
        this.artist = artist;
        this.length = length;
        return keptTitle;
    }

    String artist() {
        return keptArtist;
    }

    private void keep(String title, String artist) {
        keptTitle = title;
        keptArtist = artist;
        renamed = false;
    }
}
