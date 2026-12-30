package io.github.huyang.pureshop.host.taobao;

import io.github.huyang.pureshop.core.HookKit;
import io.github.huyang.pureshop.core.HookState;
import io.github.huyang.pureshop.core.PrefsStore;
import io.github.huyang.pureshop.core.ReflectUtil;
import io.github.huyang.pureshop.core.State;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import io.github.huyang.pureshop.ui.SettingsWidgets;
import io.github.huyang.pureshop.ui.UiStyle;
import io.github.libxposed.api.XposedModule;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Disables automatic homepage back-refresh (from product/search/external pages)
 * and replaces the homepage Back press with a confirmation dialog:
 *   - 「刷新」: triggers a real homepage refresh
 *   - 「取消」: dismisses the dialog and stays on the current screen
 *   - Second Back press while dialog is visible: exits Taobao (moveTaskToBack)
 */
public final class HomeBackGuard {
    public static final String F_BACK_REFRESH = "back_refresh";
    public static final String F_BACK_DIALOG = "back_dialog";

    private static final String CLS_SMART = "com.taobao.infoflow.taobao.subservice.biz.searchbacksmartrefreshservice.SmartBackRefreshServiceImpl";
    private static final String CLS_CLICK_TRIGGER = "tb.s33";
    private static final String CLS_EXIT = "com.taobao.tao.topmultitab.service.appexit.TaoAppExitServiceImpl";

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final AtomicBoolean DIALOG_SHOWING = new AtomicBoolean(false);
    private static WeakReference<AlertDialog> dialogRef = new WeakReference<>(null);
    private static volatile long dialogShownAt = 0L;

    private HomeBackGuard() {}

    public static void install(XposedModule module, ClassLoader cl) {
        hookSmartBackRefresh(module, cl);
        hookClickBackTrigger(module, cl);
        hookExitByBack(module, cl);
        hookDisablePullRefresh(module, cl);
    }

    private static void hookDisablePullRefresh(XposedModule module, ClassLoader cl) {
        Class<?> cls = HookKit.loadClass(cl, "com.taobao.uikit.extend.component.refresh.TBSwipeRefreshLayout");
        if (cls == null) return;
        Method enable = ReflectUtil.findMethod(cls, "enablePullRefresh", boolean.class);
        if (enable != null) {
            HookKit.installMethod(module, F_BACK_REFRESH, "取消下拉刷新", "TBSwipeRefreshLayout#enablePullRefresh", enable, chain -> {
                if (PrefsStore.getBool(State.appContext, State.KEY_DISABLE_PULL_REFRESH, false)) {
                    return chain.proceed(new Object[]{Boolean.FALSE});
                }
                return chain.proceed();
            });
        }
        Method pullTouch = ReflectUtil.findMethod(cls, "handlePullTouchEvent", android.view.MotionEvent.class, int.class);
        if (pullTouch != null && pullTouch.getReturnType() == boolean.class) {
            HookKit.installMethod(module, F_BACK_REFRESH, "取消下拉刷新", "TBSwipeRefreshLayout#handlePullTouchEvent", pullTouch, chain -> {
                if (PrefsStore.getBool(State.appContext, State.KEY_DISABLE_PULL_REFRESH, false)) {
                    HookState.hit(F_BACK_REFRESH);
                    return Boolean.FALSE;
                }
                return chain.proceed();
            });
        }
    }

    private static void hookSmartBackRefresh(XposedModule module, ClassLoader cl) {
        Class<?> cls = HookKit.loadClass(cl, CLS_SMART);
        if (cls == null) {
            HookState.failed(F_BACK_REFRESH, "首页返回刷新禁用", "SmartBackRefreshServiceImpl", "类不存在");
            return;
        }
        String[] boolMethods = {
            "enableBaseRefresh", "enableIpvBackRefresh", "enableNdIpvRefresh",
            "enableNonFeedRefresh", "enableNormalBackRefresh", "enableOutLinkBackRefresh",
            "enablePaySuccessBackRefresh", "enableSearchBackRefresh", "enableSearchClickCheck"
        };
        for (String name : boolMethods) {
            Method m = ReflectUtil.findMethod(cls, name);
            if (m == null || m.getReturnType() != Boolean.TYPE) continue;
            HookKit.installMethod(module, F_BACK_REFRESH, "首页返回刷新禁用", name, m, chain -> {
                try {
                    HookState.entry(F_BACK_REFRESH);
                    if (PrefsStore.getBool(State.appContext, State.KEY_BLOCK_BACK_REFRESH, true)) {
                        long n = HookState.hit(F_BACK_REFRESH);
                        if (n <= 3L || n % 50L == 0L) {
                            State.log("已阻止首页自动返回刷新: " + name + " (第 " + n + " 次)");
                        }
                        return Boolean.FALSE;
                    }
                } catch (Throwable ignored) {
                }
                return chain.proceed();
            });
        }
    }

