package com.tiktok.lyrics;

import android.app.Activity;
import android.app.Dialog;
import android.content.DialogInterface;
import android.content.res.ColorStateList;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** A panel that rises from the bottom edge: a title over a scrolling column of rows. */
final class Sheet {
    interface Pick {
        void picked(TextView row);
    }

    private final Activity activity;
    private final Dialog dialog;
    private final LinearLayout column;
    private final TextView title;
    private final float dp;
    private final int ink, face, rim;

    Sheet(Activity activity, String heading, Look look) {
        this.activity = activity;
        dp = activity.getResources().getDisplayMetrics().density;
        boolean plain = look.name.length() == 0; // the classic palettes keep the gold panels
        int accent = look.colors[0], back = look.colors[Look.BACK];
        ink = 0xFF000000 | (plain ? 0xE8D98A : Look.mix(accent, 0xFFFFFF, 0.35f));
        face = 0xF4000000 | (plain ? 0x140E04 : Look.mix(back, accent, 0.12f));
        rim = 0xFF000000 | (plain ? 0x8A6A18 : Look.mix(back, accent, 0.5f));

        column = new LinearLayout(activity);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(px(12), px(12), px(12), px(12));
        GradientDrawable panel = new GradientDrawable();
        panel.setColor(face);
        float r = 20 * dp;
        panel.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        panel.setStroke(2, rim);
        column.setBackground(panel);

        title = new TextView(activity);
        title.setText(heading);
        title.setTextSize(18);
        title.setTextColor(0xFFFFFFFF);
        title.setPadding(px(8), px(4), px(8), px(10));
        column.addView(title);

        ScrollView scroll = new ScrollView(activity);
        scroll.addView(column);
        dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(scroll);
    }

    private int px(float v) {
        return (int) (v * dp);
    }

    TextView row(String label, final Pick pick) {
        final TextView b = new TextView(activity);
        b.setText(label);
        b.setTextSize(16);
        b.setTextColor(ink);
        b.setGravity(Gravity.CENTER_VERTICAL);
        b.setPadding(px(16), px(10), px(16), px(10));
        b.setMinHeight(px(48));
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(0x30000000);
        shape.setCornerRadius(px(10));
        shape.setStroke(2, rim);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x44FFFFFF), shape, null));
        b.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                pick.picked(b);
            }
        });
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.setMargins(0, px(3), 0, px(3));
        column.addView(b, p);
        return b;
    }

    void heading(String s) {
        title.setText(s);
    }

    /** Only one of its own rows can close it now. */
    void hold() {
        dialog.setCancelable(false);
    }

    void onClose(final Runnable then) {
        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            public void onDismiss(DialogInterface d) {
                then.run();
            }
        });
    }

    void show() {
        Window w = dialog.getWindow();
        w.setBackgroundDrawable(new ColorDrawable(0));
        w.setGravity(Gravity.BOTTOM);
        // not focusable while it appears, so the status and navigation bars stay away
        w.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
        dialog.show();
        w.setLayout(-1, -2);
        w.getDecorView().setSystemUiVisibility(activity.getWindow().getDecorView().getSystemUiVisibility());
        w.clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
    }

    void close() {
        if (dialog.isShowing()) dialog.dismiss();
    }
}
