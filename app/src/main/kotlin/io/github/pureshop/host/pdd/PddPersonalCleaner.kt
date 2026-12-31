package io.github.pureshop.host.pdd

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import io.github.libxposed.api.XposedModule
import io.github.pureshop.core.FloatingEntry
import io.github.pureshop.core.HookKit
import io.github.pureshop.core.HookState
import io.github.pureshop.core.PrefsStore
import io.github.pureshop.core.State
import java.util.WeakHashMap

/**
 * PDD「个人中心」cleaner:
 * - Hides bottom product recommendations (ConstraintLayout wrapping ScrollSpeedOptProductListView)
 *   inside SpringListView.
 * - Optionally hides the mid-page promo banner (contentDescription="广告图") inside SpringListView.
 * - Binds long-press on the「设置」item inside OtherItemListView to open PureShop panel without
 *   interfering with normal tap.
 */
object PddPersonalCleaner {
    private const val F_MINE = "pdd_personal"
    private const val F_SETTING = "pdd_settings_trigger"
    private const val CLS_PERSONAL_FRAG = "com.xunmeng.pinduoduo.personal_center.PersonalFragment"
    private const val CLS_SPRING_LIST = "com.xunmeng.pinduoduo.personal_center.widget.SpringListView"
    private const val CLS_PRODUCT_LIST = "com.xunmeng.android_ui.widget.ScrollSpeedOptProductListView"
    private const val CLS_OTHER_LIST = "com.xunmeng.pinduoduo.personal_center.view.OtherItemListView"
    private val mainHandler = Handler(Looper.getMainLooper())
    private val observedLists = WeakHashMap<View, Boolean>()
    private val boundSettings = WeakHashMap<View, Boolean>()

    @JvmStatic
    fun install(module: XposedModule, cl: ClassLoader) {
        hookPersonalFragment(module, cl)
        hookSpringListView(module, cl)
    }

    private fun hideRecommend(): Boolean =
        PrefsStore.getBool(State.appContext, State.KEY_HIDE_PDD_MINE_RECOMMEND, true)

    private fun hideBanner(): Boolean =
        PrefsStore.getBool(State.appContext, State.KEY_HIDE_PDD_MINE_BANNER, true)

    private fun hookPersonalFragment(module: XposedModule, cl: ClassLoader) {
        try {
            val frag = cl.loadClass(CLS_PERSONAL_FRAG)
            for (m in frag.declaredMethods) {
                val n = m.name
                if ((n == "onResume" || n == "onBecomeVisible"
                        || n == "onHiddenChanged" || n == "onViewCreated")
                    && m.returnType == Void.TYPE
                ) {
                    HookKit.installMethod(module, F_MINE, "个人中心净化", "PersonalFragment#$n", m) { chain ->
                        val res = chain.proceed()
                        getFragmentView(chain.thisObject)?.let { scheduleSweep(it) }
                        res
                    }
                }
            }
        } catch (t: Throwable) {
            HookState.failed(F_MINE, "个人中心净化", "PersonalFragment", t.javaClass.simpleName)
        }
    }

    private fun hookSpringListView(module: XposedModule, cl: ClassLoader) {
        try {
            val slv = cl.loadClass(CLS_SPRING_LIST)
            val draw = slv.getDeclaredMethod("draw", Canvas::class.java)
            HookKit.installMethod(module, F_MINE, "个人中心净化", "SpringListView#draw", draw) { chain ->
                (chain.thisObject as? ViewGroup)?.let { vg ->
                    ensureObserved(vg)
                    cleanSpringList(vg)
                }
                chain.proceed()
            }
        } catch (t: Throwable) {
            HookState.failed(F_MINE, "个人中心净化", "SpringListView#draw", t.javaClass.simpleName)
        }
    }

