package io.github.huyang.pureshop.host.jd;

import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import io.github.huyang.pureshop.core.HookKit;
import io.github.huyang.pureshop.core.HookState;
import io.github.huyang.pureshop.core.PrefsStore;
import io.github.huyang.pureshop.core.ReflectUtil;
import io.github.huyang.pureshop.core.State;
import io.github.huyang.pureshop.ui.FloatingBarController;
import io.github.libxposed.api.XposedModule;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * JD bottom navigation bar cleaner:
 * - Discovers AiNavigationButton tabs (首页 / 逛 / 消息 / 购物车 / 我的)
 * - Hides user-selected tabs (protects 首页 and 我的)
 * - Hides AiRedPointView badges
 * - Optionally hides「东东AI入口」(AIJoyContent) floating button
 */
public final class JdTabBarCleaner {
    private static final String F_TAB = "jd_tabbar";
    private static final String F_BADGE = "jd_badge";
    private static final String CLS_NAV_FRAG = "com.jingdong.app.mall.navigationbar.JDNavigationFragment";
    private static final String CLS_NAV_BOX = "com.jingdong.app.mall.navigationbar.refactor.view.NavBoxContainer";
    private static final String CLS_NAV_GROUP = "com.jingdong.app.mall.navigationbar.refactor.view.AiNavigationGroup";
    private static final String CLS_NAV_SHADOW = "com.jingdong.app.mall.navigationbar.refactor.view.AiTabSelectShadow";
    private static final String CLS_NAV_BTN = "com.jingdong.app.mall.navigationbar.refactor.view.AiNavigationButton";
    private static final String CLS_RED_POINT = "com.jingdong.app.mall.navigationbar.refactor.view.AiRedPointView";
    private static final List<String> PROTECTED = Arrays.asList("首页", "我的");
    private static final LinkedHashSet<String> DISCOVERED = new LinkedHashSet<>();
    private static final WeakHashMap<View, Boolean> OBSERVED = new WeakHashMap<>();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private JdTabBarCleaner() {}

    public static void install(XposedModule module, ClassLoader cl) {
        hookNavFragment(module, cl);
        hookNavBox(module, cl);
        hookNavGroup(module, cl);
        hookNavButton(module, cl);
        hookRedPoint(module, cl);
        hookAiJoyContent(module, cl);
    }

    /** Size NavBoxContainer before its first draw pass (no global RelativeLayout/View hook overhead). */
    private static void hookNavBox(XposedModule module, ClassLoader cl) {
        try {
            Class<?> box = cl.loadClass(CLS_NAV_BOX);
            for (Method m : box.getDeclaredMethods()) {
                if (m.getName().equals("a") && m.getParameterCount() == 1 && m.getParameterTypes()[0] == boolean.class) {
                    HookKit.installMethod(module, F_TAB, "底栏净化", "NavBoxContainer#a", m, chain -> {
                        Object res = chain.proceed();
                        Object thiz = chain.getThisObject();
                        if (thiz instanceof ViewGroup) {
                            FloatingBarController.preSizeJdBar((ViewGroup) thiz);
                        }
                        return res;
                    });
                }
            }
        } catch (Throwable ignored) {}
        try {
            Class<?> nf = cl.loadClass(CLS_NAV_FRAG);
            for (Method m : nf.getDeclaredMethods()) {
                String n = m.getName();
                if ((n.equals("onViewCreated") || n.equals("onCreateView")) && m.getParameterCount() >= 2) {
                    HookKit.installMethod(module, F_TAB, "底栏净化", "JDNavigationFragment#" + n, m, chain -> {
                        Object res = chain.proceed();
                        View v = res instanceof View ? (View) res : getFragmentView(chain.getThisObject());
                        if (v != null) {
                            View box = findByClass(v, CLS_NAV_BOX);
                            if (box instanceof ViewGroup) {
                                FloatingBarController.preSizeJdBar((ViewGroup) box);
                                applyOnRoot(v);
                            }
                        }
                        return res;
                    });
                }
            }
        } catch (Throwable ignored) {}
    }

