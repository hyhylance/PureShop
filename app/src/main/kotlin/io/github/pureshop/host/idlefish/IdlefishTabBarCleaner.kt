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
import io.github.pureshop.core.ReflectUtil
import io.github.pureshop.core.State
import io.github.pureshop.ui.FloatingBarController
import java.util.WeakHashMap
import kotlin.math.abs

/**
 * Idlefish bottom tab bar cleaner (MainNavigateTabIndicator + indicator_itmes + post_wrapper).
 *
 * Key invariants:
 * 1. NEVER set translationY on indicator_itmes (row) because GlassBackdropView anchors its
 *    capsule draw origin to nativeTabs.y (= row.y). Moving row drags the whole capsule with it.
 *    Instead, center each tab's inner LinearLayout#tab (Gravity.CENTER, originally BOTTOM).
 * 2. Pass MainNavigateTabViewPager (id/id_pager) explicitly as GlassBackdropView's source because
 *    FloatingBarController.findSafeSourceSibling skips class names containing "Nav".
 * 3. Idlefish tabs never call View.setSelected(true), so track the active tab index from
 *    MainNavigateTabIndicator#getCurrentIndex / setCurrSelectedIndex / setCurrentItem / setViewPage
 *    and pass it to FloatingBarController.notifySelectedTab so the liquid-glass droplet renders.
 */
object IdlefishTabBarCleaner {
    private const val F_TAB = "fish_tabbar"
    private const val F_BADGE = "fish_badge"
    private const val CLS_IND = "com.taobao.idlefish.maincontainer.MainNavigateTabIndicator"
    private val protectedTabs = setOf("闲鱼", "我的")
    private val discovered = LinkedHashSet<String>()
    private val watchedIndicators = WeakHashMap<ViewGroup, Boolean>()
    @Volatile private var lastPagerIdx = 0

