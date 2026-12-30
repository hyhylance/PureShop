package io.github.huyang.pureshop.host.taobao;

import io.github.huyang.pureshop.core.FloatingEntry;
import io.github.huyang.pureshop.core.HookKit;
import io.github.huyang.pureshop.core.HookState;
import io.github.huyang.pureshop.core.PrefsStore;
import io.github.huyang.pureshop.core.ReflectUtil;
import io.github.huyang.pureshop.core.State;

import android.app.Activity;
import android.content.Context;
import io.github.libxposed.api.XposedModule;
import org.json.JSONObject;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/**
 * Strictly read-only MTOP & WindVane observer for diagnostics and product original-image extraction.
 * Never modifies host requests or responses and never replays requests.
 */
public final class MtopSpyHook {
    public static final String F_MTOP = "mtop_diag";
    public static final String F_WV = "wv_diag";

    private static final int MAX_DATA_LOG = 16000;
    private static final int MAX_RESP_LOG = 262144; // 256 KB so large responses aren't truncated

    private MtopSpyHook() {}

    public static void installAll(XposedModule module, ClassLoader cl) {
        hookMtopInstance(module, cl);
        hookMtopBuilderContext(module, cl);
        hookNetworkConverter(module, cl);
        hookMtopFinishEvent(module, cl);
        hookMtopWVPlugin(module, cl);
        hookActivityLifecycle(module);
    }

    private static void hookMtopInstance(XposedModule module, ClassLoader cl) {
        Class<?> mtopCls = HookKit.loadClass(cl, "mtopsdk.mtop.intf.Mtop");
        if (mtopCls == null) {
            HookState.failed(F_MTOP, "Mtop 只读诊断", "Mtop.instance", "类不存在");
            return;
        }
        int idx = 0;
        for (Method m : mtopCls.getDeclaredMethods()) {
            if (!"instance".equals(m.getName()) || !Modifier.isStatic(m.getModifiers())) continue;
            HookKit.installMethod(module, F_MTOP, "Mtop 只读诊断", "instance-" + (idx++), m, chain -> {
                Object res = chain.proceed();
                if (res != null && State.mtopInstance == null) {
                    State.mtopInstance = res;
                    State.log("已捕获 Mtop 实例");
                }
                return res;
            });
        }
    }

    private static void hookMtopBuilderContext(XposedModule module, ClassLoader cl) {
        Class<?> builderCls = HookKit.loadClass(cl, "mtopsdk.mtop.intf.MtopBuilder");
        if (builderCls == null) {
            HookState.failed(F_MTOP, "Mtop 只读诊断", "MtopBuilder.createMtopContext", "类不存在");
            return;
        }
        List<Method> ms = HookKit.findAllByName(builderCls, "createMtopContext");
        int idx = 0;
        for (Method m : ms) {
            HookKit.installMethod(module, F_MTOP, "Mtop 只读诊断", "createCtx-" + (idx++), m, chain -> {
                Object ctx = chain.proceed();
                try {
                    if (ctx == null) return null;
                    HookState.entry(F_MTOP);
                    Object mtopObj = ReflectUtil.getFieldByType(ctx, "mtopsdk.mtop.intf.Mtop");
                    if (mtopObj != null && State.mtopInstance == null) State.mtopInstance = mtopObj;
                    if (!State.captureEnabled.get()) return ctx;
                    Object req = ReflectUtil.getFieldByType(ctx, "mtopsdk.mtop.domain.MtopRequest");
                    Object prop = ReflectUtil.getFieldByType(ctx, "mtopsdk.mtop.common.MtopNetworkProp");
                    captureRequest(req, prop);
                } catch (Throwable ignored) {
                }
                return ctx;
            });
        }
    }

    private static void hookNetworkConverter(XposedModule module, ClassLoader cl) {
        Class<?> convCls = HookKit.loadClass(cl, "mtopsdk.mtop.protocol.converter.impl.AbstractNetworkConverter");
        if (convCls == null) return;
        int idx = 0;
        for (Method m : HookKit.findAllByName(convCls, "convert")) {
            if (m.getParameterCount() != 1) continue;
            HookKit.installMethod(module, F_MTOP, "Mtop 只读诊断", "netConv-" + (idx++), m, chain -> {
                Object netReq = chain.proceed();
                try {
                    if (netReq == null || !State.captureEnabled.get()) return netReq;
                    Object mtopCtx = chain.getArg(0);
                    Object mtopReq = ReflectUtil.getFieldByType(mtopCtx, "mtopsdk.mtop.domain.MtopRequest");
                    String api = ReflectUtil.asString(ReflectUtil.getFieldValue(mtopReq, "apiName"));
                    if (api.isEmpty()) return netReq;
                    String method = "";
                    String url = "";
                    Map<?, ?> headers = null;
                    for (Field f : netReq.getClass().getDeclaredFields()) {
                        if (Modifier.isStatic(f.getModifiers())) continue;
                        f.setAccessible(true);
                        Object v = f.get(netReq);
                        if (v instanceof String) {
                            String s = (String) v;
                            if ("GET".equalsIgnoreCase(s) || "POST".equalsIgnoreCase(s)) method = s.toUpperCase();
                            else if (s.startsWith("http://") || s.startsWith("https://")) url = s;
                        } else if (v instanceof Map<?, ?> && headers == null) {
                            headers = (Map<?, ?>) v;
                        }
                    }
                    boolean rel = State.isCoinOrUiRelevant(api, url);
                    if (rel || State.captureAll.get()) {
                        JSONObject j = new JSONObject();
                        j.put("ts", System.currentTimeMillis());
                        j.put("kind", "NET_CONV");
                        j.put("api", api);
                        j.put("method", method);
                        j.put("url", truncate(url, 800));
                        j.put("headers", maskHeaderMap(headers));
                        State.recordCapture(j, rel);
                    }
                } catch (Throwable ignored) {
                }
                return netReq;
            });
        }
    }

