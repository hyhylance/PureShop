package io.github.huyang.pureshop.ui.glass;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Build;
import android.view.Choreographer;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import io.github.huyang.pureshop.ui.FloatingBarStyle;

/**
 * Draw-only liquid-glass backdrop view. Uses GlassRenderer (AGSL RuntimeShader + RenderEffect)
 * on Android 13+, gracefully falling back to a tinted translucent pill on older devices or
 * software canvases.
 */
public final class GlassBackdropView extends View {
    private final ViewGroup nativeTabs;
    private final float density;
    public final GlassBarMotion motion;
    private final GlassRenderer renderer;
    private GlassTilt tilt;
    private final Paint fallbackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rimFallback = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int[] loc = new int[2];

    private View source;
    private int matW = 0, matH = 0, haloPx = 0;
    private FloatingBarStyle style = FloatingBarStyle.defaults();
    private boolean night = false;
    private boolean active = true, focusLost = false, renderingActive = false, closed = false;
    private float durationScale = 1f;
    private boolean frameScheduled = false;
    private long lastFrameNs = 0L;
    private ViewTreeObserver observer;

    private final Choreographer.FrameCallback frameCb;
    private final ViewTreeObserver.OnPreDrawListener preDraw;

    public GlassBackdropView(Context ctx, ViewGroup nativeTabs) {
        super(ctx);
        this.nativeTabs = nativeTabs;
        this.density = getResources().getDisplayMetrics().density;
        this.motion = new GlassBarMotion(density);
        this.renderer = Build.VERSION.SDK_INT >= 33 ? new GlassRenderer() : null;
        this.rimFallback.setStyle(Paint.Style.STROKE);
        this.rimFallback.setStrokeWidth(Math.max(1f, density));
        this.frameCb = timeNs -> {
            frameScheduled = false;
            if (renderingActive && motion.running() && durationScale > 0f) {
                float dt = lastFrameNs == 0L ? 0f : Math.max(0f, Math.min(0.064f, (timeNs - lastFrameNs) / 1e9f / durationScale));
                lastFrameNs = timeNs;
                motion.advance(dt);
            } else {
                lastFrameNs = 0L;
            }
        };
        this.preDraw = () -> {
            if (renderingActive && renderer != null && isHardwareAccelerated()
                && (source == null || (source.isAttachedToWindow() && source.isShown()))
                && (!(getParent() instanceof View) || ((View) getParent()).getAlpha() != 0f)) {
                nativeTabs.getLocationOnScreen(loc);
                if (renderer.prepare(source, loc[0], loc[1])) {
                    invalidate();
                }
            }
            return true;
        };
        setClickable(false);
        setLongClickable(false);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        if (Build.VERSION.SDK_INT >= 26) setImportantForAutofill(IMPORTANT_FOR_AUTOFILL_NO);
        setWillNotDraw(false);
        motion.setActive(false);
        motion.onChanged = this::onMotionChanged;
    }

