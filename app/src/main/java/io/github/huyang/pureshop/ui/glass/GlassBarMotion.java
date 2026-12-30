package io.github.huyang.pureshop.ui.glass;

import android.graphics.RectF;
import android.view.MotionEvent;
import io.github.huyang.pureshop.ui.FloatingBarStyle;

import java.util.ArrayDeque;

/**
 * Shared spring clock and capsule bounds for glass rendering and drag gestures.
 */
public final class GlassBarMotion {
    public static final float SELECTION_OVERSHOOT_DP = 4f;
    public static final float MAX_SCALE_X = 1.95f;
    public static final float MAX_SCALE_Y = 1.80f;
    private static final float DRAG_RELEASE_RATE = 0.85f;

    public interface OffsetListener { void onOffset(float px); }

    private final float density;
    private final GlassSelectionMotion selection = new GlassSelectionMotion();
    private final GlassInteractionMotion interaction = new GlassInteractionMotion();
    private final RectF hostSelection = new RectF();
    public final RectF selectionRect = new RectF();
    public Runnable onChanged;
    public OffsetListener onInteractionOffset;

    private int width = 0, height = 0;
    private boolean active = true, animate = true, dragging = false, settlingDrag = false, pressed = false;
    private float clickSpeed = 0.6f, dragOffset = 0f, startX = 0f;
    private float travelStart = 0f, travelEnd = 0f;
    private float viewportLeft = 0f, viewportRight = 0f;
    private float capsuleScale = 1f;
    private final ArrayDeque<long[]> samplesTime = new ArrayDeque<>();
    private final ArrayDeque<Float> samplesX = new ArrayDeque<>();
    private float fingerVelocity = 0f, sampleAge = 0f, lastOffset = Float.NaN;
    public float touchX = 0f, touchY = 0f;

    public GlassBarMotion(float density) {
        this.density = density;
    }

    public boolean selectionVisible() { return selection.visible; }
    public boolean isDragging() { return dragging; }
    public float selectionCenterX() { return selection.visible ? selectionRect.centerX() : Float.NaN; }
    public float progress() { return interaction.progress(); }
    public float highlight() { return interaction.highlightProgress(); }
    public float scaleY() { return interaction.scaleY(); }

    public float scaleX() {
        if (!selection.visible || selectionRect.width() <= 0f || viewportRight <= viewportLeft) {
            return interaction.scaleX();
        }
        float halfW = selectionRect.width() * 0.5f;
        float space = Math.min(selectionRect.centerX() - viewportLeft, viewportRight - selectionRect.centerX());
        return Math.min(interaction.scaleX(), Math.max(0.78f, space / halfW));
    }

    public boolean running() {
        return active && (selection.running() || interaction.running());
    }

    public void configure(int w, int h, boolean pressEnabled, boolean anim, float dragStr, float capScale, float clickSpd) {
        this.width = w;
        this.height = h;
        this.animate = anim;
        this.capsuleScale = capScale;
        this.clickSpeed = clickSpd;
        interaction.configure(anim && pressEnabled, dragStr);
        if (!anim) selection.settle();
        changed();
    }

    public void setActive(boolean v) {
        if (active == v) return;
        active = v;
        if (!v) reset();
    }

    public void setSelectionTravelRange(float first, float last) {
        travelStart = Float.isFinite(first) ? first : 0f;
        travelEnd = (Float.isFinite(last) && last >= travelStart) ? last : travelStart;
    }

    public void setSelectionViewport(float left, float right) {
        if (viewportLeft == left && viewportRight == right) return;
        viewportLeft = left;
        viewportRight = right;
        changed();
    }

    public boolean hitSelection(float x, float y) {
        if (!selection.visible || y < 0f || y > height) return false;
        float hw = selectionRect.width() * 0.5f;
        float hh = selectionRect.height() * 0.5f;
        float dx = Math.abs(x - selectionRect.centerX()) / scaleX();
        float dy = Math.abs(y - selectionRect.centerY()) / scaleY();
        if (dx > hw || dy > hh) return false;
        float r = Math.min(hw, hh);
        float cx = Math.max(0f, dx - (hw - r));
        float cy = Math.max(0f, dy - (hh - r));
        return cx * cx + cy * cy <= r * r;
    }

