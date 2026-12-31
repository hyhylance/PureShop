package io.github.pureshop.ui.glass

import android.graphics.RectF
import android.view.MotionEvent
import io.github.pureshop.ui.FloatingBarStyle
import java.util.ArrayDeque
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Shared spring clock and capsule bounds for glass rendering and drag gestures.
 */
class GlassBarMotion(private val density: Float) {

    fun interface OffsetListener {
        fun onOffset(px: Float)
    }

    private val selection = GlassSelectionMotion()
    private val interaction = GlassInteractionMotion()
    private val hostSelection = RectF()

    @JvmField
    val selectionRect: RectF = RectF()

    @JvmField
    var onChanged: Runnable? = null

    @JvmField
    var onInteractionOffset: OffsetListener? = null

    private var width = 0
    private var height = 0
    private var active = true
    private var animate = true
    private var dragging = false
    private var settlingDrag = false
    private var pressed = false
    private var clickSpeed = 0.6f
    private var dragOffset = 0f
    private var startX = 0f
    private var travelStart = 0f
    private var travelEnd = 0f
    private var viewportLeft = 0f
    private var viewportRight = 0f
    private var capsuleScale = 1f
    private val samplesTime = ArrayDeque<Long>()
    private val samplesX = ArrayDeque<Float>()
    private var fingerVelocity = 0f
    private var sampleAge = 0f
    private var lastOffset = Float.NaN

    @JvmField
    var touchX: Float = 0f

    @JvmField
    var touchY: Float = 0f

    fun selectionVisible(): Boolean = selection.visible
    fun isDragging(): Boolean = dragging
    fun selectionCenterX(): Float = if (selection.visible) selectionRect.centerX() else Float.NaN
    fun progress(): Float = interaction.progress()
    fun highlight(): Float = interaction.highlightProgress()
    fun scaleY(): Float = interaction.scaleY()

    fun scaleX(): Float {
        if (!selection.visible || selectionRect.width() <= 0f || viewportRight <= viewportLeft) {
            return interaction.scaleX()
        }
        val halfW = selectionRect.width() * 0.5f
        val space = min(selectionRect.centerX() - viewportLeft, viewportRight - selectionRect.centerX())
        return min(interaction.scaleX(), max(0.78f, space / halfW))
    }

    fun running(): Boolean = active && (selection.running() || interaction.running())

    fun configure(
        w: Int,
        h: Int,
        pressEnabled: Boolean,
        anim: Boolean,
        dragStr: Float,
        capScale: Float,
        clickSpd: Float,
    ) {
        width = w
        height = h
        animate = anim
        capsuleScale = capScale
        clickSpeed = clickSpd
        interaction.configure(anim && pressEnabled, dragStr)
        if (!anim) selection.settle()
        changed()
    }

    fun setActive(v: Boolean) {
        if (active == v) return
        active = v
        if (!v) reset()
    }

    fun setSelectionTravelRange(first: Float, last: Float) {
        travelStart = if (first.isFinite()) first else 0f
        travelEnd = if (last.isFinite() && last >= travelStart) last else travelStart
    }

    fun setSelectionViewport(left: Float, right: Float) {
        if (viewportLeft == left && viewportRight == right) return
        viewportLeft = left
        viewportRight = right
        changed()
    }

    fun hitSelection(x: Float, y: Float): Boolean {
        if (!selection.visible || y < 0f || y > height) return false
        val hw = selectionRect.width() * 0.5f
        val hh = selectionRect.height() * 0.5f
        val dx = abs(x - selectionRect.centerX()) / scaleX()
        val dy = abs(y - selectionRect.centerY()) / scaleY()
        if (dx > hw || dy > hh) return false
        val r = min(hw, hh)
        val cx = max(0f, dx - (hw - r))
        val cy = max(0f, dy - (hh - r))
        return cx * cx + cy * cy <= r * r
    }

