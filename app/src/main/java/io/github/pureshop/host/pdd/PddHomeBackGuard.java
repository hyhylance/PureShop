package io.github.pureshop.host.pdd;

import android.app.Activity;
import android.view.KeyEvent;
import android.view.View;
import io.github.pureshop.core.HookKit;
import io.github.pureshop.core.HookState;
import io.github.pureshop.core.PrefsStore;
import io.github.pureshop.core.ReflectUtil;
import io.github.pureshop.core.State;
import io.github.pureshop.ui.HomeBackDialogHelper;
import io.github.libxposed.api.XposedModule;

import java.lang.reflect.Method;

/**
 * PDD homepage Back press confirmation dialog:
 * - Hooks MainFrameActivity#onBackPressed(), HomeFragment#onBackPressed(), and
 *   Activity#onKeyDown (filtered to MainFrameActivity + KEYCODE_BACK).
 * - 「刷新」: invokes HomeFragment#onBottomDoubleTap()/onBottomTap() and scrolls RecyclerView to top
 * - 「取消」: stays on PDD home
 * - Second Back press: exits PDD to background
 */
public final class PddHomeBackGuard {
    private static final String F_BACK = "pdd_home_back";
    private static final String CLS_MAIN = "com.xunmeng.pinduoduo.ui.activity.MainFrameActivity";
    private static final String CLS_HOME_ACT = "com.xunmeng.pinduoduo.ui.activity.HomeActivity";
    private static final String CLS_HOME = "com.xunmeng.pinduoduo.app_home.HomeFragment";

    private PddHomeBackGuard() {}

    private static boolean isPddMainActivity(String cls) {
        return CLS_HOME_ACT.equals(cls) || CLS_MAIN.equals(cls);
    }

    public static void install(XposedModule module, ClassLoader cl) {
        hookDisablePullRefresh(module, cl);
        for (String actClsName : new String[]{CLS_HOME_ACT, CLS_MAIN}) {
            try {
                Class<?> actCls = cl.loadClass(actClsName);
                Method obp = actCls.getDeclaredMethod("onBackPressed");
                HookKit.installMethod(module, F_BACK, "首页返回刷新确认", actCls.getSimpleName() + "#onBackPressed", obp, chain -> {
                    HookState.entry(F_BACK);
                    Object thiz = chain.getThisObject();
                    if (thiz instanceof Activity && handleBack((Activity) thiz, null, actCls.getSimpleName() + "#onBackPressed")) {
                        return null;
                    }
                    return chain.proceed();
                });
            } catch (NoSuchMethodException ignored) {
                // Subclass inherits onBackPressed from superclass (already hooked)
            } catch (Throwable t) {
                HookState.failed(F_BACK, "首页返回刷新确认", actClsName + "#onBackPressed", t.getClass().getSimpleName());
            }
        }

        try {
            Class<?> hf = cl.loadClass(CLS_HOME);
            Method hbp = hf.getDeclaredMethod("onBackPressed");
            HookKit.installMethod(module, F_BACK, "首页返回刷新确认", "HomeFragment#onBackPressed", hbp, chain -> {
                HookState.entry(F_BACK);
                Object frag = chain.getThisObject();
                Activity act = State.currentActivity.get();
                if (act != null && isPddMainActivity(act.getClass().getName())
                    && handleBack(act, frag, "HomeFragment#onBackPressed")) {
                    return true;
                }
                return chain.proceed();
            });
        } catch (Throwable t) {
            HookState.failed(F_BACK, "首页返回刷新确认", "HomeFragment#onBackPressed", t.getClass().getSimpleName());
        }

        try {
            Method okd = Activity.class.getDeclaredMethod("onKeyDown", int.class, KeyEvent.class);
            HookKit.installMethod(module, F_BACK, "首页返回刷新确认", "Activity#onKeyDown", okd, chain -> {
                Object thiz = chain.getThisObject();
                if (thiz instanceof Activity && isPddMainActivity(thiz.getClass().getName())) {
                    Integer code = (Integer) chain.getArg(0);
                    KeyEvent ev = (KeyEvent) chain.getArg(1);
                    if (code != null && code == KeyEvent.KEYCODE_BACK
                        && (ev == null || ev.getRepeatCount() == 0)) {
                        HookState.entry(F_BACK);
                        if (handleBack((Activity) thiz, null, "onKeyDown")) {
                            return true;
                        }
                    }
                }
                return chain.proceed();
            });
        } catch (Throwable t) {
            HookState.failed(F_BACK, "首页返回刷新确认", "Activity#onKeyDown", t.getClass().getSimpleName());
        }
    }