    public void setSelection(float left, float top, float right, float bottom) {
        if (width <= 0 || height <= 0) return;
        float dx = FloatingBarStyle.capsuleInset(right - left, density, capsuleScale);
        float dy = FloatingBarStyle.capsuleInset(bottom - top, density, capsuleScale);
        hostSelection.set(left + dx, top + dy, right - dx, bottom - dy);
        if (dragging) return;
        boolean had = selection.visible;
        float prev = selection.targetCenter();
        if (had && Math.abs(hostSelection.centerX() / width - prev) > 0.0001f && !pressed) {
            settlingDrag = false;
        }
        target(hostSelection.left, hostSelection.top, hostSelection.right, hostSelection.bottom,
            animate && active, settlingDrag ? 1f : clickSpeed);
        if (had && Math.abs(selection.targetCenter() - prev) > 0.0001f && !pressed && active && animate) {
            interaction.press(false, true);
            interaction.release();
            changed();
        }
    }

    private void target(float l, float t, float r, float b, boolean anim, float spd) {
        if (selection.target(l / width, t / height, r / width, b / height, anim, spd)) changed();
    }

    public void clearSelection() {
        if (!selection.visible && hostSelection.isEmpty() && !dragging) return;
        boolean wasDrag = dragging;
        dragging = false;
        settlingDrag = false;
        hostSelection.setEmpty();
        selection.clear();
        if (wasDrag) {
            pressed = false;
            interaction.cancel();
        }
        changed();
    }

    public boolean beginDrag(float x, long eventTime) {
        if (!active || !selection.visible || width <= 0) return false;
        selection.target(selectionRect.left / width, selection.top, selectionRect.right / width, selection.bottom, false, 1f);
        startX = x;
        dragOffset = x - selection.center() * width;
        samplesTime.clear();
        samplesX.clear();
        samplesTime.addLast(new long[]{eventTime});
        samplesX.addLast(selection.center() * width);
        fingerVelocity = 0f;
        sampleAge = 0f;
        dragging = true;
        settlingDrag = false;
        changed();
        return true;
    }

    public void moveDrag(float x, long eventTime) {
        if (!dragging || hostSelection.isEmpty()) return;
        float half = hostSelection.width() * 0.5f;
        float minC = travelEnd > travelStart ? travelStart : half;
        float maxC = travelEnd > travelStart ? travelEnd : width - half;
        float center = Math.max(minC, Math.min(Math.max(minC, maxC), x - dragOffset));
        if (samplesTime.isEmpty() || eventTime > samplesTime.peekLast()[0]) {
            samplesTime.addLast(new long[]{eventTime});
            samplesX.addLast(center);
            while (samplesTime.size() > 2 && eventTime - samplesTime.peekFirst()[0] > 80L) {
                samplesTime.removeFirst();
                samplesX.removeFirst();
            }
            long elapsed = eventTime - samplesTime.peekFirst()[0];
            fingerVelocity = (elapsed >= 1L && elapsed <= 100L)
                ? (center - samplesX.peekFirst()) * 1000f / elapsed : 0f;
            sampleAge = 0f;
        }
        target(center - half, hostSelection.top, center + half, hostSelection.bottom, false, 1f);
        interaction.drag(x - startX);
        changed();
    }

    public void cancelDrag() {
        if (!dragging && !pressed) return;
        boolean wasDrag = dragging;
        dragging = false;
        settlingDrag = false;
        pressed = false;
        fingerVelocity = 0f;
        samplesTime.clear();
        samplesX.clear();
        if (wasDrag && !hostSelection.isEmpty()) {
            target(hostSelection.left, hostSelection.top, hostSelection.right, hostSelection.bottom, active && animate, 1f);
        }
        interaction.cancel();
        changed();
    }

