package com.rimdroid.views;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;

import com.rimdroid.R;

import java.util.Random;

/**
 * The background of the launcher's space theme: a damaged ship over a planet that drifts slowly past,
 * its explosion flickering, with embers and twinkling stars. On the screens other than the main one it
 * stands still and darker, so their text reads well.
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
    private boolean calm;

    public SpaceBackgroundView(Context context, AttributeSet attrs) {
        super(context, attrs);
        picture = BitmapFactory.decodeResource(getResources(), R.drawable.space_bg);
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

    /** Still and dark (true), or moving (false). */
    public void setCalm(boolean calm) {
        if (this.calm == calm) return;
        this.calm = calm;
        invalidate();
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
        boolean motion = !calm && ValueAnimator.areAnimatorsEnabled();
        long now = motion ? SystemClock.uptimeMillis() : 0;
        float w = getWidth(), h = getHeight(), pw = dst.width(), ph = dst.height();
        c.drawColor(PAGE);

        // From the ship's middle to its explosion and back, a minute for both ways.
        float room = w - pw, from = Math.max(room, w / 2 - pw * .82f), to = Math.min(0, w / 2 - pw * .45f);
        float x = from + (to - from) * (motion ? wave(now, 60000, 0) : .5f);
        c.save();
        c.translate(x, 0);
        c.drawBitmap(picture, null, dst, paint);
        float fx = pw * FIRE_X, fy = dst.top + ph * FIRE_Y;
        // Three waves out of step: a flicker that does not look like a loop.
        float heat = motion ? .5f * wave(now, 1700, 0) + .3f * wave(now, 730, .3f) + .2f * wave(now, 390, .7f) : .4f;
        c.save();
        c.translate(fx, fy);
        float r = ph * (.21f + .04f * heat);
        c.scale(r, r);
        fire.setAlpha((int) (60 + 150 * heat));
        c.drawRect(-1, -1, 1, 1, fire);
        c.restore();
        if (motion) for (int i = 0; i < EMBERS; i++) {
            float t = (now % 4000 / 4000f + ep[i]) % 1;
            ember.setAlpha((int) (255 * Math.min(1, t * 12) * (1 - t)));
            c.drawCircle(fx + ex[i] * pw * t, fy + ey[i] * ph * t, er[i] * density, ember);
        }
        c.restore();
        c.drawRect(0, dst.top + ph * .62f, w, h, fade);

        for (int i = 0; i < STARS; i++) {
            stars.setAlpha((int) (40 + 170 * (motion ? wave(now, 7000, sp[i]) : sp[i])));
            c.drawCircle(sx[i] * w, sy[i] * h, sr[i] * density, stars);
        }
        if (calm) c.drawColor(0xB0060D1A);
        // The motion is slow: 30 frames a second look the same and cost half.
        if (motion) postInvalidateDelayed(33);
    }

    @Override protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility == VISIBLE) invalidate();
    }
}
