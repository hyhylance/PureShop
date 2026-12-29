package io.github.huyang.taocoinx.ui.glass;

/**
 * Critically/under-damped spring with fixed substeps (adapted from PureDuPan / WeChat-LiquidGlass).
 */
public final class GlassSpring {
    private final float dampingRatio;
    private final float stiffness;
    private final float threshold;

    public float value = 0f;
    public float velocity = 0f;
    public float target = 0f;
    public boolean running = false;

    public GlassSpring(float dampingRatio, float stiffness) {
        this(dampingRatio, stiffness, 0.0005f);
    }

    public GlassSpring(float dampingRatio, float stiffness, float threshold) {
        this.dampingRatio = dampingRatio;
        this.stiffness = stiffness;
        this.threshold = threshold;
    }

    public void animateTo(float next) {
        if (target == next) return;
        target = next;
        running = true;
    }

    public void snapTo(float next) {
        value = next;
        target = next;
        velocity = 0f;
        running = false;
    }

    public void launch(float next, float initialVelocity) {
        target = next;
        velocity = initialVelocity;
        running = true;
    }

    public void advance(float seconds) {
        if (!running) return;
        float remaining = Math.max(0f, Math.min(0.064f, seconds));
        float damping = 2f * dampingRatio * (float) Math.sqrt(stiffness);
        while (remaining > 0f) {
            float step = Math.min(remaining, 1f / 240f);
            remaining -= step;
            velocity += (-stiffness * (value - target) - damping * velocity) * step;
            value += velocity * step;
        }
        if (Math.abs(value - target) < threshold && Math.abs(velocity) < threshold * 10f) {
            snapTo(target);
        }
    }
}
