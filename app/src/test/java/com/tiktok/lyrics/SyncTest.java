package com.tiktok.lyrics;

import static org.junit.Assert.*;

import java.io.File;
import java.util.*;
import org.junit.Test;

/** Keeping the words with the voice. */
public class SyncTest {
    @Test
    public void clockEvensOutAPositionThatComesInSteps() {
        SongClock clock = new SongClock();
        float last = 0;
        for (long ms = 0; ms < 3000; ms += 16) {
            float truth = ms / 1000f;
            float stepped = (float) Math.floor(truth * 5) / 5;
            float shown = clock.read(stepped, ms, 1, true);
            assertTrue("ran backwards at " + ms, shown >= last);
            assertEquals(truth, shown, 0.25f);
            last = shown;
        }
    }

    @Test
    public void clockFollowsSeeksAndStopsWithThePlayer() {
        SongClock clock = new SongClock();
        clock.read(10, 1000, 1, true);
        assertEquals(60, clock.read(60, 1016, 1, true), 0);
        assertEquals(5, clock.read(5, 1032, 1, true), 0);
        assertEquals(5.1f, clock.read(5.1f, 1048, 1, false), 0);
        for (long ms = 1064; ms < 1500; ms += 16) // a stalled player
            assertTrue(clock.read(5.1f, ms, 1, true) <= 5.1f + SongClock.AHEAD + 0.001f);
    }

    @Test
    public void theOldSongsReportIsNotTakenForTheNewOne() {
        Leftover l = new Leftover();
        assertFalse(l.report("app", "a", 0, 1000, 100000, 101000));
        assertTrue(l.report("app", "b", 0, 1000, 100500, 101500));
        assertTrue(l.report("app", "b", 0, 1000, 109000, 110000));
        assertFalse(l.report("app", "b", 200, 110000, 400, 110200));
    }

    @Test
    public void anOldPositionWithAFreshStampIsDoubtedToo() {
        Leftover l = new Leftover();
        l.report("app", "a", 0, 1000, 100000, 101000);
        assertTrue(l.report("app", "b", 100300, 101300, 100300, 101300));
        assertFalse(l.report("app", "b", 0, 102000, 100, 102100));
    }

    @Test
    public void reportsAboutTheNewSongAreBelieved() {
        Leftover l = new Leftover();
        l.report("app", "a", 0, 1000, 100000, 101000);
        assertFalse(l.report("app", "b", 0, 101200, 100, 101300));
        // another player is not a skip
        assertFalse(l.report("other", "c", 0, 101200, 50000, 151200));
    }

    @Test
    public void aSongRenamedWhilePlayingKeepsItsName() {
        Rename r = new Rename();
        assertEquals("a", r.title("app", "x", "a", 200000, 200, 1000));
        assertEquals("a", r.title("app", "x", "a (live)", 200000, 4000, 5000));
        assertEquals("a", r.title("app", "x", "a (live)", 200000, 30000, 31000));
        // another running time is another song
        assertEquals("b", r.title("app", "x", "b", 180000, 30500, 31500));
    }

    @Test
    public void aSkipIsNotTakenForARename() {
        Rename r = new Rename();
        r.title("app", "x", "a", 200000, 100000, 1000);
        // same artist and running time, the old position still showing, then the new one
        assertEquals("a", r.title("app", "x", "b", 200000, 100500, 1500));
        assertEquals("b", r.title("app", "x", "b", 200000, 300, 1800));
        // the new title first, its running time a moment later
        assertEquals("b", r.title("app", "x", "c", 200000, 50000, 60000));
        assertEquals("c", r.title("app", "x", "c", 150000, 50100, 60100));
        // without a running time there is nothing to go by
        r.title("app", "x", "d", 0, 50000, 70000);
        assertEquals("e", r.title("app", "x", "e", 0, 51000, 71000));
    }

    @Test
    public void anArtistChangingMidSongDoesNotStartItOver() {
        Rename r = new Rename();
        r.title("app", "x", "a", 200000, 200, 1000);
        assertEquals("a", r.title("app", "a - x", "first line", 200000, 8000, 9000));
        assertEquals("x", r.artist());
        // an artist that was missing is worth having
        r.title("app", "", "b", 180000, 100, 20000);
        assertEquals("b", r.title("app", "y", "b", 180000, 5000, 25000));
        assertEquals("y", r.artist());
    }

