package io.github.huyang.pureshop.host.pdd;

import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import io.github.huyang.pureshop.core.HookKit;
import io.github.huyang.pureshop.core.HookState;
import io.github.huyang.pureshop.core.PrefsStore;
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

/**
 * PDD bottom tab bar cleaner:
 * - Discovers TabRelativeLayout children inside PddTabView (首页 / 多多视频 / 点我领券 / 聊天 / 个人中心)
 * - Hides user-selected tabs (protects 首页 and 个人中心)
 * - Hides HomeTextView numeric badges and red dots via setBadgeNum(0) and visibility control
 */
public final class PddTabBarCleaner {
    private static final String F_TAB = "pdd_tabbar";
    private static final String F_BADGE = "pdd_badge";
    private static final String CLS_TAB_VIEW = "com.xunmeng.pinduoduo.ui_home_activity.widget.tab.PddTabView";
    private static final String CLS_TAB_ITEM = "com.xunmeng.pinduoduo.ui_home_activity.widget.tab.TabRelativeLayout";
    private static final String CLS_BADGE_TV = "com.xunmeng.pinduoduo.ui_home_activity.widget.tab.HomeTextView";
    private static final List<String> PROTECTED = Arrays.asList("首页", "个人中心");
    private static final LinkedHashSet<String> DISCOVERED = new LinkedHashSet<>();

    private PddTabBarCleaner() {}

    public static void install(XposedModule module, ClassLoader cl) {
        hookPddTabView(module, cl);
        hookTabRelativeLayout(module, cl);
    }

    private static void hookPddTabView(XposedModule module, ClassLoader cl) {
        try {
            Class<?> tv = cl.loadClass(CLS_TAB_VIEW);
            Method draw = tv.getDeclaredMethod("onDraw", android.graphics.Canvas.class);
            HookKit.installMethod(module, F_TAB, "底栏净化", "PddTabView#onDraw", draw, chain -> {
                Object thiz = chain.getThisObject();
                if (thiz instanceof ViewGroup) {
                    applyOnTabView((ViewGroup) thiz);
                }
                if (PrefsStore.getBool(State.appContext, State.KEY_FLOATING_BAR_ENABLED, false)) {
                    return null;
                }
                return chain.proceed();
            });
            try {
                Method dc = tv.getDeclaredMethod("drawCanvas", android.graphics.Canvas.class);
                HookKit.installMethod(module, F_TAB, "底栏净化", "PddTabView#drawCanvas", dc, chain -> {
                    if (PrefsStore.getBool(State.appContext, State.KEY_FLOATING_BAR_ENABLED, false)) {
                        return null;
                    }
                    return chain.proceed();
                });
            } catch (NoSuchMethodException ignored) {}
            try {
                Method q = tv.getDeclaredMethod("q", android.graphics.Canvas.class, android.graphics.Paint.class);
                HookKit.installMethod(module, F_TAB, "底栏净化", "PddTabView#q", q, chain -> {
                    if (PrefsStore.getBool(State.appContext, State.KEY_FLOATING_BAR_ENABLED, false)) {
                        return false;
                    }
                    return chain.proceed();
                });
            } catch (NoSuchMethodException ignored) {}
            try {
                Method e = tv.getDeclaredMethod("e", android.graphics.drawable.Drawable.class, int.class, int.class);
                HookKit.installMethod(module, F_TAB, "底栏净化", "PddTabView#e", e, chain -> {
                    if (PrefsStore.getBool(State.appContext, State.KEY_FLOATING_BAR_ENABLED, false)) {
                        Object thiz = chain.getThisObject();
                        if (thiz instanceof View) {
                            ((View) thiz).setBackgroundColor(android.graphics.Color.TRANSPARENT);
                        }
                        return null;
                    }
                    return chain.proceed();
                });
            } catch (NoSuchMethodException ignored) {}
            try {
                Method o = tv.getDeclaredMethod("o", cl.loadClass("com.xunmeng.pinduoduo.home.base.skin.SkinConfig"), boolean.class);
                HookKit.installMethod(module, F_TAB, "底栏净化", "PddTabView#o", o, chain -> {
                    Object res = chain.proceed();
                    if (PrefsStore.getBool(State.appContext, State.KEY_FLOATING_BAR_ENABLED, false)) {
                        Object thiz = chain.getThisObject();
                        if (thiz instanceof View) {
                            ((View) thiz).setBackgroundColor(android.graphics.Color.TRANSPARENT);
                        }
                    }
                    return res;
                });
            } catch (Throwable ignored) {}
            for (Method m : tv.getDeclaredMethods()) {
                if (m.getName().equals("b") || m.getName().equals("l") || m.getName().equals("m") || m.getName().equals("n")) {
                    HookKit.installMethod(module, F_TAB, "底栏净化", "PddTabView#" + m.getName(), m, chain -> {
                        Object res = chain.proceed();
                        Object thiz = chain.getThisObject();
                        if (thiz instanceof ViewGroup) {
                            ViewGroup vg = (ViewGroup) thiz;
                            vg.post(() -> applyOnTabView(vg));
                        }
                        return res;
                    });
                }
            }
        } catch (Throwable t) {
            HookState.failed(F_TAB, "底栏净化", "PddTabView", t.getClass().getSimpleName());
        }
    }

