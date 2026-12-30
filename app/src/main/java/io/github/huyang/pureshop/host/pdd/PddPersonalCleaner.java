package io.github.huyang.pureshop.host.pdd;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import io.github.huyang.pureshop.core.FloatingEntry;
import io.github.huyang.pureshop.core.HookKit;
import io.github.huyang.pureshop.core.HookState;
import io.github.huyang.pureshop.core.PrefsStore;
import io.github.huyang.pureshop.core.State;
import io.github.libxposed.api.XposedModule;

import java.lang.reflect.Method;
import java.util.WeakHashMap;

/**
 * PDD「个人中心」cleaner:
 * - Hides bottom product recommendations (ConstraintLayout wrapping ScrollSpeedOptProductListView)
 *   inside SpringListView.
 * - Optionally hides the mid-page promo banner (contentDescription="广告图") inside SpringListView.
 * - Binds long-press on the「设置」item inside OtherItemListView to open PureShop panel without
 *   interfering with normal tap.
 */
public final class PddPersonalCleaner {
    private static final String F_MINE = "pdd_personal";
    private static final String F_SETTING = "pdd_settings_trigger";
    private static final String CLS_PERSONAL_FRAG = "com.xunmeng.pinduoduo.personal_center.PersonalFragment";
    private static final String CLS_SPRING_LIST = "com.xunmeng.pinduoduo.personal_center.widget.SpringListView";
    private static final String CLS_PRODUCT_LIST = "com.xunmeng.android_ui.widget.ScrollSpeedOptProductListView";
    private static final String CLS_OTHER_LIST = "com.xunmeng.pinduoduo.personal_center.view.OtherItemListView";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final WeakHashMap<View, Boolean> OBSERVED_LISTS = new WeakHashMap<>();
    private static final WeakHashMap<View, Boolean> BOUND_SETTINGS = new WeakHashMap<>();

    private PddPersonalCleaner() {}

    public static void install(XposedModule module, ClassLoader cl) {
        hookPersonalFragment(module, cl);
        hookSpringListView(module, cl);
    }

    private static boolean hideRecommend() {
        return PrefsStore.getBool(State.appContext, State.KEY_HIDE_PDD_MINE_RECOMMEND, true);
    }

    private static boolean hideBanner() {
        return PrefsStore.getBool(State.appContext, State.KEY_HIDE_PDD_MINE_BANNER, true);
    }

    private static void hookPersonalFragment(XposedModule module, ClassLoader cl) {
        try {
            Class<?> frag = cl.loadClass(CLS_PERSONAL_FRAG);
            for (Method m : frag.getDeclaredMethods()) {
                String n = m.getName();
                if ((n.equals("onResume") || n.equals("onBecomeVisible")
                    || n.equals("onHiddenChanged") || n.equals("onViewCreated"))
                    && m.getReturnType() == void.class) {
                    HookKit.installMethod(module, F_MINE, "个人中心净化", "PersonalFragment#" + n, m, chain -> {
                        Object res = chain.proceed();
                        View root = getFragmentView(chain.getThisObject());
                        if (root != null) {
                            scheduleSweep(root);
                        }
                        return res;
                    });
                }
            }
        } catch (Throwable t) {
            HookState.failed(F_MINE, "个人中心净化", "PersonalFragment", t.getClass().getSimpleName());
        }
    }

    private static void hookSpringListView(XposedModule module, ClassLoader cl) {
        try {
            Class<?> slv = cl.loadClass(CLS_SPRING_LIST);
            Method draw = slv.getDeclaredMethod("draw", android.graphics.Canvas.class);
            HookKit.installMethod(module, F_MINE, "个人中心净化", "SpringListView#draw", draw, chain -> {
                Object thiz = chain.getThisObject();
                if (thiz instanceof ViewGroup) {
                    ViewGroup vg = (ViewGroup) thiz;
                    ensureObserved(vg);
                    cleanSpringList(vg);
                }
                return chain.proceed();
            });
        } catch (Throwable t) {
            HookState.failed(F_MINE, "个人中心净化", "SpringListView#draw", t.getClass().getSimpleName());
        }
    }

