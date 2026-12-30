package com.rimdroid.views;

import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.animation.PathInterpolator;

import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.rimdroid.R;

/** The bottom bar of the space theme: a sheet of glass with a highlight that slides to the chosen tab. */
public final class GlassTabs extends Drawable {
    private final BottomNavigationView nav;
    private final Drawable sheet;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;
    /** Short, as the new page is built only after it: built during the slide, it made the slide stutter. */
    public static final int SLIDE_MS = 280;
    private float left = -1, width;
    private int current;
    private ValueAnimator slide;

    public GlassTabs(BottomNavigationView nav) {
        this.nav = nav;
        density = nav.getResources().getDisplayMetrics().density;
        sheet = nav.getContext().getDrawable(R.drawable.space_glass);
        nav.setItemActiveIndicatorEnabled(false);
        nav.setBackground(this);
        nav.setTag(R.id.glass_pane, "24");
        current = nav.getSelectedItemId();
        // The tabs moved (first layout, rotation, the bar shown again): the highlight goes along at once.
        nav.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> { if (slide == null) place(); });
    }

    /** The tab with this id is the current one now; ids that are no tab are ignored. */
    public void select(int id) { slide(id, null); }

    /** Slides to this tab, then runs {@code then}: at once where nothing moves. A newer slide drops it. */
    public void slide(int id, Runnable then) {
        if (nav.getMenu().findItem(id) == null || id == current) {
            if (then != null) then.run();
            return;
        }
        current = id;
        View tab = nav.findViewById(id);
        if (slide != null) slide.cancel();
        if (left < 0 || tab == null || !nav.isShown() || !ValueAnimator.areAnimatorsEnabled()) {
            place();
            if (then != null) then.run();
            return;
        }
        float from = left, to = x(tab);
        slide = ValueAnimator.ofFloat(0, 1).setDuration(SLIDE_MS);
        slide.setInterpolator(new PathInterpolator(.3f, 1.25f, .5f, 1f));
        slide.addUpdateListener(a -> { left = from + (to - from) * (float) a.getAnimatedValue(); invalidateSelf(); });
        slide.addListener(new android.animation.AnimatorListenerAdapter() {
            private boolean dropped;
            @Override public void onAnimationCancel(android.animation.Animator a) { dropped = true; }
            @Override public void onAnimationEnd(android.animation.Animator a) {
                if (dropped) return;
                slide = null;
                place();
                if (then != null) then.run();
            }
        });
        slide.start();
    }

    private void place() {
        View tab = nav.findViewById(current);
        if (tab == null || tab.getWidth() == 0) return;
        left = x(tab);
        width = tab.getWidth();
        invalidateSelf();
    }

    private float x(View tab) {
        Rect r = new Rect(0, 0, 1, 1);
        nav.offsetDescendantRectToMyCoords(tab, r);
        return r.left;
    }

    @Override public void draw(Canvas c) {
        sheet.setBounds(getBounds());
        sheet.draw(c);
        if (left < 0) return;
        float in = 6 * density, r = 18 * density, h = getBounds().height();
        // Never past the bar's own edge, also where the slide overshoots.
        float l = Math.max(in, left + in / 2), end = Math.min(getBounds().width() - in, left + width - in / 2);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x42BEF2FF);
        c.drawRoundRect(l, in, end, h - in, r, r, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(density);
        paint.setColor(0x99DCF8FF);
        c.drawRoundRect(l, in, end, h - in, r, r, paint);
    }

    @Override public void setAlpha(int alpha) {}
    @Override public void setColorFilter(ColorFilter filter) {}
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
