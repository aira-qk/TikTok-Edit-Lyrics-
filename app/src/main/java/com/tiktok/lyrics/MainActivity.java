package com.tiktok.lyrics;

import android.animation.ObjectAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.*;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.media.MediaDescription;
import android.media.MediaPlayer;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.text.InputType;
import android.view.*;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.*;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.*;
import org.json.*;

public class MainActivity extends Activity {
    private LyricView view;
    private MusicVideo video;
    private YouTubeVideo online;
    private LinearLayout bar;
    private final ArrayList<Uri> list = new ArrayList<Uri>();
    private int index;
    private boolean follow;
    private MediaController remote;
    private Players players;
    private AudioGuard guard;
    private LyricStore store;
    private String track = "", app = "";
    private float trackSeconds;
    private boolean aheadSaid;
    private LyricStore.Ask current; // the song on screen while following
    private int lookup;             // answers to older lookups are dropped
    private Song onScreen;          // the followed song; null once a result is picked by hand
    private String found = "";      // LRCLIB's answer for it, or the placeholder meanwhile
    private int foundLevel;         // how good that answer is, -1 while there is none
    private float foundSeconds;     // running time of the recording it was made for, 0 if unknown
    private boolean stale;          // it was found under the name the song had before
    private final TreeMap<Float, String> heard = new TreeMap<Float, String>(); // title lines by position
    private String lastLine = "";
    private final Handler ui = new Handler();
    private Stylist stylist;
    private Look songLook = Look.classic(0); // what the current song calls for
    private int mode;                        // 0 follows the song, 1 and up is a fixed palette
    private final ArrayList<TextView> buttons = new ArrayList<TextView>();

    private Gear gear;
    private Sheet panel; // the panel on screen, if any
    private TapSync editor; // the tap-along screen while it is open
    private String tapping = "", askedSong = "", askedKey; // the song those were opened for
    private static final int MINE = 9;              // foundLevel of the user's own lyrics
    private static final int LYRICS_LIMIT = 1 << 20; // bytes; a .lrc is a few thousand
    private int turn; // which of SIDES the screen is held to
    private static final String[] TURNS = {"Auto", "Tall", "Wide"};
    private static final int[] SIDES = {android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED,
            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT,
            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE};
    private boolean open, shown; // the buttons are out of the gear / the gear is on screen

    /** After a quiet spell the buttons go back in and the gear fades, leaving a clean picture. */
    private final Runnable hide = new Runnable() {
        public void run() {
            ui.removeCallbacks(this);
            boolean wasOpen = open;
            setOpen(false);
            shown = false;
            gear.animate().alpha(0).setStartDelay(wasOpen ? 500 : 0).setDuration(300)
                    .withEndAction(new Runnable() {
                        public void run() { gear.setVisibility(View.INVISIBLE); }
                    });
        }
    };

    private final Runnable shut = new Runnable() {
        public void run() { if (!open) bar.setVisibility(View.INVISIBLE); }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN
                | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        view = new LyricView(this);
        mode = getPreferences(MODE_PRIVATE).getInt("look", 0) % (Look.CLASSIC.length + 1);
        stylist = new Stylist(this, new Stylist.Screen() {
            public void wear(Look look) {
                songLook = look;
                if (mode == 0) dress();
            }
        });
        if (stylist.problem != null) toast("Check assets/looks.txt: " + stylist.problem);
        view.opened = new LyricView.Opened() {
            public void song(Song s) { stylist.song(s.artist, s.title, s.album, s.genre, s.cover); }
        };
        WindowManager.LayoutParams window = getWindow().getAttributes();
        window.preferredRefreshRate = 60; // a steady 60 on 90 and 120 Hz screens
        if (android.os.Build.VERSION.SDK_INT >= 28) // draw beside the camera notch too, no black strip
            window.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        getWindow().setAttributes(window);
        // Android's name for letting the lights hear the music
        if (savedInstanceState == null && checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                != android.content.pm.PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO}, 2);
        store = LyricStore.of(this);
        players = new Players(this, new Players.Watcher() {
            public void playing(Players.Now now) { MainActivity.this.playing(now); }
        });
        view.done = new MediaPlayer.OnCompletionListener() {
            public void onCompletion(MediaPlayer mp) {
                if (list.size() > 1 && editor == null) act(3);
            }
        };

        guard = new AudioGuard(this, new Runnable() {
            public void run() {
                if (!follow && view.player != null && view.pausedAt < 0) view.toggle();
            }
        });
        view.sounding = new Runnable() {
            public void run() { if (!guard.start()) guard.pause.run(); }
        };

