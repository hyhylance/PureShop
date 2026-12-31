package io.github.pureshop.host.jd

import android.annotation.SuppressLint
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import io.github.libxposed.api.XposedModule
import io.github.pureshop.core.HookKit
import io.github.pureshop.core.HookState
import io.github.pureshop.core.PrefsStore
import io.github.pureshop.core.ReflectUtil
import io.github.pureshop.core.State
import java.util.WeakHashMap

/**
 * Hides JD homepage 2-column recommendation waterfall feed and load-more footer ("加载中")
 * when State.KEY_HIDE_HOME_FEED is ON, collapses item heights, and clamps upward scroll.
 */
object JdHomeFeedCleaner {
    private const val F_HOME_FEED = "jd_home_feed"
    private val clampedRvs = WeakHashMap<ViewGroup, Boolean>()
    private val watchedRvs = WeakHashMap<ViewGroup, Boolean>()
    private val footerKeywords = arrayOf("加载中", "正在加载", "上拉加载", "没有更多", "松手加载", "继续上滑")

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
                                if (PrefsStore.getBool(State.appContext, State.KEY_HIDE_HOME_FEED, false)) {
                                    sweepWaterfallCards(v)
                                }
                            }
                            if (PrefsStore.getBool(State.appContext, State.KEY_HIDE_HOME_FEED, false)) {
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
        // so JD does not trigger upward pull-to-load-more ("加载中").
        try {
            val rvCls = cl.loadClass("androidx.recyclerview.widget.RecyclerView")
            for (m in rvCls.declaredMethods) {
                if (m.name == "canScrollVertically" && m.parameterTypes.size == 1 && m.parameterTypes[0] == Int::class.javaPrimitiveType) {
                    HookKit.installMethod(module, F_HOME_FEED, "隐藏首页推荐信息流", "RecyclerView#canScrollVertically", m) { chain ->
                        val dir = (chain.args.getOrNull(0) as? Int) ?: 0
                        val rv = chain.thisObject as? ViewGroup
                        if (dir > 0 && rv != null && clampedRvs.containsKey(rv)
                            && PrefsStore.getBool(State.appContext, State.KEY_HIDE_HOME_FEED, false)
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
                        if (PrefsStore.getBool(State.appContext, State.KEY_HIDE_HOME_FEED, false)) {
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
        var hid = 0
        for (i in 0 until rv.childCount) {
            val ch = rv.getChildAt(i) ?: continue
            val w = ch.width
            val h = ch.height
            val isWaterfall = w > parentW * 0.32f && w < parentW * 0.58f && h > 180
            val isFooter = isLoadingFooter(ch)
            if (isWaterfall || isFooter) {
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
            if (!clampedRvs.containsKey(rv)) {
                clampedRvs[rv] = true
                var downY = 0f
                rv.setOnTouchListener { v, ev ->
                    if (!PrefsStore.getBool(State.appContext, State.KEY_HIDE_HOME_FEED, false)) {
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

    private fun isLoadingFooter(v: View): Boolean {
        val cn = v.javaClass.simpleName
        if (cn.contains("Footer", ignoreCase = true) || cn.contains("LoadMore", ignoreCase = true)
            || cn.contains("Loading", ignoreCase = true)
        ) {
            return true
        }
        return hasFooterText(v, 0)
    }

    private fun hasFooterText(v: View, depth: Int): Boolean {
        if (depth > 5) return false
        if (v is TextView) {
            val t = v.text?.toString()?.trim().orEmpty()
            if (t.isNotEmpty() && t.length <= 20 && footerKeywords.any { t.contains(it) }) {
                return true
            }
        }
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) {
                if (hasFooterText(v.getChildAt(i), depth + 1)) return true
            }
        }
        return false
    }
}
