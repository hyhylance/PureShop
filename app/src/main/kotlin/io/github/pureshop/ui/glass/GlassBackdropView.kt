package io.github.pureshop.ui.glass

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Build
import android.view.Choreographer
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import io.github.pureshop.ui.FloatingBarStyle
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Draw-only liquid-glass backdrop view. Uses GlassRenderer (AGSL RuntimeShader + RenderEffect)
 * on Android 13+, gracefully falling back to a tinted translucent pill on older devices or
 * software canvases.
 */
class GlassBackdropView(ctx: Context, private val nativeTabs: ViewGroup) : View(ctx) {
    private val density: Float = resources.displayMetrics.density

    @JvmField
    val motion: GlassBarMotion = GlassBarMotion(density)

    private val renderer: GlassRenderer? = if (Build.VERSION.SDK_INT >= 33) GlassRenderer() else null
    private var tilt: GlassTilt? = null
    private val fallbackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimFallback = Paint(Paint.ANTI_ALIAS_FLAG)
    private val loc = IntArray(2)

    private var source: View? = null
    private var matW = 0
    private var matH = 0
    private var haloPx = 0
    private var style: FloatingBarStyle = FloatingBarStyle.defaults()
    private var night = false
    private var active = true
    private var focusLost = false
    private var renderingActive = false
    private var closed = false
    private var durationScale = 1f
    private var frameScheduled = false
    private var lastFrameNs = 0L
    private var observer: ViewTreeObserver? = null

    private val frameCb: Choreographer.FrameCallback
    private val preDraw: ViewTreeObserver.OnPreDrawListener

    init {
        rimFallback.style = Paint.Style.STROKE
        rimFallback.strokeWidth = max(1f, density)
        frameCb = Choreographer.FrameCallback { timeNs ->
            frameScheduled = false
            if (renderingActive && motion.running() && durationScale > 0f) {
                val dt = if (lastFrameNs == 0L) {
                    0f
                } else {
                    max(0f, min(0.064f, (timeNs - lastFrameNs) / 1e9f / durationScale))
                }
                lastFrameNs = timeNs
                motion.advance(dt)
            } else {
                lastFrameNs = 0L
            }
        }
        preDraw = ViewTreeObserver.OnPreDrawListener {
            if (renderingActive && Build.VERSION.SDK_INT >= 33 && renderer != null && isHardwareAccelerated &&
                (source == null || (source!!.isAttachedToWindow && source!!.isShown)) &&
                (parent !is View || (parent as View).alpha != 0f)
            ) {
                nativeTabs.getLocationOnScreen(loc)
                if (renderer.prepare(source, loc[0], loc[1])) {
                    invalidate()
                }
            }
            true
        }
        isClickable = false
        isLongClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        if (Build.VERSION.SDK_INT >= 26) importantForAutofill = IMPORTANT_FOR_AUTOFILL_NO
        setWillNotDraw(false)
        motion.setActive(false)
        motion.onChanged = Runnable { onMotionChanged() }
    }

    fun getHalo(): Int = haloPx

    override fun dispatchTouchEvent(event: MotionEvent?): Boolean = false

    fun setSource(page: View?) {
        var resolved = page
        if (resolved != null) {
            var p = parent
            while (p is View) {
                if (p === resolved) {
                    resolved = null
                    break
                }
                p = p.parent
            }
            if (resolved === this) resolved = null
        }
        if (closed || source === resolved) return
        source = resolved
        if (Build.VERSION.SDK_INT >= 33) renderer?.clearSource()
        invalidate()
    }

    fun configure(w: Int, h: Int, next: FloatingBarStyle, isNight: Boolean) {
        if (closed) return
        var scale = 1f
        if (!ValueAnimator.areAnimatorsEnabled()) {
            scale = 0f
        } else if (Build.VERSION.SDK_INT >= 33) {
            try {
                scale = ValueAnimator.getDurationScale()
            } catch (_: Throwable) {
            }
        }
        val nextHalo = computeHalo(w, h, next)
        if (matW == w && matH == h && style == next && night == isNight &&
            haloPx == nextHalo && durationScale == scale
        ) return
        matW = w
        matH = h
        style = next
        night = isNight
        haloPx = nextHalo
        durationScale = scale
        if (Build.VERSION.SDK_INT >= 33) renderer?.configure(w, h, density, next, isNight, haloPx)
        motion.configure(w, h, next.press, scale > 0f, next.dragStrength(), next.capsuleScale(), next.clickSpeed())
        updateActive()
        invalidate()
    }

    private fun computeHalo(w: Int, h: Int, s: FloatingBarStyle): Int {
        var maxTab = 0f
        for (i in 0 until nativeTabs.childCount) {
            val c = nativeTabs.getChildAt(i)
            if (c.visibility == VISIBLE) maxTab = max(maxTab, c.width.toFloat())
        }
        val defX = maxTab * (GlassBarMotion.MAX_SCALE_X - 1f) * 0.5f
        val defY = h * (GlassBarMotion.MAX_SCALE_Y - 1f) * 0.5f
        val motionExt = max(defX, defY) + GlassBarMotion.SELECTION_OVERSHOOT_DP * density
        if (renderer == null) return ceil((motionExt + 6f * density).toDouble()).toInt()
        val blurSup = if (s.hasBlur()) ceil((3f * (0.57735f * s.blurRadiusDp() * density + 0.5f)).toDouble()).toFloat() else 0f
        val shadowSup = if (s.hasShadow()) ceil((3f * (0.57735f * 20f * density + 0.5f)).toDouble()).toFloat() + 4f * density else 0f
        val refr = if (s.hasRefraction()) (32f + 9.8f) * s.refractionScale() * density else 0f
        return ceil((max(motionExt + max(refr + blurSup, shadowSup), blurSup + refr) + 4f * density).toDouble()).toInt()
    }

