package io.github.pureshop.core

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import io.github.pureshop.ui.SettingsDialogs
import io.github.pureshop.ui.UiStyle
import java.util.WeakHashMap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * In-app draggable floating pill attached to Activity decorView (no overlay permission needed).
 * Supports frosted liquid-glass pill look and opens SettingsDialogs.showMain().
 */
object FloatingEntry {
    private val attached = WeakHashMap<Activity, View>()
    private const val TAG_VIEW = "pureshop_float_pill"
    private val mainHandler = Handler(Looper.getMainLooper())

    @JvmStatic
    fun attach(act: Activity?) {
        if (act == null || act.isFinishing) return
        if (!PrefsStore.getBool(act, State.KEY_FLOAT_ENABLED, true)) {
            detach(act)
            return
        }
        mainHandler.post {
            runCatching {
                if (act.isFinishing) return@post
                val root = act.window?.decorView as? ViewGroup ?: return@post
                val existing = root.findViewWithTag<View>(TAG_VIEW)
                if (existing is TextView) {
                    applyPillStyle(act, existing)
                    existing.visibility = View.VISIBLE
                    existing.alpha = 1f
                    existing.scaleX = 1f
                    existing.scaleY = 1f
                    existing.translationZ = dp(act, 60).toFloat()
                    existing.bringToFront()
                    attached[act] = existing
                    positionView(act, root, existing)
                    return@post
                }
                val pill = buildPill(act)
                pill.translationZ = dp(act, 60).toFloat()
                val sizePx = dp(act, 44)
                val lp = FrameLayout.LayoutParams(sizePx, sizePx).apply {
                    gravity = Gravity.TOP or Gravity.START
                }
                root.addView(pill, lp)
                pill.bringToFront()
                attached[act] = pill
                positionView(act, root, pill)
            }
        }
    }

    @JvmStatic
    fun detach(act: Activity?) {
        if (act == null) return
        mainHandler.post {
            runCatching {
                val v = attached.remove(act)
                (v?.parent as? ViewGroup)?.removeView(v)
            }
        }
    }

    @JvmStatic
    fun refreshStyle(act: Activity?) {
        if (act == null) return
        mainHandler.post {
            runCatching {
                val v = attached[act] as? TextView ?: return@post
                applyPillStyle(act, v)
            }
        }
    }

    private fun applyPillStyle(act: Activity, tv: TextView) {
        val debugOn = State.captureEnabled.get()
        val glass = PrefsStore.getBool(act, State.KEY_FLOAT_GLASS, true)
        val night = UiStyle.isNight(act)
        val bg = GradientDrawable().apply { shape = GradientDrawable.OVAL }
        if (glass) {
            when {
                debugOn -> {
                    bg.colors = intArrayOf(0xD064B5F6.toInt(), 0xCC1976D2.toInt())
                    bg.setStroke(dp(act, 1), 0xCCFFFFFF.toInt())
                    tv.setTextColor(Color.WHITE)
                }
                night -> {
                    bg.colors = intArrayOf(0xB82C303A.toInt(), 0xA81E2129.toInt())
                    bg.setStroke(dp(act, 1), 0x66FFFFFF)
                    tv.setTextColor(0xFF7FB0FF.toInt())
                }
                else -> {
                    bg.colors = intArrayOf(0xCCF8FAFF.toInt(), 0xB8E6EEFF.toInt())
                    bg.setStroke(dp(act, 1), 0xE6FFFFFF.toInt())
                    tv.setTextColor(0xFF2B6EF2.toInt())
                }
            }
            tv.elevation = dp(act, 8).toFloat()
        } else {
            if (debugOn) {
                bg.colors = intArrayOf(0xFF64B5F6.toInt(), 0xFF1976D2.toInt())
            } else {
                bg.colors = intArrayOf(0xFF7BA7FA.toInt(), 0xFF4C87F7.toInt())
            }
            tv.setTextColor(Color.WHITE)
            bg.setStroke(dp(act, 2), Color.WHITE)
            tv.elevation = dp(act, 6).toFloat()
        }
        tv.background = bg
    }

    private fun positionView(act: Activity, root: ViewGroup?, v: View) {
        val dm = act.resources.displayMetrics
        val maxW = if (root != null && root.width > 0) root.width else dm.widthPixels
        val maxH = if (root != null && root.height > 0) root.height else dm.heightPixels
        if (maxW <= 0 || maxH <= 0) return
        var rx = PrefsStore.getFloat(act, State.KEY_FLOAT_X, 0.86f)
        var ry = PrefsStore.getFloat(act, State.KEY_FLOAT_Y, 0.36f)
        if (rx.isNaN() || rx.isInfinite()) rx = 0.86f
        if (ry.isNaN() || ry.isInfinite()) ry = 0.36f
        val size = dp(act, 44)
        val x = max(0f, min((maxW - size).toFloat(), rx * maxW))
        val y = max(dp(act, 40).toFloat(), min((maxH - size - dp(act, 40)).toFloat(), ry * maxH))
        v.x = x
        v.y = y
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildPill(act: Activity): TextView {
        val tv = TextView(act).apply {
            tag = TAG_VIEW
            text = State.currentHost.pillText
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }
        applyPillStyle(act, tv)

        var downRawX = 0f
        var downRawY = 0f
        var downX = 0f
        var downY = 0f
        var moved = false

        tv.setOnTouchListener { v, ev ->
            val dm = act.resources.displayMetrics
            val size = if (v.width > 0) v.width else dp(act, 44)
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = ev.rawX
                    downRawY = ev.rawY
                    downX = v.x
                    downY = v.y
                    moved = false
                    v.animate().scaleX(0.92f).scaleY(0.92f).setDuration(90).start()
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - downRawX
                    val dy = ev.rawY - downRawY
                    if (abs(dx) > dp(act, 6) || abs(dy) > dp(act, 6)) moved = true
                    v.x = max(0f, min((dm.widthPixels - size).toFloat(), downX + dx))
                    v.y = max(dp(act, 30).toFloat(), min((dm.heightPixels - size - dp(act, 30)).toFloat(), downY + dy))
                    true
                }
                MotionEvent.ACTION_UP -> {
                    v.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
                    if (moved) {
                        PrefsStore.putFloat(act, State.KEY_FLOAT_X, v.x / max(1f, dm.widthPixels.toFloat()))
                        PrefsStore.putFloat(act, State.KEY_FLOAT_Y, v.y / max(1f, dm.heightPixels.toFloat()))
                    } else {
                        showPanel(act)
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    v.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
                    true
                }
                else -> false
            }
        }
        return tv
    }

    @JvmStatic
    fun showPanel(act: Activity) {
        SettingsDialogs.showMain(act)
    }

    private fun dp(ctx: Context, dp: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, dp.toFloat(), ctx.resources.displayMetrics).roundToInt()
}
