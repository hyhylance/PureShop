package io.github.huyang.pureshop.host.ele;

import io.github.huyang.pureshop.core.HookKit;
import io.github.huyang.pureshop.core.HookState;
import io.github.huyang.pureshop.core.PopupLog;
import io.github.huyang.pureshop.core.PrefsStore;
import io.github.huyang.pureshop.core.ReflectUtil;
import io.github.huyang.pureshop.core.State;
import io.github.libxposed.api.XposedModule;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;

/**
 * Intercepts Taobao Flash (me.ele) Mtop responses to:
 * - Hide Mine page (PersonalCenterWeexFragment) product recommendation feed without affecting Home
 * - Block bootup splash API (mtop.alsc.eleme.bootup.screen.data.get) when skip_splash is ON
 * - Block homepage popup API (mtop.alsc.eleme.homepage.popup) when pop_block_enabled is ON
 */
public final class EleMineCleaner {
    private static final String F_MINE = "ele_mine";
    private static final String CLS_MINE = "me.ele.account.weex.PersonalCenterWeexFragment";
    private static final String API_SPLASH = "mtop.alsc.eleme.bootup.screen.data.get";
    private static final String API_POPUP = "mtop.alsc.eleme.homepage.popup";

    private static volatile boolean mineVisible = false;

    private EleMineCleaner() {}

    public static void install(XposedModule module, ClassLoader cl) {
        hookMineLifecycle(module, cl);
        hookMtopFinish(module, cl);
        hookMtopSync(module, cl);
    }

    private static void hookMineLifecycle(XposedModule module, ClassLoader cl) {
        try {
            Class<?> cls = cl.loadClass(CLS_MINE);
            for (String n : new String[]{"onFragmentSelected", "onResume"}) {
                try {
                    Method m = cls.getDeclaredMethod(n);
                    HookKit.installMethod(module, F_MINE, "我的推荐隐藏", "PersonalCenter#" + n, m, chain -> {
                        mineVisible = true;
                        return chain.proceed();
                    });
                } catch (NoSuchMethodException ignored) {}
            }
            for (String n : new String[]{"onFragmentUnSelected", "onPause", "onDestroyView"}) {
                try {
                    Method m = cls.getDeclaredMethod(n);
                    HookKit.installMethod(module, F_MINE, "我的推荐隐藏", "PersonalCenter#" + n, m, chain -> {
                        mineVisible = false;
                        return chain.proceed();
                    });
                } catch (NoSuchMethodException ignored) {}
            }
        } catch (Throwable t) {
            HookState.failed(F_MINE, "我的推荐隐藏", CLS_MINE, t.getClass().getSimpleName());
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
        if (mineVisible && PrefsStore.getBool(State.appContext, State.KEY_HIDE_ELE_MINE_RECOMMEND, true)
            && (api.startsWith("mtop.relationrecommend.") || api.contains("elemerecommend") || api.contains("elemetinyapprecommend"))) {
            replaceEmpty(resp, api);
            HookState.hit(F_MINE);
            State.log("已隐藏淘宝闪购「我的」商品推荐 API: " + api);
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
