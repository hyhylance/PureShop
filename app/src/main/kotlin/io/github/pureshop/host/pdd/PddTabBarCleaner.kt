package io.github.pureshop.host.pdd

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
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
import kotlin.math.roundToInt

/**
 * PDD bottom tab bar cleaner:
 * - Discovers TabRelativeLayout children inside PddTabView (首页 / 多多视频 / 点我领券 / 聊天 / 个人中心)
 * - Hides user-selected tabs (protects 首页 and 个人中心)
 * - Hides HomeTextView numeric badges and red dots via setBadgeNum(0) and visibility control
 */
object PddTabBarCleaner {
    private const val F_TAB = "pdd_tabbar"
    private const val F_BADGE = "pdd_badge"
    private const val CLS_TAB_VIEW = "com.xunmeng.pinduoduo.ui_home_activity.widget.tab.PddTabView"
    private const val CLS_TAB_ITEM = "com.xunmeng.pinduoduo.ui_home_activity.widget.tab.TabRelativeLayout"
    private const val CLS_BADGE_TV = "com.xunmeng.pinduoduo.ui_home_activity.widget.tab.HomeTextView"
    private val protectedTabs = setOf("首页", "个人中心")
    private val discovered = LinkedHashSet<String>()

    @JvmStatic
    fun install(module: XposedModule, cl: ClassLoader) {
        hookPddTabView(module, cl)
        hookTabRelativeLayout(module, cl)
    }

    private fun hookPddTabView(module: XposedModule, cl: ClassLoader) {
        try {
            val tv = cl.loadClass(CLS_TAB_VIEW)
            val draw = tv.getDeclaredMethod("onDraw", Canvas::class.java)
            HookKit.installMethod(module, F_TAB, "底栏净化", "PddTabView#onDraw", draw) { chain ->
                (chain.thisObject as? ViewGroup)?.let { applyOnTabView(it) }
                if (PrefsStore.getBool(State.appContext, State.KEY_FLOATING_BAR_ENABLED, false)) {
                    return@installMethod null
                }
                chain.proceed()
            }
            try {
                val dc = tv.getDeclaredMethod("drawCanvas", Canvas::class.java)
                HookKit.installMethod(module, F_TAB, "底栏净化", "PddTabView#drawCanvas", dc) { chain ->
                    if (PrefsStore.getBool(State.appContext, State.KEY_FLOATING_BAR_ENABLED, false)) {
                        return@installMethod null
                    }
                    chain.proceed()
                }
            } catch (_: NoSuchMethodException) {
            }
            try {
                val q = tv.getDeclaredMethod("q", Canvas::class.java, Paint::class.java)
                HookKit.installMethod(module, F_TAB, "底栏净化", "PddTabView#q", q) { chain ->
                    if (PrefsStore.getBool(State.appContext, State.KEY_FLOATING_BAR_ENABLED, false)) {
                        return@installMethod false
                    }
                    chain.proceed()
                }
            } catch (_: NoSuchMethodException) {
            }
            try {
                val e = tv.getDeclaredMethod(
                    "e",
                    Drawable::class.java,
                    Int::class.javaPrimitiveType,
                    Int::class.javaPrimitiveType
                )
                HookKit.installMethod(module, F_TAB, "底栏净化", "PddTabView#e", e) { chain ->
                    if (PrefsStore.getBool(State.appContext, State.KEY_FLOATING_BAR_ENABLED, false)) {
                        (chain.thisObject as? View)?.let { ensureTransparentBg(it) }
                        return@installMethod null
                    }
                    chain.proceed()
                }
            } catch (_: NoSuchMethodException) {
            }
            runCatching {
                val o = tv.getDeclaredMethod(
                    "o",
                    cl.loadClass("com.xunmeng.pinduoduo.home.base.skin.SkinConfig"),
                    Boolean::class.javaPrimitiveType
                )
                HookKit.installMethod(module, F_TAB, "底栏净化", "PddTabView#o", o) { chain ->
                    val res = chain.proceed()
                    if (PrefsStore.getBool(State.appContext, State.KEY_FLOATING_BAR_ENABLED, false)) {
                        (chain.thisObject as? View)?.let { ensureTransparentBg(it) }
                    }
                    res
                }
            }
            for (m in tv.declaredMethods) {
                if (m.name == "b" || m.name == "l" || m.name == "m" || m.name == "n") {
                    HookKit.installMethod(module, F_TAB, "底栏净化", "PddTabView#${m.name}", m) { chain ->
                        val res = chain.proceed()
                        (chain.thisObject as? ViewGroup)?.let { vg ->
                            vg.post { applyOnTabView(vg) }
                        }
                        res
                    }
                }
            }
        } catch (t: Throwable) {
            HookState.failed(F_TAB, "底栏净化", "PddTabView", t.javaClass.simpleName)
        }
    }

