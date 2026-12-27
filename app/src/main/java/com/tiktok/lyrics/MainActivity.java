package com.tiktok.lyrics;

import android.animation.ObjectAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.*;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.media.MediaPlayer;
import android.media.session.MediaController;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.*;
import java.util.*;
import org.json.*;

public class MainActivity extends Activity {
    private LyricView view;
    private LinearLayout bar;
    private final ArrayList<Uri> list = new ArrayList<Uri>();
    private int index;
    private boolean follow;
    private MediaController remote;
    private Players players;
    private LyricStore store;
    private String track = "", app = "";
    private float trackSeconds;
    private boolean aheadSaid;
    private LyricStore.Ask current; // the song on screen while following
    private int lookup;             // answers to older lookups are dropped
    private Song onScreen;          // the followed song; null once a result is picked by hand
    private String found = "";      // LRCLIB's answer for it, or the placeholder meanwhile
    private int foundLevel;         // how good that answer is, -1 while there is none
    private final TreeMap<Float, String> heard = new TreeMap<Float, String>(); // title lines by position
    private String lastLine = "";
    private final Handler ui = new Handler();
    private Stylist stylist;
    private Look songLook = Look.classic(0); // what the current song calls for
    private int mode;                        // 0 follows the song, 1 and up is a fixed palette
    private final ArrayList<TextView> buttons = new ArrayList<TextView>();

    private Gear gear;
    private int turn; // which of SIDES the screen is held to
    private static final String[] TURNS = {"Screen: auto", "Screen: tall", "Screen: wide"};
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
                if (list.size() > 1) act(3);
            }
        };

        view.clean = getPreferences(MODE_PRIVATE).getBoolean("clean", false);
        view.immersive = getPreferences(MODE_PRIVATE).getBoolean("immersive", true);
        turn = getPreferences(MODE_PRIVATE).getInt("turn", 0);
        setRequestedOrientation(SIDES[turn]);
        bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.VERTICAL);
        bar.setPadding(12, 12, 12, 0);
        bar.setVisibility(View.INVISIBLE); // still laid out, so the buttons know where to fly from
        bar.setClipChildren(false);
        bar.setClipToPadding(false);
        LinearLayout top = new LinearLayout(this), middle = new LinearLayout(this),
                low = new LinearLayout(this);
        String[] names = {"⏮", "⏯", "⏹", "⏭", "Open", "Search", "Apps", "−0.1s", "+0.1s", "Theme",
                view.clean ? "Effects: off" : "Effects: on",
                view.immersive ? "Immersive: on" : "Immersive: off", TURNS[turn]};
        LinearLayout extra = new LinearLayout(this);
        for (int i = 0; i < names.length; i++)
            button(i < 4 ? top : i > 10 ? extra : i == 7 || i == 8 || i == 10 ? low : middle, names[i], i);
        for (LinearLayout row : new LinearLayout[]{top, middle, low, extra}) {
            row.setClipChildren(false);
            bar.addView(row);
        }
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
        root.addView(view);
        FrameLayout.LayoutParams above = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        above.bottomMargin = (int) (80 * dp);
        root.addView(bar, above);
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
    }

    @Override
    protected void onResume() {
        super.onResume();
        // picks following back up after a restart, a rotation or the trip to the access settings
        if (!follow && getPreferences(MODE_PRIVATE).getBoolean("follow", false)) startFollowing();
    }

    private void button(LinearLayout row, String label, final int action) {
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
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0,
                (int) (48 * getResources().getDisplayMetrics().density), 1);
        p.setMargins(6, 6, 6, 6);
        row.addView(b, p);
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
        } else if (action == 9) {
            mode = (mode + 1) % (Look.CLASSIC.length + 1);
            getPreferences(MODE_PRIVATE).edit().putInt("look", mode).apply();
            dress();
            toast("Theme: " + (mode > 0 ? Look.CLASSIC[mode - 1]
                    : songLook.name.length() > 0 ? "Auto \u00b7 " + songLook.name : "Auto, follows the song"));
        } else if (action == 11) {
            view.immersive = !view.immersive;
            getPreferences(MODE_PRIVATE).edit().putBoolean("immersive", view.immersive).apply();
            buttons.get(11).setText(view.immersive ? "Immersive: on" : "Immersive: off");
            view.invalidate();
        } else if (action == 12) {
            turn = (turn + 1) % SIDES.length;
            getPreferences(MODE_PRIVATE).edit().putInt("turn", turn).apply();
            buttons.get(12).setText(TURNS[turn]);
            setRequestedOrientation(SIDES[turn]);
        } else if (action == 10) {
            view.clean = !view.clean;
            getPreferences(MODE_PRIVATE).edit().putBoolean("clean", view.clean).apply();
            buttons.get(10).setText(view.clean ? "Effects: off" : "Effects: on");
            view.invalidate();
        } else {
            view.nudge(action == 7 ? -0.1f : 0.1f);
            toast(String.format(Locale.US, "Lyrics offset %+.1fs", view.offset));
        }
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
        view.pausedAt = -1;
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
        if (!now.app.equals(app)) {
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
            show(song);
        }
        if (now.line != null) hear(now.line);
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

    private void show(final LyricStore.Ask ask) {
        if (current == null || !current.key.equals(ask.key)) { // another song, not a retry of this one
            heard.clear();
            lastLine = "";
        }
        current = ask;
        view.tune(ask.artist, ask.title);
        final int mine = ++lookup;
        onScreen = new Song();
        onScreen.title = ask.title;
        if (ask.artist.length() > 0) onScreen.artist = ask.artist;
        found = "[00:00.50]searching lrclib";
        foundLevel = -1;
        draw();
        store.get(ask, new LyricStore.Listener() {
            public void lyrics(Lrclib.Hit hit, boolean done, boolean failed) {
                if (mine != lookup || !follow) return;
                if (hit != null) {
                    // early answers only move up a level; the final one is authoritative
                    if (!done && hit.level <= foundLevel || hit.lyrics.equals(found)) return;
                    foundLevel = hit.level;
                    found = hit.lyrics;
                } else if (!done) {
                    return;
                } else {
                    found = failed ? "[00:00.50]lrclib unreachable, trying again soon" : "";
                    if (failed) ui.postDelayed(new Runnable() {
                        public void run() { if (mine == lookup) track = ""; }
                    }, 15000);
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
        String[] names = new String[found.length()];
        for (int i = 0; i < names.length; i++) {
            JSONObject o = found.optJSONObject(i);
            int s = o.optInt("duration");
            names[i] = o.optString("trackName") + " - " + o.optString("artistName")
                    + "\n" + kind[Lrclib.level(o)] + " · " + String.format(Locale.US, "%d:%02d", s / 60, s % 60);
        }
        new AlertDialog.Builder(this).setItems(names, new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface dialog, int which) {
                JSONObject o = found.optJSONObject(which);
                Song song = new Song();
                song.title = o.optString("trackName");
                song.artist = o.optString("artistName");
                song.lyrics = Lrclib.lyrics(o);
                // a hand-picked result beats whatever is still being looked up, and is remembered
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
        }).show();
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        if (request != 1 || result != RESULT_OK || data == null) return;
        list.clear();
        ClipData many = data.getClipData();
        if (many != null)
            for (int i = 0; i < many.getItemCount(); i++) list.add(many.getItemAt(i).getUri());
        else list.add(data.getData());
        index = 0;
        view.audio(list.get(0));
        preload();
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
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        players.stop();
        follow = false;
        ui.removeCallbacksAndMessages(null);
        stylist.close();
        view.loads++;
        view.release();
        super.onDestroy();
    }
}
