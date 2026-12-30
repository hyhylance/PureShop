package io.github.huyang.pureshop.host.jd;

import android.app.Activity;
import android.view.KeyEvent;
import android.view.View;
import io.github.huyang.pureshop.core.HookKit;
import io.github.huyang.pureshop.core.HookState;
import io.github.huyang.pureshop.core.PrefsStore;
import io.github.huyang.pureshop.core.ReflectUtil;
import io.github.huyang.pureshop.core.State;
import io.github.huyang.pureshop.ui.HomeBackDialogHelper;
import io.github.libxposed.api.XposedModule;

import java.lang.reflect.Method;

/**
 * JD homepage Back press confirmation dialog:
 * - 「刷新」: scrolls JD home RecyclerView to top and triggers refresh (with tab re-tap fallback)
 * - 「取消」: stays on JD home
 * - Second Back press: exits JD to background
 */
public final class JdHomeBackGuard {
    private static final String F_BACK = "jd_home_back";
    private static final String CLS_MAIN = "com.jingdong.app.mall.MainFrameActivity";
    private static final String CLS_HOME = "com.jingdong.app.mall.home.JDHomeFragment";

    private JdHomeBackGuard() {}

    public static void install(XposedModule module, ClassLoader cl) {
        hookDisablePullRefresh(module, cl);
        try {
            Class<?> main = cl.loadClass(CLS_MAIN);
            Method okd = main.getDeclaredMethod("onKeyDown", int.class, KeyEvent.class);
            HookKit.installMethod(module, F_BACK, "首页返回刷新确认", "MainFrameActivity#onKeyDown", okd, chain -> {
                try {
                    if (PrefsStore.getBool(State.appContext, State.KEY_HOME_BACK_DIALOG, true)) {
                        Integer code = (Integer) chain.getArg(0);
                        KeyEvent ev = (KeyEvent) chain.getArg(1);
                        Object thiz = chain.getThisObject();
                        if (code != null && code == KeyEvent.KEYCODE_BACK
                            && (ev == null || ev.getRepeatCount() == 0)
                            && thiz instanceof Activity) {
                            Activity act = (Activity) thiz;
                            Object curFrag = ReflectUtil.callNoArg(act, "getCurrentFragment");
                            if (curFrag != null && CLS_HOME.equals(curFrag.getClass().getName())
                                && HomeBackDialogHelper.isFragmentAtRoot(act, curFrag,
                                    "JDNavigationFragment", "SplashFragment", "SupportRequestManagerFragment", "ReportFragment")) {
                                HookState.hit(F_BACK);
                                if (HomeBackDialogHelper.isShowing()) {
                                    HomeBackDialogHelper.dismissAndExit(act, "京东");
                                    return true;
                                }
                                HomeBackDialogHelper.show(act, "京东", () -> refreshJdHome(act, curFrag));
                                return true;
                            }
                        }
                    }
                } catch (Throwable t) {
                    State.log("JD back hook err: " + t.getMessage());
                }
                return chain.proceed();
            });
        } catch (Throwable t) {
            HookState.failed(F_BACK, "首页返回刷新确认", "MainFrameActivity#onKeyDown", t.getClass().getSimpleName());
        }
    }

    private static void hookDisablePullRefresh(XposedModule module, ClassLoader cl) {
        try {
            Class<?> bvr = cl.loadClass("com.jingdong.app.mall.home.pullrefresh.base.BaseVerticalRefresh");
            for (String name : new String[]{"onInterceptTouchEvent", "onTouchEvent"}) {
                Method m = bvr.getDeclaredMethod(name, android.view.MotionEvent.class);
                HookKit.installMethod(module, F_BACK, "取消下拉刷新", "BaseVerticalRefresh#" + name, m, chain -> {
                    if (PrefsStore.getBool(State.appContext, State.KEY_DISABLE_PULL_REFRESH, false)) {
                        HookState.hit(F_BACK);
                        return false;
                    }
                    return chain.proceed();
                });
            }
        } catch (Throwable t) {
            HookState.failed(F_BACK, "取消下拉刷新", "BaseVerticalRefresh", t.getClass().getSimpleName());
        }
    }

    private static void refreshJdHome(Activity act, Object homeFrag) {
        View root = null;
        try {
            Object gv = ReflectUtil.callNoArg(homeFrag, "getView");
            if (gv instanceof View) root = (View) gv;
        } catch (Throwable ignored) {}
        if (root == null && act.getWindow() != null) root = act.getWindow().getDecorView();
        boolean fired = HomeBackDialogHelper.scrollTopAndRefresh(root);
        if (!fired) {
            // Re-tap JD's home tab as a clean fallback
            try {
                ReflectUtil.callNoArg(act, "toHomeActivity");
            } catch (Throwable ignored) {}
        }
    }
}
