package io.github.pureshop.host.pdd

import android.app.Activity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import io.github.libxposed.api.XposedModule
import io.github.pureshop.core.HookKit
import io.github.pureshop.core.HookState
import io.github.pureshop.core.PrefsStore
import io.github.pureshop.core.ReflectUtil
import io.github.pureshop.core.State
import io.github.pureshop.ui.HomeBackDialogHelper

/**
 * PDD homepage Back press confirmation dialog:
 * - Hooks HomeActivity#onBackPressed(), MainFrameActivity#onBackPressed(),
 *   HomeFragment#onBackPressed(), and Activity#onKeyDown (filtered to HomeActivity/MainFrameActivity + KEYCODE_BACK).
 * - 「刷新」: invokes HomeFragment#onBottomDoubleTap()/onBottomTap() and scrolls RecyclerView to top
 * - 「取消」: stays on PDD home
 * - Second Back press: exits PDD to background
 */
object PddHomeBackGuard {
    private const val F_BACK = "pdd_home_back"
    private const val CLS_MAIN = "com.xunmeng.pinduoduo.ui.activity.MainFrameActivity"
    private const val CLS_HOME_ACT = "com.xunmeng.pinduoduo.ui.activity.HomeActivity"
    private const val CLS_HOME = "com.xunmeng.pinduoduo.app_home.HomeFragment"

    private fun isPddMainActivity(cls: String): Boolean =
        cls == CLS_HOME_ACT || cls == CLS_MAIN

    @JvmStatic
    fun install(module: XposedModule, cl: ClassLoader) {
        hookDisablePullRefresh(module, cl)
        for (actClsName in arrayOf(CLS_HOME_ACT, CLS_MAIN)) {
            try {
                val actCls = cl.loadClass(actClsName)
                val obp = actCls.getDeclaredMethod("onBackPressed")
                HookKit.installMethod(
                    module,
                    F_BACK,
                    "首页返回刷新确认",
                    "${actCls.simpleName}#onBackPressed",
                    obp
                ) { chain ->
                    HookState.entry(F_BACK)
                    val thiz = chain.thisObject
                    if (thiz is Activity && handleBack(thiz, null, "${actCls.simpleName}#onBackPressed")) {
                        return@installMethod null
                    }
                    chain.proceed()
                }
            } catch (_: NoSuchMethodException) {
                // Subclass inherits onBackPressed from superclass (already hooked)
            } catch (t: Throwable) {
                HookState.failed(F_BACK, "首页返回刷新确认", "$actClsName#onBackPressed", t.javaClass.simpleName)
            }
        }

        try {
            val hf = cl.loadClass(CLS_HOME)
            val hbp = hf.getDeclaredMethod("onBackPressed")
            HookKit.installMethod(module, F_BACK, "首页返回刷新确认", "HomeFragment#onBackPressed", hbp) { chain ->
                HookState.entry(F_BACK)
                val frag = chain.thisObject
                val act = State.currentActivity.get()
                if (act != null && isPddMainActivity(act.javaClass.name)
                    && handleBack(act, frag, "HomeFragment#onBackPressed")
                ) {
                    return@installMethod true
                }
                chain.proceed()
            }
        } catch (t: Throwable) {
            HookState.failed(F_BACK, "首页返回刷新确认", "HomeFragment#onBackPressed", t.javaClass.simpleName)
        }

        try {
            val okd = Activity::class.java.getDeclaredMethod("onKeyDown", Int::class.javaPrimitiveType, KeyEvent::class.java)
            HookKit.installMethod(module, F_BACK, "首页返回刷新确认", "Activity#onKeyDown", okd) { chain ->
                val thiz = chain.thisObject
                if (thiz is Activity && isPddMainActivity(thiz.javaClass.name)) {
                    val code = chain.getArg(0) as? Int
                    val ev = chain.getArg(1) as? KeyEvent
                    if (code == KeyEvent.KEYCODE_BACK && (ev == null || ev.repeatCount == 0)) {
                        HookState.entry(F_BACK)
                        if (handleBack(thiz, null, "onKeyDown")) {
                            return@installMethod true
                        }
                    }
                }
                chain.proceed()
            }
        } catch (t: Throwable) {
            HookState.failed(F_BACK, "首页返回刷新确认", "Activity#onKeyDown", t.javaClass.simpleName)
        }
    }

