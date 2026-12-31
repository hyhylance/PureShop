package io.github.pureshop.host.ele

import android.view.MotionEvent
import android.view.View
import io.github.libxposed.api.XposedModule
import io.github.pureshop.core.HookKit
import io.github.pureshop.core.HookState
import io.github.pureshop.core.PopupLog
import io.github.pureshop.core.PrefsStore
import io.github.pureshop.core.State

/**
 * Taobao Flash (me.ele) splash, popup blocker, and pull-to-refresh disabler.
 * Mtop API-level interception for bootup splash & homepage popup lives in EleMineCleaner.
 */
object ElePurifier {
    private const val F_SPLASH = "ele_splash"
    private const val F_POP = "ele_popup"
    private const val F_REFRESH = "ele_refresh"

    @JvmStatic
    fun install(module: XposedModule, cl: ClassLoader) {
        hookSplash(module, cl)
        hookPopup(module, cl)
        hookPullRefresh(module, cl)
    }

    private fun hookSplash(module: XposedModule, cl: ClassLoader) {
        try {
            val sf = cl.loadClass("me.ele.application.ui.splash.SplashFrameLayout")
            val om = sf.getDeclaredMethod("onMeasure", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
            HookKit.installMethod(module, F_SPLASH, "开屏广告拦截", "SplashFrameLayout#onMeasure", om) { chain ->
                if (PrefsStore.getBool(State.appContext, State.KEY_SKIP_SPLASH, true)) {
                    (chain.thisObject as? View)?.let { v ->
                        v.visibility = View.GONE
                        v.alpha = 0f
                        v.layoutParams?.let { lp ->
                            lp.width = 0
                            lp.height = 0
                        }
                    }
                    HookState.hit(F_SPLASH)
                }
                chain.proceed()
            }
        } catch (t: Throwable) {
            HookState.failed(F_SPLASH, "开屏广告拦截", "SplashFrameLayout", t.javaClass.simpleName)
        }
    }

    private fun hookPopup(module: XposedModule, cl: ClassLoader) {
        runCatching {
            val pop = cl.loadClass("me.ele.elepoplayer.c")
            for (m in pop.declaredMethods) {
                val n = m.name
                val lower = n.lowercase()
                if (lower.contains("show") || lower.contains("trigger") || lower.contains("create")) {
                    HookKit.installMethod(module, F_POP, "弹窗屏蔽", "elepoplayer.c#$n", m) { chain ->
                        PopupLog.record("elepoplayer#$n")
                        if (PrefsStore.getBool(State.appContext, State.KEY_POP_BLOCK_ENABLED, false)) {
                            val kws = PrefsStore.getString(State.appContext, State.KEY_POP_KEYWORDS, "").trim()
                            if (kws.isEmpty() || State.matchesPopKeyword(State.appContext, n)) {
                                HookState.hit(F_POP)
                                return@installMethod if (m.returnType == Boolean::class.javaPrimitiveType) false else null
                            }
                        }
                        chain.proceed()
                    }
                }
            }
        }
    }

    private fun hookPullRefresh(module: XposedModule, cl: ClassLoader) {
        val targets = arrayOf(
            "me.ele.homepage.view.TMSEmbedSwipeRefreshWrapperLayout",
            "me.ele.components.refresh.EMSwipeRefreshLayout"
        )
        for (clsName in targets) {
            try {
                val cls = cl.loadClass(clsName)
                for (n in arrayOf("onInterceptTouchEvent", "onTouchEvent")) {
                    val m = cls.getDeclaredMethod(n, MotionEvent::class.java)
                    HookKit.installMethod(module, F_REFRESH, "取消下拉刷新", "${cls.simpleName}#$n", m) { chain ->
                        if (PrefsStore.getBool(State.appContext, State.KEY_DISABLE_PULL_REFRESH, false)) {
                            HookState.hit(F_REFRESH)
                            return@installMethod false
                        }
                        chain.proceed()
                    }
                }
            } catch (t: Throwable) {
                HookState.failed(F_REFRESH, "取消下拉刷新", clsName, t.javaClass.simpleName)
            }
        }
    }
}
