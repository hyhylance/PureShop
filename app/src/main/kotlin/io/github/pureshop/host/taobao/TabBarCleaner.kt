package io.github.pureshop.host.taobao

import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.ViewAnimator
import io.github.libxposed.api.XposedModule
import io.github.pureshop.core.HookKit
import io.github.pureshop.core.HookState
import io.github.pureshop.core.PrefsStore
import io.github.pureshop.core.ReflectUtil
import io.github.pureshop.core.State
import io.github.pureshop.ui.FloatingBarController
import java.util.Collections
import java.util.WeakHashMap

/**
 * Bottom navigation tab declutter and badge/red-dot suppressor for Taobao 10.70.30.
 *
 * Root-cause fix (v0.3.2): dynamic campaign/live icons (mIconForegroundView, e.g. circular promo
 * avatar) and badges (mMessageView) can attach to or update on a hidden tab AFTER updateStyle(),
 * and can still draw over neighboring tabs when clipChildren=false or leak numeric badge text into
 * title discovery. We now resolve titles strictly from mTitle / mTitleView / mNavigationTab,
 * block setForegroundView() on hidden tabs, and re-enforce GONE on the tab AND all its subviews.
 */
object TabBarCleaner {
    const val F_TAB = "tabbar"
    const val F_BADGE = "tab_badge"

    private const val CLS_INDICATOR = "com.taobao.tao.navigation.NavigationTabIndicatorView"
    private const val CLS_HOST = "com.taobao.tao.navigation.TBFragmentTabHost"
    private const val CLS_TURBO_ICON = "com.taobao.android.turbo.service.redpoint.tabicon.TabIconDisplayManager"
    private const val CLS_LTV_ICON = "com.taobao.android.turbo.service.redpoint.tabicon.LTVTabIconManager"
    private val discovered: MutableSet<String> = Collections.synchronizedSet(LinkedHashSet())
    private val protectedTitles = setOf("淘宝", "首页", "我的淘宝", "我的")
    private val viewTitles = WeakHashMap<View, String>()