    private fun ensureObserved(springList: ViewGroup) {
        if (observedLists.containsKey(springList)) return
        observedLists[springList] = true
        springList.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            (v as? ViewGroup)?.let { cleanSpringList(it) }
        }
    }

    private fun scheduleSweep(root: View) {
        val r = Runnable { sweep(root) }
        root.post(r)
        mainHandler.postDelayed(r, 250)
        mainHandler.postDelayed(r, 850)
    }

    private fun sweep(node: View?) {
        if (node == null) return
        val cls = node.javaClass.name
        if (cls == CLS_SPRING_LIST && node is ViewGroup) {
            ensureObserved(node)
            cleanSpringList(node)
            return
        }
        if (node is ViewGroup) {
            for (i in 0 until node.childCount) {
                sweep(node.getChildAt(i))
            }
        }
    }

    internal fun cleanSpringList(springList: ViewGroup) {
        val hr = hideRecommend()
        val hb = hideBanner()
        for (i in 0 until springList.childCount) {
            val child = springList.getChildAt(i) ?: continue
            when {
                containsClass(child, CLS_PRODUCT_LIST) -> {
                    if (hr) {
                        collapseView(child, "个人中心商品推荐")
                        findByClass(child, CLS_PRODUCT_LIST)?.visibility = View.GONE
                        HookState.hit(F_MINE)
                    } else if (child.visibility == View.GONE && child.tag == "pureshop_hidden") {
                        restoreView(child)
                    }
                }
                hasDesc(child, "广告图") -> {
                    if (hb) {
                        collapseView(child, "个人中心广告横幅")
                        HookState.hit(F_MINE)
                    } else if (child.visibility == View.GONE && child.tag == "pureshop_hidden") {
                        restoreView(child)
                    }
                }
                containsClass(child, CLS_OTHER_LIST) -> {
                    bindSettingsTrigger(child)
                }
            }
        }
    }

    private fun bindSettingsTrigger(node: View?) {
        if (node == null) return
        if (!boundSettings.containsKey(node) && node.isClickable) {
            val cd = node.contentDescription
            if (cd != null && cd.toString().trim() == "设置") {
                boundSettings[node] = true
                node.isLongClickable = true
                node.setOnLongClickListener { v ->
                    val act = findActivity(v.context)
                    if (act != null) {
                        FloatingEntry.showPanel(act)
                        HookState.hit(F_SETTING)
                        true
                    } else {
                        false
                    }
                }
                State.log("已绑定拼多多「个人中心-设置」长按打开模块面板")
            }
        }
        if (node is ViewGroup) {
            for (i in 0 until node.childCount) {
                bindSettingsTrigger(node.getChildAt(i))
            }
        }
    }

    private fun collapseView(v: View, reason: String) {
        var changed = v.visibility != View.GONE
        val lp = v.layoutParams
        if (lp != null && lp.height != 0) {
            lp.height = 0
            v.layoutParams = lp
            changed = true
        }
        v.tag = "pureshop_hidden"
        v.visibility = View.GONE
        v.alpha = 0f
        if (changed) {
            v.requestLayout()
            State.log("已隐藏拼多多$reason")
        }
    }

    private fun restoreView(v: View) {
        v.tag = null
        v.visibility = View.VISIBLE
        v.alpha = 1f
        val lp = v.layoutParams
        if (lp != null && lp.height == 0) {
            lp.height = ViewGroup.LayoutParams.WRAP_CONTENT
            v.layoutParams = lp
        }
        v.requestLayout()
    }

    internal fun containsClass(node: View?, targetCls: String): Boolean =
        findByClass(node, targetCls) != null

    internal fun findByClass(node: View?, targetCls: String): View? {
        if (node == null) return null
        if (node.javaClass.name == targetCls) return node
        if (node is ViewGroup) {
            for (i in 0 until node.childCount) {
                val r = findByClass(node.getChildAt(i), targetCls)
                if (r != null) return r
            }
        }
        return null
    }

    private fun hasDesc(node: View?, target: String): Boolean {
        if (node == null) return false
        val cd = node.contentDescription
        if (cd != null && cd.toString().trim() == target) return true
        if (node is ViewGroup) {
            for (i in 0 until node.childCount) {
                if (hasDesc(node.getChildAt(i), target)) return true
            }
        }
        return false
    }

    private fun findActivity(ctx: Context?): Activity? {
        val cur = State.currentActivity.get()
        if (cur != null && !cur.isFinishing) return cur
        if (ctx is Activity) return ctx
        if (ctx is ContextWrapper) {
            val base = ctx.baseContext
            if (base != ctx) return findActivity(base)
        }
        return null
    }

    private fun getFragmentView(frag: Any?): View? {
        if (frag == null) return null
        var c: Class<*>? = frag.javaClass
        while (c != null && c != Any::class.java) {
            try {
                val gv = c.getDeclaredMethod("getView")
                gv.isAccessible = true
                return gv.invoke(frag) as? View
            } catch (_: NoSuchMethodException) {
                c = c.superclass
            } catch (_: Throwable) {
                return null
            }
        }
        return null
    }
}
