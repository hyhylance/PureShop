package io.github.pureshop.host.taobao

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import io.github.libxposed.api.XposedModule
import io.github.pureshop.core.FloatingEntry
import io.github.pureshop.core.HookKit
import io.github.pureshop.core.HookState
import io.github.pureshop.core.PrefsStore
import io.github.pureshop.core.ReflectUtil
import io.github.pureshop.core.State
import java.util.WeakHashMap

/**
 * Cleans up "我的淘宝" (MyTaobao) basement tabs: "推荐" (id=feeds) and "社区广场" (id=xProject).
 * - When hiding BOTH: skips MtbNativeBasementHelper#r() and #B() entirely and collapses the
 *   container FrameLayout to height=0 / GONE (never feeds an empty list to addView!).
 * - When hiding ONE: filters BasementDataMode#getDataList() and MtbPagerAdapter#i(List)
 *   only when at least one tab remains, preventing null child view crashes.
 */
object MyTaobaoCleaner {
    const val F_MTB = "mytaobao"

    private const val CLS_HELPER = "com.taobao.mytaobao.pagev2.MtbNativeBasementHelper"
    private const val CLS_DATA = "com.taobao.mytaobao.pagev2.dataservice.model.BasementDataMode"
    private const val CLS_ADAPTER = "com.taobao.mytaobao.pagev2.ui.pager.MtbPagerAdapter"
    private const val CLS_FRAME = "com.taobao.mytaobao.basement.MTBBasementFrameLayout"
    private const val CLS_FRAGMENT = "com.taobao.mytaobao.homepage.MyTaobaoFragment"
    private const val CLS_TITLEBAR = "com.taobao.mytaobao.ui.TitleBarHelper"
    private val mainHandler = Handler(Looper.getMainLooper())
    private val settingsLongPressBound = WeakHashMap<View, Boolean>()

    @JvmStatic
    fun install(module: XposedModule, cl: ClassLoader) {
        hookHelper(module, cl)
        hookDataMode(module, cl)
        hookPagerAdapter(module, cl)
        hookBasementFrame(module, cl)
        hookSettingsLongPress(module, cl)
    }

    /**
     * Binds a long-press listener on the top-right "设置" button in "我的淘宝" (DXNativeFrameLayout
     * with contentDescription="设置") to open TaoCoinX module settings — matching PureDuPan's
     * entry interaction while leaving normal taps 100% untouched.
     */
    private fun hookSettingsLongPress(module: XposedModule, cl: ClassLoader) {
        val fragCls = HookKit.loadClass(cl, CLS_FRAGMENT)
        if (fragCls != null) {
            val onResume = ReflectUtil.findMethod(fragCls, "onResume")
            if (onResume != null) {
                HookKit.installMethod(module, F_MTB, "我的淘宝净化", "fragmentOnResume", onResume) { chain ->
                    val res = chain.proceed()
                    try {
                        scheduleBindSettingsBtn(chain.thisObject)
                    } catch (_: Throwable) {
                    }
                    res
                }
            }
        }
        val tbCls = HookKit.loadClass(cl, CLS_TITLEBAR)
        if (tbCls != null) {
            for (m in HookKit.findAllByName(tbCls, "h")) {
                if (m.parameterCount != 4 || !View::class.java.isAssignableFrom(m.parameterTypes[0])) continue
                HookKit.installMethod(module, F_MTB, "我的淘宝净化", "titleBarInit", m) { chain ->
                    val res = chain.proceed()
                    try {
                        val rv = chain.getArg(0) as? View
                        if (rv != null) {
                            rv.post { scanAndBindSettingsBtn(rv) }
                            mainHandler.postDelayed({ scanAndBindSettingsBtn(rv) }, 500L)
                        }
                    } catch (_: Throwable) {
                    }
                    res
                }
            }
        }
    }

    private fun scheduleBindSettingsBtn(fragment: Any?) {
        if (fragment == null) return
        val task = Runnable {
            val v = ReflectUtil.callNoArg(fragment, "getView") as? View
            if (v != null) scanAndBindSettingsBtn(v)
        }
        mainHandler.post(task)
        mainHandler.postDelayed(task, 450L)
        mainHandler.postDelayed(task, 1200L)
    }

    private fun scanAndBindSettingsBtn(root: View?) {
        if (root == null || !root.isAttachedToWindow) return
        try {
            val dm = root.resources.displayMetrics
            findAndBindSettings(root, dm.widthPixels, dm.heightPixels)
        } catch (_: Throwable) {
        }
    }

