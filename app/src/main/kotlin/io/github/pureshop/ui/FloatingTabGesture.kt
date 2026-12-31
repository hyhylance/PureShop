package io.github.pureshop.ui

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import io.github.pureshop.ui.glass.GlassBackdropView
import io.github.pureshop.ui.glass.GlassBarMotion
import kotlin.math.abs

/**
 * Transparent gesture overlay sitting over a horizontal tab row.
 * Normal taps pass straight through to host tab indicators; picking up the selected capsule and
 * dragging past touchSlop smoothly drags the liquid-glass droplet and switches tabs on drop.
 */
class FloatingTabGesture(
    private val tabs: ViewGroup,
    private val glass: GlassBackdropView
) : View(tabs.context) {
    private val motion: GlassBarMotion = glass.motion
    private val slop: Int = ViewConfiguration.get(context).scaledTouchSlop
    private val hysteresis: Float = 4f * resources.displayMetrics.density

    private var hapticsEnabled: Boolean = true
    private var selected: View? = null
    private var preview: View? = null
    private var downX: Float = 0f
    private var nativeDown: MotionEvent? = null
    private var dragging: Boolean = false
    private var closed: Boolean = false
    private val locSelf = IntArray(2)
    private val locTabs = IntArray(2)

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private fun tabsOffset(): FloatArray {
        getLocationOnScreen(locSelf)
        tabs.getLocationOnScreen(locTabs)
        return floatArrayOf((locSelf[0] - locTabs[0]).toFloat(), (locSelf[1] - locTabs[1]).toFloat())
    }

    fun setHapticsEnabled(enabled: Boolean) {
        hapticsEnabled = enabled
    }

    fun select(current: View?) {
        if (closed) return
        if (selected !== current && preview != null) cancel()
        selected = current
        if (current == null || current.visibility != VISIBLE || current.width <= 0) {
            if (!motion.isDragging()) motion.clearSelection()
            return
        }
        var first = Float.POSITIVE_INFINITY
        var last = Float.NEGATIVE_INFINITY
        for (i in 0 until tabs.childCount) {
            val child = tabs.getChildAt(i)
            if (!canSelect(child)) continue
            val c = center(child)
            if (c < first) first = c
            if (c > last) last = c
        }
        if (first <= last) motion.setSelectionTravelRange(first, last)
        val x = current.x - tabs.scrollX
        motion.setSelection(x, 0f, x + current.width, tabs.height.toFloat())
    }

    private fun canSelect(v: View?): Boolean {
        return v != null && v.visibility == VISIBLE && v.isEnabled && v.width > 0
            && findClickableDeep(v) != null
    }

    private fun center(v: View): Float = v.x - tabs.scrollX + v.width * 0.5f

    private fun nearest(x: Float): View? {
        var best: View? = null
        var bestDist = Float.MAX_VALUE
        for (i in 0 until tabs.childCount) {
            val child = tabs.getChildAt(i)
            if (!canSelect(child)) continue
            val d = abs(x - center(child))
            if (d < bestDist) {
                bestDist = d
                best = child
            }
        }
        return best
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (closed) return false
        val action = ev.actionMasked
        val off = tabsOffset()
        val x = ev.x + off[0]
        val y = ev.y + off[1]
        if (action == MotionEvent.ACTION_DOWN) {
            cancel()
            val sel = selected
            if (!tabs.isShown || tabs.alpha == 0f || sel == null) return false
            val target = nearest(x)
            if (target == null || abs(x - center(target)) > target.width * 0.5f) return false
            downX = x
            if (motion.hitSelection(x, y) && motion.beginDrag(x, ev.eventTime)) {
                preview = sel
            }
            motion.observeTouch(action, x, y)
            nativeDown = MotionEvent.obtain(ev)
            dispatchNative(ev)
            return true
        }
        if (nativeDown == null && !dragging) return true
        val sel = selected
        if (ev.pointerCount != 1 || action == MotionEvent.ACTION_CANCEL || !tabs.isShown
            || sel == null || sel.parent !== tabs || !canSelect(sel)
            || (preview != null && !motion.isDragging())
        ) {
            cancel()
            return true
        }
        if (!dragging && preview != null && action == MotionEvent.ACTION_MOVE && abs(x - downX) > slop) {
            dragging = true
            cancelNative()
            if (closed || !dragging) return true
        }
        if (dragging) {
            motion.moveDrag(x, ev.eventTime)
            val cx = motion.selectionCenterX()
            if (cx.isNaN()) return true
            val target = nearest(cx)
            val curPreview = preview
            if (action == MotionEvent.ACTION_UP) {
                drop(target)
            } else if (target != null && target !== curPreview && curPreview != null) {
                if (abs(cx - center(target)) + hysteresis < abs(cx - center(curPreview))) {
                    preview = target
                    tick()
                }
            }
        } else {
            if (action == MotionEvent.ACTION_UP) {
                nativeDown?.recycle()
                nativeDown = null
                preview = null
            }
            dispatchNative(ev)
            if (action == MotionEvent.ACTION_UP) motion.releaseDrag(false)
        }
        if (!closed) motion.observeTouch(action, x, y)
        return true
    }

    private fun drop(target: View?) {
        dragging = false
        preview = null
        if (target != null && target !== selected) {
            findClickableDeep(target)?.performClick()
            confirm()
            motion.releaseDrag(true)
        } else {
            motion.releaseDrag(target != null)
        }
    }

    private fun dispatchNative(ev: MotionEvent) {
        val off = tabsOffset()
        ev.offsetLocation(off[0], off[1])
        try {
            tabs.dispatchTouchEvent(ev)
        } finally {
            ev.offsetLocation(-off[0], -off[1])
        }
    }

    private fun cancelNative() {
        val down = nativeDown ?: return
        nativeDown = null
        try {
            down.action = MotionEvent.ACTION_CANCEL
            dispatchNative(down)
        } finally {
            down.recycle()
        }
    }

    private fun tick() {
        if (!hapticsEnabled) return
        try {
            performHapticFeedback(
                if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CLOCK_TICK
                else HapticFeedbackConstants.KEYBOARD_TAP
            )
        } catch (_: Throwable) {}
    }

    private fun confirm() {
        if (!hapticsEnabled) return
        try {
            performHapticFeedback(
                if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM
                else HapticFeedbackConstants.VIRTUAL_KEY
            )
        } catch (_: Throwable) {}
    }

    fun cancel() {
        preview = null
        dragging = false
        cancelNative()
        motion.cancelDrag()
    }

    override fun onWindowFocusChanged(focus: Boolean) {
        super.onWindowFocusChanged(focus)
        if (!focus) cancel()
    }

    override fun onDetachedFromWindow() {
        cancel()
        super.onDetachedFromWindow()
    }

    fun close() {
        closed = true
        cancel()
    }

    companion object {
        private fun findClickableDeep(v: View?): View? {
            if (v == null || v.visibility != VISIBLE || !v.isEnabled) return null
            if (v.isClickable) return v
            if (v is ViewGroup) {
                for (i in 0 until v.childCount) {
                    val r = findClickableDeep(v.getChildAt(i))
                    if (r != null) return r
                }
            }
            return null
        }
    }
}
