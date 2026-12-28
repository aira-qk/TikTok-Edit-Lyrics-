package com.tiktok.lyrics;

import android.content.ContentUris;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.util.Log;
import android.view.Surface;
import android.view.TextureView;
import android.widget.Toast;

/**
 * The song's music video, played without sound. One among the phone's own videos is picked the way
 * lyrics are picked. Failing that, the video is looked up online and handed to YouTube's player.
 * Either way it lies behind the code, where LyricView lays a veil over it.
 */
final class MusicVideo extends TextureView implements TextureView.SurfaceTextureListener {
    // further out of step than JUMP_MS it seeks, at most every SETTLE_MS; closer, it changes speed
    private static final int JUMP_MS = 1000, SETTLE_MS = 1500;
    // the parts of a music video that aren't music
    private static final String CUTS = "https://sponsor.ajay.app/api/skipSegments?categories="
            + "%5B%22music_offtopic%22%5D&videoID=";
    private static final int PATIENCE_MS = 1500; // how long to wait for a player to say the song's length
    private static final long KEEP_MS = 30L * 24 * 60 * 60 * 1000; // YouTube lets a result be kept 30 days
    // YouTube's oEmbed answer carries the video's true width and height, and needs no key
    private static final String SHAPE = "https://www.youtube.com/oembed?format=json&maxwidth=1920"
            + "&maxheight=1920&url=https%3A%2F%2Fwww.youtube.com%2Fwatch%3Fv%3D";

    private final Runnable changed; // the page needs drawing again
    private final YouTubeVideo online;
    private Surface surface;
    private MediaPlayer player;
    private Uri clip;
    private String song = ""; // the song the video was looked for
    private String title, artist;
    private float seconds; // its length when it was looked for, 0 if the player hadn't said
    private boolean ready, framed, looking, searched;
    private long soughtAt, since;
    private int search;
    private VideoSync.Cuts cuts = VideoSync.Cuts.NONE;
    private boolean seeking, landed, fixedPace; // a jump is under way, has just ended; speed can't change
    private int lead;                           // how long a jump takes on this phone, in ms
    private float speed = 1;
    private long pacedAt;
    boolean on;
    float intro, shift; // the user's own corrections for this song, in seconds

    MusicVideo(Context c, YouTubeVideo online, Runnable changed) {
        super(c);
        this.online = online;
        this.changed = changed;
        setOpaque(false);
        setSurfaceTextureListener(this);
    }

    /** Android's name for seeing the phone's videos. */
    static String access() {
        return Build.VERSION.SDK_INT >= 33 ? "android.permission.READ_MEDIA_VIDEO"
                : "android.permission.READ_EXTERNAL_STORAGE";
    }

    /** True when the phone's own video has a picture, or YouTube's player is up, behind the code. */
    boolean showing() {
        return on && (framed || online.loaded());
    }

    /** Lets go of the video, so the next frame looks again. */
    void forget() {
        song = "";
        clip = null;
        looking = searched = false;
        search++;
        cuts = VideoSync.Cuts.NONE;
        intro = shift = 0;
        close();
        online.clear();
    }

    private static SharedPreferences saved(Context c) {
        return c.getSharedPreferences("videos", Context.MODE_PRIVATE);
    }

    boolean hasKey() {
        return saved(getContext()).getString("key", "").length() > 0;
    }

    /** The user's YouTube API key; an empty one removes it. */
    void key(String key) {
        saved(getContext()).edit().putString("key", key.trim()).apply();
        forget();
    }

    /** The user's own choice of video for a song; an empty link goes back to searching. */
    void pin(Song s, String link) {
        String id = AudioDb.videoId(link), at = "link:" + Match.cacheKey(s.artist, s.title);
        String key = Match.cacheKey(s.artist, s.title); // corrections made for the old video go
        SharedPreferences.Editor edit = saved(getContext()).edit().remove("intro:" + key).remove("shift:" + key);
        if (id == null) edit.remove(at).apply();
        else edit.putString(at, id).apply();
        forget();
    }

