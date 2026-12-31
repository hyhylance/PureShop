package io.github.pureshop.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.Checkable
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Self-drawn Material 3 / iOS-style capsule toggle switch.
 * Completely independent of host app themes (fixes JD's 720dpi Switch showing tiny "开启/关闭" text).
 */
class PureToggleView(ctx: Context) : View(ctx), Checkable {
    fun interface OnCheckedChangeListener {
        fun onCheckedChanged(view: PureToggleView, isChecked: Boolean)
    }

    private val density: Float = ctx.resources.displayMetrics.density
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = max(1f, 0.8f * density)
    }
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x28000000
    }
    private val trackRect = RectF()

    private var colorTrackOn: Int = 0xFF4C87F7.toInt()
    private var colorTrackOff: Int = 0x33000000
    private var colorStrokeOff: Int = 0x22000000
    private var colorThumbOn: Int = Color.WHITE
    private var colorThumbOff: Int = Color.WHITE

    private var checked: Boolean = false
    private var progress: Float = 0f // 0 = off, 1 = on
    private var animator: ValueAnimator? = null
    private var listener: OnCheckedChangeListener? = null

    init {
        isClickable = true
        isFocusable = true
        setOnClickListener {
            if (isEnabled) toggle()
        }
    }

    fun applyTokens(tokens: UiStyle.Tokens) {
        colorTrackOn = tokens.accent
        colorTrackOff = if (tokens.night) 0x45FFFFFF else 0x2E000000
        colorStrokeOff = if (tokens.night) 0x33FFFFFF else 0x1A000000
        colorThumbOn = Color.WHITE
        colorThumbOff = if (tokens.night) 0xFFEAECEF.toInt() else Color.WHITE
        invalidate()
    }

    fun setOnCheckedChangeListener(l: OnCheckedChangeListener?) {
        listener = l
    }

    override fun isChecked(): Boolean = checked

    override fun toggle() {
        isChecked = !checked
    }

    override fun setChecked(newChecked: Boolean) {
        setCheckedInternal(newChecked, animate = true, notify = true)
    }

    fun setCheckedSilent(newChecked: Boolean) {
        setCheckedInternal(newChecked, animate = false, notify = false)
    }

    private fun setCheckedInternal(newChecked: Boolean, animate: Boolean, notify: Boolean) {
        val changed = checked != newChecked
        checked = newChecked
        val target = if (newChecked) 1f else 0f
        animator?.cancel()
        animator = null
        if (animate && isAttachedToWindow) {
            animator = ValueAnimator.ofFloat(progress, target).apply {
                duration = 190
                interpolator = DecelerateInterpolator(1.6f)
                addUpdateListener { a ->
                    progress = a.animatedValue as Float
                    invalidate()
                }
                start()
            }
        } else {
            progress = target
            invalidate()
        }
        if (changed && notify) {
            listener?.onCheckedChanged(this, newChecked)
        }
    }

    override fun setEnabled(enabled: Boolean) {
        super.setEnabled(enabled)
        alpha = if (enabled) 1f else 0.45f
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = (46f * density).roundToInt()
        val h = (28f * density).roundToInt()
        setMeasuredDimension(resolveSize(w, widthMeasureSpec), resolveSize(h, heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val trackH = min(h - 2f * density, 26f * density)
        val trackW = min(w, 46f * density)
        val left = (w - trackW) * 0.5f
        val top = (h - trackH) * 0.5f
        val r = trackH * 0.5f
        trackRect.set(left, top, left + trackW, top + trackH)

        trackPaint.color = blendColor(colorTrackOff, colorTrackOn, progress)
        canvas.drawRoundRect(trackRect, r, r, trackPaint)

        if (progress < 0.99f) {
            strokePaint.color = blendColor(colorStrokeOff, Color.TRANSPARENT, progress)
            canvas.drawRoundRect(trackRect, r, r, strokePaint)
        }

        val pad = 3f * density
        val thumbR = r - pad
        val cx = left + pad + thumbR + (trackW - (pad + thumbR) * 2f) * progress
        val cy = top + r

        canvas.drawCircle(cx, cy + 1.1f * density, thumbR + 0.2f * density, shadowPaint)
        thumbPaint.color = blendColor(colorThumbOff, colorThumbOn, progress)
        canvas.drawCircle(cx, cy, thumbR, thumbPaint)
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animator = null
        super.onDetachedFromWindow()
    }

    companion object {
        private fun blendColor(c0: Int, c1: Int, t: Float): Int {
            val k = t.coerceIn(0f, 1f)
            val a = (Color.alpha(c0) + (Color.alpha(c1) - Color.alpha(c0)) * k).roundToInt()
            val r = (Color.red(c0) + (Color.red(c1) - Color.red(c0)) * k).roundToInt()
            val g = (Color.green(c0) + (Color.green(c1) - Color.green(c0)) * k).roundToInt()
            val b = (Color.blue(c0) + (Color.blue(c1) - Color.blue(c0)) * k).roundToInt()
            return Color.argb(a, r, g, b)
        }
    }
}
