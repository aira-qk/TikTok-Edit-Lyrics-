package com.tiktok.lyrics;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/** The round gear button, drawn so that it spins exactly around its own centre, ringed by the song's progress. */
final class Gear extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int ink, face, rim;
    private int ring = 0xFFFFFFFF;
    private float done; // how far the song is, 0 to 1

    Gear(Context c) {
        super(c);
    }

    void tint(int ink, int face, int rim) {
        this.ink = ink;
        this.face = face;
        this.rim = rim;
        invalidate();
    }

    void progress(float at, int color) {
        color |= 0xFF000000;
        if (Math.abs(at - done) < 0.001f && color == ring) return;
        done = at;
        ring = color;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        float x = getWidth() / 2f, y = getHeight() / 2f, edge = Math.min(x, y);
        float thick = edge * 0.1f, r = edge - 2.6f * thick;
        p.setStyle(Paint.Style.FILL);
        p.setColor(face);
        c.drawCircle(x, y, r, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2);
        p.setColor(rim);
        c.drawCircle(x, y, r, p);
        p.setStyle(Paint.Style.FILL);
        p.setColor(ink);
        for (int i = 0; i < 8; i++) { // teeth
            c.save();
            c.rotate(i * 45, x, y);
            c.drawRoundRect(x - r * 0.09f, y - r * 0.62f, x + r * 0.09f, y - r * 0.38f,
                    r * 0.04f, r * 0.04f, p);
            c.restore();
        }
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(r * 0.16f);
        c.drawCircle(x, y, r * 0.34f, p);

        // the progress ring, starting at twelve o'clock
        float round = edge - thick;
        p.setStrokeWidth(thick);
        p.setColor(0x50FFFFFF);
        c.drawCircle(x, y, round, p);
        p.setColor(ring);
        c.drawArc(x - round, y - round, x + round, y + round, -90, 360 * done, false, p);
        p.setStyle(Paint.Style.FILL);
        double a = Math.toRadians(360 * done - 90);
        c.drawCircle(x + round * (float) Math.cos(a), y + round * (float) Math.sin(a), thick, p);
    }
}
