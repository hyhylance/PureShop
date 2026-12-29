package io.github.huyang.taocoinx;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.ViewAnimator;
import io.github.huyang.taocoinx.ui.FloatingBarController;
import io.github.libxposed.api.XposedModule;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Bottom navigation tab declutter and badge/red-dot suppressor for Taobao 10.70.30.
 *
 * Root-cause fix (v0.3.2): dynamic campaign/live icons (mIconForegroundView, e.g. circular promo
 * avatar) and badges (mMessageView) can attach to or update on a hidden tab AFTER updateStyle(),
 * and can still draw over neighboring tabs when clipChildren=false or leak numeric badge text into
 * title discovery. We now resolve titles strictly from mTitle / mTitleView / mNavigationTab,
 * block setForegroundView() on hidden tabs, and re-enforce GONE on the tab AND all its subviews.
 */
public final class TabBarCleaner {
    public static final String F_TAB = "tabbar";
    public static final String F_BADGE = "tab_badge";

    private static final String CLS_INDICATOR = "com.taobao.tao.navigation.NavigationTabIndicatorView";
    private static final String CLS_HOST = "com.taobao.tao.navigation.TBFragmentTabHost";
    private static final String CLS_TURBO_ICON = "com.taobao.android.turbo.service.redpoint.tabicon.TabIconDisplayManager";
    private static final String CLS_LTV_ICON = "com.taobao.android.turbo.service.redpoint.tabicon.LTVTabIconManager";
    private static final Set<String> DISCOVERED = Collections.synchronizedSet(new LinkedHashSet<>());
    private static final Set<String> PROTECTED_TITLES = new HashSet<>();
    private static final WeakHashMap<View, String> VIEW_TITLES = new WeakHashMap<>();

    static {
        PROTECTED_TITLES.add("淘宝");
        PROTECTED_TITLES.add("首页");
        PROTECTED_TITLES.add("我的淘宝");
        PROTECTED_TITLES.add("我的");
    }

    private TabBarCleaner() {}

    public static void install(XposedModule module, ClassLoader cl) {
        Class<?> cls = HookKit.loadClass(cl, CLS_INDICATOR);
        if (cls == null) {
            HookState.failed(F_TAB, "底栏 Tab 精简", "NavigationTabIndicatorView", "类不存在");
            HookState.failed(F_BADGE, "底栏红点隐藏", "NavigationTabIndicatorView", "类不存在");
            return;
        }

        // 1. Tab discovery & visibility enforcement on updateStyle
        for (Method m : HookKit.findAllByName(cls, "updateStyle")) {
            HookKit.installMethod(module, F_TAB, "底栏 Tab 精简", "updateStyle/" + m.getParameterCount(), m, chain -> {
                Object res = chain.proceed();
                try {
                    HookState.entry(F_TAB);
                    Object self = chain.getThisObject();
                    if (self instanceof View) {
                        Object model = chain.getArgs().isEmpty() ? null : chain.getArg(0);
                        enforceView((View) self, model, true);
                    }
                } catch (Throwable ignored) {
                }
                return res;
            });
        }

        // 2. Intercept setForegroundView(...) so dynamic promo circles never mount on hidden tabs
        int fgIdx = 0;
        for (Method m : HookKit.findAllByName(cls, "setForegroundView")) {
            if (m.getReturnType() != Void.TYPE) continue;
            HookKit.installMethod(module, F_TAB, "底栏 Tab 精简", "setForegroundView-" + (fgIdx++), m, chain -> {
                try {
                    Object self = chain.getThisObject();
                    if (self instanceof View) {
                        View v = (View) self;
                        String title = resolveTitle(v, null);
                        if (!title.isEmpty() && isHiddenTab(title) && !v.isSelected()) {
                            HookState.hit(F_TAB);
                            hideAllSubviews(v);
                            v.setVisibility(View.GONE);
                            hideSiblingTurboOverlay(v);
                            // Post one extra sweep in case the sibling overlay is attached right after setForegroundView
                            v.post(() -> hideSiblingTurboOverlay(v));
                            State.log("已阻止隐藏 Tab 挂载前景图标: " + title);
                            return null;
                        }
                    }
                } catch (Throwable ignored) {
                }
                return chain.proceed();
            });
        }

        // 3. Re-enforce hidden state after updateForegroundView / updateIndicatorView / updateMessage / onAttachedToWindow
        for (String name : new String[]{"updateForegroundView", "updateIndicatorView", "updateMessage", "updateMessageView", "onAttachedToWindow"}) {
            for (Method m : HookKit.findAllByName(cls, name)) {
                HookKit.installMethod(module, F_TAB, "底栏 Tab 精简", name + "/" + m.getParameterCount(), m, chain -> {
                    Object res = chain.proceed();
                    try {
                        Object self = chain.getThisObject();
                        if (self instanceof View) {
                            enforceView((View) self, null, false);
                        }
                    } catch (Throwable ignored) {
                    }
                    return res;
                });
            }
        }

        // 4. Host-level sweep whenever TBFragmentTabHost updates its indicator views
        Class<?> hostCls = HookKit.loadClass(cl, CLS_HOST);
        if (hostCls != null) {
            for (String name : new String[]{"updateTabWidgetIndicatorViews", "updateTabWidgetStyle", "updateTabHost"}) {
                for (Method m : HookKit.findAllByName(hostCls, name)) {
                    HookKit.installMethod(module, F_TAB, "底栏 Tab 精简", "host_" + name + "/" + m.getParameterCount(), m, chain -> {
                        Object res = chain.proceed();
                        try {
                            Object self = chain.getThisObject();
                            if (self instanceof ViewGroup) {
                                ViewGroup host = (ViewGroup) self;
                                sweepTabIndicators(host);
                                FloatingBarController.attachOrUpdate(host);
                                FloatingBarController.notifySelection(host);
                            }
                        } catch (Throwable ignored) {
                        }
                        return res;
                    });
                }
            }
        }

        // 5. Red-dot / badge suppression on updateMessageViewVisibility(boolean)
        Method visM = ReflectUtil.findMethod(cls, "updateMessageViewVisibility", boolean.class);
        if (visM != null) {
            HookKit.installMethod(module, F_BADGE, "底栏红点隐藏", "updateMessageViewVisibility", visM, chain -> {
                try {
                    HookState.entry(F_BADGE);
                    Object self = chain.getThisObject();
                    boolean hideForTab = false;
                    if (self instanceof View) {
                        String t = resolveTitle((View) self, null);
                        hideForTab = !t.isEmpty() && isHiddenTab(t);
                    }
                    if (hideForTab || PrefsStore.getBool(State.appContext, State.KEY_HIDE_TAB_BADGE, false)) {
                        Object visible = chain.getArg(0);
                        if (Boolean.TRUE.equals(visible)) {
                            HookState.hit(F_BADGE);
                            return chain.proceed(new Object[]{Boolean.FALSE});
                        }
                    }
                } catch (Throwable ignored) {
                }
                return chain.proceed();
            });
        } else {
            HookState.failed(F_BADGE, "底栏红点隐藏", "updateMessageViewVisibility", "方法不存在");
        }

        // 6. Block Turbo/视频 tab's separate floating ViewAnimator overlay (added as sibling of TBFragmentTabHost)
        hookTurboTabOverlay(module, cl);
    }