    public int getHalo() { return haloPx; }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        return false;
    }

    public void setSource(View page) {
        if (page != null) {
            android.view.ViewParent p = getParent();
            while (p instanceof View) {
                if (p == page) {
                    page = null;
                    break;
                }
                p = p.getParent();
            }
            if (page == this) page = null;
        }
        if (closed || source == page) return;
        source = page;
        if (renderer != null) renderer.clearSource();
        invalidate();
    }

    public void configure(int w, int h, FloatingBarStyle next, boolean isNight) {
        if (closed) return;
        float scale = 1f;
        if (!ValueAnimator.areAnimatorsEnabled()) scale = 0f;
        else if (Build.VERSION.SDK_INT >= 33) {
            try { scale = ValueAnimator.getDurationScale(); } catch (Throwable ignored) {}
        }
        int nextHalo = computeHalo(w, h, next);
        if (matW == w && matH == h && style.equals(next) && night == isNight
            && haloPx == nextHalo && durationScale == scale) return;
        matW = w;
        matH = h;
        style = next;
        night = isNight;
        haloPx = nextHalo;
        durationScale = scale;
        if (renderer != null) renderer.configure(w, h, density, next, isNight, haloPx);
        motion.configure(w, h, next.press, scale > 0f, next.dragStrength(), next.capsuleScale(), next.clickSpeed());
        updateActive();
        invalidate();
    }

    private int computeHalo(int w, int h, FloatingBarStyle s) {
        float maxTab = 0f;
        for (int i = 0; i < nativeTabs.getChildCount(); i++) {
            View c = nativeTabs.getChildAt(i);
            if (c.getVisibility() == VISIBLE) maxTab = Math.max(maxTab, c.getWidth());
        }
        float defX = maxTab * (GlassBarMotion.MAX_SCALE_X - 1f) * 0.5f;
        float defY = h * (GlassBarMotion.MAX_SCALE_Y - 1f) * 0.5f;
        float motionExt = Math.max(defX, defY) + GlassBarMotion.SELECTION_OVERSHOOT_DP * density;
        if (renderer == null) return (int) Math.ceil(motionExt + 6f * density);
        float blurSup = s.hasBlur() ? (float) Math.ceil(3f * (0.57735f * s.blurRadiusDp() * density + 0.5f)) : 0f;
        float shadowSup = s.hasShadow() ? (float) Math.ceil(3f * (0.57735f * 20f * density + 0.5f)) + 4f * density : 0f;
        float refr = s.hasRefraction() ? (32f + 9.8f) * s.refractionScale() * density : 0f;
        return (int) Math.ceil(Math.max(motionExt + Math.max(refr + blurSup, shadowSup), blurSup + refr) + 4f * density);
    }

    public void setActive(boolean v) {
        if (closed || active == v) return;
        active = v;
        updateActive();
    }

    private void onMotionChanged() {
        if (closed) return;
        if (renderer != null) renderer.updateMotion(motion);
        invalidate();
        if (!renderingActive || !motion.running()) {
            stopFrames();
        } else if (!frameScheduled) {
            frameScheduled = true;
            Choreographer.getInstance().postFrameCallback(frameCb);
        }
    }

    private void stopFrames() {
        if (frameScheduled) {
            Choreographer.getInstance().removeFrameCallback(frameCb);
            frameScheduled = false;
        }
        lastFrameNs = 0L;
    }

    private void updateActive() {
        if (closed) return;
        boolean vis = isAttachedToWindow() && isShown() && getWindowVisibility() == VISIBLE && matW > 0 && matH > 0;
        boolean enabled = active && vis && !focusLost;
        if (enabled && observer == null && renderer != null) {
            observer = getViewTreeObserver();
            observer.addOnPreDrawListener(preDraw);
        } else if (!enabled && observer != null) {
            if (observer.isAlive()) observer.removeOnPreDrawListener(preDraw);
            observer = null;
        }
        if (enabled != renderingActive) {
            renderingActive = enabled;
            if (enabled) {
                if (renderer != null) renderer.invalidateMaterials();
            } else {
                stopFrames();
            }
            motion.setActive(enabled);
            invalidate();
        }
        boolean trackTilt = enabled && renderer != null && !renderer.isBroken()
            && isHardwareAccelerated() && hasWindowFocus() && style.tracksLight();
        if (trackTilt && tilt == null) {
            tilt = new GlassTilt(getContext(),
                () -> getDisplay() != null ? getDisplay().getRotation() : 0,
                angle -> {
                    if (renderer != null) {
                        renderer.setLightAngle(angle);
                        invalidate();
                    }
                });
        }
        if (tilt != null) tilt.setActive(trackTilt);
        if (!trackTilt && renderer != null) renderer.setLightAngle(GlassTilt.REST_ANGLE);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (closed || matW <= 0 || matH <= 0) return;
        int save = canvas.save();
        try {
            canvas.translate(nativeTabs.getX() - getX(), nativeTabs.getY() - getY());
            if (renderer == null || !renderer.draw(canvas)) {
                drawTranslucentFallback(canvas);
            }
        } finally {
            canvas.restoreToCount(save);
        }
    }

    private void drawTranslucentFallback(Canvas canvas) {
        float w = matW, h = matH;
        float r = Math.min(w, h) * 0.5f;
        float pos = Math.max(0f, Math.min(1f, style.surfaceOpacity())) * 2f;
        int mid = 0xD9;
        int alpha = Math.round(pos <= 1f ? mid * pos : mid + (255 - mid) * (pos - 1f));
        int rgb = night ? 0x262628 : 0xF2F2F7;
        fallbackPaint.setColor((alpha << 24) | rgb);
        canvas.drawRoundRect(0f, 0f, w, h, r, r, fallbackPaint);
        rimFallback.setColor(night ? 0x33FFFFFF : 0x88FFFFFF);
        canvas.drawRoundRect(0.5f, 0.5f, w - 0.5f, h - 0.5f, r, r, rimFallback);
        if (motion.selectionVisible()) {
            float sr = Math.min(motion.selectionRect.width(), motion.selectionRect.height()) * 0.5f;
            fallbackPaint.setColor(night ? 0x24FFFFFF : 0x1A000000);
            int s = canvas.save();
            canvas.scale(motion.scaleX(), motion.scaleY(), motion.selectionRect.centerX(), motion.selectionRect.centerY());
            canvas.drawRoundRect(motion.selectionRect, sr, sr, fallbackPaint);
            canvas.restoreToCount(s);
        }
    }

    @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); updateActive(); }
    @Override protected void onVisibilityChanged(View v, int vis) { super.onVisibilityChanged(v, vis); updateActive(); }
    @Override protected void onWindowVisibilityChanged(int vis) { super.onWindowVisibilityChanged(vis); updateActive(); }
    @Override public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        focusLost = !focus;
        updateActive();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (!closed) {
            stopRendering();
            focusLost = false;
            motion.setActive(false);
            if (tilt != null) tilt.setActive(false);
            if (renderer != null) renderer.release();
        }
        super.onDetachedFromWindow();
    }

    private void stopRendering() {
        renderingActive = false;
        if (observer != null) {
            if (observer.isAlive()) observer.removeOnPreDrawListener(preDraw);
            observer = null;
        }
        stopFrames();
    }

    public void close() {
        if (closed) return;
        closed = true;
        stopRendering();
        if (tilt != null) {
            tilt.setActive(false);
            tilt = null;
        }
        motion.close();
        if (renderer != null) renderer.release();
        source = null;
        invalidate();
    }
}
