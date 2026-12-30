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

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.WeakHashMap;
import java.util.zip.GZIPInputStream;

/**
 * Cleans Meituan Mine (MRNXTabFragment) and Cart (MSCTabFragment) product recommendation feeds:
 * - Intercepts dedicated feedguess.meituan.com/lycoris/scene/ recommendation endpoints at the
 *   Meituan Retrofit2 layer (ClientCall & MSCClientCall):
 *   * Mine: personalcenter_*
 *   * Cart: gwc_feed* / shoppingcart*
 * - Leaves Mine user info/orders/wallet/tools, Cart items, and Home feed untouched.
 * Verified against com.sankuai.meituan 12.71.402 (versionCode=1200710402).
 */
public final class MeituanMineCartCleaner {
    private static final String F_MINE = "mt_mine";
    private static final String F_CART = "mt_cart";
    private static final String CLS_MINE = "com.meituan.android.pt.homepage.mine.page.MRNXTabFragment";
    private static final String CLS_CART = "com.meituan.android.pt.homepage.pfbmsc.MSCTabFragment";
    private static final String CLS_FABRIC_PREFIX = "com.facebook.newarch.react.fabric.selfrender.ui.";
    private static final byte[] EMPTY_FEED_BYTES = (
        "{\"code\":0,\"status\":0,\"data\":{\"list\":[],\"items\":[],\"cards\":[],\"feeds\":[],"
        + "\"modules\":[],\"hasMore\":false,\"isEnd\":true,\"total\":0},"
        + "\"list\":[],\"items\":[],\"cards\":[],\"feeds\":[],\"hasMore\":false,\"isEnd\":true}"
    ).getBytes(StandardCharsets.UTF_8);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final WeakHashMap<View, Boolean> OBSERVED = new WeakHashMap<>();

    private MeituanMineCartCleaner() {}

    public static void install(XposedModule module, ClassLoader cl) {
        hookTabFragment(module, cl, CLS_MINE, F_MINE, "我的推荐隐藏", true);
        hookTabFragment(module, cl, CLS_CART, F_CART, "购物车推荐隐藏", false);
        hookRetrofitFeeds(module, cl);
    }

    private static void hookRetrofitFeeds(XposedModule module, ClassLoader cl) {
        String[] callClasses = {
            "com.sankuai.meituan.retrofit2.ClientCall",
            "com.sankuai.meituan.retrofit2.MSCClientCall"
        };
        Class<?> reqCls;
        Class<?> rawRespCls;
        Class<?> respBodyCls;
        Method createBody;
        try {
            reqCls = cl.loadClass("com.sankuai.meituan.retrofit2.Request");
            rawRespCls = cl.loadClass("com.sankuai.meituan.retrofit2.raw.RawResponse");
            respBodyCls = cl.loadClass("com.sankuai.meituan.retrofit2.ResponseBody");
            createBody = respBodyCls.getDeclaredMethod("create", String.class, long.class, InputStream.class);
        } catch (Throwable t) {
            HookState.failed(F_MINE, "网络层推荐拦截", "retrofit2.RawResponse", t.getClass().getSimpleName());
            return;
        }
        for (String cn : callClasses) {
            try {
                Class<?> cls = cl.loadClass(cn);
                Method m = cls.getDeclaredMethod("getResponse", reqCls, boolean.class);
                HookKit.installMethod(module, F_MINE, "网络层推荐拦截", cls.getSimpleName() + "#getResponse", m, chain -> {
                    Object req = chain.getArg(0);
                    String url = "";
                    try {
                        url = req != null ? String.valueOf(ReflectUtil.callNoArg(req, "url")) : "";
                    } catch (Throwable ignored) {}
                    if (url != null && url.contains("feedguess.meituan.com")) {
                        String lower = url.toLowerCase();
                        boolean isMineFeed = lower.contains("personalcenter");
                        boolean isCartFeed = lower.contains("gwc_feed") || lower.contains("shoppingcart");
                        boolean blockMine = isMineFeed && PrefsStore.getBool(State.appContext, State.KEY_HIDE_MT_MINE_RECOMMEND, true);
                        boolean blockCart = isCartFeed && PrefsStore.getBool(State.appContext, State.KEY_HIDE_MT_CART_RECOMMEND, true);
                        if (blockMine || blockCart) {
                            Object origResp = chain.proceed();
                            if (origResp != null) {
                                byte[] sanitized = sanitizeFeedResponse(origResp, blockMine ? "我的" : "购物车", url);
                                if (sanitized != null) {
                                    HookState.hit(blockMine ? F_MINE : F_CART);
                                    return createWrappedRawResponse(cl, rawRespCls, createBody, origResp, url, sanitized);
                                }
                            }
                            HookState.hit(blockMine ? F_MINE : F_CART);
                            return createWrappedRawResponse(cl, rawRespCls, createBody, origResp, url, EMPTY_FEED_BYTES);
                        }
                    }
                    return chain.proceed();
                });
            } catch (Throwable t) {
                HookState.failed(F_MINE, "网络层推荐拦截", cn, t.getClass().getSimpleName());
            }
        }
    }

