package io.github.pureshop.host.jd

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import io.github.libxposed.api.XposedModule
import io.github.pureshop.core.FloatingEntry
import io.github.pureshop.core.HookKit
import io.github.pureshop.core.HookState
import io.github.pureshop.core.PrefsStore
import io.github.pureshop.core.State
import java.lang.reflect.Method
import java.util.WeakHashMap

/**
 * JD「我的」page cleaner:
 * - Individually hides「推荐」,「潮流好货」, and「点评」tabs inside PersonalRecommendContentLayout.
 * - When all 3 are hidden, collapses PersonalRecommendContentLayout cleanly to 0 height and skips
 *   recommend data requests.
 * - Binds long-press on top-right「设置」(id=cb, contentDescription="设置") to open PureShop panel
 *   without affecting normal tap.
 */
object JdMineCleaner {
    private const val F_MINE = "jd_mine"
    private const val F_SETTING = "jd_settings_trigger"
    private const val CLS_PERSONAL_FRAG = "com.jd.lib.personal.view.fragment.JDPersonalFragment"
    private const val CLS_REC_LAYOUT = "com.jingdong.common.recommend.ui.personal.PersonalRecommendContentLayout"
    private const val CLS_TAB_SLIDING = "com.jingdong.common.recommend.ui.personal.PersonalTabSliding"
    private val mainHandler = Handler(Looper.getMainLooper())
    private val boundSettings = WeakHashMap<View, Boolean>()

    @JvmStatic
    fun install(module: XposedModule, cl: ClassLoader) {
        hookPersonalFragment(module, cl)
        hookPersonalRecommendLayout(module, cl)
        hookPersonalTabSliding(module, cl)
    }

    private fun hideRecommend(): Boolean =
        PrefsStore.getBool(State.appContext, State.KEY_HIDE_JD_MINE_RECOMMEND, true)

    private fun hideTrend(): Boolean =
        PrefsStore.getBool(State.appContext, State.KEY_HIDE_JD_MINE_TREND, true)

    private fun hideReview(): Boolean =
        PrefsStore.getBool(State.appContext, State.KEY_HIDE_JD_MINE_REVIEW, true)

    private fun hideAllTabs(): Boolean = hideRecommend() && hideTrend() && hideReview()

    private fun shouldHideTabLabel(label: String?): Boolean {
        if (label.isNullOrEmpty()) return false
        if (hideRecommend() && label.contains("推荐")) return true
        if (hideTrend() && label.contains("潮流好货")) return true
        if (hideReview() && label.contains("点评")) return true
        return false
    }

    private fun hookPersonalFragment(module: XposedModule, cl: ClassLoader) {
        try {
            val frag = cl.loadClass(CLS_PERSONAL_FRAG)
            for (m in frag.declaredMethods) {
                val n = m.name
                if ((n == "onResume" || n == "onViewCreated" || n == "onHiddenChanged")
                    && m.returnType == Void.TYPE
                ) {
                    HookKit.installMethod(module, F_MINE, "我的京东净化", "JDPersonalFragment#$n", m) { chain ->
                        val res = chain.proceed()
                        val root = getFragmentView(chain.thisObject)
                        if (root != null) {
                            scheduleSweep(root)
                        }
                        res
                    }
                }
            }
        } catch (t: Throwable) {
            HookState.failed(F_MINE, "我的京东净化", "JDPersonalFragment", t.javaClass.simpleName)
        }
    }

