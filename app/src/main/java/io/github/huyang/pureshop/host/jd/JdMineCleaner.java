package io.github.huyang.pureshop.host.jd;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.TextView;
import io.github.huyang.pureshop.core.FloatingEntry;
import io.github.huyang.pureshop.core.HookKit;
import io.github.huyang.pureshop.core.HookState;
import io.github.huyang.pureshop.core.PrefsStore;
import io.github.huyang.pureshop.core.State;
import io.github.libxposed.api.XposedModule;

import java.lang.reflect.Method;
import java.util.WeakHashMap;

/**
 * JD「我的」page cleaner:
 * - Individually hides「推荐」,「潮流好货」, and「点评」tabs inside PersonalRecommendContentLayout.
 * - When all 3 are hidden, collapses PersonalRecommendContentLayout cleanly to 0 height and skips
 *   recommend data requests.
 * - Binds long-press on top-right「设置」(id=cb, contentDescription="设置") to open PureShop panel
 *   without affecting normal tap.
 */
public final class JdMineCleaner {
    private static final String F_MINE = "jd_mine";
    private static final String F_SETTING = "jd_settings_trigger";
    private static final String CLS_PERSONAL_FRAG = "com.jd.lib.personal.view.fragment.JDPersonalFragment";
    private static final String CLS_REC_LAYOUT = "com.jingdong.common.recommend.ui.personal.PersonalRecommendContentLayout";
    private static final String CLS_TAB_SLIDING = "com.jingdong.common.recommend.ui.personal.PersonalTabSliding";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final WeakHashMap<View, Boolean> BOUND_SETTINGS = new WeakHashMap<>();

    private JdMineCleaner() {}

    public static void install(XposedModule module, ClassLoader cl) {
        hookPersonalFragment(module, cl);
        hookPersonalRecommendLayout(module, cl);
        hookPersonalTabSliding(module, cl);
    }

    private static boolean hideRecommend() {
        return PrefsStore.getBool(State.appContext, State.KEY_HIDE_JD_MINE_RECOMMEND, true);
    }

    private static boolean hideTrend() {
        return PrefsStore.getBool(State.appContext, State.KEY_HIDE_JD_MINE_TREND, true);
    }

    private static boolean hideReview() {
        return PrefsStore.getBool(State.appContext, State.KEY_HIDE_JD_MINE_REVIEW, true);
    }

    private static boolean hideAllTabs() {
        return hideRecommend() && hideTrend() && hideReview();
    }

    private static boolean shouldHideTabLabel(String label) {
        if (label == null || label.isEmpty()) return false;
        if (hideRecommend() && label.contains("推荐")) return true;
        if (hideTrend() && label.contains("潮流好货")) return true;
        if (hideReview() && label.contains("点评")) return true;
        return false;
    }

    private static void hookPersonalFragment(XposedModule module, ClassLoader cl) {
        try {
            Class<?> frag = cl.loadClass(CLS_PERSONAL_FRAG);
            for (Method m : frag.getDeclaredMethods()) {
                String n = m.getName();
                if ((n.equals("onResume") || n.equals("onViewCreated") || n.equals("onHiddenChanged"))
                    && m.getReturnType() == void.class) {
                    HookKit.installMethod(module, F_MINE, "我的京东净化", "JDPersonalFragment#" + n, m, chain -> {
                        Object res = chain.proceed();
                        Object thiz = chain.getThisObject();
                        View root = getFragmentView(thiz);
                        if (root != null) {
                            scheduleSweep(root);
                        }
                        return res;
                    });
                }
            }
        } catch (Throwable t) {
            HookState.failed(F_MINE, "我的京东净化", "JDPersonalFragment", t.getClass().getSimpleName());
        }
    }

