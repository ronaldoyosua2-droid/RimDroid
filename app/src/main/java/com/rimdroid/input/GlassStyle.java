package com.rimdroid.input;

import android.animation.ValueAnimator;
import android.graphics.Bitmap;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.LruCache;

/**
 * The sci-fi glass look of the on-screen controls: clear like water at rest, glowing dark blue while
 * pressed. The game behind the overlay cannot be blurred, so the glass is painted: gradients, a light
 * edge and a soft shadow, drawn once per size into a bitmap and reused, so a frame costs a few
 * bitmap draws. The elements keep their own touch handling; this only draws.
 */
final class GlassStyle {

    static final int OUTER_OFF = 0, OUTER_FAINT = 1, OUTER_FULL = 2;

    private static final int BLUE_LIGHT = 0xFFB4CCFF, BLUE = 0xFF3458F6;
    /** Room around a cached shape for its shadow or glow, in dp. */
    private static final float PAD_DP = 14f;

    final float density;
    /** 0..1, all of the glass; a pressed control is always drawn in full. */
    final float opacity;
    /** 0..1, how much of a dark body the glass has, for a percentage past 100. */
    private final float body;
    final int outerFx;
    final boolean fire;
    /** False when the user turned animations off in Android: states then change at once. */
    final boolean motion = ValueAnimator.areAnimatorsEnabled();

    private final Paint bmp = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF tmp = new RectF();
    private final Path clip = new Path();
    private final Matrix matrix = new Matrix();

    // Sizes change only in the editor; the oldest ones go when it tries many.
    private final LruCache<String, Bitmap> cache = new LruCache<String, Bitmap>(24 * 1024 * 1024) {
        @Override protected int sizeOf(String key, Bitmap b) { return b.getByteCount(); }
    };