    @JvmStatic
    fun install(module: XposedModule, cl: ClassLoader) {
        val cls = HookKit.loadClass(cl, CLS_INDICATOR)
        if (cls == null) {
            HookState.failed(F_TAB, "底栏 Tab 精简", "NavigationTabIndicatorView", "类不存在")
            HookState.failed(F_BADGE, "底栏红点隐藏", "NavigationTabIndicatorView", "类不存在")
            return
        }

        // 1. Tab discovery & visibility enforcement on updateStyle
        for (m in HookKit.findAllByName(cls, "updateStyle")) {
            HookKit.installMethod(module, F_TAB, "底栏 Tab 精简", "updateStyle/${m.parameterCount}", m) { chain ->
                val res = chain.proceed()
                try {
                    HookState.entry(F_TAB)
                    val self = chain.thisObject as? View
                    if (self != null) {
                        val model = if (chain.args.isEmpty()) null else chain.getArg(0)
                        enforceView(self, model, true)
                    }
                } catch (_: Throwable) {
                }
                res
            }
        }

        // 2. Intercept setForegroundView(...) so dynamic promo circles never mount on hidden tabs
        var fgIdx = 0
        for (m in HookKit.findAllByName(cls, "setForegroundView")) {
            if (m.returnType != Void.TYPE) continue
            HookKit.installMethod(module, F_TAB, "底栏 Tab 精简", "setForegroundView-${fgIdx++}", m) { chain ->
                try {
                    val v = chain.thisObject as? View
                    if (v != null) {
                        val title = resolveTitle(v, null)
                        if (title.isNotEmpty() && isHiddenTab(title) && !v.isSelected) {
                            HookState.hit(F_TAB)
                            hideAllSubviews(v)
                            v.visibility = View.GONE
                            hideSiblingTurboOverlay(v)
                            // Post one extra sweep in case the sibling overlay is attached right after setForegroundView
                            v.post { hideSiblingTurboOverlay(v) }
                            State.log("已阻止隐藏 Tab 挂载前景图标: $title")
                            return@installMethod null
                        }
                    }
                } catch (_: Throwable) {
                }
                chain.proceed()
            }
        }

        // 3. Re-enforce hidden state after updateForegroundView / updateIndicatorView / updateMessage / onAttachedToWindow
        for (name in arrayOf("updateForegroundView", "updateIndicatorView", "updateMessage", "updateMessageView", "onAttachedToWindow")) {
            for (m in HookKit.findAllByName(cls, name)) {
                HookKit.installMethod(module, F_TAB, "底栏 Tab 精简", "$name/${m.parameterCount}", m) { chain ->
                    val res = chain.proceed()
                    try {
                        val self = chain.thisObject as? View
                        if (self != null) {
                            enforceView(self, null, false)
                        }
                    } catch (_: Throwable) {
                    }
                    res
                }
            }
        }

        // 4. Host-level sweep whenever TBFragmentTabHost updates its indicator views
        val hostCls = HookKit.loadClass(cl, CLS_HOST)
        if (hostCls != null) {
            for (name in arrayOf("updateTabWidgetIndicatorViews", "updateTabWidgetStyle", "updateTabHost")) {
                for (m in HookKit.findAllByName(hostCls, name)) {
                    HookKit.installMethod(module, F_TAB, "底栏 Tab 精简", "host_$name/${m.parameterCount}", m) { chain ->
                        val res = chain.proceed()
                        try {
                            val host = chain.thisObject as? ViewGroup
                            if (host != null) {
                                sweepTabIndicators(host)
                                FloatingBarController.attachOrUpdate(host)
                                FloatingBarController.notifySelection(host)
                            }
                        } catch (_: Throwable) {
                        }
                        res
                    }
                }
            }
        }

        // 5. Red-dot / badge suppression on updateMessageViewVisibility(boolean)
        val visM = ReflectUtil.findMethod(cls, "updateMessageViewVisibility", Boolean::class.javaPrimitiveType!!)
        if (visM != null) {
            HookKit.installMethod(module, F_BADGE, "底栏红点隐藏", "updateMessageViewVisibility", visM) { chain ->
                try {
                    HookState.entry(F_BADGE)
                    val self = chain.thisObject as? View
                    val hideForTab = if (self != null) {
                        val t = resolveTitle(self, null)
                        t.isNotEmpty() && isHiddenTab(t)
                    } else {
                        false
                    }
                    if (hideForTab || PrefsStore.getBool(State.appContext, State.KEY_HIDE_TAB_BADGE, false)) {
                        if (chain.getArg(0) == true) {
                            HookState.hit(F_BADGE)
                            return@installMethod chain.proceed(arrayOf<Any?>(false))
                        }
                    }
                } catch (_: Throwable) {
                }
                chain.proceed()
            }
        } else {
            HookState.failed(F_BADGE, "底栏红点隐藏", "updateMessageViewVisibility", "方法不存在")
        }

        // 6. Block Turbo/视频 tab's separate floating ViewAnimator overlay (added as sibling of TBFragmentTabHost)
        hookTurboTabOverlay(module, cl)
    }

    private fun hookTurboTabOverlay(module: XposedModule, cl: ClassLoader) {
        val turboCls = HookKit.loadClass(cl, CLS_TURBO_ICON)
        if (turboCls == null) {
            HookState.failed(F_TAB, "底栏 Tab 精简", "TabIconDisplayManager", "类不存在")
        } else {
            // Void entry points: suppress entirely when 视频 is hidden
            val voidTargets = arrayOf(
                "A" to 2, "B" to 2, "G" to 0, "H" to 0, "J" to 0,
                "M" to 2, "N" to 3, "Q" to 4, "R" to 4, "T" to 4,
                "X" to 1, "Z" to 3, "a" to 3, "d" to 3, "f" to 3,
                "k" to 3, "u" to 0
            )
            for ((n, pc) in voidTargets) {
                for (m in HookKit.findAllByName(turboCls, n)) {
                    if (m.returnType != Void.TYPE || m.parameterCount != pc) continue
                    val label = "turbo_$n/$pc"
                    HookKit.installMethod(module, F_TAB, "底栏 Tab 精简", label, m) { chain ->
                        try {
                            HookState.entry(F_TAB)
                            if (isHidden("视频")) {
                                HookState.hit(F_TAB)
                                State.log("已拦截视频 Tab 悬浮层: $label")
                                return@installMethod null
                            }
                        } catch (_: Throwable) {
                        }
                        chain.proceed()
                    }
                }
            }
            // View-returning builders (P/S): never return null (avoid addView(null) NPE), collapse to GONE instead
            for (n in arrayOf("P", "S")) {
                for (m in HookKit.findAllByName(turboCls, n)) {
                    if (!View::class.java.isAssignableFrom(m.returnType) || m.parameterCount != 5) continue
                    val label = "turbo_$n/5"
                    HookKit.installMethod(module, F_TAB, "底栏 Tab 精简", label, m) { chain ->
                        val res = chain.proceed()
                        try {
                            HookState.entry(F_TAB)
                            if (isHidden("视频") && res is View) {
                                res.visibility = View.GONE
                                val lp = res.layoutParams
                                if (lp != null) {
                                    lp.width = 0
                                    lp.height = 0
                                }
                                HookState.hit(F_TAB)
                                State.log("已折叠视频 Tab 悬浮视图: $label")
                            }
                        } catch (_: Throwable) {
                        }
                        res
                    }
                }
            }
        }
        val ltvCls = HookKit.loadClass(cl, CLS_LTV_ICON)
        if (ltvCls != null) {
            for (m in HookKit.findAllByName(ltvCls, "u")) {
                if (m.returnType != Void.TYPE || m.parameterCount != 1) continue
                HookKit.installMethod(
                    module, F_TAB, "底栏 Tab 精简", "ltv_u/1", m,
                    HookKit.skipVoid(
                        F_TAB, m,
                        { isHidden("视频") },
                        "已阻止视频 Tab 角标刷新: ltv_u"
                    )
                )
            }
        }
    }

