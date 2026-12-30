package io.github.huyang.pureshop.host.ele;

import android.app.Activity;
import android.view.View;
import io.github.huyang.pureshop.core.HookKit;
import io.github.huyang.pureshop.core.HookState;
import io.github.huyang.pureshop.core.PrefsStore;
import io.github.huyang.pureshop.core.ReflectUtil;
import io.github.huyang.pureshop.core.State;
import io.github.huyang.pureshop.ui.HomeBackDialogHelper;
import io.github.libxposed.api.XposedModule;

import java.lang.reflect.Method;
import java.util.List;

/**
 * Taobao Flash (me.ele) homepage Back confirmation dialog (only triggers at Home root).
 * Note: Taobao Flash natively does NOT auto-refresh Home when returning from sub-pages.
 */
public final class EleHomeBackGuard {
    private static final String F_BACK = "ele_home_back";
    private static final String CLS_MAIN = "me.ele.application.ui.Launcher.LauncherActivity";
    private static final String CLS_MAIN_ALIAS = "me.ele.Launcher";

    private EleHomeBackGuard() {}

    public static void install(XposedModule module, ClassLoader cl) {
        try {
            Method obp = Activity.class.getDeclaredMethod("onBackPressed");
            HookKit.installMethod(module, F_BACK, "首页返回刷新确认", "Launcher#onBackPressed", obp, chain -> {
                Object thiz = chain.getThisObject();
                String cn = thiz != null ? thiz.getClass().getName() : "";
                if (thiz instanceof Activity && (CLS_MAIN.equals(cn) || CLS_MAIN_ALIAS.equals(cn))
                    && PrefsStore.getBool(State.appContext, State.KEY_HOME_BACK_DIALOG, true)) {
                    Activity act = (Activity) thiz;
                    Object home = findHomeFragment(act);
                    if (home != null && HomeBackDialogHelper.isFragmentAtRoot(act, home,
                        "HomeFragment", "ReportFragment", "SupportRequestManagerFragment")) {
                        HookState.hit(F_BACK);
                        if (HomeBackDialogHelper.isShowing()) {
                            HomeBackDialogHelper.dismissAndExit(act, "淘宝闪购");
                        } else {
                            HomeBackDialogHelper.show(act, "淘宝闪购", () -> refreshHome(act, home));
                        }
                        return null;
                    }
                }
                return chain.proceed();
            });
        } catch (Throwable t) {
            HookState.failed(F_BACK, "首页返回刷新确认", "Launcher#onBackPressed", t.getClass().getSimpleName());
        }
    }

    private static Object findHomeFragment(Activity act) {
        try {
            Object sfm = ReflectUtil.callNoArg(act, "getSupportFragmentManager");
            if (sfm == null) return null;
            Object list = ReflectUtil.callNoArg(sfm, "getFragments");
            if (list instanceof List) {
                for (Object f : (List<?>) list) {
                    if (f != null && f.getClass().getSimpleName().equals("HomeTMSFragment")) {
                        return f;
                    }
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static void refreshHome(Activity act, Object homeFrag) {
        View root = null;
        try {
            Object gv = ReflectUtil.callNoArg(homeFrag, "getView");
            if (gv instanceof View) root = (View) gv;
        } catch (Throwable ignored) {}
        if (root == null && act.getWindow() != null) root = act.getWindow().getDecorView();
        HomeBackDialogHelper.scrollTopAndRefresh(root);
    }
}
