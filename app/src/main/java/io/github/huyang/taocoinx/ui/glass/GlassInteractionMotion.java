package io.github.huyang.taocoinx.ui.glass;

/**
 * Press magnification, rubber-band drag displacement, and velocity stretch dynamics.
 */
public final class GlassInteractionMotion {
    private final GlassSpring press = new GlassSpring(1f, 1000f, 0.001f);
    private final GlassSpring highlight = new GlassSpring(0.5f, 300f, 0.001f);
    private final GlassSpring horizontal = new GlassSpring(0.6f, 250f, 0.001f);
    private final GlassSpring vertical = new GlassSpring(0.7f, 250f, 0.001f);
    private final GlassSpring velocity = new GlassSpring(0.5f, 300f, 0.01f);
    private final GlassSpring offset = new GlassSpring(1f, 300f, 0.5f);

    private boolean releasePending = false;
    private boolean enabled = true;
    private boolean dragFeedback = false;
    private float dragStrength = 1f;

    public GlassInteractionMotion() {
        horizontal.snapTo(1f);
        vertical.snapTo(1f);
    }

    public float progress() { return clamp(press.value, 0f, 1f); }
    public float highlightProgress() { return clamp(highlight.value, 0f, 1f); }
    public float dragDistance() { return offset.value; }

    public float scaleX() {
        float denom = 1f - clamp(velocity.value * 0.075f, -0.2f, 0.2f);
        return clamp(horizontal.value / denom, 0.78f, GlassBarMotion.MAX_SCALE_X);
    }

    public float scaleY() {
        float factor = 1f - clamp(velocity.value * 0.025f, -0.2f, 0.2f);
        return clamp(vertical.value * factor, 0.78f, GlassBarMotion.MAX_SCALE_Y);
    }

    public boolean running() {
        return releasePending || press.running || highlight.running
            || horizontal.running || vertical.running || velocity.running || offset.running;
    }

    public void configure(boolean enabled, float dragStrength) {
        this.enabled = enabled;
        this.dragStrength = dragStrength;
        if (!enabled) reset();
    }

    public void press(boolean interactive, boolean selection) {
        if (!enabled) return;
        releasePending = false;
        dragFeedback = false;
        press.animateTo(1f);
        highlight.animateTo(interactive ? 1f : 0f);
        horizontal.animateTo(selection ? 78f / 56f : 1f);
        vertical.animateTo(selection ? 78f / 56f : 1f);
    }

    public void drag(float distance) {
        if (!enabled) return;
        dragFeedback = true;
        releasePending = false;
        float raised = 1f + (78f / 56f - 1f) * dragStrength;
        horizontal.animateTo(raised);
        vertical.animateTo(raised);
        press.animateTo(Math.min(1f, dragStrength));
        highlight.animateTo(Math.min(1f, dragStrength));
        offset.animateTo(distance * Math.min(1f, dragStrength));
    }

    public void release() {
        if (!enabled) return;
        releasePending = true;
        highlight.animateTo(0f);
        offset.animateTo(0f);
    }

    public void cancel() {
        if (!enabled) return;
        releasePending = false;
        dragFeedback = false;
        press.animateTo(0f);
        highlight.animateTo(0f);
        horizontal.animateTo(1f);
        vertical.animateTo(1f);
        velocity.animateTo(0f);
        offset.animateTo(0f);
    }

    public void advance(float seconds, float normalizedVelocity, boolean arrived) {
        if (!enabled) return;
        if (releasePending && arrived) {
            releasePending = false;
            press.animateTo(0f);
            horizontal.animateTo(1f);
            vertical.animateTo(1f);
        }
        float speed = (press.target > 0f && Float.isFinite(normalizedVelocity)) ? normalizedVelocity : 0f;
        velocity.animateTo(speed * (dragFeedback ? dragStrength : 1f));
        press.advance(seconds);
        highlight.advance(seconds);
        horizontal.advance(seconds);
        vertical.advance(seconds);
        velocity.advance(seconds);
        offset.advance(seconds);
    }

    public void reset() {
        releasePending = false;
        dragFeedback = false;
        press.snapTo(0f);
        highlight.snapTo(0f);
        horizontal.snapTo(1f);
        vertical.snapTo(1f);
        velocity.snapTo(0f);
        offset.snapTo(0f);
    }

    public static float normalizedVelocity(float pxPerSec, float travelPx) {
        if (Float.isFinite(pxPerSec) && Float.isFinite(travelPx) && travelPx > 0.5f) {
            return clamp(pxPerSec / travelPx, -20f, 20f);
        }
        return 0f;
    }

    public static float rubberBand(float distance, float width, float density) {
        if (width <= 0f || !Float.isFinite(distance) || distance == 0f) return 0f;
        float fraction = clamp(Math.abs(distance) / width, 0f, 1f);
        float lo = 0f, hi = 1f;
        for (int i = 0; i < 14; i++) {
            float t = (lo + hi) * 0.5f;
            if (1.74f * t * t - 0.74f * t * t * t < fraction) lo = t;
            else hi = t;
        }
        float t = (lo + hi) * 0.5f;
        return 4f * density * t * t * (3f - 2f * t) * (distance < 0f ? -1f : 1f);
    }

    private static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
