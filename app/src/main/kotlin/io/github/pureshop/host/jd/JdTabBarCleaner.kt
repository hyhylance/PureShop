package io.github.pureshop.host.jd

import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import io.github.libxposed.api.XposedModule
import io.github.pureshop.core.HookKit
import io.github.pureshop.core.HookState
import io.github.pureshop.core.PrefsStore
import io.github.pureshop.core.State
import io.github.pureshop.ui.FloatingBarController
import java.lang.reflect.Method
import java.util.WeakHashMap
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * JD bottom navigation bar cleaner:
 * - Discovers AiNavigationButton tabs (首页 / 逛 / 消息 / 购物车 / 我的)
 * - Hides user-selected tabs (protects 首页 and 我的)
 * - Hides AiRedPointView badges
 * - Optionally hides「东东AI入口」(AIJoyContent) floating button
 */
object JdTabBarCleaner {
    private const val F_TAB = "jd_tabbar"
    private const val F_BADGE = "jd_badge"
    private const val CLS_NAV_FRAG = "com.jingdong.app.mall.navigationbar.JDNavigationFragment"
    private const val CLS_NAV_BOX = "com.jingdong.app.mall.navigationbar.refactor.view.NavBoxContainer"
    private const val CLS_NAV_GROUP = "com.jingdong.app.mall.navigationbar.refactor.view.AiNavigationGroup"
    private const val CLS_NAV_SHADOW = "com.jingdong.app.mall.navigationbar.refactor.view.AiTabSelectShadow"
    private const val CLS_NAV_BTN = "com.jingdong.app.mall.navigationbar.refactor.view.AiNavigationButton"
    private const val CLS_RED_POINT = "com.jingdong.app.mall.navigationbar.refactor.view.AiRedPointView"
    private val protectedTabs = setOf("首页", "我的")
    private val discovered = LinkedHashSet<String>()
    private val observed = WeakHashMap<View, Boolean>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val commaSuffixRegex = Regex("[,，].*$")
    private val badgeNumberRegex = Regex("\\d+\\+?")

    @JvmStatic
    fun install(module: XposedModule, cl: ClassLoader) {
        hookNavFragment(module, cl)
        hookNavBox(module, cl)
        hookNavGroup(module, cl)
        hookNavButton(module, cl)
        hookRedPoint(module, cl)
        hookAiJoyContent(module, cl)
    }

    /** Size NavBoxContainer before its first draw pass (no global RelativeLayout/View hook overhead). */
    private fun hookNavBox(module: XposedModule, cl: ClassLoader) {
        runCatching {
            val box = cl.loadClass(CLS_NAV_BOX)
            for (m in box.declaredMethods) {
                if (m.name == "a" && m.parameterCount == 1 && m.parameterTypes[0] == Boolean::class.javaPrimitiveType) {
                    HookKit.installMethod(module, F_TAB, "底栏净化", "NavBoxContainer#a", m) { chain ->
                        val res = chain.proceed()
                        (chain.thisObject as? ViewGroup)?.let { FloatingBarController.preSizeJdBar(it) }
                        res
                    }
                }
            }
        }
        runCatching {
            val nf = cl.loadClass(CLS_NAV_FRAG)
            for (m in nf.declaredMethods) {
                val n = m.name
                if ((n == "onViewCreated" || n == "onCreateView") && m.parameterCount >= 2) {
                    HookKit.installMethod(module, F_TAB, "底栏净化", "JDNavigationFragment#$n", m) { chain ->
                        val res = chain.proceed()
                        val v = (res as? View) ?: getFragmentView(chain.thisObject)
                        if (v != null) {
                            val box = findByClass(v, CLS_NAV_BOX) as? ViewGroup
                            if (box != null) {
                                FloatingBarController.preSizeJdBar(box)
                                applyOnRoot(v)
                            }
                        }
                        res
                    }
                }
            }
        }
    }