    /** Adds to this song's corrections, positive moving the picture on, and remembers them. */
    void nudge(float introBy, float shiftBy) {
        if (song.length() == 0) return; // no song to save them under
        intro = Math.round((intro + introBy) * 10) / 10f;
        shift = Math.round((shift + shiftBy) * 10) / 10f;
        saved(getContext()).edit().putFloat("intro:" + song, intro).putFloat("shift:" + song, shift).apply();
        changed.run();
    }

    /** Called with every frame: looks for a new song's video, and keeps the video in step with it. */
    void sync(Song s, float at, boolean playing) {
        if (!on || s == null || s.title.equals("track")) { // nothing to search by
            if (song.length() > 0) forget();
            return;
        }
        String key = Match.cacheKey(s.artist, s.title);
        // players often send the running time after the title: a miss made without it gets another go
        boolean again = searched && seconds <= 0 && s.seconds > 0 && !looking && clip == null && !online.loaded();
        if (!key.equals(song) || again) {
            forget();
            song = key;
            intro = saved(getContext()).getFloat("intro:" + key, 0);
            shift = saved(getContext()).getFloat("shift:" + key, 0);
            since = SystemClock.uptimeMillis();
            postDelayed(changed, PATIENCE_MS + 100); // a paused page may not draw again by itself
        }
        if (!searched && (s.seconds > 0 || SystemClock.uptimeMillis() - since >= PATIENCE_MS)) {
            searched = true;
            title = s.title;
            artist = s.artist;
            seconds = s.seconds;
            look(true);
        }
        float there = cuts.at(at, s.seconds) + intro + shift; // the video's time for this moment
        online.sync(there, playing);
        if (ready) keepUp((int) (there * 1000), playing);
    }

    /** Holds the phone's own video at want ms: by speed when it is close, by seeking when it isn't. */
    private void keepUp(int want, boolean playing) {
        int length = player.getDuration();
        boolean run = playing && want >= 0 && want < length; // outside it, the first or last picture holds
        want = Math.max(0, Math.min(want, length));
        if (run != player.isPlaying()) {
            if (run) player.start();
            else player.pause();
        }
        long now = SystemClock.uptimeMillis();
        if (seeking && now - soughtAt < 4000) return; // where it is says nothing until it has landed
        seeking = false;
        int ahead = player.getCurrentPosition() - want;
        if (landed && run) { // what the last jump fell short by is how long a jump takes here
            landed = false;
            if (Math.abs(ahead) < 3000) lead = Math.max(0, Math.min(3000, lead - ahead));
        }
        if (Math.abs(ahead) > (run ? JUMP_MS : 150) && now - soughtAt > (run ? SETTLE_MS : 300)) {
            soughtAt = now;
            seeking = true;
            player.seekTo(run ? Math.min(want + lead, length) : want, MediaPlayer.SEEK_CLOSEST);
        } else if (run && Math.abs(ahead) <= JUMP_MS) pace(VideoSync.speed(ahead));
    }

    /** Runs the picture a little fast or slow; it has no sound to bend. */
    private void pace(float wanted) {
        long now = SystemClock.uptimeMillis();
        boolean close = wanted == 1 ? speed == 1 : Math.abs(wanted - speed) < 0.02f;
        if (fixedPace || close || now - pacedAt < 250) return;
        try {
            player.setPlaybackParams(player.getPlaybackParams().setSpeed(wanted));
            speed = wanted;
            pacedAt = now;
        } catch (RuntimeException e) { // some players won't: seeking alone has to do
            Log.w("Video", "speed: " + e);
            fixedPace = true;
        }
    }

    /** The picture's own shape, width over height. */
    float aspect() {
        if (ready && player.getVideoWidth() > 0 && player.getVideoHeight() > 0)
            return (float) player.getVideoWidth() / player.getVideoHeight();
        return online.loaded() ? online.aspect() : VideoFrame.WIDE;
    }

