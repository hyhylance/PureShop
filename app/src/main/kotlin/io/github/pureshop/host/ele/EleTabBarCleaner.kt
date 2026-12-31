package io.github.pureshop.host.ele

import android.annotation.SuppressLint
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import io.github.libxposed.api.XposedModule
import io.github.pureshop.core.HookKit
import io.github.pureshop.core.HookState
import io.github.pureshop.core.PrefsStore
import io.github.pureshop.core.State
import io.github.pureshop.ui.FloatingBarController

/**
 * Taobao Flash (me.ele) bottom bar cleaner (HomeTab).
 */
object EleTabBarCleaner {
    private const val F_TAB = "ele_tabbar"
    private const val F_BADGE = "ele_badge"
    private const val CLS_HOME_TAB = "me.ele.tabcontainer.view.HomeTab"
    private val protectedTabs = setOf("推荐", "首页", "我的")
    private val discovered = LinkedHashSet<String>()

    @JvmStatic
    fun install(module: XposedModule, cl: ClassLoader) {
        try {
            val ht = cl.loadClass(CLS_HOME_TAB)
            for (m in ht.declaredMethods) {
                val n = m.name
                when {
                    (n == "showRed" || n == "showBubble" || n == "showSuperIcon")
                        && m.returnType == Void.TYPE -> {
                        HookKit.installMethod(module, F_BADGE, "底栏角标隐藏", "HomeTab#$n", m) { chain ->
                            if (PrefsStore.getBool(State.appContext, State.KEY_HIDE_TAB_BADGE, false)) {
                                HookState.hit(F_BADGE)
                                return@installMethod null
                            }
                            chain.proceed()
                        }
                    }
                    (n == "isTouchInAiButton" || n == "isVoiceLongPressEnabledForEntry")
                        && m.returnType == Boolean::class.javaPrimitiveType -> {
                        HookKit.installMethod(module, F_TAB, "底栏净化", "HomeTab#$n", m) { chain ->
                            if (isAiTabHidden()) {
                                HookState.hit(F_TAB)
                                return@installMethod false
                            }
                            chain.proceed()
                        }
                    }
                    (n == "initViews" || n == "onAttachedToWindow" || n == "updateTabView"
                        || n == "setHomeTabSelected" || n == "setSelectPage" || n == "reloadTabs")
                        && m.returnType == Void.TYPE -> {
                        HookKit.installMethod(module, F_TAB, "底栏净化", "HomeTab#$n", m) { chain ->
                            val res = chain.proceed()
                            (chain.thisObject as? ViewGroup)?.let { vg ->
                                vg.post { applyOnHomeTab(vg) }
                                vg.postDelayed({ applyOnHomeTab(vg) }, 350)
                            }
                            res
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            HookState.failed(F_TAB, "底栏净化", CLS_HOME_TAB, t.javaClass.simpleName)
        }
    }

    @SuppressLint("DiscouragedApi")
    private fun applyOnHomeTab(homeTab: ViewGroup) {
        val rowId = homeTab.resources.getIdentifier("tab_bar_background_image", "id", homeTab.context.packageName)
        val row = (if (rowId != 0) homeTab.findViewById<View>(rowId) else null) as? ViewGroup
        if (row != null) {
            val colCount = row.childCount
            val layers = (0 until homeTab.childCount)
                .mapNotNull { homeTab.getChildAt(it) as? LinearLayout }
                .filter { it.childCount == colCount }
            for (i in 0 until colCount) {
                val title = row.getChildAt(i)?.contentDescription?.toString()?.trim().orEmpty()
                if (title.isEmpty()) continue
                synchronized(discovered) { discovered.add(title) }
                val hide = !isProtected(title) && isHidden(title)
                for (layer in layers) {
                    val col = layer.getChildAt(i) ?: continue
                    if (hide) {
                        if (col.visibility != View.GONE) {
                            col.visibility = View.GONE
                            HookState.hit(F_TAB)
                        }
                        col.isEnabled = false
                        col.isClickable = false
                    } else if (col.visibility == View.GONE) {
                        val rn = resName(col)
                        when {
                            rn.contains("spacer") -> col.visibility = View.INVISIBLE
                            !rn.contains("substitute") -> {
                                col.visibility = View.VISIBLE
                                col.isEnabled = true
                                if (rn.startsWith("bgView")) col.isClickable = true
                            }
                        }
                    }
                }
            }
            FloatingBarController.attachOrUpdate(FloatingBarController.Mode.ELE, homeTab, row, null)
            FloatingBarController.notifySelection(homeTab)
        }
        if (PrefsStore.getBool(State.appContext, State.KEY_HIDE_TAB_BADGE, false)) {
            hideByIdSubstr(homeTab, "red_layout")
        }
    }

    private fun resName(v: View?): String {
        if (v == null || v.id == View.NO_ID) return ""
        return runCatching { v.resources.getResourceEntryName(v.id).orEmpty() }.getOrDefault("")
    }

    private fun hideByIdSubstr(node: View?, substr: String) {
        if (node == null) return
        if (node.id != View.NO_ID) {
            val nm = resName(node)
            if (nm.contains(substr)) {
                node.visibility = View.INVISIBLE
                return
            }
        }
        if (node is ViewGroup) {
            for (i in 0 until node.childCount) {
                hideByIdSubstr(node.getChildAt(i), substr)
            }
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

    private fun isAiTabHidden(): Boolean = hiddenTabs().any { t ->
        val tl = t.lowercase()
        tl.contains("ai") || t.contains("千问") || t.contains("点外卖")
    }

    @JvmStatic
    fun isProtected(title: String?): Boolean = title != null && title in protectedTabs
}