        view.clean = getPreferences(MODE_PRIVATE).getBoolean("clean", false);
        view.letters = getPreferences(MODE_PRIVATE).getBoolean("letters", false);
        view.immersive = getPreferences(MODE_PRIVATE).getBoolean("immersive", true);
        view.wordCam = getPreferences(MODE_PRIVATE).getBoolean("wordcam", false);
        view.card = getPreferences(MODE_PRIVATE).getBoolean("card", true);
        view.crt = getPreferences(MODE_PRIVATE).getBoolean("crt", false);
        online = new YouTubeVideo(this, new YouTubeVideo.Host() {
            public void moved() { view.invalidate(); }
            public void refused() { toast("YouTube won't play this video inside other apps"); }
        });
        video = new MusicVideo(this, online, new Runnable() {
            public void run() { view.invalidate(); }
        });
        video.on = getPreferences(MODE_PRIVATE).getBoolean("video", false);
        view.video = video;
        turn = getPreferences(MODE_PRIVATE).getInt("turn", 0);
        setRequestedOrientation(SIDES[turn]);
        bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.VERTICAL);
        bar.setPadding(12, 12, 12, 0);
        bar.setVisibility(View.INVISIBLE); // still laid out, so the buttons know where to fly from
        bar.setClipChildren(false);
        bar.setClipToPadding(false);
        String[] names = {"⏮", "⏯", "⏹", "⏭", "Open", "Search", "Apps", "Queue", "Settings", "Sync"};
        for (int i = 0; i < names.length; i++) button(names[i], i);
        gear = new Gear(this);
        view.gear = gear;
        gear.animate().setUpdateListener(new android.animation.ValueAnimator.AnimatorUpdateListener() {
            public void onAnimationUpdate(android.animation.ValueAnimator a) {
                view.invalidate(); // the bottom bar fades along with the gear
            }
        });
        gear.setContentDescription("Controls");
        gear.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                reveal();
                setOpen(!open);
            }
        });
        dress();
        float dp = getResources().getDisplayMetrics().density;
        FrameLayout root = new FrameLayout(this);
        root.setClipChildren(false);
        root.setBackgroundColor(0xFF000000); // what shows where the video doesn't reach
        root.addView(video); // under the page
        root.addView(online); // under the page too, for a video found online
        root.addView(view);
        root.addView(bar, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        arrange();
        FrameLayout.LayoutParams corner = new FrameLayout.LayoutParams((int) (64 * dp), (int) (64 * dp),
                Gravity.BOTTOM | Gravity.RIGHT);
        corner.setMargins(0, 0, (int) (16 * dp), (int) (16 * dp));
        root.addView(gear, corner);
        setContentView(root);

        final GestureDetector gestures = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) { return true; }

            @Override
            public boolean onSingleTapConfirmed(MotionEvent e) {
                if (shown) hide.run();
                else reveal();
                return true;
            }

            @Override
            public void onLongPress(MotionEvent e) {
                view.hud = !view.hud;
                view.invalidate();
            }

            @Override
            public boolean onDoubleTap(MotionEvent e) {
                act(1);
                return true;
            }
        });
        view.setOnTouchListener(new View.OnTouchListener() {
            public boolean onTouch(View v, MotionEvent e) {
                float to = view.scrub(e);
                if (to == -2) return gestures.onTouchEvent(e);
                if (to >= 0) seekTo(to);
                return true;
            }
        });
        reveal();
        if (savedInstanceState == null) receive(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        receive(intent);
    }

    @Override
    public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config); // a turn of the phone doesn't restart the activity
        arrange();
        if (panel != null) panel.place();
        if (editor != null) editor.arrange();
    }

    /** Upright: three rows above the gear. Wide: one or two low rows beside it, clear of the lyrics. */
    private void arrange() {
        Configuration config = getResources().getConfiguration();
        boolean wide = config.orientation == Configuration.ORIENTATION_LANDSCAPE;
        float dp = getResources().getDisplayMetrics().density;
        for (int i = 0; i < bar.getChildCount(); i++) ((ViewGroup) bar.getChildAt(i)).removeAllViews();
        bar.removeAllViews();
        int next = 0;
        for (int n : !wide ? new int[]{4, 3, 3} : config.screenWidthDp >= 720 ? new int[]{10} : new int[]{5, 5}) {
            LinearLayout row = new LinearLayout(this);
            row.setClipChildren(false);
            for (int i = 0; i < n; i++) {
                TextView b = buttons.get(next++);
                b.animate().cancel(); // it may have been flying to or from the old place
                b.setTranslationX(0);
                b.setTranslationY(0);
                b.setScaleX(1);
                b.setScaleY(1);
                b.setAlpha(1);
                b.setTextSize(wide ? 13 : 16);
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, (int) ((wide ? 40 : 48) * dp), 1);
                int gap = wide ? 4 : 6;
                p.setMargins(gap, gap, gap, gap);
                row.addView(b, p);
            }
            bar.addView(row);
        }
        if (!open) bar.setVisibility(View.INVISIBLE);
        FrameLayout.LayoutParams above = (FrameLayout.LayoutParams) bar.getLayoutParams();
        above.bottomMargin = (int) ((wide ? 30 : 80) * dp);
        above.rightMargin = wide ? (int) (88 * dp) : 0; // the gear's corner
        bar.setLayoutParams(above);
    }

    /** Audio handed over by another app's "Open with" or "Share". */
    private void receive(Intent intent) {
        if ((intent.getFlags() & Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) return;
        ArrayList<Uri> sent = new ArrayList<Uri>();
        String action = intent.getAction();
        if (Intent.ACTION_VIEW.equals(action)) sent.add(intent.getData());
        else if (Intent.ACTION_SEND.equals(action))
            sent.add((Uri) intent.getParcelableExtra(Intent.EXTRA_STREAM));
        else if (Intent.ACTION_SEND_MULTIPLE.equals(action)) {
            ArrayList<Uri> all = intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if (all != null) sent.addAll(all);
        }
        ArrayList<Uri> files = new ArrayList<Uri>();
        for (Uri uri : sent)
            if (uri != null && "content".equals(uri.getScheme())) files.add(uri);
        if (files.isEmpty()) return;
        if (editor != null) editor.close();
        if (panel != null) panel.close();
        remember(false);
        stopFollowing();
        openFiles(files);
    }

    private void openFiles(List<Uri> files) {
        list.clear();
        list.addAll(files);
        index = 0;
        view.audio(list.get(0));
        preload();
    }

    private void about() {
        String version = "";
        try {
            version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (android.content.pm.PackageManager.NameNotFoundException impossible) {
            android.util.Log.w("Lyrics", impossible);
        }
        Sheet s = panel("Lyrics " + version);
        s.note("Lyrics from LRCLIB. Song details from Apple's iTunes Search API. Music videos "
                + "play in YouTube's player, found through TheAudioDB or, with your key, YouTube API "
                + "Services (youtube.com/t/terms, policies.google.com/privacy). Scenes that aren't music are "
                + "skipped using SponsorBlock data (sponsor.ajay.app, CC BY-NC-SA 4.0), which is sent the "
                + "video's ID.\n\n"
                + "Song titles and artists are sent to those services. Audio is analyzed on "
                + "this phone and never uploaded. Lyrics you import or tap out are saved by "
                + "the app.");
        s.show();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // picks following back up after a restart, a rotation or the trip to the access settings
        if (!follow && getPreferences(MODE_PRIVATE).getBoolean("follow", false)) startFollowing();
    }

    /** Makes a button of the bar; arrange() gives it its place. */
    private void button(String label, final int action) {
        TextView b = new TextView(this);
        b.setText(label);
        b.setTextSize(16);
        b.setGravity(Gravity.CENTER);
        buttons.add(b); // dress() colours it
        b.setOnClickListener(new View.OnClickListener() {
            public void onClick(final View v) {
                v.animate().scaleX(0.85f).scaleY(0.85f).setStartDelay(0).setDuration(70).withEndAction(new Runnable() {
                    public void run() { v.animate().scaleX(1).scaleY(1).setDuration(160); }
                });
                reveal();
                act(action);
            }
        });
    }

    /** Puts the song's look, or the palette fixed with the Theme button, on the page and the buttons. */
    private void dress() {
        Look look = mode == 0 ? songLook : Look.classic(mode - 1);
        view.wear(look);
        boolean plain = look.name.length() == 0; // the classic palettes keep the gold buttons
        int accent = look.colors[0], back = look.colors[Look.BACK];
        for (TextView b : buttons) {
            b.setTextColor(0xFF000000 | (plain ? 0xE8D98A : Look.mix(accent, 0xFFFFFF, 0.35f)));
            GradientDrawable shape = new GradientDrawable();
            shape.setColor(0xD0000000 | (plain ? 0x140E04 : Look.mix(back, accent, 0.12f)));
            shape.setCornerRadius(24);
            shape.setStroke(2, 0xFF000000 | (plain ? 0x8A6A18 : Look.mix(back, accent, 0.5f)));
            b.setBackground(new RippleDrawable(
                    ColorStateList.valueOf(0x88000000 | (plain ? 0xFFC000 : accent)), shape, null));
        }
        if (gear != null) gear.tint(
                0xFF000000 | (plain ? 0xE8D98A : Look.mix(accent, 0xFFFFFF, 0.35f)),
                0xD0000000 | (plain ? 0x140E04 : Look.mix(back, accent, 0.12f)),
                0xFF000000 | (plain ? 0x8A6A18 : Look.mix(back, accent, 0.5f)));
    }

    /** Brings the gear up and restarts the quiet-spell countdown. */
    private void reveal() {
        ui.removeCallbacks(hide);
        shown = true;
        gear.animate().cancel();
        gear.setVisibility(View.VISIBLE);
        gear.animate().alpha(1).setStartDelay(0).setDuration(200).withEndAction(null);
        ui.postDelayed(hide, 5000);
    }

    /** Spins the gear and sends the buttons flying out of it, or back in. */
    private void setOpen(boolean out) {
        if (out == open) return;
        open = out;
        ui.removeCallbacks(shut);
        ObjectAnimator.ofFloat(gear, "rotation", gear.getRotation(), out ? 360 : 0).setDuration(500).start();
        boolean fresh = bar.getVisibility() != View.VISIBLE; // otherwise carry on from mid-flight
        if (out) bar.setVisibility(View.VISIBLE);
        int count = buttons.size();
        for (int i = 0; i < count; i++) {
            View b = buttons.get(i), row = (View) b.getParent();
            float dx = gear.getLeft() + gear.getWidth() / 2f
                    - (bar.getLeft() + row.getLeft() + b.getLeft() + b.getWidth() / 2f);
            float dy = gear.getTop() + gear.getHeight() / 2f
                    - (bar.getTop() + row.getTop() + b.getTop() + b.getHeight() / 2f);
            b.animate().cancel();
            if (out && fresh) {
                b.setTranslationX(dx);
                b.setTranslationY(dy);
                b.setScaleX(0.2f);
                b.setScaleY(0.2f);
                b.setAlpha(0);
            }
            b.animate().translationX(out ? 0 : dx).translationY(out ? 0 : dy)
                    .scaleX(out ? 1 : 0.2f).scaleY(out ? 1 : 0.2f).alpha(out ? 1 : 0)
                    .setStartDelay(out ? (count - 1 - i) * 18 : i * 14).setDuration(out ? 280 : 220)
                    .setInterpolator(out ? new OvershootInterpolator(1.2f) : new AccelerateInterpolator());
        }
        if (!out) ui.postDelayed(shut, 400);
    }

    private void seekTo(float fraction) {
        if (!follow) view.seek(fraction * view.length);
        else if (remote != null && trackSeconds > 0)
            remote.getTransportControls().seekTo((long) (fraction * trackSeconds * 1000));
        else toast("This player doesn't share the song length");
        reveal();
    }

    private void act(int action) {
        MediaController.TransportControls c = follow && remote != null ? remote.getTransportControls() : null;
        if (follow && c == null && action < 4) {
            toast("No player controls available yet");
            return;
        }
        if (action == 0 || action == 3) {
            if (c != null) {
                if (action == 0) c.skipToPrevious();
                else c.skipToNext();
            } else if (!list.isEmpty()) {
                index = (index + (action == 0 ? list.size() - 1 : 1)) % list.size();
                view.audio(list.get(index));
                preload();
            }
        } else if (action == 1) {
            if (c == null) view.toggle();
            else if (view.state != null && view.state.getState() == PlaybackState.STATE_PLAYING) c.pause();
            else c.play();
        } else if (action == 2) {
            if (c != null) c.stop();
            else view.stop();
        } else if (action == 4) {
            remember(false);
            stopFollowing();
            Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            pick.addCategory(Intent.CATEGORY_OPENABLE);
            pick.setType("audio/*");
            pick.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
            startActivityForResult(pick, 1);
        } else if (action == 5) {
            askSearch();
        } else if (action == 6) {
            toggleFollow();
        } else if (action == 7) {
            if (follow) playerQueue();
            else fileQueue();
        } else if (action == 8) {
            settings();
        } else if (action == 9) {
            syncMenu();
        }
    }

    // ---- the user's own lyrics ----

    private boolean haveSong() {
        return follow ? current != null : view.player != null && view.song != null;
    }

    /** What lyrics are saved under; null when the song has no name to go by. */
    private String songKey() {
        if (!haveSong()) return null;
        if (follow) return current.key;
        return view.song.title.equals("track") ? null : Match.cacheKey(view.song.artist, view.song.title);
    }

    /** Changes when another song takes the screen; empty when there is none. */
    private String songName() {
        if (!haveSong()) return "";
        return follow ? current.key : "file " + view.loads;
    }

    /** Puts the user's own lyrics on the song that is playing, and keeps them for next time. */
    private void useLyrics(String lrc) {
        if (!haveSong()) return;
        String key = songKey();
        if (key != null && !view.mine.save(key, lrc)) toast("Couldn't save the lyrics on this phone");
        view.resync();
        if (follow) {
            lookup++; // whatever is still being looked up is out of date
            onScreen = new Song();
            onScreen.title = current.title;
            onScreen.seconds = current.seconds;
            if (current.artist.length() > 0) onScreen.artist = current.artist;
            found = lrc;
            foundLevel = MINE;
            draw();
        } else {
            view.chosen = view.loads;
            Song song = new Song();
            song.title = view.song.title;
            song.artist = view.song.artist;
            song.seconds = view.song.seconds;
            song.lyrics = lrc;
            song.fill(view, view.player.getDuration() / 1000f);
        }
        view.invalidate();
    }

    private void syncMenu() {
        if (!haveSong()) {
            toast("Open or play a song first");
            return;
        }
        final String key = songKey();
        final Sheet s = panel("Sync lyrics");
        s.row("Tap out the timings", new Sheet.Pick() {
            public void picked(TextView row) {
                s.close();
                askLines();
            }
        });
        s.row("Import a .lrc file", new Sheet.Pick() {
            public void picked(TextView row) {
                s.close();
                pickLyrics();
            }
        });
        if (key != null && view.mine.load(key) != null)
            s.row("Forget my lyrics for this song", new Sheet.Pick() {
                public void picked(TextView row) {
                    s.close();
                    view.mine.forget(key);
                    if (!key.equals(songKey())) return;
                    if (follow) track = ""; // looked up again at the next scan
                    else view.audio(list.get(index));
                }
            });
        s.show();
    }

    private void askLines() {
        if (!haveSong()) return;
        StringBuilder have = new StringBuilder();
        if (!Lrc.placeholder(view.song.lyrics))
            for (String line : Lrc.lines(view.song.lyrics)) have.append(line).append('\n');
        final EditText box = new EditText(this);
        box.setHint("one line of the song per row");
        box.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        boolean wide = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        box.setMinLines(wide ? 3 : 6); // leaves the dialog's buttons on a low screen
        box.setMaxLines(wide ? 5 : 12);
        box.setGravity(Gravity.TOP);
        box.setText(have);
        final String song = songName();
        new AlertDialog.Builder(this).setTitle("Check the lines").setView(box)
                .setPositiveButton("Start tapping", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        if (song.equals(songName())) tapAlong(Lrc.lines(box.getText().toString()));
                        else toast("The song changed");
                    }
                })
                .setNegativeButton("Cancel", null).show();
    }

    private void tapAlong(List<String> lines) {
        if (lines.isEmpty()) {
            toast("Type or paste the lyrics first");
            return;
        }
        hide.run();
        tapping = songName();
        editor = new TapSync(this, lines, new TapSync.Player() {
            public float now() { return view.now(); }
            public void restart() { restartSong(); }
            public void playPause() { act(1); }
            public void save(String lrc) {
                if (tapping.equals(songName())) useLyrics(lrc);
                else toast("The song changed, nothing saved");
            }
            public void closed() { editor = null; }
        });
        editor.show();
        restartSong();
    }

    private void restartSong() {
        if (!follow) view.restart();
        else if (remote != null) {
            remote.getTransportControls().seekTo(0);
            remote.getTransportControls().play();
        } else toast("This player can't be controlled: start the song over in it");
    }

    private void pickLyrics() {
        askedSong = songName();
        askedKey = songKey();
        Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        pick.addCategory(Intent.CATEGORY_OPENABLE);
        pick.setType("*/*"); // .lrc has no agreed MIME type
        startActivityForResult(pick, 2);
    }

    private interface TextRead {
        /** null when the file could not be read or holds no lyrics. */
        void read(String text);
    }

    private void readLyrics(final Uri uri, final TextRead then) {
        new Thread(new Runnable() {
            public void run() {
                String text = null;
                try {
                    InputStream in = getContentResolver().openInputStream(uri);
                    try {
                        ByteArrayOutputStream out = new ByteArrayOutputStream();
                        byte[] buf = new byte[8192];
                        for (int n; out.size() <= LYRICS_LIMIT && (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
                        if (out.size() <= LYRICS_LIMIT) text = Lrc.decode(out.toByteArray());
                    } finally {
                        in.close();
                    }
                } catch (Exception e) {
                    android.util.Log.w("Lyrics", "lyrics file: " + e);
                }
                final String read = text != null && Lrc.usable(text) ? text : null;
                ui.post(new Runnable() {
                    public void run() {
                        if (!isFinishing()) then.read(read);
                    }
                });
            }
        }).start();
    }

    private void imported(Uri uri) {
        readLyrics(uri, new TextRead() {
            public void read(String lrc) {
                if (lrc == null) {
                    toast("That file has no lyrics in it");
                } else if (askedSong.length() > 0 && askedSong.equals(songName())) {
                    useLyrics(lrc);
                    toast("Lyrics imported");
                } else if (askedKey != null && view.mine.save(askedKey, lrc)) {
                    toast("Saved for the song you imported it for");
                } else {
                    toast("The song changed: import it again");
                }
            }
        });
    }

    /** Puts one panel on screen at a time, with the buttons out of its way. */
    private Sheet panel(String heading) {
        if (panel != null) panel.close();
        setOpen(false);
        panel = new Sheet(this, heading, mode == 0 ? songLook : Look.classic(mode - 1));
        return panel;
    }

    private String themeName() {
        return mode > 0 ? Look.CLASSIC[mode - 1]
                : songLook.name.length() > 0 ? "Auto \u00b7 " + songLook.name : "Auto";
    }

    private String typingName() {
        return view.letters ? "Letter by letter" : "Word by word";
    }

    private String offsetText() {
        return seconds(view.offset);
    }

    private static String seconds(float by) {
        return String.format(Locale.US, by == 0 ? "%.1fs" : "%+.1fs", by);
    }

    private static String onOff(boolean on) {
        return on ? "On" : "Off";
    }

    private void musicVideo(boolean on) {
        video.on = on;
        getPreferences(MODE_PRIVATE).edit().putBoolean("video", on).apply();
        video.forget(); // turning it on again looks again
        view.invalidate();
    }

    /** Android's name for seeing the phone's videos. */
    private static String videoAccess() {
        return android.os.Build.VERSION.SDK_INT >= 33 ? "android.permission.READ_MEDIA_VIDEO"
                : "android.permission.READ_EXTERNAL_STORAGE";
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] asked, int[] got) {
        super.onRequestPermissionsResult(code, asked, got);
        if (code != 3) return;
        musicVideo(true); // videos found online need no permission
        if (got.length == 0 || got[0] != android.content.pm.PackageManager.PERMISSION_GRANTED)
            toast("Only searching online: the videos on this phone stay private");
    }

    private void askVideoLink() {
        if (!haveSong() || view.song.title.equals("track")) {
            toast("Open or play a song first");
            return;
        }
        final Song song = view.song;
        final EditText box = new EditText(this);
        box.setHint("YouTube link, or empty to search");
        box.setSingleLine();
        new AlertDialog.Builder(this).setTitle("Video for this song").setView(box)
                .setPositiveButton("Use", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        String link = box.getText().toString().trim();
                        if (link.length() > 0 && AudioDb.videoId(link) == null) {
                            toast("That isn't a YouTube video link");
                            return;
                        }
                        video.pin(song, link);
                        musicVideo(true);
                    }
                }).show();
    }

    private void askVideoKey() {
        final EditText box = new EditText(this);
        box.setHint("API key, or empty to remove it");
        box.setSingleLine();
        new AlertDialog.Builder(this).setTitle("YouTube search key")
                .setMessage("Lets the app find videos for far more songs, 100 new ones a day. It's free: at "
                        + "console.cloud.google.com make a project, enable YouTube Data API v3, then "
                        + "Credentials, Create API key. Don't limit the key to Android apps.")
                .setView(box)
                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        video.key(box.getText().toString());
                        if (video.hasKey()) musicVideo(true);
                    }
                }).show();
    }

    private void settings() {
        final Sheet s = panel("Settings");
        s.stepper("Lyrics sync", "+ if the words are late", offsetText(), new Sheet.Step() {
            public String step(int by) {
                view.nudge(by == 0 ? -view.offset : by * 0.1f);
                view.invalidate();
                return offsetText();
            }
        });
        s.option("Theme", themeName(), new Sheet.Pick() {
            public void picked(TextView value) {
                mode = (mode + 1) % (Look.CLASSIC.length + 1);
                getPreferences(MODE_PRIVATE).edit().putInt("look", mode).apply();
                dress();
                value.setText(themeName());
            }
        });
        s.option("Typing", typingName(), new Sheet.Pick() {
            public void picked(TextView value) {
                view.typing(!view.letters);
                getPreferences(MODE_PRIVATE).edit().putBoolean("letters", view.letters).apply();
                value.setText(typingName());
            }
        });
        s.option("Effects", onOff(!view.clean), new Sheet.Pick() {
            public void picked(TextView value) {
                view.clean = !view.clean;
                getPreferences(MODE_PRIVATE).edit().putBoolean("clean", view.clean).apply();
                value.setText(onOff(!view.clean));
                view.invalidate();
            }
        });
        s.option("Immersive camera", onOff(view.immersive), new Sheet.Pick() {
            public void picked(TextView value) {
                view.immersive = !view.immersive;
                getPreferences(MODE_PRIVATE).edit().putBoolean("immersive", view.immersive).apply();
                value.setText(onOff(view.immersive));
                view.invalidate();
            }
        });
        s.option("Word-follow camera", onOff(view.wordCam), new Sheet.Pick() {
            public void picked(TextView value) {
                view.wordCam = !view.wordCam;
                getPreferences(MODE_PRIVATE).edit().putBoolean("wordcam", view.wordCam).apply();
                value.setText(onOff(view.wordCam));
                view.invalidate();
            }
        });
        s.option("Card behind lyrics", onOff(view.card), new Sheet.Pick() {
            public void picked(TextView value) {
                view.card = !view.card;
                getPreferences(MODE_PRIVATE).edit().putBoolean("card", view.card).apply();
                value.setText(onOff(view.card));
                view.invalidate();
            }
        });
        s.option("Music video", onOff(video.on), new Sheet.Pick() {
            public void picked(TextView value) {
                if (!video.on && checkSelfPermission(videoAccess())
                        != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    s.close(); // Android asks first
                    requestPermissions(new String[]{videoAccess()}, 3);
                    return;
                }
                musicVideo(!video.on);
                value.setText(onOff(video.on));
            }
        });
        s.stepper("Video intro", "+ if the video is still on its opening", seconds(video.intro), new Sheet.Step() {
            public String step(int by) {
                video.nudge(by == 0 ? -video.intro : by * 5, 0);
                return seconds(video.intro);
            }
        });
        s.stepper("Video sync", "+ if the picture is late", seconds(video.shift), new Sheet.Step() {
            public String step(int by) {
                video.nudge(0, by == 0 ? -video.shift : by * 0.2f);
                return seconds(video.shift);
            }
        });
        s.option("CRT video screen", onOff(view.crt), new Sheet.Pick() {
            public void picked(TextView value) {
                view.crt = !view.crt;
                getPreferences(MODE_PRIVATE).edit().putBoolean("crt", view.crt).apply();
                value.setText(onOff(view.crt));
                view.invalidate();
            }
        });
        s.option("Video for this song", "\u203a", new Sheet.Pick() {
            public void picked(TextView value) {
                s.close();
                askVideoLink();
            }
        });
        s.option("YouTube search key", video.hasKey() ? "Set" : "None", new Sheet.Pick() {
            public void picked(TextView value) {
                s.close();
                askVideoKey();
            }
        });
        s.option("Screen", TURNS[turn], new Sheet.Pick() {
            public void picked(TextView value) {
                turn = (turn + 1) % SIDES.length;
                getPreferences(MODE_PRIVATE).edit().putInt("turn", turn).apply();
                value.setText(TURNS[turn]);
                setRequestedOrientation(SIDES[turn]);
            }
        });
        s.option("About", "\u203a", new Sheet.Pick() {
            public void picked(TextView value) {
                s.close();
                about();
            }
        });
        s.show();
    }

    /** The followed player's own queue, when it publishes one. */
    private void playerQueue() {
        List<MediaSession.QueueItem> queue = remote == null ? null : remote.getQueue();
        if (queue == null || queue.isEmpty()) {
            toast(remote == null ? "No player to ask yet" : label(app) + " doesn't share its queue");
            return;
        }
        PlaybackState now = remote.getPlaybackState();
        long on = now == null ? -1 : now.getActiveQueueItemId();
        int at = 0;
        for (int i = 0; i < queue.size(); i++)
            if (queue.get(i).getQueueId() == on) at = i;
        final Sheet s = panel("Queue in " + label(app));
        final MediaController player = remote;
        for (int i = Math.max(0, at - 5); i < Math.min(queue.size(), at + 60); i++) {
            final MediaSession.QueueItem item = queue.get(i);
            MediaDescription d = item.getDescription();
            String name = d.getTitle() == null ? "untitled" : d.getTitle().toString();
            if (d.getSubtitle() != null) name += "  \u00b7  " + d.getSubtitle();
            s.row((item.getQueueId() == on ? "\u25b6  " : "") + name, new Sheet.Pick() {
                public void picked(TextView row) {
                    player.getTransportControls().skipToQueueItem(item.getQueueId());
                    s.close();
                }
            });
        }
        s.show();
    }

    /** The files picked with Open. Their names are read off the main thread. */
    private void fileQueue() {
        if (list.isEmpty()) {
            toast("Open some songs first, or follow a music app");
            return;
        }
        final ArrayList<Uri> files = new ArrayList<Uri>(list);
        new Thread(new Runnable() {
            public void run() {
                final ArrayList<String> names = new ArrayList<String>();
                for (Uri file : files) names.add(view.fileName(file));
                ui.post(new Runnable() {
                    public void run() { showFiles(files, names); }
                });
            }
        }).start();
    }

    private void showFiles(List<Uri> files, List<String> names) {
        if (isFinishing() || follow || !files.equals(list)) return;
        final Sheet s = panel("Queue");
        for (int i = 0; i < names.size(); i++) {
            final int pick = i;
            String name = names.get(i).length() > 0 ? names.get(i) : "track " + (i + 1);
            s.row((i == index ? "\u25b6  " : "") + name, new Sheet.Pick() {
                public void picked(TextView row) {
                    index = pick;
                    view.audio(list.get(index));
                    preload();
                    s.close();
                }
            });
        }
        s.show();
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    private void remember(boolean following) {
        getPreferences(MODE_PRIVATE).edit().putBoolean("follow", following).apply();
    }

    private void toggleFollow() {
        if (follow) {
            remember(false);
            stopFollowing();
            toast("Stopped following other apps");
            return;
        }
        remember(true);
        if (startFollowing()) toast("Play something in your music app");
        else {
            toast("Allow notification access for this app, then come back");
            startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
        }
    }

    /** False while notification access is still missing. */
    private boolean startFollowing() {
        if (!players.start()) return false;
        view.release();
        view.loads++;
        view.unhold(); // a file that was still loading won't arrive now
        view.pausedAt = -1;
        guard.stop(); // the followed player needs the sound
        follow = true;
        track = app = "";
        view.untune();
        view.invalidate();
        return true;
    }

    private void stopFollowing() {
        players.stop();
        follow = false;
        remote = null;
        current = null;
        onScreen = null;
        lookup++;
        view.state = null;
    }

    private void playing(Players.Now now) {
        if (!follow) return;
        remote = now.controller;
        view.state = now.state;
        for (LyricStore.Ask next : now.next) store.prefetch(next);
        boolean switched = !now.app.equals(app);
        if (switched) {
            app = now.app;
            aheadSaid = false;
            toast("Following " + label(app));
        }
        if (!aheadSaid && !now.next.isEmpty()) {
            aheadSaid = true;
            toast(label(app) + " shares its queue: loading lyrics ahead");
        }
        LyricStore.Ask song = now.song;
        stylist.song(song.artist, song.title, song.album, now.genre, now.cover);
        String key = song.title + "|" + song.artist;
        // players often send the title first and the running time a moment later
        if (!key.equals(track) || song.seconds > 0 && Math.abs(song.seconds - trackSeconds) > 2) {
            track = key;
            trackSeconds = song.seconds;
            show(song, !switched && view.now() > Leftover.NEAR / 1000f);
        }
        if (now.line != null) hear(now.line);
        if (editor != null && !tapping.equals(songName())) {
            editor.close();
            toast("The song changed, tapping stopped");
        }
    }

    /** The player put a new lyric line into the title. */
    private void hear(String line) {
        if (onScreen == null || line.equals(lastLine)) return;
        lastLine = line;
        float at = Math.max(0, view.now());
        heard.tailMap(at - 0.3f).clear(); // after a seek back these will be heard again
        heard.put(at, line.replaceAll("\\s+", " "));
        if (foundLevel < 2) draw();
    }

    /** LRCLIB's timed lyrics if it has them, otherwise the lines the player itself writes in the title. */
    private void draw() {
        onScreen.live = foundLevel < 2 && !heard.isEmpty();
        if (onScreen.live) {
            StringBuilder lrc = new StringBuilder();
            for (Map.Entry<Float, String> line : heard.entrySet()) {
                float at = line.getKey();
                lrc.append(String.format(Locale.US, "[%d:%06.3f]", (int) at / 60, at % 60))
                        .append(line.getValue()).append('\n');
            }
            onScreen.lyrics = lrc.toString();
        } else onScreen.lyrics = found;
        onScreen.fill(view, current.seconds > 0 ? current.seconds : 600);
    }

    private String label(String pkg) {
        try {
            return getPackageManager().getApplicationLabel(getPackageManager().getApplicationInfo(pkg, 0)).toString();
        } catch (Exception hidden) {
            return pkg.substring(pkg.lastIndexOf('.') + 1);
        }
    }

    private void show(final LyricStore.Ask ask, boolean underWay) {
        // looked up again: a retry, or the running time turned up after the title
        boolean again = current != null && current.key.equals(ask.key);
        if (again && onScreen == null) { // a result picked by hand stays
            current = ask;
            return;
        }
        // a new name well into a song as long as the last: the words stay while it is looked up
        final boolean behind = !again && underWay && onScreen != null && foundLevel >= 2
                && Match.sameEdit(current.seconds, ask.seconds);
        stale = behind ? foundLevel != MINE : again && stale;
        if (!again) {
            heard.clear();
            lastLine = "";
        }
        current = ask;
        view.tune(ask.artist, ask.title);
        final int mine = ++lookup;
        onScreen = new Song();
        onScreen.title = ask.title;
        onScreen.seconds = ask.seconds; // the video is matched by length too
        if (ask.artist.length() > 0) onScreen.artist = ask.artist;
        String own = view.mine.load(ask.key);
        if (own != null) { // imported or tapped out: no need to ask anyone
            found = own;
            foundLevel = MINE;
            foundSeconds = 0;
            stale = false;
            draw();
            return;
        }
        // the same song keeps what it shows until there is something better (but not forgotten lyrics)
        if (!behind && (!again || foundLevel == MINE)) {
            found = Lrc.SEARCHING;
            foundLevel = -1;
            foundSeconds = 0;
        }
        if (!behind && !stale) draw(); // a retry behind old words doesn't redraw them either
        store.get(ask, new LyricStore.Listener() {
            public void lyrics(Lrclib.Hit hit, boolean done, boolean failed) {
                if (mine != lookup || !follow) return;
                if (hit != null) {
                    if (stale) { // words found under the last name: only timed ones replace them
                        if (hit.level < 2) return;
                    } else {
                        // timed words on screen stay for this play; anything better is saved for the next
                        if (foundLevel >= 2 && Match.sameEdit(foundSeconds, current.seconds)) return;
                        // early answers only move up a level; the final one is authoritative
                        if (!done && hit.level <= foundLevel) return;
                    }
                    stale = false;
                    boolean shown = hit.lyrics.equals(found);
                    foundLevel = hit.level;
                    found = hit.lyrics;
                    foundSeconds = hit.seconds;
                    if (shown) return;
                } else if (!done) {
                    return;
                } else {
                    if (failed) ui.postDelayed(new Runnable() {
                        public void run() { if (mine == lookup) track = ""; }
                    }, 15000);
                    if (foundLevel > 0) return; // lyrics already on screen aren't taken away
                    found = failed ? "[00:00.50]lrclib unreachable, trying again soon" : "";
                }
                draw();
            }
        });
    }

    /** Looks up the next few picked files now, so their lyrics are ready when they start. */
    private void preload() {
        final ArrayList<Uri> next = new ArrayList<Uri>();
        for (int i = 1; i <= 3 && i < list.size(); i++) next.add(list.get((index + i) % list.size()));
        new Thread(new Runnable() {
            public void run() {
                for (Uri uri : next) {
                    LyricStore.Ask ask = view.tags(uri);
                    if (ask != null) store.prefetch(ask);
                }
            }
        }).start();
    }

    private void askSearch() {
        final EditText box = new EditText(this);
        box.setHint("song title and artist");
        new AlertDialog.Builder(this).setTitle("Search LRCLIB").setView(box)
                .setPositiveButton("Search", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) { find(box.getText().toString()); }
                }).show();
    }

    private void find(final String query) {
        new Thread(new Runnable() {
            public void run() {
                try {
                    final JSONArray found = Lrclib.search("q=" + Lrclib.enc(query));
                    ui.post(new Runnable() {
                        public void run() { choose(found); }
                    });
                } catch (Exception e) {
                    ui.post(new Runnable() {
                        public void run() { toast("Search failed. Check your connection."); }
                    });
                }
            }
        }).start();
    }

    private void choose(final JSONArray found) {
        if (isFinishing()) return;
        if (found.length() == 0) {
            toast("Nothing found");
            return;
        }
        String[] kind = {"no lyrics", "plain", "line synced", "word by word"};
        final Sheet sheet = panel("Search results");
        for (int i = 0; i < found.length(); i++) {
            final JSONObject o = found.optJSONObject(i);
            if (o == null) continue;
            int s = o.optInt("duration");
            sheet.row(o.optString("trackName") + " - " + o.optString("artistName")
                    + "\n" + kind[Lrclib.level(o)] + " · " + String.format(Locale.US, "%d:%02d", s / 60, s % 60),
                    new Sheet.Pick() {
                        public void picked(TextView row) {
                            sheet.close();
                            take(o);
                        }
                    });
        }
        sheet.show();
    }

    /** Puts a search result picked by hand on screen. */
    private void take(JSONObject o) {
        Song song = new Song();
        song.title = o.optString("trackName");
        song.artist = o.optString("artistName");
        song.lyrics = Lrclib.lyrics(o);
        song.seconds = follow && current != null ? current.seconds : (float) o.optDouble("duration", 0);
        // a hand-picked result beats whatever is still being looked up, and is remembered
        String mineKey = songKey();
        if (mineKey != null) view.mine.forget(mineKey); // the newer choice wins
        lookup++;
        onScreen = null;
        view.chosen = view.loads;
        if (follow && current != null && Lrclib.level(o) > 0)
            store.keep(current, new Lrclib.Hit(song.lyrics, Lrclib.level(o), current.seconds));
        boolean preview = view.player == null && !follow;
        if (preview) stylist.song(song.artist, song.title,
                o.isNull("albumName") ? "" : o.optString("albumName"), "", null);
        song.fill(view, preview ? (float) o.optDouble("duration", 240) : view.length);
        if (preview) {
            view.tune(song.artist, song.title);
            view.restart();
        }
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        if (request == 2 && result == RESULT_OK && data != null && data.getData() != null)
            imported(data.getData());
        if (request != 1 || result != RESULT_OK || data == null) return;
        ArrayList<Uri> picked = new ArrayList<Uri>();
        ClipData many = data.getClipData();
        if (many != null)
            for (int i = 0; i < many.getItemCount(); i++) picked.add(many.getItemAt(i).getUri());
        else picked.add(data.getData());
        openFiles(picked);
    }

    @Override
    public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (!follow && view.pausedAt < 0) view.toggle();
    }

    @Override
    protected void onStop() {
        view.ear.close();
        guard.stop();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        if (panel != null) panel.close();
        if (editor != null) editor.close();
        players.stop();
        follow = false;
        ui.removeCallbacksAndMessages(null);
        stylist.close();
        view.loads++;
        view.release();
        view.video = null; // a last frame mustn't start it again
        video.forget();
        online.close();
        super.onDestroy();
    }
}