    /**
     * Lays the picture on the quad (view pixels, clockwise from the top left), which has its shape and
     * may reach past the view. A tube matrix also bends it like glass.
     */
    void lay(float[] quad, Matrix tube) {
        int w = getWidth(), h = getHeight();
        if (w == 0 || h == 0) return;
        Crt.bend(this, tube);
        Crt.bend(online, tube);
        if (online.loaded()) {
            if (tube == null) online.frame(null); // its page places the picture itself, and keeps it sharp
            else { // its page then holds the picture whole, in the middle
                float aspect = aspect(), wide = Math.min(w, h * aspect), tall = wide / aspect;
                online.frame(onto(quad, (w - wide) / 2, (h - tall) / 2, wide, tall));
            }
        }
        if (!ready) return;
        setTransform(onto(quad, 0, 0, w, h));
        invalidate();
    }

    private static Matrix onto(float[] quad, float l, float t, float w, float h) {
        Matrix m = new Matrix();
        m.setPolyToPoly(new float[]{l, t, l + w, t, l + w, t + h, l, t + h}, 0, quad, 0, 4);
        return m;
    }

    /** The user's own link first, then the phone, when it may and if phone says so, then online. */
    private void look(final boolean phone) {
        final int ticket = ++search;
        final Context app = getContext().getApplicationContext();
        final String name = title, by = artist;
        final float length = seconds;
        final String at = song;
        looking = true;
        new Thread(new Runnable() {
            public void run() {
                SharedPreferences saved = saved(app);
                String id = saved.getString("link:" + at, null), trouble = null;
                final Uri file = id == null && phone
                        && app.checkSelfPermission(access()) == PackageManager.PERMISSION_GRANTED
                        ? find(app, name, by, length) : null;
                String key = saved.getString("key", "");
                if (id == null && file == null && key.length() > 0) {
                    String[] kept = saved.getString("found:" + at, "").split(" ");
                    if (kept.length == 2 && System.currentTimeMillis() - Long.parseLong(kept[1]) < KEEP_MS)
                        id = kept[0];
                    else try {
                        id = YouTubeSearch.find(name, by, length, key);
                        if (id != null) saved.edit()
                                .putString("found:" + at, id + " " + System.currentTimeMillis()).apply();
                    } catch (Exception e) {
                        Log.w("Video", "YouTube search: " + e.getClass().getSimpleName()); // no key in the log
                        String said = String.valueOf(e.getMessage());
                        trouble = said.equals("HTTP 400") || said.equals("HTTP 403")
                                ? "YouTube refused the search: check the key, or today's searches are used up"
                                : "Couldn't search YouTube";
                    }
                }
                if (id == null && file == null) {
                    try {
                        id = AudioDb.find(name, by, length);
                        if (id == null && trouble == null) trouble = key.length() > 0
                                ? "No music video found for this song"
                                : "No video listed for this song. Add a YouTube key or link in Settings";
                    } catch (Exception e) {
                        Log.w("Video", "lookup: " + e);
                        if (trouble == null) trouble = "Couldn't look for a music video online";
                    }
                }
                final String found = id, sorry = trouble;
                final float form = id == null ? VideoFrame.WIDE : shapeOf(id);
                post(new Runnable() {
                    public void run() {
                        if (ticket != search) return;
                        looking = false;
                        clip = file;
                        if (file != null) open();
                        else if (found != null) online.load(found, form);
                        if (sorry != null) Toast.makeText(app, sorry, Toast.LENGTH_LONG).show();
                    }
                });
                if (id == null) return;
                final VideoSync.Cuts marked = cutsOf(id); // afterwards, so a slow answer holds nothing up
                post(new Runnable() {
                    public void run() {
                        if (ticket != search) return;
                        cuts = marked;
                        changed.run();
                    }
                });
            }
        }).start();
    }

