package com.tiktok.lyrics;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.DialogInterface;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.util.List;
import java.util.Locale;

/** The tap-along screen: play the song and tap as each line starts. */
final class TapSync {
    interface Player {
        float now();
        void restart();
        void playPause();
        void save(String lrc);
        void closed();
    }

    private final Activity activity;
    private final Player player;
    private final Lrc.Taps taps;
    private final Dialog dialog;
    private final TextView clock, before, line, after, big;
    private final float dp;
    private final Handler ui = new Handler();
    private final Runnable tick = new Runnable() {
        public void run() {
            float t = Math.max(0, player.now());
            clock.setText(String.format(Locale.US, "%d:%04.1f   ·   %d of %d",
                    (int) t / 60, t % 60, taps.done(), taps.total()));
            ui.postDelayed(this, 100);
        }
    };

    TapSync(Activity activity, List<String> lines, final Player player) {
        this.activity = activity;
        this.player = player;
        taps = new Lrc.Taps(lines);
        dp = activity.getResources().getDisplayMetrics().density;

        LinearLayout page = new LinearLayout(activity);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(0xFF08080C);
        page.setPadding(px(16), px(16), px(16), px(16));
        clock = text(page, 14, 0xFF8A93A6);
        before = text(page, 15, 0xFF6A7080);
        line = text(page, 24, 0xFFFFFFFF);
        line.setTypeface(Typeface.DEFAULT_BOLD);
        after = text(page, 17, 0xFF8A93A6);

        big = new TextView(activity);
        big.setTextSize(28);
        big.setTextColor(0xFFE8D98A);
        big.setGravity(Gravity.CENTER);
        big.setBackground(shape(0xFF140E04));
        big.setOnTouchListener(new View.OnTouchListener() {
            public boolean onTouch(View v, MotionEvent e) {
                // the finger going down is the moment, not its lifting
                if (e.getActionMasked() == MotionEvent.ACTION_DOWN && taps.tap(player.now())) refresh();
                return true;
            }
        });
        LinearLayout.LayoutParams fill = new LinearLayout.LayoutParams(-1, 0, 1);
        fill.setMargins(0, px(12), 0, px(12));
        page.addView(big, fill);

        LinearLayout tools = new LinearLayout(activity), end = new LinearLayout(activity);
        button(tools, "Break", new Runnable() {
            public void run() {
                if (taps.pause(player.now())) say("Break marked");
            }
        });
        button(tools, "Undo", new Runnable() {
            public void run() {
                taps.undo();
                refresh();
            }
        });
        button(tools, "⏯", new Runnable() {
            public void run() { player.playPause(); }
        });
        button(tools, "Start over", new Runnable() {
            public void run() {
                taps.clear();
                player.restart();
                refresh();
            }
        });
        button(end, "Cancel", new Runnable() {
            public void run() {
                if (taps.done() == 0) close();
                else confirm("Throw away these timings?", new Runnable() {
                    public void run() { close(); }
                });
            }
        });
        button(end, "Save", new Runnable() {
            public void run() { save(); }
        });
        page.addView(tools);
        page.addView(end);

        dialog = new Dialog(activity, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        dialog.setContentView(page);
        dialog.setCancelable(false); // a stray back swipe must not lose the taps
        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            public void onDismiss(DialogInterface d) {
                ui.removeCallbacks(tick);
                player.closed();
            }
        });
        refresh();
    }

    private int px(float v) {
        return (int) (v * dp);
    }

    private TextView text(LinearLayout page, int size, int color) {
        TextView t = new TextView(activity);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, px(4), 0, px(4));
        page.addView(t);
        return t;
    }

    private GradientDrawable shape(int fill) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(fill);
        shape.setCornerRadius(px(12));
        shape.setStroke(2, 0xFF8A6A18);
        return shape;
    }

    private void button(LinearLayout row, String label, final Runnable then) {
        TextView b = new TextView(activity);
        b.setText(label);
        b.setTextSize(15);
        b.setTextColor(0xFFE8D98A);
        b.setGravity(Gravity.CENTER);
        b.setBackground(shape(0xFF140E04));
        b.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { then.run(); }
        });
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, px(48), 1);
        p.setMargins(px(3), px(3), px(3), px(3));
        row.addView(b, p);
    }

    private void refresh() {
        String was = taps.line(-1), now = taps.line(0), next = taps.line(1);
        before.setText(was == null ? "" : was);
        line.setText(now == null ? "That's every line" : now);
        after.setText(next == null ? "" : next);
        big.setText(now == null ? "Press Save" : "TAP\nwhen this line starts");
    }

    private void say(String s) {
        Toast.makeText(activity, s, Toast.LENGTH_SHORT).show();
    }

    private void confirm(String question, final Runnable yes) {
        new AlertDialog.Builder(activity).setMessage(question)
                .setPositiveButton("Yes", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) { yes.run(); }
                })
                .setNegativeButton("No", null).show();
    }

    private void save() {
        final Runnable keep = new Runnable() {
            public void run() {
                String lrc = taps.build();
                player.save(lrc);
                close();
            }
        };
        int left = taps.total() - taps.done();
        if (taps.done() == 0) say("Nothing tapped yet");
        else if (left > 0) confirm(left + " lines have no time yet and will be left out. Save anyway?", keep);
        else keep.run();
    }

    void show() {
        dialog.show();
        ui.post(tick);
    }

    void close() {
        if (dialog.isShowing()) dialog.dismiss();
    }
}