    /**
     * Walks up from any NavigationTabIndicatorView / TBFragmentTabHost to find TBFragmentTabHost's
     * parent, then hides any sibling FrameLayout containing a ViewAnimator (unique to TabIconDisplayManager).
     */
    private fun hideSiblingTurboOverlay(start: View?) {
        if (start == null || !isHidden("视频")) return
        try {
            var cur: View? = start
            var tabHost: View? = null
            var depth = 0
            while (depth < 8 && cur != null) {
                if (CLS_HOST == cur.javaClass.name) {
                    tabHost = cur
                    break
                }
                cur = cur.parent as? View
                depth++
            }
            val hostParent = tabHost?.parent as? ViewGroup ?: return
            for (i in 0 until hostParent.childCount) {
                val sibling = hostParent.getChildAt(i)
                if (sibling == null || sibling === tabHost || sibling !is FrameLayout) continue
                if (hasDescendantViewAnimator(sibling)) {
                    val changed = sibling.visibility != View.GONE
                    sibling.visibility = View.GONE
                    val lp = sibling.layoutParams
                    if (lp != null && (lp.width != 0 || lp.height != 0)) {
                        lp.width = 0
                        lp.height = 0
                        sibling.layoutParams = lp
                    }
                    if (changed) {
                        HookState.hit(F_TAB)
                        State.log("已隐藏视频 Tab 独立悬浮容器: ${sibling.javaClass.simpleName}")
                    }
                }
            }
        } catch (_: Throwable) {
        }
    }