    /** The YouTube video's own shape; 16:9, the player's, when YouTube won't say. */
    private static float shapeOf(String id) {
        try {
            return VideoFrame.aspect(new String(Stylist.get(SHAPE + id), "UTF-8"));
        } catch (Exception e) {
            Log.w("Video", "shape: " + e);
            return VideoFrame.WIDE;
        }
    }

    /** The YouTube video's marked scenes; none when nobody has marked any, or it can't be asked. */
    private static VideoSync.Cuts cutsOf(String id) {
        try {
            return VideoSync.cuts(new String(Stylist.get(CUTS + id), "UTF-8"));
        } catch (Exception e) {
            Log.w("Video", "cuts: " + e); // a 404 is the usual answer for a video without any
            return VideoSync.Cuts.NONE;
        }
    }

    /** The video on the phone whose name and length fit the song best, or null. */
    private static Uri find(Context c, String title, String artist, float seconds) {
        Uri all = MediaStore.Video.Media.EXTERNAL_CONTENT_URI, best = null;
        double top = Double.NEGATIVE_INFINITY;
        try {
            Cursor q = c.getContentResolver().query(all, new String[]{MediaStore.Video.Media._ID,
                    MediaStore.Video.Media.DISPLAY_NAME, MediaStore.Video.Media.DURATION}, null, null, null);
            if (q == null) return null;
            try {
                while (q.moveToNext()) {
                    String name = q.getString(1);
                    if (name == null) continue;
                    double score = Match.video(title, artist, seconds, name, q.getLong(2) / 1000.0);
                    if (score > top) {
                        top = score;
                        best = ContentUris.withAppendedId(all, q.getLong(0));
                    }
                }
            } finally {
                q.close();
            }
        } catch (RuntimeException e) {
            Log.w("Video", "search: " + e);
        }
        return best;
    }

    private void open() {
        if (clip == null || surface == null) return;
        close();
        player = new MediaPlayer();
        try {
            player.setDataSource(getContext(), clip);
            player.setSurface(surface);
            player.setVolume(0, 0); // the song is already playing
            player.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                public void onPrepared(MediaPlayer mp) {
                    if (mp != player) return;
                    ready = true;
                    soughtAt = 0;
                    changed.run();
                }
            });
            player.setOnSeekCompleteListener(new MediaPlayer.OnSeekCompleteListener() {
                public void onSeekComplete(MediaPlayer mp) {
                    if (mp != player) return;
                    seeking = false;
                    landed = true;
                    changed.run();
                }
            });
            player.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                public boolean onError(MediaPlayer mp, int what, int extra) {
                    Log.w("Video", "player error " + what + " " + extra);
                    if (mp == player) unplayable();
                    changed.run();
                    return true;
                }
            });
            player.prepareAsync();
        } catch (Exception e) {
            Log.w("Video", "open: " + e);
            unplayable();
        }
    }

    /** A file the phone can't play: look online instead. */
    private void unplayable() {
        close();
        clip = null;
        look(false);
    }

    private void close() {
        if (player != null) player.release();
        player = null;
        ready = framed = seeking = landed = fixedPace = false;
        speed = 1;
    }

    @Override
    public void onSurfaceTextureAvailable(SurfaceTexture texture, int w, int h) {
        surface = new Surface(texture);
        open();
    }

    @Override
    public void onSurfaceTextureSizeChanged(SurfaceTexture texture, int w, int h) {
    }

    @Override
    public boolean onSurfaceTextureDestroyed(SurfaceTexture texture) {
        close();
        if (surface != null) surface.release();
        surface = null;
        return true;
    }

    @Override
    public void onSurfaceTextureUpdated(SurfaceTexture texture) {
        if (framed || !ready) return;
        framed = true;
        changed.run();
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility != VISIBLE && ready && player.isPlaying()) player.pause(); // no playing unseen
    }
}
