package io.github.huyang.pureshop.host.taobao;

import io.github.huyang.pureshop.core.HookKit;
import io.github.huyang.pureshop.core.HookState;
import io.github.huyang.pureshop.core.PrefsStore;
import io.github.huyang.pureshop.core.ReflectUtil;
import io.github.huyang.pureshop.core.State;

import io.github.libxposed.api.XposedModule;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * Observes PopLayer marketing popups and optionally filters them by user-configured keywords.
 * Default OFF for blocking so critical functional dialogs are never accidentally suppressed.
 */
public final class PopLayerGuard {
    public static final String F_POP = "poplayer";
    private static final String CLS_SVC = "com.alibaba.poplayer.trigger.BaseTriggerService";
    private static final int MAX_RECENT = 40;
    private static final ArrayDeque<String> RECENT = new ArrayDeque<>();

    private PopLayerGuard() {}

    public static void install(XposedModule module, ClassLoader cl) {
        Class<?> cls = HookKit.loadClass(cl, CLS_SVC);
        if (cls == null) {
            HookState.failed(F_POP, "PopLayer 弹窗管理", "BaseTriggerService", "类不存在");
            return;
        }
        List<Method> ms = HookKit.findAllByName(cls, "createLayerAndAddRequest");
        if (ms.isEmpty()) {
            HookState.failed(F_POP, "PopLayer 弹窗管理", "createLayerAndAddRequest", "方法不存在");
            return;
        }
        for (Method m : ms) {
            if (m.getReturnType() != Void.TYPE) continue;
            HookKit.installMethod(module, F_POP, "PopLayer 弹窗管理", "createLayerAndAddRequest/" + m.getParameterCount(), m, chain -> {
                try {
                    HookState.entry(F_POP);
                    String desc = extractSummary(chain.getArg(0));
                    record(desc);
                    if (shouldBlock(desc)) {
                        long n = HookState.hit(F_POP);
                        State.log("已拦截 PopLayer 弹窗 (#" + n + "): " + desc);
                        return null;
                    }
                } catch (Throwable ignored) {
                }
                return chain.proceed();
            });
        }
    }

    private static String extractSummary(Object popReq) {
        if (popReq == null) return "(null)";
        StringBuilder sb = new StringBuilder();
        Object ev = ReflectUtil.getFieldByType(popReq, "com.alibaba.poplayer.trigger.Event");
        if (ev != null) {
            appendField(sb, "page", ev, "curPage");
            appendField(sb, "uri", ev, "uri");
            appendField(sb, "origin", ev, "originUri");
            appendField(sb, "param", ev, "param");
        }
        Object cfg = ReflectUtil.getFieldByType(popReq, "com.alibaba.poplayer.trigger.BaseConfigItem");
        if (cfg != null) {
            appendField(sb, "bizId", cfg, "bizId");
            appendField(sb, "bizType", cfg, "bizType");
            appendField(sb, "indexID", cfg, "indexID");
            appendField(sb, "uuid", cfg, "uuid");
            appendField(sb, "url", cfg, "url");
        }
        String out = sb.toString().trim();
        if (out.isEmpty()) {
            String raw = String.valueOf(popReq);
            out = raw.length() > 180 ? raw.substring(0, 180) + "…" : raw;
        }
        return out;
    }

    private static void appendField(StringBuilder sb, String label, Object target, String field) {
        Object val = ReflectUtil.getFieldValue(target, field);
        if (val == null) return;
        String s = String.valueOf(val).trim();
        if (s.isEmpty()) return;
        if (s.length() > 100) s = s.substring(0, 100) + "…";
        if (sb.length() > 0) sb.append(' ');
        sb.append(label).append('=').append(s);
    }

    private static boolean shouldBlock(String desc) {
        if (!PrefsStore.getBool(State.appContext, State.KEY_POP_BLOCK_ENABLED, false)) return false;
        String raw = PrefsStore.getString(State.appContext, State.KEY_POP_KEYWORDS, "").trim();
        if (raw.isEmpty()) return false;
        String dl = desc.toLowerCase();
        for (String line : raw.split("[,，\\r\\n]+")) {
            String kw = line.trim().toLowerCase();
            if (!kw.isEmpty() && dl.contains(kw)) return true;
        }
        return false;
    }

    private static void record(String desc) {
        synchronized (RECENT) {
            RECENT.addFirst(desc);
            while (RECENT.size() > MAX_RECENT) RECENT.removeLast();
        }
    }

    public static List<String> recentPopups() {
        synchronized (RECENT) {
            return new ArrayList<>(RECENT);
        }
    }
}
