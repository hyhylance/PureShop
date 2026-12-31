package io.github.pureshop.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import io.github.pureshop.ui.glass.GlassBackdropView
import io.github.pureshop.ui.glass.GlassBarMotion
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Interactive preview card inside Bottom Bar Settings dialog (PureDuPan style).
 * Renders a real GlassBackdropView (AGSL refraction + blur + rim highlight on API 33+) over
 * colorful simulated product cards; tapping or dragging the selected capsule switches tabs live.
 */
class FloatingBarPreview(ctx: Context, initial: FloatingBarStyle) : FrameLayout(ctx) {
    private val density: Float = resources.displayMetrics.density
    private val previewHeight: Int = dp(104)
    private val sideRoom: Int = dp(10)
    private val visibleArea = Rect()
    private val sample: SampleFeed
    private val bar: FrameLayout
    private val tabs: LinearLayout
    private val glass: GlassBackdropView
    private val gesture: FloatingTabGesture

    private var style: FloatingBarStyle = initial
    private var pending: Boolean = false
    private var handlingTouch: Boolean = false
    private var selected: View? = null
    private val redraw = Runnable { renderStyle() }

    init {
        val tokens = UiStyle.tokens(ctx)
        background = GradientDrawable().apply {
            setColor(tokens.surfaceRaised)
            cornerRadius = 12f * density
            setStroke(max(1, dp(1)), tokens.divider)
        }
        clipChildren = false
        clipToPadding = false
        clipToOutline = true

        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, previewHeight
        ).apply {
            topMargin = dp(4)
            bottomMargin = dp(4)
        }

        sample = SampleFeed(ctx, tokens)
        addView(sample, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        bar = FrameLayout(ctx).apply {
            clipChildren = false
            clipToPadding = false
        }
        addView(
            bar,
            LayoutParams(
                LayoutParams.MATCH_PARENT,
                scaledDp(initial.heightDp),
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            )
        )

        tabs = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = false
            clipToPadding = false
        }
        bar.addView(tabs, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        addTab("首页", tokens)
        addTab("消息", tokens)
        addTab("购物车", tokens)
        addTab("我的", tokens)

        glass = GlassBackdropView(ctx, tabs)
        bar.addView(glass, 0, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        gesture = FloatingTabGesture(tabs, glass)
        gesture.setHapticsEnabled(initial.haptics)
        bar.addView(gesture, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        glass.setSource(sample)

        tabs.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> configureGlass() }
        selectTab(tabs.getChildAt(0))
    }

    private fun addTab(label: String, tokens: UiStyle.Tokens) {
        val tv = TextView(context).apply {
            text = label
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            includeFontPadding = false
            gravity = Gravity.CENTER
            isClickable = true
            setTextColor(tokens.textPrimary)
            setOnClickListener { selectTab(it) }
        }
        tabs.addView(tv, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
    }

    private fun selectTab(v: View?) {
        if (v == null) return
        selected = v
        val tokens = UiStyle.tokens(context)
        for (i in 0 until tabs.childCount) {
            val c = tabs.getChildAt(i)
            val sel = c === v
            c.isSelected = sel
            if (c is TextView) {
                c.setTextColor(if (sel) tokens.accent else tokens.textPrimary)
            }
        }
        gesture.select(v)
    }

    private fun configureGlass() {
        if (tabs.width <= 0 || tabs.height <= 0) return
        val tokens = UiStyle.tokens(context)
        glass.configure(tabs.width, tabs.height, style, tokens.night)
        val edge = 4f * density
        glass.motion.setSelectionViewport(-bar.left + edge, width - bar.left - edge)
        val lp = glass.layoutParams as LayoutParams
        val m = -glass.getHalo()
        if (lp.leftMargin != m) {
            lp.setMargins(m, m, m, m)
            glass.layoutParams = lp
        }
        gesture.select(selected)
    }

    fun update(next: FloatingBarStyle) {
        style = next
        gesture.setHapticsEnabled(next.haptics)
        if (pending) return
        pending = true
        postOnAnimation(redraw)
    }

    private fun renderStyle() {
        pending = false
        sizeBar()
        configureGlass()
    }

    private fun sizeBar() {
        if (width <= 0) return
        val targetW = max(1, width - 2 * sideRoom) * style.widthPct / 100
        val targetH = scaledDp(style.heightDp)
        val inset = FloatingBarStyle.capsuleInset(targetH.toFloat(), density, style.capsuleScale())
        val lifted = (targetH - 2f * inset) * GlassBarMotion.MAX_SCALE_Y
        val room = max(dp(8), ((lifted - targetH) * 0.5f).roundToInt() + dp(1))
        val travel = max(0, previewHeight - targetH - 2 * room)
        val gap = room + (travel * style.gapDp / FloatingBarStyle.Slider.GAP.max.toFloat()).roundToInt()
        val lp = bar.layoutParams as LayoutParams
        if (lp.width != targetW || lp.height != targetH || lp.bottomMargin != gap) {
            lp.width = targetW
            lp.height = targetH
            lp.bottomMargin = gap
            bar.layoutParams = lp
        }
    }

    fun updateViewport() {
        glass.setActive(bar.getLocalVisibleRect(visibleArea))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        sizeBar()
        configureGlass()
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        updateViewport()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        val handled = super.dispatchTouchEvent(ev)
        val act = ev.actionMasked
        if (act == MotionEvent.ACTION_DOWN && handled) {
            handlingTouch = true
            parent?.requestDisallowInterceptTouchEvent(true)
        } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
            if (handlingTouch) {
                handlingTouch = false
                parent?.requestDisallowInterceptTouchEvent(false)
            }
        }
        return handled
    }

    fun close() {
        removeCallbacks(redraw)
        gesture.close()
        glass.close()
    }

    private fun dp(v: Int): Int = (v * density).roundToInt()
    private fun scaledDp(v: Int): Int = (v * density * 0.78f).roundToInt()

    private class SampleFeed(ctx: Context, tokens: UiStyle.Tokens) : View(ctx) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val d: Float = resources.displayMetrics.density
        private val titleColor: Int = tokens.textMuted
        private val subColor: Int = tokens.divider

        init {
            setBackgroundColor(tokens.surfaceRaised)
        }

        override fun onDraw(canvas: Canvas) {
            val w = width
            val pad = 12f * d
            val gap = 8f * d
            val cardW = (w - pad * 2f - gap * 2f) / 3f
            val swatches = intArrayOf(0xFFFFA726.toInt(), 0xFF42A5F5.toInt(), 0xFF26A69A.toInt())
            val accents = intArrayOf(0xFFFFE082.toInt(), 0xFFBBDEFB.toInt(), 0xFFB2DFDB.toInt())
            for (row in 0 until 2) {
                val y = 8f * d + row * 50f * d
                for (col in 0 until 3) {
                    val x = pad + col * (cardW + gap)
                    paint.color = if (row == 0) swatches[col] else accents[col]
                    canvas.drawRoundRect(x, y, x + cardW, y + 28f * d, 7f * d, 7f * d, paint)
                    paint.color = titleColor
                    canvas.drawRoundRect(x, y + 32f * d, x + cardW * 0.78f, y + 38f * d, 3f * d, 3f * d, paint)
                    paint.color = subColor
                    canvas.drawRoundRect(x, y + 41f * d, x + cardW * 0.52f, y + 46f * d, 3f * d, 3f * d, paint)
                }
            }
        }
    }
}
