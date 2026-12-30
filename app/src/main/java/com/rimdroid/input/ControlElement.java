package com.rimdroid.input;

import android.graphics.Canvas;
import android.view.MotionEvent;

/**
 * Base class for an on-screen control element. Subclasses: {@link ButtonElement},
 * {@link MouseStickElement}, {@link WasdStickElement}.
 *
 * Position is stored relative (0..1) to the parent {@link InputControlsView}; size is a
 * scale multiplier on the subclass's base size. Each element handles its own touch in
 * play mode and renders itself; the editor manipulates it via the geometry/scale/alpha
 * setters and serializes it via {@link #describe()}.
 */
public abstract class ControlElement {

    public static final float MIN_SCALE = 0.4f;
    public static final float MAX_SCALE = 2.0f;

    protected final InputControlsView view;
    protected float centerXRel, centerYRel;   // 0..1
    protected float scale;
    protected int alpha;                       // 0..255
    protected boolean highlighted;             // editor selection outline

    protected ControlElement(InputControlsView view, ControlElementDescription d) {
        this.view = view;
        this.centerXRel = d.centerXRelative;
        this.centerYRel = d.centerYRelative;
        this.scale = clamp(d.scale, MIN_SCALE, MAX_SCALE);
        this.alpha = clampInt(d.alpha, 0, 255);
    }

    // --- geometry (screen px) ---
    public float centerX() { return centerXRel * view.getWidth(); }
    public float centerY() { return centerYRel * view.getHeight(); }

    public void setCenterPx(float x, float y) {
        int w = Math.max(1, view.getWidth()), h = Math.max(1, view.getHeight());
        centerXRel = clamp(x / w, 0.02f, 0.98f);
        centerYRel = clamp(y / h, 0.02f, 0.98f);
    }
    public void moveCenterPx(float dx, float dy) { setCenterPx(centerX() + dx, centerY() + dy); }

    // --- size / opacity ---
    public float getScale() { return scale; }
    public void  setScale(float s) { scale = clamp(s, MIN_SCALE, MAX_SCALE); }
    public int   getAlpha() { return alpha; }
    public void  setAlpha(int a) { alpha = clampInt(a, 0, 255); }
    public void  setHighlighted(boolean h) { highlighted = h; }

    // --- the glass theme (GlassStyle): showing and hiding is a fade, run by InputControlsView ---
    /** Adds what the glass theme will need at the first touch; run on a worker thread, so only sizes read here. */
    void prepareGlass(GlassStyle g, java.util.List<Runnable> work) {}

    /** 1 = fully shown, 0 = gone; multiplies everything the element draws in the glass theme. */
    float shown = 1f;
    private float shownFrom = 1f, shownTo = 1f;
    private long shownStart;
    static final long SHOW_MS = 550, GLINT_MS = 900;

    /** Moves {@link #shown} towards the target; true while it is still moving. */
    boolean stepShown(boolean visible, boolean animate, long now, long delay) {
        float to = visible ? 1f : 0f;
        if (!animate) { shown = shownFrom = shownTo = to; shownStart = 0; return false; }
        if (to != shownTo) { shownFrom = shown; shownTo = to; shownStart = now + delay; }
        if (shown == shownTo) return false;
        float t = (now - shownStart) / (float) SHOW_MS;
        shown = t >= 1f ? shownTo : shownFrom + (shownTo - shownFrom) * GlassStyle.easeOut(t);
        return shown != shownTo;
    }

    /** 0..1 while light runs over an element that has just appeared, else -1. */
    float glint(long now) {
        if (shownTo != 1f || shownStart == 0) return -1f;
        float t = (now - shownStart - 150) / (float) GLINT_MS;
        if (t >= 1f) { shownStart = 0; return -1f; }
        view.needFrame();
        return t < 0f ? -1f : t;
    }

    /** dp -> px helper using the parent view's density. */
    protected float dp(float v) { return v * view.density(); }

    // --- contract ---
    public abstract void draw(Canvas c);
    public abstract boolean isPointOver(float x, float y);
    /** Play-mode touch. Return true if this element consumed the event. */
    public abstract boolean handleTouch(MotionEvent e);
    /** Release any held input + reset visual state (called when leaving play mode). */
    public abstract void reset();

    /**
     * Called at the very start of a new gesture (first finger down, no other pointers active).
     * At that moment no element can legitimately still own a pointer, so clear any STALE pointer
     * ownership (and release a stuck hold) — this fixes the "first tap on a stick/button after a
     * menu just pans the map" bug, where a leftover pointerId rejected the fresh touch-down.
     * Default = reset(); ButtonElement overrides it to PRESERVE intentional toggle latches.
     */
    public void clearStalePointer() { reset(); }

    // --- auto-hide (InputControlsView): which elements go away while unused ---
    /** False for the controls that aim and move (cursor, camera, mouse buttons): they always stay. */
    public boolean canAutoHide() { return false; }
    /** A finger is on it now: nothing hides meanwhile. */
    public boolean isTouched() { return false; }
    /** Latched on without a finger (a toggle button): it stays visible, to show what is held. */
    public boolean isLatched() { return false; }

    public abstract ControlElementDescription describe();
    /** Short human label for the editor "selected: ..." line. */
    public abstract String editorLabel();

    protected ControlElementDescription baseDescribe(ControlElementDescription d) {
        d.centerXRelative = centerXRel;
        d.centerYRelative = centerYRel;
        d.scale = scale;
        d.alpha = alpha;
        return d;
    }

    protected static float clamp(float v, float lo, float hi) { return Math.max(lo, Math.min(hi, v)); }
    protected static int clampInt(int v, int lo, int hi) { return Math.max(lo, Math.min(hi, v)); }
}
