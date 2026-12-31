package io.github.pureshop.ui.glass

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Critically/under-damped spring with fixed substeps (adapted from PureDuPan / WeChat-LiquidGlass).
 */
class GlassSpring @JvmOverloads constructor(
    private val dampingRatio: Float,
    private val stiffness: Float,
    private val threshold: Float = 0.0005f,
) {
    @JvmField
    var value: Float = 0f

    @JvmField
    var velocity: Float = 0f

    @JvmField
    var target: Float = 0f

    @JvmField
    var running: Boolean = false

    fun animateTo(next: Float) {
        if (target == next) return
        target = next
        running = true
    }

    fun snapTo(next: Float) {
        value = next
        target = next
        velocity = 0f
        running = false
    }

    fun launch(next: Float, initialVelocity: Float) {
        target = next
        velocity = initialVelocity
        running = true
    }

    fun advance(seconds: Float) {
        if (!running) return
        var remaining = max(0f, min(0.064f, seconds))
        val damping = 2f * dampingRatio * sqrt(stiffness.toDouble()).toFloat()
        while (remaining > 0f) {
            val step = min(remaining, 1f / 240f)
            remaining -= step
            velocity += (-stiffness * (value - target) - damping * velocity) * step
            value += velocity * step
        }
        if (abs(value - target) < threshold && abs(velocity) < threshold * 10f) {
            snapTo(target)
        }
    }
}
