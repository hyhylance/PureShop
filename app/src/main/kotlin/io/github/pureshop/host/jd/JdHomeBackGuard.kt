package io.github.pureshop.host.jd

import android.app.Activity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import io.github.libxposed.api.XposedModule
import io.github.pureshop.core.HookKit
import io.github.pureshop.core.HookState
import io.github.pureshop.core.PrefsStore
import io.github.pureshop.core.ReflectUtil
import io.github.pureshop.core.State
import io.github.pureshop.ui.HomeBackDialogHelper

/**
 * JD homepage Back press confirmation dialog:
 * - 「刷新」: scrolls JD home RecyclerView to top and triggers refresh (with tab re-tap fallback)
 * - 「取消」: stays on JD home
 * - Second Back press: exits JD to background
 */
object JdHomeBackGuard {
    private const val F_BACK = "jd_home_back"
    private const val CLS_MAIN = "com.jingdong.app.mall.MainFrameActivity"
    private const val CLS_HOME = "com.jingdong.app.mall.home.JDHomeFragment"

    @JvmStatic
    fun install(module: XposedModule, cl: ClassLoader) {
        hookDisablePullRefresh(module, cl)
        try {
            val main = cl.loadClass(CLS_MAIN)
            val okd = main.getDeclaredMethod("onKeyDown", Int::class.javaPrimitiveType, KeyEvent::class.java)
            HookKit.installMethod(module, F_BACK, "首页返回刷新确认", "MainFrameActivity#onKeyDown", okd) { chain ->
                try {
                    if (PrefsStore.getBool(State.appContext, State.KEY_HOME_BACK_DIALOG, true)) {
                        val code = chain.getArg(0) as? Int
                        val ev = chain.getArg(1) as? KeyEvent
                        val act = chain.thisObject as? Activity
                        if (code != null && code == KeyEvent.KEYCODE_BACK
                            && (ev == null || ev.repeatCount == 0)
                            && act != null
                        ) {
                            val curFrag = ReflectUtil.callNoArg(act, "getCurrentFragment")
                            if (curFrag != null && CLS_HOME == curFrag.javaClass.name
                                && HomeBackDialogHelper.isFragmentAtRoot(
                                    act,
                                    curFrag,
                                    "JDNavigationFragment",
                                    "SplashFragment",
                                    "SupportRequestManagerFragment",
                                    "ReportFragment"
                                )
                            ) {
                                HookState.hit(F_BACK)
                                if (HomeBackDialogHelper.isShowing()) {
                                    HomeBackDialogHelper.dismissAndExit(act, "京东")
                                    return@installMethod true
                                }
                                HomeBackDialogHelper.show(act, "京东") { refreshJdHome(act, curFrag) }
                                return@installMethod true
                            }
                        }
                    }
                } catch (t: Throwable) {
                    State.log("JD back hook err: ${t.message}")
                }
                chain.proceed()
            }
        } catch (t: Throwable) {
            HookState.failed(F_BACK, "首页返回刷新确认", "MainFrameActivity#onKeyDown", t.javaClass.simpleName)
        }
    }

    private fun hookDisablePullRefresh(module: XposedModule, cl: ClassLoader) {
        try {
            val bvr = cl.loadClass("com.jingdong.app.mall.home.pullrefresh.base.BaseVerticalRefresh")
            for (name in arrayOf("onInterceptTouchEvent", "onTouchEvent")) {
                val m = bvr.getDeclaredMethod(name, MotionEvent::class.java)
                HookKit.installMethod(module, F_BACK, "取消下拉刷新", "BaseVerticalRefresh#$name", m) { chain ->
                    if (PrefsStore.getBool(State.appContext, State.KEY_DISABLE_PULL_REFRESH, false)) {
                        HookState.hit(F_BACK)
                        return@installMethod false
                    }
                    chain.proceed()
                }
            }
        } catch (t: Throwable) {
            HookState.failed(F_BACK, "取消下拉刷新", "BaseVerticalRefresh", t.javaClass.simpleName)
        }
    }

    private fun refreshJdHome(act: Activity, homeFrag: Any) {
        var root = runCatching { ReflectUtil.callNoArg(homeFrag, "getView") as? View }.getOrNull()
        if (root == null && act.window != null) root = act.window.decorView
        val fired = HomeBackDialogHelper.scrollTopAndRefresh(root)
        if (!fired) {
            // Re-tap JD's home tab as a clean fallback
            runCatching { ReflectUtil.callNoArg(act, "toHomeActivity") }
        }
    }
}
