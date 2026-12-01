package com.vurgun.karacontroller;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/** Horizontal slider with a round knob (used for volume). */
final class Slider extends View {
    interface Listener { float get(); void set(float v); }

    private final Listener l;
    private float value;
    int fillColor = Color.WHITE;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();

    Slider(Context c, Listener l) { super(c); this.l = l; value = clamp(l.get()); }

    /** Re-read the value from the listener (e.g. after an external change). */
    void refresh() { value = clamp(l.get()); invalidate(); }

    @Override protected void onDraw(Canvas c) {
        float d = getResources().getDisplayMetrics().density;
        float w = getWidth(), h = getHeight(), kr = 13 * d, cy = h / 2f;
        float x0 = kr, x1 = w - kr, x = x0 + (x1 - x0) * value;
        p.setColor(0xFF3A3A3C);
        r.set(x0, cy - 2 * d, x1, cy + 2 * d);
        c.drawRoundRect(r, 2 * d, 2 * d, p);
        p.setColor(fillColor);
        r.set(x0, cy - 2 * d, x, cy + 2 * d);
        c.drawRoundRect(r, 2 * d, 2 * d, p);
        p.setColor(0x33000000);
        c.drawCircle(x, cy + d, kr, p);
        p.setColor(Color.WHITE);
        c.drawCircle(x, cy, kr, p);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN) getParent().requestDisallowInterceptTouchEvent(true);
        float kr = 13 * getResources().getDisplayMetrics().density;
        value = clamp((e.getX() - kr) / (getWidth() - 2 * kr));
        invalidate();
        if (a == MotionEvent.ACTION_MOVE || a == MotionEvent.ACTION_UP) l.set(value);
        return true;
    }

    private static float clamp(float v) { return Math.max(0f, Math.min(1f, v)); }
}
