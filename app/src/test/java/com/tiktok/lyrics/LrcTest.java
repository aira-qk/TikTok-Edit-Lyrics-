package com.tiktok.lyrics;

import static org.junit.Assert.*;

import java.io.File;
import java.util.Arrays;
import org.junit.Test;

public class LrcTest {
    @Test
    public void takesStampsAndTagsOffLines() {
        String lrc = "[ar:Someone]\n[00:01.00]<00:01.00>paper <00:01.50>boats\r\n[00:02.00][00:09.00] v2: on the river\n"
                + "[00:03.00]\nplain line";
        assertEquals(Arrays.asList("paper boats", "on the river", "plain line"), Lrc.lines(lrc));
        assertTrue(Lrc.timed(lrc));
        assertFalse(Lrc.timed("plain line"));
        assertFalse(Lrc.usable("[ar:Someone]\n"));
        assertFalse(Lrc.usable("abc\u0000def"));
        assertTrue(Lrc.placeholder("[00:00.50]searching lrclib"));
        assertFalse(Lrc.placeholder("[00:00.50]one\n[00:02.00]two"));
    }

    @Test
    public void writesStamps() {
        assertEquals("[00:00.000]", Lrc.stamp(-1));
        assertEquals("[01:02.345]", Lrc.stamp(62.345f));
        assertEquals("[10:00.000]", Lrc.stamp(599.9999f));
    }

    @Test
    public void readsByteOrderMarks() throws Exception {
        assertEquals("hi", Lrc.decode(new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF, 'h', 'i'}));
        assertEquals("hi", Lrc.decode("\uFEFFhi".getBytes("UTF-16LE")));
        assertEquals("hi", Lrc.decode("\uFEFFhi".getBytes("UTF-16BE")));
    }

    @Test
    public void tapsBuildAFile() {
        Lrc.Taps taps = new Lrc.Taps(Arrays.asList("one", "two"));
        assertFalse(taps.pause(0.5f)); // no break before the first line
        assertTrue(taps.tap(1));
        assertTrue(taps.pause(2));
        assertFalse(taps.pause(2.5f));
        assertTrue(taps.tap(1.5f)); // never earlier than the row before
        assertFalse(taps.tap(9));
        assertEquals("[00:01.000]one\n[00:02.000]\n[00:02.000]two\n", taps.build());
        assertTrue(taps.undo());
        assertTrue(taps.undo());
        assertEquals(1, taps.done());
        assertEquals("two", taps.line(0));
        assertEquals("one", taps.line(-1));
        taps.clear();
        assertFalse(taps.undo());
        assertEquals("", taps.build());
    }

    @Test
    public void keepsOwnLyricsPerSong() throws Exception {
        File dir = File.createTempFile("mine", "");
        assertTrue(dir.delete());
        Mine mine = new Mine(dir);
        assertNull(mine.load("a|b"));
        assertTrue(mine.save("a|b", "[00:01.00]one\n"));
        assertTrue(mine.save("a|b", "[00:01.00]two\n"));
        assertEquals("[00:01.00]two\n", mine.load("a|b"));
        assertNull(mine.load("c|d"));
        mine.forget("a|b");
        assertNull(mine.load("a|b"));
        dir.delete();
    }
}