    fun setSelection(left: Float, top: Float, right: Float, bottom: Float) {
        if (width <= 0 || height <= 0) return
        val dx = FloatingBarStyle.capsuleInset(right - left, density, capsuleScale)
        val dy = FloatingBarStyle.capsuleInset(bottom - top, density, capsuleScale)
        hostSelection.set(left + dx, top + dy, right - dx, bottom - dy)
        if (dragging) return
        val had = selection.visible
        val prev = selection.targetCenter()
        if (had && abs(hostSelection.centerX() / width - prev) > 0.0001f && !pressed) {
            settlingDrag = false
        }
        target(
            hostSelection.left, hostSelection.top, hostSelection.right, hostSelection.bottom,
            animate && active, if (settlingDrag) 1f else clickSpeed,
        )
        if (had && abs(selection.targetCenter() - prev) > 0.0001f && !pressed && active && animate) {
            interaction.press(false, true)
            interaction.release()
            changed()
        }
    }

    private fun target(l: Float, t: Float, r: Float, b: Float, anim: Boolean, spd: Float) {
        if (selection.target(l / width, t / height, r / width, b / height, anim, spd)) changed()
    }

    fun clearSelection() {
        if (!selection.visible && hostSelection.isEmpty && !dragging) return
        val wasDrag = dragging
        dragging = false
        settlingDrag = false
        hostSelection.setEmpty()
        selection.clear()
        if (wasDrag) {
            pressed = false
            interaction.cancel()
        }
        changed()
    }

    fun beginDrag(x: Float, eventTime: Long): Boolean {
        if (!active || !selection.visible || width <= 0) return false
        selection.target(selectionRect.left / width, selection.top, selectionRect.right / width, selection.bottom, false, 1f)
        startX = x
        dragOffset = x - selection.center() * width
        samplesTime.clear()
        samplesX.clear()
        samplesTime.addLast(eventTime)
        samplesX.addLast(selection.center() * width)
        fingerVelocity = 0f
        sampleAge = 0f
        dragging = true
        settlingDrag = false
        changed()
        return true
    }

    fun moveDrag(x: Float, eventTime: Long) {
        if (!dragging || hostSelection.isEmpty) return
        val half = hostSelection.width() * 0.5f
        val minC = if (travelEnd > travelStart) travelStart else half
        val maxC = if (travelEnd > travelStart) travelEnd else width - half
        val center = max(minC, min(max(minC, maxC), x - dragOffset))
        val lastTime = samplesTime.peekLast()
        if (lastTime == null || eventTime > lastTime) {
            samplesTime.addLast(eventTime)
            samplesX.addLast(center)
            while (samplesTime.size > 2 && eventTime - samplesTime.peekFirst()!! > 80L) {
                samplesTime.removeFirst()
                samplesX.removeFirst()
            }
            val elapsed = eventTime - samplesTime.peekFirst()!!
            fingerVelocity = if (elapsed in 1L..100L) {
                (center - samplesX.peekFirst()!!) * 1000f / elapsed
            } else {
                0f
            }
            sampleAge = 0f
        }
        target(center - half, hostSelection.top, center + half, hostSelection.bottom, false, 1f)
        interaction.drag(x - startX)
        changed()
    }

    fun cancelDrag() {
        if (!dragging && !pressed) return
        val wasDrag = dragging
        dragging = false
        settlingDrag = false
        pressed = false
        fingerVelocity = 0f
        samplesTime.clear()
        samplesX.clear()
        if (wasDrag && !hostSelection.isEmpty) {
            target(hostSelection.left, hostSelection.top, hostSelection.right, hostSelection.bottom, active && animate, 1f)
        }
        interaction.cancel()
        changed()
    }

