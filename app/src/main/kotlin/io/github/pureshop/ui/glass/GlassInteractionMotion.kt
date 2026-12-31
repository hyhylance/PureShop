package io.github.pureshop.ui.glass

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Press magnification, rubber-band drag displacement, and velocity stretch dynamics.
 */
class GlassInteractionMotion {
    private val press = GlassSpring(1f, 1000f, 0.001f)
    private val highlight = GlassSpring(0.5f, 300f, 0.001f)
    private val horizontal = GlassSpring(0.6f, 250f, 0.001f)
    private val vertical = GlassSpring(0.7f, 250f, 0.001f)
    private val velocity = GlassSpring(0.5f, 300f, 0.01f)
    private val offset = GlassSpring(1f, 300f, 0.5f)

    private var releasePending = false
    private var enabled = true
    private var dragFeedback = false
    private var dragStrength = 1f

    init {
        horizontal.snapTo(1f)
        vertical.snapTo(1f)
    }

    fun progress(): Float = clamp(press.value, 0f, 1f)
    fun highlightProgress(): Float = clamp(highlight.value, 0f, 1f)
    fun dragDistance(): Float = offset.value

    fun scaleX(): Float {
        val denom = 1f - clamp(velocity.value * 0.075f, -0.2f, 0.2f)
        return clamp(horizontal.value / denom, 0.78f, GlassBarMotion.MAX_SCALE_X)
    }

    fun scaleY(): Float {
        val factor = 1f - clamp(velocity.value * 0.025f, -0.2f, 0.2f)
        return clamp(vertical.value * factor, 0.78f, GlassBarMotion.MAX_SCALE_Y)
    }

    fun running(): Boolean =
        releasePending || press.running || highlight.running ||
            horizontal.running || vertical.running || velocity.running || offset.running

    fun configure(enabled: Boolean, dragStrength: Float) {
        this.enabled = enabled
        this.dragStrength = dragStrength
        if (!enabled) reset()
    }

    fun press(interactive: Boolean, selection: Boolean) {
        if (!enabled) return
        releasePending = false
        dragFeedback = false
        press.animateTo(1f)
        highlight.animateTo(if (interactive) 1f else 0f)
        horizontal.animateTo(if (selection) 78f / 56f else 1f)
        vertical.animateTo(if (selection) 78f / 56f else 1f)
    }

    fun drag(distance: Float) {
        if (!enabled) return
        dragFeedback = true
        releasePending = false
        val raised = 1f + (78f / 56f - 1f) * dragStrength
        horizontal.animateTo(raised)
        vertical.animateTo(raised)
        press.animateTo(min(1f, dragStrength))
        highlight.animateTo(min(1f, dragStrength))
        offset.animateTo(distance * min(1f, dragStrength))
    }

    fun release() {
        if (!enabled) return
        releasePending = true
        highlight.animateTo(0f)
        offset.animateTo(0f)
    }

    fun cancel() {
        if (!enabled) return
        releasePending = false
        dragFeedback = false
        press.animateTo(0f)
        highlight.animateTo(0f)
        horizontal.animateTo(1f)
        vertical.animateTo(1f)
        velocity.animateTo(0f)
        offset.animateTo(0f)
    }

    fun advance(seconds: Float, normalizedVelocity: Float, arrived: Boolean) {
        if (!enabled) return
        if (releasePending && arrived) {
            releasePending = false
            press.animateTo(0f)
            horizontal.animateTo(1f)
            vertical.animateTo(1f)
        }
        val speed = if (press.target > 0f && normalizedVelocity.isFinite()) normalizedVelocity else 0f
        velocity.animateTo(speed * if (dragFeedback) dragStrength else 1f)
        press.advance(seconds)
        highlight.advance(seconds)
        horizontal.advance(seconds)
        vertical.advance(seconds)
        velocity.advance(seconds)
        offset.advance(seconds)
    }

    fun reset() {
        releasePending = false
        dragFeedback = false
        press.snapTo(0f)
        highlight.snapTo(0f)
        horizontal.snapTo(1f)
        vertical.snapTo(1f)
        velocity.snapTo(0f)
        offset.snapTo(0f)
    }

    companion object {
        @JvmStatic
        fun normalizedVelocity(pxPerSec: Float, travelPx: Float): Float {
            if (pxPerSec.isFinite() && travelPx.isFinite() && travelPx > 0.5f) {
                return clamp(pxPerSec / travelPx, -20f, 20f)
            }
            return 0f
        }

        @JvmStatic
        fun rubberBand(distance: Float, width: Float, density: Float): Float {
            if (width <= 0f || !distance.isFinite() || distance == 0f) return 0f
            val fraction = clamp(abs(distance) / width, 0f, 1f)
            var lo = 0f
            var hi = 1f
            for (i in 0 until 14) {
                val t = (lo + hi) * 0.5f
                if (1.74f * t * t - 0.74f * t * t * t < fraction) lo = t else hi = t
            }
            val t = (lo + hi) * 0.5f
            return 4f * density * t * t * (3f - 2f * t) * if (distance < 0f) -1f else 1f
        }

        private fun clamp(v: Float, lo: Float, hi: Float): Float = max(lo, min(hi, v))
    }
}
