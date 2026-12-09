package com.vurgun.karacontroller;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/** Small SF-Symbols-like line glyphs drawn in code (no image assets). */
final class Glyphs {
    static final int WIFI = 0, BT = 1, ROT_LOCK = 2, BELL = 3, SUN = 4, SPEAKER = 5, GEAR = 6,
            CAMERA = 7, CALC = 8, CLOCK = 9, BELL_OFF = 10, GRID = 11, INFO = 12, LOCK = 13,
            LOCATION = 14, PERSON = 15, GLOBE = 16, BATTERY = 17, STORAGE = 18, HOME = 19,
            KEYBOARD = 20, DISPLAY = 21, CHECK = 22, PLAY = 23, PAUSE = 24, NEXT = 25, PREV = 26,
            LIST = 27, LYRICS = 28, SHUFFLE = 29, REPEAT = 30, REPEAT_ONE = 31,
            HEART = 32, HEART_FILL = 33, EXPAND = 34, LIBRARY = 35, BACK = 36, SEARCH = 37, MOON = 38,
            CLOUD = 39, PARTLY = 40, PARTLY_NIGHT = 41, RAIN = 42, SNOW = 43, STORM = 44, FOG = 45;

    private final Paint st = new Paint(Paint.ANTI_ALIAS_FLAG), fl = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF o = new RectF();
    private final float d;

    Glyphs(float density) {
        d = density;
        st.setStyle(Paint.Style.STROKE);
        st.setStrokeCap(Paint.Cap.ROUND);
        st.setStrokeJoin(Paint.Join.ROUND);
        fl.setStyle(Paint.Style.FILL);
    }