    /** Block JD's AIJoyContent from frame 0 so the blank AI circle never flashes on cold start. */
    private fun hookAiJoyContent(module: XposedModule, cl: ClassLoader) {
        runCatching {
            val aj = cl.loadClass("com.jingdong.app.mall.navigationbar.refactor.view.aijoy.AIJoyContent")
            for (m in aj.declaredMethods) {
                val n = m.name
                if ((n == "b" || n == "c" || n == "h" || n == "i" || n == "onViewAdded")
                    && m.returnType == Void.TYPE
                ) {
                    HookKit.installMethod(module, F_TAB, "底栏净化", "AIJoyContent#$n", m) { chain ->
                        if (PrefsStore.getBool(State.appContext, State.KEY_HIDE_JD_AI_FAB, false)) {
                            (chain.thisObject as? View)?.let { v ->
                                v.visibility = View.GONE
                                v.alpha = 0f
                                v.layoutParams?.let { lp ->
                                    if (lp.width != 0 || lp.height != 0) {
                                        lp.width = 0
                                        lp.height = 0
                                        v.layoutParams = lp
                                    }
                                }
                            }
                            if (n == "onViewAdded") {
                                (chain.getArg(0) as? View)?.let { child ->
                                    child.visibility = View.GONE
                                    child.alpha = 0f
                                }
                            }
                            return@installMethod null
                        }
                        chain.proceed()
                    }
                }
            }
        }
    }

    private fun hookNavGroup(module: XposedModule, cl: ClassLoader) {
        try {
            val grp = cl.loadClass(CLS_NAV_GROUP)
            val ol = grp.getDeclaredMethod(
                "onLayout",
                Boolean::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType
            )
            HookKit.installMethod(module, F_TAB, "底栏净化", "AiNavigationGroup#onLayout", ol) { chain ->
                val res = chain.proceed()
                (chain.thisObject as? ViewGroup)?.let { vg ->
                    redistributeVisibleButtons(vg)
                    hideNativeShadowIfGlassOn(vg)
                }
                res
            }
            for (m in grp.declaredMethods) {
                val n = m.name
                if (n == "showSelectShadowForIsland" && m.returnType == Void.TYPE) {
                    HookKit.installMethod(module, F_TAB, "底栏净化", "AiNavigationGroup#showSelectShadow", m) { chain ->
                        if (PrefsStore.getBool(State.appContext, State.KEY_FLOATING_BAR_ENABLED, false)) {
                            (chain.thisObject as? ViewGroup)?.let { hideNativeShadowIfGlassOn(it) }
                            return@installMethod null
                        }
                        chain.proceed()
                    }
                } else if (n == "updateIndicator" && m.returnType == Void.TYPE) {
                    HookKit.installMethod(module, F_TAB, "底栏净化", "AiNavigationGroup#updateIndicator", m) { chain ->
                        if (PrefsStore.getBool(State.appContext, State.KEY_FLOATING_BAR_ENABLED, false)) {
                            (chain.thisObject as? ViewGroup)?.let { hideNativeShadowIfGlassOn(it) }
                            return@installMethod null
                        }
                        chain.proceed()
                    }
                }
            }
        } catch (t: Throwable) {
            HookState.failed(F_TAB, "底栏净化", "AiNavigationGroup", t.javaClass.simpleName)
        }

        // Also block AiTabSelectShadow directly so JD cannot re-show the gray pill underneath our glass droplet
        runCatching {
            val sh = cl.loadClass(CLS_NAV_SHADOW)
            for (m in sh.declaredMethods) {
                val n = m.name
                if ((n == "b" || n == "c" || n == "f" || n == "g" || n == "h" || n == "i")
                    && m.returnType == Void.TYPE
                ) {
                    HookKit.installMethod(module, F_TAB, "底栏净化", "AiTabSelectShadow#$n", m) { chain ->
                        if (PrefsStore.getBool(State.appContext, State.KEY_FLOATING_BAR_ENABLED, false)) {
                            (chain.thisObject as? View)?.let { v ->
                                v.visibility = View.INVISIBLE
                                v.alpha = 0f
                            }
                            return@installMethod null
                        }
                        chain.proceed()
                    }
                }
            }
        }
    }

