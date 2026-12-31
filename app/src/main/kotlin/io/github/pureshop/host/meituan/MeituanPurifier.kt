package io.github.pureshop.host.meituan

import android.view.MotionEvent
import android.view.ViewGroup
import io.github.libxposed.api.XposedModule
import io.github.pureshop.core.HookKit
import io.github.pureshop.core.HookState
import io.github.pureshop.core.PopupLog
import io.github.pureshop.core.PrefsStore
import io.github.pureshop.core.ReflectUtil
import io.github.pureshop.core.State

/**
 * Meituan splash, popup blocker, and pull-to-refresh disabler.
 */
object MeituanPurifier {
    private const val F_SPLASH = "mt_splash"
    private const val F_POP = "mt_popup"
    private const val F_REFRESH = "mt_refresh"

    @JvmStatic
    fun install(module: XposedModule, cl: ClassLoader) {
        hookSplash(module, cl)
        hookPopup(module, cl)
        hookPullRefresh(module, cl)
    }

    private fun hookSplash(module: XposedModule, cl: ClassLoader) {
        try {
            val cls = cl.loadClass("com.sankuai.ad.common.protocol.model.MTSplashAd")
            val m = cls.getDeclaredMethod("showAd", ViewGroup::class.java)
            HookKit.installMethod(module, F_SPLASH, "开屏广告拦截", "MTSplashAd#showAd", m) { chain ->
                if (PrefsStore.getBool(State.appContext, State.KEY_SKIP_SPLASH, true)) {
                    HookState.hit(F_SPLASH)
                    State.log("已拦截美团开屏广告 MTSplashAd#showAd")
                    return@installMethod null
                }
                chain.proceed()
            }
        } catch (t: Throwable) {
            HookState.failed(F_SPLASH, "开屏广告拦截", "MTSplashAd#showAd", t.javaClass.simpleName)
        }
    }

    private fun hookPopup(module: XposedModule, cl: ClassLoader) {
        runCatching {
            val cls = cl.loadClass("com.meituan.mscpopup.fragment.MSCPopupFragment")
            for (m in cls.declaredMethods) {
                if (m.name == "onResume" || m.name == "onStart") {
                    HookKit.installMethod(module, F_POP, "弹窗屏蔽", "MSCPopupFragment#${m.name}", m) { chain ->
                        val res = chain.proceed()
                        val info = "MSCPopupFragment"
                        PopupLog.record(info)
                        if (PrefsStore.getBool(State.appContext, State.KEY_POP_BLOCK_ENABLED, false)) {
                            val kws = PrefsStore.getString(State.appContext, State.KEY_POP_KEYWORDS, "").trim()
                            if (kws.isEmpty() || State.matchesPopKeyword(State.appContext, info)) {
                                HookState.hit(F_POP)
                                runCatching { ReflectUtil.callNoArg(chain.thisObject, "dismissAllowingStateLoss") }
                            }
                        }
                        res
                    }
                }
            }
        }
    }

    private fun hookPullRefresh(module: XposedModule, cl: ClassLoader) {
        try {
            val ptr = cl.loadClass("com.sankuai.meituan.mbc.ui.PullToRefreshView")
            for (n in arrayOf("j", "onInterceptTouchEvent", "onTouchEvent")) {
                val m = runCatching {
                    if (n == "j") ptr.getDeclaredMethod("j")
                    else ptr.getDeclaredMethod(n, MotionEvent::class.java)
                }.getOrNull() ?: continue
                HookKit.installMethod(module, F_REFRESH, "取消下拉刷新", "PullToRefreshView#$n", m) { chain ->
                    if (PrefsStore.getBool(State.appContext, State.KEY_DISABLE_PULL_REFRESH, false)) {
                        HookState.hit(F_REFRESH)
                        return@installMethod false
                    }
                    chain.proceed()
                }
            }
        } catch (t: Throwable) {
            HookState.failed(F_REFRESH, "取消下拉刷新", "PullToRefreshView", t.javaClass.simpleName)
        }
    }
}