    /** Draws glyph centered at (cx,cy) fitting a box of size s. */
    void draw(Canvas c, int type, float cx, float cy, float s, int color) {
        st.setColor(color);
        fl.setColor(color);
        st.setStrokeWidth(Math.max(1.5f * d, s * 0.09f));
        float h = s / 2f;
        path.reset();
        switch (type) {
            case WIFI: {
                float by = cy + h * 0.62f;
                for (int i = 1; i <= 3; i++) {
                    float rr = h * 0.48f * i;
                    o.set(cx - rr, by - rr, cx + rr, by + rr);
                    c.drawArc(o, 225, 90, false, st);
                }
                c.drawCircle(cx, by - h * 0.04f, s * 0.08f, fl);
                break;
            }
            case BT: {
                float x0 = cx - h * 0.42f, x1 = cx + h * 0.42f;
                path.moveTo(x0, cy - h * 0.45f);
                path.lineTo(x1, cy + h * 0.42f);
                path.lineTo(cx, cy + h * 0.88f);
                path.lineTo(cx, cy - h * 0.88f);
                path.lineTo(x1, cy - h * 0.42f);
                path.lineTo(x0, cy + h * 0.45f);
                c.drawPath(path, st);
                break;
            }
            case ROT_LOCK: {
                float rr = h * 0.82f;
                o.set(cx - rr, cy - rr, cx + rr, cy + rr);
                c.drawArc(o, -70, 310, false, st);
                float ax = cx + rr * (float) Math.cos(Math.toRadians(-70));
                float ay = cy + rr * (float) Math.sin(Math.toRadians(-70));
                path.moveTo(ax - h * 0.38f, ay - h * 0.12f);
                path.lineTo(ax, ay);
                path.lineTo(ax - h * 0.05f, ay + h * 0.38f);
                c.drawPath(path, st);
                // lock
                c.drawRoundRect(new RectF(cx - h * 0.32f, cy - h * 0.05f, cx + h * 0.32f, cy + h * 0.42f), h * 0.08f, h * 0.08f, fl);
                Paint thin = new Paint(st);
                thin.setStrokeWidth(st.getStrokeWidth() * 0.75f);
                o.set(cx - h * 0.2f, cy - h * 0.38f, cx + h * 0.2f, cy + h * 0.02f);
                c.drawArc(o, 180, 180, false, thin);
                break;
            }
            case BELL:
            case BELL_OFF: {
                path.moveTo(cx - h * 0.78f, cy + h * 0.42f);
                path.lineTo(cx + h * 0.78f, cy + h * 0.42f);
                path.lineTo(cx + h * 0.6f, cy + h * 0.15f);
                path.lineTo(cx + h * 0.6f, cy - h * 0.15f);
                o.set(cx - h * 0.6f, cy - h * 0.78f, cx + h * 0.6f, cy + h * 0.42f);
                path.arcTo(o, 0, -180, false);
                path.lineTo(cx - h * 0.6f, cy + h * 0.15f);
                path.close();
                c.drawPath(path, fl);
                c.drawCircle(cx, cy + h * 0.68f, s * 0.08f, fl);
                if (type == BELL_OFF) {
                    Paint cut = new Paint(st);
                    cut.setStrokeWidth(st.getStrokeWidth() * 1.1f);
                    c.drawLine(cx - h * 0.85f, cy - h * 0.85f, cx + h * 0.85f, cy + h * 0.85f, cut);
                }
                break;
            }
            case SUN: {
                c.drawCircle(cx, cy, h * 0.36f, fl);
                for (int i = 0; i < 8; i++) {
                    double a = Math.PI / 4 * i;
                    c.drawLine(cx + (float) Math.cos(a) * h * 0.62f, cy + (float) Math.sin(a) * h * 0.62f,
                            cx + (float) Math.cos(a) * h * 0.86f, cy + (float) Math.sin(a) * h * 0.86f, st);
                }
                break;
            }
            case SPEAKER: {
                path.moveTo(cx - h * 0.85f, cy - h * 0.3f);
                path.lineTo(cx - h * 0.45f, cy - h * 0.3f);
                path.lineTo(cx, cy - h * 0.75f);
                path.lineTo(cx, cy + h * 0.75f);
                path.lineTo(cx - h * 0.45f, cy + h * 0.3f);
                path.lineTo(cx - h * 0.85f, cy + h * 0.3f);
                path.close();
                c.drawPath(path, fl);
                o.set(cx - h * 0.2f, cy - h * 0.45f, cx + h * 0.5f, cy + h * 0.45f);
                c.drawArc(o, -50, 100, false, st);
                o.set(cx - h * 0.3f, cy - h * 0.85f, cx + h * 0.85f, cy + h * 0.85f);
                c.drawArc(o, -50, 100, false, st);
                break;
            }
            case GEAR: {
                c.save();
                for (int i = 0; i < 8; i++) {
                    c.rotate(45, cx, cy);
                    c.drawRoundRect(new RectF(cx - h * 0.14f, cy - h * 0.9f, cx + h * 0.14f, cy - h * 0.5f), h * 0.05f, h * 0.05f, fl);
                }
                c.restore();
                c.drawCircle(cx, cy, h * 0.6f, fl);
                Paint hole = new Paint(Paint.ANTI_ALIAS_FLAG);
                hole.setColor(Color.argb(255, 0x3A, 0x3A, 0x3C));
                c.drawCircle(cx, cy, h * 0.24f, hole);
                break;
            }
            case CAMERA: {
                c.drawRoundRect(new RectF(cx - h * 0.9f, cy - h * 0.48f, cx + h * 0.9f, cy + h * 0.7f), h * 0.2f, h * 0.2f, fl);
                c.drawRoundRect(new RectF(cx - h * 0.35f, cy - h * 0.72f, cx + h * 0.35f, cy - h * 0.3f), h * 0.12f, h * 0.12f, fl);
                Paint hole = new Paint(Paint.ANTI_ALIAS_FLAG);
                hole.setColor(Color.argb(255, 0x3A, 0x3A, 0x3C));
                c.drawCircle(cx, cy + h * 0.1f, h * 0.38f, hole);
                c.drawCircle(cx, cy + h * 0.1f, h * 0.22f, fl);
                break;
            }
            case CALC: {
                st.setStrokeWidth(Math.max(1.5f * d, s * 0.08f));
                c.drawRoundRect(new RectF(cx - h * 0.68f, cy - h * 0.9f, cx + h * 0.68f, cy + h * 0.9f), h * 0.2f, h * 0.2f, st);
                c.drawRect(cx - h * 0.4f, cy - h * 0.6f, cx + h * 0.4f, cy - h * 0.3f, fl);
                for (int r = 0; r < 2; r++) for (int k = 0; k < 2; k++)
                    c.drawCircle(cx - h * 0.25f + k * h * 0.5f, cy + h * 0.05f + r * h * 0.45f, s * 0.06f, fl);
                break;
            }
            case CLOCK: {
                c.drawCircle(cx, cy, h * 0.82f, st);
                c.drawLine(cx, cy, cx, cy - h * 0.48f, st);
                c.drawLine(cx, cy, cx + h * 0.36f, cy + h * 0.2f, st);
                break;
            }
            case GRID: {
                float q = h * 0.7f, g = h * 0.16f; // square size, gap
                for (int i = 0; i < 2; i++) for (int k = 0; k < 2; k++) {
                    float x = cx - q - g / 2 + k * (q + g), y = cy - q - g / 2 + i * (q + g);
                    c.drawRoundRect(new RectF(x, y, x + q, y + q), q * 0.28f, q * 0.28f, fl);
                }
                break;
            }
            case INFO: {
                c.drawCircle(cx, cy - h * 0.55f, s * 0.08f, fl);
                st.setStrokeWidth(s * 0.14f);
                c.drawLine(cx, cy - h * 0.12f, cx, cy + h * 0.72f, st);
                break;
            }
            case LOCK: {
                c.drawRoundRect(new RectF(cx - h * 0.62f, cy - h * 0.1f, cx + h * 0.62f, cy + h * 0.8f), h * 0.15f, h * 0.15f, fl);
                o.set(cx - h * 0.38f, cy - h * 0.8f, cx + h * 0.38f, cy + h * 0.05f);
                c.drawArc(o, 180, 180, false, st);
                c.drawLine(cx - h * 0.38f, cy - h * 0.38f, cx - h * 0.38f, cy - h * 0.1f, st);
                c.drawLine(cx + h * 0.38f, cy - h * 0.38f, cx + h * 0.38f, cy - h * 0.1f, st);
                break;
            }
            case LOCATION: {
                path.moveTo(cx + h * 0.75f, cy - h * 0.75f);
                path.lineTo(cx - h * 0.8f, cy - h * 0.05f);
                path.lineTo(cx - h * 0.05f, cy + h * 0.05f);
                path.lineTo(cx + h * 0.05f, cy + h * 0.8f);
                path.close();
                c.drawPath(path, fl);
                break;
            }
            case PERSON: {
                c.drawCircle(cx, cy - h * 0.38f, h * 0.36f, fl);
                o.set(cx - h * 0.78f, cy + h * 0.1f, cx + h * 0.78f, cy + h * 1.4f);
                c.drawArc(o, 180, 180, true, fl);
                break;
            }
            case GLOBE: {
                c.drawCircle(cx, cy, h * 0.85f, st);
                o.set(cx - h * 0.38f, cy - h * 0.85f, cx + h * 0.38f, cy + h * 0.85f);
                c.drawOval(o, st);
                c.drawLine(cx - h * 0.85f, cy, cx + h * 0.85f, cy, st);
                break;
            }
            case BATTERY: {
                Paint t = new Paint(st);
                t.setStrokeWidth(st.getStrokeWidth() * 0.8f);
                c.drawRoundRect(new RectF(cx - h * 0.85f, cy - h * 0.42f, cx + h * 0.65f, cy + h * 0.42f), h * 0.16f, h * 0.16f, t);
                c.drawRect(cx + h * 0.72f, cy - h * 0.16f, cx + h * 0.88f, cy + h * 0.16f, fl);
                c.drawRect(cx - h * 0.66f, cy - h * 0.24f, cx + h * 0.2f, cy + h * 0.24f, fl);
                break;
            }
            case STORAGE: {
                for (int i = 0; i < 3; i++) {
                    float y = cy - h * 0.72f + i * h * 0.52f;
                    c.drawRoundRect(new RectF(cx - h * 0.8f, y, cx + h * 0.8f, y + h * 0.42f), h * 0.1f, h * 0.1f, fl);
                }
                break;
            }
            case HOME: {
                path.moveTo(cx - h * 0.85f, cy - h * 0.02f);
                path.lineTo(cx, cy - h * 0.82f);
                path.lineTo(cx + h * 0.85f, cy - h * 0.02f);
                c.drawPath(path, st);
                c.drawRect(cx - h * 0.55f, cy - h * 0.1f, cx + h * 0.55f, cy + h * 0.8f, fl);
                break;
            }
            case KEYBOARD: {
                Paint t = new Paint(st);
                t.setStrokeWidth(st.getStrokeWidth() * 0.8f);
                c.drawRoundRect(new RectF(cx - h * 0.9f, cy - h * 0.55f, cx + h * 0.9f, cy + h * 0.55f), h * 0.15f, h * 0.15f, t);
                for (int r = 0; r < 2; r++) for (int k = 0; k < 4; k++)
                    c.drawCircle(cx - h * 0.54f + k * h * 0.36f, cy - h * 0.2f + r * h * 0.3f, s * 0.04f, fl);
                c.drawLine(cx - h * 0.35f, cy + h * 0.32f, cx + h * 0.35f, cy + h * 0.32f, t);
                break;
            }
            case DISPLAY: {
                Paint t = new Paint(fl);
                t.setTextAlign(Paint.Align.CENTER);
                t.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
                t.setTextSize(s * 0.95f);
                c.drawText("A", cx - h * 0.3f, cy + h * 0.66f, t);
                t.setTextSize(s * 0.6f);
                c.drawText("A", cx + h * 0.55f, cy + h * 0.66f, t);
                break;
            }
            case PLAY: {
                Paint t = new Paint(fl);
                t.setPathEffect(new android.graphics.CornerPathEffect(h * 0.18f));
                path.moveTo(cx - h * 0.55f, cy - h * 0.8f);
                path.lineTo(cx + h * 0.85f, cy);
                path.lineTo(cx - h * 0.55f, cy + h * 0.8f);
                path.close();
                c.drawPath(path, t);
                break;
            }
            case PAUSE: {
                float bw = h * 0.42f, r = h * 0.12f;
                c.drawRoundRect(new RectF(cx - h * 0.72f, cy - h * 0.8f, cx - h * 0.72f + bw, cy + h * 0.8f), r, r, fl);
                c.drawRoundRect(new RectF(cx + h * 0.72f - bw, cy - h * 0.8f, cx + h * 0.72f, cy + h * 0.8f), r, r, fl);
                break;
            }
            case NEXT:
            case PREV: {
                c.save();
                if (type == PREV) c.scale(-1, 1, cx, cy);
                Paint t = new Paint(fl);
                t.setPathEffect(new android.graphics.CornerPathEffect(h * 0.12f));
                for (int k = 0; k < 2; k++) {
                    float x0 = cx - h * 0.9f + k * h * 0.85f;
                    path.reset();
                    path.moveTo(x0, cy - h * 0.62f);
                    path.lineTo(x0 + h * 0.85f, cy);
                    path.lineTo(x0, cy + h * 0.62f);
                    path.close();
                    c.drawPath(path, t);
                }
                c.drawRoundRect(new RectF(cx + h * 0.72f, cy - h * 0.62f, cx + h * 0.9f, cy + h * 0.62f), h * 0.06f, h * 0.06f, fl);
                c.restore();
                break;
            }
            case LIST: {
                for (int i = 0; i < 3; i++) {
                    float y = cy - h * 0.55f + i * h * 0.55f;
                    c.drawCircle(cx - h * 0.72f, y, s * 0.06f, fl);
                    c.drawLine(cx - h * 0.4f, y, cx + h * 0.85f, y, st);
                }
                break;
            }
            case LYRICS: {
                // speech bubble with two text lines
                Paint t = new Paint(st);
                t.setStrokeWidth(st.getStrokeWidth() * 0.85f);
                c.drawRoundRect(new RectF(cx - h * 0.88f, cy - h * 0.72f, cx + h * 0.88f, cy + h * 0.45f), h * 0.3f, h * 0.3f, t);
                path.moveTo(cx - h * 0.45f, cy + h * 0.42f);
                path.lineTo(cx - h * 0.55f, cy + h * 0.88f);
                path.lineTo(cx - h * 0.05f, cy + h * 0.45f);
                c.drawPath(path, t);
                c.drawLine(cx - h * 0.48f, cy - h * 0.32f, cx + h * 0.48f, cy - h * 0.32f, t);
                c.drawLine(cx - h * 0.48f, cy + h * 0.02f, cx + h * 0.2f, cy + h * 0.02f, t);
                break;
            }
            case SHUFFLE: {
                Paint t = new Paint(st);
                t.setStrokeWidth(st.getStrokeWidth() * 0.85f);
                path.moveTo(cx - h * 0.9f, cy - h * 0.5f);
                path.cubicTo(cx - h * 0.2f, cy - h * 0.5f, cx + h * 0.1f, cy + h * 0.5f, cx + h * 0.75f, cy + h * 0.5f);
                path.moveTo(cx - h * 0.9f, cy + h * 0.5f);
                path.cubicTo(cx - h * 0.2f, cy + h * 0.5f, cx + h * 0.1f, cy - h * 0.5f, cx + h * 0.75f, cy - h * 0.5f);
                c.drawPath(path, t);
                path.reset();
                path.moveTo(cx + h * 0.5f, cy - h * 0.78f); path.lineTo(cx + h * 0.8f, cy - h * 0.5f); path.lineTo(cx + h * 0.5f, cy - h * 0.22f);
                path.moveTo(cx + h * 0.5f, cy + h * 0.22f); path.lineTo(cx + h * 0.8f, cy + h * 0.5f); path.lineTo(cx + h * 0.5f, cy + h * 0.78f);
                c.drawPath(path, t);
                break;
            }
            case REPEAT:
            case REPEAT_ONE: {
                Paint t = new Paint(st);
                t.setStrokeWidth(st.getStrokeWidth() * 0.85f);
                path.moveTo(cx - h * 0.8f, cy + h * 0.05f);
                path.lineTo(cx - h * 0.8f, cy - h * 0.25f);
                path.quadTo(cx - h * 0.8f, cy - h * 0.55f, cx - h * 0.5f, cy - h * 0.55f);
                path.lineTo(cx + h * 0.75f, cy - h * 0.55f);
                path.moveTo(cx + h * 0.5f, cy - h * 0.82f); path.lineTo(cx + h * 0.78f, cy - h * 0.55f); path.lineTo(cx + h * 0.5f, cy - h * 0.28f);
                path.moveTo(cx + h * 0.8f, cy - h * 0.05f);
                path.lineTo(cx + h * 0.8f, cy + h * 0.25f);
                path.quadTo(cx + h * 0.8f, cy + h * 0.55f, cx + h * 0.5f, cy + h * 0.55f);
                path.lineTo(cx - h * 0.75f, cy + h * 0.55f);
                path.moveTo(cx - h * 0.5f, cy + h * 0.28f); path.lineTo(cx - h * 0.78f, cy + h * 0.55f); path.lineTo(cx - h * 0.5f, cy + h * 0.82f);
                c.drawPath(path, t);
                if (type == REPEAT_ONE) {
                    Paint tx = new Paint(fl);
                    tx.setTextAlign(Paint.Align.CENTER);
                    tx.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
                    tx.setTextSize(h * 0.6f);
                    c.drawText("1", cx, cy + h * 0.2f, tx);
                }
                break;
            }
            case HEART:
            case HEART_FILL: {
                path.moveTo(cx, cy + h * 0.78f);
                path.cubicTo(cx - h * 1.25f, cy - h * 0.05f, cx - h * 0.62f, cy - h * 1.05f, cx, cy - h * 0.42f);
                path.cubicTo(cx + h * 0.62f, cy - h * 1.05f, cx + h * 1.25f, cy - h * 0.05f, cx, cy + h * 0.78f);
                path.close();
                if (type == HEART_FILL) c.drawPath(path, fl);
                else { Paint t = new Paint(st); t.setStrokeWidth(st.getStrokeWidth() * 0.8f); c.drawPath(path, t); }
                break;
            }
            case EXPAND: {
                Paint t = new Paint(st);
                t.setStrokeWidth(st.getStrokeWidth() * 0.85f);
                float a = h * 0.85f, b = h * 0.35f;
                path.moveTo(cx - a, cy - b); path.lineTo(cx - a, cy - a); path.lineTo(cx - b, cy - a);
                path.moveTo(cx + b, cy - a); path.lineTo(cx + a, cy - a); path.lineTo(cx + a, cy - b);
                path.moveTo(cx + a, cy + b); path.lineTo(cx + a, cy + a); path.lineTo(cx + b, cy + a);
                path.moveTo(cx - b, cy + a); path.lineTo(cx - a, cy + a); path.lineTo(cx - a, cy + b);
                c.drawPath(path, t);
                break;
            }
            case LIBRARY: {
                Paint t = new Paint(st);
                t.setStrokeWidth(st.getStrokeWidth() * 0.85f);
                c.drawLine(cx - h * 0.8f, cy - h * 0.8f, cx - h * 0.8f, cy + h * 0.8f, t);
                c.drawLine(cx - h * 0.35f, cy - h * 0.8f, cx - h * 0.35f, cy + h * 0.8f, t);
                c.save();
                c.rotate(-18, cx + h * 0.35f, cy + h * 0.8f);
                c.drawRoundRect(new RectF(cx + h * 0.08f, cy - h * 0.75f, cx + h * 0.55f, cy + h * 0.8f), h * 0.1f, h * 0.1f, t);
                c.restore();
                break;
            }
            case SEARCH: {
                Paint t = new Paint(st);
                t.setStrokeWidth(st.getStrokeWidth() * 0.9f);
                c.drawCircle(cx - h * 0.15f, cy - h * 0.15f, h * 0.55f, t);
                c.drawLine(cx + h * 0.27f, cy + h * 0.27f, cx + h * 0.82f, cy + h * 0.82f, t);
                break;
            }
            case MOON: {
                path.addCircle(cx, cy, h * 0.78f, Path.Direction.CW);
                Path cut = new Path();
                cut.addCircle(cx + h * 0.42f, cy - h * 0.32f, h * 0.62f, Path.Direction.CW);
                path.op(cut, Path.Op.DIFFERENCE);
                c.drawPath(path, fl);
                break;
            }
            case BACK: {
                path.moveTo(cx + h * 0.3f, cy - h * 0.8f);
                path.lineTo(cx - h * 0.5f, cy);
                path.lineTo(cx + h * 0.3f, cy + h * 0.8f);
                c.drawPath(path, st);
                break;
            }
            case CHECK: {
                path.moveTo(cx - h * 0.7f, cy);
                path.lineTo(cx - h * 0.2f, cy + h * 0.5f);
                path.lineTo(cx + h * 0.75f, cy - h * 0.55f);
                c.drawPath(path, st);
                break;
            }
            // ---- weather
            case CLOUD:
                c.drawPath(cloud(cx, cy, h), st);
                break;
            case PARTLY:
            case PARTLY_NIGHT: {
                Path cl = cloud(cx + h * 0.18f, cy + h * 0.22f, h * 0.8f);
                float sx = cx - h * 0.3f, sy = cy - h * 0.3f;
                c.save();
                c.clipPath(cl, android.graphics.Region.Op.DIFFERENCE);
                if (type == PARTLY) {
                    c.drawCircle(sx, sy, h * 0.28f, fl);
                    for (int i = 0; i < 8; i++) {
                        double a = Math.PI / 4 * i;
                        c.drawLine(sx + (float) Math.cos(a) * h * 0.44f, sy + (float) Math.sin(a) * h * 0.44f,
                                sx + (float) Math.cos(a) * h * 0.62f, sy + (float) Math.sin(a) * h * 0.62f, st);
                    }
                } else {
                    Path m = new Path();
                    m.addCircle(sx, sy, h * 0.5f, Path.Direction.CW);
                    Path cut = new Path();
                    cut.addCircle(sx + h * 0.28f, sy - h * 0.2f, h * 0.4f, Path.Direction.CW);
                    m.op(cut, Path.Op.DIFFERENCE);
                    c.drawPath(m, fl);
                }
                c.restore();
                c.drawPath(cl, st);
                break;
            }
            case RAIN:
            case SNOW:
            case STORM: {
                c.drawPath(cloud(cx, cy - h * 0.28f, h * 0.9f), st);
                float y0 = cy + h * 0.38f;
                if (type == RAIN) {
                    for (int i = -1; i <= 1; i++) {
                        float x = cx + i * h * 0.42f;
                        c.drawLine(x + h * 0.1f, y0, x - h * 0.08f, y0 + h * 0.45f, st);
                    }
                } else if (type == SNOW) {
                    for (int i = -1; i <= 1; i++) {
                        c.drawCircle(cx + i * h * 0.42f, y0 + h * (i == 0 ? 0.36f : 0.14f), h * 0.09f, fl);
                    }
                } else {
                    path.moveTo(cx + h * 0.12f, y0 - h * 0.05f);
                    path.lineTo(cx - h * 0.16f, y0 + h * 0.28f);
                    path.lineTo(cx + h * 0.1f, y0 + h * 0.28f);
                    path.lineTo(cx - h * 0.12f, y0 + h * 0.6f);
                    c.drawPath(path, st);
                }
                break;
            }
            case FOG: {
                c.drawPath(cloud(cx, cy - h * 0.32f, h * 0.8f), st);
                c.drawLine(cx - h * 0.8f, cy + h * 0.38f, cx + h * 0.6f, cy + h * 0.38f, st);
                c.drawLine(cx - h * 0.55f, cy + h * 0.72f, cx + h * 0.85f, cy + h * 0.72f, st);
                break;
            }
        }
    }

