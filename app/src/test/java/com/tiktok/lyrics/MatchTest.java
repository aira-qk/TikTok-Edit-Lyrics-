package com.tiktok.lyrics;

import static org.junit.Assert.*;

import java.util.List;
import org.junit.Test;

public class MatchTest {
    private static final double NO = Double.NEGATIVE_INFINITY;

    private static double score(String title, String artist, float seconds,
                                String gotTitle, String gotArtist, double gotSeconds, int level) {
        return Match.score(title, artist, seconds, gotTitle, gotArtist, gotSeconds, level);
    }

    @Test
    public void stripsReleaseNoise() {
        assertEquals("Paper Boats", Match.title("Paper Boats (Official Music Video)"));
        assertEquals("Paper Boats", Match.title("Paper Boats - Remastered 2011"));
        assertEquals("Paper Boats", Match.title("Paper Boats (feat. Someone Else)"));
        assertEquals("Paper Boats (Live)", Match.title("Paper Boats (Live)"));
    }

    @Test
    public void queueAndMetadataShareOneCacheKey() {
        assertEquals(Match.cacheKey("The Lamps \u2022 First Album", "Paper Boats"),
                Match.cacheKey("The Lamps, A Guest", "Paper Boats (Official Audio)"));
    }

    @Test
    public void rejectsOtherSongs() {
        assertTrue(score("Paper Boats", "The Lamps", 200, "Paper Planes", "The Lamps", 200, 3) == NO);
        assertTrue(score("Paper Boats", "The Lamps", 200, "Paper Boats", "Other Band", 260, 3) == NO);
        assertTrue(score("Paper Boats", "The Lamps", 0, "Paper Boats", "Other Band", 200, 3) == NO);
    }

    @Test
    public void rightArtistBeatsWordSyncFromAnotherEdit() {
        double right = score("Paper Boats", "The Lamps", 200, "Paper Boats", "The Lamps", 201, 2);
        double longer = score("Paper Boats", "The Lamps", 200, "Paper Boats", "The Lamps", 290, 3);
        assertTrue(right > longer);
    }

    @Test
    public void wordSyncFromASlightlyLongerEditNeverBeatsLineSyncThatFits() {
        double fits = score("Paper Boats", "The Lamps", 200, "Paper Boats", "The Lamps", 200, 2);
        double longer = score("Paper Boats", "The Lamps", 200, "Paper Boats", "The Lamps", 209, 3);
        assertTrue(fits > longer);
    }

    @Test
    public void prefersWordSyncAtEqualMatch() {
        assertTrue(score("Paper Boats", "The Lamps", 200, "Paper Boats", "The Lamps", 200, 3)
                > score("Paper Boats", "The Lamps", 200, "Paper Boats", "The Lamps", 200, 2));
    }

    @Test
    public void splitsVideoSiteTitles() {
        List<String[]> guesses = Match.guesses("The Lamps - Paper Boats (Official Video)", "LampsVEVO");
        boolean found = false;
        for (String[] g : guesses) found |= g[0].equals("Paper Boats") && g[1].equals("The Lamps");
        assertTrue(found);
    }

    @Test
    public void readsFileNames() {
        assertArrayEquals(new String[]{"Paper Boats", "The Lamps"},
                Match.fromFileName("03. The Lamps - Paper Boats.mp3"));
        assertArrayEquals(new String[]{"paper boats", ""}, Match.fromFileName("paper_boats.flac"));
    }

    @Test
    public void readsTheSongFromTheArtistFieldWhenTheTitleIsALyricLine() {
        assertArrayEquals(new String[]{"Paper Boats", "The Lamps"},
                Match.packed("Paper Boats \u2013 The Lamps"));
        assertArrayEquals(new String[]{"Paper Boats - Live", "The Lamps"},
                Match.packed("Paper Boats - Live - The Lamps"));
        assertNull(Match.packed("The Lamps"));
        assertNull(Match.packed("Jay-Jay"));
        assertNull(Match.packed("The Lamps - Topic"));
        assertNull(Match.packed(null));
        assertArrayEquals(new String[]{"Paper Boats", "The Lamps"},
                Match.guesses("some sung words (sung words)", "Paper Boats \u2013 The Lamps").get(0));
    }

    @Test
    public void tellsANewLineFromANewSong() {
        Match.Feed feed = new Match.Feed();
        assertFalse(feed.line("app|Paper Boats - The Lamps|200", "first line"));
        assertTrue(feed.line("app|Paper Boats - The Lamps|200", "second line"));
        assertTrue(feed.line("app|Paper Boats - The Lamps|200", "second line"));
        assertFalse(feed.line("app|Night Trains - The Lamps|180", "first line"));
    }

    @Test
    public void survivesOddInput() {
        assertEquals("", Match.artist(" \u2022 "));
        assertEquals("", Match.artist(null));
        assertEquals("", Match.lead("&"));
        assertEquals("()", Match.title("()"));
    }
}
