package com.rimdroid.views;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;

import com.google.android.material.card.MaterialCardView;
import com.rimdroid.R;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * The background of the launcher's space theme: a damaged ship over a planet that drifts slowly past,
 * its explosion flickering, with embers and twinkling stars. On the screens other than the main one it
 * stands still and darker, so their text reads well. Under every card (and every view tagged
 * {@code glass_pane}) it paints the picture out of focus with a light sheen: frosted glass, without a
 * real blur, so it costs little and works on every Android version.
 */
public class SpaceBackgroundView extends View {
    private static final int PAGE = 0xFF060D1A, STARS = 60, EMBERS = 14;
    /** The explosion in the picture, as a share of its size. */
    private static final float FIRE_X = .757f, FIRE_Y = .535f;

    private final Bitmap picture;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG), stars = new Paint(Paint.ANTI_ALIAS_FLAG),
            fire = new Paint(), fade = new Paint(), ember = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF dst = new RectF();
    private final float[] sx = new float[STARS], sy = new float[STARS], sr = new float[STARS], sp = new float[STARS];
    private final float[] ex = new float[EMBERS], ey = new float[EMBERS], er = new float[EMBERS], ep = new float[EMBERS];
    private final float density = getResources().getDisplayMetrics().density;
    /** 0 moving and bright .. 1 still and dark; {@link #calmTo} is where it is going. */
    private float calm, calmTo;
    /** The scene's own time: it slows down with calm and stops, so nothing jumps when it goes on. */
    private float clock;
    private long lastDraw;
    private final Runnable tick = this::invalidate;
    /** How long the way between the two takes. */
    private static final float CALM_MS = 320f;

    private final Bitmap frosted;
    private final Paint sheen = new Paint();
    private final Matrix sheenAt = new Matrix();
    private final Path pane = new Path();
    private final int[] here = new int[2], there = new int[2];
    private final Rect seen = new Rect();
    private final List<View> panes = new ArrayList<>();
    private final ViewTreeObserver.OnGlobalLayoutListener onLayout = () -> {
        panes.clear();
        if (getParent() instanceof ViewGroup) collectPanes((ViewGroup) getParent());
        invalidate();
    };
    private final ViewTreeObserver.OnScrollChangedListener onScroll = this::invalidate;

    public SpaceBackgroundView(Context context, AttributeSet attrs) {
        super(context, attrs);
        picture = BitmapFactory.decodeResource(getResources(), R.drawable.space_bg);
        frosted = blur(Bitmap.createScaledBitmap(picture, 168, 94, true));
        sheen.setShader(new LinearGradient(0, 0, 1, 1, new int[]{0x47BEE4F6, 0x0ABEE4F6, 0x0ABEE4F6, 0x33AADEF5},
                new float[]{0, .38f, .72f, 1}, Shader.TileMode.CLAMP));
        fire.setShader(new RadialGradient(0, 0, 1, new int[]{0xC0FFD682, 0x4DFF7828, 0x00FF7828},
                new float[]{0, .38f, 1}, Shader.TileMode.CLAMP));
        fire.setBlendMode(BlendMode.PLUS);
        stars.setColor(0xFFDFF6FF);
        ember.setColor(0xFFFFD08A);
        Random rnd = new Random(7);
        for (int i = 0; i < STARS; i++) {
            sx[i] = rnd.nextFloat(); sy[i] = rnd.nextFloat();
            sr[i] = .5f + rnd.nextFloat() * .7f; sp[i] = rnd.nextFloat();
        }
        for (int i = 0; i < EMBERS; i++) {
            ex[i] = .04f + rnd.nextFloat() * .13f; ey[i] = -.22f + rnd.nextFloat() * .28f;
            er[i] = 1 + rnd.nextFloat() * 1.4f; ep[i] = rnd.nextFloat();
        }
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    /** What a view shows now, small and out of focus; stretched back to its size it looks like frosted glass. */
    public static Bitmap softCopy(View v) {
        float k = 1f / 10;
        Bitmap small = Bitmap.createBitmap(Math.max(1, Math.round(v.getWidth() * k)),
                Math.max(1, Math.round(v.getHeight() * k)), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(small);
        c.drawColor(PAGE);
        c.scale(k, k);
        try { v.draw(c); }
        catch (RuntimeException e) { android.util.Log.w("RimDroid", "no copy of the screen: " + e); }   // a hardware picture
        return blur(small);
    }

    /** A soft copy of a small picture: a box blur over rows and columns, three times. */
    private static Bitmap blur(Bitmap small) {
        int w = small.getWidth(), h = small.getHeight(), r = 3;
        int[] a = new int[w * h], b = new int[w * h];
        small.getPixels(a, 0, w, 0, 0, w, h);
        for (int pass = 0; pass < 6; pass++) {
            boolean rows = pass % 2 == 0;
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
                int red = 0, green = 0, blue = 0;
                for (int d = -r; d <= r; d++) {
                    int p = rows ? a[y * w + Math.max(0, Math.min(w - 1, x + d))] : a[Math.max(0, Math.min(h - 1, y + d)) * w + x];
                    red += p >> 16 & 255; green += p >> 8 & 255; blue += p & 255;
                }
                int n = 2 * r + 1;
                b[y * w + x] = 0xFF000000 | red / n << 16 | green / n << 8 | blue / n;
            }
            int[] t = a; a = b; b = t;
        }
        return Bitmap.createBitmap(a, w, h, Bitmap.Config.ARGB_8888);
    }

    private void collectPanes(ViewGroup group) {
        for (int i = 0; i < group.getChildCount(); i++) {
            View v = group.getChildAt(i);
            if (v instanceof MaterialCardView || v.getTag(R.id.glass_pane) != null) panes.add(v);
            else if (v instanceof ViewGroup) collectPanes((ViewGroup) v);
        }
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        getViewTreeObserver().addOnGlobalLayoutListener(onLayout);
        getViewTreeObserver().addOnScrollChangedListener(onScroll);
    }

    @Override protected void onDetachedFromWindow() {
        getViewTreeObserver().removeOnGlobalLayoutListener(onLayout);
        getViewTreeObserver().removeOnScrollChangedListener(onScroll);
        panes.clear();
        super.onDetachedFromWindow();
    }

    /** Still and dark (true), or moving (false). */
    public void setCalm(boolean calm) {
        if (calmTo == (calm ? 1 : 0)) return;
        calmTo = calm ? 1 : 0;
        if (!isLaidOut() || !ValueAnimator.areAnimatorsEnabled()) this.calm = calmTo;
        invalidate();
    }

    /** For slow motions: about 30 frames a second, on the same screen refreshes for every view that asks. */
    static void nextTick(View v, Runnable draw) {
        v.removeCallbacks(draw);   // one at a time, or each extra redraw would add another for good
        v.postOnAnimationDelayed(draw, 33 - SystemClock.uptimeMillis() % 33);
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        // As tall as two thirds of the screen, but always wide enough to cover it with room to drift.
        float ph = Math.max(h * .686f, w * 1.06f * picture.getHeight() / picture.getWidth());
        float pw = ph * picture.getWidth() / picture.getHeight();
        float top = Math.min(0, (h - ph) / 2);
        dst.set(0, top, pw, top + ph);
        fade.setShader(new LinearGradient(0, top + ph * .62f, 0, Math.min(h, top + ph), PAGE & 0xFFFFFF, PAGE, Shader.TileMode.CLAMP));
    }

    private static float wave(long now, int period, float phase) {
        return .5f + .5f * (float) Math.sin((now % period / (float) period + phase) * Math.PI * 2);
    }

    @Override protected void onDraw(Canvas c) {
        boolean motion = ValueAnimator.areAnimatorsEnabled();
        long time = SystemClock.uptimeMillis();
        float passed = lastDraw == 0 ? 0 : Math.min(50, time - lastDraw);
        lastDraw = calm == 1 && calmTo == 1 ? 0 : time;
        if (motion) {
            if (calm != calmTo)
                calm = calmTo > calm ? Math.min(1, calm + passed / CALM_MS) : Math.max(0, calm - passed / CALM_MS);
            clock += passed * (1 - calm);
        }
        long now = (long) clock;
        float w = getWidth(), h = getHeight(), pw = dst.width(), ph = dst.height();
        c.drawColor(PAGE);

        // From the ship's middle to its explosion and back, a minute for both ways.
        float room = w - pw, from = Math.max(room, w / 2 - pw * .82f), to = Math.min(0, w / 2 - pw * .45f);
        float x = from + (to - from) * wave(now, 60000, 0);
        float fx = pw * FIRE_X, fy = dst.top + ph * FIRE_Y;
        // Three waves out of step: a flicker that does not look like a loop.
        float heat = .5f * wave(now, 1700, 0) + .3f * wave(now, 730, .3f) + .2f * wave(now, 390, .7f);
        c.save();
        c.translate(x, 0);
        drawPicture(c, picture, fx, fy, heat);
        if (motion && calm < 1) for (int i = 0; i < EMBERS; i++) {
            float t = (now % 4000 / 4000f + ep[i]) % 1;
            ember.setAlpha((int) (255 * Math.min(1, t * 12) * (1 - t) * (1 - calm)));
            c.drawCircle(fx + ex[i] * pw * t, fy + ey[i] * ph * t, er[i] * density, ember);
        }
        c.restore();
        c.drawRect(0, dst.top + ph * .62f, w, h, fade);

        for (int i = 0; i < STARS; i++) {
            stars.setAlpha((int) (40 + 170 * wave(now, 7000, sp[i])));
            c.drawCircle(sx[i] * w, sy[i] * h, sr[i] * density, stars);
        }
        if (calm > 0) c.drawColor((int) (0xB0 * calm) << 24 | 0x060D1A);
        drawPanes(c, x, fx, fy, heat);
        if (!motion) return;
        if (calm != calmTo) postInvalidateOnAnimation();
        else if (calm == 0) nextTick(this, tick);
    }

    private void drawPicture(Canvas c, Bitmap b, float fx, float fy, float heat) {
        c.drawBitmap(b, null, dst, paint);
        c.save();
        c.translate(fx, fy);
        float r = dst.height() * (.21f + .04f * heat);
        c.scale(r, r);
        fire.setAlpha((int) (60 + 150 * heat));
        c.drawRect(-1, -1, 1, 1, fire);
        c.restore();
    }

    private void drawPanes(Canvas c, float x, float fx, float fy, float heat) {
        getLocationInWindow(here);
        for (View v : panes) {
            if (!v.isShown() || !v.getGlobalVisibleRect(seen)) continue;
            float a = v.getAlpha();   // fades with its page (LauncherActivity.openTab)
            for (ViewParent p = v.getParent(); p instanceof View && p != getParent(); p = p.getParent())
                a *= ((View) p).getAlpha();
            int alpha = Math.round(255 * a);
            if (alpha == 0) continue;
            v.getLocationInWindow(there);
            float l = there[0] - here[0], t = there[1] - here[1], w = v.getWidth(), h = v.getHeight();
            Object tag = v.getTag(R.id.glass_pane);
            float r = tag != null ? Float.parseFloat(tag.toString()) * density : ((MaterialCardView) v).getRadius();
            pane.rewind();
            pane.addRoundRect(l, t, l + w, t + h, r, r, Path.Direction.CW);
            c.save();
            c.clipRect(seen.left - here[0], seen.top - here[1], seen.right - here[0], seen.bottom - here[1]);
            c.clipPath(pane);
            // Only the layers that show here: the picture ends before the lower part of the screen.
            float fadeTop = dst.top + dst.height() * .62f;
            if (t + h > dst.bottom) c.drawColor(PAGE & 0xFFFFFF | alpha << 24);
            if (t < dst.bottom) {
                c.save();
                c.translate(x, 0);
                paint.setAlpha(alpha);
                float reach = dst.height() * .25f;
                if (t > fy + reach || t + h < fy - reach) c.drawBitmap(frosted, null, dst, paint);
                else drawPicture(c, frosted, fx, fy, heat * a);
                paint.setAlpha(255);
                c.restore();
            }
            if (t + h > fadeTop && t < dst.bottom) {
                fade.setAlpha(alpha);
                c.drawRect(0, fadeTop, getWidth(), getHeight(), fade);
                fade.setAlpha(255);
            }
            if (calm > 0) c.drawColor((int) (0x66 * calm * a) << 24 | 0x060D1A);
            sheen.setAlpha(alpha);
            sheenAt.setScale(w, h);   // light from the upper left
            sheenAt.postTranslate(l, t);
            sheen.getShader().setLocalMatrix(sheenAt);
            c.drawRect(l, t, l + w, t + h, sheen);
            c.restore();
        }
    }

    @Override public void onVisibilityAggregated(boolean visible) {
        super.onVisibilityAggregated(visible);
        lastDraw = 0;
        if (visible) invalidate();
        else removeCallbacks(tick);
    }
}