    private static void hookClickBackTrigger(XposedModule module, ClassLoader cl) {
        Class<?> cls = HookKit.loadClass(cl, CLS_CLICK_TRIGGER);
        if (cls == null) return;
        Method m = ReflectUtil.findMethod(cls, "a");
        if (m == null || m.getReturnType() != Void.TYPE) return;
        HookKit.installMethod(
            module, F_BACK_REFRESH, "首页返回刷新禁用", "clickBackTrigger", m,
            HookKit.skipVoid(F_BACK_REFRESH, m,
                () -> PrefsStore.getBool(State.appContext, State.KEY_BLOCK_BACK_REFRESH, true),
                "已阻止点击商品返回刷新")
        );
    }

    private static void hookExitByBack(XposedModule module, ClassLoader cl) {
        Class<?> cls = HookKit.loadClass(cl, CLS_EXIT);
        if (cls == null) {
            HookState.failed(F_BACK_DIALOG, "首页返回确认弹窗", "TaoAppExitServiceImpl", "类不存在");
            return;
        }
        Method m = ReflectUtil.findMethod(cls, "exitBy2Click");
        if (m == null || m.getReturnType() != Boolean.TYPE) {
            HookState.failed(F_BACK_DIALOG, "首页返回确认弹窗", "exitBy2Click", "签名不匹配");
            return;
        }
        HookKit.installMethod(module, F_BACK_DIALOG, "首页返回确认弹窗", "exitBy2Click", m, chain -> {
            try {
                HookState.entry(F_BACK_DIALOG);
                if (!PrefsStore.getBool(State.appContext, State.KEY_HOME_BACK_DIALOG, true)) {
                    return chain.proceed();
                }
                Object self = chain.getThisObject();
                Object actObj = ReflectUtil.callNoArg(self, "getActivity");
                if (!(actObj instanceof Activity)) return chain.proceed();
                Activity act = (Activity) actObj;
                if (act.isFinishing()) return chain.proceed();
                if (!DIALOG_SHOWING.get() && !io.github.huyang.pureshop.ui.HomeBackDialogHelper.isBackStackEmpty(act)) {
                    return chain.proceed();
                }

                // Second Back press while dialog is already open -> exit immediately
                if (DIALOG_SHOWING.get()) {
                    dismissDialog();
                    exitApp(act, self);
                    HookState.hit(F_BACK_DIALOG);
                    return Boolean.TRUE;
                }

                showDialog(act, self);
                HookState.hit(F_BACK_DIALOG);
                return Boolean.TRUE;
            } catch (Throwable t) {
                State.log("home back dialog err: " + t.getMessage());
                return chain.proceed();
            }
        });
    }

    private static void showDialog(Activity act, Object exitService) {
        MAIN.post(() -> {
            try {
                if (act.isFinishing() || DIALOG_SHOWING.get()) return;
                final boolean[] handledByButton = new boolean[]{false};
                float d = act.getResources().getDisplayMetrics().density;
                AlertDialog dlg = new AlertDialog.Builder(act, UiStyle.dialogTheme(act))
                    .setTitle("返回提示")
                    .setMessage("是否刷新首页推荐？\n再次按返回键将退出淘宝")
                    .setPositiveButton("刷新", (dlgI, w) -> {
                        handledByButton[0] = true;
                        DIALOG_SHOWING.set(false);
                        dialogRef.clear();
                        triggerHomeRefresh(act, exitService);
                    })
                    .setNegativeButton("取消", (dlgI, w) -> {
                        handledByButton[0] = true;
                        DIALOG_SHOWING.set(false);
                        dialogRef.clear();
                    })
                    .create();

                dlg.setCanceledOnTouchOutside(false);
                // Works for both 3-button Back and Android 17 predictive Back gesture
                dlg.setOnCancelListener(dlgI -> {
                    DIALOG_SHOWING.set(false);
                    dialogRef.clear();
                    if (!handledByButton[0] && (System.currentTimeMillis() - dialogShownAt) >= 200L) {
                        exitApp(act, exitService);
                    }
                });
                dlg.setOnDismissListener(dlgI -> {
                    DIALOG_SHOWING.set(false);
                    dialogRef.clear();
                });

                DIALOG_SHOWING.set(true);
                dialogShownAt = System.currentTimeMillis();
                dialogRef = new WeakReference<>(dlg);
                dlg.create();
                Window win = dlg.getWindow();
                if (win != null) SettingsWidgets.applyCardStyle(win, d, false);
                dlg.show();
                if (win != null) UiStyle.animateDialogEntry(win.getDecorView(), d);
            } catch (Throwable t) {
                DIALOG_SHOWING.set(false);
                State.log("showBackDialog err: " + t.getMessage());
            }
        });
    }