    public void releaseDrag(boolean dropped) {
        if (!dragging) return;
        dragging = false;
        settlingDrag = dropped;
        pressed = false;
        float vel = (dropped && sampleAge <= 0.08f) ? fingerVelocity / width : 0f;
        float rate = dropped ? DRAG_RELEASE_RATE : 1f;
        float targetC = hostSelection.centerX();
        if (Math.abs(targetC - travelStart) < 1f) {
            vel = Math.max(vel, (float) (-Math.sqrt(1000.0) * rate * Math.max(0f, selection.center() - travelStart / width)));
        }
        if (Math.abs(targetC - travelEnd) < 1f) {
            vel = Math.min(vel, (float) (Math.sqrt(1000.0) * rate * Math.max(0f, travelEnd / width - selection.center())));
        }
        if (!hostSelection.isEmpty()) {
            float limit = 300f * density / Math.max(1f, width);
            float clampedVel = Math.max(-limit, Math.min(limit, vel)) / rate;
            selection.release(
                hostSelection.left / width, hostSelection.top / height,
                hostSelection.right / width, hostSelection.bottom / height,
                clampedVel, active && animate, dropped ? 1f : clickSpeed
            );
        }
        samplesTime.clear();
        samplesX.clear();
        interaction.release();
        changed();
    }

    public void observeTouch(int action, float x, float y) {
        if (!active) return;
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                if (x < 0f || x > width || y < 0f || y > height) return;
                pressed = true;
                settlingDrag = false;
                touchX = Math.max(0f, Math.min(width, x));
                touchY = Math.max(0f, Math.min(height, y));
                interaction.press(true, selection.visible);
                break;
            case MotionEvent.ACTION_MOVE:
                if (!pressed) return;
                touchX = Math.max(0f, Math.min(width, x));
                touchY = Math.max(0f, Math.min(height, y));
                break;
            case MotionEvent.ACTION_UP:
                if (dragging) { releaseDrag(true); return; }
                if (!pressed) return;
                pressed = false;
                if (selection.visible) interaction.release();
                else interaction.cancel();
                break;
            case MotionEvent.ACTION_CANCEL:
            case MotionEvent.ACTION_POINTER_DOWN:
                cancelDrag();
                return;
            default:
                return;
        }
        changed();
    }

    public void advance(float seconds) {
        if (!active) return;
        float rate = settlingDrag ? DRAG_RELEASE_RATE : 1f;
        selection.advance(seconds * rate);
        sampleAge += seconds;
        float vel = dragging ? (sampleAge <= 0.05f ? fingerVelocity : 0f) : selection.velocity() * width * rate;
        float iRate = (selection.visible && !pressed && !dragging && !settlingDrag)
            ? selection.animationSpeed() : rate;
        float tol = Math.max(0.0005f, (travelEnd - travelStart) / Math.max(1f, width) * 0.025f);
        interaction.advance(seconds * iRate,
            GlassInteractionMotion.normalizedVelocity(vel, travelEnd - travelStart),
            Math.abs(selection.center() - selection.targetCenter()) < tol);
        if (!selection.running() && !interaction.running()) settlingDrag = false;
        changed();
    }

    public void reset() {
        pressed = false;
        dragging = false;
        settlingDrag = false;
        samplesTime.clear();
        samplesX.clear();
        if (!hostSelection.isEmpty() && width > 0 && height > 0) {
            target(hostSelection.left, hostSelection.top, hostSelection.right, hostSelection.bottom, false, 1f);
        }
        selection.settle();
        interaction.reset();
        changed();
    }

    private void changed() {
        selectionRect.set(
            selection.left() * width, selection.top * height,
            selection.right() * width, selection.bottom * height);
        if (selection.visible && travelEnd > travelStart) {
            float c = selectionRect.centerX();
            float edge = SELECTION_OVERSHOOT_DP * density;
            float clamped = Math.max(travelStart - edge, Math.min(travelEnd + edge, c));
            selectionRect.offset(clamped - c, 0f);
        }
        float off = selection.visible
            ? GlassInteractionMotion.rubberBand(interaction.dragDistance(), width, density) : 0f;
        if (lastOffset != off) {
            lastOffset = off;
            if (onInteractionOffset != null) onInteractionOffset.onOffset(off);
        }
        if (onChanged != null) onChanged.run();
    }

    public void close() {
        active = false;
        reset();
        onChanged = null;
        onInteractionOffset = null;
    }
}