    /** Block JD's AIJoyContent from frame 0 so the blank AI circle never flashes on cold start. */
    private static void hookAiJoyContent(XposedModule module, ClassLoader cl) {
        try {
            Class<?> aj = cl.loadClass("com.jingdong.app.mall.navigationbar.refactor.view.aijoy.AIJoyContent");
            for (Method m : aj.getDeclaredMethods()) {
                String n = m.getName();
                if ((n.equals("b") || n.equals("c") || n.equals("h") || n.equals("i") || n.equals("onViewAdded"))
                    && m.getReturnType() == void.class) {
                    HookKit.installMethod(module, F_TAB, "底栏净化", "AIJoyContent#" + n, m, chain -> {
                        if (PrefsStore.getBool(State.appContext, State.KEY_HIDE_JD_AI_FAB, false)) {
                            Object thiz = chain.getThisObject();
                            if (thiz instanceof View) {
                                View v = (View) thiz;
                                v.setVisibility(View.GONE);
                                v.setAlpha(0f);
                                ViewGroup.LayoutParams lp = v.getLayoutParams();
                                if (lp != null && (lp.width != 0 || lp.height != 0)) {
                                    lp.width = 0;
                                    lp.height = 0;
                                    v.setLayoutParams(lp);
                                }
                            }
                            if (n.equals("onViewAdded")) {
                                Object child = chain.getArg(0);
                                if (child instanceof View) {
                                    ((View) child).setVisibility(View.GONE);
                                    ((View) child).setAlpha(0f);
                                }
                            }
                            return null;
                        }
                        return chain.proceed();
                    });
                }
            }
        } catch (Throwable ignored) {}
    }

    private static void hookNavGroup(XposedModule module, ClassLoader cl) {
        try {
            Class<?> grp = cl.loadClass(CLS_NAV_GROUP);
            Method ol = grp.getDeclaredMethod("onLayout", boolean.class, int.class, int.class, int.class, int.class);
            HookKit.installMethod(module, F_TAB, "底栏净化", "AiNavigationGroup#onLayout", ol, chain -> {
                Object res = chain.proceed();
                Object thiz = chain.getThisObject();
                if (thiz instanceof ViewGroup) {
                    ViewGroup vg = (ViewGroup) thiz;
                    redistributeVisibleButtons(vg);
                    hideNativeShadowIfGlassOn(vg);
                }
                return res;
            });
            for (Method m : grp.getDeclaredMethods()) {
                String n = m.getName();
                if (n.equals("showSelectShadowForIsland") && m.getReturnType() == void.class) {
                    HookKit.installMethod(module, F_TAB, "底栏净化", "AiNavigationGroup#showSelectShadow", m, chain -> {
                        if (PrefsStore.getBool(State.appContext, State.KEY_FLOATING_BAR_ENABLED, false)) {
                            Object thiz = chain.getThisObject();
                            if (thiz instanceof ViewGroup) hideNativeShadowIfGlassOn((ViewGroup) thiz);
                            return null;
                        }
                        return chain.proceed();
                    });
                } else if (n.equals("updateIndicator") && m.getReturnType() == void.class) {
                    HookKit.installMethod(module, F_TAB, "底栏净化", "AiNavigationGroup#updateIndicator", m, chain -> {
                        if (PrefsStore.getBool(State.appContext, State.KEY_FLOATING_BAR_ENABLED, false)) {
                            Object thiz = chain.getThisObject();
                            if (thiz instanceof ViewGroup) hideNativeShadowIfGlassOn((ViewGroup) thiz);
                            return null;
                        }
                        return chain.proceed();
                    });
                }
            }
        } catch (Throwable t) {
            HookState.failed(F_TAB, "底栏净化", "AiNavigationGroup", t.getClass().getSimpleName());
        }

        // Also block AiTabSelectShadow directly so JD cannot re-show the gray pill underneath our glass droplet
        try {
            Class<?> sh = cl.loadClass(CLS_NAV_SHADOW);
            for (Method m : sh.getDeclaredMethods()) {
                String n = m.getName();
                if ((n.equals("b") || n.equals("c") || n.equals("f") || n.equals("g") || n.equals("h") || n.equals("i"))
                    && m.getReturnType() == void.class) {
                    HookKit.installMethod(module, F_TAB, "底栏净化", "AiTabSelectShadow#" + n, m, chain -> {
                        if (PrefsStore.getBool(State.appContext, State.KEY_FLOATING_BAR_ENABLED, false)) {
                            Object thiz = chain.getThisObject();
                            if (thiz instanceof View) {
                                View v = (View) thiz;
                                v.setVisibility(View.INVISIBLE);
                                v.setAlpha(0f);
                            }
                            return null;
                        }
                        return chain.proceed();
                    });
                }
            }
        } catch (Throwable ignored) {}
    }

