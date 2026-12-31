package io.github.pureshop.host.pdd

import android.view.View
import android.view.ViewGroup
import io.github.libxposed.api.XposedModule
import io.github.pureshop.core.HookKit
import io.github.pureshop.core.HookState
import io.github.pureshop.core.PrefsStore
import io.github.pureshop.core.ReflectUtil
import io.github.pureshop.core.State

/**
 * Hides PDD homepage 2-column recommendation waterfall feed when State.KEY_HIDE_HOME_FEED is ON,
 * while preserving the top search bar, tabs, banners, and kingkong shortcut icons.
 */
object PddHomeFeedCleaner {
    private const val F_HOME_FEED = "pdd_home_feed"

    @JvmStatic
    fun install(module: XposedModule, cl: ClassLoader) {
        try {
            val fragCls = cl.loadClass("com.xunmeng.pinduoduo.app_home.HomeFragment")
            for (m in fragCls.declaredMethods) {
                if ((m.name == "onResume" || m.name == "onViewCreated") && m.returnType == Void.TYPE) {
                    HookKit.installMethod(module, F_HOME_FEED, "隐藏首页推荐信息流", "HomeFragment#${m.name}", m) { chain ->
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
            HookState.failed(F_HOME_FEED, "隐藏首页推荐信息流", "HomeFragment", t.javaClass.simpleName)
        }
    }

    private fun sweepWaterfallCards(node: View?) {
        if (node == null) return
        if (node is ViewGroup) {
            val cn = node.javaClass.simpleName
            if (cn.contains("ProductListView") || cn.contains("RecyclerView")) {
                val parentW = node.width
                if (parentW > 0) {
                    var hid = 0
                    for (i in 0 until node.childCount) {
                        val ch = node.getChildAt(i) ?: continue
                        val w = ch.width
                        val h = ch.height
                        if (w > parentW * 0.32f && w < parentW * 0.58f && h > 150) {
                            if (ch.visibility != View.GONE) {
                                ch.visibility = View.GONE
                                ch.alpha = 0f
                                hid++
                            }
                        }
                    }
                    if (hid > 0) HookState.hit(F_HOME_FEED)
                }
            }
            for (i in 0 until node.childCount) {
                sweepWaterfallCards(node.getChildAt(i))
            }
        }
    }
}