    private static void captureRequest(Object req, Object prop) {
        if (req == null) return;
        String api = ReflectUtil.asString(ReflectUtil.getFieldValue(req, "apiName"));
        if (api.isEmpty()) return;
        String ver = ReflectUtil.asString(ReflectUtil.getFieldValue(req, "version"));
        String data = ReflectUtil.asString(ReflectUtil.getFieldValue(req, "data"));
        String methodStr = "";
        String pageUrl = "";
        Map<?, ?> propHeaders = null;
        if (prop != null) {
            Object pm = ReflectUtil.getFieldValue(prop, "method");
            if (pm != null) methodStr = String.valueOf(pm);
            Object pu = ReflectUtil.getFieldValue(prop, "pageUrl");
            if (pu != null) pageUrl = String.valueOf(pu);
            Object rh = ReflectUtil.getFieldValue(prop, "requestHeaders");
            if (rh instanceof Map<?, ?>) propHeaders = (Map<?, ?>) rh;
        }
        State.reqTapCount.incrementAndGet();
        boolean rel = State.isCoinOrUiRelevant(api, data + " " + pageUrl);
        if (rel || State.captureAll.get()) {
            try {
                JSONObject j = new JSONObject();
                j.put("ts", System.currentTimeMillis());
                j.put("kind", "REQ");
                j.put("api", api);
                j.put("v", ver);
                j.put("method", methodStr);
                j.put("pageUrl", truncate(pageUrl, 400));
                j.put("headers", maskHeaderMap(propHeaders));
                j.put("data", truncate(data, rel ? MAX_DATA_LOG : 600));
                State.recordCapture(j, rel);
            } catch (Throwable ignored) {
            }
        }
    }

    private static void hookMtopFinishEvent(XposedModule module, ClassLoader cl) {
        Class<?> evtCls = HookKit.loadClass(cl, "mtopsdk.mtop.common.MtopFinishEvent");
        if (evtCls == null) {
            HookState.failed(F_MTOP, "Mtop 只读诊断", "MtopFinishEvent", "类不存在");
            return;
        }
        int idx = 0;
        for (Constructor<?> c : evtCls.getDeclaredConstructors()) {
            HookKit.installCtor(module, F_MTOP, "Mtop 只读诊断", "finishCtor-" + (idx++), c, chain -> {
                Object res = chain.proceed();
                try {
                    for (Object a : chain.getArgs()) {
                        if (a != null && a.getClass().getName().equals("mtopsdk.mtop.domain.MtopResponse")) {
                            captureResponse(a);
                        }
                    }
                } catch (Throwable ignored) {
                }
                return res;
            });
        }
    }

    private static void captureResponse(Object resp) {
        if (resp == null) return;
        String api = ReflectUtil.asString(ReflectUtil.getFieldValue(resp, "api"));
        if (api.isEmpty()) api = ReflectUtil.asString(ReflectUtil.callNoArg(resp, "getApi"));
        State.respTapCount.incrementAndGet();

        boolean needPhoto = PrefsStore.getBool(State.appContext, State.KEY_PHOTO_ORIGIN, true)
            && api.toLowerCase().contains("detail");
        boolean needLog = State.captureEnabled.get();
        if (!needPhoto && !needLog) return;

        String body = extractBody(resp);
        if (needPhoto) {
            PhotoOriginExtractor.offerResponse(api, body);
        }
        if (!needLog) return;

        boolean rel = State.isCoinOrUiRelevant(api, body);
        if (!rel && !State.captureAll.get()) return;
        try {
            JSONObject j = new JSONObject();
            j.put("ts", System.currentTimeMillis());
            j.put("kind", "RESP");
            j.put("api", api);
            j.put("v", ReflectUtil.asString(ReflectUtil.getFieldValue(resp, "v")));
            j.put("retCode", ReflectUtil.asString(ReflectUtil.getFieldValue(resp, "retCode")));
            j.put("httpCode", ReflectUtil.getFieldValue(resp, "responseCode"));
            j.put("body", truncate(body, rel ? MAX_RESP_LOG : 600));
            State.recordCapture(j, rel);
        } catch (Throwable ignored) {
        }
    }