    private static void hideNativeShadowIfGlassOn(ViewGroup navGroup) {
        if (!PrefsStore.getBool(State.appContext, State.KEY_FLOATING_BAR_ENABLED, false)) return;
        android.view.ViewParent p = navGroup.getParent();
        int depth = 0;
        while (p instanceof ViewGroup && depth++ < 6) {
            ViewGroup vg = (ViewGroup) p;
            View sh = findByClass(vg, CLS_NAV_SHADOW);
            if (sh != null) {
                sh.setVisibility(View.INVISIBLE);
                sh.setAlpha(0f);
            }
            if (CLS_NAV_BOX.equals(vg.getClass().getName())) {
                FloatingBarController.preSizeJdBar(vg);
                FloatingBarController.attachOrUpdate(FloatingBarController.Mode.JD, vg, navGroup, null);
                break;
            }
            p = vg.getParent();
        }
    }

    /**
     * When one or more JD bottom tabs (e.g.「逛」) are hidden, AiNavigationGroup still divides width
     * by total tab count (5), leaving an empty slot on the right. Redistribute visible buttons evenly
     * across the full capsule inner width.
     */
    private static void redistributeVisibleButtons(ViewGroup group) {
        int totalBtns = 0;
        List<View> visible = new ArrayList<>();
        for (int i = 0; i < group.getChildCount(); i++) {
            View ch = group.getChildAt(i);
            if (ch == null || !CLS_NAV_BTN.equals(ch.getClass().getName())) continue;
            totalBtns++;
            if (ch.getVisibility() == View.VISIBLE) {
                visible.add(ch);
            }
        }
        int visCount = visible.size();
        if (visCount == 0 || visCount >= totalBtns) return;
        int gw = group.getWidth();
        if (gw <= 0) return;

        // Preserve JD's symmetric left/right inner padding (defaults to ~36px each inside 1188px)
        int padL = group.getPaddingLeft();
        int padR = group.getPaddingRight();
        if (padL == 0 && padR == 0) {
            int inset = Math.round(9f * group.getResources().getDisplayMetrics().density);
            padL = inset;
            padR = inset;
        }
        int availW = Math.max(1, gw - padL - padR);
        int baseW = availW / visCount;
        int curLeft = padL;
        for (int i = 0; i < visCount; i++) {
            View btn = visible.get(i);
            int targetW = (i == visCount - 1) ? (padL + availW - curLeft) : baseW;
            int top = btn.getTop();
            int bottom = btn.getBottom();
            int h = Math.max(1, bottom - top);
            if (btn.getLeft() != curLeft || btn.getWidth() != targetW) {
                btn.measure(
                    View.MeasureSpec.makeMeasureSpec(targetW, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
                btn.layout(curLeft, top, curLeft + targetW, bottom);
            }
            syncRadioWidth(btn, targetW);
            curLeft += targetW;
        }
        // Keep floating glass droplet aligned with newly centered selected tab
        android.view.ViewParent p = group.getParent();
        int depth = 0;
        while (p instanceof ViewGroup && depth++ < 6) {
            ViewGroup vg = (ViewGroup) p;
            if (CLS_NAV_BOX.equals(vg.getClass().getName())) {
                FloatingBarController.notifySelection(vg);
                break;
            }
            p = vg.getParent();
        }
    }

    /**
     * JD's NavigationIconView and RedPointView cache their original 5-tab radioWidth (~223px)
     * inside RadioStateDrawable.customWidth. After hiding a tab and widening visible buttons
     * (e.g. to ~278px), update radioWidth so icons & badges stay dead-center above TextView.
     */
    private static void syncRadioWidth(View node, int width) {
        if (node == null || width <= 0) return;
        String cn = node.getClass().getName();
        if (cn.equals("com.jingdong.app.mall.navigationbar.refactor.view.AiNavigationIconView")
            || cn.equals(CLS_RED_POINT)) {
            try {
                Method m = findMethodHierarchy(node.getClass(), "setRadioWidth", int.class);
                if (m != null) {
                    m.setAccessible(true);
                    m.invoke(node, width);
                    node.invalidate();
                }
            } catch (Throwable ignored) {}
            return;
        }
        if (node instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) node;
            for (int i = 0; i < vg.getChildCount(); i++) {
                syncRadioWidth(vg.getChildAt(i), width);
            }
        }
    }

    private static Method findMethodHierarchy(Class<?> cls, String name, Class<?>... params) {
        Class<?> c = cls;
        while (c != null && c != Object.class) {
            try {
                return c.getDeclaredMethod(name, params);
            } catch (NoSuchMethodException e) {
                c = c.getSuperclass();
            }
        }
        return null;
    }

    private static void hookNavFragment(XposedModule module, ClassLoader cl) {
        try {
            Class<?> nf = cl.loadClass(CLS_NAV_FRAG);
            for (Method m : nf.getDeclaredMethods()) {
                String n = m.getName();
                if ((n.equals("onResume") || n.equals("m3") || n.equals("n3") || n.equals("o3"))
                    && m.getReturnType() == void.class) {
                    HookKit.installMethod(module, F_TAB, "底栏净化", "JDNavigationFragment#" + n, m, chain -> {
                        Object res = chain.proceed();
                        View root = getFragmentView(chain.getThisObject());
                        if (root != null) {
                            root.post(() -> applyOnRoot(root));
                            MAIN.postDelayed(() -> applyOnRoot(root), 350);
                        }
                        return res;
                    });
                }
            }
        } catch (Throwable t) {
            HookState.failed(F_TAB, "底栏净化", "JDNavigationFragment", t.getClass().getSimpleName());
        }
    }

    private static void hookNavButton(XposedModule module, ClassLoader cl) {
        try {
            Class<?> btn = cl.loadClass(CLS_NAV_BTN);
            Method ol = btn.getDeclaredMethod("onLayout", boolean.class, int.class, int.class, int.class, int.class);
            HookKit.installMethod(module, F_TAB, "底栏净化", "AiNavigationButton#onLayout", ol, chain -> {
                Object res = chain.proceed();
                Object thiz = chain.getThisObject();
                if (thiz instanceof View) {
                    applyOnButton((View) thiz);
                }
                return res;
            });
        } catch (Throwable t) {
            HookState.failed(F_TAB, "底栏净化", "AiNavigationButton", t.getClass().getSimpleName());
        }
    }

    private static void hookRedPoint(XposedModule module, ClassLoader cl) {
        try {
            Class<?> rp = cl.loadClass(CLS_RED_POINT);
            Method m = rp.getDeclaredMethod("createRadioDrawable", boolean.class);
            HookKit.installMethod(module, F_BADGE, "底栏角标隐藏", "AiRedPointView#createRadioDrawable", m, chain -> {
                Object res = chain.proceed();
                if (PrefsStore.getBool(State.appContext, State.KEY_HIDE_TAB_BADGE, false)) {
                    Object thiz = chain.getThisObject();
                    if (thiz instanceof View) {
                        ((View) thiz).setVisibility(View.GONE);
                        HookState.hit(F_BADGE);
                    }
                }
                return res;
            });
        } catch (Throwable t) {
            HookState.failed(F_BADGE, "底栏角标隐藏", "AiRedPointView", t.getClass().getSimpleName());
        }
    }

    private static void applyOnRoot(View root) {
        if (root == null) return;
        sweep(root);
        // Also hide 东东AI入口 sibling if configured
        View top = root.getRootView();
        if (top != null && PrefsStore.getBool(State.appContext, State.KEY_HIDE_JD_AI_FAB, false)) {
            hideAiFab(top);
        }
    }

    private static void sweep(View node) {
        if (node == null) return;
        String cls = node.getClass().getName();
        if (CLS_NAV_BOX.equals(cls) && node instanceof ViewGroup) {
            ViewGroup navBox = (ViewGroup) node;
            View navGroup = findByClass(navBox, CLS_NAV_GROUP);
            if (navGroup instanceof ViewGroup) {
                ViewGroup ng = (ViewGroup) navGroup;
                FloatingBarController.preSizeJdBar(navBox);
                FloatingBarController.attachOrUpdate(FloatingBarController.Mode.JD, navBox, ng, null);
                FloatingBarController.notifySelection(navBox);
            }
        }
        if (CLS_NAV_GROUP.equals(cls) && !OBSERVED.containsKey(node)) {
            OBSERVED.put(node, Boolean.TRUE);
            node.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> applyOnRoot(v));
        }
        if (CLS_NAV_BTN.equals(cls)) {
            applyOnButton(node);
            return;
        }
        if (node instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) node;
            for (int i = 0; i < vg.getChildCount(); i++) {
                sweep(vg.getChildAt(i));
            }
        }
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