    private static void hookPersonalRecommendLayout(XposedModule module, ClassLoader cl) {
        try {
            Class<?> rec = cl.loadClass(CLS_REC_LAYOUT);
            for (Method m : rec.getDeclaredMethods()) {
                String n = m.getName();
                if ((n.equals("loadRecommendData") || n.equals("loadRecommendDataNew")
                    || n.equals("loadRecommendSourceExtData") || n.equals("getRecommendSuccess"))
                    && m.getReturnType() == void.class) {
                    HookKit.installMethod(module, F_MINE, "我的京东净化", "PersonalRec#" + n, m, chain -> {
                        if (hideAllTabs()) {
                            Object thiz = chain.getThisObject();
                            if (thiz instanceof View) collapseView((View) thiz);
                            HookState.hit(F_MINE);
                            return null;
                        }
                        Object res = chain.proceed();
                        Object thiz = chain.getThisObject();
                        if (thiz instanceof View) {
                            View v = (View) thiz;
                            v.post(() -> applyOnRecommendLayout(v));
                        }
                        return res;
                    });
                } else if (n.equals("settingSlidingTab") && m.getReturnType() == void.class) {
                    HookKit.installMethod(module, F_MINE, "我的京东净化", "PersonalRec#settingSlidingTab", m, chain -> {
                        Object res = chain.proceed();
                        Object thiz = chain.getThisObject();
                        if (thiz instanceof View) {
                            View v = (View) thiz;
                            v.post(() -> applyOnRecommendLayout(v));
                            MAIN.postDelayed(() -> applyOnRecommendLayout(v), 250);
                        }
                        return res;
                    });
                }
            }
            // Also collapse height in onMeasure when all 3 are hidden (safe fallback via View#onMeasure?)
            try {
                Method om = rec.getDeclaredMethod("onMeasure", int.class, int.class);
                HookKit.installMethod(module, F_MINE, "我的京东净化", "PersonalRec#onMeasure", om, chain -> {
                    if (hideAllTabs() && chain.getThisObject() instanceof View) {
                        View v = (View) chain.getThisObject();
                        v.setVisibility(View.GONE);
                        forceZeroMeasured(v, (Integer) chain.getArg(0));
                        return null;
                    }
                    return chain.proceed();
                });
            } catch (NoSuchMethodException ignored) {
                // onMeasure inherited from RecommendContentLayout / ViewGroup — handled via LayoutParams & parent sweep
            }
        } catch (Throwable t) {
            HookState.failed(F_MINE, "我的京东净化", "PersonalRecommendContentLayout", t.getClass().getSimpleName());
        }

        // Hook inherited onMeasure on RecommendContentLayout guarded by class check
        try {
            Class<?> baseRec = cl.loadClass("com.jingdong.common.recommend.ui.RecommendContentLayout");
            Method om = findMethodUp(baseRec, "onMeasure", int.class, int.class);
            if (om != null && om.getDeclaringClass() != View.class && om.getDeclaringClass() != ViewGroup.class) {
                HookKit.installMethod(module, F_MINE, "我的京东净化", "RecommendContentLayout#onMeasure", om, chain -> {
                    Object thiz = chain.getThisObject();
                    if (thiz instanceof View && CLS_REC_LAYOUT.equals(thiz.getClass().getName()) && hideAllTabs()) {
                        View v = (View) thiz;
                        v.setVisibility(View.GONE);
                        forceZeroMeasured(v, (Integer) chain.getArg(0));
                        return null;
                    }
                    return chain.proceed();
                });
            }
        } catch (Throwable ignored) {}
    }

    private static void hookPersonalTabSliding(XposedModule module, ClassLoader cl) {
        try {
            Class<?> sliding = cl.loadClass(CLS_TAB_SLIDING);
            for (Method m : sliding.getDeclaredMethods()) {
                String n = m.getName();
                if ((n.equals("addTab") || n.equals("notifyDataSetChanged") || n.equals("setHomeTab"))
                    && m.getReturnType() == void.class) {
                    HookKit.installMethod(module, F_MINE, "我的京东净化", "PersonalTabSliding#" + n, m, chain -> {
                        Object res = chain.proceed();
                        Object thiz = chain.getThisObject();
                        if (thiz instanceof View) {
                            View v = (View) thiz;
                            v.post(() -> filterPersonalTabs(v));
                        }
                        return res;
                    });
                }
            }
        } catch (Throwable t) {
            HookState.failed(F_MINE, "我的京东净化", "PersonalTabSliding", t.getClass().getSimpleName());
        }
    }

    private static void scheduleSweep(View root) {
        Runnable r = () -> sweep(root);
        root.post(r);
        MAIN.postDelayed(r, 300);
        MAIN.postDelayed(r, 900);
    }

