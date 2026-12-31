package io.github.pureshop.host.pdd

import io.github.libxposed.api.XposedModule
import io.github.pureshop.core.HookKit
import io.github.pureshop.core.HookState
import io.github.pureshop.core.PopupLog
import io.github.pureshop.core.PrefsStore
import io.github.pureshop.core.State

/**
 * PDD splash & PopupManager guard.
 * Targets verified against com.xunmeng.pinduoduo 8.38.0 (versionCode=83800).
 */
object PddPurifier {
    private const val F_SPLASH = "pdd_splash"
    private const val F_POP = "pdd_popup"

    @JvmStatic
    fun install(module: XposedModule, cl: ClassLoader) {
        hookSplash(module, cl)
        hookPopup(module, cl)
    }

    private fun hookSplash(module: XposedModule, cl: ClassLoader) {
        try {
            val sc = cl.loadClass("com.xunmeng.pinduoduo.splash.SplashConfig")
            val getTimes = sc.getDeclaredMethod("getShowTimes")
            HookKit.installMethod(module, F_SPLASH, "开屏广告拦截", "SplashConfig#getShowTimes", getTimes) { chain ->
                if (PrefsStore.getBool(State.appContext, State.KEY_SKIP_SPLASH, true)) {
                    HookState.hit(F_SPLASH)
                    return@installMethod 0
                }
                chain.proceed()
            }
        } catch (t: Throwable) {
            HookState.failed(F_SPLASH, "开屏广告拦截", "SplashConfig#getShowTimes", t.javaClass.simpleName)
        }
    }

    private fun hookPopup(module: XposedModule, cl: ClassLoader) {
        try {
            val pm = cl.loadClass("com.xunmeng.pinduoduo.popup.PopupManager")
            for (m in pm.declaredMethods) {
                val n = m.name
                if ((n == "autoRequestPopupAndShow" || n == "requestPopupAndShow")
                    && m.returnType == Void.TYPE
                ) {
                    HookKit.installMethod(module, F_POP, "弹窗屏蔽", "PopupManager#$n", m) { chain ->
                        val pageSn = readPageSn(chain.thisObject)
                        val info = "$n pageSn=$pageSn"
                        PopupLog.record(info)
                        if (shouldBlockPopup(info)) {
                            HookState.hit(F_POP)
                            State.log("已拦截 PDD 弹窗: $info")
                            return@installMethod null
                        }
                        chain.proceed()
                    }
                } else if (n == "checkPopupAndShow" && m.returnType == Boolean::class.javaPrimitiveType) {
                    HookKit.installMethod(module, F_POP, "弹窗屏蔽", "PopupManager#checkPopupAndShow", m) { chain ->
                        val pageSn = readPageSn(chain.thisObject)
                        val info = "checkPopupAndShow(${chain.getArg(0)}) pageSn=$pageSn"
                        PopupLog.record(info)
                        if (shouldBlockPopup(info)) {
                            HookState.hit(F_POP)
                            State.log("已拦截 PDD 弹窗: $info")
                            return@installMethod false
                        }
                        chain.proceed()
                    }
                }
            }
        } catch (t: Throwable) {
            HookState.failed(F_POP, "弹窗屏蔽", "PopupManager", t.javaClass.simpleName)
        }
    }

    private fun shouldBlockPopup(info: String): Boolean {
        if (!PrefsStore.getBool(State.appContext, State.KEY_POP_BLOCK_ENABLED, false)) return false
        val kws = PrefsStore.getString(State.appContext, State.KEY_POP_KEYWORDS, "").trim()
        return kws.isEmpty() || State.matchesPopKeyword(State.appContext, info)
    }

    private fun readPageSn(pmObj: Any?): String {
        if (pmObj == null) return ""
        return runCatching {
            val m = pmObj.javaClass.getMethod("getPageSn")
            m.invoke(pmObj)?.toString().orEmpty()
        }.getOrDefault("")
    }
}
