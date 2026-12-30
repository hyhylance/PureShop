package io.github.huyang.pureshop.host.meituan;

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
 * Meituan homepage Back confirmation dialog (only triggers at true Home root).
 */
public final class MeituanHomeBackGuard {
    private static final String F_BACK = "mt_home_back";
    private static final String CLS_MAIN = "com.meituan.android.pt.homepage.activity.MainActivity";
    private static final String CLS_HOME = "com.meituan.android.pt.homepage.mbc.HomepageMbcFragment";

    private MeituanHomeBackGuard() {}

    public static void install(XposedModule module, ClassLoader cl) {
        try {
            Class<?> main = cl.loadClass(CLS_MAIN);
            Method obp = main.getDeclaredMethod("onBackPressed");
            HookKit.installMethod(module, F_BACK, "首页返回刷新确认", "MainActivity#onBackPressed", obp, chain -> {
                Object thiz = chain.getThisObject();
                if (thiz instanceof Activity && PrefsStore.getBool(State.appContext, State.KEY_HOME_BACK_DIALOG, true)) {
                    Activity act = (Activity) thiz;
                    Object home = findHomeFragment(act);
                    if (home != null && HomeBackDialogHelper.isFragmentAtRoot(act, home,
                        "EventSupportFragment", "ActivityLifeCycleFragment", "ReportFragment", "SupportRequestManagerFragment")) {
                        HookState.hit(F_BACK);
                        if (HomeBackDialogHelper.isShowing()) {
                            HomeBackDialogHelper.dismissAndExit(act, "美团");
                        } else {
                            HomeBackDialogHelper.show(act, "美团", () -> refreshHome(act, home));
                        }
                        return null;
                    }
                }
                return chain.proceed();
            });
        } catch (Throwable t) {
            HookState.failed(F_BACK, "首页返回刷新确认", "MainActivity#onBackPressed", t.getClass().getSimpleName());
        }
    }

    private static Object findHomeFragment(Activity act) {
        try {
            Object sfm = ReflectUtil.callNoArg(act, "getSupportFragmentManager");
            if (sfm == null) return null;
            Object list = ReflectUtil.callNoArg(sfm, "getFragments");
            if (list instanceof List) {
                for (Object f : (List<?>) list) {
                    if (f != null && f.getClass().getName().contains("HomepageMbcFragment")) {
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
