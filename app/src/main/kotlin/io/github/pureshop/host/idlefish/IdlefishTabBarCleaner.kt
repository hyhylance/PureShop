package io.github.pureshop.host.idlefish

import android.annotation.SuppressLint
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import io.github.libxposed.api.XposedModule
import io.github.pureshop.core.HookKit
import io.github.pureshop.core.HookState
import io.github.pureshop.core.PrefsStore
import io.github.pureshop.core.State
import io.github.pureshop.ui.FloatingBarController

/**
 * Idlefish bottom tab bar cleaner (MainNavigateTabIndicator + indicator_itmes).
 */
object IdlefishTabBarCleaner {
    private const val F_TAB = "fish_tabbar"
    private const val F_BADGE = "fish_badge"
    private const val CLS_IND = "com.taobao.idlefish.maincontainer.MainNavigateTabIndicator"
    private val protectedTabs = setOf("闲鱼", "我的")
    private val discovered = LinkedHashSet<String>()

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

        for (i in 0 until row.childCount) {
            val ch = row.getChildAt(i) ?: continue
            val title = resolveTabTitle(ch, i)
            if (title.isEmpty()) continue
            synchronized(discovered) { discovered.add(title) }
            val hide = !isProtected(title) && isHidden(title)
            val target = if (hide) View.GONE else View.VISIBLE
            if (ch.visibility != target) {
                ch.visibility = target
                HookState.hit(F_TAB)
            }
        }
        if (PrefsStore.getBool(State.appContext, State.KEY_HIDE_TAB_BADGE, false)) {
            hideBadges(row)
        }
        FloatingBarController.attachOrUpdate(FloatingBarController.Mode.IDLEFISH, ind, row, bgView)
        FloatingBarController.notifySelection(ind)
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