    private fun hideNativeShadowIfGlassOn(navGroup: ViewGroup) {
        if (!PrefsStore.getBool(State.appContext, State.KEY_FLOATING_BAR_ENABLED, false)) return
        var p = navGroup.parent
        var depth = 0
        while (p is ViewGroup && depth++ < 6) {
            val sh = findByClass(p, CLS_NAV_SHADOW)
            if (sh != null) {
                sh.visibility = View.INVISIBLE
                sh.alpha = 0f
            }
            if (CLS_NAV_BOX == p.javaClass.name) {
                FloatingBarController.preSizeJdBar(p)
                FloatingBarController.attachOrUpdate(FloatingBarController.Mode.JD, p, navGroup, null)
                break
            }
            p = p.parent
        }
    }

    /**
     * When one or more JD bottom tabs (e.g.「逛」) are hidden, AiNavigationGroup still divides width
     * by total tab count (5), leaving an empty slot on the right. Redistribute visible buttons evenly
     * across the full capsule inner width.
     */
    private fun redistributeVisibleButtons(group: ViewGroup) {
        var totalBtns = 0
        val visible = ArrayList<View>()
        for (i in 0 until group.childCount) {
            val ch = group.getChildAt(i) ?: continue
            if (CLS_NAV_BTN != ch.javaClass.name) continue
            totalBtns++
            if (ch.visibility == View.VISIBLE) {
                visible.add(ch)
            }
        }
        val visCount = visible.size
        if (visCount == 0 || visCount >= totalBtns) return
        val gw = group.width
        if (gw <= 0) return

        // Preserve JD's symmetric left/right inner padding (defaults to ~36px each inside 1188px)
        var padL = group.paddingLeft
        var padR = group.paddingRight
        if (padL == 0 && padR == 0) {
            val inset = (9f * group.resources.displayMetrics.density).roundToInt()
            padL = inset
            padR = inset
        }
        val availW = max(1, gw - padL - padR)
        val baseW = availW / visCount
        var curLeft = padL
        for (i in 0 until visCount) {
            val btn = visible[i]
            val targetW = if (i == visCount - 1) padL + availW - curLeft else baseW
            val top = btn.top
            val bottom = btn.bottom
            val h = max(1, bottom - top)
            if (btn.left != curLeft || btn.width != targetW) {
                btn.measure(
                    View.MeasureSpec.makeMeasureSpec(targetW, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)
                )
                btn.layout(curLeft, top, curLeft + targetW, bottom)
            }
            syncRadioWidth(btn, targetW)
            curLeft += targetW
        }
        // Keep floating glass droplet aligned with newly centered selected tab
        var p = group.parent
        var depth = 0
        while (p is ViewGroup && depth++ < 6) {
            if (CLS_NAV_BOX == p.javaClass.name) {
                FloatingBarController.notifySelection(p)
                break
            }
            p = p.parent
        }
    }

    /**
     * JD's NavigationIconView and RedPointView cache their original 5-tab radioWidth (~223px)
     * inside RadioStateDrawable.customWidth. After hiding a tab and widening visible buttons
     * (e.g. to ~278px), update radioWidth so icons & badges stay dead-center above TextView.
     */
    private fun syncRadioWidth(node: View?, width: Int) {
        if (node == null || width <= 0) return
        val cn = node.javaClass.name
        if (cn == "com.jingdong.app.mall.navigationbar.refactor.view.AiNavigationIconView"
            || cn == CLS_RED_POINT
        ) {
            runCatching {
                val m = findMethodHierarchy(node.javaClass, "setRadioWidth", Int::class.javaPrimitiveType)
                if (m != null) {
                    m.isAccessible = true
                    m.invoke(node, width)
                    node.invalidate()
                }
            }
            return
        }
        if (node is ViewGroup) {
            for (i in 0 until node.childCount) {
                syncRadioWidth(node.getChildAt(i), width)
            }
        }
    }

    private fun findMethodHierarchy(cls: Class<*>, name: String, vararg params: Class<*>?): Method? {
        var c: Class<*>? = cls
        while (c != null && c != Any::class.java) {
            try {
                return c.getDeclaredMethod(name, *params)
            } catch (_: NoSuchMethodException) {
                c = c.superclass
            }
        }
        return null
    }

