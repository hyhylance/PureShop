package io.github.pureshop.host.pdd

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
 * Selectively hides PDD homepage feed items by configured type (goods waterfall, live/video,
 * ads, promo banners) while preserving search bar and shortcut icons, and restores recycled
 * cards cleanly when toggled off.
 */
object PddHomeFeedCleaner {
    private const val F_HOME_FEED = "pdd_home_feed"
    private val watchedRvs = WeakHashMap<ViewGroup, Boolean>()
    private val origHeights = WeakHashMap<View, Int>()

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
                                sweepWaterfallCards(v)
                            }
                            root.post { sweepWaterfallCards(root) }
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
                if (!watchedRvs.containsKey(node)) {
                    watchedRvs[node] = true
                    node.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                        cleanList(v as ViewGroup)
                    }
                }
                cleanList(node)
            }
            for (i in 0 until node.childCount) {
                sweepWaterfallCards(node.getChildAt(i))
            }
        }
    }

    private fun cleanList(rv: ViewGroup) {
        val parentW = rv.width
        if (parentW <= 0) return
        val ctx = State.appContext
        val enabled = HomeFeedConfig.isEnabled(ctx)
        var hid = 0
        for (i in 0 until rv.childCount) {
            val ch = rv.getChildAt(i) ?: continue
            val shouldHide = enabled && HomeFeedConfig.shouldHideListChild(ctx, ch, parentW, HostApp.PDD)
            if (shouldHide) {
                val lp = ch.layoutParams
                if (!origHeights.containsKey(ch) && lp != null && lp.height != 0) {
                    origHeights[ch] = lp.height
                }
                if (ch.visibility != View.GONE || ch.alpha != 0f || (lp != null && lp.height != 0)) {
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
    }
}
