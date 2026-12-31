package io.github.pureshop.ui

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator
import android.widget.Button
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import io.github.pureshop.core.PrefsStore
import io.github.pureshop.core.State
import java.util.WeakHashMap
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * PureDuPan-inspired visual design tokens, vector icons, animations, and optional liquid-glass
 * dialog window styling (API 31+ cross-window blur + translucent luminous card border).
 */
object UiStyle {
    private const val CARD_CORNER_DP = 22f
    private const val CARD_INSET_DP = 14f

    enum class ActionIcon {
        SETTINGS,
        DELETE,
        REFRESH,
        RESET,
        EXPORT,
        IMAGE,
        COIN,
        INFO,
        SHIELD
    }

    class Tokens internal constructor(
        @JvmField val dialogInsetPx: Int,
        @JvmField val cardCornerPx: Float,
        @JvmField val night: Boolean,
        @JvmField val surface: Int,
        @JvmField val surfaceAlt: Int,
        @JvmField val surfaceRaised: Int,
        @JvmField val textPrimary: Int,
        @JvmField val textSecondary: Int,
        @JvmField val textMuted: Int,
        @JvmField val divider: Int,
        @JvmField val accent: Int,
        @JvmField val accentSoft: Int,
        @JvmField val accentTrackOn: Int,
        @JvmField val accentTrackOff: Int,
        @JvmField val accentThumbOff: Int,
        @JvmField val danger: Int,
        @JvmField val warning: Int,
        @JvmField val success: Int,
        @JvmField val inputFill: Int,
        @JvmField val inputStroke: Int,
        @JvmField val glassSurface: Int,
        @JvmField val glassStroke: Int
    )

    private val valueAnimators = WeakHashMap<ValueAnimator, Boolean>()
    private val animatedViews = WeakHashMap<View, Boolean>()

    @JvmStatic
    fun isNight(ctx: Context): Boolean {
        val mode = PrefsStore.getString(ctx, State.KEY_THEME_MODE, "system")
        if ("dark" == mode) return true
        if ("light" == mode) return false
        val mask = ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        return mask == Configuration.UI_MODE_NIGHT_YES
    }

    @JvmStatic
    fun tokens(ctx: Context): Tokens {
        val d = ctx.resources.displayMetrics.density
        val inset = (CARD_INSET_DP * d).roundToInt()
        val corner = CARD_CORNER_DP * d
        if (isNight(ctx)) {
            return Tokens(
                inset, corner, true,
                0xFF17181B.toInt(), 0xFF1D1F23.toInt(), 0xFF22252A.toInt(),
                0xFFECEDF0.toInt(), 0xB8ECEDF0.toInt(), 0x80ECEDF0.toInt(),
                0x1FFFFFFF, 0xFF7FB0FF.toInt(), 0x332D5BB3,
                0x807FB0FF.toInt(), 0x55FFFFFF, 0xFFD8DBE1.toInt(),
                0xFFFF6B6F.toInt(), 0xFFF2B06B.toInt(), 0xFF4FC38B.toInt(),
                0xFF1D1F23.toInt(), 0x557FB0FF,
                0xC81A1C21.toInt(), 0x45FFFFFF
            )
        }
        return Tokens(
            inset, corner, false,
            0xFFF5F6F8.toInt(), 0xFFF4F6FA.toInt(), 0xFFFAFBFD.toInt(),
            0xFF14171C.toInt(), 0xB3161A22.toInt(), 0x73161A22,
            0x14000000, 0xFF4C87F7.toInt(), 0xFFEAF2FF.toInt(),
            0x704C87F7, 0x33000000, 0xFFFAFAFA.toInt(),
            0xFFD53F43.toInt(), 0xFFE08A3C.toInt(), 0xFF2E9E6B.toInt(),
            0xFFF7F9FC.toInt(), 0x334C87F7,
            0xD6F7F8FC.toInt(), 0xA8FFFFFF.toInt()
        )
    }

    @JvmStatic
    fun dialogTheme(ctx: Context): Int {
        return if (isNight(ctx)) {
            android.R.style.Theme_DeviceDefault_Dialog_Alert
        } else {
            android.R.style.Theme_DeviceDefault_Light_Dialog_Alert
        }
    }

    @JvmStatic
    fun isDialogGlassEnabled(ctx: Context): Boolean {
        return PrefsStore.getBool(ctx, State.KEY_DIALOG_GLASS, true)
    }