    private fun hookNavFragment(module: XposedModule, cl: ClassLoader) {
        try {
            val nf = cl.loadClass(CLS_NAV_FRAG)
            for (m in nf.declaredMethods) {
                val n = m.name
                if ((n == "onResume" || n == "m3" || n == "n3" || n == "o3")
                    && m.returnType == Void.TYPE
                ) {
                    HookKit.installMethod(module, F_TAB, "底栏净化", "JDNavigationFragment#$n", m) { chain ->
                        val res = chain.proceed()
                        val root = getFragmentView(chain.thisObject)
                        if (root != null) {
                            root.post { applyOnRoot(root) }
                            mainHandler.postDelayed({ applyOnRoot(root) }, 350)
                        }
                        res
                    }
                }
            }
        } catch (t: Throwable) {
            HookState.failed(F_TAB, "底栏净化", "JDNavigationFragment", t.javaClass.simpleName)
        }
    }

    private fun hookNavButton(module: XposedModule, cl: ClassLoader) {
        try {
            val btn = cl.loadClass(CLS_NAV_BTN)
            val ol = btn.getDeclaredMethod(
                "onLayout",
                Boolean::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType
            )
            HookKit.installMethod(module, F_TAB, "底栏净化", "AiNavigationButton#onLayout", ol) { chain ->
                val res = chain.proceed()
                (chain.thisObject as? View)?.let { applyOnButton(it) }
                res
            }
        } catch (t: Throwable) {
            HookState.failed(F_TAB, "底栏净化", "AiNavigationButton", t.javaClass.simpleName)
        }
    }

    private fun hookRedPoint(module: XposedModule, cl: ClassLoader) {
        try {
            val rp = cl.loadClass(CLS_RED_POINT)
            val m = rp.getDeclaredMethod("createRadioDrawable", Boolean::class.javaPrimitiveType)
            HookKit.installMethod(module, F_BADGE, "底栏角标隐藏", "AiRedPointView#createRadioDrawable", m) { chain ->
                val res = chain.proceed()
                if (PrefsStore.getBool(State.appContext, State.KEY_HIDE_TAB_BADGE, false)) {
                    (chain.thisObject as? View)?.let {
                        it.visibility = View.GONE
                        HookState.hit(F_BADGE)
                    }
                }
                res
            }
        } catch (t: Throwable) {
            HookState.failed(F_BADGE, "底栏角标隐藏", "AiRedPointView", t.javaClass.simpleName)
        }
    }

    private fun applyOnRoot(root: View?) {
        if (root == null) return
        sweep(root)
        // Also hide 东东AI入口 sibling if configured
        val top = root.rootView
        if (top != null && PrefsStore.getBool(State.appContext, State.KEY_HIDE_JD_AI_FAB, false)) {
            hideAiFab(top)
        }
    }

    private fun sweep(node: View?) {
        if (node == null) return
        val cls = node.javaClass.name
        if (CLS_NAV_BOX == cls && node is ViewGroup) {
            val navGroup = findByClass(node, CLS_NAV_GROUP) as? ViewGroup
            if (navGroup != null) {
                FloatingBarController.preSizeJdBar(node)
                FloatingBarController.attachOrUpdate(FloatingBarController.Mode.JD, node, navGroup, null)
                FloatingBarController.notifySelection(node)
            }
        }
        if (CLS_NAV_GROUP == cls && !observed.containsKey(node)) {
            observed[node] = true
            node.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ -> applyOnRoot(v) }
        }
        if (CLS_NAV_BTN == cls) {
            applyOnButton(node)
            return
        }
        if (node is ViewGroup) {
            for (i in 0 until node.childCount) {
                sweep(node.getChildAt(i))
            }
        }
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

