package io.github.huyang.pureshop.host.meituan;

import android.view.View;
import android.view.ViewGroup;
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
 * Meituan bottom tab bar cleaner (TabBlockV2 + PTLinearLayout).
 * Verified against com.sankuai.meituan 12.71.402 (versionCode=1200710402).
 */
public final class MeituanTabBarCleaner {
    private static final String F_TAB = "mt_tabbar";
    private static final String F_BADGE = "mt_badge";
    private static final String CLS_TAB_BLOCK = "com.meituan.android.pt.homepage.tab.TabBlockV2";
    private static final List<String> PROTECTED = Arrays.asList("首页", "我的");
    private static final LinkedHashSet<String> DISCOVERED = new LinkedHashSet<>();

    private MeituanTabBarCleaner() {}

    public static void install(XposedModule module, ClassLoader cl) {
        try {
            Class<?> tb = cl.loadClass(CLS_TAB_BLOCK);
            for (Method m : tb.getDeclaredMethods()) {
                String n = m.getName();
                if ((n.equals("V") || n.equals("E") || n.equals("R") || n.equals("S") || n.equals("onConfigurationChanged"))
                    && m.getReturnType() == void.class) {
                    HookKit.installMethod(module, F_TAB, "底栏净化", "TabBlockV2#" + n, m, chain -> {
                        Object res = chain.proceed();
                        Object thiz = chain.getThisObject();
                        if (thiz instanceof ViewGroup) {
                            ViewGroup vg = (ViewGroup) thiz;
                            vg.post(() -> applyOnTabBlock(vg));
                        }
                        return res;
                    });
                } else if (n.equals("setBadgetoNull") && m.getReturnType() == void.class) {
                    HookKit.installMethod(module, F_BADGE, "底栏角标隐藏", "TabBlockV2#setBadgetoNull", m, chain -> {
                        if (PrefsStore.getBool(State.appContext, State.KEY_HIDE_TAB_BADGE, false)) {
                            HookState.hit(F_BADGE);
                        }
                        return chain.proceed();
                    });
                }
            }
        } catch (Throwable t) {
            HookState.failed(F_TAB, "底栏净化", "TabBlockV2", t.getClass().getSimpleName());
        }
    }

    private static void applyOnTabBlock(ViewGroup tabBlock) {
        ViewGroup row = findTabRow(tabBlock);
        if (row != null) {
            for (int i = 0; i < row.getChildCount(); i++) {
                View ch = row.getChildAt(i);
                if (ch == null) continue;
                String title = findDesc(ch);
                if (!title.isEmpty()) {
                    synchronized (DISCOVERED) { DISCOVERED.add(title); }
                    boolean hide = !isProtected(title) && isHidden(title);
                    int target = hide ? View.GONE : View.VISIBLE;
                    if (ch.getVisibility() != target) {
                        ch.setVisibility(target);
                        HookState.hit(F_TAB);
                    }
                }
            }
            FloatingBarController.attachOrUpdate(FloatingBarController.Mode.MEITUAN, tabBlock, row, null);
            FloatingBarController.notifySelection(tabBlock);
        }
    }

    private static ViewGroup findTabRow(ViewGroup tb) {
        for (int i = 0; i < tb.getChildCount(); i++) {
            View ch = tb.getChildAt(i);
            if (ch instanceof ViewGroup && ch.getClass().getSimpleName().contains("PTLinearLayout")) {
                return (ViewGroup) ch;
            }
        }
        return null;
    }

    private static String findDesc(View v) {
        CharSequence cd = v.getContentDescription();
        if (cd != null) {
            String s = cd.toString().trim();
            if (!s.isEmpty() && s.length() <= 6) return s;
        }
        if (v instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) v;
            for (int i = 0; i < vg.getChildCount(); i++) {
                String r = findDesc(vg.getChildAt(i));
                if (!r.isEmpty()) return r;
            }
        }
        return "";
    }

    public static List<String> discoveredTabs() {
        synchronized (DISCOVERED) { return new ArrayList<>(DISCOVERED); }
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

    public static boolean isHidden(String title) { return title != null && hiddenTabs().contains(title); }

    public static void setHidden(String title, boolean hide) {
        if (title == null || title.isEmpty() || isProtected(title)) return;
        Set<String> cur = new LinkedHashSet<>(hiddenTabs());
        if (hide) cur.add(title); else cur.remove(title);
        PrefsStore.putString(State.appContext, State.KEY_HIDDEN_TABS, String.join(",", cur));
    }

    public static boolean isProtected(String title) { return title != null && PROTECTED.contains(title); }
}