    private static void ensureObserved(ViewGroup springList) {
        if (OBSERVED_LISTS.containsKey(springList)) return;
        OBSERVED_LISTS.put(springList, Boolean.TRUE);
        springList.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (v instanceof ViewGroup) cleanSpringList((ViewGroup) v);
        });
    }

    private static void scheduleSweep(View root) {
        Runnable r = () -> sweep(root);
        root.post(r);
        MAIN.postDelayed(r, 250);
        MAIN.postDelayed(r, 850);
    }

    private static void sweep(View node) {
        if (node == null) return;
        String cls = node.getClass().getName();
        if (CLS_SPRING_LIST.equals(cls) && node instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) node;
            ensureObserved(vg);
            cleanSpringList(vg);
            return;
        }
        if (node instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) node;
            for (int i = 0; i < vg.getChildCount(); i++) {
                sweep(vg.getChildAt(i));
            }
        }
    }

    static void cleanSpringList(ViewGroup springList) {
        boolean hr = hideRecommend();
        boolean hb = hideBanner();
        for (int i = 0; i < springList.getChildCount(); i++) {
            View child = springList.getChildAt(i);
            if (child == null) continue;
            if (containsClass(child, CLS_PRODUCT_LIST)) {
                if (hr) {
                    collapseView(child, "个人中心商品推荐");
                    View inner = findByClass(child, CLS_PRODUCT_LIST);
                    if (inner != null) inner.setVisibility(View.GONE);
                    HookState.hit(F_MINE);
                } else if (child.getVisibility() == View.GONE && "pureshop_hidden".equals(child.getTag())) {
                    restoreView(child);
                }
            } else if (hasDesc(child, "广告图")) {
                if (hb) {
                    collapseView(child, "个人中心广告横幅");
                    HookState.hit(F_MINE);
                } else if (child.getVisibility() == View.GONE && "pureshop_hidden".equals(child.getTag())) {
                    restoreView(child);
                }
            } else if (containsClass(child, CLS_OTHER_LIST)) {
                bindSettingsTrigger(child);
            }
        }
    }

    private static void bindSettingsTrigger(View node) {
        if (node == null) return;
        if (!BOUND_SETTINGS.containsKey(node) && node.isClickable()) {
            CharSequence cd = node.getContentDescription();
            if (cd != null && "设置".equals(cd.toString().trim())) {
                BOUND_SETTINGS.put(node, Boolean.TRUE);
                node.setLongClickable(true);
                node.setOnLongClickListener(v -> {
                    Activity act = findActivity(v.getContext());
                    if (act != null) {
                        FloatingEntry.showPanel(act);
                        HookState.hit(F_SETTING);
                        return true;
                    }
                    return false;
                });
                State.log("已绑定拼多多「个人中心-设置」长按打开模块面板");
            }
        }
        if (node instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) node;
            for (int i = 0; i < vg.getChildCount(); i++) {
                bindSettingsTrigger(vg.getChildAt(i));
            }
        }
    }

    private static void collapseView(View v, String reason) {
        boolean changed = v.getVisibility() != View.GONE;
        ViewGroup.LayoutParams lp = v.getLayoutParams();
        if (lp != null && lp.height != 0) {
            lp.height = 0;
            v.setLayoutParams(lp);
            changed = true;
        }
        v.setTag("pureshop_hidden");
        v.setVisibility(View.GONE);
        v.setAlpha(0f);
        if (changed) {
            v.requestLayout();
            State.log("已隐藏拼多多" + reason);
        }
    }

    private static void restoreView(View v) {
        v.setTag(null);
        v.setVisibility(View.VISIBLE);
        v.setAlpha(1f);
        ViewGroup.LayoutParams lp = v.getLayoutParams();
        if (lp != null && lp.height == 0) {
            lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            v.setLayoutParams(lp);
        }
        v.requestLayout();
    }

    static boolean containsClass(View node, String targetCls) {
        return findByClass(node, targetCls) != null;
    }

    static View findByClass(View node, String targetCls) {
        if (node == null) return null;
        if (targetCls.equals(node.getClass().getName())) return node;
        if (node instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) node;
            for (int i = 0; i < vg.getChildCount(); i++) {
                View r = findByClass(vg.getChildAt(i), targetCls);
                if (r != null) return r;
            }
        }
        return null;
    }

    private static boolean hasDesc(View node, String target) {
        if (node == null) return false;
        CharSequence cd = node.getContentDescription();
        if (cd != null && target.equals(cd.toString().trim())) return true;
        if (node instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) node;
            for (int i = 0; i < vg.getChildCount(); i++) {
                if (hasDesc(vg.getChildAt(i), target)) return true;
            }
        }
        return false;
    }

    private static Activity findActivity(Context ctx) {
        Activity cur = State.currentActivity.get();
        if (cur != null && !cur.isFinishing()) return cur;
        if (ctx instanceof Activity) return (Activity) ctx;
        if (ctx instanceof android.content.ContextWrapper) {
            Context base = ((android.content.ContextWrapper) ctx).getBaseContext();
            if (base != ctx) return findActivity(base);
        }
        return null;
    }

    private static View getFragmentView(Object frag) {
        if (frag == null) return null;
        Class<?> c = frag.getClass();
        while (c != null && c != Object.class) {
            try {
                Method gv = c.getDeclaredMethod("getView");
                gv.setAccessible(true);
                Object o = gv.invoke(frag);
                return o instanceof View ? (View) o : null;
            } catch (NoSuchMethodException e) {
                c = c.getSuperclass();
            } catch (Throwable ignored) {
                return null;
            }
        }
        return null;
    }
}