    private fun applyOnButton(btn: View) {
        // Ensure JD's NavBoxContainer is always registered with FloatingBarController even if
        // JDNavigationFragment#onResume ran before this hook or before liquid glass was toggled ON.
        attachGlassFromButton(btn)
        val title = extractTabTitle(btn)
        if (title.isNotEmpty()) {
            synchronized(discovered) {
                discovered.add(title)
            }
            val hide = !isProtected(title) && isHidden(title)
            val targetVis = if (hide) View.GONE else View.VISIBLE
            if (btn.visibility != targetVis) {
                btn.visibility = targetVis
                HookState.hit(F_TAB)
            }
        }
        if (PrefsStore.getBool(State.appContext, State.KEY_HIDE_TAB_BADGE, false)) {
            hideBadges(btn)
        }
    }

    private fun attachGlassFromButton(btn: View) {
        var p = btn.parent
        var navGroup: ViewGroup? = null
        var navBox: ViewGroup? = null
        var depth = 0
        while (p is ViewGroup && depth++ < 8) {
            val cn = p.javaClass.name
            if (navGroup == null && CLS_NAV_GROUP == cn) navGroup = p
            if (CLS_NAV_BOX == cn) {
                navBox = p
                break
            }
            p = p.parent
        }
        if (navBox != null && navGroup != null) {
            val fb = navBox
            val fg = navGroup
            if (FloatingBarController.needsAttach(fb)) {
                FloatingBarController.preSizeJdBar(fb)
                fb.post {
                    FloatingBarController.attachOrUpdate(FloatingBarController.Mode.JD, fb, fg, null)
                    FloatingBarController.notifySelection(fb)
                }
            } else {
                FloatingBarController.notifySelection(fb)
            }
        }
    }

    private fun hideBadges(node: View?) {
        if (node == null) return
        if (CLS_RED_POINT == node.javaClass.name || node.javaClass.simpleName.contains("RedPoint")) {
            node.visibility = View.GONE
            HookState.hit(F_BADGE)
            return
        }
        if (node is ViewGroup) {
            for (i in 0 until node.childCount) {
                hideBadges(node.getChildAt(i))
            }
        }
    }

    private fun hideAiFab(node: View?) {
        if (node == null) return
        val cd = node.contentDescription
        if (cd != null && cd.toString().contains("东东AI入口")) {
            node.visibility = View.GONE
            node.alpha = 0f
            HookState.hit(F_TAB)
            return
        }
        if (node is ViewGroup) {
            for (i in 0 until node.childCount) {
                hideAiFab(node.getChildAt(i))
            }
        }
    }

    private fun extractTabTitle(node: View): String {
        val cd = node.contentDescription
        if (cd != null) {
            val s = cd.toString().replace(commaSuffixRegex, "").trim()
            if (s.isNotEmpty() && s.length <= 6) return s
        }
        if (node is TextView) {
            val tx = node.text
            if (tx != null) {
                val s = tx.toString().trim()
                if (s.isNotEmpty() && s.length <= 6 && !s.matches(badgeNumberRegex)) return s
            }
        }
        if (node is ViewGroup) {
            for (i in 0 until node.childCount) {
                val child = node.getChildAt(i) ?: continue
                val r = extractTabTitle(child)
                if (r.isNotEmpty()) return r
            }
        }
        return ""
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

    @JvmStatic
    fun discoveredTabs(): List<String> = synchronized(discovered) { ArrayList(discovered) }

    @JvmStatic
    fun hiddenTabs(): Set<String> {
        val raw = PrefsStore.getString(State.appContext, State.KEY_HIDDEN_TABS, "")
        if (raw.isEmpty()) return emptySet()
        return raw.split(",").map { it.trim() }.filterTo(LinkedHashSet()) { it.isNotEmpty() }
    }

    @JvmStatic
    fun isHidden(title: String?): Boolean = title != null && title in hiddenTabs()

    @JvmStatic
    fun setHidden(title: String?, hide: Boolean) {
        if (title.isNullOrEmpty() || isProtected(title)) return
        val cur = LinkedHashSet(hiddenTabs())
        if (hide) cur.add(title) else cur.remove(title)
        PrefsStore.putString(State.appContext, State.KEY_HIDDEN_TABS, cur.joinToString(","))
        State.log("JD 底栏标签 $title -> ${if (hide) "隐藏" else "显示"}")
    }

    @JvmStatic
    fun isProtected(title: String?): Boolean = title != null && title in protectedTabs
}
