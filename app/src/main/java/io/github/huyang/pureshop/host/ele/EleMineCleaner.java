package io.github.huyang.pureshop.host.ele;

import io.github.huyang.pureshop.core.HookKit;
import io.github.huyang.pureshop.core.HookState;
import io.github.huyang.pureshop.core.PopupLog;
import io.github.huyang.pureshop.core.PrefsStore;
import io.github.huyang.pureshop.core.ReflectUtil;
import io.github.huyang.pureshop.core.State;
import io.github.libxposed.api.XposedModule;

import org.json.JSONArray;
import org.json.JSONObject;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Intercepts Taobao Flash (me.ele) Mtop responses to:
 * - Hide Mine page (PersonalCenterWeexFragment) product recommendation feed
 *   (mtop.alsc.personal.queryMineCenterFeeds) without affecting Mine orders/wallet or Home
 * - Block bootup splash API (mtop.alsc.eleme.bootup.screen.data.get) when skip_splash is ON
 * - Block homepage popup API (mtop.alsc.eleme.homepage.popup) when pop_block_enabled is ON
 */
public final class EleMineCleaner {
    private static final String F_MINE = "ele_mine";
    private static final String API_MINE_FEEDS = "mtop.alsc.personal.queryminecenterfeeds";
    private static final String API_SPLASH = "mtop.alsc.eleme.bootup.screen.data.get";
    private static final String API_POPUP = "mtop.alsc.eleme.homepage.popup";
    private static final Map<Object, byte[]> SANITIZED_CACHE =
        Collections.synchronizedMap(new WeakHashMap<>());

    private EleMineCleaner() {}

    public static void install(XposedModule module, ClassLoader cl) {
        hookMtopFinish(module, cl);
        hookMtopSync(module, cl);
        hookMtopResponseBytes(module, cl);
    }

    private static void hookMtopResponseBytes(XposedModule module, ClassLoader cl) {
        try {
            Class<?> respCls = cl.loadClass("mtopsdk.mtop.domain.MtopResponse");
            Method m = respCls.getDeclaredMethod("getBytedata");
            HookKit.installMethod(module, F_MINE, "我的推荐隐藏", "MtopResponse#getBytedata", m, chain -> {
                Object thiz = chain.getThisObject();
                Object res = chain.proceed();
                if (thiz != null && res instanceof byte[]) {
                    byte[] cached = SANITIZED_CACHE.get(thiz);
                    if (cached != null) return cached;
                    Object apiObj = ReflectUtil.callNoArg(thiz, "getApi");
                    if (apiObj instanceof String) {
                        String api = ((String) apiObj).toLowerCase();
                        if (isMineFeedApi(api)
                            && PrefsStore.getBool(State.appContext, State.KEY_HIDE_ELE_MINE_RECOMMEND, true)) {
                            byte[] cleaned = sanitizeMineFeeds((byte[]) res, api);
                            SANITIZED_CACHE.put(thiz, cleaned);
                            HookState.hit(F_MINE);
                            return cleaned;
                        }
                    }
                }
                return res;
            });
        } catch (Throwable t) {
            HookState.failed(F_MINE, "我的推荐隐藏", "MtopResponse#getBytedata", t.getClass().getSimpleName());
        }
    }

    private static boolean isMineFeedApi(String lowerApi) {
        return lowerApi.equals(API_MINE_FEEDS)
            || lowerApi.startsWith("mtop.alsc.personal.queryminecenterfeeds");
    }

    private static byte[] sanitizeMineFeeds(byte[] raw, String api) {
        try {
            String text = new String(raw, StandardCharsets.UTF_8).trim();
            if (text.startsWith("{")) {
                JSONObject root = new JSONObject(text);
                Object dataObj = root.opt("data");
                List<String> cleared = new ArrayList<>();
                if (dataObj instanceof JSONObject) {
                    clearFeedArrays((JSONObject) dataObj, "data", cleared, 0);
                } else if (dataObj instanceof JSONArray) {
                    root.put("data", new JSONArray());
                    cleared.add("data(" + ((JSONArray) dataObj).length() + ")");
                }
                State.log("已清空淘宝闪购「我的」商品推荐流 (" + api + ") keys=" + cleared);
                return root.toString().getBytes(StandardCharsets.UTF_8);
            }
        } catch (Throwable ignored) {}
        String emptyJson = "{\"api\":\"" + api
            + "\",\"v\":\"1.0\",\"ret\":[\"SUCCESS::调用成功\"],\"data\":{\"result\":[],\"items\":[],\"cards\":[],\"modules\":[],\"hasMore\":false}}";
        return emptyJson.getBytes(StandardCharsets.UTF_8);
    }

