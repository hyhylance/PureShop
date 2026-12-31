package io.github.pureshop.host.jd

import android.app.Activity
import android.os.Bundle
import android.view.View
import io.github.libxposed.api.XposedModule
import io.github.pureshop.core.HookKit
import io.github.pureshop.core.HookState
import io.github.pureshop.core.PopupLog
import io.github.pureshop.core.PrefsStore
import io.github.pureshop.core.State

/**
 * JD splash, update dialog/red-point, shake switch, and optional popup blocker.
 * Targets verified against com.jingdong.app.mall 16.3.0 (versionCode=103289).
 */
object JdPurifier {
    private const val F_SPLASH = "jd_splash"
    private const val F_UPGRADE = "jd_upgrade"
    private const val F_SHAKE = "jd_shake"
    private const val F_POP = "jd_popup"

    @JvmStatic
    fun install(module: XposedModule, cl: ClassLoader) {
        hookSplash(module, cl)
        hookUpgrade(module, cl)
        hookShake(module, cl)
        hookPopup(module, cl)
    }

    private fun hookSplash(module: XposedModule, cl: ClassLoader) {
        var hits = 0
        try {
            val adAct = cl.loadClass("com.jingdong.app.mall.ad.ADActivity")
            val onCreate = adAct.getDeclaredMethod("onCreate", Bundle::class.java)
            if (HookKit.installMethod(module, F_SPLASH, "开屏广告拦截", "ADActivity#onCreate", onCreate) { chain ->
                    val res = chain.proceed()
                    if (PrefsStore.getBool(State.appContext, State.KEY_SKIP_SPLASH, true)) {
                        (chain.thisObject as? Activity)?.let { act ->
                            act.finish()
                            HookState.hit(F_SPLASH)
                            State.log("已跳过 JD ADActivity 开屏页")
                        }
                    }
                    res
                }) {
                hits++
            }
        } catch (t: Throwable) {
            HookState.failed(F_SPLASH, "开屏广告拦截", "ADActivity#onCreate", t.javaClass.simpleName)
        }

        try {
            val splashView = cl.loadClass("com.jingdong.app.mall.ad.view.BaseSplashView")
            for (m in splashView.declaredMethods) {
                val n = m.name
                if ((n == "b0" || n == "f0" || n == "onLayout") && m.returnType == Void.TYPE) {
                    if (HookKit.installMethod(module, F_SPLASH, "开屏广告拦截", "BaseSplashView#$n", m) { chain ->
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
                                if (n == "onLayout") return@installMethod chain.proceed()
                                return@installMethod null
                            }
                            chain.proceed()
                        }) {
                        hits++
                    }
                }
            }
        } catch (t: Throwable) {
            HookState.failed(F_SPLASH, "开屏广告拦截", "BaseSplashView", t.javaClass.simpleName)
        }

        if (hits == 0) {
            HookState.failed(F_SPLASH, "开屏广告拦截", "splash", "no hooks installed")
        }
    }

    private fun hookUpgrade(module: XposedModule, cl: ClassLoader) {
        try {
            val upd = cl.loadClass("com.jingdong.app.mall.update.UpdateInitialization")
            val falseBoolMethods = setOf(
                "showMyJdLayer", "showMyJdRedPoint", "showMyJdUserSettingsRedPoint"
            )
            val skipVoidMethods = setOf(
                "showMyJdGrayUpdateLayer", "checkMyJdGrayUpdate", "showUpdateDialog"
            )
            for (m in upd.declaredMethods) {
                val n = m.name
                if (n in falseBoolMethods && m.returnType == Boolean::class.javaPrimitiveType) {
                    HookKit.installMethod(module, F_UPGRADE, "跳过更新弹窗", "UpdateInitialization#$n", m) { chain ->
                        if (PrefsStore.getBool(State.appContext, State.KEY_SKIP_UPGRADE, true)) {
                            HookState.hit(F_UPGRADE)
                            return@installMethod false
                        }
                        chain.proceed()
                    }
                }
                if (n in skipVoidMethods && m.returnType == Void.TYPE) {
                    HookKit.installMethod(module, F_UPGRADE, "跳过更新弹窗", "UpdateInitialization#$n", m) { chain ->
                        if (PrefsStore.getBool(State.appContext, State.KEY_SKIP_UPGRADE, true)) {
                            HookState.hit(F_UPGRADE)
                            State.log("已拦截 JD 更新提示: $n")
                            return@installMethod null
                        }
                        chain.proceed()
                    }
                }
            }
        } catch (t: Throwable) {
            HookState.failed(F_UPGRADE, "跳过更新弹窗", "UpdateInitialization", t.javaClass.simpleName)
        }
    }

    private fun hookShake(module: XposedModule, cl: ClassLoader) {
        try {
            val shake = cl.loadClass("com.jingdong.app.mall.home.HomeShakeCtrl")
            val m = shake.getDeclaredMethod("getCurrentShakeSwitch")
            HookKit.installMethod(module, F_SHAKE, "禁用摇一摇触发", "HomeShakeCtrl#getCurrentShakeSwitch", m) { chain ->
                if (PrefsStore.getBool(State.appContext, State.KEY_SKIP_SHAKE, false)) {
                    HookState.hit(F_SHAKE)
                    return@installMethod false
                }
                chain.proceed()
            }
        } catch (t: Throwable) {
            HookState.failed(F_SHAKE, "禁用摇一摇触发", "HomeShakeCtrl", t.javaClass.simpleName)
        }
    }

    private fun hookPopup(module: XposedModule, cl: ClassLoader) {
        try {
            val xpop = cl.loadClass("com.jingdong.common.recommend.ui.RecommendXPoplayer")
            for (m in xpop.declaredMethods) {
                if (m.name == "show" && m.returnType == Void.TYPE) {
                    HookKit.installMethod(module, F_POP, "弹窗屏蔽", "RecommendXPoplayer#show", m) { chain ->
                        val info = "RecommendXPoplayer#${m.parameterCount}"
                        PopupLog.record(info)
                        if (PrefsStore.getBool(State.appContext, State.KEY_POP_BLOCK_ENABLED, false)) {
                            val kws = PrefsStore.getString(State.appContext, State.KEY_POP_KEYWORDS, "").trim()
                            if (kws.isEmpty() || State.matchesPopKeyword(State.appContext, info)) {
                                HookState.hit(F_POP)
                                State.log("已拦截 JD 弹窗: $info")
                                return@installMethod null
                            }
                        }
                        chain.proceed()
                    }
                }
            }
        } catch (t: Throwable) {
            HookState.failed(F_POP, "弹窗屏蔽", "RecommendXPoplayer", t.javaClass.simpleName)
        }
    }
}