    private static void applyOnButton(View btn) {
        // Ensure JD's NavBoxContainer is always registered with FloatingBarController even if
        // JDNavigationFragment#onResume ran before this hook or before liquid glass was toggled ON.
        attachGlassFromButton(btn);
        String title = extractTabTitle(btn);
        if (!title.isEmpty()) {
            synchronized (DISCOVERED) {
                DISCOVERED.add(title);
            }
            boolean hide = !isProtected(title) && isHidden(title);
            int targetVis = hide ? View.GONE : View.VISIBLE;
            if (btn.getVisibility() != targetVis) {
                btn.setVisibility(targetVis);
                HookState.hit(F_TAB);
            }
        }
        if (PrefsStore.getBool(State.appContext, State.KEY_HIDE_TAB_BADGE, false)) {
            hideBadges(btn);
        }
    }

    private static void attachGlassFromButton(View btn) {
        android.view.ViewParent p = btn.getParent();
        ViewGroup navGroup = null;
        ViewGroup navBox = null;
        int depth = 0;
        while (p instanceof ViewGroup && depth++ < 8) {
            ViewGroup vg = (ViewGroup) p;
            String cn = vg.getClass().getName();
            if (navGroup == null && CLS_NAV_GROUP.equals(cn)) navGroup = vg;
            if (CLS_NAV_BOX.equals(cn)) {
                navBox = vg;
                break;
            }
            p = vg.getParent();
        }
        if (navBox != null && navGroup != null) {
            final ViewGroup fb = navBox;
            final ViewGroup fg = navGroup;
            if (FloatingBarController.needsAttach(fb)) {
                FloatingBarController.preSizeJdBar(fb);
                fb.post(() -> {
                    FloatingBarController.attachOrUpdate(FloatingBarController.Mode.JD, fb, fg, null);
                    FloatingBarController.notifySelection(fb);
                });
            } else {
                FloatingBarController.notifySelection(fb);
            }
        }
    }

