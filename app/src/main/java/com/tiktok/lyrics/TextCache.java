package com.tiktok.lyrics;

import android.graphics.*;
import android.util.LruCache;

/** Text and its glow are rasterised once into alpha masks; after that each draw is a tinted quad. */
final class TextCache {
    private static final class Sprite {
        final Bitmap bitmap;
        final float k, advance, top; // pixels per unit, text width and font top in pixels
        final int pad;

        Sprite(Bitmap bitmap, float k, float advance, float top, int pad) {
            this.bitmap = bitmap;
            this.k = k;
            this.advance = advance;
            this.top = top;
            this.pad = pad;
        }
    }

    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG | Paint.LINEAR_TEXT_FLAG),
            quad = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Rect src = new Rect();
    private final RectF dst = new RectF();
    private final LruCache<String, Sprite> sprites = new LruCache<String, Sprite>(
            (int) Math.min(32 << 20, Runtime.getRuntime().maxMemory() / 6)) {
        @Override
        protected int sizeOf(String key, Sprite s) {
            return s.bitmap.getByteCount();
        }
    };

    /** Bitmap pixels per design unit. */
    float density = 2;

    TextCache(Typeface face) {
        ink.setTypeface(face);
    }

    /**
     * radius 0 draws crisp text, radius > 0 only its blur.
     * Nothing past reveal units of the text is shown.
     */
    void draw(Canvas c, String s, float x, float y, float size, int argb, float radius, float reveal) {
        if (argb >>> 24 == 0 || s.length() == 0 || reveal <= 0) return;
        float k = radius == 0 ? density : density / (radius > 6 ? 4 : 2);
        String key = s + '\n' + (int) size + ':' + (int) (radius * 4) + ':' + (int) (k * 100);
        Sprite sprite = sprites.get(key);
        if (sprite == null) sprites.put(key, sprite = render(s, size, radius, k));

        int right = sprite.bitmap.getWidth(), height = sprite.bitmap.getHeight();
        if (reveal * sprite.k < sprite.advance) right = Math.min(right, sprite.pad + Math.round(reveal * sprite.k));
        float unit = 1 / sprite.k;
        float left = x - sprite.pad * unit, top = y + (sprite.top - sprite.pad) * unit;
        src.set(0, 0, right, height);
        dst.set(left, top, left + right * unit, top + height * unit);
        quad.setColor(argb);
        c.drawBitmap(sprite.bitmap, src, dst, quad);
    }

    private Sprite render(String s, float size, float radius, float k) {
        ink.setTextSize(size);
        k = Math.min(k, 3800 / (ink.measureText(s) + 4 * radius + 8)); // stay under the texture limit
        ink.setTextSize(size * k);
        ink.setMaskFilter(radius > 0 ? new BlurMaskFilter(radius * k, BlurMaskFilter.Blur.NORMAL) : null);
        Paint.FontMetrics font = ink.getFontMetrics();
        float advance = ink.measureText(s);
        int pad = (int) Math.ceil(2 * radius * k) + 2;
        Bitmap bitmap = Bitmap.createBitmap((int) Math.ceil(advance) + 2 * pad,
                (int) Math.ceil(font.bottom - font.top) + 2 * pad, Bitmap.Config.ALPHA_8);
        new Canvas(bitmap).drawText(s, pad, pad - font.top, ink);
        return new Sprite(bitmap, k, advance, font.top, pad);
    }
}
