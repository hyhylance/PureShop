package io.github.pureshop.host.idlefish

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import io.github.libxposed.api.XposedModule
import io.github.pureshop.core.HomeFeedConfig
import io.github.pureshop.core.HookKit
import io.github.pureshop.core.HookState
import io.github.pureshop.core.HostApp
import io.github.pureshop.core.PrefsStore
import io.github.pureshop.core.State
import io.github.pureshop.ui.SettingsDialogs
import java.util.WeakHashMap

/**
 * Cleans Idlefish Mine「猜你喜欢」feed and optional Home recommendation feed by hooking
 * RecyclerView#onLayout directly (avoids subclass inherited-method lookup misses).
 */
object IdlefishMineHomeCleaner {
    private const val F_MINE = "fish_mine"
    private const val F_HOME_FEED = "fish_home_feed"
    private val boundSettings = WeakHashMap<View, Boolean>()
    private val origHomeHeights = WeakHashMap<View, Int>()
    private val hiddenTips = WeakHashMap<View, Int>()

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
            HookKit.installMethod(module, F_MINE, "我的-猜你喜欢与首页净化", "RecyclerView#onLayout", ol) { chain ->
                val res = chain.proceed()
                val vg = chain.thisObject as? ViewGroup ?: return@installMethod res
                when (resName(vg)) {
                    "personal_parent_recycler_view" -> {
                        bindSettingsLongPress(vg.rootView)
                        if (PrefsStore.getBool(State.appContext, State.KEY_HIDE_FISH_MINE_GUESS, true)) {
                            hideGuessYouLike(vg)
                        }
                    }
                    "personal_feeds_child_recycler_view" -> {
                        if (PrefsStore.getBool(State.appContext, State.KEY_HIDE_FISH_MINE_GUESS, true)) {
                            collapseView(vg)
                            HookState.hit(F_MINE)
                        }
                    }
                    "nested_recycler_view" -> {
                        val ctx = State.appContext
                        val hideAll = HomeFeedConfig.hideGoods(ctx, HostApp.IDLEFISH)
                        if (hideAll) {
                            saveAndCollapse(vg, origHomeHeights)
                            HookState.hit(F_HOME_FEED)
                        } else {
                            restoreIfSaved(vg, origHomeHeights)
                            if (vg.width > 0) {
                                val enabled = HomeFeedConfig.isEnabled(ctx)
                                for (i in 0 until vg.childCount) {
                                    val ch = vg.getChildAt(i) ?: continue
                                    val shouldHide = enabled && HomeFeedConfig.shouldHideListChild(ctx, ch, vg.width, HostApp.IDLEFISH)
                                    if (shouldHide) {
                                        saveAndCollapse(ch, origHomeHeights)
                                        HookState.hit(F_HOME_FEED)
                                    } else {
                                        restoreIfSaved(ch, origHomeHeights)
                                    }
                                }
                            }
                        }
                        if (HomeFeedConfig.hidePromo(ctx, HostApp.IDLEFISH)) {
                            hidePersonalizeTip(vg.rootView)
                        } else if (hiddenTips.isNotEmpty()) {
                            for (tip in hiddenTips.keys.toList()) {
                                restoreIfSaved(tip, hiddenTips)
                            }
                        }
                    }
                }
                res
            }
        } catch (t: Throwable) {
            HookState.failed(F_MINE, "我的-猜你喜欢与首页净化", "RecyclerView#onLayout", t.javaClass.simpleName)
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

    private fun saveAndCollapse(v: View, store: WeakHashMap<View, Int>) {
        val lp = v.layoutParams
        if (!store.containsKey(v) && lp != null && lp.height != 0) {
            store[v] = lp.height
        }
        collapseView(v)
    }

    private fun restoreIfSaved(v: View, store: WeakHashMap<View, Int>) {
        if (!store.containsKey(v)) return
        val savedH = store.remove(v) ?: ViewGroup.LayoutParams.WRAP_CONTENT
        if (v.visibility != View.VISIBLE) v.visibility = View.VISIBLE
        if (v.alpha != 1f) v.alpha = 1f
        v.layoutParams?.let { lp ->
            if (lp.height != savedH) {
                lp.height = savedH
                v.layoutParams = lp
            }
        }
    }

    private fun collapseView(v: View) {
        if (v.visibility != View.GONE) v.visibility = View.GONE
        if (v.alpha != 0f) v.alpha = 0f
        if (v.bottom > v.top) v.bottom = v.top
        v.layoutParams?.let { lp ->
            if (lp.height != 0) {
                lp.height = 0
                v.layoutParams = lp
            }
        }
    }

    private fun hidePersonalizeTip(node: View?) {
        if (node == null) return
        if (node is TextView) {
            val t = node.text?.toString().orEmpty()
            if (t.contains("推荐结果不满意") || t.contains("开启个性化")) {
                val parent = node.parent as? View ?: node
                saveAndCollapse(parent, hiddenTips)
                HookState.hit(F_HOME_FEED)
                return
            }
        }
        if (node is ViewGroup) {
            for (i in 0 until node.childCount) hidePersonalizeTip(node.getChildAt(i))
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
