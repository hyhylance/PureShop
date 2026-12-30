package io.github.huyang.pureshop.host.jd;

import io.github.huyang.pureshop.core.HookKit;
import io.github.huyang.pureshop.core.HookState;
import io.github.huyang.pureshop.core.PrefsStore;
import io.github.huyang.pureshop.core.State;
import io.github.libxposed.api.XposedModule;

import java.lang.reflect.Method;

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
public final class JdCartRefreshGuard {
    private static final String F_CART = "jd_cart_refresh";
    private static final String EVT_ACTIVE_REFRESH = "ACTIVE_TAB_CLICK_CART_EVENT_FOR_REFRESH";
    private static final String EVT_PRELOAD_APPEAR = "SCSCartPreloadviewWillApperNotification";

    private static volatile boolean preloadAppearSeenOnce = false;

    private JdCartRefreshGuard() {}

    public static void install(XposedModule module, ClassLoader cl) {
        hookPullToRefresh(module, cl, "com.jd.lib.cart.taro.fragment.CartTaroFragment", "CartTaroFragment#pullToRefresh");
        hookPullToRefresh(module, cl, "com.jd.lib.cart.h5.JDShoppingCartMFragment", "JDShoppingCartMFragment#pullToRefresh");
        hookRouterMessage(module, cl);
        hookTaroBridge(module, cl, "com.jingdong.app.mall.bundle.taromodule.module.TaroJDHRMNMessageModuleImpl");
        hookTaroBridge(module, cl, "com.jingdong.app.mall.bundle.taromodule.module.TaroJDHRMNMessageModuleV2Impl");
    }

    private static boolean enabled() {
        return PrefsStore.getBool(State.appContext, State.KEY_JD_DISABLE_CART_AUTO_REFRESH, false);
    }

    private static boolean shouldBlockEvent(String eventName) {
        if (eventName == null || !enabled()) return false;
        if (EVT_ACTIVE_REFRESH.equals(eventName)) return true;
        if (EVT_PRELOAD_APPEAR.equals(eventName)) {
            // Allow the very first appearance so the preloaded cart renders normally;
            // block subsequent re-enter appearance notifications that trigger auto-refresh.
            if (!preloadAppearSeenOnce) {
                preloadAppearSeenOnce = true;
                return false;
            }
            return true;
        }
        return false;
    }

    private static void hookPullToRefresh(XposedModule module, ClassLoader cl, String clsName, String label) {
        try {
            Class<?> cls = cl.loadClass(clsName);
            Method m = cls.getDeclaredMethod("pullToRefresh");
            HookKit.installMethod(module, F_CART, "取消购物车自动刷新", label, m, chain -> {
                if (enabled()) {
                    HookState.hit(F_CART);
                    State.log("已拦截 JD 购物车自动刷新: " + label);
                    return null;
                }
                return chain.proceed();
            });
        } catch (Throwable t) {
            HookState.failed(F_CART, "取消购物车自动刷新", label, t.getClass().getSimpleName());
        }
    }

    private static void hookRouterMessage(XposedModule module, ClassLoader cl) {
        try {
            Class<?> cls = cl.loadClass("com.jingdong.common.unification.router.module.JDHRMNMessageModule");
            for (Method m : cls.getDeclaredMethods()) {
                String n = m.getName();
                if ((n.equals("sendMsgToTaro") || n.equals("sendMsg"))
                    && m.getParameterCount() >= 2
                    && m.getParameterTypes()[0] == String.class) {
                    String label = "JDHRMNMessageModule#" + n;
                    HookKit.installMethod(module, F_CART, "取消购物车自动刷新", label, m, chain -> {
                        Object ev = chain.getArg(0);
                        if (ev instanceof String && shouldBlockEvent((String) ev)) {
                            HookState.hit(F_CART);
                            State.log("已拦截 JD 购物车刷新广播: " + ev);
                            return null;
                        }
                        return chain.proceed();
                    });
                }
            }
        } catch (Throwable t) {
            HookState.failed(F_CART, "取消购物车自动刷新", "JDHRMNMessageModule", t.getClass().getSimpleName());
        }
    }

    private static void hookTaroBridge(XposedModule module, ClassLoader cl, String clsName) {
        try {
            Class<?> cls = cl.loadClass(clsName);
            for (Method m : cls.getDeclaredMethods()) {
                if (m.getName().equals("triggerEvent")
                    && m.getParameterCount() >= 1
                    && m.getParameterTypes()[0] == String.class) {
                    String label = cls.getSimpleName() + "#triggerEvent";
                    HookKit.installMethod(module, F_CART, "取消购物车自动刷新", label, m, chain -> {
                        Object ev = chain.getArg(0);
                        if (ev instanceof String && shouldBlockEvent((String) ev)) {
                            HookState.hit(F_CART);
                            State.log("已拦截 JD Taro 购物车事件: " + ev);
                            return null;
                        }
                        return chain.proceed();
                    });
                }
            }
        } catch (Throwable ignored) {}
    }
}
