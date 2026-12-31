package io.github.pureshop.host.idlefish

import android.view.MotionEvent
import io.github.libxposed.api.XposedModule
import io.github.pureshop.core.HookKit
import io.github.pureshop.core.HookState
import io.github.pureshop.core.PopupLog
import io.github.pureshop.core.PrefsStore
import io.github.pureshop.core.ReflectUtil
import io.github.pureshop.core.State

/**
 * Idlefish splash blocker, PopLayer guard, and pull-to-refresh disabler.
 */
object IdlefishPurifier {
    private const val F_SPLASH = "fish_splash"
    private const val F_POP = "fish_popup"
    private const val F_REFRESH = "fish_refresh"

    @JvmStatic
    fun install(module: XposedModule, cl: ClassLoader) {
        hookSplash(module, cl)
        hookPopLayer(module, cl)
        hookPullRefresh(module, cl)
    }

    private fun hookSplash(module: XposedModule, cl: ClassLoader) {
        runCatching {
            val shower = cl.loadClass("com.taobao.fleamarket.splashad.SplashAdShower")
            for (m in shower.declaredMethods) {
                if ((m.name == "showSplashAd" || m.name == "showCover") && m.returnType == Void.TYPE) {
                    HookKit.installMethod(module, F_SPLASH, "开屏广告拦截", "SplashAdShower#${m.name}", m) { chain ->
                        if (PrefsStore.getBool(State.appContext, State.KEY_SKIP_SPLASH, true)) {
                            HookState.hit(F_SPLASH)
                            State.log("已拦截闲鱼开屏广告 SplashAdShower#${m.name}")
                            return@installMethod null
                        }
                        chain.proceed()
                    }
                }
            }
        }
        runCatching {
            val ctrl = cl.loadClass("com.taobao.fleamarket.splashad.SplashAdController")
            for (m in ctrl.declaredMethods) {
                if (m.name == "requestAndShow" && m.returnType == Void.TYPE) {
                    HookKit.installMethod(module, F_SPLASH, "开屏广告拦截", "SplashAdController#requestAndShow", m) { chain ->
                        if (PrefsStore.getBool(State.appContext, State.KEY_SKIP_SPLASH, true)) {
                            HookState.hit(F_SPLASH)
                            return@installMethod null
                        }
                        chain.proceed()
                    }
                } else if (m.name == "needShowToCSplashAd" && m.returnType == Boolean::class.javaPrimitiveType) {
                    HookKit.installMethod(module, F_SPLASH, "开屏广告拦截", "SplashAdController#needShowToCSplashAd", m) { chain ->
                        if (PrefsStore.getBool(State.appContext, State.KEY_SKIP_SPLASH, true)) {
                            HookState.hit(F_SPLASH)
                            return@installMethod false
                        }
                        chain.proceed()
                    }
                }
            }
        }
    }

    private fun hookPopLayer(module: XposedModule, cl: ClassLoader) {
        try {
            val cls = cl.loadClass("com.alibaba.poplayer.trigger.BaseTriggerService")
            for (m in cls.declaredMethods) {
                if (m.name == "createLayerAndAddRequest" && m.returnType == Void.TYPE) {
                    HookKit.installMethod(module, F_POP, "弹窗屏蔽", "BaseTriggerService#createLayerAndAddRequest", m) { chain ->
                        val req = if (chain.args.isNotEmpty()) chain.getArg(0) else null
                        val info = runCatching {
                            val uri = ReflectUtil.callNoArg(req, "getUri")
                            val cfg = ReflectUtil.callNoArg(req, "getConfigItem")
                            "${uri ?: ""} ${cfg ?: ""}".trim()
                        }.getOrDefault("PopLayer")
                        PopupLog.record(info.ifEmpty { "PopLayer" })
                        if (PrefsStore.getBool(State.appContext, State.KEY_POP_BLOCK_ENABLED, false)) {
                            val kws = PrefsStore.getString(State.appContext, State.KEY_POP_KEYWORDS, "").trim()
                            if (kws.isEmpty() || State.matchesPopKeyword(State.appContext, info)) {
                                HookState.hit(F_POP)
                                return@installMethod null
                            }
                        }
                        chain.proceed()
                    }
                }
            }
        } catch (t: Throwable) {
            HookState.failed(F_POP, "弹窗屏蔽", "BaseTriggerService", t.javaClass.simpleName)
        }
    }

    private fun hookPullRefresh(module: XposedModule, cl: ClassLoader) {
        try {
            val srl = cl.loadClass("com.taobao.idlefish.home.power.ui.TBSwipeRefreshLayout")
            for (m in srl.declaredMethods) {
                when (m.name) {
                    "setPullRefreshEnabled" -> if (m.parameterTypes.size == 1 && m.parameterTypes[0] == Boolean::class.javaPrimitiveType) {
                        HookKit.installMethod(module, F_REFRESH, "取消下拉刷新", "TBSwipeRefreshLayout#setPullRefreshEnabled", m) { chain ->
                            if (PrefsStore.getBool(State.appContext, State.KEY_DISABLE_PULL_REFRESH, false)) {
                                HookState.hit(F_REFRESH)
                                return@installMethod chain.proceed(arrayOf(false))
                            }
                            chain.proceed()
                        }
                    }
                    "onInterceptTouchEvent", "onTouchEvent" -> if (m.parameterTypes.size == 1 && m.parameterTypes[0] == MotionEvent::class.java) {
                        HookKit.installMethod(module, F_REFRESH, "取消下拉刷新", "TBSwipeRefreshLayout#${m.name}", m) { chain ->
                            if (PrefsStore.getBool(State.appContext, State.KEY_DISABLE_PULL_REFRESH, false)) {
                                HookState.hit(F_REFRESH)
                                return@installMethod false
                            }
                            chain.proceed()
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            HookState.failed(F_REFRESH, "取消下拉刷新", "TBSwipeRefreshLayout", t.javaClass.simpleName)
        }
    }
}
