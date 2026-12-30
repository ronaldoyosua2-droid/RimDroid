package com.rimdroid.input;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;

/**
 * A tappable on-screen button bound to a single {@link Binding} (mouse button, scroll,
 * or key). Hold mode (default): injects press on touch-down, release on touch-up.
 * Toggle mode: first tap latches the binding pressed, second tap releases it.
 * Mouse-button bindings act at the shared cursor (set by {@link MouseStickElement}).
 */
public class ButtonElement extends ControlElement {

    // SQUARE (players asked, 2026-10-02): the circle's footprint with the rectangle's rounded corners.
    public enum Shape { RECT, CIRCLE, SQUARE }

    private static final float RECT_W_DP = 120f, RECT_H_DP = 66f;
    private static final float CIRCLE_D_DP = 92f;   // also the side of SQUARE

    private Shape shape;
    private String text;
    private boolean isToggle;
    private Binding binding;
    // Picture shown instead of the label (IconPacks); the label is the fallback when the file is gone.
    private String icon;
    private boolean iconNoTint;

    private int pointerId = -1;
    private boolean toggledOn = false;

    private final Paint fill   = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint iconPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF rect = new RectF();
    private final RectF iconRect = new RectF();
    // Tints a white-on-transparent icon like the label (made once, not per frame).
    private static final android.graphics.ColorFilter WHITE_TINT =
            new android.graphics.PorterDuffColorFilter(0xFFFFFFFF, android.graphics.PorterDuff.Mode.SRC_IN);

    public ButtonElement(InputControlsView view, ControlElementDescription d) {
        super(view, d);
        this.shape = parseShape(d.shape);
        this.text = d.text != null ? d.text : "";
        this.isToggle = d.isToggle;
        this.binding = (d.bindings != null && d.bindings.length > 0)
                ? Binding.fromName(d.bindings[0], Binding.MOUSE_LEFT) : Binding.MOUSE_LEFT;
        this.icon = d.icon;
        this.iconNoTint = d.iconNoTint;
        fill.setStyle(Paint.Style.FILL);
        stroke.setStyle(Paint.Style.STROKE);
        textPaint.setTextAlign(Paint.Align.CENTER);
    }

    /** Layout JSON value → shape; anything unknown (or missing) stays the rectangle it always was. */
    static Shape parseShape(String s) {
        if ("CIRCLE".equalsIgnoreCase(s)) return Shape.CIRCLE;
        if ("SQUARE".equalsIgnoreCase(s)) return Shape.SQUARE;
        return Shape.RECT;
    }

    private float halfW() { return dp((shape == Shape.RECT ? RECT_W_DP : CIRCLE_D_DP) / 2f) * scale; }
    private float halfH() { return dp((shape == Shape.RECT ? RECT_H_DP : CIRCLE_D_DP) / 2f) * scale; }

    // Touch-slop padding around the visible button: a finger landing just outside still counts as a
    // hit, so the overlay claims the touch (instead of it falling through to the map-pan gesture,
    // which made buttons feel hard to press). Affects hit-testing only, not drawing.
    private static final float TOUCH_SLOP_DP = 12f;

    @Override public boolean isPointOver(float x, float y) {
        float cx = centerX(), cy = centerY();
        float slop = dp(TOUCH_SLOP_DP);
        if (shape == Shape.CIRCLE) {
            float r = halfW() + slop; float dx = x - cx, dy = y - cy;
            return dx * dx + dy * dy <= r * r;
        }
        return Math.abs(x - cx) <= halfW() + slop && Math.abs(y - cy) <= halfH() + slop;
    }