    private fun findAndBindSettings(v: View?, screenW: Int, screenH: Int) {
        if (v == null || v.visibility != View.VISIBLE) return
        val cd = v.contentDescription
        if (cd != null && "设置" == cd.toString().trim() && v.isClickable) {
            val loc = IntArray(2)
            v.getLocationOnScreen(loc)
            // Restrict strictly to the top-right header "设置" button on 我的淘宝
            if (loc[0] >= screenW / 2 && loc[1] >= 0 && loc[1] < screenH / 4) {
                if (settingsLongPressBound.put(v, true) == null) {
                    v.isLongClickable = true
                    v.setOnLongClickListener { view ->
                        try {
                            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        } catch (_: Throwable) {
                        }
                        var act = State.currentActivity.get()
                        if (act == null && view.context is Activity) {
                            act = view.context as Activity
                        }
                        if (act != null && !act.isFinishing) {
                            FloatingEntry.showPanel(act)
                            return@setOnLongClickListener true
                        }
                        false
                    }
                    State.log("已绑定我的淘宝右上角「设置」长按入口")
                }
                return
            }
        }
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) {
                findAndBindSettings(v.getChildAt(i), screenW, screenH)
            }
        }
    }

    private fun hookHelper(module: XposedModule, cl: ClassLoader) {
        val cls = HookKit.loadClass(cl, CLS_HELPER)
        if (cls == null) {
            HookState.failed(F_MTB, "我的淘宝净化", "MtbNativeBasementHelper", "类不存在")
            return
        }
        // r(FrameLayout, BasementDataMode, tb.h3j) -> void (initial mount into ViewHolder)
        for (m in HookKit.findAllByName(cls, "r")) {
            if (m.returnType != Void.TYPE || m.parameterCount != 3) continue
            if (!FrameLayout::class.java.isAssignableFrom(m.parameterTypes[0])) continue
            HookKit.installMethod(module, F_MTB, "我的淘宝净化", "mountBasement", m) { chain ->
                try {
                    HookState.entry(F_MTB)
                    if (hideBoth()) {
                        val fl = chain.getArg(0) as? FrameLayout
                        if (fl != null) {
                            fl.removeAllViews()
                            val lp = fl.layoutParams
                            if (lp != null) {
                                lp.height = 0
                                fl.layoutParams = lp
                            }
                            fl.visibility = View.GONE
                        }
                        HookState.hit(F_MTB)
                        State.log("我的淘宝：已跳过挂载并隐藏推荐/社区广场容器")
                        return@installMethod null
                    }
                } catch (_: Throwable) {
                }
                chain.proceed()
            }
        }
        // B(BasementDataMode, tb.h3j) -> void (refresh/update)
        for (m in HookKit.findAllByName(cls, "B")) {
            if (m.returnType != Void.TYPE || m.parameterCount != 2) continue
            HookKit.installMethod(module, F_MTB, "我的淘宝净化", "updateBasement", m) { chain ->
                try {
                    HookState.entry(F_MTB)
                    if (hideBoth()) {
                        HookState.hit(F_MTB)
                        return@installMethod null
                    }
                } catch (_: Throwable) {
                }
                chain.proceed()
            }
        }
    }

    private fun hookDataMode(module: XposedModule, cl: ClassLoader) {
        val cls = HookKit.loadClass(cl, CLS_DATA)
        if (cls == null) {
            HookState.failed(F_MTB, "我的淘宝净化", "BasementDataMode", "类不存在")
            return
        }
        val getList = ReflectUtil.findMethod(cls, "getDataList")
        HookKit.installMethod(module, F_MTB, "我的淘宝净化", "getDataList", getList) { chain ->
            val res = chain.proceed()
            try {
                HookState.entry(F_MTB)
                if (res is List<*> && !hideBoth()) {
                    val filtered = filterTabs(res)
                    // Only substitute when non-empty so callers never receive null views.
                    if (filtered.isNotEmpty() && filtered.size != res.size) {
                        HookState.hit(F_MTB)
                        return@installMethod filtered
                    }
                }
            } catch (_: Throwable) {
            }
            res
        }

        val isShow = ReflectUtil.findMethod(cls, "isShowTab")
        HookKit.installMethod(module, F_MTB, "我的淘宝净化", "isShowTab", isShow) { chain ->
            try {
                HookState.entry(F_MTB)
                if (hideBoth()) {
                    HookState.hit(F_MTB)
                    return@installMethod false
                }
            } catch (_: Throwable) {
            }
            chain.proceed()
        }
    }

    private fun hookPagerAdapter(module: XposedModule, cl: ClassLoader) {
        val cls = HookKit.loadClass(cl, CLS_ADAPTER)
        if (cls == null) {
            HookState.failed(F_MTB, "我的淘宝净化", "MtbPagerAdapter", "类不存在")
            return
        }
        val setList = ReflectUtil.findMethod(cls, "i", List::class.java)
        HookKit.installMethod(module, F_MTB, "我的淘宝净化", "setAdapterList", setList) { chain ->
            try {
                HookState.entry(F_MTB)
                val arg0 = chain.getArg(0)
                if (arg0 is List<*> && !hideBoth()) {
                    val filtered = filterTabs(arg0)
                    if (filtered.isNotEmpty() && filtered.size != arg0.size) {
                        HookState.hit(F_MTB)
                        State.log("我的淘宝已过滤底栏卡片: ${arg0.size} -> ${filtered.size}")
                        return@installMethod chain.proceed(arrayOf<Any?>(filtered))
                    }
                }
            } catch (_: Throwable) {
            }
            chain.proceed()
        }
    }

    private fun hookBasementFrame(module: XposedModule, cl: ClassLoader) {
        val cls = HookKit.loadClass(cl, CLS_FRAME)
        if (cls == null) {
            HookState.failed(F_MTB, "我的淘宝净化", "MTBBasementFrameLayout", "类不存在")
            return
        }
        val setWH = ReflectUtil.findMethod(
            cls, "setParamsWidthAndHeight",
            Int::class.javaPrimitiveType!!, Int::class.javaPrimitiveType!!
        )
        HookKit.installMethod(module, F_MTB, "我的淘宝净化", "setParamsWidthAndHeight", setWH) { chain ->
            try {
                HookState.entry(F_MTB)
                if (hideBoth()) {
                    (chain.thisObject as? View)?.visibility = View.GONE
                    HookState.hit(F_MTB)
                    return@installMethod chain.proceed(arrayOf<Any?>(chain.getArg(0), 0))
                }
            } catch (_: Throwable) {
            }
            chain.proceed()
        }

        val setLP = ReflectUtil.findMethod(cls, "setLayoutParams", ViewGroup.LayoutParams::class.java)
        HookKit.installMethod(module, F_MTB, "我的淘宝净化", "setLayoutParams", setLP) { chain ->
            try {
                HookState.entry(F_MTB)
                if (hideBoth()) {
                    (chain.getArg(0) as? ViewGroup.LayoutParams)?.height = 0
                    (chain.thisObject as? View)?.visibility = View.GONE
                    HookState.hit(F_MTB)
                }
            } catch (_: Throwable) {
            }
            chain.proceed()
        }
    }

    private fun filterTabs(src: List<*>): List<Any> {
        val hideRec = PrefsStore.getBool(State.appContext, State.KEY_HIDE_MTB_RECOMMEND, true)
        val hideCom = PrefsStore.getBool(State.appContext, State.KEY_HIDE_MTB_COMMUNITY, true)
        if (!hideRec && !hideCom) return src.filterNotNull()

        val out = ArrayList<Any>()
        for (item in src) {
            if (item == null) continue
            var id = ReflectUtil.asString(ReflectUtil.callNoArg(item, "getId")).trim()
            var name = ReflectUtil.asString(ReflectUtil.callNoArg(item, "getName")).trim()
            if (id.isEmpty() && item is Map<*, *>) {
                val v = item["id"]
                if (v != null) id = v.toString().trim()
            }
            if (name.isEmpty() && item is Map<*, *>) {
                val v = item["name"]
                if (v != null) name = v.toString().trim()
            }
            val isRec = "feeds".equals(id, ignoreCase = true) || "推荐" == name
            val isCom = "xProject".equals(id, ignoreCase = true) || "社区广场" == name
            if ((hideRec && isRec) || (hideCom && isCom)) {
                continue
            }
            out.add(item)
        }
        return out
    }

    private fun hideBoth(): Boolean =
        PrefsStore.getBool(State.appContext, State.KEY_HIDE_MTB_RECOMMEND, true) &&
            PrefsStore.getBool(State.appContext, State.KEY_HIDE_MTB_COMMUNITY, true)
}
