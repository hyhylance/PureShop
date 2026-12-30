package io.github.huyang.pureshop.ui;

import android.os.Build;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import io.github.huyang.pureshop.ui.glass.GlassBackdropView;
import io.github.huyang.pureshop.ui.glass.GlassBarMotion;

/**
 * Transparent gesture overlay sitting over a horizontal tab row.
 * Normal taps pass straight through to host tab indicators; picking up the selected capsule and
 * dragging past touchSlop smoothly drags the liquid-glass droplet and switches tabs on drop.
 */
public final class FloatingTabGesture extends View {
    private final ViewGroup tabs;
    private final GlassBackdropView glass;
    private final GlassBarMotion motion;
    private final int slop;
    private final float hysteresis;

    private boolean hapticsEnabled = true;
    private View selected;
    private View preview;
    private float downX = 0f;
    private MotionEvent nativeDown;
    private boolean dragging = false;
    private boolean closed = false;
    private final int[] locSelf = new int[2];
    private final int[] locTabs = new int[2];

    private float[] tabsOffset() {
        getLocationOnScreen(locSelf);
        tabs.getLocationOnScreen(locTabs);
        return new float[]{locSelf[0] - locTabs[0], locSelf[1] - locTabs[1]};
    }

    public FloatingTabGesture(ViewGroup tabs, GlassBackdropView glass) {
        super(tabs.getContext());
        this.tabs = tabs;
        this.glass = glass;
        this.motion = glass.motion;
        this.slop = ViewConfiguration.get(getContext()).getScaledTouchSlop();
        this.hysteresis = 4f * getResources().getDisplayMetrics().density;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    public void setHapticsEnabled(boolean enabled) {
        this.hapticsEnabled = enabled;
    }

    public void select(View current) {
        if (closed) return;
        if (selected != current && preview != null) cancel();
        selected = current;
        if (current == null || current.getVisibility() != VISIBLE || current.getWidth() <= 0) {
            if (!motion.isDragging()) motion.clearSelection();
            return;
        }
        float first = Float.POSITIVE_INFINITY;
        float last = Float.NEGATIVE_INFINITY;
        for (int i = 0; i < tabs.getChildCount(); i++) {
            View child = tabs.getChildAt(i);
            if (!canSelect(child)) continue;
            float c = center(child);
            if (c < first) first = c;
            if (c > last) last = c;
        }
        if (first <= last) motion.setSelectionTravelRange(first, last);
        float x = current.getX() - tabs.getScrollX();
        motion.setSelection(x, 0f, x + current.getWidth(), tabs.getHeight());
    }

    private boolean canSelect(View v) {
        return v != null && v.getVisibility() == VISIBLE && v.isEnabled() && v.getWidth() > 0
            && findClickableDeep(v) != null;
    }

    private static View findClickableDeep(View v) {
        if (v == null || v.getVisibility() != VISIBLE || !v.isEnabled()) return null;
        if (v.isClickable()) return v;
        if (v instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) v;
            for (int i = 0; i < vg.getChildCount(); i++) {
                View r = findClickableDeep(vg.getChildAt(i));
                if (r != null) return r;
            }
        }
        return null;
    }

    private float center(View v) {
        return v.getX() - tabs.getScrollX() + v.getWidth() * 0.5f;
    }

    private View nearest(float x) {
        View best = null;
        float bestDist = Float.MAX_VALUE;
        for (int i = 0; i < tabs.getChildCount(); i++) {
            View child = tabs.getChildAt(i);
            if (!canSelect(child)) continue;
            float d = Math.abs(x - center(child));
            if (d < bestDist) {
                bestDist = d;
                best = child;
            }
        }
        return best;
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (closed) return false;
        int action = ev.getActionMasked();
        float[] off = tabsOffset();
        float x = ev.getX() + off[0];
        float y = ev.getY() + off[1];
        if (action == MotionEvent.ACTION_DOWN) {
            cancel();
            if (!tabs.isShown() || tabs.getAlpha() == 0f || selected == null) return false;
            View target = nearest(x);
            if (target == null || Math.abs(x - center(target)) > target.getWidth() * 0.5f) return false;
            downX = x;
            if (motion.hitSelection(x, y) && motion.beginDrag(x, ev.getEventTime())) {
                preview = selected;
            }
            motion.observeTouch(action, x, y);
            nativeDown = MotionEvent.obtain(ev);
            dispatchNative(ev);
            return true;
        }
        if (nativeDown == null && !dragging) return true;
        if (ev.getPointerCount() != 1 || action == MotionEvent.ACTION_CANCEL || !tabs.isShown()
            || selected == null || selected.getParent() != tabs || !canSelect(selected)
            || (preview != null && !motion.isDragging())) {
            cancel();
            return true;
        }
        if (!dragging && preview != null && action == MotionEvent.ACTION_MOVE && Math.abs(x - downX) > slop) {
            dragging = true;
            cancelNative();
            if (closed || !dragging) return true;
        }
        if (dragging) {
            motion.moveDrag(x, ev.getEventTime());
            float cx = motion.selectionCenterX();
            if (Float.isNaN(cx)) return true;
            View target = nearest(cx);
            if (action == MotionEvent.ACTION_UP) {
                drop(target);
            } else if (target != null && target != preview) {
                if (Math.abs(cx - center(target)) + hysteresis < Math.abs(cx - center(preview))) {
                    preview = target;
                    tick();
                }
            }
        } else {
            if (action == MotionEvent.ACTION_UP) {
                if (nativeDown != null) {
                    nativeDown.recycle();
                    nativeDown = null;
                }
                preview = null;
            }
            dispatchNative(ev);
            if (action == MotionEvent.ACTION_UP) motion.releaseDrag(false);
        }
        if (!closed) motion.observeTouch(action, x, y);
        return true;
    }

    private void drop(View target) {
        dragging = false;
        preview = null;
        if (target != null && target != selected) {
            View clickable = findClickableDeep(target);
            if (clickable != null) clickable.performClick();
            confirm();
            motion.releaseDrag(true);
        } else {
            motion.releaseDrag(target != null);
        }
    }

    private void dispatchNative(MotionEvent ev) {
        float[] off = tabsOffset();
        ev.offsetLocation(off[0], off[1]);
        try {
            tabs.dispatchTouchEvent(ev);
        } finally {
            ev.offsetLocation(-off[0], -off[1]);
        }
    }

    private void cancelNative() {
        if (nativeDown == null) return;
        MotionEvent down = nativeDown;
        nativeDown = null;
        try {
            down.setAction(MotionEvent.ACTION_CANCEL);
            dispatchNative(down);
        } finally {
            down.recycle();
        }
    }

    private void tick() {
        if (!hapticsEnabled) return;
        try {
            performHapticFeedback(Build.VERSION.SDK_INT >= 30
                ? HapticFeedbackConstants.CLOCK_TICK
                : HapticFeedbackConstants.KEYBOARD_TAP);
        } catch (Throwable ignored) {}
    }

    private void confirm() {
        if (!hapticsEnabled) return;
        try {
            performHapticFeedback(Build.VERSION.SDK_INT >= 30
                ? HapticFeedbackConstants.CONFIRM
                : HapticFeedbackConstants.VIRTUAL_KEY);
        } catch (Throwable ignored) {}
    }

    public void cancel() {
        preview = null;
        dragging = false;
        cancelNative();
        motion.cancelDrag();
    }

    @Override public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (!focus) cancel();
    }

    @Override protected void onDetachedFromWindow() {
        cancel();
        super.onDetachedFromWindow();
    }

    public void close() {
        closed = true;
        cancel();
    }
}