    GlassStyle(float density, float opacity, int outerFx, boolean fire) {
        this.density = density;
        this.opacity = Math.min(1f, opacity);
        this.body = clamp01(opacity - 1f);
        this.outerFx = outerFx;
        this.fire = fire;
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.ROUND);
    }

    float dp(float v) { return v * density; }

    static float clamp01(float v) { return v < 0 ? 0 : (v > 1 ? 1 : v); }
    static float easeOut(float t) { float u = 1 - clamp01(t); return 1 - u * u * u; }
    static int alpha(float a) { return Math.round(255 * clamp01(a)); }

    // ------------------------------- glass bodies --------------------------------

    /** The body of a control centred at (cx, cy): the clear one, and over it the pressed one. */
    void drawBody(Canvas c, float cx, float cy, float hw, float hh, float radius, float pressed, float fade) {
        if (body > 0f && pressed < 1f) {
            fill.setColor(0xFF0A1C30);
            fill.setAlpha(alpha(.8f * body * fade * (1 - pressed)));
            tmp.set(cx - hw, cy - hh, cx + hw, cy + hh);
            c.drawRoundRect(tmp, radius, radius, fill);
        }
        if (pressed < 1f) drawCentered(c, body(hw, hh, radius, false), cx, cy, opacity * fade);
        if (pressed > 0f) drawCentered(c, body(hw, hh, radius, true), cx, cy, pressed * fade);
    }

    /** The pressed look, before it is needed. These two only fill the cache, so any thread may call them. */
    void prepareBody(float hw, float hh, float radius) { body(hw, hh, radius, true); }
    void preparePad(float knobR, float unit) {
        printBitmap(knobR * PRINT, true);
        if (outerFx != OUTER_OFF) { holo(200 * unit, true); holo(200 * unit, false); }
    }

    private void drawCentered(Canvas c, Bitmap b, float cx, float cy, float a) {
        if (a <= 0f) return;
        bmp.setAlpha(alpha(a));
        c.drawBitmap(b, cx - b.getWidth() / 2f, cy - b.getHeight() / 2f, bmp);
    }

    private Bitmap body(float hw, float hh, float radius, boolean pressed) {
        int w = Math.max(2, Math.round(hw * 2)), h = Math.max(2, Math.round(hh * 2));
        String key = (pressed ? "P" : "G") + w + "x" + h + "r" + Math.round(radius);
        Bitmap b = cache.get(key);
        if (b == null) {
            b = pressed ? makePressed(w, h, radius) : makeClear(w, h, radius);
            cache.put(key, b);
        }
        return b;
    }

    private Bitmap makeClear(int w, int h, float radius) {
        float pad = dp(PAD_DP);
        Bitmap b = Bitmap.createBitmap(Math.round(w + pad * 2), Math.round(h + pad * 2), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        RectF r = new RectF(pad, pad, pad + w, pad + h);
        Path shape = new Path();
        shape.addRoundRect(r, radius, radius, Path.Direction.CW);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        // Shadow outside only: under the glass it would dull the game.
        c.save();
        c.clipOutPath(shape);
        p.setColor(0x5200101A);
        p.setMaskFilter(new BlurMaskFilter(dp(4), BlurMaskFilter.Blur.NORMAL));
        c.translate(0, dp(2));
        c.drawPath(shape, p);
        c.restore();

        c.save();
        c.clipPath(shape);
        p.setMaskFilter(null);
        p.setColor(Color.BLACK);
        p.setShader(new LinearGradient(r.left, r.top, r.left + w * 0.34f, r.bottom,
                new int[]{0x3D96DEF6, 0x1A78CDEC, 0x5296E4FA}, new float[]{0f, .5f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(r, p);
        // The light on top of the drop, an ellipse in the upper left.
        RadialGradient spot = new RadialGradient(0, 0, 1, new int[]{0x80FFFFFF, 0x00FFFFFF}, null, Shader.TileMode.CLAMP);
        Matrix m = new Matrix();
        m.setScale(w * .6f, h * .36f);
        m.postTranslate(r.left + w * .34f, r.top + h * .14f);
        spot.setLocalMatrix(m);
        p.setShader(spot);
        c.drawRect(r, p);
        p.setShader(null);
        innerEdge(c, shape, p, 0x4D00283C, 0, 0, 5, 5);           // depth
        innerEdge(c, shape, p, 0xA096E4FC, -2, -3, 4, 4);         // light through the water
        innerEdge(c, shape, p, 0xC8FFFFFF, 1, 2, 2.5f, 2);        // light from above
        c.restore();

        p.setStyle(Paint.Style.STROKE);
        p.setMaskFilter(null);
        p.setStrokeWidth(dp(1));
        p.setColor(0x99F0FCFF);
        c.drawPath(shape, p);
        return b;
    }

    private Bitmap makePressed(int w, int h, float radius) {
        float pad = dp(PAD_DP);
        Bitmap b = Bitmap.createBitmap(Math.round(w + pad * 2), Math.round(h + pad * 2), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        RectF r = new RectF(pad, pad, pad + w, pad + h);
        Path shape = new Path();
        shape.addRoundRect(r, radius, radius, Path.Direction.CW);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        c.save();
        c.clipOutPath(shape);
        p.setColor(0xB01A1C8C);
        p.setMaskFilter(new BlurMaskFilter(dp(9), BlurMaskFilter.Blur.NORMAL));
        c.drawPath(shape, p);
        p.setColor(0xD03458F6);
        p.setMaskFilter(new BlurMaskFilter(dp(4), BlurMaskFilter.Blur.NORMAL));
        c.drawPath(shape, p);
        c.restore();

        c.save();
        c.clipPath(shape);
        p.setMaskFilter(null);
        p.setColor(Color.BLACK);
        RadialGradient deep = new RadialGradient(0, 0, 1,
                new int[]{0xE00E124E, 0xD0142282, 0xC82848D8, 0xF07AA2FF}, new float[]{0f, .52f, .84f, 1f},
                Shader.TileMode.CLAMP);
        Matrix m = new Matrix();
        // To the corners of a rectangle, to the edge of a circle.
        float reach = radius * 2 >= Math.min(w, h) - 1 && w == h ? .5f : .62f;
        m.setScale(w * reach, h * reach);
        m.postTranslate(r.centerX(), r.centerY());
        deep.setLocalMatrix(m);
        p.setShader(deep);
        c.drawRect(r, p);
        p.setShader(null);
        innerEdge(c, shape, p, 0xCCBED4FF, 0, 0, 3, 4);
        c.restore();

        p.setStyle(Paint.Style.STROKE);
        p.setMaskFilter(null);
        p.setStrokeWidth(dp(1.2f));
        p.setColor(BLUE_LIGHT);
        c.drawPath(shape, p);
        return b;
    }

    /** A soft line along the inside of the edge (the canvas is clipped to the shape). */
    private void innerEdge(Canvas c, Path shape, Paint p, int color, float dx, float dy, float width, float blur) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(dp(width));
        p.setColor(color);
        p.setMaskFilter(new BlurMaskFilter(dp(blur), BlurMaskFilter.Blur.NORMAL));
        c.save();
        c.translate(dp(dx), dp(dy));
        c.drawPath(shape, p);
        c.restore();
        p.setStyle(Paint.Style.FILL);
    }

    /** The ring that runs out from a control when it is pressed; t = 0..1. */
    void drawRipple(Canvas c, float cx, float cy, float hw, float hh, float radius, float t, float fade) {
        float k = 1 + .6f * easeOut(t);
        line.setMaskFilter(null);
        line.setStrokeWidth(dp(2.2f));
        line.setColor(0xFF5F8BFF);
        line.setAlpha(alpha((1 - t) * .9f * fade));
        tmp.set(cx - hw * k, cy - hh * k, cx + hw * k, cy + hh * k);
        c.drawRoundRect(tmp, radius * k, radius * k, line);
    }

    /** A streak of light across a control that has just appeared; t = 0..1. */
    void drawGlint(Canvas c, float cx, float cy, float hw, float hh, float radius, float t) {
        float w = hw * .8f, x = cx - hw * 1.6f + hw * 3.2f * t;
        clip.rewind();
        tmp.set(cx - hw, cy - hh, cx + hw, cy + hh);
        clip.addRoundRect(tmp, radius, radius, Path.Direction.CW);
        c.save();
        c.clipPath(clip);
        c.skew(-.36f, 0);
        x += .36f * cy;
        if (glint.getShader() == null)
            glint.setShader(new LinearGradient(0, 0, 1, 0, new int[]{0x00FFFFFF, 0xB0FFFFFF, 0x00FFFFFF},
                    null, Shader.TileMode.CLAMP));
        matrix.setScale(w, 1);
        matrix.postTranslate(x - w / 2, 0);
        glint.getShader().setLocalMatrix(matrix);
        c.drawRect(x - w / 2, cy - hh, x + w / 2, cy + hh, glint);
        c.restore();
    }

    /** The faint outer ring of a stick. */
    void drawStickRing(Canvas c, float cx, float cy, float r, float fade) {
        line.setMaskFilter(null);
        line.setStrokeWidth(dp(1.5f));
        line.setColor(0xFFF0FCFF);
        line.setAlpha(alpha(.3f * opacity * fade));
        c.drawCircle(cx, cy, r, line);
    }

    // ------------------------------- fingerprint ---------------------------------

    /** The print's size, in radii of the pad. */
    private static final float PRINT = 1.35f;

    /** Ridges of a fingerprint in a 48 x 48 box. */
    private static Path fingerprint() {
        Path p = new Path();
        p.moveTo(12, 13); p.cubicTo(18, 6.5f, 30, 6.5f, 36, 13);
        p.moveTo(8, 27); p.lineTo(8, 23);
        p.arcTo(8, 7, 40, 39, 180, 180, false); p.lineTo(40, 29);
        p.moveTo(13, 34); p.lineTo(13, 23);
        p.arcTo(13, 12, 35, 34, 180, 180, false); p.lineTo(35, 31); p.cubicTo(35, 34, 34.5f, 36, 33.5f, 39);
        p.moveTo(18, 39); p.cubicTo(18.7f, 37, 19, 35, 19, 32); p.lineTo(19, 23);
        p.arcTo(19, 18, 29, 28, 180, 180, false); p.lineTo(29, 32); p.cubicTo(29, 36, 28.2f, 39, 27, 42);
        p.moveTo(24, 23); p.lineTo(24, 33); p.cubicTo(24, 36, 23.6f, 39, 22.5f, 42);
        return p;
    }

    private Bitmap printBitmap(float size, boolean lit) {
        int s = Math.max(2, Math.round(size));
        String key = (lit ? "FL" : "FD") + s;
        Bitmap b = cache.get(key);
        if (b != null) return b;
        float pad = dp(PAD_DP);
        b = Bitmap.createBitmap(Math.round(s + pad * 2), Math.round(s + pad * 2), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Path path = fingerprint();
        Matrix m = new Matrix();
        m.setScale(s / 48f, s / 48f);
        m.postTranslate(pad, pad);
        path.transform(m);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(2.3f * s / 48f);
        if (lit) {
            p.setColor(0xFF2230D8);
            p.setMaskFilter(new BlurMaskFilter(dp(8), BlurMaskFilter.Blur.NORMAL));
            c.drawPath(path, p);
            p.setColor(0xFF3D6BFF);
            p.setMaskFilter(new BlurMaskFilter(dp(4), BlurMaskFilter.Blur.NORMAL));
            c.drawPath(path, p);
            p.setMaskFilter(null);
            p.setColor(0xFFEEF4FF);
        } else {
            p.setColor(0x9000121C);
            p.setMaskFilter(new BlurMaskFilter(dp(1.2f), BlurMaskFilter.Blur.NORMAL));
            c.save(); c.translate(0, dp(1)); c.drawPath(path, p); c.restore();
            p.setMaskFilter(null);
            p.setColor(0xA8FFFFFF);
        }
        c.drawPath(path, p);
        cache.put(key, b);
        return b;
    }

    /** The fingerprint on the cursor pad; heat 0..1 lights it from the middle outwards. */
    void drawFingerprint(Canvas c, float cx, float cy, float knobR, float heat, float glow, float fade) {
        float size = knobR * PRINT;
        drawCentered(c, printBitmap(size, false), cx, cy, opacity * fade * (1 - glow * .6f));
        if (heat <= 0f || glow <= 0f) return;
        Bitmap lit = printBitmap(size, true);
        c.save();
        if (heat < 1f) {
            clip.rewind();
            clip.addCircle(cx, cy, lit.getWidth() * .55f * heat, Path.Direction.CW);
            c.clipPath(clip);
        }
        drawCentered(c, lit, cx, cy, glow * fade);
        c.restore();
    }

    // ------------------------------- hologram ring -------------------------------

    private Bitmap holo(float size, boolean ticks) {
        int s = Math.max(2, Math.round(size));
        String key = (ticks ? "HT" : "HA") + s;
        Bitmap b = cache.get(key);
        if (b != null) return b;
        b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.scale(s / 200f, s / 200f);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        for (int pass = 0; pass < 2; pass++) {
            p.setColor(pass == 0 ? 0xFF3560FF : 0xFFA9C4FF);
            p.setMaskFilter(pass == 0 ? new BlurMaskFilter(3, BlurMaskFilter.Blur.NORMAL) : null);
            if (ticks) {
                p.setStrokeWidth(1.4f);
                for (int a = 0; a < 360; a += 10) {
                    c.save();
                    c.rotate(a, 100, 100);
                    c.drawLine(100, a % 30 == 0 ? 10 : 14, 100, 20, p);
                    c.restore();
                }
            } else {
                RectF r = new RectF(30, 30, 170, 170);
                p.setStrokeWidth(3);
                c.drawArc(r, -90, 60, false, p);
                c.drawArc(r, 90, 60, false, p);
                p.setStrokeWidth(1.5f);
                c.drawArc(r, 14, 30, false, p);
                c.drawArc(r, 194, 30, false, p);
            }
        }
        cache.put(key, b);
        return b;
    }

    /** The turning ring around the cursor pad, wider than a thumb; amount 0..1. */
    void drawOuter(Canvas c, float cx, float cy, float unit, float amount, long now, float fade) {
        float a = (outerFx == OUTER_FULL ? .9f : outerFx == OUTER_FAINT ? .35f : 0f) * amount * fade;
        if (a <= 0f) return;
        float k = .72f + .28f * easeOut(amount);
        for (int i = 0; i < 2; i++) {
            float turn = !motion ? 0 : i == 0 ? (now % 5000) * 360f / 5000 : -(now % 3200) * 360f / 3200;
            c.save();
            c.rotate(turn, cx, cy);
            c.scale(k, k, cx, cy);
            drawCentered(c, holo(200 * unit, i == 0), cx, cy, a);
            c.restore();
        }
    }

    // ------------------------------- cosmic fire ---------------------------------

    private Bitmap blob(int color) {
        String key = "B" + color;
        Bitmap b = cache.get(key);
        if (b != null) return b;
        int s = 64;
        b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Paint p = new Paint();
        p.setShader(new RadialGradient(s / 2f, s / 2f, s / 2f, color, color & 0x00FFFFFF, Shader.TileMode.CLAMP));
        new Canvas(b).drawRect(0, 0, s, s, p);
        cache.put(key, b);
        return b;
    }

    void drawBlob(Canvas c, int color, float x, float y, float r, float a) {
        if (a <= 0f || r <= 0f) return;
        bmp.setAlpha(alpha(a));
        tmp.set(x - r, y - r, x + r, y + r);
        c.drawBitmap(blob(color), null, tmp, bmp);
    }

    /** Small dark-blue flames that creep out of the pad's edge in every direction. */
    static final class Fire {
        private static final int MAX = 90;
        private static final float PER_MS = .08f;
        // Position and speed in the pad's own units (its outer ring is 47), so any size looks the same.
        private final float[] x = new float[MAX], y = new float[MAX], vx = new float[MAX], vy = new float[MAX],
                life = new float[MAX], decay = new float[MAX], size = new float[MAX];
        private final java.util.Random rnd = new java.util.Random();
        private int n;
        private float due;

        boolean alive() { return n > 0; }
        void clear() { n = 0; due = 0; }

        void step(boolean burning, float ox, float oy, float dt) {
            float f = dt / 16.7f;
            for (int i = 0; i < n; ) {
                life[i] -= decay[i] * f;
                if (life[i] <= 0) { copy(--n, i); continue; }
                x[i] += (vx[i] + (rnd.nextFloat() - .5f) * .25f) * f;
                y[i] += (vy[i] + (rnd.nextFloat() - .5f) * .25f) * f;
                i++;
            }
            if (!burning) { due = 0; return; }
            for (due += dt * PER_MS; due >= 1; due--) {
                if (n >= MAX) { due = 0; break; }
                double a = rnd.nextFloat() * Math.PI * 2;
                float cos = (float) Math.cos(a), sin = (float) Math.sin(a), r = 34 + rnd.nextFloat() * 6;
                boolean spark = rnd.nextFloat() < .07f;
                float v = spark ? .5f : .2f + rnd.nextFloat() * .14f;
                x[n] = ox + cos * r; y[n] = oy + sin * r;
                vx[n] = cos * v; vy[n] = sin * v;
                life[n] = 1;
                decay[n] = spark ? .016f : .013f + rnd.nextFloat() * .008f;
                size[n] = spark ? -1.6f : 6 + rnd.nextFloat() * 5;   // negative: a spark
                n++;
            }
        }

        private void copy(int from, int to) {
            x[to] = x[from]; y[to] = y[from]; vx[to] = vx[from]; vy[to] = vy[from];
            life[to] = life[from]; decay[to] = decay[from]; size[to] = size[from];
        }

        void draw(Canvas c, GlassStyle g, float cx, float cy, float unit, float fade) {
            for (int i = 0; i < n; i++) {
                float l = life[i], px = cx + x[i] * unit, py = cy + y[i] * unit;
                if (size[i] < 0) { g.drawBlob(c, 0xFFE2ECFF, px, py, -size[i] * 1.6f * unit, l * fade); continue; }
                int color = l > .7f ? 0xFF96BAFF : l > .4f ? BLUE : 0xFF1A1C8C;
                g.drawBlob(c, color, px, py, size[i] * (.35f + l * .65f) * unit, l * .55f * fade);
            }
        }
    }

    // ------------------------------- camera arrow --------------------------------

    // A circle and an arrow head pointing up, as four curves each, so one turns into the other.
    private static final float[] CIRCLE = {0, -23, 12.7f, -23, 23, -12.7f, 23, 0, 23, 12.7f, 12.7f, 23, 0, 23,
            -12.7f, 23, -23, 12.7f, -23, 0, -23, -12.7f, -12.7f, -23, 0, -23};
    private static final float[] ARROW = {0, -21, 5, -11, 12, 4, 18, 15, 15, 18, 5, 11, 0, 11,
            -5, 11, -15, 18, -18, 15, -12, 4, -5, -11, 0, -21};
    private final Path arrow = new Path();
    private final Paint arrowFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private Shader water, blue;

    /** The camera stick's knob: a drop at rest (morph 0), a blue arrow while it moves (morph 1). */
    void drawArrow(Canvas c, float cx, float cy, float unit, float degrees, float morph, float fade) {
        if (water == null) {
            water = new LinearGradient(0, -23, 0, 23, new int[]{0xB8FFFFFF, 0x3CA8E6FA, 0x80B4ECFC},
                    new float[]{0, .45f, 1}, Shader.TileMode.CLAMP);
            blue = new LinearGradient(0, -21, 0, 18, new int[]{0xF27AA2FF, 0xE02440C8, 0xE00E124E},
                    new float[]{0, .45f, 1}, Shader.TileMode.CLAMP);
        }
        float drop = 23 * unit;
        if (morph <= 0) { drawBody(c, cx, cy, drop, drop, drop, 0, fade); return; }
        drawBlob(c, 0xFF2A3CE0, cx, cy, 40 * unit, morph * .7f * fade);
        arrow.rewind();
        float[] q = new float[CIRCLE.length];
        for (int i = 0; i < q.length; i++) q[i] = CIRCLE[i] + (ARROW[i] - CIRCLE[i]) * morph;
        arrow.moveTo(q[0], q[1]);
        for (int i = 2; i < q.length; i += 6) arrow.cubicTo(q[i], q[i + 1], q[i + 2], q[i + 3], q[i + 4], q[i + 5]);
        arrow.close();
        c.save();
        c.translate(cx, cy);
        c.rotate(degrees);
        c.scale(unit, unit);
        if (morph < 1) { arrowFill.setShader(water); arrowFill.setAlpha(alpha((1 - morph) * opacity * fade)); c.drawPath(arrow, arrowFill); }
        arrowFill.setShader(blue);
        arrowFill.setAlpha(alpha(morph * fade));
        c.drawPath(arrow, arrowFill);
        line.setMaskFilter(null);
        line.setStrokeWidth(1.4f);
        line.setColor(morph > .5f ? BLUE_LIGHT : 0xFFFFFFFF);
        line.setAlpha(alpha(.85f * Math.max(morph, opacity) * fade));
        c.drawPath(arrow, line);
        c.restore();
    }

    // Tints for a picture's shadow and its glow.
    static final PorterDuffColorFilter SHADOW = new PorterDuffColorFilter(0xFF00121C, PorterDuff.Mode.SRC_IN);
    static final PorterDuffColorFilter GLOW = new PorterDuffColorFilter(0xFF5F8BFF, PorterDuff.Mode.SRC_IN);
}