    private static void hookDisablePullRefresh(XposedModule module, ClassLoader cl) {
        try {
            Class<?> plv = cl.loadClass("com.xunmeng.pinduoduo.app_base_ui.widget.ProductListView");
            Method setEn = plv.getDeclaredMethod("setPullRefreshEnabled", boolean.class);
            HookKit.installMethod(module, F_BACK, "取消下拉刷新", "ProductListView#setPullRefreshEnabled", setEn, chain -> {
                if (PrefsStore.getBool(State.appContext, State.KEY_DISABLE_PULL_REFRESH, false)) {
                    HookState.hit(F_BACK);
                    return chain.proceed(new Object[]{false});
                }
                return chain.proceed();
            });
            Method getCan = plv.getDeclaredMethod("getCanPullRefreshListener");
            HookKit.installMethod(module, F_BACK, "取消下拉刷新", "ProductListView#getCanPullRefreshListener", getCan, chain -> {
                if (PrefsStore.getBool(State.appContext, State.KEY_DISABLE_PULL_REFRESH, false)) {
                    return null;
                }
                return chain.proceed();
            });
        } catch (Throwable t) {
            HookState.failed(F_BACK, "取消下拉刷新", "ProductListView", t.getClass().getSimpleName());
        }
        try {
            Class<?> ptr = cl.loadClass("in.srain.cube.views.ptr.PtrFrameLayout");
            Method sp = ptr.getDeclaredMethod("setPullToRefresh", boolean.class);
            HookKit.installMethod(module, F_BACK, "取消下拉刷新", "PtrFrameLayout#setPullToRefresh", sp, chain -> {
                if (PrefsStore.getBool(State.appContext, State.KEY_DISABLE_PULL_REFRESH, false)) {
                    HookState.hit(F_BACK);
                    return chain.proceed(new Object[]{false});
                }
                return chain.proceed();
            });
        } catch (Throwable ignored) {}
    }

    private static boolean handleBack(Activity act, Object knownHomeFrag, String source) {
        try {
            if (!PrefsStore.getBool(State.appContext, State.KEY_HOME_BACK_DIALOG, true)) return false;
            Object curFrag = knownHomeFrag != null ? knownHomeFrag : ReflectUtil.callNoArg(act, "currentFragment");
            String fragName = curFrag == null ? "null" : curFrag.getClass().getName();
            if (!CLS_HOME.equals(fragName)) {
                return false;
            }
            if (!HomeBackDialogHelper.isFragmentAtRoot(act, curFrag,
                "SupportRequestManagerFragment", "ReportFragment", "Glide")) {
                State.log("PDD back (" + source + ") pass-through (not at home root)");
                return false;
            }
            // If PDD Home's inner ViewPager is on a non-0 sub-tab (e.g. 政府补贴/百亿补贴),
            // let PDD switch back to tab 0 (推荐) before showing the exit/refresh dialog.
            if (isOnNonRootViewPagerTab(curFrag)) {
                State.log("PDD back (" + source + ") pass-through (inner tab != 0)");
                return false;
            }
            HookState.hit(F_BACK);
            if (HomeBackDialogHelper.isShowing()) {
                HomeBackDialogHelper.dismissAndExit(act, "拼多多");
                return true;
            }
            HomeBackDialogHelper.show(act, "拼多多", () -> refreshPddHome(act, curFrag));
            return true;
        } catch (Throwable t) {
            State.log("PDD back err (" + source + "): " + t.getMessage());
            return false;
        }
    }

    private static boolean isOnNonRootViewPagerTab(Object homeFrag) {
        try {
            Object gv = ReflectUtil.callNoArg(homeFrag, "getView");
            if (!(gv instanceof View)) return false;
            return findNonZeroViewPager((View) gv);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean findNonZeroViewPager(View v) {
        if (v == null || v.getVisibility() != View.VISIBLE) return false;
        if (v.getClass().getSimpleName().contains("CustomViewPager")) {
            Object item = ReflectUtil.callNoArg(v, "getCurrentItem");
            if (item instanceof Integer && ((Integer) item) != 0) return true;
        }
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup vg = (android.view.ViewGroup) v;
            for (int i = 0; i < vg.getChildCount(); i++) {
                if (findNonZeroViewPager(vg.getChildAt(i))) return true;
            }
        }
        return false;
    }

    private static void refreshPddHome(Activity act, Object homeFrag) {
        boolean invoked = false;
        try {
            ReflectUtil.callNoArg(homeFrag, "onBottomDoubleTap");
            invoked = true;
            State.log("已触发拼多多首页 onBottomDoubleTap 刷新");
        } catch (Throwable ignored) {}
        if (!invoked) {
            try {
                ReflectUtil.callNoArg(homeFrag, "onBottomTap");
            } catch (Throwable ignored) {}
        }
        View root = null;
        try {
            Object gv = ReflectUtil.callNoArg(homeFrag, "getView");
            if (gv instanceof View) root = (View) gv;
        } catch (Throwable ignored) {}
        if (root == null && act.getWindow() != null) root = act.getWindow().getDecorView();
        HomeBackDialogHelper.scrollTopAndRefresh(root);
    }
}