    private static void hookMtopWVPlugin(XposedModule module, ClassLoader cl) {
        Class<?> wvCls = HookKit.loadClass(cl, "com.taobao.mtop.wvplugin.MtopWVPlugin");
        if (wvCls == null) {
            HookState.failed(F_WV, "WindVane 只读诊断", "MtopWVPlugin", "类不存在");
            return;
        }
        int idx = 0;
        for (Method m : HookKit.findAllByName(wvCls, "send")) {
            HookKit.installMethod(module, F_WV, "WindVane 只读诊断", "send-" + (idx++), m, chain -> {
                try {
                    HookState.entry(F_WV);
                    State.wvTapCount.incrementAndGet();
                    if (State.captureEnabled.get()) {
                        String params = null;
                        for (Object a : chain.getArgs()) {
                            if (a instanceof String) { params = (String) a; break; }
                        }
                        if (params != null && !params.isEmpty()) {
                            String pageUrl = ReflectUtil.asString(ReflectUtil.callNoArg(chain.getThisObject(), "getCurrentUrl"));
                            boolean rel = State.isCoinOrUiRelevant("", params + " " + pageUrl);
                            if (rel || State.captureAll.get()) {
                                JSONObject j = new JSONObject();
                                j.put("ts", System.currentTimeMillis());
                                j.put("kind", "WV_SEND");
                                j.put("pageUrl", truncate(pageUrl, 400));
                                j.put("params", truncate(params, rel ? MAX_DATA_LOG : 600));
                                State.recordCapture(j, rel);
                            }
                        }
                    }
                } catch (Throwable ignored) {
                }
                return chain.proceed();
            });
        }
    }

    private static void hookActivityLifecycle(XposedModule module) {
        try {
            Method onResume = Activity.class.getDeclaredMethod("onResume");
            HookKit.installMethod(module, "ui_entry", "悬浮球入口", "onResume", onResume, chain -> {
                Object res = chain.proceed();
                try {
                    HookState.entry("ui_entry");
                    Object self = chain.getThisObject();
                    if (self instanceof Activity) {
                        Activity act = (Activity) self;
                        if (State.appContext == null) {
                            Context app = act.getApplicationContext();
                            State.appContext = app != null ? app : act;
                            State.loadConfig(State.appContext);
                        }
                        State.currentActivity = new java.lang.ref.WeakReference<>(act);
                        FloatingEntry.attach(act);
                    }
                } catch (Throwable ignored) {
                }
                return res;
            });
            Method onDestroy = Activity.class.getDeclaredMethod("onDestroy");
            HookKit.installMethod(module, "ui_entry", "悬浮球入口", "onDestroy", onDestroy, chain -> {
                try {
                    Object self = chain.getThisObject();
                    if (self instanceof Activity) {
                        FloatingEntry.detach((Activity) self);
                        Activity cur = State.currentActivity.get();
                        if (cur == self) State.currentActivity.clear();
                    }
                } catch (Throwable ignored) {
                }
                return chain.proceed();
            });
        } catch (Throwable t) {
            HookState.failed("ui_entry", "悬浮球入口", "Activity", t.getClass().getSimpleName());
        }
    }

    public static String extractBody(Object resp) {
        Object jo = ReflectUtil.getFieldValue(resp, "dataJsonObject");
        if (jo != null) {
            String s = jo.toString();
            if (!isEmptyJson(s)) return s;
        }
        Object fj = ReflectUtil.callNoArg(resp, "getOriginFastJsonObject");
        if (fj != null) {
            String s = fj.toString();
            if (!isEmptyJson(s)) return s;
        }
        Object raw = ReflectUtil.getFieldValue(resp, "bytedata");
        if (!(raw instanceof byte[]) || ((byte[]) raw).length == 0) {
            raw = ReflectUtil.getFieldValue(resp, "data");
        }
        if (raw instanceof byte[] && ((byte[]) raw).length > 0) {
            return new String((byte[]) raw, StandardCharsets.UTF_8);
        }
        return jo == null ? "" : jo.toString();
    }

    private static JSONObject maskHeaderMap(Map<?, ?> h) {
        JSONObject out = new JSONObject();
        if (h == null) return out;
        try {
            for (Map.Entry<?, ?> e : h.entrySet()) {
                if (e.getKey() == null || e.getValue() == null) continue;
                String k = String.valueOf(e.getKey());
                String v = String.valueOf(e.getValue());
                out.put(k, State.isSensitiveHeader(k) ? State.maskSecret(v) : truncate(v, 240));
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    private static boolean isEmptyJson(String s) {
        if (s == null) return true;
        String t = s.trim();
        return t.isEmpty() || "{}".equals(t) || "null".equals(t);
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max) + "...[len=" + s.length() + "]";
    }
}