    private static byte[] sanitizeFeedResponse(Object rawResp, String sceneLabel, String url) {
        try {
            Object body = ReflectUtil.callNoArg(rawResp, "body");
            if (body == null) return null;
            Object src = ReflectUtil.callNoArg(body, "source");
            if (!(src instanceof InputStream)) return null;
            byte[] rawBytes = readAllBytes((InputStream) src);
            if (rawBytes.length >= 2 && (rawBytes[0] & 0xFF) == 0x1F && (rawBytes[1] & 0xFF) == 0x8B) {
                try (GZIPInputStream gis = new GZIPInputStream(new ByteArrayInputStream(rawBytes))) {
                    rawBytes = readAllBytes(gis);
                }
            }
            String text = new String(rawBytes, StandardCharsets.UTF_8).trim();
            if (!text.startsWith("{")) return null;
            JSONObject root = new JSONObject(text);
            List<String> cleared = new ArrayList<>();
            clearFeedArrays(root, "", cleared, 0);
            State.log("已清空美团「" + sceneLabel + "」推荐流 (" + shortenUrl(url) + ") keys=" + cleared);
            return root.toString().getBytes(StandardCharsets.UTF_8);
        } catch (Throwable t) {
            State.log("美团推荐流解析异常: " + t.getClass().getSimpleName() + " " + t.getMessage());
            return null;
        }
    }

    private static void clearFeedArrays(JSONObject obj, String prefix, List<String> cleared, int depth) {
        if (obj == null || depth > 4) return;
        Iterator<String> it = obj.keys();
        List<String> keys = new ArrayList<>();
        while (it.hasNext()) keys.add(it.next());
        for (String k : keys) {
            Object v = obj.opt(k);
            String fullKey = prefix.isEmpty() ? k : (prefix + "." + k);
            if (v instanceof JSONArray) {
                JSONArray arr = (JSONArray) v;
                if (arr.length() > 0) {
                    try {
                        obj.put(k, new JSONArray());
                        cleared.add(fullKey + "(" + arr.length() + ")");
                    } catch (Throwable ignored) {}
                }
            } else if (v instanceof JSONObject) {
                clearFeedArrays((JSONObject) v, fullKey, cleared, depth + 1);
            } else if (v instanceof Boolean) {
                String kl = k.toLowerCase();
                if (kl.contains("hasmore") || kl.equals("more") || kl.contains("hasnext")) {
                    try { obj.put(k, false); } catch (Throwable ignored) {}
                } else if (kl.equals("isend") || kl.equals("end")) {
                    try { obj.put(k, true); } catch (Throwable ignored) {}
                }
            }
        }
    }

