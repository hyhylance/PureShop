package io.github.huyang.pureshop.host.meituan;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import io.github.huyang.pureshop.core.HookKit;
import io.github.huyang.pureshop.core.HookState;
import io.github.huyang.pureshop.core.PrefsStore;
import io.github.huyang.pureshop.core.ReflectUtil;
import io.github.huyang.pureshop.core.State;
import io.github.huyang.pureshop.ui.SettingsDialogs;
import io.github.libxposed.api.XposedModule;

import java.lang.reflect.Method;
import java.util.WeakHashMap;

/**
 * Cleans Meituan Mine (MRNXTabFragment) and Cart (MSCTabFragment) product recommendation feeds:
 * - Mine: hides RN Fabric self-render recommendation cards below the tools grid & attaches
 *   long-press listener on top-right「设置」(action-bar-settings) to open PureShop.
 * - Cart: hides product recommendation cards inside MSCTabFragment (fl_msc_tab_container).
 * Verified against com.sankuai.meituan 12.71.402 (versionCode=1200710402).
 */
public final class MeituanMineCartCleaner {
    private static final String F_MINE = "mt_mine";
    private static final String F_CART = "mt_cart";
    private static final String CLS_MINE = "com.meituan.android.pt.homepage.mine.page.MRNXTabFragment";
    private static final String CLS_CART = "com.meituan.android.pt.homepage.pfbmsc.MSCTabFragment";
    private static final String CLS_FABRIC_PREFIX = "com.facebook.newarch.react.fabric.selfrender.ui.";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final WeakHashMap<View, Boolean> OBSERVED = new WeakHashMap<>();

    private MeituanMineCartCleaner() {}

    public static void install(XposedModule module, ClassLoader cl) {
        hookTabFragment(module, cl, CLS_MINE, F_MINE, "我的推荐隐藏", true);
        hookTabFragment(module, cl, CLS_CART, F_CART, "购物车推荐隐藏", false);
    }

    private static void hookTabFragment(XposedModule module, ClassLoader cl, String clsName, String feature, String label, boolean isMine) {
        try {
            Class<?> cls = cl.loadClass(clsName);
            for (Method m : cls.getDeclaredMethods()) {
                String n = m.getName();
                if ((n.equals("onViewCreated") || n.equals("onStart") || n.equals("onHiddenChanged") || n.equals("setUserVisibleHint"))
                    && m.getReturnType() == void.class) {
                    HookKit.installMethod(module, feature, label, cls.getSimpleName() + "#" + n, m, chain -> {
                        Object res = chain.proceed();
                        View root = getFragView(chain.getThisObject());
                        if (root != null) {
                            attachObserver(root, isMine);
                            root.post(() -> sweep(root, isMine));
                            MAIN.postDelayed(() -> sweep(root, isMine), 400);
                            MAIN.postDelayed(() -> sweep(root, isMine), 1100);
                        }
                        return res;
                    });
                }
            }
        } catch (Throwable t) {
            HookState.failed(feature, label, clsName, t.getClass().getSimpleName());
        }
    }

    private static void attachObserver(View root, boolean isMine) {
        if (OBSERVED.containsKey(root)) return;
        OBSERVED.put(root, Boolean.TRUE);
        root.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> sweep(v, isMine));
        try {
            ViewTreeObserver vto = root.getViewTreeObserver();
            if (vto != null && vto.isAlive()) {
                vto.addOnScrollChangedListener(() -> {
                    if (root.isShown()) sweep(root, isMine);
                });
            }
        } catch (Throwable ignored) {}
    }

    private static void sweep(View root, boolean isMine) {
        if (root == null || !root.isShown()) return;
        boolean hideMine = isMine && PrefsStore.getBool(State.appContext, State.KEY_HIDE_MT_MINE_RECOMMEND, true);
        boolean hideCart = !isMine && PrefsStore.getBool(State.appContext, State.KEY_HIDE_MT_CART_RECOMMEND, true);
        int toolsBottom = isMine ? findToolsBottomY(root) : 0;
        walk(root, isMine, hideMine, hideCart, toolsBottom);
    }

    private static int findToolsBottomY(View node) {
        if (node == null) return 0;
        CharSequence cd = node.getContentDescription();
        if (cd != null && "更多工具".equals(cd.toString().trim())) {
            int[] loc = new int[2];
            node.getLocationOnScreen(loc);
            return loc[1] + node.getHeight();
        }
        if (node instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) node;
            for (int i = 0; i < vg.getChildCount(); i++) {
                int y = findToolsBottomY(vg.getChildAt(i));
                if (y > 0) return y;
            }
        }
        return 0;
    }

    private static void walk(View node, boolean isMine, boolean hideMine, boolean hideCart, int toolsBottom) {
        if (node == null) return;
        CharSequence cdObj = node.getContentDescription();
        String cd = cdObj == null ? "" : cdObj.toString().trim();

        // Attach long-press on Meituan Mine top-right「设置」to open PureShop
        if (isMine && "设置".equals(cd) && !OBSERVED.containsKey(node)) {
            OBSERVED.put(node, Boolean.TRUE);
            node.setLongClickable(true);
            node.setOnLongClickListener(v -> {
                Activity act = State.currentActivity.get();
                if (act != null && !act.isFinishing()) {
                    SettingsDialogs.showMain(act);
                    return true;
                }
                return false;
            });
            State.log("已绑定美团「设置」长按打开模块面板");
        }

        String cn = node.getClass().getName();
        boolean isRecommendCard = isRecommendationContent(cd)
            || (isMine && cn.startsWith(CLS_FABRIC_PREFIX) && toolsBottom > 0 && isBelowY(node, toolsBottom));

        if (isRecommendCard && (hideMine || hideCart)) {
            if (node.getVisibility() != View.GONE) {
                node.setVisibility(View.GONE);
                node.setAlpha(0f);
                HookState.hit(isMine ? F_MINE : F_CART);
            }
            return;
        }

        // Also hide Meituan Cart empty-state "免费领神券" promo banner only if cart recommend is hidden? Keep focused on product cards!
        if (node instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) node;
            for (int i = 0; i < vg.getChildCount(); i++) {
                walk(vg.getChildAt(i), isMine, hideMine, hideCart, toolsBottom);
            }
        }
    }

    private static boolean isBelowY(View v, int minY) {
        if (v.getHeight() <= 0) return false;
        int[] loc = new int[2];
        v.getLocationOnScreen(loc);
        return loc[1] >= minY - 4;
    }

    private static boolean isRecommendationContent(String cd) {
        if (cd == null || cd.isEmpty()) return false;
        return (cd.contains("团购,") || cd.contains("外卖,") || cd.contains("闪购,")
            || cd.contains("回头客") || cd.contains("年售") || cd.contains("月售") || cd.contains("半年售"))
            && (cd.contains("¥") || cd.contains("折") || cd.contains("m,") || cd.contains("分钟"));
    }

    private static View getFragView(Object frag) {
        if (frag == null) return null;
        try {
            Object v = ReflectUtil.callNoArg(frag, "getView");
            return v instanceof View ? (View) v : null;
        } catch (Throwable ignored) {
            return null;
        }
    }
}
