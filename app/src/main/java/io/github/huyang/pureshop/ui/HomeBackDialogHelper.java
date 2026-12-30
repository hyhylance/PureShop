package io.github.huyang.pureshop.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import io.github.huyang.pureshop.core.ReflectUtil;
import io.github.huyang.pureshop.core.State;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Shared PureDuPan-style home Back confirmation dialog used by JD and PDD
 * (matching Taobao's verified HomeBackGuard experience).
 */
public final class HomeBackDialogHelper {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final AtomicBoolean SHOWING = new AtomicBoolean(false);
    private static WeakReference<AlertDialog> dialogRef = new WeakReference<>(null);
    private static volatile long shownAt = 0L;

    private HomeBackDialogHelper() {}

    public static boolean isShowing() {
        return SHOWING.get();
    }

    public static void dismissAndExit(Activity act, String hostLabel) {
        MAIN.post(() -> {
            try {
                AlertDialog d = dialogRef.get();
                if (d != null && d.isShowing()) d.dismiss();
            } catch (Throwable ignored) {
            } finally {
                SHOWING.set(false);
                dialogRef.clear();
            }
            exitHost(act, hostLabel);
        });
    }

    public static void show(Activity act, String hostLabel, Runnable onRefresh) {
        MAIN.post(() -> {
            try {
                if (act == null || act.isFinishing() || SHOWING.get()) return;
                final boolean[] handledByButton = {false};
                float d = act.getResources().getDisplayMetrics().density;
                AlertDialog dlg = new AlertDialog.Builder(act, UiStyle.dialogTheme(act))
                    .setTitle("返回提示")
                    .setMessage("是否刷新首页推荐？\n再次按返回键将退出" + hostLabel)
                    .setPositiveButton("刷新", (dlgI, w) -> {
                        handledByButton[0] = true;
                        SHOWING.set(false);
                        dialogRef.clear();
                        State.log("用户选择刷新" + hostLabel + "首页");
                        if (onRefresh != null) {
                            try { onRefresh.run(); } catch (Throwable t) {
                                State.log("home refresh err: " + t.getMessage());
                            }
                        }
                    })
                    .setNegativeButton("取消", (dlgI, w) -> {
                        handledByButton[0] = true;
                        SHOWING.set(false);
                        dialogRef.clear();
                    })
                    .create();

                dlg.setCanceledOnTouchOutside(false);
                // Works for both 3-button Back and Android 17 predictive Back gesture
                dlg.setOnCancelListener(dlgI -> {
                    SHOWING.set(false);
                    dialogRef.clear();
                    if (!handledByButton[0] && (System.currentTimeMillis() - shownAt) >= 200L) {
                        exitHost(act, hostLabel);
                    }
                });
                dlg.setOnDismissListener(dlgI -> {
                    SHOWING.set(false);
                    dialogRef.clear();
                });

                SHOWING.set(true);
                shownAt = System.currentTimeMillis();
                dialogRef = new WeakReference<>(dlg);
                dlg.create();
                Window win = dlg.getWindow();
                if (win != null) SettingsWidgets.applyCardStyle(win, d, false);
                dlg.show();
                if (win != null) UiStyle.animateDialogEntry(win.getDecorView(), d);
            } catch (Throwable t) {
                SHOWING.set(false);
                State.log("showBackDialog err: " + t.getMessage());
            }
        });
    }

    public static void exitHost(Activity act, String hostLabel) {
        State.log("再次返回，退出" + hostLabel + "至后台");
        try {
            act.moveTaskToBack(true);
        } catch (Throwable t) {
            try { act.finish(); } catch (Throwable ignored) {}
        }
    }

    /** Scroll visible RecyclerViews inside root to position 0 and fire any SwipeRefresh/PullRefresh listener. */
    public static boolean scrollTopAndRefresh(View root) {
        if (root == null) return false;
        List<View> rcvs = new ArrayList<>();
        findBySubstr(root, "RecyclerView", rcvs);
        for (View rcv : rcvs) {
            if (rcv.isShown()) {
                try {
                    ReflectUtil.call(rcv, "scrollToPosition", new Class<?>[]{int.class}, 0);
                } catch (Throwable ignored) {}
            }
        }
        List<View> refreshViews = new ArrayList<>();
        findBySubstr(root, "Refresh", refreshViews);
        for (View rv : refreshViews) {
            if (!rv.isShown()) continue;
            if (fireRefreshListener(rv)) return true;
        }
        return false;
    }

    private static boolean fireRefreshListener(View v) {
        Class<?> cls = v.getClass();
        while (cls != null && cls != Object.class) {
            for (Field f : cls.getDeclaredFields()) {
                try {
                    f.setAccessible(true);
                    Object obj = f.get(v);
                    if (obj == null) continue;
                    String fn = f.getName().toLowerCase();
                    String tn = f.getType().getName().toLowerCase();
                    if (fn.contains("listener") || tn.contains("refreshlistener")) {
                        Method onRef = ReflectUtil.findMethod(obj.getClass(), "onRefresh");
                        if (onRef != null && onRef.getParameterCount() == 0) {
                            onRef.setAccessible(true);
                            onRef.invoke(obj);
                            return true;
                        }
                    }
                } catch (Throwable ignored) {}
            }
            cls = cls.getSuperclass();
        }
        return false;
    }

    private static void findBySubstr(View v, String substr, List<View> out) {
        if (v == null) return;
        if (v.getClass().getSimpleName().contains(substr)) out.add(v);
        if (v instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) v;
            for (int i = 0; i < vg.getChildCount(); i++) {
                findBySubstr(vg.getChildAt(i), substr, out);
            }
        }
    }

    /**
     * Returns true ONLY when the host Activity is truly at the root of its Home fragment:
     * - Activity is alive and has window focus (no popup/dialog on top)
     * - SupportFragmentManager back stack is empty (no NewSearchFragment / overlay fragment pushed)
     * - homeFrag is added, visible, resumed, and NOT hidden
     * - homeFrag's childFragmentManager back stack is empty
     * - No other visible, resumed non-utility fragment is stacked on top of homeFrag
     */
    public static boolean isFragmentAtRoot(Activity act, Object homeFrag, String... allowedSimpleNames) {
        if (act == null || act.isFinishing() || !act.hasWindowFocus() || homeFrag == null) {
            return false;
        }
        try {
            if (Boolean.TRUE.equals(ReflectUtil.callNoArg(homeFrag, "isHidden"))) return false;
            if (Boolean.FALSE.equals(ReflectUtil.callNoArg(homeFrag, "isVisible"))) return false;
            if (Boolean.FALSE.equals(ReflectUtil.callNoArg(homeFrag, "isResumed"))) return false;
        } catch (Throwable ignored) {}

        // If user is typing in a search box / EditText, let Back close input/search first
        View focused = act.getCurrentFocus();
        if (focused instanceof android.widget.EditText) return false;

        try {
            Object sfm = ReflectUtil.callNoArg(act, "getSupportFragmentManager");
            if (sfm != null) {
                Object bs = ReflectUtil.callNoArg(sfm, "getBackStackEntryCount");
                if (bs instanceof Integer && ((Integer) bs) > 0) return false;
                Object fragsObj = ReflectUtil.callNoArg(sfm, "getFragments");
                if (fragsObj instanceof List) {
                    List<?> frags = (List<?>) fragsObj;
                    for (Object f : frags) {
                        if (f == null || f == homeFrag) continue;
                        if (Boolean.TRUE.equals(ReflectUtil.callNoArg(f, "isHidden"))) continue;
                        if (Boolean.FALSE.equals(ReflectUtil.callNoArg(f, "isVisible"))) continue;
                        if (Boolean.FALSE.equals(ReflectUtil.callNoArg(f, "isResumed"))) continue;
                        String sn = f.getClass().getSimpleName();
                        boolean allowed = false;
                        if (allowedSimpleNames != null) {
                            for (String a : allowedSimpleNames) {
                                if (sn.contains(a)) { allowed = true; break; }
                            }
                        }
                        if (!allowed) {
                            return false;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {}

        try {
            Object cfm = ReflectUtil.callNoArg(homeFrag, "getChildFragmentManager");
            if (cfm != null) {
                Object bs = ReflectUtil.callNoArg(cfm, "getBackStackEntryCount");
                if (bs instanceof Integer && ((Integer) bs) > 0) return false;
            }
        } catch (Throwable ignored) {}

        return true;
    }

    public static boolean isBackStackEmpty(Activity act) {
        if (act == null || act.isFinishing() || !act.hasWindowFocus()) return false;
        View focused = act.getCurrentFocus();
        if (focused instanceof android.widget.EditText) return false;
        try {
            Object sfm = ReflectUtil.callNoArg(act, "getSupportFragmentManager");
            if (sfm != null) {
                Object bs = ReflectUtil.callNoArg(sfm, "getBackStackEntryCount");
                if (bs instanceof Integer && ((Integer) bs) > 0) return false;
            }
        } catch (Throwable ignored) {}
        return true;
    }

    public static void disposeForReload() {
        MAIN.removeCallbacksAndMessages(null);
        AlertDialog d = dialogRef.get();
        if (d != null && d.isShowing()) {
            try { d.dismiss(); } catch (Throwable ignored) {}
        }
        SHOWING.set(false);
        dialogRef.clear();
    }
}
