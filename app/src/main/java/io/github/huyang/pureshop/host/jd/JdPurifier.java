package io.github.huyang.pureshop.host.jd;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import io.github.huyang.pureshop.core.HookKit;
import io.github.huyang.pureshop.core.HookState;
import io.github.huyang.pureshop.core.PopupLog;
import io.github.huyang.pureshop.core.PrefsStore;
import io.github.huyang.pureshop.core.State;
import io.github.libxposed.api.XposedModule;

import java.lang.reflect.Method;

/**
 * JD splash, update dialog/red-point, shake switch, and optional popup blocker.
 * Targets verified against com.jingdong.app.mall 16.3.0 (versionCode=103289).
 */
public final class JdPurifier {
    private static final String F_SPLASH = "jd_splash";
    private static final String F_UPGRADE = "jd_upgrade";
    private static final String F_SHAKE = "jd_shake";
    private static final String F_POP = "jd_popup";

    private JdPurifier() {}

    public static void install(XposedModule module, ClassLoader cl) {
        hookSplash(module, cl);
        hookUpgrade(module, cl);
        hookShake(module, cl);
        hookPopup(module, cl);
    }

    private static void hookSplash(XposedModule module, ClassLoader cl) {
        int hits = 0;
        try {
            Class<?> adAct = cl.loadClass("com.jingdong.app.mall.ad.ADActivity");
            Method onCreate = adAct.getDeclaredMethod("onCreate", Bundle.class);
            if (HookKit.installMethod(module, F_SPLASH, "开屏广告拦截", "ADActivity#onCreate", onCreate, chain -> {
                Object res = chain.proceed();
                if (PrefsStore.getBool(State.appContext, State.KEY_SKIP_SPLASH, true)) {
                    Object thiz = chain.getThisObject();
                    if (thiz instanceof Activity) {
                        ((Activity) thiz).finish();
                        HookState.hit(F_SPLASH);
                        State.log("已跳过 JD ADActivity 开屏页");
                    }
                }
                return res;
            })) hits++;
        } catch (Throwable t) {
            HookState.failed(F_SPLASH, "开屏广告拦截", "ADActivity#onCreate", t.getClass().getSimpleName());
        }

        try {
            Class<?> splashView = cl.loadClass("com.jingdong.app.mall.ad.view.BaseSplashView");
            for (Method m : splashView.getDeclaredMethods()) {
                String n = m.getName();
                if ((n.equals("b0") || n.equals("f0") || n.equals("onLayout")) && m.getReturnType() == void.class) {
                    if (HookKit.installMethod(module, F_SPLASH, "开屏广告拦截", "BaseSplashView#" + n, m, chain -> {
                        if (PrefsStore.getBool(State.appContext, State.KEY_SKIP_SPLASH, true)) {
                            Object thiz = chain.getThisObject();
                            if (thiz instanceof View) {
                                View v = (View) thiz;
                                v.setVisibility(View.GONE);
                                v.setAlpha(0f);
                                ViewGroup.LayoutParams lp = v.getLayoutParams();
                                if (lp != null) { lp.width = 0; lp.height = 0; }
                            }
                            HookState.hit(F_SPLASH);
                            if (n.equals("onLayout")) return chain.proceed();
                            return null;
                        }
                        return chain.proceed();
                    })) hits++;
                }
            }
        } catch (Throwable t) {
            HookState.failed(F_SPLASH, "开屏广告拦截", "BaseSplashView", t.getClass().getSimpleName());
        }
        if (hits == 0) {
            HookState.failed(F_SPLASH, "开屏广告拦截", "splash", "no hooks installed");
        }
    }

    private static void hookUpgrade(XposedModule module, ClassLoader cl) {
        try {
            Class<?> upd = cl.loadClass("com.jingdong.app.mall.update.UpdateInitialization");
            String[] falseBoolMethods = {
                "showMyJdLayer", "showMyJdRedPoint", "showMyJdUserSettingsRedPoint"
            };
            String[] skipVoidMethods = {
                "showMyJdGrayUpdateLayer", "checkMyJdGrayUpdate", "showUpdateDialog"
            };
            for (Method m : upd.getDeclaredMethods()) {
                String n = m.getName();
                for (String fb : falseBoolMethods) {
                    if (n.equals(fb) && m.getReturnType() == boolean.class) {
                        HookKit.installMethod(module, F_UPGRADE, "跳过更新弹窗", "UpdateInitialization#" + n, m, chain -> {
                            if (PrefsStore.getBool(State.appContext, State.KEY_SKIP_UPGRADE, true)) {
                                HookState.hit(F_UPGRADE);
                                return false;
                            }
                            return chain.proceed();
                        });
                    }
                }
                for (String sv : skipVoidMethods) {
                    if (n.equals(sv) && m.getReturnType() == void.class) {
                        HookKit.installMethod(module, F_UPGRADE, "跳过更新弹窗", "UpdateInitialization#" + n, m, chain -> {
                            if (PrefsStore.getBool(State.appContext, State.KEY_SKIP_UPGRADE, true)) {
                                HookState.hit(F_UPGRADE);
                                State.log("已拦截 JD 更新提示: " + n);
                                return null;
                            }
                            return chain.proceed();
                        });
                    }
                }
            }
        } catch (Throwable t) {
            HookState.failed(F_UPGRADE, "跳过更新弹窗", "UpdateInitialization", t.getClass().getSimpleName());
        }
    }

    private static void hookShake(XposedModule module, ClassLoader cl) {
        try {
            Class<?> shake = cl.loadClass("com.jingdong.app.mall.home.HomeShakeCtrl");
            Method m = shake.getDeclaredMethod("getCurrentShakeSwitch");
            HookKit.installMethod(module, F_SHAKE, "禁用摇一摇触发", "HomeShakeCtrl#getCurrentShakeSwitch", m, chain -> {
                if (PrefsStore.getBool(State.appContext, State.KEY_SKIP_SHAKE, false)) {
                    HookState.hit(F_SHAKE);
                    return false;
                }
                return chain.proceed();
            });
        } catch (Throwable t) {
            HookState.failed(F_SHAKE, "禁用摇一摇触发", "HomeShakeCtrl", t.getClass().getSimpleName());
        }
    }

    private static void hookPopup(XposedModule module, ClassLoader cl) {
        try {
            Class<?> xpop = cl.loadClass("com.jingdong.common.recommend.ui.RecommendXPoplayer");
            for (Method m : xpop.getDeclaredMethods()) {
                if (m.getName().equals("show") && m.getReturnType() == void.class) {
                    HookKit.installMethod(module, F_POP, "弹窗屏蔽", "RecommendXPoplayer#show", m, chain -> {
                        String info = "RecommendXPoplayer#" + m.getParameterCount();
                        PopupLog.record(info);
                        if (PrefsStore.getBool(State.appContext, State.KEY_POP_BLOCK_ENABLED, false)) {
                            String kws = PrefsStore.getString(State.appContext, State.KEY_POP_KEYWORDS, "").trim();
                            if (kws.isEmpty() || State.matchesPopKeyword(State.appContext, info)) {
                                HookState.hit(F_POP);
                                State.log("已拦截 JD 弹窗: " + info);
                                return null;
                            }
                        }
                        return chain.proceed();
                    });
                }
            }
        } catch (Throwable t) {
            HookState.failed(F_POP, "弹窗屏蔽", "RecommendXPoplayer", t.getClass().getSimpleName());
        }
    }
}