    private fun hookDisablePullRefresh(module: XposedModule, cl: ClassLoader) {
        try {
            val plv = cl.loadClass("com.xunmeng.pinduoduo.app_base_ui.widget.ProductListView")
            val setEn = plv.getDeclaredMethod("setPullRefreshEnabled", Boolean::class.javaPrimitiveType)
            HookKit.installMethod(module, F_BACK, "取消下拉刷新", "ProductListView#setPullRefreshEnabled", setEn) { chain ->
                if (PrefsStore.getBool(State.appContext, State.KEY_DISABLE_PULL_REFRESH, false)) {
                    HookState.hit(F_BACK)
                    return@installMethod chain.proceed(arrayOf(false))
                }
                chain.proceed()
            }
            val getCan = plv.getDeclaredMethod("getCanPullRefreshListener")
            HookKit.installMethod(module, F_BACK, "取消下拉刷新", "ProductListView#getCanPullRefreshListener", getCan) { chain ->
                if (PrefsStore.getBool(State.appContext, State.KEY_DISABLE_PULL_REFRESH, false)) {
                    return@installMethod null
                }
                chain.proceed()
            }
        } catch (t: Throwable) {
            HookState.failed(F_BACK, "取消下拉刷新", "ProductListView", t.javaClass.simpleName)
        }
        runCatching {
            val ptr = cl.loadClass("in.srain.cube.views.ptr.PtrFrameLayout")
            val sp = ptr.getDeclaredMethod("setPullToRefresh", Boolean::class.javaPrimitiveType)
            HookKit.installMethod(module, F_BACK, "取消下拉刷新", "PtrFrameLayout#setPullToRefresh", sp) { chain ->
                if (PrefsStore.getBool(State.appContext, State.KEY_DISABLE_PULL_REFRESH, false)) {
                    HookState.hit(F_BACK)
                    return@installMethod chain.proceed(arrayOf(false))
                }
                chain.proceed()
            }
        }
    }

    private fun handleBack(act: Activity, knownHomeFrag: Any?, source: String): Boolean {
        return try {
            if (!PrefsStore.getBool(State.appContext, State.KEY_HOME_BACK_DIALOG, true)) return false
            val curFrag = knownHomeFrag ?: ReflectUtil.callNoArg(act, "currentFragment")
            val fragName = curFrag?.javaClass?.name ?: "null"
            if (fragName != CLS_HOME) {
                return false
            }
            if (!HomeBackDialogHelper.isFragmentAtRoot(
                    act,
                    curFrag,
                    "SupportRequestManagerFragment",
                    "ReportFragment",
                    "Glide"
                )
            ) {
                State.log("PDD back ($source) pass-through (not at home root)")
                return false
            }
            // If PDD Home's inner ViewPager is on a non-0 sub-tab (e.g. 政府补贴/百亿补贴),
            // let PDD switch back to tab 0 (推荐) before showing the exit/refresh dialog.
            if (isOnNonRootViewPagerTab(curFrag)) {
                State.log("PDD back ($source) pass-through (inner tab != 0)")
                return false
            }
            HookState.hit(F_BACK)
            if (HomeBackDialogHelper.isShowing()) {
                HomeBackDialogHelper.dismissAndExit(act, "拼多多")
                return true
            }
            HomeBackDialogHelper.show(act, "拼多多") { refreshPddHome(act, curFrag) }
            true
        } catch (t: Throwable) {
            State.log("PDD back err ($source): ${t.message}")
            false
        }
    }

    private fun isOnNonRootViewPagerTab(homeFrag: Any?): Boolean {
        return runCatching {
            val gv = ReflectUtil.callNoArg(homeFrag, "getView") as? View ?: return false
            findNonZeroViewPager(gv)
        }.getOrDefault(false)
    }

    private fun findNonZeroViewPager(v: View?): Boolean {
        if (v == null || v.visibility != View.VISIBLE) return false
        if (v.javaClass.simpleName.contains("CustomViewPager")) {
            val item = ReflectUtil.callNoArg(v, "getCurrentItem")
            if (item is Int && item != 0) return true
        }
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) {
                if (findNonZeroViewPager(v.getChildAt(i))) return true
            }
        }
        return false
    }

    private fun refreshPddHome(act: Activity, homeFrag: Any?) {
        var invoked = false
        runCatching {
            ReflectUtil.callNoArg(homeFrag, "onBottomDoubleTap")
            invoked = true
            State.log("已触发拼多多首页 onBottomDoubleTap 刷新")
        }
        if (!invoked) {
            runCatching { ReflectUtil.callNoArg(homeFrag, "onBottomTap") }
        }
        var root: View? = runCatching {
            ReflectUtil.callNoArg(homeFrag, "getView") as? View
        }.getOrNull()
        if (root == null) root = act.window?.decorView
        HomeBackDialogHelper.scrollTopAndRefresh(root)
    }
}
