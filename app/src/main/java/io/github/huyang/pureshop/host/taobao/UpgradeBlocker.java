package io.github.huyang.pureshop.host.taobao;

import io.github.huyang.pureshop.core.HookKit;
import io.github.huyang.pureshop.core.HookState;
import io.github.huyang.pureshop.core.PrefsStore;
import io.github.huyang.pureshop.core.ReflectUtil;
import io.github.huyang.pureshop.core.State;

import io.github.libxposed.api.XposedModule;
import java.lang.reflect.Method;

/**
 * Suppresses non-forced background update prompts cleanly via ApkUpdateContext.skipUpdate().
 * Respects force updates and user-initiated manual update checks (background == false).
 */
public final class UpgradeBlocker {
    public static final String F_UPGRADE = "upgrade";
    private static final String CLS_CTX = "com.taobao.update.apk.ApkUpdateContext";

    private UpgradeBlocker() {}

    public static void install(XposedModule module, ClassLoader cl) {
        Class<?> cls = HookKit.loadClass(cl, CLS_CTX);
        if (cls == null) {
            HookState.failed(F_UPGRADE, "后台更新弹窗拦截", "ApkUpdateContext", "类不存在");
            return;
        }
        Method m = ReflectUtil.findMethod(cls, "skipUpdate");
        if (m == null || m.getReturnType() != Boolean.TYPE) {
            HookState.failed(F_UPGRADE, "后台更新弹窗拦截", "skipUpdate", "签名不匹配");
            return;
        }
        HookKit.installMethod(module, F_UPGRADE, "后台更新弹窗拦截", "skipUpdate", m, chain -> {
            try {
                HookState.entry(F_UPGRADE);
                if (!PrefsStore.getBool(State.appContext, State.KEY_SKIP_UPGRADE, true)) {
                    return chain.proceed();
                }
                Object self = chain.getThisObject();
                Object bg = ReflectUtil.getFieldValue(self, "background");
                Object force = ReflectUtil.callNoArg(self, "isForceUpdate");
                // Fail-open: if background flag isn't explicitly true, or if update is mandatory, allow it.
                if (Boolean.TRUE.equals(bg) && !Boolean.TRUE.equals(force)) {
                    long n = HookState.hit(F_UPGRADE);
                    State.log("已跳过后台静默更新弹窗 (第 " + n + " 次)");
                    return Boolean.TRUE;
                }
            } catch (Throwable ignored) {
            }
            return chain.proceed();
        });
    }
}
