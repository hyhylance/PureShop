package io.github.pureshop.ui.glass

/**
 * Normalized capsule selection spring kinematics (consistent across densities & tab counts).
 */
class GlassSelectionMotion {
    private val leading = GlassSpring(1f, 1000f)
    private val trailing = GlassSpring(1f, 1000f)
    private var speed = 1f

    @JvmField
    var visible: Boolean = false

    @JvmField
    var top: Float = 0f

    @JvmField
    var bottom: Float = 0f

    fun animationSpeed(): Float = speed
    fun left(): Float = leading.value
    fun right(): Float = trailing.value
    fun center(): Float = (leading.value + trailing.value) * 0.5f
    fun targetCenter(): Float = (leading.target + trailing.target) * 0.5f
    fun velocity(): Float = (leading.velocity + trailing.velocity) * 0.5f * speed
    fun running(): Boolean = leading.running || trailing.running

    fun target(l: Float, t: Float, r: Float, b: Float, animate: Boolean, spd: Float): Boolean {
        val changed = !visible || leading.target != l || trailing.target != r || top != t || bottom != b
        if (changed) speed = spd
        if (!animate || !visible) {
            leading.snapTo(l)
            trailing.snapTo(r)
        } else {
            leading.animateTo(l)
            trailing.animateTo(r)
        }
        visible = r > l && b > t
        top = t
        bottom = b
        return changed
    }

    fun advance(seconds: Float) {
        leading.advance(seconds * speed)
        trailing.advance(seconds * speed)
    }

    fun release(l: Float, t: Float, r: Float, b: Float, vel: Float, animate: Boolean, spd: Float) {
        speed = spd
        target(l, t, r, b, animate, spd)
        if (animate) {
            leading.launch(l, vel / spd)
            trailing.launch(r, vel / spd)
        }
    }

    fun settle() {
        leading.snapTo(leading.target)
        trailing.snapTo(trailing.target)
    }

    fun clear() {
        visible = false
        settle()
    }
}
