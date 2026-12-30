package io.github.huyang.pureshop.host.ele;

import android.view.MotionEvent;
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
 * Taobao Flash (me.ele) splash, popup blocker, and pull-to-refresh disabler.
 * Mtop API-level interception for bootup splash & homepage popup lives in EleMineCleaner.
 */
public final class ElePurifier {
    private static final String F_SPLASH = "ele_splash";
    private static final String F_POP = "ele_popup";
    private static final String F_REFRESH = "ele_refresh";

    private ElePurifier() {}

    public static void install(XposedModule module, ClassLoader cl) {
        hookSplash(module, cl);
        hookPopup(module, cl);
        hookPullRefresh(module, cl);
    }

    private static void hookSplash(XposedModule module, ClassLoader cl) {
        try {
            Class<?> sf = cl.loadClass("me.ele.application.ui.splash.SplashFrameLayout");
            Method om = sf.getDeclaredMethod("onMeasure", int.class, int.class);
            HookKit.installMethod(module, F_SPLASH, "开屏广告拦截", "SplashFrameLayout#onMeasure", om, chain -> {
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
                }
                return chain.proceed();
            });
        } catch (Throwable t) {
            HookState.failed(F_SPLASH, "开屏广告拦截", "SplashFrameLayout", t.getClass().getSimpleName());
        }
    }

    private static void hookPopup(XposedModule module, ClassLoader cl) {
        try {
            Class<?> pop = cl.loadClass("me.ele.elepoplayer.c");
            for (Method m : pop.getDeclaredMethods()) {
                String n = m.getName();
                if (n.toLowerCase().contains("show") || n.toLowerCase().contains("trigger") || n.toLowerCase().contains("create")) {
                    HookKit.installMethod(module, F_POP, "弹窗屏蔽", "elepoplayer.c#" + n, m, chain -> {
                        PopupLog.record("elepoplayer#" + n);
                        if (PrefsStore.getBool(State.appContext, State.KEY_POP_BLOCK_ENABLED, false)) {
                            String kws = PrefsStore.getString(State.appContext, State.KEY_POP_KEYWORDS, "").trim();
                            if (kws.isEmpty() || State.matchesPopKeyword(State.appContext, n)) {
                                HookState.hit(F_POP);
                                return m.getReturnType() == boolean.class ? false : null;
                            }
                        }
                        return chain.proceed();
                    });
                }
            }
        } catch (Throwable ignored) {}
    }

    private static void hookPullRefresh(XposedModule module, ClassLoader cl) {
        String[] targets = {
            "me.ele.homepage.view.TMSEmbedSwipeRefreshWrapperLayout",
            "me.ele.components.refresh.EMSwipeRefreshLayout"
        };
        for (String clsName : targets) {
            try {
                Class<?> cls = cl.loadClass(clsName);
                for (String n : new String[]{"onInterceptTouchEvent", "onTouchEvent"}) {
                    Method m = cls.getDeclaredMethod(n, MotionEvent.class);
                    String label = cls.getSimpleName() + "#" + n;
                    HookKit.installMethod(module, F_REFRESH, "取消下拉刷新", label, m, chain -> {
                        if (PrefsStore.getBool(State.appContext, State.KEY_DISABLE_PULL_REFRESH, false)) {
                            HookState.hit(F_REFRESH);
                            return false;
                        }
                        return chain.proceed();
                    });
                }
            } catch (Throwable t) {
                HookState.failed(F_REFRESH, "取消下拉刷新", clsName, t.getClass().getSimpleName());
            }
        }
    }
}
