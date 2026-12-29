package io.github.huyang.taocoinx.ui.glass;

/**
 * Normalized capsule selection spring kinematics (consistent across densities & tab counts).
 */
public final class GlassSelectionMotion {
    private final GlassSpring leading = new GlassSpring(1f, 1000f);
    private final GlassSpring trailing = new GlassSpring(1f, 1000f);
    private float speed = 1f;
    public boolean visible = false;
    public float top = 0f;
    public float bottom = 0f;

    public float animationSpeed() { return speed; }
    public float left() { return leading.value; }
    public float right() { return trailing.value; }
    public float center() { return (leading.value + trailing.value) * 0.5f; }
    public float targetCenter() { return (leading.target + trailing.target) * 0.5f; }
    public float velocity() { return (leading.velocity + trailing.velocity) * 0.5f * speed; }
    public boolean running() { return leading.running || trailing.running; }

    public boolean target(float l, float t, float r, float b, boolean animate, float spd) {
        boolean changed = !visible || leading.target != l || trailing.target != r || top != t || bottom != b;
        if (changed) this.speed = spd;
        if (!animate || !visible) {
            leading.snapTo(l);
            trailing.snapTo(r);
        } else {
            leading.animateTo(l);
            trailing.animateTo(r);
        }
        visible = r > l && b > t;
        top = t;
        bottom = b;
        return changed;
    }

    public void advance(float seconds) {
        leading.advance(seconds * speed);
        trailing.advance(seconds * speed);
    }

    public void release(float l, float t, float r, float b, float vel, boolean animate, float spd) {
        this.speed = spd;
        target(l, t, r, b, animate, spd);
        if (animate) {
            leading.launch(l, vel / spd);
            trailing.launch(r, vel / spd);
        }
    }

    public void settle() {
        leading.snapTo(leading.target);
        trailing.snapTo(trailing.target);
    }

    public void clear() {
        visible = false;
        settle();
    }
}
