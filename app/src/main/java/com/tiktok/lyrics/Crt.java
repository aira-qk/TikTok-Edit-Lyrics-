package com.tiktok.lyrics;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RenderEffect;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.os.Build;
import android.view.View;

/**
 * A picture tube's face without the set around it. Everything is laid out on a square running from -1
 * to 1, which the matrix "tube" puts on the screen.
 */
final class Crt {
    private static final float BX = 0.07f, BY = 0.12f; // how far the sides, then top and bottom, bow
    private static final String WARP = "uniform shader content;uniform float3x3 toFace;uniform float3x3 toView;"
            + "half4 main(float2 at){float3 a=toFace*float3(at,1.0);float2 u=a.xy/a.z;"
            + "float2 w=u*(1.0+float2(" + BX + "*u.y*u.y," + BY + "*u.x*u.x));"
            + "if(abs(w.x)>1.0||abs(w.y)>1.0)return half4(0.0);"
            + "float3 b=toView*float3(w,1.0);return content.eval(b.xy/b.z);}";
    private static final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Shader shade = new RadialGradient(0, 0, 1.45f,
            new int[]{0, 0, 0xC0000000}, new float[]{0, 0.55f, 1}, Shader.TileMode.CLAMP);
    private static final Shader shine = new LinearGradient(-1, -1, 0, 0.3f,
            0x26FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP);
    private static RuntimeShader warp;

    /** Bends the view's picture like the glass (Android 13 on); null takes the bend off. */
    static void bend(View v, Matrix tube) {
        if (Build.VERSION.SDK_INT < 33) return;
        Matrix face = new Matrix();
        if (tube == null || !tube.invert(face)) {
            v.setRenderEffect(null);
            return;
        }
        if (warp == null) warp = new RuntimeShader(WARP);
        warp.setFloatUniform("toFace", columns(face));
        warp.setFloatUniform("toView", columns(tube));
        v.setRenderEffect(RenderEffect.createRuntimeShaderEffect(warp, "content"));
    }

    private static float[] columns(Matrix m) {
        float[] v = new float[9];
        m.getValues(v);
        return new float[]{v[0], v[3], v[6], v[1], v[4], v[7], v[2], v[5], v[8]};
    }

    /** The face's edge, in view pixels: sides that bow out and rounded corners. */
    static void outline(Path path, Matrix tube) {
        float x = 1, y = 1; // where two bowed edges would meet
        for (int i = 0; i < 4; i++) {
            x = 1 / (1 + BX * y * y);
            y = 1 / (1 + BY * x * x);
        }
        float a = y * 0.82f, b = x * 0.89f; // where the sides, and top and bottom, start to round
        path.rewind();
        path.moveTo(1 / (1 + BX * a * a), -a);
        for (int i = -7; i <= 8; i++) path.lineTo(1 / (1 + BX * a * a * i * i / 64), a * i / 8);
        path.quadTo(x, y, b, 1 / (1 + BY * b * b));
        for (int i = 7; i >= -8; i--) path.lineTo(b * i / 8, 1 / (1 + BY * b * b * i * i / 64));
        path.quadTo(-x, y, -1 / (1 + BX * a * a), a);
        for (int i = 7; i >= -8; i--) path.lineTo(-1 / (1 + BX * a * a * i * i / 64), a * i / 8);
        path.quadTo(-x, -y, -b, -1 / (1 + BY * b * b));
        for (int i = -7; i <= 8; i++) path.lineTo(b * i / 8, -1 / (1 + BY * b * b * i * i / 64));
        path.quadTo(x, -y, 1 / (1 + BX * a * a), -a);
        path.close();
        path.transform(tube);
    }

    /** Scanlines, darkened edges and a glare, drawn over the picture inside the outline. */
    static void glass(Canvas c, Path face, Matrix tube, float fit) {
        float[] lines = new float[4 * 96];
        for (int i = 0; i < 96; i++) {
            float v = (i + 0.5f) / 48 - 1;
            lines[4 * i] = -1;
            lines[4 * i + 2] = 1;
            lines[4 * i + 1] = lines[4 * i + 3] = v;
        }
        tube.mapPoints(lines);
        c.save();
        c.clipPath(face);
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2 * fit);
        paint.setColor(0x38000000);
        c.drawLines(lines, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF000000);
        shade.setLocalMatrix(tube);
        paint.setShader(shade);
        c.drawPath(face, paint);
        shine.setLocalMatrix(tube);
        paint.setShader(shine);
        c.drawPath(face, paint);
        c.restore();
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(7 * fit);
        paint.setColor(0xB0000000);
        c.drawPath(face, paint); // the dark lip of the glass
    }
}
