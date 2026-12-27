package com.tiktok.lyrics;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.audiofx.Visualizer;
import android.os.SystemClock;

/**
 * Reads the sound being played as band levels. It taps the playback, not the microphone, but
 * Android files that under the microphone permission.
 */
final class Ear {
    private static final long SILENCE_MS = 3000, RETRY_MS = 2000;
    private final Context context;
    private final float[] bands = new float[Beat.BANDS];
    private Visualizer tap;
    private byte[] fft;
    private int session = -1;
    private long retryAt, heardAt;
    String problem; // why nothing can be heard, null while it works

    Ear(Context context) {
        this.context = context;
    }

    /**
     * The levels of an audio session right now; 0 is everything the phone plays, -1 is nothing.
     * Null when it cannot be heard. While not playing the levels are all zero.
     */
    float[] hear(int wanted, boolean playing) {
        long now = SystemClock.uptimeMillis();
        if (wanted != session) {
            close();
            session = wanted;
            problem = null;
        }
        if (wanted < 0) return null;
        if (tap == null && !open(now)) return null;
        if (!playing) {
            heardAt = now;
            for (int i = 0; i < bands.length; i++) bands[i] = 0;
            return bands;
        }
        try {
            if (tap.getFft(fft) == Visualizer.SUCCESS) {
                for (int i = 2; i < fft.length; i++)
                    if (fft[i] != 0) {
                        heardAt = now;
                        break;
                    }
                Beat.bands(fft, tap.getSamplingRate() / 1000, bands); // the rate comes in millihertz
            }
        } catch (RuntimeException e) {
            drop(); // the audio service let go of it; opened again shortly
            return null;
        }
        if (now - heardAt < SILENCE_MS) {
            problem = null;
            return bands;
        }
        problem = "No sound reaches the app, so the light follows the words";
        return null;
    }

    private boolean open(long now) {
        if (now < retryAt) return false;
        retryAt = now + RETRY_MS;
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            problem = "Without the microphone permission the light follows the words, not the sound";
            return false;
        }
        try {
            tap = new Visualizer(session);
            tap.setEnabled(false); // the capture size only changes while it is off
            fft = new byte[Visualizer.getCaptureSizeRange()[1]];
            tap.setCaptureSize(fft.length);
            tap.setEnabled(true);
        } catch (RuntimeException e) {
            drop();
            problem = "This phone won't let the app hear the music, so the light follows the words";
            return false;
        }
        heardAt = now;
        return true;
    }

    private void drop() {
        if (tap != null) tap.release();
        tap = null;
    }

    /** Lets go of the sound; the next hear() opens it again at once. */
    void close() {
        drop();
        retryAt = 0;
    }
}
