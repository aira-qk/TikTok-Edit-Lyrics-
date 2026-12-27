package com.tiktok.lyrics;

import android.app.Notification;
import android.content.ComponentName;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.media.MediaDescription;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import java.util.*;

/** Watches the other apps that play music, through their media sessions and notifications. */
final class Players {
    /** What another app is playing at this moment. */
    static final class Now {
        String app;
        LyricStore.Ask song;
        String line;                // the lyric line, when the player writes those into the title
        String genre = "";          // as the player tags it, usually empty
        Bitmap cover;               // the artwork it publishes, if any
        PlaybackState state;        // always carries a usable position
        MediaController controller; // null when only a notification tells about it
        final ArrayList<LyricStore.Ask> next = new ArrayList<LyricStore.Ask>();
    }

    interface Watcher {
        void playing(Now now);
    }

    private static final int AHEAD = 3;

    private final Context context;
    private final Watcher watcher;
    private final MediaSessionManager sessions;
    private final ComponentName service;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final HashMap<MediaSession.Token, MediaController> watched =
            new HashMap<MediaSession.Token, MediaController>();
    private MediaSession.Token current;
    private boolean on;
    private final Match.Feed feed = new Match.Feed();
    // for players that report no position, or no time for it
    private String heardTrack = "";
    private long heard, seen, reported, reportedAt;
    private int reportedState;
    private boolean wasPlaying;
    private Leftover leftover = new Leftover();
    private Rename rename = new Rename();
    private String lastSaid = "";

    private final Runnable scan = new Runnable() {
        public void run() { scan(); }
    };
    private final Runnable tick = new Runnable() { // backstop for players that send no events
        public void run() {
            if (!on) return;
            scan();
            ui.postDelayed(this, 1000);
        }
    };
    private final Runnable ping = new Runnable() {
        public void run() { soon(); }
    };
    private final MediaSessionManager.OnActiveSessionsChangedListener sessionList =
            new MediaSessionManager.OnActiveSessionsChangedListener() {
                public void onActiveSessionsChanged(List<MediaController> controllers) { soon(); }
            };
    private final MediaController.Callback events = new MediaController.Callback() {
        @Override
        public void onPlaybackStateChanged(PlaybackState state) { soon(); }

        @Override
        public void onMetadataChanged(MediaMetadata metadata) { soon(); }

        @Override
        public void onQueueChanged(List<MediaSession.QueueItem> queue) { soon(); }

        @Override
        public void onSessionDestroyed() { soon(); }
    };

    Players(Context context, Watcher watcher) {
        this.context = context;
        this.watcher = watcher;
        sessions = (MediaSessionManager) context.getSystemService(Context.MEDIA_SESSION_SERVICE);
        service = new ComponentName(context, Listener.class);
    }

    /** False while this app has no notification access. */
    boolean start() {
        if (on) return true;
        try {
            sessions.addOnActiveSessionsChangedListener(sessionList, service, ui);
        } catch (SecurityException e) {
            return false;
        }
        on = true;
        Listener.changed = ping;
        // ask the system to bind the listener if it has not done so yet
        if (!Listener.connected) NotificationListenerService.requestRebind(service);
        ui.post(tick);
        return true;
    }

    void stop() {
        if (!on) return;
        on = false;
        if (Listener.changed == ping) Listener.changed = null;
        sessions.removeOnActiveSessionsChangedListener(sessionList);
        for (MediaController c : watched.values()) c.unregisterCallback(events);
        watched.clear();
        ui.removeCallbacksAndMessages(null);
        current = null;
        heardTrack = "";
        leftover = new Leftover();
        rename = new Rename();
    }

    private void soon() {
        ui.removeCallbacks(scan);
        if (on) ui.post(scan);
    }

    /** Listens to exactly these sessions. */
    private void watch(Map<MediaSession.Token, MediaController> all) {
        Iterator<Map.Entry<MediaSession.Token, MediaController>> old = watched.entrySet().iterator();
        while (old.hasNext()) {
            Map.Entry<MediaSession.Token, MediaController> e = old.next();
            if (all.containsKey(e.getKey())) continue;
            e.getValue().unregisterCallback(events);
            old.remove();
        }
        for (Map.Entry<MediaSession.Token, MediaController> e : all.entrySet()) {
            if (watched.containsKey(e.getKey())) continue;
            e.getValue().registerCallback(events, ui);
            watched.put(e.getKey(), e.getValue());
        }
    }

