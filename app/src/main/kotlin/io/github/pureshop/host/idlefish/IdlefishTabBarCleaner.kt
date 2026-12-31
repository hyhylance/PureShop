package io.github.pureshop.host.idlefish

import android.annotation.SuppressLint
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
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
                }
            }
        }

        val glassOn = PrefsStore.getBool(State.appContext, State.KEY_FLOATING_BAR_ENABLED, false)
        if (glassOn) {
            clearWhiteChrome(ind)
            bgView?.visibility = View.GONE
            bgView?.alpha = 0f
            // Shift itemContainer up so tabs sit vertically centered inside the floating glass bar
            if (itemContainer != null && itemContainer.top > 0) {
                val shiftY = -(itemContainer.top - ((ind.height - itemContainer.height) / 2f)).coerceAtLeast(0f)
                itemContainer.translationY = shiftY
                postWrapper?.translationY = shiftY * 0.55f
            }
        } else {
            bgView?.visibility = View.VISIBLE
            bgView?.alpha = 1f
            itemContainer?.translationY = 0f
            postWrapper?.translationY = 0f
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
