package com.tiktok.lyrics;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * A panel of rows. Upright it rises from the bottom edge; held wide it stands at the right side,
 * so the lyrics stay in view either way.
 */
final class Sheet {
    interface Pick {
        void picked(TextView row);
    }

    /** A tap on a stepper: by is -1, 1, or 0 to reset. Returns what to show now. */
    interface Step {
        String step(int by);
    }

    private final Context context;
    private final LinearLayout column;
    private final ScrollView root;
    private final GradientDrawable back = new GradientDrawable();
    private final float dp;
    private final int ink, rim;
    private Dialog dialog; // made by show()
    private int cap;       // the tallest the panel may grow, 0 for no limit

    Sheet(Context context, String heading, Look look) {
        this.context = context;
        dp = context.getResources().getDisplayMetrics().density;
        boolean plain = look.name.length() == 0; // the classic palettes keep the gold panels
        int accent = look.colors[0], under = look.colors[Look.BACK];
        ink = 0xFF000000 | (plain ? 0xE8D98A : Look.mix(accent, 0xFFFFFF, 0.35f));
        rim = 0xFF000000 | (plain ? 0x8A6A18 : Look.mix(under, accent, 0.5f));
        back.setColor(0xF4000000 | (plain ? 0x140E04 : Look.mix(under, accent, 0.12f)));
        back.setStroke(2, rim);

        column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(px(12), px(8), px(12), px(12));

        LinearLayout head = new LinearLayout(context);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text(heading, 17, 0xFFFFFFFF);
        title.setPadding(px(8), 0, px(8), 0);
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        TextView shut = key("\u2715", "Close", new View.OnClickListener() {
            public void onClick(View v) { close(); }
        });
        head.addView(shut, new LinearLayout.LayoutParams(px(44), px(40)));
        column.addView(head);

        root = new ScrollView(context) {
            @Override
            protected void onMeasure(int width, int height) {
                if (cap > 0) {
                    int room = MeasureSpec.getMode(height) == MeasureSpec.UNSPECIFIED
                            ? cap : Math.min(cap, MeasureSpec.getSize(height));
                    height = MeasureSpec.makeMeasureSpec(room, MeasureSpec.AT_MOST);
                }
                super.onMeasure(width, height);
            }
        };
        root.setBackground(back);
        root.addView(column);
        shape();
    }

    private int px(float v) {
        return (int) (v * dp);
    }

    private TextView text(String s, int size, int color) {
        TextView t = new TextView(context);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        return t;
    }

    private Drawable tappable() {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(0x30000000);
        shape.setCornerRadius(px(10));
        shape.setStroke(2, rim);
        return new RippleDrawable(ColorStateList.valueOf(0x44FFFFFF), shape, null);
    }

    /** A small square button. */
    private TextView key(String label, String says, View.OnClickListener then) {
        TextView b = text(label, 18, ink);
        b.setGravity(Gravity.CENTER);
        b.setContentDescription(says);
        b.setBackground(tappable());
        b.setOnClickListener(then);
        return b;
    }

    private void add(View row) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.setMargins(0, px(2), 0, px(2));
        column.addView(row, p);
    }

    private LinearLayout line() {
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(px(44));
        row.setPadding(px(14), px(2), px(6), px(2));
        return row;
    }

    /** A row that is one button. */
    TextView row(String label, final Pick pick) {
        final TextView b = text(label, 15, ink);
        b.setGravity(Gravity.CENTER_VERTICAL);
        b.setPadding(px(14), px(8), px(14), px(8));
        b.setMinHeight(px(44));
        b.setBackground(tappable());
        b.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { pick.picked(b); }
        });
        add(b);
        return b;
    }

    /** A setting: its name at the left, its value at the right. pick gets the value, to rewrite it. */
    void option(String name, String value, final Pick pick) {
        LinearLayout row = line();
        row.setPadding(px(14), px(2), px(14), px(2));
        row.addView(text(name, 15, 0xFFFFFFFF));
        final TextView now = text(value, 15, ink);
        now.setGravity(Gravity.RIGHT);
        now.setPadding(px(12), 0, 0, 0);
        row.addView(now, new LinearLayout.LayoutParams(0, -2, 1));
        row.setBackground(tappable());
        row.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { pick.picked(now); }
        });
        add(row);
    }

    /** A value between two buttons; a tap on the value itself resets it. */
    void stepper(String name, String hint, String value, final Step step) {
        LinearLayout row = line();
        LinearLayout words = new LinearLayout(context);
        words.setOrientation(LinearLayout.VERTICAL);
        words.addView(text(name, 15, 0xFFFFFFFF));
        words.addView(text(hint, 11, 0xFF9AA0AE));
        row.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        final TextView now = text(value, 15, ink);
        now.setGravity(Gravity.CENTER);
        TextView less = key("\u2212", name + " down", new View.OnClickListener() {
            public void onClick(View v) { now.setText(step.step(-1)); }
        });
        TextView more = key("+", name + " up", new View.OnClickListener() {
            public void onClick(View v) { now.setText(step.step(1)); }
        });
        now.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { now.setText(step.step(0)); }
        });
        row.addView(less, new LinearLayout.LayoutParams(px(44), px(40)));
        row.addView(now, new LinearLayout.LayoutParams(px(56), px(40)));
        row.addView(more, new LinearLayout.LayoutParams(px(44), px(40)));
        add(row);
    }

    /** Plain words. */
    void note(String words) {
        TextView t = text(words, 14, 0xFFD0D4DC);
        t.setPadding(px(8), px(4), px(8), px(4));
        add(t);
    }

    private boolean wide() {
        return context.getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
    }

    /** Rounds the corners that face the page and limits the height of the bottom panel. */
    private void shape() {
        float r = 20 * dp;
        boolean wide = wide();
        back.setCornerRadii(wide ? new float[]{r, r, 0, 0, 0, 0, r, r} : new float[]{r, r, r, r, 0, 0, 0, 0});
        cap = wide ? 0 : (int) (context.getResources().getDisplayMetrics().heightPixels * 0.7f);
        root.requestLayout();
    }

    /** Fits the panel to how the phone is held now. */
    void place() {
        shape();
        if (dialog == null || !dialog.isShowing()) return;
        Window w = dialog.getWindow();
        DisplayMetrics screen = context.getResources().getDisplayMetrics();
        boolean wide = wide();
        w.setGravity(wide ? Gravity.RIGHT : Gravity.BOTTOM);
        w.setLayout(wide ? Math.min(px(340), screen.widthPixels * 9 / 20) : -1, wide ? -1 : -2);
    }

    void show() {
        Activity activity = (Activity) context;
        dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(root);
        Window w = dialog.getWindow();
        w.setBackgroundDrawable(new ColorDrawable(0));
        w.setDimAmount(0.2f); // what a setting changes stays visible behind it
        // not focusable while it appears, so the status and navigation bars stay away
        w.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
        dialog.show();
        place();
        w.getDecorView().setSystemUiVisibility(activity.getWindow().getDecorView().getSystemUiVisibility());
        w.clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
    }

    void close() {
        if (dialog != null && dialog.isShowing()) dialog.dismiss();
    }
}