    private static void hookTurboTabOverlay(XposedModule module, ClassLoader cl) {
        Class<?> turboCls = HookKit.loadClass(cl, CLS_TURBO_ICON);
        if (turboCls == null) {
            HookState.failed(F_TAB, "底栏 Tab 精简", "TabIconDisplayManager", "类不存在");
        } else {
            // Void entry points: suppress entirely when 视频 is hidden
            String[][] voidTargets = {
                {"A", "2"}, {"B", "2"}, {"G", "0"}, {"H", "0"}, {"J", "0"},
                {"M", "2"}, {"N", "3"}, {"Q", "4"}, {"R", "4"}, {"T", "4"},
                {"X", "1"}, {"Z", "3"}, {"a", "3"}, {"d", "3"}, {"f", "3"},
                {"k", "3"}, {"u", "0"}
            };
            for (String[] pair : voidTargets) {
                String n = pair[0];
                int pc = Integer.parseInt(pair[1]);
                for (Method m : HookKit.findAllByName(turboCls, n)) {
                    if (m.getReturnType() != Void.TYPE || m.getParameterCount() != pc) continue;
                    String label = "turbo_" + n + "/" + pc;
                    HookKit.installMethod(
                        module, F_TAB, "底栏 Tab 精简", label, m, chain -> {
                            try {
                                HookState.entry(F_TAB);
                                if (isHidden("视频")) {
                                    HookState.hit(F_TAB);
                                    State.log("已拦截视频 Tab 悬浮层: " + label);
                                    return null;
                                }
                            } catch (Throwable ignored) {
                            }
                            return chain.proceed();
                        }
                    );
                }
            }
            // View-returning builders (P/S): never return null (avoid addView(null) NPE), collapse to GONE instead
            for (String n : new String[]{"P", "S"}) {
                for (Method m : HookKit.findAllByName(turboCls, n)) {
                    if (!View.class.isAssignableFrom(m.getReturnType()) || m.getParameterCount() != 5) continue;
                    String label = "turbo_" + n + "/5";
                    HookKit.installMethod(module, F_TAB, "底栏 Tab 精简", label, m, chain -> {
                        Object res = chain.proceed();
                        try {
                            HookState.entry(F_TAB);
                            if (isHidden("视频") && res instanceof View) {
                                View rv = (View) res;
                                rv.setVisibility(View.GONE);
                                ViewGroup.LayoutParams lp = rv.getLayoutParams();
                                if (lp != null) { lp.width = 0; lp.height = 0; }
                                HookState.hit(F_TAB);
                                State.log("已折叠视频 Tab 悬浮视图: " + label);
                            }
                        } catch (Throwable ignored) {
                        }
                        return res;
                    });
                }
            }
        }
        Class<?> ltvCls = HookKit.loadClass(cl, CLS_LTV_ICON);
        if (ltvCls != null) {
            for (Method m : HookKit.findAllByName(ltvCls, "u")) {
                if (m.getReturnType() != Void.TYPE || m.getParameterCount() != 1) continue;
                HookKit.installMethod(
                    module, F_TAB, "底栏 Tab 精简", "ltv_u/1", m,
                    HookKit.skipVoid(F_TAB, m,
                        () -> isHidden("视频"),
                        "已阻止视频 Tab 角标刷新: ltv_u")
                );
            }
        }
    }