    private static void dismissDialog() {
        MAIN.post(() -> {
            try {
                AlertDialog d = dialogRef.get();
                if (d != null && d.isShowing()) d.dismiss();
            } catch (Throwable ignored) {
            } finally {
                DIALOG_SHOWING.set(false);
                dialogRef.clear();
            }
        });
    }

    private static void exitApp(Activity act, Object exitService) {
        State.log("再次返回，退出淘宝至后台");
        try {
            Object lifecycle = ReflectUtil.getFieldValue(exitService, "mLifecycleService");
            if (lifecycle != null) ReflectUtil.callNoArg(lifecycle, "onWillExit");
        } catch (Throwable ignored) {
        }
        try {
            act.moveTaskToBack(true);
        } catch (Throwable t) {
            try { act.finish(); } catch (Throwable ignored) {}
        }
    }

    /** Triggers Taobao's own homepage SwipeRefreshLayout refresh listener (and scrolls RecyclerView to top). */
    private static void triggerHomeRefresh(Activity act, Object exitService) {
        State.log("用户选择刷新首页");
        MAIN.post(() -> {
            try {
                // 1. Try IPullDownService.setRefreshing(true)
                Object pullDown = ReflectUtil.getFieldValue(exitService, "mPullDownService");
                if (pullDown != null) {
                    try {
                        ReflectUtil.call(pullDown, "setRefreshing", new Class<?>[]{boolean.class}, true);
                    } catch (Throwable ignored) {
                    }
                }
                // 2. Find visible TBSwipeRefreshLayout / HomeSwipeRefreshLayout and fire its OnPullRefreshListener
                View decor = act.getWindow() != null ? act.getWindow().getDecorView() : null;
                if (decor == null) return;
                List<View> refreshViews = new ArrayList<>();
                findBySimpleName(decor, "SwipeRefreshLayout", refreshViews);
                boolean fired = false;
                for (View rv : refreshViews) {
                    if (!rv.isShown()) continue;
                    // Scroll inner RecyclerView to top if present
                    List<View> rcvs = new ArrayList<>();
                    findBySimpleName(rv, "RecyclerView", rcvs);
                    for (View rcv : rcvs) {
                        if (rcv.isShown()) {
                            try {
                                ReflectUtil.call(rcv, "scrollToPosition", new Class<?>[]{int.class}, 0);
                            } catch (Throwable ignored) {
                            }
                        }
                    }
                    // Invoke mOnPullRefreshListener.onRefresh() directly (setRefreshing alone may not trigger it)
                    if (fireRefreshListener(rv)) {
                        fired = true;
                        break;
                    }
                }
                if (!fired) {
                    State.log("未找到活跃下拉刷新监听器，已尝试 IPullDownService.setRefreshing");
                }
            } catch (Throwable t) {
                State.log("triggerHomeRefresh err: " + t.getMessage());
            }
        });
    }

    private static boolean fireRefreshListener(View swipeLayout) {
        Class<?> cls = swipeLayout.getClass();
        while (cls != null && cls != Object.class) {
            for (Field f : cls.getDeclaredFields()) {
                try {
                    f.setAccessible(true);
                    Object v = f.get(swipeLayout);
                    if (v == null) continue;
                    String fn = f.getName().toLowerCase();
                    String tn = f.getType().getName().toLowerCase();
                    if (fn.contains("listener") || tn.contains("onpullrefreshlistener") || tn.contains("onrefreshlistener")) {
                        Method onRef = ReflectUtil.findMethod(v.getClass(), "onRefresh");
                        if (onRef != null) {
                            onRef.setAccessible(true);
                            onRef.invoke(v);
                            State.log("已触发首页刷新回调: " + v.getClass().getName());
                            return true;
                        }
                    }
                } catch (Throwable ignored) {
                }
            }
            cls = cls.getSuperclass();
        }
        return false;
    }

    private static void findBySimpleName(View v, String substr, List<View> out) {
        if (v == null) return;
        if (v.getClass().getSimpleName().contains(substr)) out.add(v);
        if (v instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) v;
            for (int i = 0; i < vg.getChildCount(); i++) {
                findBySimpleName(vg.getChildAt(i), substr, out);
            }
        }
    }
}