    fun setActive(v: Boolean) {
        if (closed || active == v) return
        active = v
        updateActive()
    }

    private fun onMotionChanged() {
        if (closed) return
        if (Build.VERSION.SDK_INT >= 33) renderer?.updateMotion(motion)
        invalidate()
        if (!renderingActive || !motion.running()) {
            stopFrames()
        } else if (!frameScheduled) {
            frameScheduled = true
            Choreographer.getInstance().postFrameCallback(frameCb)
        }
    }

    private fun stopFrames() {
        if (frameScheduled) {
            Choreographer.getInstance().removeFrameCallback(frameCb)
            frameScheduled = false
        }
        lastFrameNs = 0L
    }

    private fun updateActive() {
        if (closed) return
        val vis = isAttachedToWindow && isShown && windowVisibility == VISIBLE && matW > 0 && matH > 0
        val enabled = active && vis && !focusLost
        if (enabled && observer == null && renderer != null) {
            observer = viewTreeObserver
            observer?.addOnPreDrawListener(preDraw)
        } else if (!enabled && observer != null) {
            if (observer!!.isAlive) observer!!.removeOnPreDrawListener(preDraw)
            observer = null
        }
        if (enabled != renderingActive) {
            renderingActive = enabled
            if (enabled) {
                if (Build.VERSION.SDK_INT >= 33) renderer?.invalidateMaterials()
            } else {
                stopFrames()
            }
            motion.setActive(enabled)
            invalidate()
        }
        val trackTilt = enabled && Build.VERSION.SDK_INT >= 33 && renderer != null && !renderer.isBroken() &&
            isHardwareAccelerated && hasWindowFocus() && style.tracksLight()
        if (trackTilt && tilt == null) {
            tilt = GlassTilt(
                context,
                { display?.rotation ?: 0 },
                { angle ->
                    if (Build.VERSION.SDK_INT >= 33 && renderer != null) {
                        renderer.setLightAngle(angle)
                        invalidate()
                    }
                },
            )
        }
        tilt?.setActive(trackTilt)
        if (!trackTilt && Build.VERSION.SDK_INT >= 33) renderer?.setLightAngle(GlassTilt.REST_ANGLE)
    }

    override fun onDraw(canvas: Canvas) {
        if (closed || matW <= 0 || matH <= 0) return
        val save = canvas.save()
        try {
            canvas.translate(nativeTabs.x - x, nativeTabs.y - y)
            val drawn = Build.VERSION.SDK_INT >= 33 && renderer != null && renderer.draw(canvas)
            if (!drawn) {
                drawTranslucentFallback(canvas)
            }
        } finally {
            canvas.restoreToCount(save)
        }
    }

    private fun drawTranslucentFallback(canvas: Canvas) {
        val w = matW.toFloat()
        val h = matH.toFloat()
        val r = min(w, h) * 0.5f
        val pos = max(0f, min(1f, style.surfaceOpacity())) * 2f
        val mid = 0xD9
        val alpha = (if (pos <= 1f) mid * pos else mid + (255 - mid) * (pos - 1f)).roundToInt()
        val rgb = if (night) 0x262628 else 0xF2F2F7
        fallbackPaint.color = (alpha shl 24) or rgb
        canvas.drawRoundRect(0f, 0f, w, h, r, r, fallbackPaint)
        rimFallback.color = if (night) 0x33FFFFFF else 0x88FFFFFF.toInt()
        canvas.drawRoundRect(0.5f, 0.5f, w - 0.5f, h - 0.5f, r, r, rimFallback)
        if (motion.selectionVisible()) {
            val sr = min(motion.selectionRect.width(), motion.selectionRect.height()) * 0.5f
            fallbackPaint.color = if (night) 0x24FFFFFF else 0x1A000000
            val s = canvas.save()
            canvas.scale(motion.scaleX(), motion.scaleY(), motion.selectionRect.centerX(), motion.selectionRect.centerY())
            canvas.drawRoundRect(motion.selectionRect, sr, sr, fallbackPaint)
            canvas.restoreToCount(s)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        updateActive()
    }

    override fun onVisibilityChanged(v: View, vis: Int) {
        super.onVisibilityChanged(v, vis)
        updateActive()
    }

    override fun onWindowVisibilityChanged(vis: Int) {
        super.onWindowVisibilityChanged(vis)
        updateActive()
    }

    override fun onWindowFocusChanged(focus: Boolean) {
        super.onWindowFocusChanged(focus)
        focusLost = !focus
        updateActive()
    }

    override fun onDetachedFromWindow() {
        if (!closed) {
            stopRendering()
            focusLost = false
            motion.setActive(false)
            tilt?.setActive(false)
            if (Build.VERSION.SDK_INT >= 33) renderer?.release()
        }
        super.onDetachedFromWindow()
    }

    private fun stopRendering() {
        renderingActive = false
        observer?.let {
            if (it.isAlive) it.removeOnPreDrawListener(preDraw)
        }
        observer = null
        stopFrames()
    }

    fun close() {
        if (closed) return
        closed = true
        stopRendering()
        tilt?.setActive(false)
        tilt = null
        motion.close()
        if (Build.VERSION.SDK_INT >= 33) renderer?.release()
        source = null
        invalidate()
    }
}