    @JvmStatic
    fun install(module: XposedModule, cl: ClassLoader) {
        try {
            val ind = cl.loadClass(CLS_IND)
            for (m in ind.declaredMethods) {
                val n = m.name
                if ((n == "onAttachedToWindow" || n == "initView" || n == "setCurrSelectedIndex"
                        || n == "setCurrentItem" || n == "setViewPage" || n == "onClick"
                        || n == "refreshTabIcon" || n == "setTabBackground")
                    && m.returnType == Void.TYPE
                ) {
                    HookKit.installMethod(module, F_TAB, "底栏净化", "MainNavigateTabIndicator#$n", m) { chain ->
                        if (n == "setCurrSelectedIndex" || n == "setCurrentItem" || n == "setViewPage") {
                            val a0 = chain.args.getOrNull(0)
                            if (a0 is Int && a0 >= 0) lastPagerIdx = a0
                        }
                        val res = chain.proceed()
                        (chain.thisObject as? ViewGroup)?.let { vg ->
                            if (n == "setCurrSelectedIndex" || n == "setCurrentItem"
                                || n == "setViewPage" || n == "onClick"
                            ) {
                                val clicked = if (n == "onClick") chain.args.getOrNull(0) as? View else null
                                syncSelectedTab(vg, clicked)
                            }
                            vg.post { applyOnIndicator(vg) }
                            vg.postDelayed({ applyOnIndicator(vg) }, 220)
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
                    syncSelectedTab(v, null)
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
            restoreTabGravity(row)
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

        // Explicitly locate MainNavigateTabViewPager (id/id_pager) because its class name contains "Nav"
        // and FloatingBarController.findSafeSourceSibling skips views containing "Nav".
        val pagerSource = findPagerSibling(ind)
        FloatingBarController.attachOrUpdate(FloatingBarController.Mode.IDLEFISH, ind, row, pagerSource)
        syncSelectedTab(ind, null)
        if (glassOn) {
            ind.post {
                centerTabsInGlass(ind)
                syncSelectedTab(ind, null)
            }
        }
    }

    @SuppressLint("DiscouragedApi")
    private fun findPagerSibling(ind: ViewGroup): View? {
        val parent = ind.parent as? ViewGroup ?: return null
        val pkg = ind.context.packageName
        val pagerId = ind.resources.getIdentifier("id_pager", "id", pkg)
        if (pagerId != 0) {
            val v = parent.findViewById<View>(pagerId)
            if (v != null && v !== ind) return v
        }
        for (i in 0 until parent.childCount) {
            val ch = parent.getChildAt(i) ?: continue
            if (ch !== ind && ch.javaClass.simpleName.contains("MainNavigateTabViewPager")) {
                return ch
            }
        }
        return null
    }

    @SuppressLint("DiscouragedApi")
    private fun syncSelectedTab(ind: ViewGroup, clickedHint: View?) {
        val pkg = ind.context.packageName
        val rowId = ind.resources.getIdentifier("indicator_itmes", "id", pkg)
        val row = (if (rowId != 0) ind.findViewById<View>(rowId) else null) as? ViewGroup ?: return

        // If user directly clicked one of the non-publish tab children of row, prefer it immediately
        if (clickedHint != null) {
            val direct = findDirectTabChild(row, clickedHint)
            if (direct != null && direct.visibility == View.VISIBLE
                && !direct.javaClass.simpleName.contains("ThirdMainTab")
            ) {
                FloatingBarController.notifySelectedTab(ind, direct)
                return
            }
        }

        val curIdx = (ReflectUtil.callNoArg(ind, "getCurrentIndex") as? Int)
            ?.takeIf { it >= 0 } ?: lastPagerIdx
        lastPagerIdx = curIdx

        var sel: View? = runCatching {
            ReflectUtil.call(ind, "getTabView", arrayOf(Int::class.javaPrimitiveType!!), curIdx) as? View
        }.getOrNull()
        if (sel != null && sel.parent !== row) {
            sel = findDirectTabChild(row, sel)
        }
        if (sel == null || sel.visibility != View.VISIBLE || sel.javaClass.simpleName.contains("ThirdMainTab")) {
            sel = resolveTabByPagerIndex(row, curIdx)
        }
        if (sel == null || sel.visibility != View.VISIBLE) {
            sel = firstVisibleNonPublishTab(row)
        }
        if (sel != null) {
            FloatingBarController.notifySelectedTab(ind, sel)
        }
    }

    private fun findDirectTabChild(row: ViewGroup, node: View?): View? {
        var cur: View? = node
        var depth = 0
        while (cur != null && depth++ < 8) {
            if (cur.parent === row) return cur
            cur = cur.parent as? View
        }
        return null
    }

    private fun resolveTabByPagerIndex(row: ViewGroup, pagerIdx: Int): View? {
        val targetSimple = when (pagerIdx) {
            0 -> "FirstMainTab"
            1 -> "CityMainTab"
            2 -> "ForthMainTab"
            3 -> "FifthMainTab"
            else -> null
        } ?: return null
        for (i in 0 until row.childCount) {
            val ch = row.getChildAt(i) ?: continue
            if (ch.javaClass.simpleName.contains(targetSimple) && ch.visibility == View.VISIBLE) {
                return ch
            }
        }
        return null
    }

    private fun firstVisibleNonPublishTab(row: ViewGroup): View? {
        for (i in 0 until row.childCount) {
            val ch = row.getChildAt(i) ?: continue
            if (ch.visibility == View.VISIBLE && !ch.javaClass.simpleName.contains("ThirdMainTab")) {
                return ch
            }
        }
        return null
    }

    @SuppressLint("DiscouragedApi")
    private fun restoreTabGravity(row: ViewGroup) {
        val pkg = row.context.packageName
        val tabId = row.resources.getIdentifier("tab", "id", pkg)
        for (i in 0 until row.childCount) {
            val tabRoot = row.getChildAt(i) ?: continue
            val inner = if (tabId != 0) tabRoot.findViewById<View>(tabId) as? LinearLayout else null
            if (inner != null) {
                inner.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                inner.translationY = 0f
            }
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
        val tabId = ind.resources.getIdentifier("tab", "id", pkg)

        val homeRoot = (if (rootId != 0) ind.findViewById<View>(rootId) else null) as? ViewGroup
        val itemContainer = (if (containerId != 0) ind.findViewById<View>(containerId) else null) as? ViewGroup
        val row = (if (rowId != 0) ind.findViewById<View>(rowId) else null) as? ViewGroup
        val postWrapper = if (postId != 0) ind.findViewById<View>(postId) else null

        // Keep ind / homeRoot / itemContainer / row strictly pinned to y = 0..barH (translationY = 0f)
        // so GlassBackdropView stays aligned with the capsule and NEVER drifts upward!
        if (ind.paddingTop != 0 || ind.paddingBottom != 0) ind.setPadding(ind.paddingLeft, 0, ind.paddingRight, 0)
        homeRoot?.let {
            if (it.paddingTop != 0 || it.paddingBottom != 0) it.setPadding(it.paddingLeft, 0, it.paddingRight, 0)
            if (it.translationY != 0f) it.translationY = 0f
            setExactHeight(it, barH)
        }
        itemContainer?.let {
            if (it.paddingTop != 0 || it.paddingBottom != 0) it.setPadding(it.paddingLeft, 0, it.paddingRight, 0)
            if (it.translationY != 0f) it.translationY = 0f
            setExactHeight(it, barH)
        }
        if (row != null) {
            if (row.paddingTop != 0 || row.paddingBottom != 0) row.setPadding(row.paddingLeft, 0, row.paddingRight, 0)
            if (row.translationY != 0f) row.translationY = 0f
            setExactHeight(row, barH)

            val d = ind.resources.displayMetrics.density
            val unreadId = ind.resources.getIdentifier("tv_msg_unread", "id", pkg)
            val iconId = ind.resources.getIdentifier("tab_icon", "id", pkg)
            val titleId = ind.resources.getIdentifier("tab_title", "id", pkg)
            for (i in 0 until row.childCount) {
                val tabRoot = row.getChildAt(i) ?: continue
                if (tabRoot.visibility != View.VISIBLE) continue
                if (tabRoot.javaClass.simpleName.contains("ThirdMainTab")) continue
                if (tabRoot.paddingTop != 0 || tabRoot.paddingBottom != 0) {
                    tabRoot.setPadding(tabRoot.paddingLeft, 0, tabRoot.paddingRight, 0)
                }
                setExactHeight(tabRoot, barH)

                val innerTab = if (tabId != 0) tabRoot.findViewById<View>(tabId) as? LinearLayout else null
                if (innerTab != null) {
                    // Idlefish sets Gravity.BOTTOM (0x50) on #tab with MATCH_PARENT height.
                    // Switching to Gravity.CENTER places icon + title squarely in the middle of the capsule!
                    val targetGravity = Gravity.CENTER
                    if (innerTab.gravity != targetGravity) {
                        innerTab.gravity = targetGravity
                    }
                    if (innerTab.paddingTop != 0 || innerTab.paddingBottom != 0) {
                        innerTab.setPadding(innerTab.paddingLeft, 0, innerTab.paddingRight, 0)
                    }
                    innerTab.translationY = 0f
                }

                // Clear any bottom margin on tab_title designed for the native flat bar
                if (titleId != 0) {
                    val tv = tabRoot.findViewById<View>(titleId)
                    val tlp = tv?.layoutParams as? ViewGroup.MarginLayoutParams
                    if (tlp != null && (tlp.bottomMargin != 0 || tlp.topMargin != 0)) {
                        tlp.topMargin = 0
                        tlp.bottomMargin = 0
                        tv.layoutParams = tlp
                    }
                }
                // Slight downward nudge on icon when there is transparent padding at bottom of tab_icon
                if (iconId != 0) {
                    val ic = tabRoot.findViewById<View>(iconId)
                    val ilp = ic?.layoutParams as? ViewGroup.MarginLayoutParams
                    if (ilp != null && ilp.bottomMargin != 0) {
                        ilp.bottomMargin = 0
                        ic.layoutParams = ilp
                    }
                }
                // Keep unread badge cleanly positioned near the message icon rather than kissing the top rim
                if (unreadId != 0) {
                    val badge = tabRoot.findViewById<View>(unreadId)
                    if (badge != null && badge.visibility == View.VISIBLE) {
                        badge.translationY = (3f * d)
                    }
                }
            }
        }

        if (postWrapper != null && postWrapper.height > 0) {
            val indLoc = IntArray(2)
            ind.getLocationInWindow(indLoc)
            val ballId = ind.resources.getIdentifier("post_ball_bg", "id", pkg)
            val ballView = if (ballId != 0) postWrapper.findViewById<View>(ballId) else null
            val visualH = if (ballView != null && ballView.height > 0) {
                ballView.height.toFloat()
            } else {
                val iconBounds = findLargestLeafBounds(postWrapper, indLoc[1])
                if (iconBounds != null && iconBounds.second > iconBounds.first) {
                    (iconBounds.second - iconBounds.first) / postWrapper.scaleY.coerceAtLeast(0.1f)
                } else {
                    postWrapper.height.toFloat()
                }
            }
            // Scale the oversized yellow「卖闲置」circle down so it sits harmoniously inside the glass capsule
            val targetSize = barH * 0.68f
            val desiredScale = (targetSize / visualH).coerceIn(0.50f, 0.80f)
            postWrapper.pivotX = postWrapper.width / 2f
            postWrapper.pivotY = postWrapper.height / 2f
            postWrapper.scaleX = desiredScale
            postWrapper.scaleY = desiredScale

            val refView = ballView ?: postWrapper
            val curCenterY = if (ballView != null && ballView.height > 0) {
                val refLoc = IntArray(2)
                refView.getLocationInWindow(refLoc)
                (refLoc[1] - indLoc[1]) + refView.height * effectiveScaleY(refView) / 2f
            } else {
                val afterBounds = findLargestLeafBounds(postWrapper, indLoc[1])
                if (afterBounds != null) (afterBounds.first + afterBounds.second) / 2f else barH / 2f
            }
            val delta = (barH / 2f) - curCenterY
            if (abs(delta) > 1f) {
                postWrapper.translationY = (postWrapper.translationY + delta).coerceIn(-barH * 0.8f, barH * 0.8f)
            }
        }
    }

    private fun setExactHeight(v: View, h: Int) {
        val lp = v.layoutParams ?: return
        var changed = false
        if (lp.height != h) {
            lp.height = h
            changed = true
        }
        if (lp is ViewGroup.MarginLayoutParams && (lp.topMargin != 0 || lp.bottomMargin != 0)) {
            lp.topMargin = 0
            lp.bottomMargin = 0
            changed = true
        }
        if (changed) v.layoutParams = lp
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

    @SuppressLint("DiscouragedApi")
    private fun clearWhiteChrome(ind: ViewGroup) {
        val pkg = ind.context.packageName
        val bgId = ind.resources.getIdentifier("indicator_bg", "id", pkg)
        val containerId = ind.resources.getIdentifier("indicator_item_container", "id", pkg)
        val rootId = ind.resources.getIdentifier("home_indicator_root", "id", pkg)
        val rowId = ind.resources.getIdentifier("indicator_itmes", "id", pkg)
        val postId = ind.resources.getIdentifier("post_wrapper", "id", pkg)
        val tabId = ind.resources.getIdentifier("tab", "id", pkg)
        val unreadId = ind.resources.getIdentifier("tv_msg_unread", "id", pkg)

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

        // Hide top gradient/shadow ImageView or solid 1px divider Views directly inside homeRoot / itemContainer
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

        // Clear white/selector/ripple backgrounds & foregrounds on every tab container and inner #tab
        // so tapping a tab NEVER flashes a white box over the liquid-glass capsule.
        if (row != null) {
            row.clipChildren = false
            row.clipToPadding = false
            for (i in 0 until row.childCount) {
                val tab = row.getChildAt(i) ?: continue
                makeTransparent(tab)
                clearClickHighlight(tab)
                if (tab is ViewGroup) {
                    tab.clipChildren = false
                    tab.clipToPadding = false
                    for (j in 0 until tab.childCount) {
                        val child = tab.getChildAt(j) ?: continue
                        if (unreadId != 0 && child.id == unreadId) continue
                        if (child.javaClass.simpleName.contains("Unread")) continue
                        if (child is ViewGroup) {
                            child.clipChildren = false
                            child.clipToPadding = false
                            makeTransparent(child)
                            clearClickHighlight(child)
                        }
                    }
                    if (tabId != 0) {
                        tab.findViewById<View>(tabId)?.let { inner ->
                            makeTransparent(inner)
                            clearClickHighlight(inner)
                            if (inner is ViewGroup) {
                                inner.clipChildren = false
                                inner.clipToPadding = false
                            }
                        }
                    }
                }
            }
        }

        // Clear white backdrop inside post_wrapper while preserving the yellow publish circle
        if (postWrapper is ViewGroup) {
            postWrapper.clipChildren = false
            postWrapper.clipToPadding = false
            clearWrapperBackgrounds(postWrapper, 0)
        }
    }

    private fun clearClickHighlight(v: View) {
        runCatching {
            if (v.foreground != null) v.foreground = null
            if (v.stateListAnimator != null) v.stateListAnimator = null
        }
    }

    private fun clearWrapperBackgrounds(vg: ViewGroup, depth: Int) {
        if (depth > 3) return
        makeTransparent(vg)
        clearClickHighlight(vg)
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
