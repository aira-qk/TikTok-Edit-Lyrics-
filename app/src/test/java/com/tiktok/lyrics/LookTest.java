package com.tiktok.lyrics;

import static org.junit.Assert.*;

import java.io.*;
import java.util.*;
import org.junit.Test;

public class LookTest {
    /** The list the app ships. Build tools differ in working directory, so search upwards from this class. */
    private static List<Look.Entry> list() throws Exception {
        File dir = new File(LookTest.class.getResource("LookTest.class").toURI());
        for (; dir != null; dir = dir.getParentFile()) {
            File f = new File(dir, "src/main/assets/looks.txt");
            if (!f.isFile()) continue;
            Reader r = new InputStreamReader(new FileInputStream(f), "UTF-8");
            try {
                return Look.parse(r);
            } finally {
                r.close();
            }
        }
        throw new IOException("looks.txt not found above the test classes");
    }

    private static int red(int rgb) {
        return rgb >> 16 & 255;
    }

    private static int blue(int rgb) {
        return rgb & 255;
    }

    /** A 48x48 "cover" made of equal bands. */
    private static int[] cover(int... bands) {
        int[] px = new int[48 * 48];
        for (int i = 0; i < px.length; i++) px[i] = 0xFF000000 | bands[i * bands.length / px.length];
        return px;
    }

    @Test
    public void matchesAlbumsThroughEditionsAndUploaderNames() throws Exception {
        List<Look.Entry> list = list();
        assertEquals("Three Cheers for Sweet Revenge", Look.pick(list, "My Chemical Romance - Topic",
                "Three Cheers for Sweet Revenge (Deluxe Edition)", "Alternative", null).name);
        assertEquals("Danger Days", Look.pick(list, "My Chemical Romance",
                "Danger Days: The True Lives of the Fabulous Killjoys", "", null).name);
        assertEquals("Collide with the Sky",
                Look.pick(list, "PIERCE THE VEIL", "Collide With The Sky", "", null).name);
        assertEquals("Riot!", Look.pick(list, "Paramore", "Riot!", "", null).name);
        assertEquals("Paramore", Look.pick(list, "Paramore", "Some Single", "", null).name);
    }

    @Test
    public void colorsFollowTheBand() throws Exception {
        List<Look.Entry> list = list();
        Look revenge = Look.pick(list, "My Chemical Romance", "Three Cheers for Sweet Revenge", "", null);
        for (int i = 0; i < 2; i++) assertTrue(red(revenge.colors[i]) > blue(revenge.colors[i]) + 40);
        for (String album : new String[]{"A Flair for the Dramatic", "Selfish Machines", "Collide with the Sky",
                "Misadventures", "The Jaws of Life", "Something New"}) {
            Look veil = Look.pick(list, "Pierce the Veil", album, "", null);
            for (int i = 0; i < 2; i++) assertTrue(album, blue(veil.colors[i]) > red(veil.colors[i]) + 40);
        }
    }

    @Test
    public void readsColorsOffAnUnlistedCover() throws Exception {
        Look seen = Look.pick(list(), "My Chemical Romance", "An Unlisted Record", "",
                cover(0x101010, 0x1040C0, 0x1040C0));
        assertEquals("An Unlisted Record", seen.name);
        assertTrue(blue(seen.colors[0]) > red(seen.colors[0]) + 40);
        assertEquals(Look.PETALS, seen.effect); // still the band's own effect

        Look grey = Look.fromCover("x", Look.NOTES, cover(0x000000, 0xFFFFFF, 0x808080));
        for (int i = 0; i < 5; i++) assertTrue(Math.abs(red(grey.colors[i]) - blue(grey.colors[i])) < 24);
    }

    @Test
    public void everyAccentReadsOnItsBackground() throws Exception {
        ArrayList<Look> looks = new ArrayList<Look>();
        for (Look.Entry e : list()) looks.add(e.look);
        for (String g : new String[]{"Alternative", "Pop", "K-Pop", "Metal", "Punk", "Hip-Hop/Rap", "R&B/Soul",
                "Electronic", "Country", "Singer/Songwriter", "Jazz", "Classical", "Reggae", "Indie Rock", "Rock"}) {
            Look l = Look.genre(g);
            assertNotNull(g, l);
            looks.add(l);
        }
        Random r = new Random(1);
        for (int i = 0; i < 100; i++)
            looks.add(Look.fromCover("x", Look.NOTES,
                    cover(r.nextInt(0x1000000), r.nextInt(0x1000000), r.nextInt(0x1000000))));
        for (Look l : looks) {
            double back = Look.luminance(l.colors[Look.BACK]) + 0.05;
            for (int i = 0; i < 5; i++)
                assertTrue(l.name + " accent " + i, (Look.luminance(l.colors[i]) + 0.05) / back >= 4.5);
        }
    }

    @Test
    public void genreOrderAndGaps() {
        assertEquals(Look.RAIN, Look.genre("Pop Punk").effect);
        assertEquals(Look.STARS, Look.genre("Indie Pop").effect);
        assertEquals(Look.CONFETTI, Look.genre("K-Pop").effect);
        assertNull(Look.genre(""));
        assertNull(Look.genre("Spoken Word"));
    }

    @Test
    public void unknownArtistsKeepTheirOwnColors() throws Exception {
        List<Look.Entry> list = list();
        Look first = Look.pick(list, "The Lamps", "", "", null);
        assertTrue(first.same(Look.pick(list, "The Lamps", "", "", null)));
        assertFalse(Arrays.equals(first.colors, Look.pick(list, "Night Trains", "", "", null).colors));
        assertEquals("", Look.pick(list, "unknown artist", "", "", null).name);
    }

    @Test
    public void picksTheStudioAlbumOverCompilationsAndLiveTakes() throws Exception {
        List<Look.Entry> list = list();
        List<String[]> records = Arrays.asList(
                new String[]{"My Chemical Romance", "Helena", "May Death Never Stop You", ""},
                new String[]{"My Chemical Romance", "Helena (Live)", "Three Cheers for Sweet Revenge (Deluxe)", ""},
                new String[]{"Other Band", "Helena", "Three Cheers for Sweet Revenge", ""},
                new String[]{"My Chemical Romance", "Helena", "Three Cheers for Sweet Revenge", ""});
        assertEquals(3, Look.best(list, "My Chemical Romance", "Helena", "", records));
        assertEquals(0, Look.best(list, "My Chemical Romance", "Helena", "May Death Never Stop You", records));
        assertEquals(-1, Look.best(list, "My Chemical Romance", "Not That One", "", records));
    }

    @Test
    public void asksOnlyForWhatIsMissing() throws Exception {
        List<Look.Entry> list = list();
        assertFalse(Look.wantsMore(list, "My Chemical Romance", "The Black Parade", "", false));
        assertTrue(Look.wantsMore(list, "My Chemical Romance", "", "", true));
        assertFalse(Look.wantsMore(list, "The Lamps", "First Album", "Rock", true));
    }

    @Test
    public void rejectsABadLine() throws Exception {
        try {
            Look.parse(new StringReader("# fine\nBand | Album | petals | 123456"));
            fail();
        } catch (IOException expected) {
            assertTrue(expected.getMessage().startsWith("line 2"));
        }
    }

    @Test
    public void namesColorsForTheHeaders() {
        assertEquals("Red", Look.colorName(0xFF3B3B));
        assertEquals("Sky", Look.colorName(0x7CC8FF));
        assertEquals("White", Look.colorName(0xFFFFFF));
    }
}
