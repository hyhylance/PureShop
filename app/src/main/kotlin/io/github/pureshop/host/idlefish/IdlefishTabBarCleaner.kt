package io.github.pureshop.host.idlefish

import android.annotation.SuppressLint
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import io.github.libxposed.api.XposedModule
import io.github.pureshop.core.HookKit
import io.github.pureshop.core.HookState
import io.github.pureshop.core.PrefsStore
import io.github.pureshop.core.State
import io.github.pureshop.ui.FloatingBarController
import java.util.WeakHashMap

/**
 * Idlefish bottom tab bar cleaner (MainNavigateTabIndicator + indicator_itmes + post_wrapper).
 */
object IdlefishTabBarCleaner {
    private const val F_TAB = "fish_tabbar"
    private const val F_BADGE = "fish_badge"
    private const val CLS_IND = "com.taobao.idlefish.maincontainer.MainNavigateTabIndicator"
    private val protectedTabs = setOf("闲鱼", "我的")
    private val discovered = LinkedHashSet<String>()
    private val watchedIndicators = WeakHashMap<ViewGroup, Boolean>()

    @JvmStatic
    fun install(module: XposedModule, cl: ClassLoader) {
        try {
            val ind = cl.loadClass(CLS_IND)
            for (m in ind.declaredMethods) {
                val n = m.name
                if ((n == "onAttachedToWindow" || n == "initView" || n == "setCurrSelectedIndex"
                        || n == "setCurrentItem" || n == "refreshTabIcon" || n == "setTabBackground")
                    && m.returnType == Void.TYPE
                ) {
                    HookKit.installMethod(module, F_TAB, "底栏净化", "MainNavigateTabIndicator#$n", m) { chain ->
                        val res = chain.proceed()
                        (chain.thisObject as? ViewGroup)?.let { vg ->
                            vg.post { applyOnIndicator(vg) }
                            vg.postDelayed({ applyOnIndicator(vg) }, 350)
                        }
                        res
                    }
                }
            }
        } catch (t: Throwable) {
            HookState.failed(F_TAB, "底栏净化", CLS_IND, t.javaClass.simpleName)
        }
    }

    @SuppressLint("DiscouragedApi")
    private fun applyOnIndicator(ind: ViewGroup) {
        val pkg = ind.context.packageName
        val rowId = ind.resources.getIdentifier("indicator_itmes", "id", pkg)
        val row = (if (rowId != 0) ind.findViewById<View>(rowId) else null) as? ViewGroup ?: return
        val bgId = ind.resources.getIdentifier("indicator_bg", "id", pkg)
        val bgView = if (bgId != 0) ind.findViewById<View>(bgId) else null
        val containerId = ind.resources.getIdentifier("indicator_item_container", "id", pkg)
        val itemContainer = if (containerId != 0) ind.findViewById<View>(containerId) else null
        val rootId = ind.resources.getIdentifier("home_indicator_root", "id", pkg)
        val homeRoot = (if (rootId != 0) ind.findViewById<View>(rootId) else null) as? ViewGroup
        val postId = ind.resources.getIdentifier("post_wrapper", "id", pkg)
        val postWrapper = if (postId != 0) ind.findViewById<View>(postId) else null

        var thirdTab: View? = null
        var hidePost = false
        for (i in 0 until row.childCount) {
            val ch = row.getChildAt(i) ?: continue
            val title = resolveTabTitle(ch, i)
            if (title.isEmpty()) continue
            synchronized(discovered) { discovered.add(title) }
            val hide = !isProtected(title) && isHidden(title)
            val isThird = ch.javaClass.simpleName.contains("ThirdMainTab") || title == "发布" || title == "卖闲置"
            if (isThird) {
                thirdTab = ch
                hidePost = hide
            }
            val target = if (hide) View.GONE else View.VISIBLE
            if (ch.visibility != target) {
                ch.visibility = target
                HookState.hit(F_TAB)
            }
        }

        if (!watchedIndicators.containsKey(ind)) {
            watchedIndicators[ind] = true
            ind.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                if (PrefsStore.getBool(State.appContext, State.KEY_FLOATING_BAR_ENABLED, false)) {
                    clearWhiteChrome(v as ViewGroup)
                    centerTabsInGlass(v)
                }
            }
        }