    private static void sweep(View node) {
        if (node == null) return;
        String cls = node.getClass().getName();
        if (CLS_REC_LAYOUT.equals(cls)) {
            applyOnRecommendLayout(node);
        } else if (CLS_TAB_SLIDING.equals(cls)) {
            filterPersonalTabs(node);
        }
        bindSettingsTriggerIfMatch(node);
        if (node instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) node;
            for (int i = 0; i < vg.getChildCount(); i++) {
                sweep(vg.getChildAt(i));
            }
        }
    }

    private static void applyOnRecommendLayout(View recLayout) {
        if (recLayout == null) return;
        if (hideAllTabs()) {
            collapseView(recLayout);
            HookState.hit(F_MINE);
            return;
        }
        if (recLayout.getVisibility() != View.VISIBLE) {
            recLayout.setVisibility(View.VISIBLE);
        }
        View sliding = findByClass(recLayout, CLS_TAB_SLIDING);
        if (sliding != null) {
            filterPersonalTabs(sliding);
        }
    }

    private static void filterPersonalTabs(View sliding) {
        if (!(sliding instanceof ViewGroup)) return;
        if (hideAllTabs()) {
            ViewParent p = sliding.getParent();
            while (p instanceof View) {
                View pv = (View) p;
                if (CLS_REC_LAYOUT.equals(pv.getClass().getName())) {
                    collapseView(pv);
                    break;
                }
                p = p.getParent();
            }
            return;
        }
        ViewGroup vg = (ViewGroup) sliding;
        // PersonalTabSliding extends PagerSlidingTabStrip (HorizontalScrollView) -> LinearLayout tab container
        ViewGroup container = vg;
        if (vg.getChildCount() == 1 && vg.getChildAt(0) instanceof ViewGroup) {
            container = (ViewGroup) vg.getChildAt(0);
        }
        int visibleCount = 0;
        View firstVisible = null;
        boolean selectedWasHidden = false;
        for (int i = 0; i < container.getChildCount(); i++) {
            View tab = container.getChildAt(i);
            String label = extractLabel(tab);
            if (label.isEmpty()) continue;
            boolean hide = shouldHideTabLabel(label);
            if (hide) {
                if (tab.isSelected()) selectedWasHidden = true;
                if (tab.getVisibility() != View.GONE) {
                    tab.setVisibility(View.GONE);
                    HookState.hit(F_MINE);
                    State.log("已隐藏京东我的标签: " + label);
                }
            } else {
                if (tab.getVisibility() != View.VISIBLE) tab.setVisibility(View.VISIBLE);
                if (firstVisible == null) firstVisible = tab;
                visibleCount++;
            }
        }
        if (selectedWasHidden && firstVisible != null) {
            firstVisible.performClick();
        }
        if (visibleCount == 0 && (hideRecommend() || hideTrend() || hideReview())) {
            ViewParent p = sliding.getParent();
            while (p instanceof View) {
                View pv = (View) p;
                if (CLS_REC_LAYOUT.equals(pv.getClass().getName())) {
                    collapseView(pv);
                    break;
                }
                p = p.getParent();
            }
        }
    }

    private static void collapseView(View v) {
        if (v == null) return;
        v.setVisibility(View.GONE);
        v.setAlpha(0f);
        ViewGroup.LayoutParams lp = v.getLayoutParams();
        if (lp != null && lp.height != 0) {
            lp.height = 0;
            v.setLayoutParams(lp);
        }
        v.requestLayout();
    }

    private static void bindSettingsTriggerIfMatch(View v) {
        if (BOUND_SETTINGS.containsKey(v)) return;
        CharSequence cd = v.getContentDescription();
        if (cd == null || !"设置".equals(cd.toString().trim())) return;
        if (!v.isClickable()) return;
        // Verify it sits inside top-right title area (matches com.jd.lib.personal.feature:id/cb)
        int[] loc = new int[2];
        v.getLocationOnScreen(loc);
        int sw = v.getResources().getDisplayMetrics().widthPixels;
        if (loc[0] < sw / 2 && loc[1] > v.getResources().getDisplayMetrics().heightPixels / 3) return;
        String entry = "";
        try {
            if (v.getId() != View.NO_ID) entry = v.getResources().getResourceEntryName(v.getId());
        } catch (Throwable ignored) {}
        if (!"cb".equals(entry) && loc[1] > v.getResources().getDisplayMetrics().heightPixels / 4) return;

        BOUND_SETTINGS.put(v, Boolean.TRUE);
        v.setLongClickable(true);
        v.setOnLongClickListener(view -> {
            Activity act = findActivity(view.getContext());
            if (act != null) {
                FloatingEntry.showPanel(act);
                HookState.hit(F_SETTING);
                return true;
            }
            return false;
        });
        State.log("已绑定京东「我的-设置」长按打开模块面板");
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

    private static View findByClass(View node, String targetCls) {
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

    private static String extractLabel(View v) {
        StringBuilder sb = new StringBuilder();
        CharSequence cd = v.getContentDescription();
        if (cd != null && cd.length() > 0) sb.append(cd).append(' ');
        if (v instanceof TextView) {
            CharSequence tx = ((TextView) v).getText();
            if (tx != null) sb.append(tx).append(' ');
        } else if (v instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) v;
            for (int i = 0; i < vg.getChildCount(); i++) {
                sb.append(extractLabel(vg.getChildAt(i))).append(' ');
            }
        }
        return sb.toString().trim();
    }

    private static View getFragmentView(Object frag) {
        if (frag == null) return null;
        try {
            Method gv = findMethodUp(frag.getClass(), "getView");
            if (gv != null) {
                Object o = gv.invoke(frag);
                if (o instanceof View) return (View) o;
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static void forceZeroMeasured(View v, int widthSpec) {
        try {
            Method sm = View.class.getDeclaredMethod("setMeasuredDimension", int.class, int.class);
            sm.setAccessible(true);
            sm.invoke(v, View.MeasureSpec.getSize(widthSpec), 0);
        } catch (Throwable ignored) {}
    }

    private static Method findMethodUp(Class<?> cls, String name, Class<?>... params) {
        Class<?> c = cls;
        while (c != null && c != Object.class) {
            try {
                Method m = c.getDeclaredMethod(name, params);
                m.setAccessible(true);
                return m;
            } catch (NoSuchMethodException e) {
                c = c.getSuperclass();
            }
        }
        return null;
    }
}