    private static byte[] readAllBytes(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) >= 0) {
            if (n > 0) out.write(buf, 0, n);
        }
        try { in.close(); } catch (Throwable ignored) {}
        return out.toByteArray();
    }

    private static Object createWrappedRawResponse(
        ClassLoader cl, Class<?> rawRespCls, Method createBody, Object origResp, String url, byte[] outBytes
    ) {
        List<?> filteredHeaders = filterHeaders(origResp);
        int code = 200;
        String reason = "OK";
        try {
            if (origResp != null) {
                Object c = ReflectUtil.callNoArg(origResp, "code");
                if (c instanceof Integer) code = (Integer) c;
                Object r = ReflectUtil.callNoArg(origResp, "reason");
                if (r instanceof String) reason = (String) r;
            }
        } catch (Throwable ignored) {}
        final int finalCode = code;
        final String finalReason = reason;
        return Proxy.newProxyInstance(cl, new Class<?>[]{rawRespCls}, (proxy, method, args) -> {
            String n = method.getName();
            switch (n) {
                case "url": return url;
                case "code": return finalCode;
                case "reason": return finalReason;
                case "headers": return filteredHeaders;
                case "body":
                    return createBody.invoke(null,
                        "application/json; charset=utf-8",
                        (long) outBytes.length,
                        new ByteArrayInputStream(outBytes));
                case "toString": return "PureShopSanitizedRawResponse(" + shortenUrl(url) + ")";
                case "hashCode": return System.identityHashCode(proxy);
                case "equals": return proxy == (args != null && args.length > 0 ? args[0] : null);
                default: return null;
            }
        });
    }

    private static List<?> filterHeaders(Object origResp) {
        if (origResp == null) return Collections.emptyList();
        try {
            Object hObj = ReflectUtil.callNoArg(origResp, "headers");
            if (!(hObj instanceof List)) return Collections.emptyList();
            List<Object> out = new ArrayList<>();
            for (Object h : (List<?>) hObj) {
                if (h == null) continue;
                Object nm = ReflectUtil.callNoArg(h, "getName");
                String name = nm == null ? "" : nm.toString().toLowerCase();
                if (name.equals("content-encoding") || name.equals("content-length")) continue;
                out.add(h);
            }
            return out;
        } catch (Throwable ignored) {
            return Collections.emptyList();
        }
    }

    private static String shortenUrl(String url) {
        int q = url.indexOf('?');
        return q > 0 ? url.substring(0, q) : url;
    }

    private static void hookTabFragment(XposedModule module, ClassLoader cl, String clsName, String feature, String label, boolean isMine) {
        try {
            Class<?> cls = cl.loadClass(clsName);
            for (Method m : cls.getDeclaredMethods()) {
                String n = m.getName();
                if ((n.equals("onViewCreated") || n.equals("onStart") || n.equals("onResume")
                    || n.equals("onHiddenChanged") || n.equals("setUserVisibleHint"))
                    && m.getReturnType() == void.class) {
                    HookKit.installMethod(module, feature, label, cls.getSimpleName() + "#" + n, m, chain -> {
                        boolean visible = true;
                        if (n.equals("onHiddenChanged") && chain.getArg(0) instanceof Boolean) {
                            visible = !((Boolean) chain.getArg(0));
                        } else if (n.equals("setUserVisibleHint") && chain.getArg(0) instanceof Boolean) {
                            visible = (Boolean) chain.getArg(0);
                        }
                        Object res = chain.proceed();
                        View root = getFragView(chain.getThisObject());
                        if (root != null && visible) {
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
        if (!isMine && hideCart) {
            cleanCartBlinkContainer(root);
        }
        walk(root, isMine, hideMine, hideCart, toolsBottom);
    }

    private static void cleanCartBlinkContainer(View node) {
        if (node == null) return;
        if ("com.meituan.msc.mmpviews.scroll.blink.b".equals(node.getClass().getName()) && node instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) node;
            if (!OBSERVED.containsKey(vg)) {
                OBSERVED.put(vg, Boolean.TRUE);
                vg.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
                    if (PrefsStore.getBool(State.appContext, State.KEY_HIDE_MT_CART_RECOMMEND, true)) {
                        cleanCartBlinkContainer(v);
                    }
                });
            }
            int parentW = vg.getWidth();
            if (parentW <= 0) return;
            int minCardTop = Integer.MAX_VALUE;
            int hiddenCards = 0;
            for (int i = 0; i < vg.getChildCount(); i++) {
                View ch = vg.getChildAt(i);
                if (ch == null) continue;
                int w = ch.getWidth();
                int h = ch.getHeight();
                // 2-column waterfall recommendation cards (~47% of container width)
                if (w > parentW * 0.30f && w < parentW * 0.60f && h > 150) {
                    if (ch.getTop() > 0 && ch.getTop() < minCardTop) minCardTop = ch.getTop();
                    if (ch.getVisibility() != View.GONE) {
                        ch.setVisibility(View.GONE);
                        ch.setAlpha(0f);
                        hiddenCards++;
                    }
                }
            }
            if (minCardTop < Integer.MAX_VALUE) {
                for (int i = 0; i < vg.getChildCount(); i++) {
                    View ch = vg.getChildAt(i);
                    if (ch != null && ch.getTop() >= minCardTop && ch.getVisibility() != View.GONE) {
                        ch.setVisibility(View.GONE);
                        ch.setAlpha(0f);
                    }
                }
                if (vg.getBottom() > minCardTop + 40) {
                    vg.setBottom(minCardTop + 40);
                }
                if (hiddenCards > 0) {
                    HookState.hit(F_CART);
                }
            }
            return;
        }
        if (node instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) node;
            for (int i = 0; i < vg.getChildCount(); i++) {
                cleanCartBlinkContainer(vg.getChildAt(i));
            }
        }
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