        val glassOn = PrefsStore.getBool(State.appContext, State.KEY_FLOATING_BAR_ENABLED, false)
        if (glassOn) {
            clearWhiteChrome(ind)
            bgView?.visibility = View.GONE
            bgView?.alpha = 0f
            centerTabsInGlass(ind)
        } else {
            bgView?.visibility = View.VISIBLE
            bgView?.alpha = 1f
            itemContainer?.translationY = 0f
            row.translationY = 0f
            postWrapper?.translationY = 0f
            postWrapper?.scaleX = 1f
            postWrapper?.scaleY = 1f
        }

        // Keep center yellow「卖闲置」post_wrapper aligned with ThirdMainTabView even when tabs are hidden
        if (postWrapper != null) {
            postWrapper.visibility = if (hidePost) View.GONE else View.VISIBLE
            if (!hidePost && thirdTab != null && thirdTab.width > 0 && postWrapper.width > 0) {
                val targetCenterX = thirdTab.left + thirdTab.width / 2f
                val currentCenterX = postWrapper.left + postWrapper.width / 2f
                postWrapper.translationX = targetCenterX - currentCenterX
            } else {
                postWrapper.translationX = 0f
            }
        }

        if (PrefsStore.getBool(State.appContext, State.KEY_HIDE_TAB_BADGE, false)) {
            hideBadges(row)
        }
        // Pass null as sourceOverride so FloatingBarController samples the page sibling behind the bar
        // instead of sampling indicator_bg (which is a child of ind).
        FloatingBarController.attachOrUpdate(FloatingBarController.Mode.IDLEFISH, ind, row, null)
        FloatingBarController.notifySelection(ind)
        if (glassOn) {
            ind.post { centerTabsInGlass(ind) }
        }
    }

    @SuppressLint("DiscouragedApi")
    private fun centerTabsInGlass(ind: ViewGroup) {
        val barH = ind.height
        if (barH <= 0) return
        val pkg = ind.context.packageName
        val rootId = ind.resources.getIdentifier("home_indicator_root", "id", pkg)
        val containerId = ind.resources.getIdentifier("indicator_item_container", "id", pkg)
        val rowId = ind.resources.getIdentifier("indicator_itmes", "id", pkg)
        val postId = ind.resources.getIdentifier("post_wrapper", "id", pkg)

        val homeRoot = (if (rootId != 0) ind.findViewById<View>(rootId) else null) as? ViewGroup
        val itemContainer = (if (containerId != 0) ind.findViewById<View>(containerId) else null) as? ViewGroup
        val row = (if (rowId != 0) ind.findViewById<View>(rowId) else null) as? ViewGroup
        val postWrapper = if (postId != 0) ind.findViewById<View>(postId) else null

        // Remove native bottom/top padding designed for tall non-floating bar AND resize homeRoot to barH
        // (home_indicator_root defaults to ~108dp tall; if left taller than barH, ALIGN_PARENT_BOTTOM
        // children like indicator_item_container overflow below the floating glass capsule!)
        if (ind.paddingTop != 0 || ind.paddingBottom != 0) ind.setPadding(ind.paddingLeft, 0, ind.paddingRight, 0)
        homeRoot?.let {
            if (it.paddingTop != 0 || it.paddingBottom != 0) it.setPadding(it.paddingLeft, 0, it.paddingRight, 0)
            it.layoutParams?.let { lp ->
                if (lp.height != barH) {
                    lp.height = barH
                    if (lp is ViewGroup.MarginLayoutParams) {
                        lp.topMargin = 0
                        lp.bottomMargin = 0
                    }
                    it.layoutParams = lp
                }
            }
        }
        itemContainer?.let {
            if (it.paddingTop != 0 || it.paddingBottom != 0) it.setPadding(it.paddingLeft, 0, it.paddingRight, 0)
            it.translationY = 0f
            it.layoutParams?.let { lp ->
                if (lp.height != barH) {
                    lp.height = barH
                    if (lp is ViewGroup.MarginLayoutParams) {
                        lp.topMargin = 0
                        lp.bottomMargin = 0
                    }
                    it.layoutParams = lp
                }
            }
        }
        if (row != null) {
            if (row.paddingTop != 0 || row.paddingBottom != 0) row.setPadding(row.paddingLeft, 0, row.paddingRight, 0)
            row.layoutParams?.let { lp ->
                if (lp.height != barH) {
                    lp.height = barH
                    if (lp is ViewGroup.MarginLayoutParams) {
                        lp.topMargin = 0
                        lp.bottomMargin = 0
                    }
                    row.layoutParams = lp
                }
            }
            // Remove per-tab top/bottom padding & measure actual icon+text vertical bounds inside ind
            val indLoc = IntArray(2)
            ind.getLocationInWindow(indLoc)
            var minTop = Int.MAX_VALUE
            var maxBottom = Int.MIN_VALUE
            val childLoc = IntArray(2)
            for (i in 0 until row.childCount) {
                val tab = row.getChildAt(i) ?: continue
                if (tab.visibility != View.VISIBLE) continue
                if (tab.javaClass.simpleName.contains("ThirdMainTab")) continue
                if (tab.paddingTop != 0 || tab.paddingBottom != 0) {
                    tab.setPadding(tab.paddingLeft, 0, tab.paddingRight, 0)
                }
                if (tab is LinearLayout) {
                    tab.gravity = Gravity.CENTER
                }
                collectVisualYBounds(tab, indLoc[1], childLoc) { t, b ->
                    if (t < minTop) minTop = t
                    if (b > maxBottom) maxBottom = b
                }
            }
            if (minTop < maxBottom) {
                val curCenterY = (minTop + maxBottom) / 2f
                val targetCenterY = barH / 2f
                val delta = targetCenterY - curCenterY
                if (kotlin.math.abs(delta) > 1f) {
                    row.translationY = (row.translationY + delta).coerceIn(-barH * 1.2f, barH * 0.5f)
                }
            }
        }
        if (postWrapper != null && postWrapper.height > 0) {
            val indLoc = IntArray(2)
            ind.getLocationInWindow(indLoc)
            val iconBounds = findLargestLeafBounds(postWrapper, indLoc[1])
            val visualH = if (iconBounds != null && iconBounds.second > iconBounds.first) {
                (iconBounds.second - iconBounds.first) / postWrapper.scaleY.coerceAtLeast(0.1f)
            } else {
                postWrapper.height.toFloat()
            }
            // Scale the oversized yellow「卖闲置」circle down so it sits harmoniously inside the glass
            // capsule (matching the visual weight of the other tabs and never poking outside the rim).
            val targetSize = barH * 0.68f
            val desiredScale = (targetSize / visualH).coerceIn(0.50f, 0.80f)
            postWrapper.pivotX = postWrapper.width / 2f
            postWrapper.pivotY = postWrapper.height / 2f
            postWrapper.scaleX = desiredScale
            postWrapper.scaleY = desiredScale

            // Re-measure actual rendered yellow circle bounds after scaling to center it dead-on barH / 2
            val afterBounds = findLargestLeafBounds(postWrapper, indLoc[1])
            val curCenterY = if (afterBounds != null) {
                (afterBounds.first + afterBounds.second) / 2f
            } else {
                val postLoc = IntArray(2)
                postWrapper.getLocationInWindow(postLoc)
                (postLoc[1] - indLoc[1]) + (postWrapper.height * desiredScale) / 2f
            }
            val delta = (barH / 2f) - curCenterY
            if (kotlin.math.abs(delta) > 1f) {
                postWrapper.translationY = (postWrapper.translationY + delta).coerceIn(-barH * 0.8f, barH * 0.8f)
            }
        }
    }

    private fun findLargestLeafBounds(v: View, indTopWin: Int): Pair<Float, Float>? {
        var bestArea = 0
        var bestRange: Pair<Float, Float>? = null
        val tmp = IntArray(2)
        fun walk(node: View) {
            if (node.visibility != View.VISIBLE || node.width <= 0 || node.height <= 0) return
            if (node is ViewGroup) {
                for (i in 0 until node.childCount) walk(node.getChildAt(i))
            } else {
                val area = node.width * node.height
                if (area > bestArea) {
                    bestArea = area
                    node.getLocationInWindow(tmp)
                    val top = (tmp[1] - indTopWin).toFloat()
                    val scaleY = effectiveScaleY(node)
                    bestRange = top to (top + node.height * scaleY)
                }
            }
        }
        walk(v)
        return bestRange
    }

    private fun effectiveScaleY(v: View): Float {
        var s = v.scaleY
        var p = v.parent
        var depth = 0
        while (p is View && depth++ < 6) {
            s *= p.scaleY
            p = p.parent
        }
        return s
    }

    private fun collectVisualYBounds(v: View, indTopWin: Int, tmpLoc: IntArray, onRange: (Int, Int) -> Unit) {
        if (v.visibility != View.VISIBLE || v.height <= 0 || v.width <= 0) return
        // Skip unread badge/red-dot views so badge height does not skew icon+label vertical centering
        if (v.id != View.NO_ID) {
            val nm = runCatching { v.resources.getResourceEntryName(v.id).orEmpty() }.getOrDefault("")
            if (nm.contains("badge") || nm.contains("red") || nm.contains("dot") || nm.contains("unread")) return
        }
        if (v is TextView) {
            val txt = v.text?.toString()?.trim().orEmpty()
            if (txt.isEmpty() || txt.any { it.isDigit() } || txt.length > 5) return
            v.getLocationInWindow(tmpLoc)
            val top = tmpLoc[1] - indTopWin
            val bottom = top + v.height
            onRange(top, bottom)
            return
        }
        if (v is ImageView) {
            // Skip tiny dots or full-bar background views
            val d = v.resources.displayMetrics.density
            if (v.height < (14 * d).toInt() || v.height > (48 * d).toInt()) return
            v.getLocationInWindow(tmpLoc)
            val top = tmpLoc[1] - indTopWin
            val bottom = top + v.height
            onRange(top, bottom)
            return
        }
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) {
                collectVisualYBounds(v.getChildAt(i), indTopWin, tmpLoc, onRange)
            }
        }
    }

    @SuppressLint("DiscouragedApi")
    private fun clearWhiteChrome(ind: ViewGroup) {
        val pkg = ind.context.packageName
        val bgId = ind.resources.getIdentifier("indicator_bg", "id", pkg)
        val containerId = ind.resources.getIdentifier("indicator_item_container", "id", pkg)
        val rootId = ind.resources.getIdentifier("home_indicator_root", "id", pkg)
        val rowId = ind.resources.getIdentifier("indicator_itmes", "id", pkg)
        val postId = ind.resources.getIdentifier("post_wrapper", "id", pkg)

        val homeRoot = (if (rootId != 0) ind.findViewById<View>(rootId) else null) as? ViewGroup
        val itemContainer = (if (containerId != 0) ind.findViewById<View>(containerId) else null) as? ViewGroup
        val row = (if (rowId != 0) ind.findViewById<View>(rowId) else null) as? ViewGroup
        val bgView = if (bgId != 0) ind.findViewById<View>(bgId) else null
        val postWrapper = if (postId != 0) ind.findViewById<View>(postId) else null

        makeTransparent(ind)
        makeTransparent(homeRoot)
        makeTransparent(itemContainer)
        makeTransparent(row)
        makeTransparent(postWrapper)

        if (bgView != null) {
            bgView.visibility = View.GONE
            bgView.alpha = 0f
            makeTransparent(bgView)
        }

        // Hide top gradient/shadow ImageView or solid divider Views directly inside homeRoot / itemContainer
        for (parent in listOfNotNull(homeRoot, itemContainer)) {
            parent.clipChildren = false
            parent.clipToPadding = false
            for (i in 0 until parent.childCount) {
                val c = parent.getChildAt(i) ?: continue
                if (c === itemContainer || c === row || c === postWrapper) continue
                if (c is ImageView || c.javaClass == View::class.java) {
                    c.visibility = View.GONE
                    c.alpha = 0f
                    makeTransparent(c)
                }
            }
        }

        // Clear white background on each tab item container
        if (row != null) {
            row.clipChildren = false
            row.clipToPadding = false
            for (i in 0 until row.childCount) {
                val tab = row.getChildAt(i) ?: continue
                makeTransparent(tab)
                if (tab is ViewGroup) {
                    tab.clipChildren = false
                    tab.clipToPadding = false
                }
            }
        }

        // Clear white backdrop inside post_wrapper while preserving the yellow publish button itself
        if (postWrapper is ViewGroup) {
            postWrapper.clipChildren = false
            postWrapper.clipToPadding = false
            clearWrapperBackgrounds(postWrapper, 0)
        }
    }

    private fun clearWrapperBackgrounds(vg: ViewGroup, depth: Int) {
        if (depth > 3) return
        makeTransparent(vg)
        for (i in 0 until vg.childCount) {
            val ch = vg.getChildAt(i) ?: continue
            if (ch.javaClass == View::class.java) {
                ch.visibility = View.GONE
                ch.alpha = 0f
                makeTransparent(ch)
            } else if (ch is ViewGroup) {
                ch.clipChildren = false
                ch.clipToPadding = false
                clearWrapperBackgrounds(ch, depth + 1)
            } else {
                val bg = ch.background
                if (bg is ColorDrawable && bg.color != Color.TRANSPARENT) {
                    ch.setBackgroundColor(Color.TRANSPARENT)
                }
            }
        }
    }

    private fun makeTransparent(v: View?) {
        if (v == null) return
        val bg = v.background
        if (bg is ColorDrawable && bg.color == Color.TRANSPARENT) return
        if (bg != null) v.setBackgroundColor(Color.TRANSPARENT)
    }

    private fun resolveTabTitle(v: View, index: Int): String {
        val fromText = findTitleText(v)
        if (fromText.isNotEmpty()) return fromText
        val cn = v.javaClass.simpleName
        return when {
            cn.contains("FirstMainTab") -> "闲鱼"
            cn.contains("CityMainTab") -> "同城"
            cn.contains("ThirdMainTab") -> "卖闲置"
            cn.contains("ForthMainTab") -> "消息"
            cn.contains("FifthMainTab") -> "我的"
            else -> "标签${index + 1}"
        }
    }

    private fun findTitleText(v: View): String {
        if (v is TextView) {
            val t = v.text?.toString()?.trim().orEmpty()
            if (t.isNotEmpty() && t.length <= 6 && t.none { it.isDigit() }) return t
        }
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) {
                val r = findTitleText(v.getChildAt(i))
                if (r.isNotEmpty()) return r
            }
        }
        return ""
    }

    private fun hideBadges(node: View?) {
        if (node == null) return
        if (node.id != View.NO_ID) {
            val nm = runCatching { node.resources.getResourceEntryName(node.id).orEmpty() }.getOrDefault("")
            if (nm.contains("badge") || nm.contains("red") || nm.contains("dot") || nm.contains("unread")) {
                if (node.visibility != View.INVISIBLE) {
                    node.visibility = View.INVISIBLE
                    HookState.hit(F_BADGE)
                }
                return
            }
        }
        if (node is ViewGroup) {
            for (i in 0 until node.childCount) hideBadges(node.getChildAt(i))
        }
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
    }

    @JvmStatic
    fun isProtected(title: String?): Boolean = title != null && title in protectedTabs
}
