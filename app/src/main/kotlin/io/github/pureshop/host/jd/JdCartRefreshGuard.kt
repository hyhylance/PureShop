package io.github.pureshop.host.jd

import io.github.libxposed.api.XposedModule
import io.github.pureshop.core.HookKit
import io.github.pureshop.core.HookState
import io.github.pureshop.core.PrefsStore
import io.github.pureshop.core.State

/**
 * Prevents JD Shopping Cart from auto-refreshing every time the user enters/switches back to the
 * Cart tab, while preserving first-time cart load and manual pull-down refresh.
 *
 * Verified targets in JD 16.3.0 (versionCode=103289):
 * - CartTaroFragment#pullToRefresh() -> broadcasts ACTIVE_TAB_CLICK_CART_EVENT_FOR_REFRESH
 * - JDShoppingCartMFragment#pullToRefresh() -> broadcasts ACTIVE_TAB_CLICK_CART_EVENT_FOR_REFRESH
 * - JDHRMNMessageModule#sendMsgToTaro / sendMsg -> routes cart enter refresh events
 * - TaroJDHRMNMessageModuleImpl / V2Impl#triggerEvent -> delivers events to Taro JS cart
 * - JDShopingCartHostFragment$JDShoppingCartTM#doShow() -> broadcasts SCSCartPreloadviewWillApperNotification
 */
object JdCartRefreshGuard {
    private const val F_CART = "jd_cart_refresh"
    private const val EVT_ACTIVE_REFRESH = "ACTIVE_TAB_CLICK_CART_EVENT_FOR_REFRESH"
    private const val EVT_PRELOAD_APPEAR = "SCSCartPreloadviewWillApperNotification"

    @Volatile
    private var preloadAppearSeenOnce = false

    @JvmStatic
    fun install(module: XposedModule, cl: ClassLoader) {
        hookPullToRefresh(module, cl, "com.jd.lib.cart.taro.fragment.CartTaroFragment", "CartTaroFragment#pullToRefresh")
        hookPullToRefresh(module, cl, "com.jd.lib.cart.h5.JDShoppingCartMFragment", "JDShoppingCartMFragment#pullToRefresh")
        hookRouterMessage(module, cl)
        hookTaroBridge(module, cl, "com.jingdong.app.mall.bundle.taromodule.module.TaroJDHRMNMessageModuleImpl")
        hookTaroBridge(module, cl, "com.jingdong.app.mall.bundle.taromodule.module.TaroJDHRMNMessageModuleV2Impl")
    }

    private fun enabled(): Boolean =
        PrefsStore.getBool(State.appContext, State.KEY_JD_DISABLE_CART_AUTO_REFRESH, false)

    private fun shouldBlockEvent(eventName: String?): Boolean {
        if (eventName == null || !enabled()) return false
        if (EVT_ACTIVE_REFRESH == eventName) return true
        if (EVT_PRELOAD_APPEAR == eventName) {
            // Allow the very first appearance so the preloaded cart renders normally;
            // block subsequent re-enter appearance notifications that trigger auto-refresh.
            if (!preloadAppearSeenOnce) {
                preloadAppearSeenOnce = true
                return false
            }
            return true
        }
        return false
    }

    private fun hookPullToRefresh(module: XposedModule, cl: ClassLoader, clsName: String, label: String) {
        try {
            val cls = cl.loadClass(clsName)
            val m = cls.getDeclaredMethod("pullToRefresh")
            HookKit.installMethod(module, F_CART, "取消购物车自动刷新", label, m) { chain ->
                if (enabled()) {
                    HookState.hit(F_CART)
                    State.log("已拦截 JD 购物车自动刷新: $label")
                    return@installMethod null
                }
                chain.proceed()
            }
        } catch (t: Throwable) {
            HookState.failed(F_CART, "取消购物车自动刷新", label, t.javaClass.simpleName)
        }
    }

    private fun hookRouterMessage(module: XposedModule, cl: ClassLoader) {
        try {
            val cls = cl.loadClass("com.jingdong.common.unification.router.module.JDHRMNMessageModule")
            for (m in cls.declaredMethods) {
                val n = m.name
                if ((n == "sendMsgToTaro" || n == "sendMsg")
                    && m.parameterCount >= 2
                    && m.parameterTypes[0] == String::class.java
                ) {
                    val label = "JDHRMNMessageModule#$n"
                    HookKit.installMethod(module, F_CART, "取消购物车自动刷新", label, m) { chain ->
                        val ev = chain.getArg(0) as? String
                        if (ev != null && shouldBlockEvent(ev)) {
                            HookState.hit(F_CART)
                            State.log("已拦截 JD 购物车刷新广播: $ev")
                            return@installMethod null
                        }
                        chain.proceed()
                    }
                }
            }
        } catch (t: Throwable) {
            HookState.failed(F_CART, "取消购物车自动刷新", "JDHRMNMessageModule", t.javaClass.simpleName)
        }
    }

    private fun hookTaroBridge(module: XposedModule, cl: ClassLoader, clsName: String) {
        runCatching {
            val cls = cl.loadClass(clsName)
            for (m in cls.declaredMethods) {
                if (m.name == "triggerEvent"
                    && m.parameterCount >= 1
                    && m.parameterTypes[0] == String::class.java
                ) {
                    val label = "${cls.simpleName}#triggerEvent"
                    HookKit.installMethod(module, F_CART, "取消购物车自动刷新", label, m) { chain ->
                        val ev = chain.getArg(0) as? String
                        if (ev != null && shouldBlockEvent(ev)) {
                            HookState.hit(F_CART)
                            State.log("已拦截 JD Taro 购物车事件: $ev")
                            return@installMethod null
                        }
                        chain.proceed()
                    }
                }
            }
        }
    }
}
