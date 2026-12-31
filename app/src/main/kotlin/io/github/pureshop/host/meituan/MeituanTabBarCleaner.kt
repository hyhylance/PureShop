package io.github.pureshop.host.meituan

import android.view.View
import android.view.ViewGroup
import io.github.libxposed.api.XposedModule
import io.github.pureshop.core.HookKit
import io.github.pureshop.core.HookState
import io.github.pureshop.core.PrefsStore
import io.github.pureshop.core.State
import io.github.pureshop.ui.FloatingBarController

/**
 * Meituan bottom tab bar cleaner (TabBlockV2 + PTLinearLayout).
 */
object MeituanTabBarCleaner {
    private const val F_TAB = "mt_tabbar"
    private const val F_BADGE = "mt_badge"
    private const val CLS_TAB_BLOCK = "com.meituan.android.pt.homepage.tab.TabBlockV2"
    private val protectedTabs = setOf("首页", "我的")
    private val discovered = LinkedHashSet<String>()

    @JvmStatic
    fun install(module: XposedModule, cl: ClassLoader) {
        try {
            val tb = cl.loadClass(CLS_TAB_BLOCK)
            for (m in tb.declaredMethods) {
                val n = m.name
                if ((n == "V" || n == "E" || n == "R" || n == "S" || n == "onConfigurationChanged")
                    && m.returnType == Void.TYPE
                ) {
                    HookKit.installMethod(module, F_TAB, "底栏净化", "TabBlockV2#$n", m) { chain ->
                        val res = chain.proceed()
                        (chain.thisObject as? ViewGroup)?.let { vg ->
                            vg.post { applyOnTabBlock(vg) }
                        }
                        res
                    }
                } else if (n == "setBadgetoNull" && m.returnType == Void.TYPE) {
                    HookKit.installMethod(module, F_BADGE, "底栏角标隐藏", "TabBlockV2#setBadgetoNull", m) { chain ->
                        if (PrefsStore.getBool(State.appContext, State.KEY_HIDE_TAB_BADGE, false)) {
                            HookState.hit(F_BADGE)
                        }
                        chain.proceed()
                    }
                }
            }
        } catch (t: Throwable) {
            HookState.failed(F_TAB, "底栏净化", "TabBlockV2", t.javaClass.simpleName)
        }
    }

    private fun applyOnTabBlock(tabBlock: ViewGroup) {
        val row = findTabRow(tabBlock) ?: return
        for (i in 0 until row.childCount) {
            val ch = row.getChildAt(i) ?: continue
            val title = findDesc(ch)
            if (title.isEmpty()) continue
            synchronized(discovered) { discovered.add(title) }
            val hide = !isProtected(title) && isHidden(title)
            val target = if (hide) View.GONE else View.VISIBLE
            if (ch.visibility != target) {
                ch.visibility = target
                HookState.hit(F_TAB)
            }
        }
        FloatingBarController.attachOrUpdate(FloatingBarController.Mode.MEITUAN, tabBlock, row, null)
        FloatingBarController.notifySelection(tabBlock)
    }

    private fun findTabRow(tb: ViewGroup): ViewGroup? {
        for (i in 0 until tb.childCount) {
            val ch = tb.getChildAt(i)
            if (ch is ViewGroup && ch.javaClass.simpleName.contains("PTLinearLayout")) {
                return ch
            }
        }
        return null
    }

    private fun findDesc(v: View): String {
        val cd = v.contentDescription?.toString()?.trim().orEmpty()
        if (cd.isNotEmpty() && cd.length <= 6) return cd
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) {
                val r = findDesc(v.getChildAt(i))
                if (r.isNotEmpty()) return r
            }
        }
        return ""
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