    private static void hookTabRelativeLayout(XposedModule module, ClassLoader cl) {
        try {
            Class<?> trl = cl.loadClass(CLS_TAB_ITEM);
            Method setBadge = trl.getDeclaredMethod("setBadgeNum", int.class);
            HookKit.installMethod(module, F_BADGE, "底栏角标隐藏", "TabRelativeLayout#setBadgeNum", setBadge, chain -> {
                if (PrefsStore.getBool(State.appContext, State.KEY_HIDE_TAB_BADGE, false)) {
                    HookState.hit(F_BADGE);
                    Object thiz = chain.getThisObject();
                    if (thiz instanceof ViewGroup) hideBadgeChildren((ViewGroup) thiz);
                    return chain.proceed(new Object[]{0});
                }
                return chain.proceed();
            });
            Method hasDot = trl.getDeclaredMethod("hasRedDot");
            HookKit.installMethod(module, F_BADGE, "底栏角标隐藏", "TabRelativeLayout#hasRedDot", hasDot, chain -> {
                if (PrefsStore.getBool(State.appContext, State.KEY_HIDE_TAB_BADGE, false)) {
                    return false;
                }
                return chain.proceed();
            });
        } catch (Throwable t) {
            HookState.failed(F_BADGE, "底栏角标隐藏", "TabRelativeLayout", t.getClass().getSimpleName());
        }
    }

    private static void applyOnTabView(ViewGroup tabView) {
        if (FloatingBarController.needsAttach(tabView)) {
            tabView.post(() -> {
                FloatingBarController.attachOrUpdate(FloatingBarController.Mode.PDD, tabView, tabView, null);
                FloatingBarController.notifySelection(tabView);
            });
        } else {
            if (PrefsStore.getBool(State.appContext, State.KEY_FLOATING_BAR_ENABLED, false)) {
                android.graphics.drawable.Drawable bg = tabView.getBackground();
                if (!(bg instanceof android.graphics.drawable.ColorDrawable)
                    || ((android.graphics.drawable.ColorDrawable) bg).getColor() != android.graphics.Color.TRANSPARENT) {
                    tabView.setBackgroundColor(android.graphics.Color.TRANSPARENT);
                }
            }
            FloatingBarController.notifySelection(tabView);
        }
        boolean hideBadges = PrefsStore.getBool(State.appContext, State.KEY_HIDE_TAB_BADGE, false);
        for (int i = 0; i < tabView.getChildCount(); i++) {
            View child = tabView.getChildAt(i);
            if (!(child instanceof ViewGroup)) continue;
            if (!CLS_TAB_ITEM.equals(child.getClass().getName())) continue;
            ViewGroup item = (ViewGroup) child;
            String title = extractTitle(item);
            if (!title.isEmpty()) {
                synchronized (DISCOVERED) {
                    DISCOVERED.add(title);
                }
                boolean hide = !isProtected(title) && isHidden(title);
                int target = hide ? View.GONE : View.VISIBLE;
                if (item.getVisibility() != target) {
                    item.setVisibility(target);
                    HookState.hit(F_TAB);
                }
            }
            if (hideBadges) {
                hideBadgeChildren(item);
            }
        }
    }

    private static void hideBadgeChildren(ViewGroup item) {
        float d = item.getResources().getDisplayMetrics().density;
        for (int i = 0; i < item.getChildCount(); i++) {
            View c = item.getChildAt(i);
            if (c == null) continue;
            if (CLS_BADGE_TV.equals(c.getClass().getName())) {
                if (c.getVisibility() != View.GONE) {
                    c.setVisibility(View.GONE);
                    HookState.hit(F_BADGE);
                }
            } else if (c instanceof ImageView && c.getVisibility() == View.VISIBLE
                && c.getWidth() > 0 && c.getWidth() <= Math.round(14 * d)
                && c.getHeight() > 0 && c.getHeight() <= Math.round(14 * d)) {
                c.setVisibility(View.GONE);
                HookState.hit(F_BADGE);
            }
        }
    }

    private static String extractTitle(ViewGroup item) {
        for (int i = 0; i < item.getChildCount(); i++) {
            View c = item.getChildAt(i);
            if (c instanceof TextView && !CLS_BADGE_TV.equals(c.getClass().getName())) {
                CharSequence tx = ((TextView) c).getText();
                if (tx != null) {
                    String s = tx.toString().trim();
                    if (!s.isEmpty()) return s;
                }
            }
        }
        return "";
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
        State.log("PDD 底栏标签 " + title + " -> " + (hide ? "隐藏" : "显示"));
    }

    public static boolean isProtected(String title) {
        return title != null && PROTECTED.contains(title);
    }
}
