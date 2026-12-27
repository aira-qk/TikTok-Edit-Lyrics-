package com.tiktok.lyrics;

import android.content.*;
import android.media.*;

/** Pauses the app's own playback when headphones come out or another app takes the sound. */
class AudioGuard {
    final Runnable pause;
    private final Context context;
    private final AudioManager audio;
    private final AudioFocusRequest focus;
    private final BroadcastReceiver noisy = new BroadcastReceiver() {
        public void onReceive(Context c, Intent i) { pause.run(); }
    };
    private boolean held;

    AudioGuard(Context context, final Runnable pause) {
        this.context = context;
        this.pause = pause;
        audio = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setOnAudioFocusChangeListener(new AudioManager.OnAudioFocusChangeListener() {
                    public void onAudioFocusChange(int change) {
                        if (change == AudioManager.AUDIOFOCUS_LOSS
                                || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) pause.run();
                    }
                }).build();
    }

    /** False when the system refuses the sound, for example during a call. */
    boolean start() {
        if (!held) {
            context.registerReceiver(noisy, new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY));
            held = true;
        }
        return audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
    }

    void stop() {
        if (!held) return;
        context.unregisterReceiver(noisy);
        audio.abandonAudioFocusRequest(focus);
        held = false;
    }
}
