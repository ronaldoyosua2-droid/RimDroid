package com.rimdroid.views;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;

/** Two arcs turning slowly around the play button of the space theme, and a ring that runs out of it. */
public class OrbitView extends View {
    private final Runnable tick = this::invalidate;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public OrbitView(Context context, AttributeSet attrs) {
        super(context, attrs);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setColor(0xFFDFF6FF);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    @Override protected void onDraw(Canvas c) {
        boolean motion = ValueAnimator.areAnimatorsEnabled();
        long now = motion ? SystemClock.uptimeMillis() : 0;
        float size = Math.min(getWidth(), getHeight()), unit = size / 84f, cx = getWidth() / 2f, cy = getHeight() / 2f;
        float r = 39 * unit;
        paint.setStrokeWidth(2.5f * unit);
        c.save();
        c.rotate(now % 14000 * 360f / 14000, cx, cy);
        paint.setAlpha(255);
        c.drawArc(cx - r, cy - r, cx + r, cy + r, -90, 90, false, paint);
        paint.setAlpha(150);
        c.drawArc(cx - r, cy - r, cx + r, cy + r, 90, 45, false, paint);
        c.restore();
        if (!motion) return;
        float t = now % 2600 / 2600f / .8f;
        if (t < 1) {
            paint.setStrokeWidth(2 * unit);
            paint.setAlpha((int) (200 * (1 - t)));
            c.drawCircle(cx, cy, (33 + 7 * (1 - (1 - t) * (1 - t))) * unit, paint);
        }
        SpaceBackgroundView.nextTick(this, tick);
    }

    @Override public void onVisibilityAggregated(boolean visible) {
        super.onVisibilityAggregated(visible);
        if (visible) invalidate();
        else removeCallbacks(tick);
    }
}
