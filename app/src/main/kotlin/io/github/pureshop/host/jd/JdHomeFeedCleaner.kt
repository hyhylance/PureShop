package io.github.pureshop.host.jd

import android.annotation.SuppressLint
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import io.github.libxposed.api.XposedModule
import io.github.pureshop.core.HookKit
import io.github.pureshop.core.HookState
import io.github.pureshop.core.PrefsStore
import io.github.pureshop.core.ReflectUtil
import io.github.pureshop.core.State
import java.util.WeakHashMap

/**
 * Hides JD homepage 2-column recommendation waterfall feed when State.KEY_HIDE_HOME_FEED is ON,
 * collapses item heights, and clamps vertical scroll so users cannot scroll down into blank space.
 */
object JdHomeFeedCleaner {
    private const val F_HOME_FEED = "jd_home_feed"
    private val clampedRvs = WeakHashMap<ViewGroup, Boolean>()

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
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun sweepWaterfallCards(node: View?) {
        if (node == null) return
        if (node is ViewGroup) {
            val cn = node.javaClass.simpleName
            if (cn.contains("RecyclerView")) {
                val parentW = node.width
                if (parentW > 0) {
                    var hid = 0
                    for (i in 0 until node.childCount) {
                        val ch = node.getChildAt(i) ?: continue
                        val w = ch.width
                        val h = ch.height
                        if (w > parentW * 0.32f && w < parentW * 0.58f && h > 180) {
                            if (ch.visibility != View.GONE) {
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
                        if (!clampedRvs.containsKey(node)) {
                            clampedRvs[node] = true
                            // Prevent vertical scrolling down into hidden blank waterfall area
                            node.setOnTouchListener { v, ev ->
                                if (!PrefsStore.getBool(State.appContext, State.KEY_HIDE_HOME_FEED, false)) {
                                    return@setOnTouchListener false
                                }
                                if (ev.actionMasked == MotionEvent.ACTION_MOVE) {
                                    runCatching { ReflectUtil.callNoArg(v, "stopScroll") }
                                    return@setOnTouchListener true
                                }
                                false
                            }
                        }
                    }
                }
            }
            for (i in 0 until node.childCount) {
                sweepWaterfallCards(node.getChildAt(i))
            }
        }
    }
}
