package com.tiktok.lyrics;

import java.io.*;

/**
 * Lyrics the user imported or tapped out. They outrank every other source and are never evicted.
 * No Android classes in here.
 */
final class Mine {
    private final File dir;

    Mine(File dir) {
        this.dir = dir;
    }

    private File file(String key) {
        return new File(dir, Integer.toHexString(key.hashCode()) + ".lrc");
    }

    /** null when there are none for this song. The first line of a file is the song it belongs to. */
    String load(String key) {
        File f = file(key);
        if (!f.isFile()) return null;
        try {
            BufferedReader in = new BufferedReader(new InputStreamReader(new FileInputStream(f), "UTF-8"));
            try {
                if (!key.equals(in.readLine())) return null;
                StringBuilder b = new StringBuilder();
                char[] buf = new char[4096];
                for (int n; (n = in.read(buf)) > 0; ) b.append(buf, 0, n);
                return b.toString();
            } finally {
                in.close();
            }
        } catch (IOException e) {
            return null;
        }
    }

    /** False when they could not be written; what was saved before is then still there. */
    boolean save(String key, String lyrics) {
        dir.mkdirs();
        File temp = new File(dir, file(key).getName() + ".new");
        try {
            Writer out = new OutputStreamWriter(new FileOutputStream(temp), "UTF-8");
            try {
                out.write(key);
                out.write('\n');
                out.write(lyrics);
            } finally {
                out.close();
            }
        } catch (IOException e) {
            temp.delete();
            return false;
        }
        return temp.renameTo(file(key));
    }

    void forget(String key) {
        if (load(key) != null) file(key).delete();
    }
}