    @Override public boolean handleTouch(MotionEvent e) {
        int action = e.getActionMasked();
        int idx = e.getActionIndex();
        int pid = e.getPointerId(idx);
        switch (action) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN:
                if (pointerId < 0 && isPointOver(e.getX(idx), e.getY(idx))) {
                    pointerId = pid;
                    view.maybeHaptic();   // light tick on press, only if the user enabled haptics
                    if (isToggle) {
                        toggledOn = !toggledOn;
                        view.inject(binding, toggledOn);
                    } else {
                        view.inject(binding, true);
                    }
                    view.invalidate();
                    return true;
                }
                return false;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP:
            case MotionEvent.ACTION_CANCEL: {
                boolean cancel = (action == MotionEvent.ACTION_CANCEL);
                if (cancel || pid == pointerId) {
                    if (!isToggle) view.inject(binding, false);
                    pointerId = -1;
                    view.invalidate();
                    return !cancel;
                }
                return false;
            }
        }
        return false;
    }

    @Override public void reset() {
        if (pointerId >= 0 && !isToggle) view.inject(binding, false);
        if (isToggle && toggledOn) { view.inject(binding, false); toggledOn = false; }
        pointerId = -1;
    }

    /** Clear a stale HOLD press but keep an intentional toggle latch (it should survive across taps). */
    @Override public void clearStalePointer() {
        if (pointerId >= 0 && !isToggle) view.inject(binding, false);
        pointerId = -1;
    }

    // Glass theme: how blue the button is now (0..1) and when the ring around it started.
    private static final float PRESS_MS = 90f, RELEASE_MS = 700f, RIPPLE_MS = 600f;
    private float pressed;
    private boolean wasActive;
    private long rippleStart;

    @Override void prepareGlass(GlassStyle g, java.util.List<Runnable> work) {
        float hw = halfW(), hh = halfH(), radius = shape == Shape.CIRCLE ? hw : dp(10) * scale;
        work.add(() -> g.prepareBody(hw, hh, radius));
    }

    private void drawGlass(Canvas c, GlassStyle g) {
        float cx = centerX(), cy = centerY(), hw = halfW(), hh = halfH();
        float radius = shape == Shape.CIRCLE ? hw : dp(10) * scale;
        boolean active = isTouched() || isLatched();
        long now = view.frameTime();
        if (active && !wasActive) rippleStart = now;
        wasActive = active;
        if (!g.motion) pressed = active ? 1f : 0f;
        else if (active) pressed = Math.min(1f, pressed + view.frameDelta() / PRESS_MS);
        else pressed = Math.max(0f, pressed - view.frameDelta() / RELEASE_MS);
        if (g.motion && pressed != (active ? 1f : 0f)) view.needFrame();

        c.save();
        float k = 1f - .08f * pressed;
        c.scale(k, k, cx, cy);
        g.drawBody(c, cx, cy, hw, hh, radius, pressed, shown);
        android.graphics.Bitmap iconBmp = IconPacks.loadButtonIcon(icon);
        if (iconBmp != null) {
            float box = Math.min(hw, hh) * 1.2f;
            float bw = iconBmp.getWidth(), bh = iconBmp.getHeight();
            float f = box / Math.max(bw, bh);
            iconRect.set(cx - bw * f / 2f, cy - bh * f / 2f, cx + bw * f / 2f, cy + bh * f / 2f);
            float strength = Math.max(g.opacity, pressed) * shown;
            // A dark copy just below keeps the white picture readable over a bright map.
            iconPaint.setColorFilter(GlassStyle.SHADOW);
            iconPaint.setAlpha(GlassStyle.alpha(.6f * strength));
            iconRect.offset(0, dp(1.2f));
            c.drawBitmap(iconBmp, null, iconRect, iconPaint);
            iconRect.offset(0, -dp(1.2f));
            if (pressed > 0f) {
                iconPaint.setColorFilter(GlassStyle.GLOW);
                iconPaint.setAlpha(GlassStyle.alpha(.55f * pressed * shown));
                iconRect.inset(-dp(1.5f), -dp(1.5f));
                c.drawBitmap(iconBmp, null, iconRect, iconPaint);
                iconRect.inset(dp(1.5f), dp(1.5f));
            }
            iconPaint.setColorFilter(iconNoTint ? null : WHITE_TINT);
            iconPaint.setAlpha(GlassStyle.alpha(strength));
            c.drawBitmap(iconBmp, null, iconRect, iconPaint);
        } else if (!text.isEmpty()) {
            textPaint.setColor(0xFFFFFFFF);
            textPaint.setAlpha(GlassStyle.alpha(Math.max(g.opacity, pressed) * shown));
            textPaint.setShadowLayer(dp(1.5f), 0, dp(1), 0xC000121C);
            drawLabel(c, cx, cy, hw, hh);
            textPaint.clearShadowLayer();
        }
        c.restore();

        float ripple = (now - rippleStart) / RIPPLE_MS;
        if (g.motion && rippleStart > 0 && ripple < 1f) {
            g.drawRipple(c, cx, cy, hw, hh, radius, ripple, shown);
            view.needFrame();
        }
        float glint = glint(now);
        if (glint >= 0f) g.drawGlint(c, cx, cy, hw, hh, radius, glint);
        if (highlighted) drawSelection(c, cx, cy, hw, hh, radius);
    }

    private void drawSelection(Canvas c, float cx, float cy, float hw, float hh, float radius) {
        stroke.setColor(0xFF33C0FF);
        stroke.setStrokeWidth(dp(3));
        rect.set(cx - hw, cy - hh, cx + hw, cy + hh);
        c.drawRoundRect(rect, radius, radius, stroke);
    }

    private void drawLabel(Canvas c, float cx, float cy, float hw, float hh) {
        float ts = Math.min(hh, hw) * 0.7f;
        textPaint.setTextSize(ts);
        // Shrink to fit the button width so multi-char labels (e.g. "RBC") stay inside.
        float maxW = (shape == Shape.CIRCLE ? hw * 1.4f : hw * 1.7f);
        float tw = textPaint.measureText(text);
        if (tw > maxW && tw > 0) { ts *= maxW / tw; textPaint.setTextSize(ts); }
        float ty = cy - (textPaint.descent() + textPaint.ascent()) / 2f;
        c.drawText(text, cx, ty, textPaint);
    }

    @Override public void draw(Canvas c) {
        GlassStyle glass = view.glass(this);
        if (glass != null) { drawGlass(c, glass); return; }
        float cx = centerX(), cy = centerY(), hw = halfW(), hh = halfH();
        boolean active = (pointerId >= 0) || (isToggle && toggledOn);
        int baseA = alpha;
        fill.setColor(0x00FFFFFF | ((active ? Math.min(255, baseA + 60) : (int)(baseA * 0.35f)) << 24));
        stroke.setColor(0x00FFFFFF | (Math.min(255, baseA + 40) << 24));
        stroke.setStrokeWidth(dp(2));
        if (highlighted) { stroke.setColor(0xFF33C0FF); stroke.setStrokeWidth(dp(3)); }

        if (shape == Shape.CIRCLE) {
            c.drawCircle(cx, cy, hw, fill);
            c.drawCircle(cx, cy, hw, stroke);
        } else {
            rect.set(cx - hw, cy - hh, cx + hw, cy + hh);
            float r = dp(10) * scale;
            c.drawRoundRect(rect, r, r, fill);
            c.drawRoundRect(rect, r, r, stroke);
        }
        android.graphics.Bitmap iconBmp = IconPacks.loadButtonIcon(icon);
        if (iconBmp != null) {
            // Fit the picture into ~60 % of the button, keeping its proportions.
            float box = Math.min(hw, hh) * 1.2f;
            float bw = iconBmp.getWidth(), bh = iconBmp.getHeight();
            float k = box / Math.max(bw, bh);
            iconRect.set(cx - bw * k / 2f, cy - bh * k / 2f, cx + bw * k / 2f, cy + bh * k / 2f);
            int a = Math.min(255, baseA + 75);
            iconPaint.setAlpha(a);
            // A white picture tinted like the label; a colour pack keeps its own colours.
            iconPaint.setColorFilter(iconNoTint ? null : WHITE_TINT);
            c.drawBitmap(iconBmp, null, iconRect, iconPaint);
        } else if (!text.isEmpty()) {
            textPaint.setColor(0x00FFFFFF | (Math.min(255, baseA + 75) << 24));
            drawLabel(c, cx, cy, hw, hh);
        }
    }

    @Override public boolean canAutoHide() {
        if (binding.kind == Binding.Kind.MOUSE) return false;
        switch (binding) {
            case KEY_W: case KEY_A: case KEY_S: case KEY_D:
            case KEY_UP: case KEY_DOWN: case KEY_LEFT: case KEY_RIGHT:
                return false;   // the camera, as separate buttons
            default:
                return true;
        }
    }
    @Override public boolean isTouched() { return pointerId >= 0; }
    @Override public boolean isLatched() { return isToggle && toggledOn; }

    @Override public ControlElementDescription describe() {
        ControlElementDescription d = new ControlElementDescription();
        d.type = "BUTTON";
        d.shape = shape.name();
        d.text = text;
        d.isToggle = isToggle;
        d.bindings = new String[]{ binding.name() };
        d.icon = icon;
        d.iconNoTint = iconNoTint;
        return baseDescribe(d);
    }

    @Override public String editorLabel() { return "Button: " + (text.isEmpty() ? binding.label : text); }

    // --- editor setters ---
    public Binding getBinding() { return binding; }
    public void setBinding(Binding b) { reset(); this.binding = b; }
    public boolean isToggle() { return isToggle; }
    public void setToggle(boolean t) { reset(); this.isToggle = t; }
    public String getText() { return text; }
    public void setText(String t) { this.text = t != null ? t : ""; }
    public Shape getShape() { return shape; }
    public void setShape(Shape s) { this.shape = s; }
    /** The icon's file name in IconPacks.iconsDir(), or null when the button shows its label. */
    public String getIcon() { return icon; }
    public void setIcon(String fileName, boolean noTint) {
        this.icon = (fileName == null || fileName.isEmpty()) ? null : fileName;
        this.iconNoTint = this.icon != null && noTint;
    }
}