    private void scan() {
        if (!on) return;
        LinkedHashMap<MediaSession.Token, MediaController> all =
                new LinkedHashMap<MediaSession.Token, MediaController>();
        try {
            for (MediaController c : sessions.getActiveSessions(service)) all.put(c.getSessionToken(), c);
        } catch (SecurityException e) {
            return;
        }
        // a session an app never marked active still shows as the token on its notification
        for (StatusBarNotification n : Listener.MEDIA.values()) {
            MediaSession.Token t = token(n.getNotification());
            if (t != null && !all.containsKey(t)) all.put(t, new MediaController(context, t));
        }
        watch(all);

        Now now = null;
        PlaybackState raw = null;
        MediaSession.Token token = null;
        boolean shownPlaying = false;
        int top = -1;
        MediaMetadata picked = null; // of the session chosen, for its artwork and genre
        for (MediaSession.Token t : all.keySet()) {
            MediaController c = watched.get(t);
            if (c.getPackageName().equals(context.getPackageName())) continue;
            PlaybackState s = c.getPlaybackState();
            MediaMetadata d = c.getMetadata();
            String title = text(d, MediaMetadata.METADATA_KEY_TITLE, MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
            String artist = text(d, MediaMetadata.METADATA_KEY_ARTIST, MediaMetadata.METADATA_KEY_ALBUM_ARTIST,
                    MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE, MediaMetadata.METADATA_KEY_AUTHOR);
            if (title.length() == 0) { // some players only fill in their notification
                Notification n = notification(c.getPackageName());
                if (n != null) {
                    title = extra(n, Notification.EXTRA_TITLE);
                    artist = extra(n, Notification.EXTRA_TEXT);
                }
            }
            if (title.length() == 0) continue;
            boolean playing = s != null && s.getState() == PlaybackState.STATE_PLAYING;
            int rank = (playing ? 4 : 0) + (t.equals(current) ? 2 : 0) + (s != null ? 1 : 0);
            if (rank <= top) continue;
            top = rank;
            token = t;
            raw = s;
            picked = d;
            long ms = d == null ? 0 : d.getLong(MediaMetadata.METADATA_KEY_DURATION);
            now = new Now();
            now.app = c.getPackageName();
            now.controller = c;
            now.song = new LyricStore.Ask(title, artist,
                    text(d, MediaMetadata.METADATA_KEY_ALBUM), ms > 0 ? ms / 1000f : 0);
        }
        // players with a media notification but no session at all
        for (StatusBarNotification n : Listener.MEDIA.values()) {
            Notification x = n.getNotification();
            if (token(x) != null || n.getPackageName().equals(context.getPackageName())) continue;
            boolean playing = (x.flags & Notification.FLAG_ONGOING_EVENT) != 0;
            String title = extra(x, Notification.EXTRA_TITLE);
            if (title.length() == 0 || (playing ? 4 : 0) <= top) continue;
            top = playing ? 4 : 0;
            token = null;
            raw = null;
            picked = null;
            shownPlaying = playing;
            now = new Now();
            now.app = n.getPackageName();
            now.song = new LyricStore.Ask(title, extra(x, Notification.EXTRA_TEXT), "", 0);
        }
        if (now == null) return;
        current = token;
        // Some players write each lyric line into the title and keep "Song - Singer" in the artist
        // field. The record is what stays put meanwhile, so the clock must not restart with each line.
        LyricStore.Ask told = now.song; // as the player has it now
        long reached = reached(raw);
        note(now.app, told, reached);
        // renamed while playing: the clock, page and lookup stay with the first names
        String title = rename.title(now.app, told.artist, told.title,
                Math.round(told.seconds * 1000.0), reached, SystemClock.elapsedRealtime());
        String artist = rename.artist();
        boolean line = Match.packed(told.artist) != null
                && feed.line(now.app + "|" + told.artist + "|" + Math.round(told.seconds), told.title);
        String[] named = Match.packed(artist);
        if (line) now.line = told.title;
        if (line && named != null)
            now.song = new LyricStore.Ask(named[0], named[1], told.album, told.seconds);
        else if (!title.equals(told.title) || !artist.equals(told.artist))
            now.song = new LyricStore.Ask(title, artist, told.album, told.seconds);
        String record = now.app + "|" + artist + "|"
                + (named == null ? title : String.valueOf(Math.round(told.seconds)));
        String name = named == null ? title : artist; // changes only with the song
        now.state = steady(raw, now.app, name, record, shownPlaying);
        if (now.controller != null) upNext(now.controller, raw, now.song.title, now.next);
        now.genre = text(picked, MediaMetadata.METADATA_KEY_GENRE);
        now.cover = cover(picked, now.app);
        watcher.playing(now);
    }

    /** The artwork the player publishes, or failing that the picture on its notification. */
    private Bitmap cover(MediaMetadata d, String app) {
        String[] keys = {MediaMetadata.METADATA_KEY_ALBUM_ART, MediaMetadata.METADATA_KEY_ART,
                MediaMetadata.METADATA_KEY_DISPLAY_ICON};
        for (int i = 0; d != null && i < keys.length; i++) {
            Bitmap art = d.getBitmap(keys[i]);
            if (art != null) return art;
        }
        Notification n = notification(app);
        Icon icon = n == null ? null : n.getLargeIcon();
        if (icon == null) return null;
        try {
            Drawable drawable = icon.loadDrawable(context);
            return drawable instanceof BitmapDrawable ? ((BitmapDrawable) drawable).getBitmap() : null;
        } catch (RuntimeException gone) { // the icon can point into an app we may not read
            return null;
        }
    }

    /** Logs each change in what the player says, to tell what it does when something looks wrong. */
    private void note(String app, LyricStore.Ask told, long reached) {
        String said = app + " | " + told.title + " | " + told.artist + " | " + told.seconds + " s";
        if (said.equals(lastSaid)) return;
        lastSaid = said;
        Log.i("Lyrics", "player: " + said + ", at " + reached + " ms");
    }

    /** Where the song is in ms, by the player's report or, without one, by how long we have heard it. */
    private long reached(PlaybackState s) {
        long t = SystemClock.elapsedRealtime();
        if (s == null || s.getPosition() < 0) return heard + (wasPlaying ? t - seen : 0);
        long at = s.getLastPositionUpdateTime();
        if (s.getState() != PlaybackState.STATE_PLAYING || at <= 0) return s.getPosition();
        float speed = s.getPlaybackSpeed() > 0 ? s.getPlaybackSpeed() : 1;
        return s.getPosition() + (long) ((t - at) * speed);
    }

    /** A state whose position can always be extrapolated. */
    private PlaybackState steady(PlaybackState s, String app, String name, String track,
                                 boolean shownPlaying) {
        long t = SystemClock.elapsedRealtime();
        if (!track.equals(heardTrack)) {
            heardTrack = track;
            heard = 0;
            reportedAt = 0;
        } else if (wasPlaying) heard += t - seen;
        seen = t;
        int state = s != null ? s.getState()
                : shownPlaying ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED;
        wasPlaying = state == PlaybackState.STATE_PLAYING;
        long position = s == null ? -1 : s.getPosition();
        long at = s == null ? 0 : s.getLastPositionUpdateTime();
        float speed = s != null && s.getPlaybackSpeed() > 0 ? s.getPlaybackSpeed() : 1;
        long reached = wasPlaying && at > 0 ? position + (long) ((t - at) * speed) : position;
        // just after a skip the position can still be the old song's: count from the change instead
        if (leftover.report(app, name, position, at, reached, t)) position = -1;
        if (position < 0) { // unknown: count the time we have heard of this song
            position = heard;
            at = t;
        } else if (at <= 0) { // no time stamp: use when we first saw this position
            if (reportedAt == 0 || position != reported || state != reportedState) {
                reported = position;
                reportedState = state;
                reportedAt = t;
            }
            at = reportedAt;
        }
        return new PlaybackState.Builder().setState(state, position, speed, at).build();
    }

    /** The songs after this one, when the player publishes its queue. */
    private static void upNext(MediaController c, PlaybackState s, String title, List<LyricStore.Ask> out) {
        List<MediaSession.QueueItem> queue = c.getQueue();
        if (queue == null) return;
        int at = -1;
        for (int i = 0; s != null && at < 0 && i < queue.size(); i++)
            if (queue.get(i).getQueueId() == s.getActiveQueueItemId()) at = i;
        for (int i = 0; at < 0 && i < queue.size(); i++) {
            CharSequence name = queue.get(i).getDescription().getTitle();
            if (name != null && title.equals(name.toString())) at = i;
        }
        for (int i = at + 1; at >= 0 && i <= at + AHEAD && i < queue.size(); i++) {
            MediaDescription d = queue.get(i).getDescription();
            if (d.getTitle() == null) continue;
            out.add(new LyricStore.Ask(d.getTitle().toString(),
                    d.getSubtitle() == null ? "" : d.getSubtitle().toString(), "", 0));
        }
    }

    private static MediaSession.Token token(Notification n) {
        Object t = n.extras.get(Notification.EXTRA_MEDIA_SESSION);
        return t instanceof MediaSession.Token ? (MediaSession.Token) t : null;
    }

    private static Notification notification(String app) {
        for (StatusBarNotification n : Listener.MEDIA.values())
            if (n.getPackageName().equals(app)) return n.getNotification();
        return null;
    }

    private static String extra(Notification n, String key) {
        CharSequence v = n.extras.getCharSequence(key);
        return v == null ? "" : v.toString().trim();
    }

    private static String text(MediaMetadata d, String... keys) {
        for (int i = 0; d != null && i < keys.length; i++) {
            CharSequence v = d.getText(keys[i]);
            if (v != null && v.toString().trim().length() > 0) return v.toString().trim();
        }
        return "";
    }
}
