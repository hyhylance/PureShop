package io.github.pureshop.host.jd

import android.annotation.SuppressLint
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import io.github.libxposed.api.XposedModule
import io.github.pureshop.core.HomeFeedConfig
import io.github.pureshop.core.HookKit
import io.github.pureshop.core.HookState
import io.github.pureshop.core.HostApp
import io.github.pureshop.core.ReflectUtil
import io.github.pureshop.core.State
import java.util.WeakHashMap

/**
 * Selectively hides JD homepage recommendation cards inside HomeChildRecyclerView ONLY
 * (never touching HomePullRefreshRecyclerView or its JDHomeLoadingView pull-to-refresh header).
 *
 * Saves original heights so recycled ViewHolders and toggled-off switches restore cleanly,
 * and clamps upward scroll ONLY when both goods waterfall AND footer-clamp are enabled.
 */
object JdHomeFeedCleaner {
    private const val F_HOME_FEED = "jd_home_feed"
    private const val CLS_CHILD_RV = "com.jingdong.common.recommend.ui.homerecommend.HomeChildRecyclerView"
    private val clampedRvs = WeakHashMap<ViewGroup, Boolean>()
    private val watchedRvs = WeakHashMap<ViewGroup, Boolean>()
    private val origHeights = WeakHashMap<View, Int>()

    @JvmStatic
    fun install(module: XposedModule, cl: ClassLoader) {
        try {
            val rvCls = cl.loadClass("androidx.recyclerview.widget.RecyclerView")
            val ol = rvCls.getDeclaredMethod(
                "onLayout",
                Boolean::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType
            )
            HookKit.installMethod(module, F_HOME_FEED, "隐藏首页推荐信息流", "RecyclerView#onLayout(JD)", ol) { chain ->
                val res = chain.proceed()
                val rv = chain.thisObject as? ViewGroup ?: return@installMethod res
                if (rv.javaClass.name == CLS_CHILD_RV) {
                    if (!watchedRvs.containsKey(rv)) {
                        watchedRvs[rv] = true
                        rv.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                            cleanFeedRecyclerView(v as ViewGroup)
                        }
                    }
                    cleanFeedRecyclerView(rv)
                }
                res
            }
        } catch (t: Throwable) {
            HookState.failed(F_HOME_FEED, "隐藏首页推荐信息流", "RecyclerView#onLayout", t.javaClass.simpleName)
        }

        // Prevent clamped HomeChildRecyclerView from reporting canScrollVertically(1) == true
        // ONLY when both goods waterfall AND footer clamp are enabled.
        try {
            val rvCls = cl.loadClass("androidx.recyclerview.widget.RecyclerView")
            for (m in rvCls.declaredMethods) {
                if (m.name == "canScrollVertically" && m.parameterTypes.size == 1 && m.parameterTypes[0] == Int::class.javaPrimitiveType) {
                    HookKit.installMethod(module, F_HOME_FEED, "隐藏首页推荐信息流", "RecyclerView#canScrollVertically", m) { chain ->
                        val dir = (chain.args.getOrNull(0) as? Int) ?: 0
                        val rv = chain.thisObject as? ViewGroup
                        val ctx = State.appContext
                        if (dir > 0 && rv != null && rv.javaClass.name == CLS_CHILD_RV
                            && clampedRvs.containsKey(rv)
                            && HomeFeedConfig.hideGoods(ctx, HostApp.JD)
                            && HomeFeedConfig.hideFooterAndClamp(ctx, HostApp.JD)
                        ) {
                            return@installMethod false
                        }
                        chain.proceed()
                    }
                    break
                }
            }
        } catch (_: Throwable) {
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun cleanFeedRecyclerView(rv: ViewGroup) {
        val parentW = rv.width
        if (parentW <= 0) return
        val ctx = State.appContext
        val enabled = HomeFeedConfig.isEnabled(ctx)
        var hid = 0
        for (i in 0 until rv.childCount) {
            val ch = rv.getChildAt(i) ?: continue
            val shouldHide = enabled && HomeFeedConfig.shouldHideListChild(ctx, ch, parentW, HostApp.JD)
            if (shouldHide) {
                val lp = ch.layoutParams
                if (!origHeights.containsKey(ch) && lp != null && lp.height != 0) {
                    origHeights[ch] = lp.height
                }
                val needHide = ch.visibility != View.GONE || ch.alpha != 0f || (lp != null && lp.height != 0)
                if (needHide) {
                    if (ch.visibility != View.GONE) ch.visibility = View.GONE
                    if (ch.alpha != 0f) ch.alpha = 0f
                    if (ch.bottom > ch.top) ch.bottom = ch.top
                    if (lp != null && lp.height != 0) {
                        lp.height = 0
                        ch.layoutParams = lp
                    }
                    hid++
                }
            } else if (origHeights.containsKey(ch)) {
                val savedH = origHeights.remove(ch) ?: ViewGroup.LayoutParams.WRAP_CONTENT
                if (ch.visibility != View.VISIBLE) ch.visibility = View.VISIBLE
                if (ch.alpha != 1f) ch.alpha = 1f
                ch.layoutParams?.let { lp ->
                    if (lp.height != savedH) {
                        lp.height = savedH
                        ch.layoutParams = lp
                    }
                }
            }
        }
        if (hid > 0) HookState.hit(F_HOME_FEED)

        val shouldClamp = HomeFeedConfig.hideGoods(ctx, HostApp.JD) && HomeFeedConfig.hideFooterAndClamp(ctx, HostApp.JD)
        if (shouldClamp && !clampedRvs.containsKey(rv)) {
            clampedRvs[rv] = true
            var downY = 0f
            rv.setOnTouchListener { v, ev ->
                val c = State.appContext
                if (!HomeFeedConfig.hideGoods(c, HostApp.JD) || !HomeFeedConfig.hideFooterAndClamp(c, HostApp.JD)) {
                    return@setOnTouchListener false
                }
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downY = ev.y
                        false
                    }
                    MotionEvent.ACTION_MOVE -> {
                        if (ev.y < downY) {
                            runCatching { ReflectUtil.callNoArg(v, "stopScroll") }
                            return@setOnTouchListener true
                        }
                        false
                    }
                    else -> false
                }
            }
        }
    }
}