    private static void hideBadges(View node) {
        if (node == null) return;
        if (CLS_RED_POINT.equals(node.getClass().getName()) || node.getClass().getSimpleName().contains("RedPoint")) {
            node.setVisibility(View.GONE);
            HookState.hit(F_BADGE);
            return;
        }
        if (node instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) node;
            for (int i = 0; i < vg.getChildCount(); i++) {
                hideBadges(vg.getChildAt(i));
            }
        }
    }

    private static void hideAiFab(View node) {
        if (node == null) return;
        CharSequence cd = node.getContentDescription();
        if (cd != null && cd.toString().contains("东东AI入口")) {
            node.setVisibility(View.GONE);
            node.setAlpha(0f);
            HookState.hit(F_TAB);
            return;
        }
        if (node instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) node;
            for (int i = 0; i < vg.getChildCount(); i++) {
                hideAiFab(vg.getChildAt(i));
            }
        }
    }

    private static String extractTabTitle(View node) {
        CharSequence cd = node.getContentDescription();
        if (cd != null) {
            String s = cd.toString().replaceAll("[,，].*$", "").trim();
            if (!s.isEmpty() && s.length() <= 6) return s;
        }
        if (node instanceof TextView) {
            CharSequence tx = ((TextView) node).getText();
            if (tx != null) {
                String s = tx.toString().trim();
                if (!s.isEmpty() && s.length() <= 6 && !s.matches("\\d+\\+?")) return s;
            }
        }
        if (node instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) node;
            for (int i = 0; i < vg.getChildCount(); i++) {
                String r = extractTabTitle(vg.getChildAt(i));
                if (!r.isEmpty()) return r;
            }
        }
        return "";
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

    public static List<String> discoveredTabs() {
        synchronized (DISCOVERED) {
            return new ArrayList<>(DISCOVERED);
        }
    }

    public static Set<String> hiddenTabs() {
        String raw = PrefsStore.getString(State.appContext, State.KEY_HIDDEN_TABS, "");
        if (raw.isEmpty()) return Collections.emptySet();
        Set<String> set = new LinkedHashSet<>();
        for (String p : raw.split(",")) {
            String t = p.trim();
            if (!t.isEmpty()) set.add(t);
        }
        return set;
    }

    public static boolean isHidden(String title) {
        return title != null && hiddenTabs().contains(title);
    }

    public static void setHidden(String title, boolean hide) {
        if (title == null || title.isEmpty() || isProtected(title)) return;
        Set<String> cur = new LinkedHashSet<>(hiddenTabs());
        if (hide) cur.add(title);
        else cur.remove(title);
        StringBuilder sb = new StringBuilder();
        for (String s : cur) {
            if (sb.length() > 0) sb.append(',');
            sb.append(s);
        }
        PrefsStore.putString(State.appContext, State.KEY_HIDDEN_TABS, sb.toString());
        State.log("JD 底栏标签 " + title + " -> " + (hide ? "隐藏" : "显示"));
    }

    public static boolean isProtected(String title) {
        return title != null && PROTECTED.contains(title);
    }
}
