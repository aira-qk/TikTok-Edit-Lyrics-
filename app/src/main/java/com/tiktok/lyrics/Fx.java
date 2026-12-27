package com.tiktok.lyrics;

import android.graphics.*;

/** Screen effects built from one soft dot, so no gradients are created per frame. */
final class Fx {
    static final Paint LINES = new Paint(), LIT = new Paint(); // scanlines: dark, and faint light
    private static final Paint light = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private static final Bitmap DOT = Bitmap.createBitmap(128, 128, Bitmap.Config.ALPHA_8);
    private static final RectF box = new RectF();
    private static final Path HEART = new Path(); // about 2 units wide, centred

    static {
        Paint p = new Paint();
        p.setShader(new RadialGradient(64, 64, 64, 0xFF000000, 0, Shader.TileMode.CLAMP));
        new Canvas(DOT).drawRect(0, 0, 128, 128, p);
        Bitmap s = Bitmap.createBitmap(1, 6, Bitmap.Config.ARGB_8888);
        s.setPixel(0, 0, 0x14000000);
        s.setPixel(0, 1, 0x14000000);
        LINES.setShader(stripes(s));
        Bitmap pale = Bitmap.createBitmap(1, 6, Bitmap.Config.ARGB_8888);
        pale.setPixel(0, 3, 0x12FFFFFF);
        pale.setPixel(0, 4, 0x12FFFFFF);
        LIT.setShader(stripes(pale));
        LINES.setFilterBitmap(true); // stays smooth when the plane is tilted or rolled
        LIT.setFilterBitmap(true);
        HEART.moveTo(0, 0.9f);
        HEART.cubicTo(-1.5f, -0.1f, -0.8f, -1.2f, 0, -0.4f);
        HEART.cubicTo(0.8f, -1.2f, 1.5f, -0.1f, 0, 0.9f);
        HEART.close();
    }

    /** A pattern 4.5 page units tall: about the old line spacing on screen at the usual zoom. */
    private static Shader stripes(Bitmap tile) {
        Shader s = new BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
        Matrix m = new Matrix();
        m.setScale(1, 0.75f);
        s.setLocalMatrix(m);
        return s;
    }

    /** Scanlines over a square of the current plane, so they move with whatever the canvas does. */
    static void scanlines(Canvas c, float x, float y, float half, boolean pale) {
        c.drawRect(x - half, y - half, x + half, y + half, LINES);
        if (pale) c.drawRect(x - half, y - half, x + half, y + half, LIT); // dark ones don't show on black
    }

    static void glow(Canvas c, float x, float y, float rx, float ry, int color, int alpha) {
        if (alpha <= 0) return;
        light.setColor(Math.min(255, alpha) << 24 | color & 0xFFFFFF);
        box.set(x - rx, y - ry, x + rx, y + ry);
        c.drawBitmap(DOT, null, box, light);
    }

    static float seconds() {
        return (android.os.SystemClock.uptimeMillis() % 1000000L) / 1000f;
    }

    /** Slow aurora behind the code. */
    static void backdrop(Canvas c, float w, float h, int color, int second, float kick) {
        float u = seconds();
        for (int i = 0; i < 3; i++)
            glow(c, w * (0.5f + 0.45f * Rig.sin(u * (0.11f + i * 0.05f) + i * 2)),
                    h * (0.2f + 0.3f * i + 0.08f * Rig.sin(u * 0.17f + i)), w * 0.8f, h * 0.2f,
                    i == 1 ? LyricView.mix(color, second, 0.6f) : color, (int) (28 + 18 * kick));
    }

    private static float part(float v) {
        return v - (float) Math.floor(v);
    }