    /**
     * Walks up from any NavigationTabIndicatorView / TBFragmentTabHost to find TBFragmentTabHost's
     * parent, then hides any sibling FrameLayout containing a ViewAnimator (unique to TabIconDisplayManager).
     */
    private static void hideSiblingTurboOverlay(View start) {
        if (start == null || !isHidden("视频")) return;
        try {
            View cur = start;
            View tabHost = null;
            for (int depth = 0; depth < 8 && cur != null; depth++) {
                if (CLS_HOST.equals(cur.getClass().getName())) {
                    tabHost = cur;
                    break;
                }
                if (cur.getParent() instanceof View) cur = (View) cur.getParent();
                else break;
            }
            if (tabHost == null || !(tabHost.getParent() instanceof ViewGroup)) return;
            ViewGroup hostParent = (ViewGroup) tabHost.getParent();
            for (int i = 0; i < hostParent.getChildCount(); i++) {
                View sibling = hostParent.getChildAt(i);
                if (sibling == null || sibling == tabHost) continue;
                if (!(sibling instanceof FrameLayout)) continue;
                if (hasDescendantViewAnimator(sibling)) {
                    boolean changed = sibling.getVisibility() != View.GONE;
                    sibling.setVisibility(View.GONE);
                    ViewGroup.LayoutParams lp = sibling.getLayoutParams();
                    if (lp != null && (lp.width != 0 || lp.height != 0)) {
                        lp.width = 0;
                        lp.height = 0;
                        sibling.setLayoutParams(lp);
                    }
                    if (changed) {
                        HookState.hit(F_TAB);
                        State.log("已隐藏视频 Tab 独立悬浮容器: " + sibling.getClass().getSimpleName());
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static boolean hasDescendantViewAnimator(View v) {
        if (v instanceof ViewAnimator) return true;
        if (v instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) v;
            for (int i = 0; i < vg.getChildCount(); i++) {
                if (hasDescendantViewAnimator(vg.getChildAt(i))) return true;
            }
        }
        return false;
    }

    private static void sweepTabIndicators(ViewGroup root) {
        if (root == null) return;
        hideSiblingTurboOverlay(root);
        for (int i = 0; i < root.getChildCount(); i++) {
            View child = root.getChildAt(i);
            if (child == null) continue;
            if (CLS_INDICATOR.equals(child.getClass().getName())) {
                enforceView(child, null, false);
            } else if (child instanceof ViewGroup) {
                sweepTabIndicators((ViewGroup) child);
            }
        }
    }

    private static final WeakHashMap<View, Boolean> LONG_PRESS_BOUND = new WeakHashMap<>();

    private static void enforceView(View v, Object tabModel, boolean logOnHide) {
        String title = resolveTitle(v, tabModel);
        if (title.isEmpty()) return;
        DISCOVERED.add(title);
        // Bind long-press settings entry on "我的淘宝" tab (PureDuPan-style fallback entry)
        if ("我的淘宝".equals(title) && LONG_PRESS_BOUND.put(v, Boolean.TRUE) == null) {
            try {
                v.setLongClickable(true);
                v.setOnLongClickListener(view -> {
                    Activity act = State.currentActivity.get();
                    if (act == null && view.getContext() instanceof Activity) {
                        act = (Activity) view.getContext();
                    }
                    if (act != null && !act.isFinishing()) {
                        FloatingEntry.showPanel(act);
                        return true;
                    }
                    return false;
                });
            } catch (Throwable ignored) {
            }
        }
        if (PROTECTED_TITLES.contains(title)) return;

        boolean hidden = isHidden(title);
        if (hidden && v.isSelected()) return;
        if (hidden) {
            boolean changed = v.getVisibility() != View.GONE;
            hideAllSubviews(v);
            if ("视频".equals(title)) hideSiblingTurboOverlay(v);
            if (changed) {
                v.setVisibility(View.GONE);
                HookState.hit(F_TAB);
                if (logOnHide) State.log("已隐藏底栏 Tab: " + title);
            }
        } else if (v.getVisibility() == View.GONE) {
            v.setVisibility(View.VISIBLE);
            showCoreSubviews(v);
        }
    }

    private static void hideAllSubviews(View indicator) {
        // Hide foreground promo overlay, icon, title, and message badge explicitly
        for (String fn : new String[]{"mIconForegroundView", "mIconView", "mTitleView", "mMessageView"}) {
            Object child = ReflectUtil.getFieldValue(indicator, fn);
            if (child instanceof View) {
                View cv = (View) child;
                if (cv.getVisibility() != View.GONE) cv.setVisibility(View.GONE);
                // Detach floating promo overlay if it's still attached
                if ("mIconForegroundView".equals(fn) && cv.getParent() instanceof ViewGroup) {
                    try {
                        ((ViewGroup) cv.getParent()).removeView(cv);
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
    }

    private static void showCoreSubviews(View indicator) {
        for (String fn : new String[]{"mIconView", "mTitleView"}) {
            Object child = ReflectUtil.getFieldValue(indicator, fn);
            if (child instanceof View) {
                ((View) child).setVisibility(View.VISIBLE);
            }
        }
    }

    private static String resolveTitle(View v, Object tabModel) {
        // 1. Direct mTitle field on NavigationTabIndicatorView (survives dynamic foreground icon!)
        Object mt = ReflectUtil.getFieldValue(v, "mTitle");
        String candidate = cleanTitle(mt);
        if (!candidate.isEmpty()) {
            cacheTitle(v, candidate);
            return candidate;
        }
        // 2. Direct mTitleView TextView (never touches mMessageView badge!)
        Object tv = ReflectUtil.getFieldValue(v, "mTitleView");
        if (tv instanceof TextView) {
            candidate = cleanTitle(((TextView) tv).getText());
            if (!candidate.isEmpty()) {
                cacheTitle(v, candidate);
                return candidate;
            }
        }
        // 3. Cached title for this View instance
        synchronized (VIEW_TITLES) {
            String cached = VIEW_TITLES.get(v);
            if (cached != null && !cached.isEmpty()) return cached;
        }
        // 4. Tab model passed to updateStyle or stored in mNavigationTab
        Object model = tabModel != null ? tabModel : ReflectUtil.getFieldValue(v, "mNavigationTab");
        if (model != null) {
            for (String fn : new String[]{"a", "b", "f", "i", "j"}) {
                candidate = cleanTitle(ReflectUtil.getFieldValue(model, fn));
                if (!candidate.isEmpty()) {
                    cacheTitle(v, candidate);
                    return candidate;
                }
            }
        }
        return "";
    }

    private static String cleanTitle(Object raw) {
        if (raw == null) return "";
        String s = String.valueOf(raw).trim();
        if (s.isEmpty() || s.length() > 8) return "";
        if (s.startsWith("http") || s.contains("/") || s.contains(":")) return "";
        // Reject pure digits / badge counts like "1", "27", "99+"
        boolean hasNonDigit = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!Character.isDigit(c) && c != '+') { hasNonDigit = true; break; }
        }
        return hasNonDigit ? s : "";
    }

    private static void cacheTitle(View v, String title) {
        synchronized (VIEW_TITLES) {
            VIEW_TITLES.put(v, title);
        }
    }

    private static boolean isHiddenTab(String title) {
        return !PROTECTED_TITLES.contains(title) && isHidden(title);
    }

    public static boolean isHidden(String title) {
        return hiddenTabs().contains(title);
    }

    public static Set<String> hiddenTabs() {
        Set<String> out = new HashSet<>();
        String raw = PrefsStore.getString(State.appContext, State.KEY_HIDDEN_TABS, "");
        if (!raw.isEmpty()) {
            for (String s : raw.split("[,，\\r\\n]+")) {
                String t = s.trim();
                if (!t.isEmpty() && !PROTECTED_TITLES.contains(t)) out.add(t);
            }
        }
        return out;
    }

    public static void setHidden(String title, boolean hide) {
        if (title == null || title.trim().isEmpty() || PROTECTED_TITLES.contains(title.trim())) return;
        Set<String> set = hiddenTabs();
        if (hide) set.add(title.trim());
        else set.remove(title.trim());
        PrefsStore.putString(State.appContext, State.KEY_HIDDEN_TABS, String.join(",", set));
    }

    public static List<String> discoveredTabs() {
        synchronized (DISCOVERED) {
            return new ArrayList<>(DISCOVERED);
        }
    }

    public static boolean isProtected(String title) {
        return PROTECTED_TITLES.contains(title);
    }
}
