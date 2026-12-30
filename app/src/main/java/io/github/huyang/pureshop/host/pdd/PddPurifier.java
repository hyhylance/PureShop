package io.github.huyang.pureshop.host.pdd;

import io.github.huyang.pureshop.core.HookKit;
import io.github.huyang.pureshop.core.HookState;
import io.github.huyang.pureshop.core.PopupLog;
import io.github.huyang.pureshop.core.PrefsStore;
import io.github.huyang.pureshop.core.State;
import io.github.libxposed.api.XposedModule;

import java.lang.reflect.Method;

/**
 * PDD splash & PopupManager guard.
 * Targets verified against com.xunmeng.pinduoduo 8.38.0 (versionCode=83800).
 */
public final class PddPurifier {
    private static final String F_SPLASH = "pdd_splash";
    private static final String F_POP = "pdd_popup";

    private PddPurifier() {}

    public static void install(XposedModule module, ClassLoader cl) {
        hookSplash(module, cl);
        hookPopup(module, cl);
    }

    private static void hookSplash(XposedModule module, ClassLoader cl) {
        try {
            Class<?> sc = cl.loadClass("com.xunmeng.pinduoduo.splash.SplashConfig");
            Method getTimes = sc.getDeclaredMethod("getShowTimes");
            HookKit.installMethod(module, F_SPLASH, "开屏广告拦截", "SplashConfig#getShowTimes", getTimes, chain -> {
                if (PrefsStore.getBool(State.appContext, State.KEY_SKIP_SPLASH, true)) {
                    HookState.hit(F_SPLASH);
                    return 0;
                }
                return chain.proceed();
            });
        } catch (Throwable t) {
            HookState.failed(F_SPLASH, "开屏广告拦截", "SplashConfig#getShowTimes", t.getClass().getSimpleName());
        }
    }

    private static void hookPopup(XposedModule module, ClassLoader cl) {
        try {
            Class<?> pm = cl.loadClass("com.xunmeng.pinduoduo.popup.PopupManager");
            for (Method m : pm.getDeclaredMethods()) {
                String n = m.getName();
                if ((n.equals("autoRequestPopupAndShow") || n.equals("requestPopupAndShow"))
                    && m.getReturnType() == void.class) {
                    HookKit.installMethod(module, F_POP, "弹窗屏蔽", "PopupManager#" + n, m, chain -> {
                        String pageSn = readPageSn(chain.getThisObject());
                        String info = n + " pageSn=" + pageSn;
                        PopupLog.record(info);
                        if (shouldBlockPopup(info)) {
                            HookState.hit(F_POP);
                            State.log("已拦截 PDD 弹窗: " + info);
                            return null;
                        }
                        return chain.proceed();
                    });
                } else if (n.equals("checkPopupAndShow") && m.getReturnType() == boolean.class) {
                    HookKit.installMethod(module, F_POP, "弹窗屏蔽", "PopupManager#checkPopupAndShow", m, chain -> {
                        String pageSn = readPageSn(chain.getThisObject());
                        String info = "checkPopupAndShow(" + chain.getArg(0) + ") pageSn=" + pageSn;
                        PopupLog.record(info);
                        if (shouldBlockPopup(info)) {
                            HookState.hit(F_POP);
                            State.log("已拦截 PDD 弹窗: " + info);
                            return false;
                        }
                        return chain.proceed();
                    });
                }
            }
        } catch (Throwable t) {
            HookState.failed(F_POP, "弹窗屏蔽", "PopupManager", t.getClass().getSimpleName());
        }
    }

    private static boolean shouldBlockPopup(String info) {
        if (!PrefsStore.getBool(State.appContext, State.KEY_POP_BLOCK_ENABLED, false)) return false;
        String kws = PrefsStore.getString(State.appContext, State.KEY_POP_KEYWORDS, "").trim();
        return kws.isEmpty() || State.matchesPopKeyword(State.appContext, info);
    }

    private static String readPageSn(Object pmObj) {
        if (pmObj == null) return "";
        try {
            Method m = pmObj.getClass().getMethod("getPageSn");
            Object r = m.invoke(pmObj);
            return r == null ? "" : String.valueOf(r);
        } catch (Throwable ignored) {
            return "";
        }
    }
}
