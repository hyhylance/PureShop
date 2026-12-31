package io.github.pureshop.host.pdd

import android.view.View
import android.view.ViewGroup
import io.github.libxposed.api.XposedModule
import io.github.pureshop.core.HomeFeedConfig
import io.github.pureshop.core.HookKit
import io.github.pureshop.core.HookState
import io.github.pureshop.core.ReflectUtil
import io.github.pureshop.core.State

/**
 * Selectively hides PDD homepage feed items by configured type (goods waterfall, live/video,
 * ads, promo banners, and load-more footer) while preserving search bar and shortcut icons.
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
                    val ctx = State.appContext
                    var hid = 0
                    for (i in 0 until node.childCount) {
                        val ch = node.getChildAt(i) ?: continue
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
                    if (hid > 0) HookState.hit(F_HOME_FEED)
                }
            }
            for (i in 0 until node.childCount) {
                sweepWaterfallCards(node.getChildAt(i))
            }
        }
    }
}
