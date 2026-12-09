package com.vurgun.karacontroller;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;

/**
 * Live background for the full-screen display: soft blobs in the cover's colors drifting slowly.
 * Cheap on old hardware — the blobs are painted into a tiny 48×32 bitmap and the GPU stretches it
 * with bilinear filtering, so each frame is a few hundred pixels of work at ~20 fps. It animates
 * only while it's on screen, and slows down to a crawl when the music is paused.
 */
final class AuroraView extends View {

    private static final int W = 48, H = 32, N = 5;
    private static final long FADE = 1600, FRAME = 90;
    private static final int[] DEFAULT = {0xFF1DB954, 0xFF1E3264, 0xFF8D67AB, 0xFF148A08, 0xFF27856A};

    // per-blob drift: x speed, y speed, x phase, y phase, radius (in buffer widths)
    private static final float[][] PATH = {
            {0.21f, 0.17f, 0.0f, 1.3f, 0.52f},
            {0.15f, 0.23f, 2.1f, 0.4f, 0.46f},
            {0.27f, 0.13f, 4.0f, 2.6f, 0.42f},
            {0.11f, 0.19f, 1.1f, 4.4f, 0.48f},
            {0.19f, 0.29f, 5.2f, 3.3f, 0.38f},
    };

    private final Bitmap buf = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
    private final Canvas bc = new Canvas(buf);
    private final Paint blob = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint up = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Rect src = new Rect(0, 0, W, H), dst = new Rect();
    private final Matrix mx = new Matrix();
    private final RadialGradient[] shaders = new RadialGradient[N];

    private int[] from = DEFAULT.clone(), to = DEFAULT.clone();
    private final int[] cur = DEFAULT.clone();
    private long switchAt;
    private boolean dirty = true, playing = true;
    private final Runnable frameTick = new Runnable() { @Override public void run() { invalidate(); } };
    private float t, speed = 1f;
    private long last, frame = FRAME;

    AuroraView(Context c) {
        super(c);
        up.setFilterBitmap(true);
        up.setDither(true);
    }

    /** Fade to a new palette (from {@link #palette}). */
    void setColors(int[] c) {
        if (c == null || c.length < N) c = DEFAULT;
        from = cur.clone();
        to = c.clone();
        switchAt = SystemClock.uptimeMillis();
        invalidate();
    }

    void setPlaying(boolean p) { playing = p; }

    /** Milliseconds between frames (default 90). */
    void setFrameDelay(long ms) { frame = ms; }

    /** Drift speed multiplier (1 = default). */
    void setSpeed(float s) { speed = s; }

    /** Color filter applied when the buffer is stretched onto the screen (e.g. more contrast for washed-out panels). */
    void setFilter(android.graphics.ColorFilter f) { up.setColorFilter(f); invalidate(); }

    @Override protected void onVisibilityChanged(View v, int vis) {
        super.onVisibilityChanged(v, vis);
        last = 0;
        if (vis == VISIBLE) invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        long now = SystemClock.uptimeMillis();
        float dt = last == 0 ? 0 : Math.min(0.2f, (now - last) / 1000f);
        last = now;
        t += dt * speed * (playing ? 1f : 0.25f);

        float f = switchAt == 0 ? 1f : Math.min(1f, (now - switchAt) / (float) FADE);
        if (f < 1f || dirty) {
            for (int i = 0; i < N; i++) {
                int c = lerp(from[i], to[i], f);
                if (c != cur[i] || shaders[i] == null) {
                    cur[i] = c;
                    shaders[i] = new RadialGradient(0, 0, 1f, c, c & 0x00FFFFFF, Shader.TileMode.CLAMP);
                }
            }
            dirty = f < 1f;
        }

        // dark base tinted with the first color
        int b = cur[0];
        bc.drawColor(Color.rgb(Color.red(b) / 8, Color.green(b) / 8, Color.blue(b) / 8));
        for (int i = 0; i < N; i++) {
            float[] p = PATH[i];
            float x = W * (0.5f + 0.42f * (float) Math.sin(t * p[0] + p[2]));
            float y = H * (0.5f + 0.45f * (float) Math.cos(t * p[1] + p[3]));
            float r = W * p[4] * (1f + 0.08f * (float) Math.sin(t * 0.4f + i));
            mx.setScale(r, r);
            mx.postTranslate(x, y);
            shaders[i].setLocalMatrix(mx);
            blob.setShader(shaders[i]);
            blob.setAlpha(i == 0 ? 255 : 200);
            bc.drawCircle(x, y, r, blob);
        }

        dst.set(0, 0, getWidth(), getHeight());
        canvas.drawBitmap(buf, src, dst, up);
        removeCallbacks(frameTick);
        if (isShown()) postDelayed(frameTick, frame);
    }

    /**
     * Five distinct colors from the cover: the most colorful pixels whose hues differ from each other;
     * if the cover is nearly one color, the rest are hue-shifted neighbours so the blobs still read apart.
     */
    static int[] palette(Bitmap b) {
        Bitmap s = Bitmap.createScaledBitmap(b, 12, 12, true);
        float[][] px = new float[144][];
        int n = 0;
        for (int x = 0; x < 12; x++) for (int y = 0; y < 12; y++) {
            float[] hsv = new float[3];
            Color.colorToHSV(s.getPixel(x, y), hsv);
            if (hsv[2] > 0.15f) px[n++] = hsv;
        }
        // most colorful first
        java.util.Arrays.sort(px, 0, n, new java.util.Comparator<float[]>() {
            @Override public int compare(float[] a, float[] c) { return Float.compare(c[1] * c[2], a[1] * a[2]); }
        });
        float[][] pick = new float[N][];
        int k = 0;
        for (int i = 0; i < n && k < N; i++) {
            boolean far = true;
            for (int j = 0; j < k; j++) if (hueDist(px[i][0], pick[j][0]) < 28f) { far = false; break; }
            if (far) pick[k++] = px[i];
        }
        if (k == 0) pick[k++] = new float[]{140f, 0.7f, 0.7f};
        float[] base = pick[0];
        float[] shifts = {32f, -32f, 64f, -64f};
        for (int i = 0; k < N; i++, k++)
            pick[k] = new float[]{(base[0] + shifts[i % 4] + 360f) % 360f, base[1], base[2] * (i % 2 == 0 ? 0.8f : 1f)};
        int[] out = new int[N];
        for (int i = 0; i < N; i++) out[i] = lift(pick[i]);
        return out;
    }

    private static float hueDist(float a, float b) {
        float d = Math.abs(a - b) % 360f;
        return d > 180f ? 360f - d : d;
    }

    private static int lift(float[] c) {
        float[] hsv = c.clone();
        hsv[1] = Math.max(0.35f, Math.min(1f, hsv[1] * 1.3f));
        hsv[2] = Math.max(0.40f, Math.min(0.85f, hsv[2] * 1.15f));
        return Color.HSVToColor(hsv);
    }

    private static int lerp(int a, int b, float f) {
        return Color.rgb(
                (int) (Color.red(a) + (Color.red(b) - Color.red(a)) * f),
                (int) (Color.green(a) + (Color.green(b) - Color.green(a)) * f),
                (int) (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * f));
    }
}
