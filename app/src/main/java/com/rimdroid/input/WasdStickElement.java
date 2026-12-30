package com.rimdroid.input;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.MotionEvent;

/**
 * Directional stick that emits up to four key bindings (default arrow keys = RimWorld
 * camera). Tilt past a deadzone presses the matching direction(s). Ported from the
 * original InputOverlayView wasd-stick; directions are now rebindable.
 *
 * bindings index order: [0]=up, [1]=right, [2]=down, [3]=left.
 */
public class WasdStickElement extends ControlElement {

    private static final float OUTER_DP = 47f;
    private static final float KNOB_DP  = 23f;
    private static final float DEAD = 0.30f;

    private final Binding[] dirs = new Binding[4]; // up,right,down,left
    private final boolean[] pressed = new boolean[4];

    private int pointerId = -1;
    private float knobX, knobY;

    private final Paint fill   = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);

    public WasdStickElement(InputControlsView view, ControlElementDescription d) {
        super(view, d);
        Binding[] def = { Binding.KEY_UP, Binding.KEY_RIGHT, Binding.KEY_DOWN, Binding.KEY_LEFT };
        for (int i = 0; i < 4; i++) {
            dirs[i] = (d.bindings != null && d.bindings.length > i)
                    ? Binding.fromName(d.bindings[i], def[i]) : def[i];
        }
        fill.setStyle(Paint.Style.FILL);
        stroke.setStyle(Paint.Style.STROKE);
    }

    private float outerR() { return dp(OUTER_DP) * scale; }
    private float knobR()  { return dp(KNOB_DP) * scale; }

    @Override public boolean isPointOver(float x, float y) {
        float dx = x - centerX(), dy = y - centerY(); float r = outerR();
        return dx * dx + dy * dy <= r * r;
    }

    @Override public boolean handleTouch(MotionEvent e) {
        int action = e.getActionMasked();
        int idx = e.getActionIndex();
        int pid = e.getPointerId(idx);
        switch (action) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN:
                // Claim ANY down on the stick even if we still "own" a stale pointerId whose UP never
                // arrived (re-claim only when the owned pointer is a GHOST, never steal an active finger) —
                // keeps the stick from going "transparent" after a menu and dropping the touch to map-pan.
                if (isPointOver(e.getX(idx), e.getY(idx))
                        && (pointerId < 0 || e.findPointerIndex(pointerId) < 0)) {
                    pointerId = pid;
                    update(e.getX(idx), e.getY(idx));
                    view.invalidate();
                    return true;
                }
                return false;
            case MotionEvent.ACTION_MOVE: {
                if (pointerId < 0) return false;
                int i = e.findPointerIndex(pointerId);
                if (i >= 0) { update(e.getX(i), e.getY(i)); view.invalidate(); }
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP:
            case MotionEvent.ACTION_CANCEL: {
                boolean cancel = (action == MotionEvent.ACTION_CANCEL);
                if (cancel || pid == pointerId) {
                    releaseAll(); pointerId = -1; knobX = knobY = 0; view.invalidate();
                    return !cancel;
                }
                return false;
            }
        }
        return false;
    }

    private void update(float x, float y) {
        float dx = x - centerX(), dy = y - centerY();
        float max = outerR() - knobR();
        float len = (float) Math.sqrt(dx * dx + dy * dy);
        if (len > max && len > 0.001f) { float k = max / len; dx *= k; dy *= k; }
        knobX = dx; knobY = dy;
        float nx = max > 0 ? dx / max : 0, ny = max > 0 ? dy / max : 0;
        setDir(0, ny < -DEAD);  // up
        setDir(1, nx >  DEAD);  // right
        setDir(2, ny >  DEAD);  // down
        setDir(3, nx < -DEAD);  // left
    }

    private void setDir(int i, boolean want) {
        if (want == pressed[i]) return;
        pressed[i] = want;
        view.inject(dirs[i], want);
    }

    private void releaseAll() { for (int i = 0; i < 4; i++) setDir(i, false); }

    @Override public void reset() { releaseAll(); pointerId = -1; knobX = knobY = 0; }

    // Glass theme: the knob turns into an arrow that leans towards the pressed letter(s).
    private static final float MORPH_MS = 220f;
    private final Paint letters = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float[] lit = new float[4];
    private float morph, angle, leanX, leanY;

    private static String letter(Binding b) {
        switch (b) {
            case KEY_UP: return "W";
            case KEY_RIGHT: return "D";
            case KEY_DOWN: return "S";
            case KEY_LEFT: return "A";
            default: return b.label.length() <= 3 ? b.label : b.label.substring(0, 1);
        }
    }

    private void drawGlass(Canvas c, GlassStyle g) {
        float cx = centerX(), cy = centerY(), unit = dp(1) * scale;
        int dx = (pressed[1] ? 1 : 0) - (pressed[3] ? 1 : 0), dy = (pressed[2] ? 1 : 0) - (pressed[0] ? 1 : 0);
        boolean moving = dx != 0 || dy != 0;
        float len = (float) Math.hypot(dx, dy), toX = moving ? dx / len * 8 : 0, toY = moving ? dy / len * 8 : 0;
        // The short way round, so left to up does not spin the arrow three quarters of a turn.
        float turn = 0;
        if (moving) {
            float to = (float) Math.toDegrees(Math.atan2(dy, dx)) + 90;
            turn = ((to - angle) % 360 + 540) % 360 - 180;
        }
        float dt = view.frameDelta();
        float step = g.motion ? Math.min(1f, dt / 70f) : 1f;
        // A resting drop is round: it may point anywhere at once.
        angle += morph == 0f ? turn : turn * step;
        leanX += (toX - leanX) * step;
        leanY += (toY - leanY) * step;
        float was = morph;
        morph = !g.motion ? (moving ? 1 : 0) : GlassStyle.clamp01(morph + (moving ? dt : -dt) / MORPH_MS);
        boolean busy = morph != was || Math.abs(toX - leanX) + Math.abs(toY - leanY) > .05f || Math.abs(turn) > .5f;

        g.drawStickRing(c, cx, cy, outerR(), shown);
        letters.setTextAlign(Paint.Align.CENTER);
        letters.setFakeBoldText(true);
        letters.setTextSize(13 * unit);
        letters.setShadowLayer(dp(1.5f), 0, dp(1), 0xC000121C);
        float mid = (letters.descent() + letters.ascent()) / 2f, r = 37 * unit;
        for (int i = 0; i < 4; i++) {
            float to = pressed[i] ? 1 : 0;
            lit[i] += (to - lit[i]) * step;
            if (Math.abs(to - lit[i]) > .02f) busy = true;
            letters.setColor(0xFFFFFFFF);
            letters.setAlpha(GlassStyle.alpha((.75f * g.opacity + (1 - .75f * g.opacity) * lit[i]) * shown));
            float x = cx + (i == 1 ? r : i == 3 ? -r : 0), y = cy + (i == 2 ? r : i == 0 ? -r : 0);
            c.drawText(letter(dirs[i]), x, y - mid, letters);
        }
        g.drawArrow(c, cx + leanX * unit, cy + leanY * unit, unit, angle, GlassStyle.easeOut(morph), shown);
        if (highlighted) {
            stroke.setColor(0xFF33C0FF);
            stroke.setStrokeWidth(dp(3));
            c.drawCircle(cx, cy, outerR(), stroke);
        }
        if (busy) view.needFrame();
    }

    @Override public void draw(Canvas c) {
        GlassStyle glass = view.glass(this);
        if (glass != null) { drawGlass(c, glass); return; }
        float cx = centerX(), cy = centerY();
        fill.setColor(0x00FFFFFF | ((int)(alpha * 0.20f) << 24));
        stroke.setColor(0x00FFFFFF | (Math.min(255, alpha + 30) << 24));
        stroke.setStrokeWidth(dp(2));
        if (highlighted) { stroke.setColor(0xFF33C0FF); stroke.setStrokeWidth(dp(3)); }
        c.drawCircle(cx, cy, outerR(), fill);
        c.drawCircle(cx, cy, outerR(), stroke);
        c.drawCircle(cx + knobX, cy + knobY, knobR(), fill);
        c.drawCircle(cx + knobX, cy + knobY, knobR(), stroke);
    }

    @Override public ControlElementDescription describe() {
        ControlElementDescription d = new ControlElementDescription();
        d.type = "WASD_STICK";
        d.bindings = new String[]{ dirs[0].name(), dirs[1].name(), dirs[2].name(), dirs[3].name() };
        return baseDescribe(d);
    }

    @Override public String editorLabel() { return "Camera-stick (keys)"; }

    public Binding getDir(int i) { return dirs[i]; }
    public void setDir(int i, Binding b) { if (i >= 0 && i < 4) { setDir(i, false); dirs[i] = b; } }
}