    fun releaseDrag(dropped: Boolean) {
        if (!dragging) return
        dragging = false
        settlingDrag = dropped
        pressed = false
        var vel = if (dropped && sampleAge <= 0.08f) fingerVelocity / width else 0f
        val rate = if (dropped) DRAG_RELEASE_RATE else 1f
        val targetC = hostSelection.centerX()
        if (abs(targetC - travelStart) < 1f) {
            vel = max(vel, (-sqrt(1000.0) * rate * max(0f, selection.center() - travelStart / width)).toFloat())
        }
        if (abs(targetC - travelEnd) < 1f) {
            vel = min(vel, (sqrt(1000.0) * rate * max(0f, travelEnd / width - selection.center())).toFloat())
        }
        if (!hostSelection.isEmpty) {
            val limit = 300f * density / max(1f, width.toFloat())
            val clampedVel = max(-limit, min(limit, vel)) / rate
            selection.release(
                hostSelection.left / width, hostSelection.top / height,
                hostSelection.right / width, hostSelection.bottom / height,
                clampedVel, active && animate, if (dropped) 1f else clickSpeed,
            )
        }
        samplesTime.clear()
        samplesX.clear()
        interaction.release()
        changed()
    }

    fun observeTouch(action: Int, x: Float, y: Float) {
        if (!active) return
        when (action) {
            MotionEvent.ACTION_DOWN -> {
                if (x < 0f || x > width || y < 0f || y > height) return
                pressed = true
                settlingDrag = false
                touchX = max(0f, min(width.toFloat(), x))
                touchY = max(0f, min(height.toFloat(), y))
                interaction.press(true, selection.visible)
            }
            MotionEvent.ACTION_MOVE -> {
                if (!pressed) return
                touchX = max(0f, min(width.toFloat(), x))
                touchY = max(0f, min(height.toFloat(), y))
            }
            MotionEvent.ACTION_UP -> {
                if (dragging) {
                    releaseDrag(true)
                    return
                }
                if (!pressed) return
                pressed = false
                if (selection.visible) interaction.release() else interaction.cancel()
            }
            MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> {
                cancelDrag()
                return
            }
            else -> return
        }
        changed()
    }

    fun advance(seconds: Float) {
        if (!active) return
        val rate = if (settlingDrag) DRAG_RELEASE_RATE else 1f
        selection.advance(seconds * rate)
        sampleAge += seconds
        val vel = if (dragging) {
            if (sampleAge <= 0.05f) fingerVelocity else 0f
        } else {
            selection.velocity() * width * rate
        }
        val iRate = if (selection.visible && !pressed && !dragging && !settlingDrag) {
            selection.animationSpeed()
        } else {
            rate
        }
        val tol = max(0.0005f, (travelEnd - travelStart) / max(1f, width.toFloat()) * 0.025f)
        interaction.advance(
            seconds * iRate,
            GlassInteractionMotion.normalizedVelocity(vel, travelEnd - travelStart),
            abs(selection.center() - selection.targetCenter()) < tol,
        )
        if (!selection.running() && !interaction.running()) settlingDrag = false
        changed()
    }

    fun reset() {
        pressed = false
        dragging = false
        settlingDrag = false
        samplesTime.clear()
        samplesX.clear()
        if (!hostSelection.isEmpty && width > 0 && height > 0) {
            target(hostSelection.left, hostSelection.top, hostSelection.right, hostSelection.bottom, false, 1f)
        }
        selection.settle()
        interaction.reset()
        changed()
    }

    private fun changed() {
        selectionRect.set(
            selection.left() * width, selection.top * height,
            selection.right() * width, selection.bottom * height,
        )
        if (selection.visible && travelEnd > travelStart) {
            val c = selectionRect.centerX()
            val edge = SELECTION_OVERSHOOT_DP * density
            val clamped = max(travelStart - edge, min(travelEnd + edge, c))
            selectionRect.offset(clamped - c, 0f)
        }
        val off = if (selection.visible) {
            GlassInteractionMotion.rubberBand(interaction.dragDistance(), width.toFloat(), density)
        } else {
            0f
        }
        if (lastOffset != off) {
            lastOffset = off
            onInteractionOffset?.onOffset(off)
        }
        onChanged?.run()
    }

    fun close() {
        active = false
        reset()
        onChanged = null
        onInteractionOffset = null
    }

    companion object {
        const val SELECTION_OVERSHOOT_DP: Float = 4f
        const val MAX_SCALE_X: Float = 1.95f
        const val MAX_SCALE_Y: Float = 1.80f
        private const val DRAG_RELEASE_RATE: Float = 0.85f
    }
}
