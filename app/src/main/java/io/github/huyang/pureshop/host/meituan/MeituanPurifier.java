package io.github.huyang.pureshop.host.meituan;

import android.view.MotionEvent;
import android.view.ViewGroup;
import io.github.huyang.pureshop.core.HookKit;
import io.github.huyang.pureshop.core.HookState;
import io.github.huyang.pureshop.core.PopupLog;
import io.github.huyang.pureshop.core.PrefsStore;
import io.github.huyang.pureshop.core.ReflectUtil;
import io.github.huyang.pureshop.core.State;
import io.github.libxposed.api.XposedModule;

import java.lang.reflect.Method;

/**
 * Meituan splash, popup blocker, and pull-to-refresh disabler.
 * Verified against com.sankuai.meituan 12.71.402 (versionCode=1200710402).
 */
public final class MeituanPurifier {
    private static final String F_SPLASH = "mt_splash";
    private static final String F_POP = "mt_popup";
    private static final String F_REFRESH = "mt_refresh";

    private MeituanPurifier() {}

    public static void install(XposedModule module, ClassLoader cl) {
        hookSplash(module, cl);
        hookPopup(module, cl);
        hookPullRefresh(module, cl);
    }

    private static void hookSplash(XposedModule module, ClassLoader cl) {
        try {
            Class<?> cls = cl.loadClass("com.sankuai.ad.common.protocol.model.MTSplashAd");
            Method m = cls.getDeclaredMethod("showAd", ViewGroup.class);
            HookKit.installMethod(module, F_SPLASH, "开屏广告拦截", "MTSplashAd#showAd", m, chain -> {
                if (PrefsStore.getBool(State.appContext, State.KEY_SKIP_SPLASH, true)) {
                    HookState.hit(F_SPLASH);
                    State.log("已拦截美团开屏广告 MTSplashAd#showAd");
                    return null;
                }
                return chain.proceed();
            });
        } catch (Throwable t) {
            HookState.failed(F_SPLASH, "开屏广告拦截", "MTSplashAd#showAd", t.getClass().getSimpleName());
        }
    }

    private static void hookPopup(XposedModule module, ClassLoader cl) {
        try {
            Class<?> cls = cl.loadClass("com.meituan.mscpopup.fragment.MSCPopupFragment");
            for (Method m : cls.getDeclaredMethods()) {
                if (m.getName().equals("onResume") || m.getName().equals("onStart")) {
                    HookKit.installMethod(module, F_POP, "弹窗屏蔽", "MSCPopupFragment#" + m.getName(), m, chain -> {
                        Object res = chain.proceed();
                        String info = "MSCPopupFragment";
                        PopupLog.record(info);
                        if (PrefsStore.getBool(State.appContext, State.KEY_POP_BLOCK_ENABLED, false)) {
                            String kws = PrefsStore.getString(State.appContext, State.KEY_POP_KEYWORDS, "").trim();
                            if (kws.isEmpty() || State.matchesPopKeyword(State.appContext, info)) {
                                HookState.hit(F_POP);
                                try {
                                    ReflectUtil.callNoArg(chain.getThisObject(), "dismissAllowingStateLoss");
                                } catch (Throwable ignored) {}
                            }
                        }
                        return res;
                    });
                }
            }
        } catch (Throwable ignored) {}
    }

    private static void hookPullRefresh(XposedModule module, ClassLoader cl) {
        try {
            Class<?> ptr = cl.loadClass("com.sankuai.meituan.mbc.ui.PullToRefreshView");
            for (String n : new String[]{"j", "onInterceptTouchEvent", "onTouchEvent"}) {
                Method m = null;
                if (n.equals("j")) {
                    try { m = ptr.getDeclaredMethod("j"); } catch (NoSuchMethodException ignored) {}
                } else {
                    try { m = ptr.getDeclaredMethod(n, MotionEvent.class); } catch (NoSuchMethodException ignored) {}
                }
                if (m == null) continue;
                final String label = "PullToRefreshView#" + n;
                HookKit.installMethod(module, F_REFRESH, "取消下拉刷新", label, m, chain -> {
                    if (PrefsStore.getBool(State.appContext, State.KEY_DISABLE_PULL_REFRESH, false)) {
                        HookState.hit(F_REFRESH);
                        return false;
                    }
                    return chain.proceed();
                });
            }
        } catch (Throwable t) {
            HookState.failed(F_REFRESH, "取消下拉刷新", "PullToRefreshView", t.getClass().getSimpleName());
        }
    }
}