    /** Cloud outline centered at (cx,cy), half-size h. */
    private static Path cloud(float cx, float cy, float h) {
        Path p = new Path();
        p.addRoundRect(new RectF(cx - h * 0.85f, cy - h * 0.05f, cx + h * 0.85f, cy + h * 0.45f), h * 0.25f, h * 0.25f, Path.Direction.CW);
        Path q = new Path();
        q.addCircle(cx - h * 0.38f, cy + h * 0.05f, h * 0.36f, Path.Direction.CW);
        p.op(q, Path.Op.UNION);
        q.reset();
        q.addCircle(cx + h * 0.1f, cy - h * 0.12f, h * 0.5f, Path.Direction.CW);
        p.op(q, Path.Op.UNION);
        return p;
    }

    /** A view that shows a single glyph. */
    static final class GlyphView extends View {
        int type;
        int color = Color.WHITE;
        float scale = 0.5f;
        private final Glyphs g;

        GlyphView(Context c, int type) {
            super(c);
            this.type = type;
            g = new Glyphs(c.getResources().getDisplayMetrics().density);
        }

        void setColor(int color) { this.color = color; invalidate(); }

        @Override protected void onDraw(Canvas c) {
            float s = Math.min(getWidth(), getHeight()) * scale;
            g.draw(c, type, getWidth() / 2f, getHeight() / 2f, s, color);
        }
    }
}