    /** The look's own particles. Each is placed by the clock alone, so nothing is kept between frames. */
    static void ambient(Canvas c, Paint p, float w, float h, int effect, int[] theme, int mood, float kick) {
        float u = seconds();
        int main = theme[mood], pale = theme[4];
        switch (effect) {
            case Look.PETALS:
                for (int i = 0; i < 26; i++) {
                    float a = part(i * 0.618f + 0.11f), b = part(i * 0.755f + 0.37f);
                    float size = w * (0.009f + 0.008f * part(i * 0.57f));
                    c.save();
                    c.translate(w * (a + 0.05f * Rig.sin(u * 0.8f + i)),
                            h * (part(b + u * (0.035f + 0.03f * a)) * 1.1f - 0.05f));
                    c.rotate(u * (30 + i % 5 * 14) + i * 47);
                    c.scale(1, 0.4f + 0.5f * Math.abs(Rig.sin(u * 1.4f + i))); // tumbling
                    p.setColor(160 << 24 | (i % 3 == 0 ? pale : main));
                    box.set(-size, -size * 0.65f, size, size * 0.65f);
                    c.drawOval(box, p);
                    c.restore();
                }
                break;
            case Look.ASH:
                for (int i = 0; i < 60; i++) {
                    float a = part(i * 0.618f), b = part(i * 0.755f), k = part(i * 0.57f);
                    p.setColor((60 + (int) (120 * k)) << 24 | (i % 4 == 0 ? main : pale));
                    c.drawCircle(w * part(a + u * 0.006f + 0.02f * Rig.sin(u * 0.6f + i)),
                            h * part(b + u * (0.018f + 0.025f * k)), w * (0.0015f + 0.0035f * k), p);
                }
                break;
            case Look.CONFETTI:
                for (int i = 0; i < 34; i++) {
                    float a = part(i * 0.618f), b = part(i * 0.755f), size = w * 0.01f;
                    c.save();
                    c.translate(w * (a + 0.03f * Rig.sin(u * 1.6f + i)),
                            h * part(b + u * (0.06f + 0.04f * part(i * 0.57f))));
                    c.rotate(u * (90 + i % 4 * 60) + i * 31);
                    c.scale(1, Math.abs(Rig.sin(u * 3 + i))); // flutter
                    p.setColor(175 << 24 | theme[i % 5]);
                    c.drawRect(-size, -size * 0.5f, size, size * 0.5f, p);
                    c.restore();
                }
                break;
            case Look.CLOUDS:
                for (int i = 0; i < 7; i++) {
                    float x = w * (part(i * 0.618f + u * (0.008f + i % 3 * 0.004f)) * 1.8f - 0.4f);
                    float y = h * (0.08f + 0.84f * part(i * 0.755f + 0.2f));
                    for (int j = -1; j <= 1; j++)
                        glow(c, x + j * w * 0.1f, y - (j == 0 ? w * 0.03f : 0), w * 0.17f, w * 0.075f,
                                i % 2 == 0 ? main : pale, 30);
                }
                break;
            case Look.BUBBLES:
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(w * 0.0028f);
                for (int i = 0; i < 24; i++) {
                    float a = part(i * 0.618f), b = part(i * 0.755f), k = part(i * 0.57f);
                    float r = w * (0.006f + 0.018f * k);
                    float x = w * (a + 0.025f * Rig.sin(u * 1.3f + i));
                    float y = h * (1.05f - 1.1f * part(b + u * (0.03f + 0.035f * k)));
                    p.setColor(135 << 24 | (i % 3 == 0 ? pale : main));
                    c.drawCircle(x, y, r, p);
                    c.drawCircle(x - r * 0.35f, y - r * 0.35f, r * 0.12f, p);
                }
                p.setStyle(Paint.Style.FILL);
                break;
            case Look.EMBERS:
                for (int i = 0; i < 36; i++) {
                    float a = part(i * 0.618f), b = part(i * 0.755f), k = part(i * 0.57f);
                    float up = part(b + u * (0.05f + 0.07f * k));
                    float r = w * (0.007f + 0.012f * k) * (1 + 0.3f * kick);
                    glow(c, w * (a + 0.035f * Rig.sin(u * 2 + i * 1.7f)), h * (1 - up), r, r,
                            i % 3 == 0 ? pale : main,
                            (int) (240 * (1 - up) * (0.65f + 0.35f * Rig.sin(u * 7 + i * 3))));
                }
                break;
            case Look.RAIN:
                p.setStrokeWidth(w * 0.0022f);
                for (int i = 0; i < 64; i++) {
                    float a = part(i * 0.618f), b = part(i * 0.755f), k = part(i * 0.57f);
                    float y = h * (part(b + u * (0.6f + 0.35f * k)) * 1.2f - 0.1f);
                    float x = w * (a * 1.25f) - y * 0.14f;
                    p.setColor((50 + (int) (80 * k)) << 24 | (i % 4 == 0 ? pale : main));
                    c.drawLine(x, y, x - h * 0.0045f, y + h * 0.032f, p);
                }
                break;
            case Look.STARS:
                p.setStrokeWidth(w * 0.002f);
                for (int i = 0; i < 38; i++) {
                    float shine = Rig.sin(u * (0.7f + part(i * 0.57f) * 1.6f) + i * 2.1f);
                    if (shine <= 0) continue;
                    float x = w * part(i * 0.618f + 0.05f), y = h * 0.92f * part(i * 0.755f + 0.13f);
                    float r = w * 0.013f * shine;
                    p.setColor((int) (220 * shine) << 24 | (i % 3 == 0 ? main : pale));
                    c.drawLine(x - r, y, x + r, y, p);
                    c.drawLine(x, y - r, x, y + r, p);
                    glow(c, x, y, r, r, main, (int) (150 * shine));
                }
                shootingStars(c, p, w, h, u);
                break;
            case Look.HEARTS:
                for (int i = 0; i < 18; i++) {
                    float a = part(i * 0.618f), b = part(i * 0.755f), k = part(i * 0.57f);
                    float up = part(b + u * (0.035f + 0.03f * k));
                    float size = w * (0.009f + 0.011f * k) * (1 + 0.25f * kick);
                    c.save();
                    c.translate(w * (a + 0.03f * Rig.sin(u + i)), h * (1.05f - 1.1f * up));
                    c.rotate(12 * Rig.sin(u * 1.5f + i));
                    c.scale(size, size);
                    p.setColor((int) (180 * (1 - up)) << 24 | (i % 3 == 0 ? pale : main));
                    c.drawPath(HEART, p);
                    c.restore();
                }
                break;
            case Look.BUTTERFLIES:
                for (int i = 0; i < 7; i++) {
                    float a = part(i * 0.618f), b = part(i * 0.755f + 0.2f);
                    float size = w * (0.018f + 0.01f * part(i * 0.57f));
                    float drift = part(a + u * (i % 2 == 0 ? 0.02f : -0.015f));
                    float flap = 0.25f + 0.75f * Math.abs(Rig.sin(u * 7 + i));
                    c.save();
                    c.translate(w * (drift * 1.2f - 0.1f),
                            h * (0.1f + 0.8f * b) + h * 0.03f * Rig.sin(u * 0.9f + i * 2));
                    c.rotate((i % 2 == 0 ? 25 : -25) + 10 * Rig.sin(u + i));
                    p.setColor(185 << 24 | theme[i % 3]);
                    for (int side = -1; side <= 1; side += 2) {
                        float fore = side * size * flap * 1.3f, hind = side * size * flap;
                        box.set(Math.min(0, fore), -size, Math.max(0, fore), size * 0.15f);
                        c.drawOval(box, p);
                        box.set(Math.min(0, hind), -size * 0.1f, Math.max(0, hind), size * 0.75f);
                        c.drawOval(box, p);
                    }
                    p.setColor(220 << 24 | pale);
                    box.set(-size * 0.09f, -size * 0.65f, size * 0.09f, size * 0.6f);
                    c.drawOval(box, p);
                    c.restore();
                }
                break;
            case Look.BARS:
                for (int i = 0; i < 28; i++) {
                    float level = Math.abs(Rig.sin(u * (2.1f + part(i * 0.618f) * 3) + i))
                            * (0.45f + 0.55f * Math.min(1, kick));
                    p.setColor(115 << 24 | theme[i % 2 == 0 ? mood : 1]);
                    c.drawRect(w * i / 28 + 2, h * (0.99f - 0.075f * level), w * (i + 1) / 28 - 2, h, p);
                }
                break;
            default:
                shootingStars(c, p, w, h, u);
        }
    }

    private static void shootingStars(Canvas c, Paint p, float w, float h, float u) {
        p.setStrokeWidth(3);
        for (int i = 0; i < 2; i++) {
            float k = (u * 0.23f + i * 0.5f) % 1;
            if (k > 0.3f) continue;
            float a = k / 0.3f, x = w * (1.1f - 0.8f * a - 0.15f * i), y = h * (0.08f + 0.17f * i + 0.12f * a);
            p.setColor((int) (160 * Math.sin(a * Math.PI)) << 24 | 0xFFFFFF);
            c.drawLine(x, y, x + w * 0.09f, y - h * 0.014f, p);
        }
    }
}
