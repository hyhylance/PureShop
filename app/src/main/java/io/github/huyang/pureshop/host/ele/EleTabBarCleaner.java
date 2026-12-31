package io.github.huyang.pureshop.host.ele;

import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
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
 * Taobao Flash (me.ele) bottom bar cleaner (HomeTab).
 * Verified against me.ele 12.12.39 (versionCode=1634).
 */
public final class EleTabBarCleaner {
    private static final String F_TAB = "ele_tabbar";
    private static final String F_BADGE = "ele_badge";
    private static final String CLS_HOME_TAB = "me.ele.tabcontainer.view.HomeTab";
    private static final List<String> PROTECTED = Arrays.asList("推荐", "首页", "我的");
    private static final LinkedHashSet<String> DISCOVERED = new LinkedHashSet<>();

    private EleTabBarCleaner() {}

    public static void install(XposedModule module, ClassLoader cl) {
        try {
            Class<?> ht = cl.loadClass(CLS_HOME_TAB);
            for (Method m : ht.getDeclaredMethods()) {
                String n = m.getName();
                if ((n.equals("showRed") || n.equals("showBubble") || n.equals("showSuperIcon"))
                    && m.getReturnType() == void.class) {
                    HookKit.installMethod(module, F_BADGE, "底栏角标隐藏", "HomeTab#" + n, m, chain -> {
                        if (PrefsStore.getBool(State.appContext, State.KEY_HIDE_TAB_BADGE, false)) {
                            HookState.hit(F_BADGE);
                            return null;
                        }
                        return chain.proceed();
                    });
                } else if ((n.equals("isTouchInAiButton") || n.equals("isVoiceLongPressEnabledForEntry"))
                    && m.getReturnType() == boolean.class) {
                    HookKit.installMethod(module, F_TAB, "底栏净化", "HomeTab#" + n, m, chain -> {
                        if (isAiTabHidden()) {
                            HookState.hit(F_TAB);
                            return false;
                        }
                        return chain.proceed();
                    });
                } else if ((n.equals("initViews") || n.equals("onAttachedToWindow")
                    || n.equals("updateTabView") || n.equals("setHomeTabSelected")
                    || n.equals("setSelectPage") || n.equals("reloadTabs"))
                    && m.getReturnType() == void.class) {
                    HookKit.installMethod(module, F_TAB, "底栏净化", "HomeTab#" + n, m, chain -> {
                        Object res = chain.proceed();
                        Object thiz = chain.getThisObject();
                        if (thiz instanceof ViewGroup) {
                            ViewGroup vg = (ViewGroup) thiz;
                            vg.post(() -> applyOnHomeTab(vg));
                            vg.postDelayed(() -> applyOnHomeTab(vg), 350);
                        }
                        return res;
                    });
                }
            }
        } catch (Throwable t) {
            HookState.failed(F_TAB, "底栏净化", CLS_HOME_TAB, t.getClass().getSimpleName());
        }
    }

    private static void applyOnHomeTab(ViewGroup homeTab) {
        int rowId = homeTab.getResources().getIdentifier("tab_bar_background_image", "id", homeTab.getContext().getPackageName());
        View rowV = rowId != 0 ? homeTab.findViewById(rowId) : null;
        if (rowV instanceof ViewGroup) {
            ViewGroup row = (ViewGroup) rowV;
            int colCount = row.getChildCount();
            List<ViewGroup> layers = new ArrayList<>();
            for (int c = 0; c < homeTab.getChildCount(); c++) {
                View layer = homeTab.getChildAt(c);
                if (layer instanceof LinearLayout && ((LinearLayout) layer).getChildCount() == colCount) {
                    layers.add((ViewGroup) layer);
                }
            }
            for (int i = 0; i < colCount; i++) {
                View ch = row.getChildAt(i);
                if (ch == null) continue;
                CharSequence cd = ch.getContentDescription();
                if (cd != null) {
                    String title = cd.toString().trim();
                    if (!title.isEmpty()) {
                        synchronized (DISCOVERED) { DISCOVERED.add(title); }
                        boolean hide = !isProtected(title) && isHidden(title);
                        for (ViewGroup layer : layers) {
                            View col = layer.getChildAt(i);
                            if (col == null) continue;
                            if (hide) {
                                if (col.getVisibility() != View.GONE) {
                                    col.setVisibility(View.GONE);
                                    HookState.hit(F_TAB);
                                }
                                col.setEnabled(false);
                                col.setClickable(false);
                            } else if (col.getVisibility() == View.GONE) {
                                String rn = resName(col);
                                if (rn.contains("spacer")) {
                                    col.setVisibility(View.INVISIBLE);
                                } else if (!rn.contains("substitute")) {
                                    col.setVisibility(View.VISIBLE);
                                    col.setEnabled(true);
                                    if (rn.startsWith("bgView")) col.setClickable(true);
                                }
                            }
                        }
                    }
                }
            }
            FloatingBarController.attachOrUpdate(FloatingBarController.Mode.ELE, homeTab, row, null);
            FloatingBarController.notifySelection(homeTab);
        }
        if (PrefsStore.getBool(State.appContext, State.KEY_HIDE_TAB_BADGE, false)) {
            hideByIdSubstr(homeTab, "red_layout");
        }
    }

    private static String resName(View v) {
        if (v == null || v.getId() == View.NO_ID) return "";
        try {
            String nm = v.getResources().getResourceEntryName(v.getId());
            return nm == null ? "" : nm;
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static void hideByIdSubstr(View node, String substr) {
        if (node == null) return;
        if (node.getId() != View.NO_ID) {
            try {
                String nm = node.getResources().getResourceEntryName(node.getId());
                if (nm != null && nm.contains(substr)) {
                    node.setVisibility(View.INVISIBLE);
                    return;
                }
            } catch (Throwable ignored) {}
        }
        if (node instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) node;
            for (int i = 0; i < vg.getChildCount(); i++) {
                hideByIdSubstr(vg.getChildAt(i), substr);
            }
        }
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

    private static boolean isAiTabHidden() {
        for (String t : hiddenTabs()) {
            String tl = t.toLowerCase();
            if (tl.contains("ai") || t.contains("千问") || t.contains("点外卖")) return true;
        }
        return false;
    }

    public static boolean isProtected(String title) { return title != null && PROTECTED.contains(title); }
}