    @JvmStatic
    fun applyDialogCard(window: Window?, tokens: Tokens) {
        if (window == null) return
        val ctx = window.context
        val d = ctx.resources.displayMetrics.density
        val useGlass = isDialogGlassEnabled(ctx)
        var blurSupported = false
        if (useGlass && Build.VERSION.SDK_INT >= 31) {
            try {
                val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
                blurSupported = wm != null && wm.isCrossWindowBlurEnabled
            } catch (_: Throwable) {
            }
        }
        val bg = GradientDrawable()
        bg.cornerRadius = tokens.cardCornerPx
        if (useGlass) {
            bg.setColor(
                if (blurSupported) tokens.glassSurface
                else withAlpha(tokens.surface, if (tokens.night) 236 else 242)
            )
            bg.setStroke(max(1, (1.1f * d).roundToInt()), tokens.glassStroke)
            if (Build.VERSION.SDK_INT >= 31 && blurSupported) {
                try {
                    window.setBackgroundBlurRadius((34 * d).roundToInt())
                    window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                    val attrs = window.attributes
                    attrs.blurBehindRadius = (18 * d).roundToInt()
                    window.attributes = attrs
                } catch (_: Throwable) {
                }
            }
        } else {
            bg.setColor(tokens.surface)
            if (Build.VERSION.SDK_INT >= 31) {
                try {
                    window.setBackgroundBlurRadius(0)
                    window.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                } catch (_: Throwable) {
                }
            }
        }
        window.setBackgroundDrawable(InsetDrawable(bg, tokens.dialogInsetPx))
    }

    @JvmStatic
    fun withAlpha(color: Int, alpha: Int): Int {
        return Color.argb(
            alpha.coerceIn(0, 255),
            Color.red(color),
            Color.green(color),
            Color.blue(color)
        )
    }

