package io.github.pureshop.host.idlefish

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import io.github.libxposed.api.XposedModule
import io.github.pureshop.core.HookKit
import io.github.pureshop.core.HookState
import io.github.pureshop.core.PrefsStore
import io.github.pureshop.core.State
import io.github.pureshop.ui.SettingsDialogs
import java.util.WeakHashMap

/**
 * Cleans Idlefish Mine「猜你喜欢」feed and optional Home recommendation feed:
 * - Mine: hides personal_feeds_view_pager / personal_feeds_child_recycler_view &「猜你喜欢」header
 *   inside personal_parent_recycler_view, and binds long-press on top-right「设置」to open PureShop.
 * - Home: when KEY_HIDE_HOME_FEED is ON, hides NestedRecyclerView (app:id/nested_recycler_view)
 *   product recommendation waterfall while preserving top search bar & tabs.
 */
object IdlefishMineHomeCleaner {
    private const val F_MINE = "fish_mine"
    private const val F_HOME_FEED = "fish_home_feed"
    private val boundSettings = WeakHashMap<View, Boolean>()

    @JvmStatic
    fun install(module: XposedModule, cl: ClassLoader) {
        hookPersonalParent(module, cl)
        hookPersonalFeedsChild(module, cl)
        hookHomeNestedFeed(module, cl)
    }

    private fun hookPersonalParent(module: XposedModule, cl: ClassLoader) {
        try {
            val cls = cl.loadClass("com.taobao.idlefish.detailcontainer.view.parentrecyclerview.ParentRecyclerView")
            for (n in arrayOf("onLayout", "onMeasure")) {
                val m = cls.declaredMethods.firstOrNull { it.name == n && it.returnType == Void.TYPE } ?: continue
                HookKit.installMethod(module, F_MINE, "我的-猜你喜欢隐藏", "ParentRecyclerView#$n", m) { chain ->
                    val res = chain.proceed()
                    val vg = chain.thisObject as? ViewGroup ?: return@installMethod res
                    if (resName(vg) == "personal_parent_recycler_view") {
                        bindSettingsLongPress(vg.rootView)
                        if (PrefsStore.getBool(State.appContext, State.KEY_HIDE_FISH_MINE_GUESS, true)) {
                            hideGuessYouLike(vg)
                        }
                    }
                    res
                }
            }
        } catch (t: Throwable) {
            HookState.failed(F_MINE, "我的-猜你喜欢隐藏", "ParentRecyclerView", t.javaClass.simpleName)
        }
    }

    private fun hookPersonalFeedsChild(module: XposedModule, cl: ClassLoader) {
        try {
            val cls = cl.loadClass("com.taobao.idlefish.detailcontainer.view.parentrecyclerview.ChildRecyclerView")
            val om = cls.getDeclaredMethod("onMeasure", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
            HookKit.installMethod(module, F_MINE, "我的-猜你喜欢隐藏", "ChildRecyclerView#onMeasure", om) { chain ->
                val v = chain.thisObject as? View
                if (v != null && resName(v) == "personal_feeds_child_recycler_view"
                    && PrefsStore.getBool(State.appContext, State.KEY_HIDE_FISH_MINE_GUESS, true)
                ) {
                    collapseView(v)
                    HookState.hit(F_MINE)
                }
                chain.proceed()
            }
        } catch (t: Throwable) {
            HookState.failed(F_MINE, "我的-猜你喜欢隐藏", "ChildRecyclerView", t.javaClass.simpleName)
        }
    }

    private fun hookHomeNestedFeed(module: XposedModule, cl: ClassLoader) {
        try {
            val cls = cl.loadClass("com.taobao.idlefish.xcontainer.view.NestedRecyclerView")
            val ol = cls.declaredMethods.firstOrNull { it.name == "onLayout" && it.returnType == Void.TYPE }
            if (ol != null) {
                HookKit.installMethod(module, F_HOME_FEED, "隐藏首页推荐信息流", "NestedRecyclerView#onLayout", ol) { chain ->
                    val res = chain.proceed()
                    val v = chain.thisObject as? View ?: return@installMethod res
                    if (resName(v) == "nested_recycler_view") {
                        val hide = PrefsStore.getBool(State.appContext, State.KEY_HIDE_HOME_FEED, false)
                        val target = if (hide) View.GONE else View.VISIBLE
                        if (v.visibility != target) {
                            v.visibility = target
                            v.alpha = if (hide) 0f else 1f
                            if (hide) HookState.hit(F_HOME_FEED)
                        }
                    }
                    res
                }
            }
        } catch (t: Throwable) {
            HookState.failed(F_HOME_FEED, "隐藏首页推荐信息流", "NestedRecyclerView", t.javaClass.simpleName)
        }
    }

    private fun hideGuessYouLike(parent: ViewGroup) {
        for (i in 0 until parent.childCount) {
            val child = parent.getChildAt(i) ?: continue
            if (containsGuessOrFeeds(child)) {
                collapseView(child)
                HookState.hit(F_MINE)
            }
        }
    }

    private fun containsGuessOrFeeds(node: View): Boolean {
        val rn = resName(node)
        if (rn == "personal_feeds_view_pager" || rn == "personal_feeds_child_recycler_view") return true
        if (node is TextView && node.text?.toString()?.trim() == "猜你喜欢") return true
        if (node is ViewGroup) {
            for (i in 0 until node.childCount) {
                if (containsGuessOrFeeds(node.getChildAt(i))) return true
            }
        }
        return false
    }

    private fun collapseView(v: View) {
        if (v.visibility != View.GONE) v.visibility = View.GONE
        v.alpha = 0f
        v.layoutParams?.let { lp ->
            if (lp.height != 0) {
                lp.height = 0
                v.layoutParams = lp
            }
        }
    }

    private fun bindSettingsLongPress(root: View?) {
        if (root == null) return
        if (root is TextView && root.text?.toString()?.trim() == "设置") {
            if (!boundSettings.containsKey(root)) {
                boundSettings[root] = true
                root.isLongClickable = true
                root.setOnLongClickListener {
                    val act = State.currentActivity.get()
                    if (act != null && !act.isFinishing) {
                        SettingsDialogs.showMain(act)
                        true
                    } else {
                        false
                    }
                }
                State.log("已绑定闲鱼「设置」长按打开模块面板")
            }
            return
        }
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) bindSettingsLongPress(root.getChildAt(i))
        }
    }

    private fun resName(v: View?): String {
        if (v == null || v.id == View.NO_ID) return ""
        return runCatching { v.resources.getResourceEntryName(v.id).orEmpty() }.getOrDefault("")
    }
}