    private fun hookPersonalRecommendLayout(module: XposedModule, cl: ClassLoader) {
        try {
            val rec = cl.loadClass(CLS_REC_LAYOUT)
            for (m in rec.declaredMethods) {
                val n = m.name
                if ((n == "loadRecommendData" || n == "loadRecommendDataNew"
                        || n == "loadRecommendSourceExtData" || n == "getRecommendSuccess")
                    && m.returnType == Void.TYPE
                ) {
                    HookKit.installMethod(module, F_MINE, "我的京东净化", "PersonalRec#$n", m) { chain ->
                        if (hideAllTabs()) {
                            (chain.thisObject as? View)?.let { collapseView(it) }
                            HookState.hit(F_MINE)
                            return@installMethod null
                        }
                        val res = chain.proceed()
                        (chain.thisObject as? View)?.let { v ->
                            v.post { applyOnRecommendLayout(v) }
                        }
                        res
                    }
                } else if (n == "settingSlidingTab" && m.returnType == Void.TYPE) {
                    HookKit.installMethod(module, F_MINE, "我的京东净化", "PersonalRec#settingSlidingTab", m) { chain ->
                        val res = chain.proceed()
                        (chain.thisObject as? View)?.let { v ->
                            v.post { applyOnRecommendLayout(v) }
                            mainHandler.postDelayed({ applyOnRecommendLayout(v) }, 250)
                        }
                        res
                    }
                }
            }
            // Also collapse height in onMeasure when all 3 are hidden
            try {
                val om = rec.getDeclaredMethod("onMeasure", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
                HookKit.installMethod(module, F_MINE, "我的京东净化", "PersonalRec#onMeasure", om) { chain ->
                    val v = chain.thisObject as? View
                    if (hideAllTabs() && v != null) {
                        v.visibility = View.GONE
                        forceZeroMeasured(v, (chain.getArg(0) as? Int) ?: 0)
                        return@installMethod null
                    }
                    chain.proceed()
                }
            } catch (_: NoSuchMethodException) {
                // onMeasure inherited from RecommendContentLayout / ViewGroup — handled via LayoutParams & parent sweep
            }
        } catch (t: Throwable) {
            HookState.failed(F_MINE, "我的京东净化", "PersonalRecommendContentLayout", t.javaClass.simpleName)
        }

        // Hook inherited onMeasure on RecommendContentLayout guarded by class check
        runCatching {
            val baseRec = cl.loadClass("com.jingdong.common.recommend.ui.RecommendContentLayout")
            val om = findMethodUp(baseRec, "onMeasure", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
            if (om != null && om.declaringClass != View::class.java && om.declaringClass != ViewGroup::class.java) {
                HookKit.installMethod(module, F_MINE, "我的京东净化", "RecommendContentLayout#onMeasure", om) { chain ->
                    val v = chain.thisObject as? View
                    if (v != null && CLS_REC_LAYOUT == v.javaClass.name && hideAllTabs()) {
                        v.visibility = View.GONE
                        forceZeroMeasured(v, (chain.getArg(0) as? Int) ?: 0)
                        return@installMethod null
                    }
                    chain.proceed()
                }
            }
        }
    }

    private fun hookPersonalTabSliding(module: XposedModule, cl: ClassLoader) {
        try {
            val sliding = cl.loadClass(CLS_TAB_SLIDING)
            for (m in sliding.declaredMethods) {
                val n = m.name
                if ((n == "addTab" || n == "notifyDataSetChanged" || n == "setHomeTab")
                    && m.returnType == Void.TYPE
                ) {
                    HookKit.installMethod(module, F_MINE, "我的京东净化", "PersonalTabSliding#$n", m) { chain ->
                        val res = chain.proceed()
                        (chain.thisObject as? View)?.let { v ->
                            v.post { filterPersonalTabs(v) }
                        }
                        res
                    }
                }
            }
        } catch (t: Throwable) {
            HookState.failed(F_MINE, "我的京东净化", "PersonalTabSliding", t.javaClass.simpleName)
        }
    }

    private fun scheduleSweep(root: View) {
        val r = Runnable { sweep(root) }
        root.post(r)
        mainHandler.postDelayed(r, 300)
        mainHandler.postDelayed(r, 900)
    }

    private fun sweep(node: View?) {
        if (node == null) return
        val cls = node.javaClass.name
        if (CLS_REC_LAYOUT == cls) {
            applyOnRecommendLayout(node)
        } else if (CLS_TAB_SLIDING == cls) {
            filterPersonalTabs(node)
        }
        bindSettingsTriggerIfMatch(node)
        if (node is ViewGroup) {
            for (i in 0 until node.childCount) {
                sweep(node.getChildAt(i))
            }
        }
    }

    private fun applyOnRecommendLayout(recLayout: View?) {
        if (recLayout == null) return
        if (hideAllTabs()) {
            collapseView(recLayout)
            HookState.hit(F_MINE)
            return
        }
        if (recLayout.visibility != View.VISIBLE) {
            recLayout.visibility = View.VISIBLE
        }
        val sliding = findByClass(recLayout, CLS_TAB_SLIDING)
        if (sliding != null) {
            filterPersonalTabs(sliding)
        }
    }

    private fun filterPersonalTabs(sliding: View) {
        if (sliding !is ViewGroup) return
        if (hideAllTabs()) {
            var p = sliding.parent
            while (p is View) {
                if (CLS_REC_LAYOUT == p.javaClass.name) {
                    collapseView(p)
                    break
                }
                p = p.parent
            }
            return
        }
        // PersonalTabSliding extends PagerSlidingTabStrip (HorizontalScrollView) -> LinearLayout tab container
        val container = if (sliding.childCount == 1 && sliding.getChildAt(0) is ViewGroup) {
            sliding.getChildAt(0) as ViewGroup
        } else {
            sliding
        }
        var visibleCount = 0
        var firstVisible: View? = null
        var selectedWasHidden = false
        for (i in 0 until container.childCount) {
            val tab = container.getChildAt(i) ?: continue
            val label = extractLabel(tab)
            if (label.isEmpty()) continue
            val hide = shouldHideTabLabel(label)
            if (hide) {
                if (tab.isSelected) selectedWasHidden = true
                if (tab.visibility != View.GONE) {
                    tab.visibility = View.GONE
                    HookState.hit(F_MINE)
                    State.log("已隐藏京东我的标签: $label")
                }
            } else {
                if (tab.visibility != View.VISIBLE) tab.visibility = View.VISIBLE
                if (firstVisible == null) firstVisible = tab
                visibleCount++
            }
        }
        if (selectedWasHidden && firstVisible != null) {
            firstVisible.performClick()
        }
        if (visibleCount == 0 && (hideRecommend() || hideTrend() || hideReview())) {
            var p = sliding.parent
            while (p is View) {
                if (CLS_REC_LAYOUT == p.javaClass.name) {
                    collapseView(p)
                    break
                }
                p = p.parent
            }
        }
    }

    private fun collapseView(v: View?) {
        if (v == null) return
        v.visibility = View.GONE
        v.alpha = 0f
        v.layoutParams?.let { lp ->
            if (lp.height != 0) {
                lp.height = 0
                v.layoutParams = lp
            }
        }
        v.requestLayout()
    }

    private fun bindSettingsTriggerIfMatch(v: View) {
        if (boundSettings.containsKey(v)) return
        val cd = v.contentDescription
        if (cd == null || "设置" != cd.toString().trim()) return
        if (!v.isClickable) return
        // Verify it sits inside top-right title area (matches com.jd.lib.personal.feature:id/cb)
        val loc = IntArray(2)
        v.getLocationOnScreen(loc)
        val dm = v.resources.displayMetrics
        if (loc[0] < dm.widthPixels / 2 && loc[1] > dm.heightPixels / 3) return
        var entry = ""
        runCatching {
            if (v.id != View.NO_ID) entry = v.resources.getResourceEntryName(v.id)
        }
        if ("cb" != entry && loc[1] > dm.heightPixels / 4) return

        boundSettings[v] = true
        v.isLongClickable = true
        v.setOnLongClickListener { view ->
            val act = findActivity(view.context)
            if (act != null) {
                FloatingEntry.showPanel(act)
                HookState.hit(F_SETTING)
                true
            } else {
                false
            }
        }
        State.log("已绑定京东「我的-设置」长按打开模块面板")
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

    private fun findByClass(node: View?, targetCls: String): View? {
        if (node == null) return null
        if (targetCls == node.javaClass.name) return node
        if (node is ViewGroup) {
            for (i in 0 until node.childCount) {
                val r = findByClass(node.getChildAt(i), targetCls)
                if (r != null) return r
            }
        }
        return null
    }

    private fun extractLabel(v: View): String {
        val sb = StringBuilder()
        val cd = v.contentDescription
        if (!cd.isNullOrEmpty()) sb.append(cd).append(' ')
        if (v is TextView) {
            val tx = v.text
            if (tx != null) sb.append(tx).append(' ')
        } else if (v is ViewGroup) {
            for (i in 0 until v.childCount) {
                val child = v.getChildAt(i) ?: continue
                sb.append(extractLabel(child)).append(' ')
            }
        }
        return sb.toString().trim()
    }

    private fun getFragmentView(frag: Any?): View? {
        if (frag == null) return null
        return runCatching {
            val gv = findMethodUp(frag.javaClass, "getView")
            gv?.invoke(frag) as? View
        }.getOrNull()
    }

    private fun forceZeroMeasured(v: View, widthSpec: Int) {
        runCatching {
            val sm = View::class.java.getDeclaredMethod(
                "setMeasuredDimension",
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType
            )
            sm.isAccessible = true
            sm.invoke(v, View.MeasureSpec.getSize(widthSpec), 0)
        }
    }

    private fun findMethodUp(cls: Class<*>, name: String, vararg params: Class<*>?): Method? {
        var c: Class<*>? = cls
        while (c != null && c != Any::class.java) {
            try {
                val m = c.getDeclaredMethod(name, *params)
                m.isAccessible = true
                return m
            } catch (_: NoSuchMethodException) {
                c = c.superclass
            }
        }
        return null
    }
}