    private fun hookTabRelativeLayout(module: XposedModule, cl: ClassLoader) {
        try {
            val trl = cl.loadClass(CLS_TAB_ITEM)
            val setBadge = trl.getDeclaredMethod("setBadgeNum", Int::class.javaPrimitiveType)
            HookKit.installMethod(module, F_BADGE, "底栏角标隐藏", "TabRelativeLayout#setBadgeNum", setBadge) { chain ->
                if (PrefsStore.getBool(State.appContext, State.KEY_HIDE_TAB_BADGE, false)) {
                    HookState.hit(F_BADGE)
                    (chain.thisObject as? ViewGroup)?.let { hideBadgeChildren(it) }
                    return@installMethod chain.proceed(arrayOf(0))
                }
                chain.proceed()
            }
            val hasDot = trl.getDeclaredMethod("hasRedDot")
            HookKit.installMethod(module, F_BADGE, "底栏角标隐藏", "TabRelativeLayout#hasRedDot", hasDot) { chain ->
                if (PrefsStore.getBool(State.appContext, State.KEY_HIDE_TAB_BADGE, false)) {
                    return@installMethod false
                }
                chain.proceed()
            }
        } catch (t: Throwable) {
            HookState.failed(F_BADGE, "底栏角标隐藏", "TabRelativeLayout", t.javaClass.simpleName)
        }
    }

    private fun applyOnTabView(tabView: ViewGroup) {
        if (FloatingBarController.needsAttach(tabView)) {
            tabView.post {
                FloatingBarController.attachOrUpdate(FloatingBarController.Mode.PDD, tabView, tabView, null)
                FloatingBarController.notifySelection(tabView)
            }
        } else {
            if (PrefsStore.getBool(State.appContext, State.KEY_FLOATING_BAR_ENABLED, false)) {
                ensureTransparentBg(tabView)
            }
            FloatingBarController.notifySelection(tabView)
        }
        val hideBadges = PrefsStore.getBool(State.appContext, State.KEY_HIDE_TAB_BADGE, false)
        for (i in 0 until tabView.childCount) {
            val item = tabView.getChildAt(i) as? ViewGroup ?: continue
            if (item.javaClass.name != CLS_TAB_ITEM) continue
            val title = extractTitle(item)
            if (title.isNotEmpty()) {
                synchronized(discovered) { discovered.add(title) }
                val hide = !isProtected(title) && isHidden(title)
                val target = if (hide) View.GONE else View.VISIBLE
                if (item.visibility != target) {
                    item.visibility = target
                    HookState.hit(F_TAB)
                }
            }
            if (hideBadges) {
                hideBadgeChildren(item)
            }
        }
    }

    private fun ensureTransparentBg(v: View) {
        val bg = v.background
        if (bg !is ColorDrawable || bg.color != Color.TRANSPARENT) {
            v.setBackgroundColor(Color.TRANSPARENT)
        }
    }

    private fun hideBadgeChildren(item: ViewGroup) {
        val maxDotPx = (14f * item.resources.displayMetrics.density).roundToInt()
        for (i in 0 until item.childCount) {
            val c = item.getChildAt(i) ?: continue
            if (c.javaClass.name == CLS_BADGE_TV) {
                if (c.visibility != View.GONE) {
                    c.visibility = View.GONE
                    HookState.hit(F_BADGE)
                }
            } else if (c is ImageView && c.visibility == View.VISIBLE
                && c.width in 1..maxDotPx
                && c.height in 1..maxDotPx
            ) {
                c.visibility = View.GONE
                HookState.hit(F_BADGE)
            }
        }
    }

    private fun extractTitle(item: ViewGroup): String {
        for (i in 0 until item.childCount) {
            val c = item.getChildAt(i)
            if (c is TextView && c.javaClass.name != CLS_BADGE_TV) {
                val s = c.text?.toString()?.trim().orEmpty()
                if (s.isNotEmpty()) return s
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
        State.log("PDD 底栏标签 $title -> ${if (hide) "隐藏" else "显示"}")
    }

    @JvmStatic
    fun isProtected(title: String?): Boolean = title != null && title in protectedTabs
}