    @JvmStatic
    fun dp(ctx: Context, value: Float): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, value, ctx.resources.displayMetrics
        ).roundToInt()
    }

    @JvmStatic
    fun paintStatusBadge(view: TextView, density: Float, tokens: Tokens, enabled: Boolean) {
        view.textSize = 12f
        view.typeface = Typeface.DEFAULT_BOLD
        view.includeFontPadding = false
        view.minHeight = (28 * density).roundToInt()
        view.gravity = Gravity.CENTER
        view.setTextColor(if (enabled) tokens.textPrimary else tokens.textMuted)
        val hp = (10 * density).roundToInt()
        val vp = (4 * density).roundToInt()
        view.setPadding(hp, vp, hp, vp)
        val bg = GradientDrawable()
        bg.cornerRadius = 14f * density
        bg.setColor(if (enabled) tokens.surfaceAlt else tokens.surfaceRaised)
        bg.setStroke(max(1, density.roundToInt()), tokens.divider)
        view.background = bg
    }

    @JvmStatic
    fun paintActionButton(btn: Button, density: Float, tokens: Tokens, enabled: Boolean) {
        btn.textSize = 13f
        btn.isAllCaps = false
        btn.setTextColor(if (enabled) tokens.accent else tokens.textMuted)
        val hp = (10 * density).roundToInt()
        val vp = (4 * density).roundToInt()
        btn.setPadding(hp, vp, hp, vp)
        btn.minWidth = 0
        btn.minHeight = 0
        btn.minimumWidth = 0
        btn.minimumHeight = 0
        btn.setBackgroundColor(Color.TRANSPARENT)
    }

    @JvmStatic
    fun paintIconButton(
        btn: ImageButton,
        density: Float,
        tokens: Tokens,
        icon: ActionIcon,
        enabled: Boolean,
        desc: String?
    ) {
        val size = (42 * density).roundToInt()
        val pad = (10 * density).roundToInt()
        btn.contentDescription = desc
        if (Build.VERSION.SDK_INT >= 26) btn.tooltipText = desc
        btn.isEnabled = enabled
        btn.alpha = if (enabled) 1f else 0.42f
        btn.setImageDrawable(MaterialActionDrawable(icon, if (enabled) tokens.accent else tokens.textMuted, density))
        btn.setBackgroundColor(Color.TRANSPARENT)
        btn.scaleType = ImageView.ScaleType.FIT_CENTER
        btn.adjustViewBounds = false
        btn.setPadding(pad, pad, pad, pad)
        btn.minimumWidth = size
        btn.minimumHeight = size
    }

    @JvmStatic
    fun animateDialogEntry(root: View, density: Float) {
        root.alpha = 0f
        root.translationY = 10f * density
        animatedViews[root] = true
        root.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(220)
            .setInterpolator(DecelerateInterpolator(1.2f))
            .start()
    }

    @JvmStatic
    fun animateBrandTagShimmer(view: View) {
        view.alpha = 0f
        animatedViews[view] = true
        view.animate()
            .alpha(1f)
            .setStartDelay(280)
            .setDuration(420)
            .setInterpolator(DecelerateInterpolator())
            .start()
    }

    @JvmStatic
    fun animateSwitchPulse(row: View, tokens: Tokens) {
        val anim = ValueAnimator.ofArgb(Color.TRANSPARENT, tokens.accentSoft, Color.TRANSPARENT)
        anim.duration = 360
        anim.interpolator = DecelerateInterpolator(1.5f)
        anim.addUpdateListener { v -> row.setBackgroundColor(v.animatedValue as Int) }
        valueAnimators[anim] = true
        anim.start()
    }

    @JvmStatic
    fun animateActionPress(view: View) {
        view.animate().cancel()
        view.scaleX = 0.84f
        view.scaleY = 0.84f
        animatedViews[view] = true
        view.animate()
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(180)
            .setInterpolator(OvershootInterpolator(3.0f))
            .start()
    }

    @JvmStatic
    fun animateListItemsStagger(items: List<View>?, density: Float) {
        if (items.isNullOrEmpty()) return
        val interp = PathInterpolator(0.2f, 0f, 0f, 1f)
        for (i in items.indices) {
            val v = items[i]
            v.alpha = 0f
            v.translationY = 8f * density
            animatedViews[v] = true
            v.animate()
                .alpha(1f)
                .translationY(0f)
                .setStartDelay(28L + i * 26L)
                .setDuration(180)
                .setInterpolator(interp)
                .start()
        }
    }

    @JvmStatic
    fun cancelAnimations() {
        val anims = ArrayList(valueAnimators.keys)
        for (a in anims) {
            if (a != null) {
                a.removeAllUpdateListeners()
                a.removeAllListeners()
                a.cancel()
            }
        }
        valueAnimators.clear()
        val views = ArrayList(animatedViews.keys)
        for (v in views) {
            v?.animate()?.withStartAction(null)?.withEndAction(null)
                ?.setListener(null)?.setUpdateListener(null)?.cancel()
        }
        animatedViews.clear()
    }

    class MaterialActionDrawable(
        private val icon: ActionIcon,
        private val color: Int,
        density: Float
    ) : Drawable() {
        private val sizePx: Int = max(24, (22f * density).roundToInt())
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val cogPath: Path = createCogPath()
        private val arcBounds = RectF(4.7f, 4.7f, 19.3f, 19.3f)

        private fun stroke(w: Float) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = w
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeJoin = Paint.Join.ROUND
        }

        override fun draw(canvas: Canvas) {
            val w = if (bounds.width() > 0) bounds.width() else intrinsicWidth
            val h = if (bounds.height() > 0) bounds.height() else intrinsicHeight
            val scale = min(w, h) / 24f
            val dx = bounds.left + (w - 24f * scale) / 2f
            val dy = bounds.top + (h - 24f * scale) / 2f

            canvas.save()
            canvas.translate(dx, dy)
            canvas.scale(scale, scale)
            paint.color = color
            when (icon) {
                ActionIcon.SETTINGS -> {
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = 2f
                    paint.strokeCap = Paint.Cap.SQUARE
                    paint.strokeJoin = Paint.Join.MITER
                    canvas.save()
                    canvas.scale(0.9f, 0.9f, 12f, 12f)
                    canvas.drawPath(cogPath, paint)
                    canvas.drawCircle(12f, 12f, 4f, paint)
                    canvas.restore()
                }
                ActionIcon.DELETE -> {
                    stroke(1.9f)
                    canvas.drawLine(4.8f, 6f, 19.2f, 6f, paint)
                    canvas.drawLine(9f, 3.9f, 15f, 3.9f, paint)
                    canvas.drawLine(7f, 8f, 7f, 19f, paint)
                    canvas.drawLine(17f, 8f, 17f, 19f, paint)
                    canvas.drawLine(7f, 19f, 17f, 19f, paint)
                    canvas.drawLine(10f, 9.6f, 10f, 17f, paint)
                    canvas.drawLine(14f, 9.6f, 14f, 17f, paint)
                }
                ActionIcon.REFRESH -> {
                    stroke(1.9f)
                    canvas.drawArc(arcBounds, 35f, 292f, false, paint)
                    val arrow = Path().apply {
                        moveTo(18.2f, 4.2f)
                        lineTo(19.7f, 8.6f)
                        lineTo(15.1f, 8.2f)
                    }
                    canvas.drawPath(arrow, paint)
                }
                ActionIcon.RESET -> {
                    canvas.save()
                    canvas.scale(-1f, 1f, 12f, 12f)
                    stroke(1.9f)
                    canvas.drawArc(arcBounds, 35f, 292f, false, paint)
                    val ar = Path().apply {
                        moveTo(18.2f, 4.2f)
                        lineTo(19.7f, 8.6f)
                        lineTo(15.1f, 8.2f)
                    }
                    canvas.drawPath(ar, paint)
                    canvas.restore()
                }
                ActionIcon.EXPORT -> {
                    stroke(1.9f)
                    canvas.drawLine(12f, 3.9f, 12f, 14.5f, paint)
                    canvas.drawLine(7.5f, 10f, 12f, 14.5f, paint)
                    canvas.drawLine(16.5f, 10f, 12f, 14.5f, paint)
                    canvas.drawLine(4.8f, 15f, 4.8f, 19f, paint)
                    canvas.drawLine(4.8f, 19f, 19.2f, 19f, paint)
                    canvas.drawLine(19.2f, 19f, 19.2f, 15f, paint)
                }
                ActionIcon.IMAGE -> {
                    stroke(1.9f)
                    canvas.drawRoundRect(RectF(3f, 4f, 21f, 20f), 2f, 2f, paint)
                    canvas.drawCircle(8f, 9f, 1.4f, paint)
                    val p = Path().apply {
                        moveTo(4f, 18f)
                        lineTo(10f, 12f)
                        lineTo(14f, 16f)
                        lineTo(17f, 13f)
                        lineTo(20f, 16f)
                    }
                    canvas.drawPath(p, paint)
                }
                ActionIcon.COIN -> {
                    stroke(1.9f)
                    canvas.drawCircle(12f, 12f, 8.5f, paint)
                    canvas.drawRect(RectF(9.3f, 9.3f, 14.7f, 14.7f), paint)
                }
                ActionIcon.SHIELD -> {
                    stroke(1.9f)
                    val sh = Path().apply {
                        moveTo(12f, 3f)
                        lineTo(19f, 6f)
                        lineTo(19f, 12f)
                        quadTo(19f, 17.5f, 12f, 21f)
                        quadTo(5f, 17.5f, 5f, 12f)
                        lineTo(5f, 6f)
                        close()
                    }
                    canvas.drawPath(sh, paint)
                }
                ActionIcon.INFO -> {
                    stroke(1.9f)
                    canvas.drawCircle(12f, 12f, 8.5f, paint)
                    canvas.drawLine(12f, 10.5f, 12f, 16f, paint)
                    canvas.drawCircle(12f, 7.6f, 0.7f, paint)
                }
            }
            canvas.restore()
        }

        override fun setAlpha(alpha: Int) {
            paint.alpha = alpha
            invalidateSelf()
        }

        override fun setColorFilter(cf: ColorFilter?) {
            paint.colorFilter = cf
            invalidateSelf()
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

        override fun getIntrinsicWidth(): Int = sizePx
        override fun getIntrinsicHeight(): Int = sizePx

        companion object {
            private fun createCogPath(): Path {
                val p = Path()
                val cx = 12.0
                val cy = 12.0
                val inner = 8.4
                val outer = 11.4
                val teeth = 8
                for (i in 0 until teeth) {
                    val base = Math.PI * 2.0 * i / teeth
                    val angles = doubleArrayOf(base - 0.19, base - 0.10, base + 0.10, base + 0.19)
                    val radii = doubleArrayOf(inner, outer, outer, inner)
                    for (j in 0 until 4) {
                        val x = (cx + cos(angles[j]) * radii[j]).toFloat()
                        val y = (cy + sin(angles[j]) * radii[j]).toFloat()
                        if (i == 0 && j == 0) p.moveTo(x, y) else p.lineTo(x, y)
                    }
                }
                p.close()
                return p
            }
        }
    }
}