    private static void clearFeedArrays(JSONObject obj, String prefix, List<String> cleared, int depth) {
        if (obj == null || depth > 4) return;
        Iterator<String> it = obj.keys();
        List<String> keys = new ArrayList<>();
        while (it.hasNext()) keys.add(it.next());
        for (String k : keys) {
            Object v = obj.opt(k);
            String fullKey = prefix + "." + k;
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

    private static void hookMtopFinish(XposedModule module, ClassLoader cl) {
        try {
            Class<?> proxy = cl.loadClass("mtopsdk.mtop.common.listener.MtopBaseListenerProxy");
            Class<?> evtCls = cl.loadClass("mtopsdk.mtop.common.MtopFinishEvent");
            Method m = proxy.getDeclaredMethod("onFinished", evtCls, Object.class);
            HookKit.installMethod(module, F_MINE, "我的推荐隐藏", "MtopBaseListenerProxy#onFinished", m, chain -> {
                try {
                    Object evt = chain.getArg(0);
                    if (evt != null) {
                        Object resp = ReflectUtil.callNoArg(evt, "getMtopResponse");
                        if (resp != null) sanitizeResponse(resp);
                    }
                } catch (Throwable ignored) {}
                return chain.proceed();
            });
        } catch (Throwable t) {
            HookState.failed(F_MINE, "我的推荐隐藏", "MtopBaseListenerProxy", t.getClass().getSimpleName());
        }
    }

    private static void hookMtopSync(XposedModule module, ClassLoader cl) {
        try {
            Class<?> biz = cl.loadClass("com.taobao.tao.remotebusiness.MtopBusiness");
            Method m = biz.getDeclaredMethod("syncRequest");
            HookKit.installMethod(module, F_MINE, "我的推荐隐藏", "MtopBusiness#syncRequest", m, chain -> {
                Object resp = chain.proceed();
                if (resp != null) {
                    try { sanitizeResponse(resp); } catch (Throwable ignored) {}
                }
                return resp;
            });
        } catch (Throwable ignored) {}
    }

    private static void sanitizeResponse(Object resp) {
        Object apiObj = ReflectUtil.callNoArg(resp, "getApi");
        if (!(apiObj instanceof String)) return;
        String api = ((String) apiObj).toLowerCase();

        if (api.equals(API_SPLASH) && PrefsStore.getBool(State.appContext, State.KEY_SKIP_SPLASH, true)) {
            replaceEmpty(resp, api);
            HookState.hit("ele_splash");
            State.log("已清空淘宝闪购开屏 API: " + api);
            return;
        }
        if (api.equals(API_POPUP)) {
            PopupLog.record(api);
            if (PrefsStore.getBool(State.appContext, State.KEY_POP_BLOCK_ENABLED, false)) {
                String kws = PrefsStore.getString(State.appContext, State.KEY_POP_KEYWORDS, "").trim();
                if (kws.isEmpty() || State.matchesPopKeyword(State.appContext, api)) {
                    replaceEmpty(resp, api);
                    HookState.hit("ele_popup");
                    State.log("已清空淘宝闪购弹窗 API: " + api);
                }
            }
            return;
        }
        if (isMineFeedApi(api)
            && PrefsStore.getBool(State.appContext, State.KEY_HIDE_ELE_MINE_RECOMMEND, true)) {
            replaceEmpty(resp, api);
            HookState.hit(F_MINE);
        }
    }

    private static void replaceEmpty(Object resp, String api) {
        String emptyJson = "{\"api\":\"" + api
            + "\",\"v\":\"1.0\",\"ret\":[\"SUCCESS::调用成功\"],\"data\":{\"result\":[],\"items\":[],\"cards\":[],\"modules\":[],\"hasMore\":false}}";
        byte[] bytes = emptyJson.getBytes(StandardCharsets.UTF_8);
        try {
            ReflectUtil.call(resp, "setBytedata", new Class<?>[]{byte[].class}, (Object) bytes);
        } catch (Throwable ignored) {}
    }
}