    @Test
    public void searchingIsAPageWithNothingTypedYet() {
        assertTrue(Lrc.placeholder(Lrc.SEARCHING));
        assertTrue(Song.STAMP.matcher(Lrc.SEARCHING).find());
        assertTrue(Match.sameEdit(0, 200) && Match.sameEdit(203, 200));
        assertFalse(Match.sameEdit(207, 200));
    }

    @Test
    public void lyricsSavedInTheCacheFolderAreBroughtAlong() throws Exception {
        File root = File.createTempFile("lyrics", "");
        assertTrue(root.delete() && root.mkdirs());
        File from = new File(root, "cache"), to = new File(root, "files");
        assertTrue(from.mkdirs() && new File(from, "1a.v2").createNewFile());
        LyricStore.adopt(from, to);
        assertTrue(new File(to, "1a.v2").isFile());
        assertFalse(new File(from, "1a.v2").exists());
        LyricStore.adopt(new File(root, "missing"), to); // nothing to bring is fine
    }

    private static List<Song.Row> lines(int n, float gap) {
        List<Song.Row> rows = new ArrayList<Song.Row>();
        for (int i = 0; i < n; i++) rows.add(new Song.Row(i * gap, 0, "la la la la la la la la"));
        return rows;
    }

    @Test
    public void paceComesFromTheSong() {
        assertEquals(0.225f, Song.pace(lines(10, 2)), 0.001f);
        assertEquals(0.45f, Song.pace(lines(10, 4)), 0.001f);
        assertEquals(Song.PACE, Song.pace(lines(4, 2)), 0); // too little to go by
    }

    @Test
    public void aWordIsTypedSoonAfterItIsSung() {
        List<String> words = Arrays.asList("Counting", " every", " window", " tonight");
        List<Float> at = Arrays.asList(1f, 1.5f, 2f, 2.5f);
        for (int n = 0; n < 40; n++) {
            List<Float> letters = new ArrayList<Float>();
            for (Wrap.Row row : Wrap.layout(words, at, n, 0.5f))
                for (int i = row.from; i < row.to; i++)
                    if (row.text.charAt(i) != ' ') letters.add(row.times.get(i));
            int end = 0;
            for (int i = 0; i < words.size(); i++) {
                end += words.get(i).trim().length();
                assertTrue(words.get(i) + " #" + n, letters.get(end - 1) <= at.get(i) + 0.3f);
            }
        }
    }

    @Test
    public void lettersAreTypedOneByOneWhileTheWordIsSung() {
        List<String> words = Arrays.asList("Counting", " every", " window", " tonight");
        List<Float> at = Arrays.asList(1f, 1.5f, 2f, 2.5f);
        List<Float> on = new ArrayList<Float>(), spans = new ArrayList<Float>();
        Song.spell(words, at, 3.5f, 0.3f, on, spans);
        for (int n = 0; n < 40; n++) {
            List<Float> letters = new ArrayList<Float>();
            for (Wrap.Row row : Wrap.layout(words, on, spans, n, 0.5f))
                for (int i = row.from; i < row.to; i++)
                    if (row.text.charAt(i) != ' ') letters.add(row.times.get(i));
            int from = 0;
            for (int i = 0; i < words.size(); i++) {
                String at0 = words.get(i) + " #" + n;
                int end = from + words.get(i).trim().length();
                assertEquals(at0, at.get(i), letters.get(from), Song.EARLY + 0.01f);
                for (int k = from + 1; k < end; k++)
                    assertTrue(at0, letters.get(k) > letters.get(k - 1));
                assertTrue(at0, letters.get(end - 1) < (i + 1 < words.size() ? at.get(i + 1) : 3.5f));
                from = end;
            }
        }
    }

    @Test
    public void wordsUnderOneStampAreStillTypedInTurn() {
        List<Float> on = new ArrayList<Float>(), spans = new ArrayList<Float>();
        Song.spell(Arrays.asList("hold", " on"), Arrays.asList(1f, 1f), 2f, 0.4f, on, spans);
        assertTrue(on.get(1) >= on.get(0) + spans.get(0));
        assertTrue(on.get(1) + spans.get(1) < 2f);
    }

    @Test
    public void fillerIsLeftOutRatherThanFlashedIn() {
        String[] block = {"let x = 1;"};
        assertNull(Rust.typing(block, 0, 12 * 0.015f));
        assertNotNull(Rust.typing(block, 0, 12 * 0.025f));
    }
}