    private fun hasDescendantViewAnimator(v: View?): Boolean {
        if (v is ViewAnimator) return true
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) {
                if (hasDescendantViewAnimator(v.getChildAt(i))) return true
            }
        }
        return false
    }

    private fun sweepTabIndicators(root: ViewGroup?) {
        if (root == null) return
        hideSiblingTurboOverlay(root)
        for (i in 0 until root.childCount) {
            val child = root.getChildAt(i) ?: continue
            if (CLS_INDICATOR == child.javaClass.name) {
                enforceView(child, null, false)
            } else if (child is ViewGroup) {
                sweepTabIndicators(child)
            }
        }
    }

    private fun enforceView(v: View, tabModel: Any?, logOnHide: Boolean) {
        val title = resolveTitle(v, tabModel)
        if (title.isEmpty()) return
        discovered.add(title)
        if (title in protectedTitles) return

        val hidden = isHidden(title)
        if (hidden && v.isSelected) return
        if (hidden) {
            val changed = v.visibility != View.GONE
            hideAllSubviews(v)
            if ("视频" == title) hideSiblingTurboOverlay(v)
            if (changed) {
                v.visibility = View.GONE
                HookState.hit(F_TAB)
                if (logOnHide) State.log("已隐藏底栏 Tab: $title")
            }
        } else if (v.visibility == View.GONE) {
            v.visibility = View.VISIBLE
            showCoreSubviews(v)
        }
    }

    private fun hideAllSubviews(indicator: View) {
        // Hide foreground promo overlay, icon, title, and message badge explicitly
        for (fn in arrayOf("mIconForegroundView", "mIconView", "mTitleView", "mMessageView")) {
            val cv = ReflectUtil.getFieldValue(indicator, fn) as? View ?: continue
            if (cv.visibility != View.GONE) cv.visibility = View.GONE
            // Detach floating promo overlay if it's still attached
            if ("mIconForegroundView" == fn && cv.parent is ViewGroup) {
                try {
                    (cv.parent as ViewGroup).removeView(cv)
                } catch (_: Throwable) {
                }
            }
        }
    }

    private fun showCoreSubviews(indicator: View) {
        for (fn in arrayOf("mIconView", "mTitleView")) {
            val cv = ReflectUtil.getFieldValue(indicator, fn) as? View
            cv?.visibility = View.VISIBLE
        }
    }

    private fun resolveTitle(v: View, tabModel: Any?): String {
        // 1. Direct mTitle field on NavigationTabIndicatorView (survives dynamic foreground icon!)
        val mt = ReflectUtil.getFieldValue(v, "mTitle")
        var candidate = cleanTitle(mt)
        if (candidate.isNotEmpty()) {
            cacheTitle(v, candidate)
            return candidate
        }
        // 2. Direct mTitleView TextView (never touches mMessageView badge!)
        val tv = ReflectUtil.getFieldValue(v, "mTitleView")
        if (tv is TextView) {
            candidate = cleanTitle(tv.text)
            if (candidate.isNotEmpty()) {
                cacheTitle(v, candidate)
                return candidate
            }
        }
        // 3. Cached title for this View instance
        synchronized(viewTitles) {
            val cached = viewTitles[v]
            if (!cached.isNullOrEmpty()) return cached
        }
        // 4. Tab model passed to updateStyle or stored in mNavigationTab
        val model = tabModel ?: ReflectUtil.getFieldValue(v, "mNavigationTab")
        if (model != null) {
            for (fn in arrayOf("a", "b", "f", "i", "j")) {
                candidate = cleanTitle(ReflectUtil.getFieldValue(model, fn))
                if (candidate.isNotEmpty()) {
                    cacheTitle(v, candidate)
                    return candidate
                }
            }
        }
        return ""
    }

    private fun cleanTitle(raw: Any?): String {
        if (raw == null) return ""
        val s = raw.toString().trim()
        if (s.isEmpty() || s.length > 8) return ""
        if (s.startsWith("http") || s.contains("/") || s.contains(":")) return ""
        // Reject pure digits / badge counts like "1", "27", "99+"
        val hasNonDigit = s.any { !it.isDigit() && it != '+' }
        return if (hasNonDigit) s else ""
    }

    private fun cacheTitle(v: View, title: String) {
        synchronized(viewTitles) {
            viewTitles[v] = title
        }
    }

    private fun isHiddenTab(title: String): Boolean =
        title !in protectedTitles && isHidden(title)

    @JvmStatic
    fun isHidden(title: String?): Boolean = title != null && hiddenTabs().contains(title)

    @JvmStatic
    fun hiddenTabs(): Set<String> {
        val out = HashSet<String>()
        val raw = PrefsStore.getString(State.appContext, State.KEY_HIDDEN_TABS, "")
        if (raw.isNotEmpty()) {
            for (s in raw.split(Regex("[,，\\r\\n]+"))) {
                val t = s.trim()
                if (t.isNotEmpty() && t !in protectedTitles) out.add(t)
            }
        }
        return out
    }

    @JvmStatic
    fun setHidden(title: String?, hide: Boolean) {
        val trimmed = title?.trim() ?: return
        if (trimmed.isEmpty() || trimmed in protectedTitles) return
        val set = hiddenTabs().toMutableSet()
        if (hide) set.add(trimmed) else set.remove(trimmed)
        PrefsStore.putString(State.appContext, State.KEY_HIDDEN_TABS, set.joinToString(","))
    }

    @JvmStatic
    fun discoveredTabs(): List<String> = synchronized(discovered) { ArrayList(discovered) }

    @JvmStatic
    fun isProtected(title: String?): Boolean = title != null && title in protectedTitles
}
