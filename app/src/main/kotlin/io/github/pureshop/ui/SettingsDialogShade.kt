package io.github.pureshop.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.view.View
import android.view.Window
import android.view.WindowManager
import kotlin.math.roundToInt

/**
 * Smoothly dims the parent dialog card when a nested sub-dialog opens (PureDuPan style).
 */
object SettingsDialogShade {
    private const val DURATION_MS = 280L
    private const val DIM_STRENGTH = 0.48f
    private val shades = HashMap<View, Shade>()

    @JvmStatic
    fun disposeForReload() {
        for (s in ArrayList(shades.values)) {
            s.dispose()
        }
        shades.clear()
    }

    @JvmStatic
    fun bind(parent: Window?, child: Window?) {
        if (parent == null || child == null || parent === child) return
        val targetAlpha = (child.attributes.dimAmount * DIM_STRENGTH * 255f).roundToInt().coerceIn(0, 255)
        child.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        child.decorView.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            private var shade: Shade? = null

            override fun onViewAttachedToWindow(view: View) {
                val root = parent.decorView
                shade = shades.getOrPut(root) { Shade(root) }
                shade?.coverWith(view, targetAlpha)
            }

            override fun onViewDetachedFromWindow(view: View) {
                shade?.uncover(view)
                view.removeOnAttachStateChangeListener(this)
            }
        })
    }

    private class Shade(private val root: View) :
        View.OnAttachStateChangeListener, View.OnLayoutChangeListener {

        private val drawable: InsetDrawable
        private var child: View? = null
        private var dimAlpha: Int = 0
        private var requestedAlpha: Int? = null
        private var animator: ValueAnimator? = null

        init {
            val tokens = UiStyle.tokens(root.context)
            val shape = GradientDrawable().apply {
                setColor(Color.BLACK)
                cornerRadius = tokens.cardCornerPx
            }
            drawable = InsetDrawable(shape, tokens.dialogInsetPx).apply {
                alpha = 0
            }
            updateBounds()
            root.overlay.add(drawable)
            root.addOnAttachStateChangeListener(this)
            root.addOnLayoutChangeListener(this)
        }

        fun coverWith(view: View, targetAlpha: Int) {
            stopAnimation()
            child?.removeOnLayoutChangeListener(this)
            child = view
            dimAlpha = targetAlpha
            requestedAlpha = null
            view.addOnLayoutChangeListener(this)
            updateBounds()
        }

        fun uncover(view: View) {
            if (child !== view) return
            view.removeOnLayoutChangeListener(this)
            child = null
            fadeTo(0, removeWhenDone = true)
        }

        private fun updateBounds() {
            drawable.setBounds(0, 0, root.width, root.height)
            val c = child
            if (c != null && c.width > 0 && c.height > 0) {
                val alpha = if (c.width == root.width && c.height == root.height) 0 else dimAlpha
                if (requestedAlpha == null || requestedAlpha != alpha) {
                    requestedAlpha = alpha
                    fadeTo(alpha, removeWhenDone = false)
                }
            }
        }

        private fun fadeTo(alpha: Int, removeWhenDone: Boolean) {
            stopAnimation()
            if (!root.isAttachedToWindow) {
                remove()
                return
            }
            if (drawable.alpha == alpha) {
                if (removeWhenDone) remove()
                return
            }
            animator = ValueAnimator.ofInt(drawable.alpha, alpha).apply {
                duration = DURATION_MS
                addUpdateListener { v -> drawable.alpha = v.animatedValue as Int }
                if (removeWhenDone) {
                    addListener(object : AnimatorListenerAdapter() {
                        override fun onAnimationEnd(animation: Animator) {
                            remove()
                        }
                    })
                }
                start()
            }
        }

        private fun stopAnimation() {
            animator?.let {
                it.removeAllUpdateListeners()
                it.removeAllListeners()
                it.cancel()
            }
            animator = null
        }

        fun dispose() {
            remove()
        }

        private fun remove() {
            stopAnimation()
            child?.removeOnLayoutChangeListener(this)
            child = null
            root.overlay.remove(drawable)
            root.removeOnAttachStateChangeListener(this)
            root.removeOnLayoutChangeListener(this)
            if (shades[root] === this) shades.remove(root)
        }

        override fun onViewAttachedToWindow(v: View) {}
        override fun onViewDetachedFromWindow(v: View) { remove() }
        override fun onLayoutChange(
            v: View, l: Int, t: Int, r: Int, b: Int,
            ol: Int, ot: Int, or: Int, ob: Int
        ) {
            updateBounds()
        }
    }
}
