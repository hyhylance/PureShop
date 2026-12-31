package io.github.pureshop.host.jd

import android.annotation.SuppressLint
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import io.github.libxposed.api.XposedModule
import io.github.pureshop.core.HomeFeedConfig
import io.github.pureshop.core.HookKit
import io.github.pureshop.core.HookState
import io.github.pureshop.core.ReflectUtil
import io.github.pureshop.core.State
import java.util.WeakHashMap

/**
 * Selectively hides JD homepage feed items by configured type (goods waterfall, live/video,
 * ads, promo banners, and load-more footer) and clamps upward scroll when goods + footer are hidden.
 */
object JdHomeFeedCleaner {
    private const val F_HOME_FEED = "jd_home_feed"
    private val clampedRvs = WeakHashMap<ViewGroup, Boolean>()
    private val watchedRvs = WeakHashMap<ViewGroup, Boolean>()

    @JvmStatic
    fun install(module: XposedModule, cl: ClassLoader) {
        try {
            val fragCls = cl.loadClass("com.jingdong.app.mall.home.JDHomeFragment")
            for (m in fragCls.declaredMethods) {
                if ((m.name == "onResume" || m.name == "onViewCreated") && m.returnType == Void.TYPE) {
                    HookKit.installMethod(module, F_HOME_FEED, "隐藏首页推荐信息流", "JDHomeFragment#${m.name}", m) { chain ->
                        val res = chain.proceed()
                        val root = ReflectUtil.callNoArg(chain.thisObject, "getView") as? View
                        if (root != null) {
                            root.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                                if (HomeFeedConfig.isEnabled(State.appContext)) {
                                    sweepWaterfallCards(v)
                                }
                            }
                            if (HomeFeedConfig.isEnabled(State.appContext)) {
                                root.post { sweepWaterfallCards(root) }
                            }
                        }
                        res
                    }
                }
            }
        } catch (t: Throwable) {
            HookState.failed(F_HOME_FEED, "隐藏首页推荐信息流", "JDHomeFragment", t.javaClass.simpleName)
        }

        // Prevent clamped homepage RecyclerView from reporting canScrollVertically(1) == true
        // when goods waterfall + footer clamp are both enabled.
        try {
            val rvCls = cl.loadClass("androidx.recyclerview.widget.RecyclerView")
            for (m in rvCls.declaredMethods) {
                if (m.name == "canScrollVertically" && m.parameterTypes.size == 1 && m.parameterTypes[0] == Int::class.javaPrimitiveType) {
                    HookKit.installMethod(module, F_HOME_FEED, "隐藏首页推荐信息流", "RecyclerView#canScrollVertically", m) { chain ->
                        val dir = (chain.args.getOrNull(0) as? Int) ?: 0
                        val rv = chain.thisObject as? ViewGroup
                        val ctx = State.appContext
                        if (dir > 0 && rv != null && clampedRvs.containsKey(rv)
                            && HomeFeedConfig.hideGoods(ctx) && HomeFeedConfig.hideFooterAndClamp(ctx)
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
    private fun sweepWaterfallCards(node: View?) {
        if (node == null) return
        if (node is ViewGroup) {
            val cn = node.javaClass.simpleName
            if (cn.contains("RecyclerView")) {
                if (!watchedRvs.containsKey(node)) {
                    watchedRvs[node] = true
                    node.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                        if (HomeFeedConfig.isEnabled(State.appContext)) {
                            cleanRecyclerView(v as ViewGroup)
                        }
                    }
                }
                cleanRecyclerView(node)
            }
            for (i in 0 until node.childCount) {
                sweepWaterfallCards(node.getChildAt(i))
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun cleanRecyclerView(rv: ViewGroup) {
        val parentW = rv.width
        if (parentW <= 0) return
        val ctx = State.appContext
        var hid = 0
        for (i in 0 until rv.childCount) {
            val ch = rv.getChildAt(i) ?: continue
            if (HomeFeedConfig.shouldHideListChild(ctx, ch, parentW)) {
                if (ch.visibility != View.GONE || ch.height > 0) {
                    ch.visibility = View.GONE
                    ch.alpha = 0f
                    if (ch.bottom > ch.top) ch.bottom = ch.top
                    ch.layoutParams?.let { lp ->
                        if (lp.height != 0) {
                            lp.height = 0
                            ch.layoutParams = lp
                        }
                    }
                    hid++
                }
            }
        }
        if (hid > 0) {
            HookState.hit(F_HOME_FEED)
            if (HomeFeedConfig.hideGoods(ctx) && HomeFeedConfig.hideFooterAndClamp(ctx) && !clampedRvs.containsKey(rv)) {
                clampedRvs[rv] = true
                var downY = 0f
                rv.setOnTouchListener { v, ev ->
                    val c = State.appContext
                    if (!HomeFeedConfig.hideGoods(c) || !HomeFeedConfig.hideFooterAndClamp(c)) {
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
}
